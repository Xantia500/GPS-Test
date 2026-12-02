package com.example.gpstest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Audit pure-Java, strictement non destructif, des relations entre journal de
 * session, index de récupération, transactions SAF, conservation et fichiers.
 *
 * L'audit ne répare rien et ne considère jamais un compteur de points comme
 * une preuve de durabilité. Les noms, URI SAF, chemins et contenus GPX ne sont
 * jamais inclus dans le rapport exportable : seules des étiquettes opaques, locales au rapport,
 * sont exposées.
 */
public final class RecoveryIntegrityAudit {
    public enum Severity { INFO, WARNING, ERROR }

    public enum StoreHealth { MISSING, READABLE, UNREADABLE, PENDING_ONLY }

    public enum FileStatus { PRESENT, MISSING, NOT_REGULAR, NOT_READABLE,
        OUTSIDE_ROOT, DIRECTORY_UNAVAILABLE, CHECK_FAILED }

    public enum Code {
        JOURNAL_UNREADABLE,
        RECOVERY_REGISTRY_UNREADABLE,
        PUBLICATION_REGISTRY_UNREADABLE,
        RETENTION_REGISTRY_UNREADABLE,
        JOURNAL_PENDING_ATOMIC_WRITE,
        RECOVERY_PENDING_ATOMIC_WRITE,
        PUBLICATION_PENDING_ATOMIC_WRITE,
        RETENTION_PENDING_ATOMIC_WRITE,
        CURRENT_SESSION_NOT_INDEXED,
        CURRENT_JOURNAL_BEHIND_RECOVERY_INDEX,
        CURRENT_JOURNAL_AHEAD_OF_RECOVERY_INDEX,
        RECOVERY_SOURCE_MISSING,
        RECOVERY_SOURCE_NOT_REGULAR,
        RECOVERY_SOURCE_NOT_READABLE,
        RECOVERY_CHECKPOINT_BEYOND_EOF,
        RECOVERY_CHECKPOINT_MISSING,
        CHECKPOINT_HASH_UNATTESTED,
        CHECKPOINT_HASH_UNVERIFIABLE,
        CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET,
        CHECKPOINT_HASH_MISMATCH,
        CHECKPOINT_ANCHOR_DIVERGENCE,
        DUPLICATE_RECOVERY_SEGMENT,
        SOURCE_FILE_CLAIMED_BY_MULTIPLE_SEGMENTS,
        PUBLICATION_WITHOUT_RECOVERY_ENTRY,
        PUBLICATION_COPY_MISSING,
        PUBLICATION_COPY_NOT_REGULAR,
        PUBLICATION_COPY_NOT_READABLE,
        PUBLICATION_COPY_LENGTH_MISMATCH,
        DUPLICATE_PUBLICATION_COPY,
        RETENTION_COPY_MISSING,
        RETENTION_COPY_NOT_REGULAR,
        RETENTION_COPY_NOT_READABLE,
        RETENTION_COPY_LENGTH_MISMATCH,
        DUPLICATE_RETENTION_COPY,
        PUBLICATION_RETENTION_METADATA_CONFLICT,
        FILE_AUDIT_UNAVAILABLE,
        LEGACY_JOURNAL_USED
    }

    public static final class StoreState {
        public final StoreHealth health;
        public final boolean backupPresent;
        public final boolean newFilePresent;

        public StoreState(StoreHealth health, boolean backupPresent, boolean newFilePresent) {
            this.health = health == null ? StoreHealth.UNREADABLE : health;
            this.backupPresent = backupPresent;
            this.newFilePresent = newFilePresent;
        }

        public static StoreState missing() {
            return new StoreState(StoreHealth.MISSING, false, false);
        }
    }

    /** Métadonnées de fichier uniquement ; aucun chemin n'est conservé. */
    public static final class FileFact {
        public final FileStatus status;
        public final long lengthBytes;
        /** SHA-256 of the checkpoint prefix, empty when not computed. */
        public final String checkpointPrefixSha256;
        /** Actual bytes read for this digest during this audit. */
        public final long checkpointBytesHashed;
        /** True when a valid anchor was not read because the global audit budget was exhausted. */
        public final boolean checkpointHashSkippedByBudget;

        public FileFact(FileStatus status, long lengthBytes) {
            this(status, lengthBytes, "", 0L, false);
        }

        public FileFact(FileStatus status, long lengthBytes, String checkpointPrefixSha256) {
            this(status, lengthBytes, checkpointPrefixSha256, 0L, false);
        }

