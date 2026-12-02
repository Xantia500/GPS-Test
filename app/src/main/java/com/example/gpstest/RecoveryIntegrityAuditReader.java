package com.example.gpstest;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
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

    private RecoveryIntegrityAuditReader() { }

    public static RecoveryIntegrityAudit.Report read(Context context) {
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
        Map<String, Long> checkpointLengths = new HashMap<>();
        addName(names, journal.value == null ? null : journal.value.file);
        addCheckpoint(checkpointLengths, journal.value);
        for (SessionJournal item : recoveryEntries) {
            addName(names, item.file);
            addCheckpoint(checkpointLengths, item);
        }
        for (RecoveryPublicationRegistry.Entry item : publicationEntries) {
            addName(names, item.sourceName);
            addName(names, item.recoveredName);
        }
        for (RecoveryRetentionRegistry.Entry item : retentionEntries) {
            addName(names, item.sourceName);
            addName(names, item.recoveredName);
        }
        Map<String, RecoveryIntegrityAudit.FileFact> facts = inspectFiles(
                external, names, checkpointLengths);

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

    private static void addCheckpoint(Map<String, Long> checkpoints, SessionJournal journal) {
        if (journal == null || journal.file == null || journal.file.isEmpty()
                || journal.safeLengthBytes <= 0L) return;
        Long old = checkpoints.putIfAbsent(journal.file, journal.safeLengthBytes);
        if (old != null && old.longValue() != journal.safeLengthBytes)
            checkpoints.put(journal.file, -1L); // ambiguity: do not claim a hash for conflicting offsets
    }

    private static Map<String, RecoveryIntegrityAudit.FileFact> inspectFiles(
            File directory, Set<String> names, Map<String, Long> checkpointLengths) {
        Map<String, RecoveryIntegrityAudit.FileFact> facts = new HashMap<>();
        for (String name : names) {
            Long length = checkpointLengths.get(name);
            facts.put(name, inspectFile(directory, name, length == null ? -1L : length));
        }
        return facts;
    }

    private static RecoveryIntegrityAudit.FileFact inspectFile(
            File directory, String name, long checkpointLength) {
        if (directory == null || !directory.isDirectory())
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.DIRECTORY_UNAVAILABLE, -1L);
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")
                || name.contains("/") || name.contains("\\")) {
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.OUTSIDE_ROOT, -1L);
        }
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
            if (checkpointLength > 0L && checkpointLength <= beforeLength) {
                prefixHash = GpxPrefixDigestOutputStream.sha256Prefix(candidate, checkpointLength);
                if (candidate.length() != beforeLength || candidate.lastModified() != beforeModified) {
                    return new RecoveryIntegrityAudit.FileFact(
                            RecoveryIntegrityAudit.FileStatus.CHECK_FAILED, -1L);
                }
            }
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.PRESENT, beforeLength, prefixHash);
        } catch (IOException | SecurityException failure) {
            return new RecoveryIntegrityAudit.FileFact(
                    RecoveryIntegrityAudit.FileStatus.CHECK_FAILED, -1L);
        }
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
