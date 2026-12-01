#!/usr/bin/env python3
"""Contrôle statique du cycle de vie des segments GPX et de la reprise crash R4.22."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
SERVICE = (ROOT / "app/src/main/java/com/example/gpstest/TrackingService.java").read_text(encoding="utf-8")
STATE = (ROOT / "app/src/main/java/com/example/gpstest/GpxSegmentIoState.java").read_text(encoding="utf-8")
STATE_TEST = (ROOT / "tests/GpxSegmentIoStateTest.java").read_text(encoding="utf-8")
CRASH_TEST_PATH = ROOT / "tests/SessionRecoveryCrashMatrixTest.java"
CRASH_TEST = CRASH_TEST_PATH.read_text(encoding="utf-8") if CRASH_TEST_PATH.exists() else ""
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")

checks = []
def check(name, condition):
    checks.append((name, bool(condition)))

# Le service doit publier le drapeau lu depuis plusieurs threads.
check("stopRequested is volatile", bool(re.search(r"private\s+volatile\s+boolean\s+stopRequested\s*=", SERVICE)))

# RecordingSegment ne doit plus posséder de booléens terminal concurrents.
start = SERVICE.find("private static final class RecordingSegment")
end = SERVICE.find("\n    }", start)
recording_segment = SERVICE[start:end] if start >= 0 and end > start else ""
check("RecordingSegment exists", bool(recording_segment))
check("RecordingSegment delegates lifecycle to GpxSegmentIoState", "final GpxSegmentIoState ioState = new GpxSegmentIoState()" in recording_segment)
check("RecordingSegment has no duplicated terminal flags", not bool(re.search(r"\b(boolean|volatile\s+boolean)\s+(closed|openFailed|writeFailed|acceptingPoints)\b", recording_segment)))

# Toute mutation/lecture de phase est synchronisée dans le même objet.
required_methods = ["isOpening", "markReady", "failOpen", "markOpenFailed", "markWriteFailed",
                    "canWrite", "isAcceptingPoints", "isClosed", "hasOpenFailed",
                    "hasWriteFailed", "stopAcceptingPoints", "finishClose", "phase"]
for method in required_methods:
    check(f"{method} is synchronized", bool(re.search(rf"synchronized\s+[^\n{{]+\b{re.escape(method)}\s*\(", STATE)))
check("phase model contains expected states", all(x in STATE for x in ["OPENING", "READY", "FAILED", "CLOSED"]))
check("write failure disables point acceptance", bool(re.search(r"markWriteFailed\(\).*?acceptingPoints\s*=\s*false", STATE, re.S)))
check("late open cannot restore READY after a published write failure", "phase != Phase.OPENING || openFailed || writeFailed" in STATE)
check("open transaction failure is handled after READY", "segment.ioState.markOpenFailed();" in SERVICE)

# Point ingress and writer exceptions must use the shared state object.
append_start = SERVICE.find("private void appendPoint(")
append_end = SERVICE.find("\n    /**", append_start + 1)
append = SERVICE[append_start:append_end] if append_start >= 0 and append_end > append_start else ""
check("appendPoint rejects non-accepting segments", "!segment.ioState.isAcceptingPoints()" in append)
check("appendPoint records write failure when queue post fails", "segment.ioState.markWriteFailed();" in append)
check("writer exceptions mark shared state failed", "catch (Exception e)" in append and "segment.ioState.markWriteFailed();" in append)

# Close is a terminal transition queued after accepted points.
close_start = SERVICE.find("private RecordingSegment closeRecordingSegment()")
close_end = SERVICE.find("private void closeSegmentOnIo", close_start)
close = SERVICE[close_start:close_end] if close_start >= 0 and close_end > close_start else ""
check("close stops point acceptance before FIFO close", "segment.ioState.stopAcceptingPoints();" in close and close.find("stopAcceptingPoints") < close.find("writerHandler.post"))
close_io_start = SERVICE.find("private void closeSegmentOnIo")
close_io_end = SERVICE.find("private void closeSegmentFallback", close_io_start)
close_io = SERVICE[close_io_start:close_io_end] if close_io_start >= 0 and close_io_end > close_io_start else ""
check("close worker finishes shared state", "segment.ioState.finishClose();" in close_io)
check("closed state is terminal", "if (phase == Phase.CLOSED) return false;" in STATE)

# Old session snapshots are checked against the current session on metadata worker.
persist_start = SERVICE.find("private void persistSessionTo(final Handler meta)")
persist_end = SERVICE.find("\n    private void stopTracking()", persist_start)
persist = SERVICE[persist_start:persist_end] if persist_start >= 0 and persist_end > persist_start else ""
check("session snapshot captures stable identity", "final String snapshotSessionId = sessionId;" in persist)
check("delayed session write checks identity before AtomicFile", "if (!snapshotSessionId.equals(sessionId)) return;" in persist and "SessionStore.write(TrackingService.this, journal)" in persist)

# Drain barrier orders last file worker before metadata close; this protects final snapshot.
shutdown_start = SERVICE.find("private void shutdownIoThreadsAfterDrain()")
shutdown_end = SERVICE.find("\n    private ", shutdown_start + 1)
shutdown = SERVICE[shutdown_start:shutdown_end] if shutdown_start >= 0 and shutdown_end > shutdown_start else ""
check("shutdown installs file FIFO drain barrier", "fileHandler.post(closeFileThenPublisher)" in shutdown)
check("final session persist precedes metadata quit", shutdown.find("persistSessionTo(metaHandler)") < shutdown.find("postQuitSafely(metaHandler, metaThread)"))
check("clean and publish workers are also shut down", "postQuitSafely(cleanHandler, cleanThread)" in shutdown and "postQuitSafely(publishHandler, publishThread)" in shutdown)

# Regression tests must cover races and process-death/idempotent recovery.
check("segment lifecycle test covers open/write/close races", all(x in STATE_TEST for x in ["markOpenFailed", "markWriteFailed", "finishClose"]))
check("segment lifecycle stress test covers concurrent transitions", bool(re.search(r"200", STATE_TEST)) and "CountDownLatch" in STATE_TEST)
check("crash matrix test exists", bool(CRASH_TEST))
check("crash matrix includes idempotent retry", "retry" in CRASH_TEST.lower() and "exists" in CRASH_TEST.lower())
check("crash matrix protects current session from old acknowledgement", "new-session-id" in CRASH_TEST and "clearRecoveryIfUnchanged" in CRASH_TEST)
check("CI invokes the lifecycle verifier", "tools/verify_tracking_service_lifecycle.py" in WORKFLOW)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("OK  " if ok else "FAIL") + name)
print(f"TOTAL: {len(checks)} contrôles, {len(checks) - len(failed)} réussis, {len(failed)} échec(s).")
if failed:
    raise SystemExit(1)