        public FileFact(FileStatus status, long lengthBytes, String checkpointPrefixSha256,
                        long checkpointBytesHashed, boolean checkpointHashSkippedByBudget) {
            this.status = status == null ? FileStatus.CHECK_FAILED : status;
            this.lengthBytes = Math.max(-1L, lengthBytes);
            this.checkpointPrefixSha256 = checkpointPrefixSha256 == null
                    ? "" : checkpointPrefixSha256;
            this.checkpointBytesHashed = Math.max(0L, checkpointBytesHashed);
            this.checkpointHashSkippedByBudget = checkpointHashSkippedByBudget;
        }
    }

    public static final class Input {
        public final long capturedAtMs;
        public final StoreState journalStore;
        public final StoreState recoveryStore;
        public final StoreState publicationStore;
        public final StoreState retentionStore;
        public final SessionJournal currentJournal;
        public final List<SessionJournal> recoveries;
        public final List<RecoveryPublicationRegistry.Entry> publications;
        public final List<RecoveryRetentionRegistry.Entry> retentions;
        public final Map<String, FileFact> files;
        public final boolean legacyJournalUsed;
        public final boolean fileDirectoryAvailable;

        public Input(long capturedAtMs,
                     StoreState journalStore, StoreState recoveryStore,
                     StoreState publicationStore, StoreState retentionStore,
                     SessionJournal currentJournal,
                     List<SessionJournal> recoveries,
                     List<RecoveryPublicationRegistry.Entry> publications,
                     List<RecoveryRetentionRegistry.Entry> retentions,
                     Map<String, FileFact> files,
                     boolean legacyJournalUsed, boolean fileDirectoryAvailable) {
            this.capturedAtMs = Math.max(0L, capturedAtMs);
            this.journalStore = journalStore == null ? StoreState.missing() : journalStore;
            this.recoveryStore = recoveryStore == null ? StoreState.missing() : recoveryStore;
            this.publicationStore = publicationStore == null ? StoreState.missing() : publicationStore;
            this.retentionStore = retentionStore == null ? StoreState.missing() : retentionStore;
            this.currentJournal = currentJournal;
            this.recoveries = immutableCopy(recoveries);
            this.publications = immutableCopy(publications);
            this.retentions = immutableCopy(retentions);
            this.files = Collections.unmodifiableMap(files == null
                    ? new HashMap<>() : new HashMap<>(files));
            this.legacyJournalUsed = legacyJournalUsed;
            this.fileDirectoryAvailable = fileDirectoryAvailable;
        }

        private static <T> List<T> immutableCopy(List<T> source) {
            return Collections.unmodifiableList(source == null
                    ? new ArrayList<>() : new ArrayList<>(source));
        }
    }

    public static final class Finding {
        public final Code code;
        public final Severity severity;
        public final String recordKey;
        public final long expected;
        public final long actual;

        private Finding(Code code, Severity severity, String recordKey,
                        long expected, long actual) {
            this.code = code;
            this.severity = severity;
            this.recordKey = recordKey == null ? "" : recordKey;
            this.expected = expected;
            this.actual = actual;
        }
    }

    public static final class Report {
        public final long capturedAtMs;
        public final List<Finding> findings;
        public final int infoCount;
        public final int warningCount;
        public final int errorCount;
        public final int recoveryCount;
        public final int publicationCount;
        public final int retentionCount;
        public final boolean readOnly;
        public final boolean legacyJournalUsed;
        /** Total prefix bytes actually read for checkpoint verification. */
        public final long checkpointHashBytesRead;
        /** Number of files whose anchored checkpoint hash was deferred by the audit I/O budget. */
        public final int checkpointHashesDeferred;

        private Report(Input input, List<Finding> findings) {
            capturedAtMs = input.capturedAtMs;
            this.findings = Collections.unmodifiableList(new ArrayList<>(findings));
            int info = 0, warning = 0, error = 0;
            for (Finding finding : findings) {
                if (finding.severity == Severity.INFO) info++;
                else if (finding.severity == Severity.WARNING) warning++;
                else error++;
            }
            infoCount = info;
            warningCount = warning;
            errorCount = error;
            recoveryCount = input.recoveries.size();
            publicationCount = input.publications.size();
            retentionCount = input.retentions.size();
            long hashed = 0L;
            int deferred = 0;
            for (FileFact fact : input.files.values()) {
                if (fact == null) continue;
                hashed = saturatedAdd(hashed, fact.checkpointBytesHashed);
                if (fact.checkpointHashSkippedByBudget) deferred++;
            }
            checkpointHashBytesRead = hashed;
            checkpointHashesDeferred = deferred;
            readOnly = true;
            legacyJournalUsed = input.legacyJournalUsed;
        }

