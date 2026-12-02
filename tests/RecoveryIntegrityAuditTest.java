package com.example.gpstest;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Tests JVM du diagnostic croisé non destructif des journaux GNSS/GPX. */
public final class RecoveryIntegrityAuditTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        cleanInputProducesNoFindings();
        checkpointAndCurrentJournalInconsistenciesAreDetected();
        checkpointHashIntegrityFindingsAreDistinguished();
        publicationAndRetentionCopiesAreChecked();
        storeHealthAndDuplicateOwnershipAreReported();
        rawReaderDoesNotMutateStoresOrFiles();
        readerHonorsGlobalDigestBudgetAndSkipsLegacyReads();
        readerStopsWhenItsWorkerIsInterrupted();
        reportRedactsPrivateIdentifiersAndContent();
        System.out.printf("RecoveryIntegrityAuditTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void cleanInputProducesNoFindings() {
        SessionJournal current = journal("session-current-secret", 3L, "recording-secret.gpx", 120L);
        List<SessionJournal> recoveries = list(current);
        String anchor = repeat('a', 64);
        current.setCheckpointAnchor(anchor);
        Map<String, RecoveryIntegrityAudit.FileFact> files = facts();
        files.put(current.file, new RecoveryIntegrityAudit.FileFact(
                RecoveryIntegrityAudit.FileStatus.PRESENT, 200L, anchor));
        RecoveryIntegrityAudit.Report report = RecoveryIntegrityAudit.audit(input(
                current, recoveries, null, null, files));
        check(report.isClean(), "un journal indexé et un fichier couvrant le checkpoint sont cohérents");
        check(report.readOnly, "le rapport annonce explicitement son mode lecture seule");
        check(report.recoveryCount == 1, "le nombre de récupérations est exact");
    }

    private static void checkpointAndCurrentJournalInconsistenciesAreDetected() {
        SessionJournal current = journal("session-checkpoint-secret", 9L, "short-source-private.gpx", 500L);
        Map<String, RecoveryIntegrityAudit.FileFact> files = facts();
        files.put(current.file, present(420L));
        RecoveryIntegrityAudit.Report beyond = RecoveryIntegrityAudit.audit(input(
                current, list(current), null, null, files));
        check(has(beyond, RecoveryIntegrityAudit.Code.RECOVERY_CHECKPOINT_BEYOND_EOF),
                "checkpoint plus grand que le fichier détecté");
        check(has(beyond, RecoveryIntegrityAudit.Code.RECOVERY_CHECKPOINT_BEYOND_EOF)
                        && finding(beyond, RecoveryIntegrityAudit.Code.RECOVERY_CHECKPOINT_BEYOND_EOF).expected == 500L
                        && finding(beyond, RecoveryIntegrityAudit.Code.RECOVERY_CHECKPOINT_BEYOND_EOF).actual == 420L,
                "le diagnostic fournit les deux longueurs sans ouvrir ni réparer le fichier");

        SessionJournal unindexed = journal("session-unindexed-secret", 10L, "orphan.gpx", 256L);
        Map<String, RecoveryIntegrityAudit.FileFact> unindexedFiles = facts();
        unindexedFiles.put(unindexed.file, present(512L));
        RecoveryIntegrityAudit.Report mismatch = RecoveryIntegrityAudit.audit(input(
                unindexed, null, null, null, unindexedFiles));
        check(has(mismatch, RecoveryIntegrityAudit.Code.CURRENT_SESSION_NOT_INDEXED),
                "journal courant éligible sans entrée de registre détecté");

        SessionJournal newerRegistry = journal("session-monotonic", 11L, "same.gpx", 300L);
        SessionJournal behind = journal("session-monotonic", 11L, "same.gpx", 250L);
        Map<String, RecoveryIntegrityAudit.FileFact> monotonicFiles = facts();
        monotonicFiles.put("same.gpx", present(400L));
        RecoveryIntegrityAudit.Report ahead = RecoveryIntegrityAudit.audit(input(
                newerRegistry, list(behind), null, null, monotonicFiles));
        check(has(ahead, RecoveryIntegrityAudit.Code.CURRENT_JOURNAL_AHEAD_OF_RECOVERY_INDEX),
                "index de récupération en retard sur le journal détecté comme incohérence");

        SessionJournal olderCurrent = journal("session-registry-ahead", 12L, "same-name.gpx", 200L);
        SessionJournal aheadRegistry = journal("session-registry-ahead", 12L, "same-name.gpx", 220L);
        Map<String, RecoveryIntegrityAudit.FileFact> validFiles = facts();
        validFiles.put("same-name.gpx", present(300L));
        RecoveryIntegrityAudit.Report registryAhead = RecoveryIntegrityAudit.audit(input(
                olderCurrent, list(aheadRegistry), null, null, validFiles));
        check(has(registryAhead, RecoveryIntegrityAudit.Code.CURRENT_JOURNAL_BEHIND_RECOVERY_INDEX),
                "index plus avancé que le journal est signalé sans être traité comme perte");
    }

    private static void checkpointHashIntegrityFindingsAreDistinguished() {
        String expectedHash = repeat('a', 64);
        String actualHash = repeat('b', 64);
        SessionJournal anchored = journal("session-hash-mismatch-private", 21L,
                "tampered-prefix-private.gpx", 128L);
        anchored.setCheckpointAnchor(expectedHash);
        Map<String, RecoveryIntegrityAudit.FileFact> changedFiles = facts();
        changedFiles.put(anchored.file, new RecoveryIntegrityAudit.FileFact(
                RecoveryIntegrityAudit.FileStatus.PRESENT, 256L, actualHash));
        RecoveryIntegrityAudit.Report mismatch = RecoveryIntegrityAudit.audit(input(
                anchored, list(anchored), null, null, changedFiles));
        check(has(mismatch, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_MISMATCH),
                "une modification du préfixe de même longueur est détectée par SHA-256");
        check(count(mismatch, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_MISMATCH) == 1,
                "le même constat du journal courant et du registre n'est pas dupliqué");
        check(finding(mismatch, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_MISMATCH).severity
                        == RecoveryIntegrityAudit.Severity.ERROR,
                "une divergence du préfixe attesté est classée en erreur");

        SessionJournal legacy = journal("session-hash-legacy-private", 22L,
                "legacy-prefix-private.gpx", 128L);
        Map<String, RecoveryIntegrityAudit.FileFact> legacyFiles = facts();
        legacyFiles.put(legacy.file, new RecoveryIntegrityAudit.FileFact(
                RecoveryIntegrityAudit.FileStatus.PRESENT, 256L, actualHash));
        RecoveryIntegrityAudit.Report unattested = RecoveryIntegrityAudit.audit(input(
                legacy, list(legacy), null, null, legacyFiles));
        check(has(unattested, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_UNATTESTED)
                        && finding(unattested, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_UNATTESTED).severity
                        == RecoveryIntegrityAudit.Severity.WARNING,
                "un checkpoint historique sans empreinte est signalé comme non attesté, jamais comme valide");

        SessionJournal current = journal("session-anchor-divergence-private", 23L,
                "divergent-anchor-private.gpx", 128L);
        current.setCheckpointAnchor(expectedHash);
        SessionJournal indexed = journal("session-anchor-divergence-private", 23L,
                "divergent-anchor-private.gpx", 128L);
        indexed.setCheckpointAnchor(actualHash);
        Map<String, RecoveryIntegrityAudit.FileFact> sameFile = facts();
        sameFile.put(current.file, new RecoveryIntegrityAudit.FileFact(
                RecoveryIntegrityAudit.FileStatus.PRESENT, 256L, expectedHash));
        RecoveryIntegrityAudit.Report divergence = RecoveryIntegrityAudit.audit(input(
                current, list(indexed), null, null, sameFile));
        check(has(divergence, RecoveryIntegrityAudit.Code.CHECKPOINT_ANCHOR_DIVERGENCE),
                "deux registres portant une longueur identique mais des empreintes différentes sont signalés");
    }

    private static void publicationAndRetentionCopiesAreChecked() {
        String id = repeat('a', 64);
        RecoveryPublicationRegistry.Entry publication = RecoveryPublicationRegistry.Entry.prepared(
                id, "session-publication-private", 4L, "source-private.gpx",
                "source-private_RECUPEREE.gpx", 700L, repeat('b', 64),
                "content://private-provider/tree/private", "published-private.gpx");
        Map<String, RecoveryIntegrityAudit.FileFact> files = facts();
        files.put("source-private_RECUPEREE.gpx", present(699L));
        RecoveryIntegrityAudit.Report publicationReport = RecoveryIntegrityAudit.audit(input(
                null, null, list(publication), null, files));
        check(has(publicationReport, RecoveryIntegrityAudit.Code.PUBLICATION_COPY_LENGTH_MISMATCH),
                "longueur de la copie locale d'une transaction SAF contrôlée");
        check(has(publicationReport, RecoveryIntegrityAudit.Code.PUBLICATION_WITHOUT_RECOVERY_ENTRY),
                "transaction SAF sans entrée source de récupération signalée quand le registre est lisible");

        RecoveryRetentionRegistry.Entry retention = RecoveryRetentionRegistry.Entry.published(
                id, "session-retention-private", 5L, "source-retention.gpx",
                "source-retention_RECUPEREE.gpx", 800L, repeat('c', 64),
                "content://private-provider/tree/retention", "content://private-provider/doc/private",
                "published-retention.gpx", 1_700_000_000_000L);
        Map<String, RecoveryIntegrityAudit.FileFact> retentionFiles = facts();
        retentionFiles.put("source-retention_RECUPEREE.gpx", new RecoveryIntegrityAudit.FileFact(
                RecoveryIntegrityAudit.FileStatus.MISSING, -1L));
        RecoveryIntegrityAudit.Report retentionReport = RecoveryIntegrityAudit.audit(input(
                null, null, null, list(retention), retentionFiles));
        check(has(retentionReport, RecoveryIntegrityAudit.Code.RETENTION_COPY_MISSING),
                "copie locale de conservation absente signalée sans purge");
    }

    private static void storeHealthAndDuplicateOwnershipAreReported() {
        SessionJournal a = journal("session-a", 1L, "same-source.gpx", 100L);
        SessionJournal b = journal("session-b", 1L, "same-source.gpx", 120L);
        Map<String, RecoveryIntegrityAudit.FileFact> files = facts();
        files.put("same-source.gpx", present(256L));
        RecoveryIntegrityAudit.Input input = new RecoveryIntegrityAudit.Input(1L,
                state(RecoveryIntegrityAudit.StoreHealth.UNREADABLE),
                state(RecoveryIntegrityAudit.StoreHealth.READABLE),
                state(RecoveryIntegrityAudit.StoreHealth.PENDING_ONLY),
                state(RecoveryIntegrityAudit.StoreHealth.READABLE),
                null, list(a, b), null, null, files, false, true);
        RecoveryIntegrityAudit.Report report = RecoveryIntegrityAudit.audit(input);
        check(has(report, RecoveryIntegrityAudit.Code.JOURNAL_UNREADABLE),
                "journal illisible distingué d'un journal vide");
        check(has(report, RecoveryIntegrityAudit.Code.PUBLICATION_PENDING_ATOMIC_WRITE),
                "transaction atomique de publication en attente signalée");
        check(has(report, RecoveryIntegrityAudit.Code.SOURCE_FILE_CLAIMED_BY_MULTIPLE_SEGMENTS),
                "même fichier source revendiqué par plusieurs segments détecté");

        RecoveryIntegrityAudit.Input pendingOnly = new RecoveryIntegrityAudit.Input(2L,
                state(RecoveryIntegrityAudit.StoreHealth.PENDING_ONLY), state(RecoveryIntegrityAudit.StoreHealth.MISSING),
                state(RecoveryIntegrityAudit.StoreHealth.MISSING), state(RecoveryIntegrityAudit.StoreHealth.MISSING),
                null, null, null, null, facts(), false, true);
        check(has(RecoveryIntegrityAudit.audit(pendingOnly),
                        RecoveryIntegrityAudit.Code.JOURNAL_PENDING_ATOMIC_WRITE),
                "fichier .new sans base committée distingué d'une corruption de contenu");
    }

    private static void rawReaderDoesNotMutateStoresOrFiles() {
        File root = null;
        try {
            root = Files.createTempDirectory("gpstest-integrity-audit-reader-").toFile();
            File internal = new File(root, "internal");
            File external = new File(root, "external");
            internal.mkdirs();
            external.mkdirs();
            TestContext context = new TestContext(internal, external);
            SessionJournal journal = journal("reader-session-private", 14L,
                    "reader-source-private.gpx", 180L);
            byte[] sourceBytes = new byte[240];
            journal.setCheckpointAnchor(sha256(sourceBytes, 180));
            RecoveryRegistry registry = RecoveryRegistry.empty();
            check(registry.upsert(journal), "préparation du registre de test réussie");
            File journalFile = new File(internal, SessionJournal.FILE_NAME);
            File registryFile = new File(internal, "recovery.registry");
            File sourceFile = new File(external, journal.file);
            byte[] journalBytes = journal.toText().getBytes(StandardCharsets.UTF_8);
            byte[] registryBytes = registry.toText().getBytes(StandardCharsets.UTF_8);
            Files.write(journalFile.toPath(), journalBytes);
            Files.write(registryFile.toPath(), registryBytes);
            Files.write(sourceFile.toPath(), sourceBytes);

            RecoveryIntegrityAudit.Report report = RecoveryIntegrityAuditReader.read(context);
            check(report.isClean(), "lecture brute des quatre magasins et du fichier produit un audit cohérent");
            check(java.util.Arrays.equals(journalBytes, Files.readAllBytes(journalFile.toPath())),
                    "le journal de session reste octet pour octet inchangé après l'audit");
            check(java.util.Arrays.equals(registryBytes, Files.readAllBytes(registryFile.toPath())),
                    "le registre de récupération reste octet pour octet inchangé après l'audit");
            check(java.util.Arrays.equals(sourceBytes, Files.readAllBytes(sourceFile.toPath())),
                    "le GPX source reste octet pour octet inchangé après l'audit");
            check(!new File(journalFile.getPath() + ".bak").exists()
                            && !new File(registryFile.getPath() + ".new").exists(),
                    "l'audit ne restaure, ne crée et ne nettoie aucune transaction AtomicFile");

            File pending = new File(registryFile.getPath() + ".new");
            byte[] pendingBytes = "staging-not-committed".getBytes(StandardCharsets.UTF_8);
            Files.write(pending.toPath(), pendingBytes);
            RecoveryIntegrityAudit.Report withPending = RecoveryIntegrityAuditReader.read(context);
            check(has(withPending, RecoveryIntegrityAudit.Code.RECOVERY_PENDING_ATOMIC_WRITE),
                    "un .new est signalé sans être interprété comme registre committé");
            check(java.util.Arrays.equals(pendingBytes, Files.readAllBytes(pending.toPath())),
                    "le fichier .new est conservé sans modification par l'audit");

            Files.delete(pending.toPath());
            File backup = new File(registryFile.getPath() + ".bak");
            byte[] backupBytes = RecoveryRegistry.empty().toText().getBytes(StandardCharsets.UTF_8);
            Files.write(backup.toPath(), backupBytes);
            byte[] baseBefore = Files.readAllBytes(registryFile.toPath());
            RecoveryIntegrityAudit.Report withBackup = RecoveryIntegrityAuditReader.read(context);
            check(has(withBackup, RecoveryIntegrityAudit.Code.CURRENT_SESSION_NOT_INDEXED),
                    "le backup .bak committé est lu avant la base potentiellement en cours de remplacement");
            check(java.util.Arrays.equals(backupBytes, Files.readAllBytes(backup.toPath()))
                            && java.util.Arrays.equals(baseBefore, Files.readAllBytes(registryFile.toPath())),
                    "la sélection du backup ne restaure, ne renomme ou ne modifie aucun fichier AtomicFile");
        } catch (Exception failure) {
            check(false, "lecture non destructive du lecteur Android : " + failure.getClass().getSimpleName());
        } finally {
            deleteTree(root);
        }
    }

    private static void readerHonorsGlobalDigestBudgetAndSkipsLegacyReads() {
        File root = null;
        try {
            root = Files.createTempDirectory("gpstest-audit-budget-").toFile();
            File internal = new File(root, "internal");
            File external = new File(root, "external");
            internal.mkdirs();
            external.mkdirs();
            TestContext context = new TestContext(internal, external);

            byte[] firstBytes = new byte[64];
            byte[] secondBytes = new byte[64];
            for (int i = 0; i < firstBytes.length; i++) {
                firstBytes[i] = (byte) (i + 1);
                secondBytes[i] = (byte) (255 - i);
            }
            SessionJournal first = journal("budget-session-one", 1L, "budget-one.gpx", 64L);
            first.setCheckpointAnchor(sha256(firstBytes, firstBytes.length));
            SessionJournal second = journal("budget-session-two", 1L, "budget-two.gpx", 64L);
            second.setCheckpointAnchor(sha256(secondBytes, secondBytes.length));
            RecoveryRegistry registry = RecoveryRegistry.empty();
            check(registry.upsert(first) && registry.upsert(second),
                    "préparation des deux checkpoints bornés réussie");
            Files.write(new File(internal, SessionJournal.FILE_NAME).toPath(),
                    first.toText().getBytes(StandardCharsets.UTF_8));
            Files.write(new File(internal, "recovery.registry").toPath(),
                    registry.toText().getBytes(StandardCharsets.UTF_8));
            Files.write(new File(external, first.file).toPath(), firstBytes);
            Files.write(new File(external, second.file).toPath(), secondBytes);

            RecoveryIntegrityAudit.Report bounded = RecoveryIntegrityAuditReader.read(context, 64L);
            check(bounded.checkpointHashBytesRead == 64L,
                    "le budget global comptabilise uniquement les octets effectivement hachés");
            check(bounded.checkpointHashesDeferred == 1,
                    "le second préfixe est différé lorsque le budget global est épuisé");
            check(has(bounded, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET),
                    "un hash différé par budget produit un avertissement explicite");
            check(bounded.toRedactedText().contains("checkpointHashBytesRead=64"),
                    "le rapport exportable expose le volume réellement vérifié");
            check(bounded.toRedactedText().contains("checkpointHashesDeferred=1"),
                    "le rapport exportable expose les vérifications différées");

            SessionJournal legacy = journal("legacy-no-hash-session", 2L, "legacy-no-hash.gpx", 64L);
            RecoveryRegistry legacyRegistry = RecoveryRegistry.empty();
            check(legacyRegistry.upsert(legacy), "checkpoint historique préparé sans empreinte");
            Files.write(new File(internal, SessionJournal.FILE_NAME).toPath(),
                    legacy.toText().getBytes(StandardCharsets.UTF_8));
            Files.write(new File(internal, "recovery.registry").toPath(),
                    legacyRegistry.toText().getBytes(StandardCharsets.UTF_8));
            Files.write(new File(external, legacy.file).toPath(), firstBytes);
            RecoveryIntegrityAudit.Report legacyReport = RecoveryIntegrityAuditReader.read(context, 1024L);
            check(legacyReport.checkpointHashBytesRead == 0L,
                    "les checkpoints legacy sans ancre ne déclenchent aucune relecture SHA inutile");
            check(legacyReport.checkpointHashesDeferred == 0,
                    "un checkpoint legacy est distingué d'un hash différé par budget");
            check(has(legacyReport, RecoveryIntegrityAudit.Code.CHECKPOINT_HASH_UNATTESTED),
                    "un checkpoint legacy reste explicitement non attesté");
        } catch (Exception failure) {
            check(false, "budget global de lecture SHA de l'audit : " + failure.getClass().getSimpleName());
        } finally {
            deleteTree(root);
        }
    }

    private static void readerStopsWhenItsWorkerIsInterrupted() {
        boolean interrupted = false;
        try {
            Thread.currentThread().interrupt();
            RecoveryIntegrityAuditReader.read(null);
        } catch (java.io.InterruptedIOException expected) {
            interrupted = true;
        } catch (Exception unexpected) {
            check(false, "l'interruption du lecteur doit conserver son type IOException dédié");
        } finally {
            Thread.interrupted(); // Nettoie le flag du thread isolé du banc JVM.
        }
        check(interrupted, "un audit déjà interrompu s'arrête avant toute lecture de fichier");
    }

    private static void reportRedactsPrivateIdentifiersAndContent() {
        SessionJournal privateJournal = journal("session-user-private-identifier", 6L,
                "paris-2026-12-01-private.gpx", 100L);
        Map<String, RecoveryIntegrityAudit.FileFact> files = facts();
        files.put(privateJournal.file, present(90L));
        RecoveryIntegrityAudit.Report report = RecoveryIntegrityAudit.audit(input(
                privateJournal, list(privateJournal), null, null, files));
        String text = report.toRedactedText();
        check(text.contains("mode=READ_ONLY"), "rapport exportable marqué lecture seule");
        check(!text.contains(privateJournal.sessionId), "identifiant de session absent du rapport exportable");
        check(!text.contains(privateJournal.file), "nom de GPX privé absent du rapport exportable");
        check(!text.contains("content://"), "URI SAF absente du rapport exportable");
        check(!text.contains("48.8566") && !text.contains("2.3522"),
                "aucune coordonnée GPS n'est exportée");
        check(text.contains("|record=R1"),
                "les lignes utilisent une étiquette opaque locale au rapport");
        check(!text.matches("(?s).*\\|record=[0-9a-f]{12}(?:\\R|$).*"),
                "aucun hash tronqué prédictible n'est exposé comme identifiant de trace");
        check(text.split("\\|record=R1", -1).length >= 2,
                "une même clé privée conserve une étiquette cohérente au sein du rapport dédupliqué");
        check(text.contains("historical format 1–5 checkpoints and migrated legacy entries"),
                "limite des checkpoints historiques et migrations sans ancre explicitement documentée");
        check(text.contains("Format 6 checkpoints with an anchor are checked against the exact current source prefix"),
                "vérification des ancres présentes au format 6 explicitement documentée");
        check(text.contains("not a MAC"),
                "le rapport distingue une empreinte d'intégrité d'une authentification cryptographique");
    }

    private static RecoveryIntegrityAudit.Input input(SessionJournal current,
            List<SessionJournal> recoveries,
            List<RecoveryPublicationRegistry.Entry> publications,
            List<RecoveryRetentionRegistry.Entry> retentions,
            Map<String, RecoveryIntegrityAudit.FileFact> files) {
        return new RecoveryIntegrityAudit.Input(1_701_000_000_000L,
                state(RecoveryIntegrityAudit.StoreHealth.READABLE),
                state(RecoveryIntegrityAudit.StoreHealth.READABLE),
                state(RecoveryIntegrityAudit.StoreHealth.READABLE),
                state(RecoveryIntegrityAudit.StoreHealth.READABLE),
                current, recoveries, publications, retentions, files, false, true);
    }

    private static RecoveryIntegrityAudit.StoreState state(RecoveryIntegrityAudit.StoreHealth health) {
        return new RecoveryIntegrityAudit.StoreState(health, false, false);
    }

    private static SessionJournal journal(String sessionId, long generation, String file, long length) {
        SessionJournal journal = SessionJournal.of(sessionId, true, 1_700_000_000_000L,
                1_700_000_000_100L, true, false, 8L, 0, 8L, 0, file, length, generation);
        journal.revision = 3L;
        return journal;
    }

    private static Map<String, RecoveryIntegrityAudit.FileFact> facts() { return new HashMap<>(); }
    private static RecoveryIntegrityAudit.FileFact present(long length) {
        return new RecoveryIntegrityAudit.FileFact(RecoveryIntegrityAudit.FileStatus.PRESENT, length);
    }
    private static List<SessionJournal> list(SessionJournal... values) {
        List<SessionJournal> result = new ArrayList<>();
        for (SessionJournal value : values) result.add(value);
        return result;
    }
    private static List<RecoveryPublicationRegistry.Entry> list(RecoveryPublicationRegistry.Entry value) {
        List<RecoveryPublicationRegistry.Entry> result = new ArrayList<>(); result.add(value); return result;
    }
    private static List<RecoveryRetentionRegistry.Entry> list(RecoveryRetentionRegistry.Entry value) {
        List<RecoveryRetentionRegistry.Entry> result = new ArrayList<>(); result.add(value); return result;
    }
    private static int count(RecoveryIntegrityAudit.Report report, RecoveryIntegrityAudit.Code code) {
        int result = 0;
        for (RecoveryIntegrityAudit.Finding value : report.findings) if (value.code == code) result++;
        return result;
    }

    private static boolean has(RecoveryIntegrityAudit.Report report, RecoveryIntegrityAudit.Code code) {
        return finding(report, code) != null;
    }
    private static RecoveryIntegrityAudit.Finding finding(RecoveryIntegrityAudit.Report report,
                                                            RecoveryIntegrityAudit.Code code) {
        for (RecoveryIntegrityAudit.Finding value : report.findings) if (value.code == code) return value;
        return null;
    }
    private static final class TestContext extends Context {
        private final File internal;
        private final File external;
        private final File cache;
        TestContext(File internal, File external) {
            this(internal, external, new File(internal, "cache"));
        }
        TestContext(File internal, File external, File cache) {
            this.internal = internal;
            this.external = external;
            this.cache = cache;
        }
        @Override public File getFilesDir() { return internal; }
        @Override public File getCacheDir() { return cache; }
        @Override public File getExternalFilesDir(String type) { return external; }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }

    private static String sha256(byte[] bytes, int length) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        digest.update(bytes, 0, length);
        return GpxPrefixDigestOutputStream.toLowerHex(digest.digest());
    }

    private static String repeat(char value, int length) {
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) out.append(value);
        return out.toString();
    }
    private static void check(boolean condition, String label) {
        if (condition) passed++; else { failed++; System.out.println("ECHEC : " + label); }
    }
}
