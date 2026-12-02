#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Vérifie le contrat de bout en bout des ancres SHA-256 des checkpoints GPX."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
DIGEST = (JAVA / "GpxPrefixDigestOutputStream.java").read_text(encoding="utf-8")
CHECKPOINT = (JAVA / "GpxCheckpoint.java").read_text(encoding="utf-8")
JOURNAL = (JAVA / "SessionJournal.java").read_text(encoding="utf-8")
REGISTRY = (JAVA / "RecoveryRegistry.java").read_text(encoding="utf-8")
STORE = (JAVA / "SessionStore.java").read_text(encoding="utf-8")
TRACKING = (JAVA / "TrackingService.java").read_text(encoding="utf-8")
RECOVERY = (JAVA / "GpxRecovery.java").read_text(encoding="utf-8")
WORKFLOW_LOGIC = (JAVA / "GpxRecoveryWorkflow.java").read_text(encoding="utf-8")
AUDIT = (JAVA / "RecoveryIntegrityAudit.java").read_text(encoding="utf-8")
READER = (JAVA / "RecoveryIntegrityAuditReader.java").read_text(encoding="utf-8")
TESTS = {
    name: (ROOT / "tests" / name).read_text(encoding="utf-8")
    for name in [
        "GpxPrefixDigestOutputStreamTest.java", "GpxRecoveryTest.java",
        "SessionJournalTest.java", "SessionStoreTest.java",
        "RecoveryRegistryTest.java", "RecoveryIntegrityAuditTest.java",
    ]
}
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
checks = []

def check(name, condition):
    checks.append((name, bool(condition)))

# Streaming digest: exact bytes after successful writes; no digest reset at snapshot.
write_int = DIGEST.split("@Override public void write(int value)", 1)[1].split("@Override public void write(byte[]", 1)[0]
write_array = DIGEST.split("@Override public void write(byte[]", 1)[1].split("long bytesWritten()", 1)[0]
check("single-byte digest updates only after output write succeeds", write_int.index("out.write(value)") < write_int.index("digest.update((byte) value)"))
check("array digest updates only after output write succeeds", write_array.index("out.write(bytes, offset, length)") < write_array.index("digest.update(bytes, offset, length)"))
check("stream counts UTF-8 bytes with overflow protection", "checkedAdd(bytesWritten, length)" in write_array and "checkedAdd(bytesWritten, 1L)" in write_int)
check("checkpoint snapshot requires exact stream and file length", "bytesWritten != expectedLength" in DIGEST and "file.length() != expectedLength" in DIGEST)
check("digest clone capability is cached once per stream", "DEFAULT_CLONER = source -> (MessageDigest) source.clone()" in DIGEST and "cloner.cloneDigest(digest)" in DIGEST and "cloneCapabilityKnown" in DIGEST and "digest.reset()" not in DIGEST)
check("provider fallback rereads only the exact prefix with bounded memory",
      "sha256PrefixDetailed(file, expectedLength," in DIGEST
      and "observer.onBytesRead(count)" in DIGEST
      and "byte[] buffer = new byte[32 * 1024]" in DIGEST
      and "Math.min((long) buffer.length, remaining)" in DIGEST
      and "remaining -= count" in DIGEST)
check("snapshot diagnostics count provider strategy, fallback bytes and elapsed time", all(x in DIGEST for x in ["fallbackSnapshotCount", "fallbackBytesRead", "System.nanoTime()", "performanceSnapshot()", "GpxDigestPerformanceSnapshot"]))
check("SHA-256 representation is canonical lowercase hexadecimal", "value.length() != 64" in DIGEST and "ch >= 'a' && ch <= 'f'" in DIGEST)