        public boolean hasErrors() { return errorCount > 0; }
        public boolean isClean() { return findings.isEmpty(); }

        /** Rapport partageable sans nom de trace, chemin, URI SAF ou coordonnées. */
        public String toRedactedText() {
            StringBuilder out = new StringBuilder(1024 + findings.size() * 128);
            out.append("GPS-Test — audit d'intégrité des récupérations\n");
            out.append("schema=2\n");
            out.append("checkpointHash=RAW_SHA256_PREFIX_V1\n");
            out.append("capturedAtEpochMs=").append(capturedAtMs).append('\n');
            out.append("mode=READ_ONLY\n");
            out.append("recoveries=").append(recoveryCount).append('\n');
            out.append("publications=").append(publicationCount).append('\n');
            out.append("retentions=").append(retentionCount).append('\n');
            out.append("checkpointHashBytesRead=").append(checkpointHashBytesRead).append('\n');
            out.append("checkpointHashesDeferred=").append(checkpointHashesDeferred).append('\n');
            out.append("info=").append(infoCount).append('\n');
            out.append("warnings=").append(warningCount).append('\n');
            out.append("errors=").append(errorCount).append('\n');
            out.append("legacyJournalUsed=").append(legacyJournalUsed).append('\n');
            out.append("\nfindings:\n");
            if (findings.isEmpty()) out.append("NONE\n");
            for (Finding finding : findings) {
                out.append(finding.severity).append('|').append(finding.code)
                        .append("|record=").append(finding.recordKey);
                if (finding.expected >= 0L) out.append("|expected=").append(finding.expected);
                if (finding.actual >= 0L) out.append("|actual=").append(finding.actual);
                out.append('\n');
            }
            out.append("\nlimitations:\n");
            out.append("- Read-only metadata audit; no file, journal or registry was changed.\n");
            out.append("- Checkpoints without a SHA-256 anchor (including historical format 1–5 checkpoints and migrated legacy entries) are explicitly reported as unattested.\n");
            out.append("- Format 6 checkpoints with an anchor are checked against the exact current source prefix; a mismatch is an integrity error.\n");
            out.append("- SHA-256 is an unkeyed integrity anchor, not a MAC: it does not authenticate an attacker able to rewrite both the GPX and private journal/registry.\n");
            out.append("- This audit reads at most 128 MiB of checkpoint prefixes in total; larger or later prefixes are deferred and reported as warnings, not treated as verified.\n");
            out.append("- The audit checks only anchored checkpoints; legacy entries without a SHA-256 anchor are not reread for a digest.\n");
            out.append("- An interrupted audit stops prefix hashing and does not produce a partial success report.\n");
            out.append("- SAF documents are not reopened by this audit; publication hashes describe the last successful publication read-back.\n");
            out.append("- FileDescriptor.sync success is not a hardware power-loss certification.\n");
            out.append("- GNSS point counters are not treated as proof of durable GPX bytes.\n");
            out.append("- Registry reads are best-effort snapshots and may overlap a concurrent write.\n");
            return out.toString();
        }


    }

    private final Input input;
    private final ArrayList<Finding> findings = new ArrayList<>();
    // Labels éphémères propres à ce rapport : évite le hash court prédictible d'un nom de fichier.
    private final Map<String, String> redactedKeys = new HashMap<>();
    private int nextRedactedKey = 1;

    private RecoveryIntegrityAudit(Input input) { this.input = input; }

    public static Report audit(Input input) {
        if (input == null) {
            Input empty = new Input(0L, StoreState.missing(), StoreState.missing(),
                    StoreState.missing(), StoreState.missing(), null,
                    null, null, null, null, false, false);
            ArrayList<Finding> values = new ArrayList<>();
            values.add(new Finding(Code.FILE_AUDIT_UNAVAILABLE, Severity.ERROR, "", -1L, -1L));
            return new Report(empty, values);
        }
        RecoveryIntegrityAudit audit = new RecoveryIntegrityAudit(input);
        audit.inspectStores();
        audit.inspectRecoveries();
        audit.inspectPublications();
        audit.inspectRetentions();
        audit.inspectCrossRegistryRelations();
        Report report = new Report(input, audit.findings);
        return report;
    }

