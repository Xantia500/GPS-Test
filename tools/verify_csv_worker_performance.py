#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques d'observabilité du worker CSV GNSS R4.26."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
TESTS = ROOT / "tests"
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
LOGGER = (JAVA / "RawMeasurementsCsvLogger.java").read_text(encoding="utf-8")
STATE = (JAVA / "TrackingState.java").read_text(encoding="utf-8")
SERVICE = (JAVA / "TrackingService.java").read_text(encoding="utf-8")
EXPERT = (JAVA / "ExpertActivity.java").read_text(encoding="utf-8")
LOGGER_TEST = (TESTS / "RawMeasurementsCsvLoggerTest.java").read_text(encoding="utf-8")
STATE_TEST = (TESTS / "TrackingStateRawCsvPerformanceTest.java").read_text(encoding="utf-8")

checks = []
def check(label: str, condition: bool) -> None:
    checks.append((label, bool(condition)))

check("CSV pending row queue has a fixed upper bound",
      "MAX_PENDING_ROWS = 4096" in LOGGER and "MAX_ROW_CHARACTERS = 65_536" in LOGGER)
check("queue delay is captured at enqueue and measured at worker execution with monotonic clock",
      "SystemClock.elapsedRealtimeNanos()" in LOGGER
      and "enqueuedAtNanos" in LOGGER and "startedAtNanos - enqueuedAtNanos" in LOGGER)
check("queue wait exposes last and maximum durations in immutable snapshot",
      all(token in LOGGER for token in ["lastQueueDelayNanos", "maxQueueDelayNanos"]))
check("pending row high-water mark is recorded only after successful queue post",
      "public final int maxRowsPending" in LOGGER
      and "int pendingAfterEnqueue = rowsPending" in LOGGER
      and "maxRowsPending = Math.max(maxRowsPending, pendingAfterEnqueue)" in LOGGER
      and "MAX_PENDING_ROWS = 4096" in LOGGER)
check("flush duration is measured with monotonic clock and recorded in finally",
      "private void flushMeasured" in LOGGER
      and "targetWriter.flush()" in LOGGER
      and "flushCount = incrementSaturated(flushCount)" in LOGGER
      and "lastFlushDurationNanos = duration" in LOGGER)
check("sync attempt and failure counters are updated even when sync throws",
      "private void syncMeasured" in LOGGER
      and "syncOperation.sync(targetOutput)" in LOGGER
      and "syncAttempts = incrementSaturated(syncAttempts)" in LOGGER
      and "if (!success) syncFailures = incrementSaturated(syncFailures)" in LOGGER)
check("sync-due path flushes once and then syncs without duplicate flush",
      "if (syncDue)" in LOGGER
      and LOGGER.split("if (syncDue)", 1)[1].split("return;", 1)[0].count("flushMeasured(token, targetWriter)") == 1
      and "syncMeasured(token, currentOutput)" in LOGGER)
check("normal flush and 30-second sync use monotonic elapsed milliseconds",
      "FLUSH_INTERVAL_MS = 2_000L" in LOGGER
      and "SYNC_INTERVAL_MS = 30_000L" in LOGGER
      and "SystemClock.elapsedRealtime()" in LOGGER)
check("metrics reset for each new CSV generation",
      all(token in LOGGER.split("public boolean start(File directory)", 1)[1].split("private boolean ensureWorkerLocked", 1)[0]
          for token in ["lastQueueDelayNanos = -1L", "flushCount = 0L",
                        "syncAttempts = 0L", "syncFailures = 0L"]))
check("snapshot exposes queue, flush and sync metrics",
      all(token in LOGGER for token in ["public final long lastQueueDelayNanos",
                                        "public final long flushCount",
                                        "public final long syncAttempts",
                                        "public final long syncFailures",
                                        "public final long maxSyncDurationNanos"]))
check("counter arithmetic is saturating",
      "private static long incrementSaturated" in LOGGER
      and "value == Long.MAX_VALUE ? Long.MAX_VALUE : value + 1L" in LOGGER)
check("TrackingState clamps and publishes all CSV worker metrics",
      "setRawCsvPerformanceMetrics" in STATE
      and all(token in STATE for token in ["rawCsvLastQueueDelayNanos", "rawCsvFlushCount",
                                           "rawCsvSyncAttempts", "rawCsvSyncFailures",
                                           "rawCsvMaxRowsPending", "MAX_PENDING_ROWS"]))
check("new session clears historical worker metrics",
      "rawCsvLastQueueDelayNanos = -1L" in STATE
      and "rawCsvFlushCount = 0L" in STATE
      and "rawCsvSyncAttempts = 0L" in STATE)
check("TrackingService transfers worker snapshot metrics without recomputing them",
      "snapshot.lastQueueDelayNanos" in SERVICE
      and "snapshot.lastFlushDurationNanos" in SERVICE
      and "snapshot.lastSyncDurationNanos" in SERVICE)
check("Expert diagnostics expose queue wait, flush and sync measurements",
      all(token in EXPERT for token in ["PERFORMANCE DU WORKER CSV", "Attente file dernier / maximum",
                                        "Lignes en attente actuelles / pic", "getRawCsvMaxRowsPending()",
                                        "Flushs :", "Syncs :", "getRawCsvSyncFailures()"]))
check("Expert explains that worker timing is not physical storage throughput guarantee",
      "pas une mesure du débit physique garanti du stockage" in EXPERT)
check("tests cover queue delay, flush, sync success and final sync failure telemetry",
      all(token in LOGGER_TEST for token in ["lastQueueDelayNanos", "maxRowsPending", "flushCount",
                                             "lastFlushDurationNanos", "syncAttempts",
                                             "syncFailures", "testFinalSyncFailureIsNotReportedDurable"]))
check("TrackingState tests cover clamping and reset on new session",
      all(token in STATE_TEST for token in ["métriques invalides bornées", "nouvelle session",
                                            "getRawCsvSyncFailures()", "getRawCsvLastQueueDelayNanos()"]))
check("workflow invokes CSV worker performance verifier",
      "tools/verify_csv_worker_performance.py" in WORKFLOW)

failed = [label for label, ok in checks if not ok]
for label, ok in checks:
    print(("OK  " if ok else "FAIL ") + label)
print(f"TOTAL: {len(checks)} contrôles, {len(checks) - len(failed)} réussis, {len(failed)} échec(s).")
if failed:
    raise SystemExit(1)
