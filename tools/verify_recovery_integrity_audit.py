#!/usr/bin/env python3
"""Contrat statique du diagnostic croisé non destructif des récupérations GPX."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
REQUIRED_FILES = {
    "RecoveryIntegrityAudit.java": JAVA / "RecoveryIntegrityAudit.java",
    "RecoveryIntegrityAuditReader.java": JAVA / "RecoveryIntegrityAuditReader.java",
    "IntegrityAuditExporter.java": JAVA / "IntegrityAuditExporter.java",
    "RecoveryManagementActivity.java": JAVA / "RecoveryManagementActivity.java",
    "RecoveryIntegrityAuditTest.java": ROOT / "tests/RecoveryIntegrityAuditTest.java",
    "IntegrityAuditExporterTest.java": ROOT / "tests/IntegrityAuditExporterTest.java",
    "android-build.yml": ROOT / ".github/workflows/android-build.yml",
    "activity_recovery_management.xml": ROOT / "app/src/main/res/layout/activity_recovery_management.xml",
    "file_paths.xml": ROOT / "app/src/main/res/xml/file_paths.xml",
    "strings.xml": ROOT / "app/src/main/res/values/strings.xml",
}
missing = [label for label, path in REQUIRED_FILES.items() if not path.is_file()]
if missing:
    print("ERREUR : intégration de l'audit d'intégrité GPX incomplète.")
    for label in missing:
        print(f"  - fichier requis absent : {label}")
    print("Appliquer le correctif de réalignement de l'audit GPX à la racine du dépôt, puis relancer ce contrôle.")
    raise SystemExit(2)
MODEL = (JAVA / "RecoveryIntegrityAudit.java").read_text(encoding="utf-8")
READER = (JAVA / "RecoveryIntegrityAuditReader.java").read_text(encoding="utf-8")
EXPORTER = (JAVA / "IntegrityAuditExporter.java").read_text(encoding="utf-8")
ACTIVITY = (JAVA / "RecoveryManagementActivity.java").read_text(encoding="utf-8")
TEST = (ROOT / "tests/RecoveryIntegrityAuditTest.java").read_text(encoding="utf-8")
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
LAYOUT = ET.parse(ROOT / "app/src/main/res/layout/activity_recovery_management.xml").getroot()
PATHS = ET.parse(ROOT / "app/src/main/res/xml/file_paths.xml").getroot()
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text(encoding="utf-8")
ANDROID = "{http://schemas.android.com/apk/res/android}"
checks = []

def check(name, condition):
    checks.append((name, bool(condition)))

# Pure audit model: immutable snapshots, no Android dependency or write API.
check("audit model is pure Java", "import android." not in MODEL and "androidx." not in MODEL)
check("audit model includes registry health distinctions", all(x in MODEL for x in ["MISSING", "READABLE", "UNREADABLE", "PENDING_ONLY"]))
check("audit model covers checkpoint beyond EOF", "RECOVERY_CHECKPOINT_BEYOND_EOF" in MODEL)
check("audit model reports deferred verification when the I/O budget is exhausted", "CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET" in MODEL and "checkpointHashesDeferred" in MODEL)
check("audit report exposes actual prefix bytes read", "checkpointHashBytesRead" in MODEL and "checkpointBytesHashed" in MODEL)
check("audit model cross-checks current journal and index", all(x in MODEL for x in ["CURRENT_SESSION_NOT_INDEXED", "CURRENT_JOURNAL_AHEAD_OF_RECOVERY_INDEX", "CURRENT_JOURNAL_BEHIND_RECOVERY_INDEX"]))
check("audit model detects duplicate segment/file ownership", all(x in MODEL for x in ["DUPLICATE_RECOVERY_SEGMENT", "SOURCE_FILE_CLAIMED_BY_MULTIPLE_SEGMENTS"]))
check("audit model cross-checks publication and retention copies", all(x in MODEL for x in ["PUBLICATION_COPY_LENGTH_MISMATCH", "RETENTION_COPY_LENGTH_MISMATCH", "PUBLICATION_RETENTION_METADATA_CONFLICT"]))
check("audit findings distinguish severity and carry only redacted record keys", all(x in MODEL for x in ["enum Severity", "recordKey", "redactedKey(", "redactedKeys = new HashMap<>()"]))
check("report explicitly states read-only and checkpoint-version limitations", all(x in MODEL for x in ["mode=READ_ONLY", "historical format 1–5 checkpoints and migrated legacy entries", "Format 6 checkpoints with an anchor are checked against the exact current source prefix", "not a MAC", "SAF documents are not reopened", "hardware power-loss certification"]))
check("report uses ephemeral opaque labels rather than short hashes", "String label = \"R\" + nextRedactedKey++" in MODEL and "MessageDigest" not in MODEL)
check("report text omits local paths and SAF URIs", "append(entry.file)" not in MODEL and "append(entry.treeUri)" not in MODEL and "append(entry.documentUri)" not in MODEL)

# Read-only Android adapter: never call AtomicFile.openRead(), write/delete/mkdir.
check("reader bounds raw registry FileInputStream reads", "new FileInputStream(file)" in READER and "maximumBytes - count" in READER)
check("reader has a global 128 MiB checkpoint digest budget", "DEFAULT_MAX_CHECKPOINT_HASH_BYTES = 128L * 1024L * 1024L" in READER and "budget.canRead(checkpointLength)" in READER)
check("reader skips legacy checkpoint digests instead of rereading", "GpxPrefixDigestOutputStream.isSha256(journal.safePrefixSha256)" in READER and "old.hashRequired |= hashRequired" in READER)
check("reader reports budget-deferred anchors without claiming success", "skippedByBudget = true" in READER and "CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET" in MODEL)
check("reader hashing is interruptible between bounded 32 KiB reads", "ensureNotInterrupted()" in READER and "new byte[32 * 1024]" in READER and "InterruptedIOException" in READER)
check("reader chooses backup without restoring it", "chooseCommittedFile" in READER and "backupPresent && backup.isFile()" in READER)
check("reader notes pending .new file", 'existsSibling(base, ".new")' in READER and "PENDING_ONLY" in READER)
check("reader parses all four independent stores", all(x in READER for x in ["SessionJournal.parse", "RecoveryRegistry::parse", "RecoveryPublicationRegistry::parse", "RecoveryRetentionRegistry::parse"]))
check("reader does not use AtomicFile", "import android.util.AtomicFile" not in READER and "new AtomicFile(" not in READER)
check("reader does not write or delete state", not any(x in READER for x in ["FileOutputStream", ".delete()", ".mkdirs()", "writeRegistry", "clearRecovery"]))
check("reader confines leaf files to canonical external root", "getCanonicalFile()" in READER and "getParentFile()" in READER and "OUTSIDE_ROOT" in READER)

# Export is restricted to cache subdirectory and content URI grants.
check("exporter confines a canonical dedicated child directory", 'new File(canonicalCache, DIRECTORY)' in EXPORTER and 'canonicalCache.equals(canonicalDirectory.getParentFile())' in EXPORTER and '"integrity-audit"' in EXPORTER)
check("exporter enforces a maximum report size", "MAX_REPORT_BYTES = 256 * 1024" in EXPORTER and "content.length > MAX_REPORT_BYTES" in EXPORTER)
check("exporter serializes publication and uses collision-resistant final names", "EXPORT_LOCK" in EXPORTER and "UUID.randomUUID()" in EXPORTER)
check("exporter syncs temporary content before atomic same-directory rename", "output.getFD().sync()" in EXPORTER and "temporary.renameTo(target)" in EXPORTER)
check("exporter publishes through app FileProvider authority", "FileProvider.getUriForFile" in EXPORTER and 'context.getPackageName() + ".files"' in EXPORTER)
check("exporter cleanup is age-based and confined to owned files", "REPORT_RETENTION_MS" in EXPORTER and "TEMP_RETENTION_MS" in EXPORTER and 'name.startsWith(PREFIX)' in EXPORTER and 'canonicalDirectory.equals(canonical.getParentFile())' in EXPORTER)
check("FileProvider exposes only the dedicated report cache subpath", any(e.tag.rsplit("}", 1)[-1] == "cache-path" and e.attrib.get("path") == "integrity-audit/" for e in PATHS))

# UI integration: explicit user action, worker execution, redacted share intent.
ids = {e.attrib.get(ANDROID + "id", "").rsplit("/", 1)[-1] for e in LAYOUT.iter()}
button = next((e for e in LAYOUT.iter() if e.attrib.get(ANDROID + "id", "").endswith("/btnIntegrityAudit")), None)
check("audit button is present and at least 48dp", button is not None and button.attrib.get(ANDROID + "layout_height") == "48dp" and button.attrib.get(ANDROID + "minHeight") == "48dp")
check("activity binds explicit audit button", "R.id.btnIntegrityAudit" in ACTIVITY and "runIntegrityAudit()" in ACTIVITY)
check("audit runs on existing IO executor", "io.execute(() ->" in ACTIVITY and "RecoveryIntegrityAuditReader.read(app)" in ACTIVITY)
check("activity lets onDestroy interrupt audit I/O", "io.shutdownNow()" in ACTIVITY and "Thread.currentThread().isInterrupted()" in ACTIVITY)
check("export write and fsync run on IO executor, not synchronously on UI", ACTIVITY.index("io.execute(() ->", ACTIVITY.index("private void shareIntegrityAudit")) < ACTIVITY.index("IntegrityAuditExporter.export(app, report)"))
check("export worker handles executor rejection and reports progress", "RejectedExecutionException" in ACTIVITY and "integrity_audit_sharing" in ACTIVITY)
check("report dialog uses redacted text and explicit share action", "report.toRedactedText()" in ACTIVITY and "shareIntegrityAudit(report)" in ACTIVITY)
check("share intent grants read-only content URI", "Intent.ACTION_SEND" in ACTIVITY and "ClipData.newUri" in ACTIVITY and "FLAG_GRANT_READ_URI_PERMISSION" in ACTIVITY)
check("audit copy strings exist", all(x in STRINGS for x in ["integrity_audit_run", "integrity_audit_completed", "integrity_audit_share_failed"]))

# Regression suite and CI wiring.
check("tests cover EOF, index mismatch, collisions and redaction", all(x in TEST for x in ["RECOVERY_CHECKPOINT_BEYOND_EOF", "CURRENT_SESSION_NOT_INDEXED", "SOURCE_FILE_CLAIMED_BY_MULTIPLE_SEGMENTS", "URI SAF absente"]))
check("tests cover publication and retention local copy length/existence", all(x in TEST for x in ["PUBLICATION_COPY_LENGTH_MISMATCH", "RETENTION_COPY_MISSING"]))
check("tests cover global budget, legacy skip and thread interruption", all(x in TEST for x in ["readerHonorsGlobalDigestBudgetAndSkipsLegacyReads", "readerStopsWhenItsWorkerIsInterrupted", "checkpointHashesDeferred" ]))
EXPORT_TEST = (ROOT / "tests/IntegrityAuditExporterTest.java").read_text(encoding="utf-8") if (ROOT / "tests/IntegrityAuditExporterTest.java").is_file() else ""
check("exporter tests cover URI publication, collision, symlink confinement and expired cleanup", all(x in EXPORT_TEST for x in ["exportIsConfinedAndCollisionResistant", "symlinkedAuditDirectoryIsRejected", "cleanupOnlyRemovesExpiredGeneratedFiles"]))
check("CI invokes the integrity audit verifier", "tools/verify_recovery_integrity_audit.py" in WORKFLOW)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("OK  " if ok else "FAIL") + name)
print(f"TOTAL: {len(checks)} contrôles, {len(checks) - len(failed)} réussis, {len(failed)} échec(s).")
if failed:
    raise SystemExit(1)