    private void inspectStores() {
        store(Code.JOURNAL_UNREADABLE, Code.JOURNAL_PENDING_ATOMIC_WRITE, input.journalStore, "journal");
        store(Code.RECOVERY_REGISTRY_UNREADABLE, Code.RECOVERY_PENDING_ATOMIC_WRITE, input.recoveryStore, "recovery");
        store(Code.PUBLICATION_REGISTRY_UNREADABLE, Code.PUBLICATION_PENDING_ATOMIC_WRITE, input.publicationStore, "publication");
        store(Code.RETENTION_REGISTRY_UNREADABLE, Code.RETENTION_PENDING_ATOMIC_WRITE, input.retentionStore, "retention");
        if (!input.fileDirectoryAvailable) add(Code.FILE_AUDIT_UNAVAILABLE, Severity.WARNING, "files", -1L, -1L);
        if (input.legacyJournalUsed) add(Code.LEGACY_JOURNAL_USED, Severity.INFO, "legacy-journal", -1L, -1L);
    }

    private void store(Code unreadable, Code pending, StoreState state, String key) {
        if (state.health == StoreHealth.UNREADABLE) {
            add(unreadable, Severity.ERROR, key, -1L, -1L);
        } else if (state.health == StoreHealth.PENDING_ONLY
                || state.backupPresent || state.newFilePresent) {
            add(pending, Severity.WARNING, key, -1L, -1L);
        }
    }

    private void inspectRecoveries() {
        Set<String> segmentKeys = new HashSet<>();
        Map<String, String> sourceOwners = new HashMap<>();
        for (SessionJournal entry : input.recoveries) {
            if (entry == null) continue;
            String key = segmentKey(entry.sessionId, entry.segmentGeneration);
            if (!segmentKeys.add(key)) add(Code.DUPLICATE_RECOVERY_SEGMENT, Severity.ERROR,
                    redactedKey(key), -1L, -1L);
            String owner = sourceOwners.put(entry.file, key);
            if (owner != null && !owner.equals(key)) add(Code.SOURCE_FILE_CLAIMED_BY_MULTIPLE_SEGMENTS,
                    Severity.ERROR, redactedKey(entry.file), -1L, -1L);
            inspectSource(entry, key);
        }

        SessionJournal current = input.currentJournal;
        boolean recoveryIndexReadable = input.recoveryStore.health == StoreHealth.READABLE
                || input.recoveryStore.health == StoreHealth.MISSING;
        if (RecoveryRegistry.isEligible(current)) {
            if (recoveryIndexReadable) {
                SessionJournal indexed = findRecovery(current);
                if (indexed == null) {
                    add(Code.CURRENT_SESSION_NOT_INDEXED, Severity.ERROR,
                            redactedKey(segmentKey(current.sessionId, current.segmentGeneration)),
                            current.safeLengthBytes, -1L);
                } else if (!current.file.equals(indexed.file)) {
                    add(Code.CURRENT_SESSION_NOT_INDEXED, Severity.ERROR,
                            redactedKey(segmentKey(current.sessionId, current.segmentGeneration)),
                            current.safeLengthBytes, indexed.safeLengthBytes);
                } else if (indexed.safeLengthBytes < current.safeLengthBytes) {
                    add(Code.CURRENT_JOURNAL_AHEAD_OF_RECOVERY_INDEX, Severity.ERROR,
                            redactedKey(segmentKey(current.sessionId, current.segmentGeneration)),
                            current.safeLengthBytes, indexed.safeLengthBytes);
                } else if (indexed.safeLengthBytes > current.safeLengthBytes) {
                    add(Code.CURRENT_JOURNAL_BEHIND_RECOVERY_INDEX, Severity.INFO,
                            redactedKey(segmentKey(current.sessionId, current.segmentGeneration)),
                            indexed.safeLengthBytes, current.safeLengthBytes);
                } else if (current.safeLengthBytes == indexed.safeLengthBytes
                        && !current.safePrefixSha256.isEmpty()
                        && !indexed.safePrefixSha256.isEmpty()
                        && !current.safePrefixSha256.equals(indexed.safePrefixSha256)) {
                    add(Code.CHECKPOINT_ANCHOR_DIVERGENCE, Severity.ERROR,
                            redactedKey(segmentKey(current.sessionId, current.segmentGeneration)),
                            current.safeLengthBytes, indexed.safeLengthBytes);
                }
            }
            inspectSource(current, segmentKey(current.sessionId, current.segmentGeneration));
        } else if (current != null && current.dirty && current.recording
                && current.safeLengthBytes == 0L) {
            add(Code.RECOVERY_CHECKPOINT_MISSING, Severity.WARNING,
                    redactedKey(segmentKey(current.sessionId, current.segmentGeneration)), 1L, 0L);
        }
    }