# Android integration: checkpoint only after flush + fd sync + digest snapshot.
segment_method = TRACKING.split("private void syncSegmentAndCheckpoint(RecordingSegment segment)", 1)[1].split("/** Enregistre l'association du segment", 1)[0]
check("GPX writer is wrapped at creation with the digest stream", "new GpxPrefixDigestOutputStream(output)" in TRACKING and "StandardCharsets.UTF_8" in TRACKING)
check("checkpoint order is flush then FileDescriptor.sync then SHA snapshot", segment_method.index("segment.writer.flush()") < segment_method.index("segment.output.getFD().sync()") < segment_method.index("snapshotSha256(segment.file, length)"))
check("failed sync returns before advancing the checkpoint", segment_method.index("catch (java.io.IOException syncError)") < segment_method.index("segment.checkpoint.advance") and "return;" in segment_method.split("catch (java.io.IOException syncError)", 1)[1].split("long length", 1)[0])
check("checkpoint persists the digest together with exact byte length", "segment.checkpoint.advance(segment.file.getName(), length, prefixSha256)" in segment_method and "queueSegmentCheckpoint(segment, length, prefixSha256)" in segment_method)
check("checkpoint task uses the SHA-aware SessionStore overload", "name, length, prefixSha256" in TRACKING and "SessionStore.updateCheckpoint" in TRACKING)

# Durable data model and migration.
check("session journal uses format 6", "FORMAT_VERSION = 6" in JOURNAL)
check("format 6 persists the checkpoint hash and explicit integrity marker",
      'append("safePrefixSha256=")' in JOURNAL and 'append("checkpointIntegrity=")' in JOURNAL)
check("format 6 requires hash plus integrity marker while legacy formats remain parseable",
      "format >= 6 && (!sawCheckpointLength || !sawCheckpointHash" in JOURNAL
      and "!sawCheckpointIntegrity || invalidCheckpointIntegrity" in JOURNAL
      and "format < 6 && (sawCheckpointHash || sawCheckpointIntegrity)" in JOURNAL
      and "format > FORMAT_VERSION" in JOURNAL)
check("explicit marker rejects erased hash, NONE positive offset and malformed states",
      all(x in JOURNAL for x in ["CHECKPOINT_INTEGRITY_NONE", "CHECKPOINT_INTEGRITY_SHA256",
                                 "CHECKPOINT_INTEGRITY_LEGACY", "hasConsistentCheckpointIntegrityState()"])
      and all(x in TESTS["SessionJournalTest.java"] for x in ["stripped-hash", "wrong-status", "downgrade"]))
check("malformed hashes, negative/malformed lengths and inconsistent zero-length checkpoints are rejected",
      "invalidCheckpointHash" in JOURNAL and "invalidCheckpointLength" in JOURNAL
      and "safeLengthBytes <= 0L" in JOURNAL and "return null" in JOURNAL
      and "format >= 6 && (!sawCheckpointLength" in JOURNAL
      and "negative-checkpoint" in TESTS["SessionJournalTest.java"]
      and "missing-length" in TESTS["SessionJournalTest.java"])
check("journal exposes attestation status and honest legacy wording", "isCheckpointIntegrityAttested()" in JOURNAL and "checkpoint historique non attesté" in JOURNAL)
check("factory rejects a malformed supplied anchor instead of silently downgrading", "throw new IllegalArgumentException(\"Ancre SHA-256 de checkpoint invalide\")" in JOURNAL and "malformedFactoryRejected" in TESTS["SessionJournalTest.java"])
check("checkpoint refuses hash conflict at same length and unauthenticated advance after anchor", "!safePrefixSha256.equals(sha256)" in CHECKPOINT and "byteLength > safeLengthBytes && !safePrefixSha256.isEmpty()" in CHECKPOINT)
check("recovery registry serializes and preserves monotonic checkpoint hashes", "safePrefixSha256" in REGISTRY and "incoming.safePrefixSha256.isEmpty()" in REGISTRY and "!current.safePrefixSha256.equals(incoming.safePrefixSha256)" in REGISTRY)
check("recovery registry refuses inconsistent explicit integrity marker states",
      "journal.hasConsistentCheckpointIntegrityState()" in REGISTRY and "malformedAnchorState" in TESTS["RecoveryRegistryTest.java"])
check("anchored recovery entry cannot be removed through legacy no-hash overload",
      "boolean anchorMatches = entry.safePrefixSha256.isEmpty()" in REGISTRY
      and "l'ancienne API sans SHA" in TESTS["RecoveryRegistryTest.java"])
check("SessionStore rejects malformed and conflicting checkpoint anchors", "isSha256(sha256)" in STORE and "!current.safePrefixSha256.equals(sha256)" in STORE)
check("SessionStore writes recovery index before current journal", STORE.index("upsertRecoveryLocked(ctx, current)") < STORE.index("writeLocked(ctx, current)") )

