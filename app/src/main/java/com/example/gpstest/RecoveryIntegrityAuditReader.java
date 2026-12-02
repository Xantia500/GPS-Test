package com.example.gpstest;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Lecteur Android en lecture seule pour RecoveryIntegrityAudit.
 *
 * Contrairement à AtomicFile.openRead(), ce diagnostic ne restaure pas de
 * backup et ne supprime pas de .new : il lit le dernier candidat committé
 * disponible (backup prioritaire s'il existe) et signale les transactions
 * atomiques en attente. Il ne crée ni dossier ni registre.
 */
public final class RecoveryIntegrityAuditReader {
    private static final String RECOVERY_REGISTRY = "recovery.registry";
    private static final String PUBLICATION_REGISTRY = "recovery-publications.registry";
    private static final String RETENTION_REGISTRY = "recovery-retention.registry";
    private static final int MAX_JOURNAL_BYTES = 16 * 1024;
    static final long DEFAULT_MAX_CHECKPOINT_HASH_BYTES = 128L * 1024L * 1024L;

    private RecoveryIntegrityAuditReader() { }

    public static RecoveryIntegrityAudit.Report read(Context context) throws IOException {
        return read(context, DEFAULT_MAX_CHECKPOINT_HASH_BYTES);
    }

    /** Package-visible budget overload keeps large-file behavior deterministic in JVM tests. */
    static RecoveryIntegrityAudit.Report read(Context context, long maximumHashBytes) throws IOException {
        if (maximumHashBytes < 0L) throw new IllegalArgumentException("Budget d'audit négatif");
        ensureNotInterrupted();
        if (context == null) return RecoveryIntegrityAudit.audit(null);
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        File internal = app.getFilesDir();
        File external = app.getExternalFilesDir(null);
        if (internal == null) return RecoveryIntegrityAudit.audit(null);

        RawRead<SessionJournal> journal = readJournal(internal, external);
        RawRead<RecoveryRegistry> recoveries = readRegistry(
                new File(internal, RECOVERY_REGISTRY), RecoveryRegistry.MAX_TEXT_CHARS,
                RecoveryRegistry::parse, RecoveryRegistry.empty());
        RawRead<RecoveryPublicationRegistry> publications = readRegistry(
                new File(internal, PUBLICATION_REGISTRY), RecoveryPublicationRegistry.MAX_TEXT_CHARS,
                RecoveryPublicationRegistry::parse, RecoveryPublicationRegistry.empty());
        RawRead<RecoveryRetentionRegistry> retentions = readRegistry(
                new File(internal, RETENTION_REGISTRY), RecoveryRetentionRegistry.MAX_TEXT_CHARS,
                RecoveryRetentionRegistry::parse, RecoveryRetentionRegistry.empty());

        List<SessionJournal> recoveryEntries = recoveries.value == null
                ? new ArrayList<>() : recoveries.value.snapshots();
        List<RecoveryPublicationRegistry.Entry> publicationEntries = publications.value == null
                ? new ArrayList<>() : publications.value.entries();
        List<RecoveryRetentionRegistry.Entry> retentionEntries = retentions.value == null
                ? new ArrayList<>() : retentions.value.entries();

        Set<String> names = new LinkedHashSet<>();
        Map<String, CheckpointRequest> checkpoints = new HashMap<>();
        addName(names, journal.value == null ? null : journal.value.file);
        addCheckpoint(checkpoints, journal.value);
        for (SessionJournal item : recoveryEntries) {
            addName(names, item.file);
            addCheckpoint(checkpoints, item);
        }
        for (RecoveryPublicationRegistry.Entry item : publicationEntries) {
            addName(names, item.sourceName);
            addName(names, item.recoveredName);
        }
        for (RecoveryRetentionRegistry.Entry item : retentionEntries) {
            addName(names, item.sourceName);
            addName(names, item.recoveredName);
        }
        DigestBudget budget = new DigestBudget(maximumHashBytes);
        Map<String, RecoveryIntegrityAudit.FileFact> facts = inspectFiles(
                external, names, checkpoints, budget);

        RecoveryIntegrityAudit.Input input = new RecoveryIntegrityAudit.Input(
                System.currentTimeMillis(), state(journal), state(recoveries),
                state(publications), state(retentions), journal.value,
                recoveryEntries, publicationEntries, retentionEntries, facts,
                journal.legacy, external != null && external.isDirectory());
        return RecoveryIntegrityAudit.audit(input);
    }

    private static void addName(Set<String> names, String name) {
        if (name != null && !name.isEmpty()) names.add(name);
    }

    private static final class CheckpointRequest {
        long lengthBytes;
        boolean hashRequired;
        CheckpointRequest(long lengthBytes, boolean hashRequired) {
            this.lengthBytes = lengthBytes;
            this.hashRequired = hashRequired;
        }
    }

    private static final class DigestBudget {
        final long maximumBytes;
        long bytesRead;

        DigestBudget(long maximumBytes) { this.maximumBytes = maximumBytes; }

        boolean canRead(long length) {
            return length >= 0L && length <= maximumBytes - bytesRead;
        }

        void recordRead(int count) {
            if (count <= 0) return;
            bytesRead = bytesRead > Long.MAX_VALUE - count
                    ? Long.MAX_VALUE : bytesRead + count;
        }
    }

    private static void addCheckpoint(Map<String, CheckpointRequest> checkpoints, SessionJournal journal) {
        if (journal == null || journal.file == null || journal.file.isEmpty()
                || journal.safeLengthBytes <= 0L) return;
        boolean hashRequired = GpxPrefixDigestOutputStream.isSha256(journal.safePrefixSha256);
        CheckpointRequest old = checkpoints.get(journal.file);
        if (old == null) {
            checkpoints.put(journal.file, new CheckpointRequest(journal.safeLengthBytes, hashRequired));
        } else if (old.lengthBytes != journal.safeLengthBytes) {
            // Same filename associated with divergent segment checkpoints: do not hash an ambiguous prefix.
            old.lengthBytes = -1L;
            old.hashRequired = false;
        } else {
            old.hashRequired |= hashRequired;
        }
    }

    private static Map<String, RecoveryIntegrityAudit.FileFact> inspectFiles(
            File directory, Set<String> names, Map<String, CheckpointRequest> checkpoints,
            DigestBudget budget) throws IOException {
        Map<String, RecoveryIntegrityAudit.FileFact> facts = new HashMap<>();
        for (String name : names) {
            ensureNotInterrupted();
            CheckpointRequest request = checkpoints.get(name);
            facts.put(name, inspectFile(directory, name, request, budget));
        }
        return facts;
    }

    private static RecoveryIntegrityAudit.FileFact inspectFile(
            File directory, String name, CheckpointRequest request, DigestBudget budget)
            throws IOException {
        if (directory == null || !directory.isDirectory())
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.DIRECTORY_UNAVAILABLE, -1L);
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")
                || name.contains("/") || name.contains("\\")) {
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.OUTSIDE_ROOT, -1L);
        }
        long bytesBeforeDigest = budget.bytesRead;
        try {
            File root = directory.getCanonicalFile();
            File candidate = new File(root, name);
            File canonical = candidate.getCanonicalFile();
            if (!root.equals(canonical.getParentFile()))
                return new RecoveryIntegrityAudit.FileFact(
                        RecoveryIntegrityAudit.FileStatus.OUTSIDE_ROOT, -1L);
            if (!candidate.exists())
                return new RecoveryIntegrityAudit.FileFact(
                        RecoveryIntegrityAudit.FileStatus.MISSING, -1L);
            if (!candidate.isFile())
                return new RecoveryIntegrityAudit.FileFact(
                        RecoveryIntegrityAudit.FileStatus.NOT_REGULAR, -1L);
            if (!candidate.canRead())
                return new RecoveryIntegrityAudit.FileFact(
                        RecoveryIntegrityAudit.FileStatus.NOT_READABLE, -1L);
            long beforeLength = candidate.length();
            long beforeModified = candidate.lastModified();
            String prefixHash = "";
            long bytesHashed = 0L;
            boolean skippedByBudget = false;
            long checkpointLength = request == null ? -1L : request.lengthBytes;
            if (request != null && request.hashRequired && checkpointLength > 0L
                    && checkpointLength <= beforeLength) {
                if (budget.canRead(checkpointLength)) {
                    prefixHash = sha256PrefixForAudit(candidate, checkpointLength, budget);
                    bytesHashed = checkpointLength;
                } else {
                    skippedByBudget = true;
                }
            }
            ensureNotInterrupted();
            if (candidate.length() != beforeLength || candidate.lastModified() != beforeModified) {
                return new RecoveryIntegrityAudit.FileFact(
                        RecoveryIntegrityAudit.FileStatus.CHECK_FAILED, -1L, "", bytesHashed, skippedByBudget);
            }
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.PRESENT, beforeLength, prefixHash,
                    bytesHashed, skippedByBudget);
        } catch (InterruptedIOException interrupted) {
            throw interrupted;
        } catch (IOException | SecurityException failure) {
            long bytesHashed = Math.max(0L, budget.bytesRead - bytesBeforeDigest);
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.CHECK_FAILED, -1L, "", bytesHashed, false);
        }
    }

    private static String sha256PrefixForAudit(File file, long length, DigestBudget budget)
            throws IOException {
        ensureNotInterrupted();
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("SHA-256 indisponible pour l'audit", unavailable);
        }
        byte[] buffer = new byte[32 * 1024];
        long remaining = length;
        try (FileInputStream input = new FileInputStream(file)) {
            while (remaining > 0L) {
                ensureNotInterrupted();
                int count = input.read(buffer, 0, (int) Math.min((long) buffer.length, remaining));
                if (count < 0) throw new IOException("Fin de fichier avant la longueur du checkpoint");
                if (count == 0) continue;
                digest.update(buffer, 0, count);
                budget.recordRead(count);
                remaining -= count;
            }
        }
        if (file.length() < length) throw new IOException("Fichier GPX raccourci pendant le calcul SHA-256");
        return GpxPrefixDigestOutputStream.toLowerHex(digest.digest());
    }

    private static void ensureNotInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("Audit GPX interrompu");
    }

    private static final class RawRead<T> {
        final T value;
        final RecoveryIntegrityAudit.StoreHealth health;
        final boolean backup;
        final boolean newFile;
        final boolean legacy;
        RawRead(T value, RecoveryIntegrityAudit.StoreHealth health,
                boolean backup, boolean newFile, boolean legacy) {
            this.value = value;
            this.health = health;
            this.backup = backup;
            this.newFile = newFile;
            this.legacy = legacy;
        }
    }

    private interface Parser<T> { T parse(String value); }

    private static <T> RawRead<T> readRegistry(File base, int maxBytes,
                                               Parser<T> parser, T emptyValue) {
        boolean backup = existsSibling(base, ".bak");
        boolean newFile = existsSibling(base, ".new");
        File chosen = chooseCommittedFile(base, backup);
        if (chosen == null) {
            RecoveryIntegrityAudit.StoreHealth health = newFile
                    ? RecoveryIntegrityAudit.StoreHealth.PENDING_ONLY
                    : RecoveryIntegrityAudit.StoreHealth.MISSING;
            return new RawRead<>(emptyValue, health, backup, newFile, false);
        }
        try {
            T value = parser.parse(readUtf8(chosen, maxBytes));
            if (value == null) return new RawRead<>(null,
                    RecoveryIntegrityAudit.StoreHealth.UNREADABLE, backup, newFile, false);
            return new RawRead<>(value, RecoveryIntegrityAudit.StoreHealth.READABLE,
                    backup, newFile, false);
        } catch (IOException failure) {
            return new RawRead<>(null, RecoveryIntegrityAudit.StoreHealth.UNREADABLE,
                    backup, newFile, false);
        }
    }

    private static RawRead<SessionJournal> readJournal(File internal, File external) {
        File base = new File(internal, SessionJournal.FILE_NAME);
        boolean backup = existsSibling(base, ".bak");
        boolean newFile = existsSibling(base, ".new");
        File chosen = chooseCommittedFile(base, backup);
        if (chosen != null) {
            try {
                SessionJournal value = SessionJournal.parse(readUtf8(chosen, MAX_JOURNAL_BYTES));
                return new RawRead<>(value, value == null
                        ? RecoveryIntegrityAudit.StoreHealth.UNREADABLE
                        : RecoveryIntegrityAudit.StoreHealth.READABLE,
                        backup, newFile, false);
            } catch (IOException failure) {
                return new RawRead<>(null, RecoveryIntegrityAudit.StoreHealth.UNREADABLE,
                        backup, newFile, false);
            }
        }
        if (newFile) return new RawRead<>(null,
                RecoveryIntegrityAudit.StoreHealth.PENDING_ONLY, backup, true, false);

        File legacy = external == null ? null : new File(external, SessionJournal.FILE_NAME);
        if (legacy != null && legacy.isFile()) {
            try {
                SessionJournal value = SessionJournal.parse(readUtf8(legacy, MAX_JOURNAL_BYTES));
                return new RawRead<>(value, value == null
                        ? RecoveryIntegrityAudit.StoreHealth.UNREADABLE
                        : RecoveryIntegrityAudit.StoreHealth.READABLE,
                        false, false, value != null);
            } catch (IOException failure) {
                return new RawRead<>(null, RecoveryIntegrityAudit.StoreHealth.UNREADABLE,
                        false, false, false);
            }
        }
        return new RawRead<>(null, RecoveryIntegrityAudit.StoreHealth.MISSING,
                false, false, false);
    }

    private static File chooseCommittedFile(File base, boolean backupPresent) {
        File backup = new File(base.getPath() + ".bak");
        if (backupPresent && backup.isFile()) return backup;
        return base.isFile() ? base : null;
    }

    private static boolean existsSibling(File base, String suffix) {
        return new File(base.getPath() + suffix).exists();
    }

    private static String readUtf8(File file, int maximumBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(512);
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count == 0) continue;
                if (output.size() > maximumBytes - count)
                    throw new IOException("Registre supérieur à la taille autorisée");
                output.write(buffer, 0, count);
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(output.toByteArray())).toString();
        } catch (CharacterCodingException invalid) {
            throw new IOException("UTF-8 invalide", invalid);
        }
    }

    private static RecoveryIntegrityAudit.StoreState state(RawRead<?> read) {
        return new RecoveryIntegrityAudit.StoreState(read.health, read.backup, read.newFile);
    }
}