    private SessionJournal findRecovery(SessionJournal current) {
        for (SessionJournal entry : input.recoveries) {
            if (entry != null && current.sessionId.equals(entry.sessionId)
                    && current.segmentGeneration == entry.segmentGeneration) return entry;
        }
        return null;
    }

    private void inspectSource(SessionJournal entry, String key) {
        if (entry.file == null || entry.file.isEmpty()) return;
        FileFact fact = input.files.get(entry.file);
        if (fact == null) {
            add(Code.RECOVERY_SOURCE_MISSING, Severity.WARNING, redactedKey(entry.file), -1L, -1L);
            return;
        }
        switch (fact.status) {
            case MISSING:
                add(Code.RECOVERY_SOURCE_MISSING, Severity.WARNING, redactedKey(entry.file), -1L, -1L);
                return;
            case NOT_REGULAR:
            case OUTSIDE_ROOT:
                add(Code.RECOVERY_SOURCE_NOT_REGULAR, Severity.ERROR, redactedKey(entry.file), -1L, -1L);
                return;
            case NOT_READABLE:
                add(Code.RECOVERY_SOURCE_NOT_READABLE, Severity.ERROR, redactedKey(entry.file), -1L, -1L);
                return;
            case DIRECTORY_UNAVAILABLE:
            case CHECK_FAILED:
                add(Code.FILE_AUDIT_UNAVAILABLE, Severity.WARNING, redactedKey(entry.file), -1L, -1L);
                return;
            case PRESENT:
                break;
        }
        if (entry.safeLengthBytes <= 0L) {
            add(Code.RECOVERY_CHECKPOINT_MISSING, Severity.WARNING, redactedKey(entry.file), 1L, 0L);
        } else if (entry.safeLengthBytes > fact.lengthBytes) {
            add(Code.RECOVERY_CHECKPOINT_BEYOND_EOF, Severity.ERROR, redactedKey(entry.file),
                    entry.safeLengthBytes, fact.lengthBytes);
        } else if (entry.safePrefixSha256.isEmpty()) {
            add(Code.CHECKPOINT_HASH_UNATTESTED, Severity.WARNING,
                    redactedKey(entry.file), entry.safeLengthBytes, -1L);
        } else if (fact.checkpointHashSkippedByBudget) {
            add(Code.CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET, Severity.WARNING,
                    redactedKey(entry.file), entry.safeLengthBytes, -1L);
        } else if (fact.checkpointPrefixSha256.isEmpty()) {
            add(Code.CHECKPOINT_HASH_UNVERIFIABLE, Severity.WARNING,
                    redactedKey(entry.file), entry.safeLengthBytes, -1L);
        } else if (!entry.safePrefixSha256.equals(fact.checkpointPrefixSha256)) {
            add(Code.CHECKPOINT_HASH_MISMATCH, Severity.ERROR,
                    redactedKey(entry.file), entry.safeLengthBytes, -1L);
        }
    }

    private void inspectPublications() {
        Map<String, String> recoveredOwners = new HashMap<>();
        for (RecoveryPublicationRegistry.Entry entry : input.publications) {
            if (entry == null) continue;
            String key = segmentKey(entry.sessionId, entry.segmentGeneration);
            boolean linked = false;
            for (SessionJournal recovery : input.recoveries) {
                if (recovery != null && entry.sessionId.equals(recovery.sessionId)
                        && entry.segmentGeneration == recovery.segmentGeneration
                        && entry.sourceName.equals(recovery.file)) {
                    linked = true;
                    break;
                }
            }
            if (!linked && (input.recoveryStore.health == StoreHealth.READABLE
                    || input.recoveryStore.health == StoreHealth.MISSING)) {
                add(Code.PUBLICATION_WITHOUT_RECOVERY_ENTRY, Severity.WARNING,
                        redactedKey(key), -1L, -1L);
            }
            String old = recoveredOwners.put(entry.recoveredName, entry.publicationId);
            if (old != null && !old.equals(entry.publicationId))
                add(Code.DUPLICATE_PUBLICATION_COPY, Severity.ERROR,
                        redactedKey(entry.recoveredName), -1L, -1L);
            inspectRecoveredFile(entry.recoveredName, entry.sourceLength,
                    Code.PUBLICATION_COPY_MISSING, Code.PUBLICATION_COPY_NOT_REGULAR,
                    Code.PUBLICATION_COPY_NOT_READABLE, Code.PUBLICATION_COPY_LENGTH_MISMATCH);
        }
    }