# Recovery verification before XML validation or publication.
recover_method = RECOVERY.split("private static Result recoverLocked", 1)[1].split("private static String copyPrefix", 1)[0]
check("recovery validates the persisted hash shape", "isSha256(expectedPrefixSha256)" in recover_method and "Status.INVALID_ARGUMENT" in recover_method)
check("recovery hashes copied prefix and rejects mismatch before XML parse", recover_method.index("copyPrefix(source, temp, checkpoint)") < recover_method.index("Status.CHECKPOINT_HASH_MISMATCH") < recover_method.index("isCompleteGpx(temp)"))
check("hash mismatch never publishes or modifies source", "Aucune copie n'a été publiée" in recover_method and "temp.renameTo(target)" in recover_method)
check("legacy recovery remains explicit and reports no verified anchor", 'return recover(directory, sourceName, safeLengthBytes, "")' in RECOVERY and "checkpointHashAvailable" in RECOVERY and "checkpointHashVerified" in RECOVERY)
check("workflow passes persisted journal hash into recovery", "expected.file, expected.safeLengthBytes, expected.safePrefixSha256" in WORKFLOW_LOGIC)

# Global read-only audit verifies anchor against exact source prefix.
check("integrity audit distinguishes mismatch, unattested and unverifiable", all(x in AUDIT for x in ["CHECKPOINT_HASH_MISMATCH", "CHECKPOINT_HASH_UNATTESTED", "CHECKPOINT_HASH_UNVERIFIABLE"]))
check("report documents SHA-256 threat model and bounded audit I/O", "not a MAC" in AUDIT and "128 MiB of checkpoint prefixes in total" in AUDIT and "deferred and reported as warnings" in AUDIT)
check("registry anchor divergence is an explicit finding", "CHECKPOINT_ANCHOR_DIVERGENCE" in AUDIT and "indexed.safePrefixSha256" in AUDIT)
check("reader hashes only unambiguous anchored checkpoint prefixes within a global budget", "CheckpointRequest" in READER and "old.lengthBytes = -1L" in READER and "old.hashRequired |= hashRequired" in READER and "budget.canRead(checkpointLength)" in READER and "sha256PrefixForAudit(candidate, checkpointLength, budget)" in READER)
check("reader does not hash unanchored legacy entries and can be interrupted", "GpxPrefixDigestOutputStream.isSha256(journal.safePrefixSha256)" in READER and "InterruptedIOException" in READER and "ensureNotInterrupted()" in READER)
check("integrity reader remains read-only", "new FileOutputStream" not in READER and ".delete()" not in READER and "new AtomicFile(" not in READER)

# Regression and CI wiring.
check("stream test validates known SHA-256, rolling snapshots and forced provider fallback", all(x in TESTS["GpxPrefixDigestOutputStreamTest.java"] for x in ["ba7816bf", "abcdef", "snapshot n'a pas réinitialisé", "provider simulé non clonable", "fallbackBytesRead == 9L", "cloneAttempts.get() == 1"]))
check("recovery test covers tampered same-length prefix and legacy", all(x in TESTS["GpxRecoveryTest.java"] for x in ["CHECKPOINT_HASH_MISMATCH", "checkpointHashAvailable", "checkpointHashVerified"]))
check("format tests cover v6 roundtrip, v5 legacy and marker stripping", all(x in TESTS["SessionJournalTest.java"] for x in ["format 6", "format 5", "safePrefixSha256", "checkpointIntegrity=SHA256", "LEGACY_UNATTESTED"]))
check("store and registry tests cover anchor monotonicity", "attested-store" in TESTS["SessionStoreTest.java"] and "anchor-session" in TESTS["RecoveryRegistryTest.java"])
check("audit tests cover mismatch, legacy unattested and registry divergence", all(x in TESTS["RecoveryIntegrityAuditTest.java"] for x in ["CHECKPOINT_HASH_MISMATCH", "CHECKPOINT_HASH_UNATTESTED", "CHECKPOINT_ANCHOR_DIVERGENCE"]))
check("CI invokes the checkpoint SHA-256 verifier", "tools/verify_checkpoint_sha256.py" in WORKFLOW)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("OK  " if ok else "FAIL") + name)
print(f"TOTAL: {len(checks)} contrôles, {len(checks) - len(failed)} réussis, {len(failed)} échec(s).")
if failed:
    raise SystemExit(1)