    private void inspectRetentions() {
        Map<String, String> recoveredOwners = new HashMap<>();
        for (RecoveryRetentionRegistry.Entry entry : input.retentions) {
            if (entry == null) continue;
            String old = recoveredOwners.put(entry.recoveredName, entry.publicationId);
            if (old != null && !old.equals(entry.publicationId))
                add(Code.DUPLICATE_RETENTION_COPY, Severity.ERROR,
                        redactedKey(entry.recoveredName), -1L, -1L);
            inspectRecoveredFile(entry.recoveredName, entry.recoveredLengthBytes,
                    Code.RETENTION_COPY_MISSING, Code.RETENTION_COPY_NOT_REGULAR,
                    Code.RETENTION_COPY_NOT_READABLE, Code.RETENTION_COPY_LENGTH_MISMATCH);
        }
    }

    private void inspectRecoveredFile(String name, long expectedLength,
                                      Code missing, Code notRegular, Code notReadable, Code mismatch) {
        FileFact fact = input.files.get(name);
        if (fact == null || fact.status == FileStatus.MISSING) {
            add(missing, Severity.WARNING, redactedKey(name), expectedLength, -1L);
        } else if (fact.status == FileStatus.NOT_REGULAR || fact.status == FileStatus.OUTSIDE_ROOT) {
            add(notRegular, Severity.ERROR, redactedKey(name), expectedLength, -1L);
        } else if (fact.status == FileStatus.NOT_READABLE) {
            add(notReadable, Severity.ERROR, redactedKey(name), expectedLength, -1L);
        } else if (fact.status != FileStatus.PRESENT) {
            add(Code.FILE_AUDIT_UNAVAILABLE, Severity.WARNING, redactedKey(name), -1L, -1L);
        } else if (fact.lengthBytes != expectedLength) {
            add(mismatch, Severity.ERROR, redactedKey(name), expectedLength, fact.lengthBytes);
        }
    }

    private void inspectCrossRegistryRelations() {
        for (RecoveryRetentionRegistry.Entry retention : input.retentions) {
            for (RecoveryPublicationRegistry.Entry publication : input.publications) {
                if (!retention.publicationId.equals(publication.publicationId)) continue;
                boolean same = retention.sessionId.equals(publication.sessionId)
                        && retention.segmentGeneration == publication.segmentGeneration
                        && retention.sourceName.equals(publication.sourceName)
                        && retention.recoveredName.equals(publication.recoveredName)
                        && retention.recoveredLengthBytes == publication.sourceLength
                        && retention.sha256.equals(publication.sha256)
                        && retention.treeUri.equals(publication.treeUri)
                        && retention.documentUri.equals(publication.documentUri)
                        && retention.displayName.equals(publication.displayName)
                        && publication.state == RecoveryPublicationRegistry.State.VERIFIED;
                if (!same) add(Code.PUBLICATION_RETENTION_METADATA_CONFLICT, Severity.ERROR,
                        redactedKey(retention.publicationId), -1L, -1L);
            }
        }
    }

    private static long saturatedAdd(long left, long right) {
        if (right <= 0L) return left;
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private void add(Code code, Severity severity, String key, long expected, long actual) {
        // Le journal courant et le registre de récupération peuvent décrire le
        // même segment. Ne pas dupliquer exactement le même constat dans le rapport.
        for (Finding existing : findings) {
            if (existing.code == code && existing.severity == severity
                    && existing.recordKey.equals(key)
                    && existing.expected == expected && existing.actual == actual) return;
        }
        findings.add(new Finding(code, severity, key, expected, actual));
    }

    private static String segmentKey(String sessionId, long generation) {
        return String.valueOf(sessionId) + ":" + generation;
    }

    private String redactedKey(String value) {
        if (value == null || value.isEmpty()) return "-";
        String existing = redactedKeys.get(value);
        if (existing != null) return existing;
        String label = "R" + nextRedactedKey++;
        redactedKeys.put(value, label);
        return label;
    }
}
