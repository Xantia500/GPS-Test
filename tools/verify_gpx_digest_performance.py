#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques de coût SHA-256 et cadence GPX R4.25."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
TESTS = ROOT / "tests"
TOOLS = ROOT / "tools"
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
DIGEST = (JAVA / "GpxPrefixDigestOutputStream.java").read_text(encoding="utf-8")
SNAPSHOT = (JAVA / "GpxDigestPerformanceSnapshot.java").read_text(encoding="utf-8")
POLICY = (JAVA / "GpxCheckpointPolicy.java").read_text(encoding="utf-8")
SERVICE = (JAVA / "TrackingService.java").read_text(encoding="utf-8")
STATE = (JAVA / "TrackingState.java").read_text(encoding="utf-8")
EXPERT = (JAVA / "ExpertActivity.java").read_text(encoding="utf-8")
DIGEST_TEST = (TESTS / "GpxPrefixDigestOutputStreamTest.java").read_text(encoding="utf-8")
STATE_TEST = (TESTS / "TrackingStateGpxDigestPerformanceTest.java").read_text(encoding="utf-8")
POLICY_TEST = (TESTS / "GpxCheckpointPolicyTest.java").read_text(encoding="utf-8")
BENCHMARK = (TESTS / "GpxDigestBenchmark.java").read_text(encoding="utf-8")
BENCH_SCRIPT = (TOOLS / "benchmark_gpx_digest.sh").read_text(encoding="utf-8")

checks = []
def check(label, condition):
    checks.append((label, bool(condition)))

check("provider clone capability is cached after its first real snapshot",
      "if (!cloneCapabilityKnown || cloneSupported)" in DIGEST
      and "cloneCapabilityKnown = false" not in DIGEST.split("snapshotSha256(File file", 1)[1].split("static String sha256Prefix", 1)[0])
check("fallback does not repeatedly throw CloneNotSupportedException after capability is known",
      "else {\n                usedFallback = true;" in DIGEST and "cloneCapabilityKnown = true;\n                    cloneSupported = false;" in DIGEST)
check("fallback reads exact checkpoint prefix with fixed 32 KiB memory",
      "byte[] buffer = new byte[32 * 1024]" in DIGEST
      and "Math.min((long) buffer.length, remaining)" in DIGEST
      and "remaining -= count" in DIGEST)
check("fallback byte counter advances by bytes actually read",
      "readTotal = saturatedAdd(readTotal, count)" in DIGEST
      and "observer.onBytesRead(count)" in DIGEST
      and "bytesReadThisSnapshot[0], count" in DIGEST
      and "fallbackBytesRead = saturatedAdd(fallbackBytesRead, bytesReadThisSnapshot[0])" in DIGEST)
check("cumulative metrics use saturating arithmetic", "saturatedAdd" in DIGEST and "Long.MAX_VALUE - delta" in DIGEST)
check("published metrics are one immutable volatile snapshot",
      "private volatile GpxDigestPerformanceSnapshot publishedPerformance" in DIGEST
      and "final class GpxDigestPerformanceSnapshot" in SNAPSHOT)
check("metrics expose provider, clone strategy, bytes, durations and failures",
      all(x in SNAPSHOT for x in ["providerName", "cloneCapabilityKnown", "cloneSupported",
                                  "fallbackBytesRead", "lastSnapshotDurationNanos",
                                  "maxSnapshotDurationNanos", "failedSnapshotCount"]))
check("snapshot timing uses monotonic nanoTime", "System.nanoTime()" in DIGEST)
check("injected non-clone provider path is explicitly tested",
      "provider simulé non clonable" in DIGEST_TEST
      and "cloneAttempts.get() == 1" in DIGEST_TEST
      and "fallbackStats.fallbackBytesRead == 9L" in DIGEST_TEST)
check("clone and fallback are checked against known SHA-256 vectors",
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" in DIGEST_TEST
      and "bef57ec7f53a" in DIGEST_TEST
      and "repli relit le préfixe" in DIGEST_TEST)
check("checkpoint policy preserves 2 s flush, 30 s sync and 15 s idle cadence",
      all(x in POLICY for x in ["FLUSH_INTERVAL_MS = 2_000L", "SYNC_INTERVAL_MS = 30_000L",
                                "IDLE_FLUSH_INTERVAL_MS = 15_000L"]))
check("policy elapsed calculations reject time reversal and use boundary comparisons",
      "now >= then && now - then >= interval" in POLICY)
check("service delegates all periodic decisions to policy",
      all(x in SERVICE for x in ["GpxCheckpointPolicy.shouldFlush", "GpxCheckpointPolicy.shouldSync",
                                 "GpxCheckpointPolicy.shouldIdleFlush"]))
append = SERVICE.split("private void appendPoint(final GpxWriter.TrackPoint p)", 1)[1].split("private boolean isLatestCounterSegment", 1)[0]
check("sync-due path flushes once through the common checkpoint helper",
      append.index("GpxCheckpointPolicy.shouldSync") < append.index("GpxCheckpointPolicy.shouldFlush")
      and "syncSegmentAndCheckpoint(segment);" in append)
check("durability cadence remains explicit and no auto-adaptive interval was added",
      "SYNC_INTERVAL_MS = 30_000L" in POLICY and "adaptive" not in POLICY.lower())
check("state publishes an immutable diagnostic snapshot and clears it on a new session",
      "volatile GpxDigestPerformanceSnapshot gpxDigestPerformanceSnapshot" in STATE
      and "snapshotGpxDigestPerformance()" in STATE
      and "gpxDigestPerformanceSnapshot = GpxDigestPerformanceSnapshot.empty()" in STATE
      and "reset session supprime les métriques" in STATE_TEST)
check("late old segments cannot overwrite current digest diagnostics",
      SERVICE.count("if (isLatestCounterSegment(segment)) {\n                    state.setGpxDigestPerformanceSnapshot") >= 1)
check("Expert screen displays provider clone capability and fallback I/O cost",
      all(x in EXPERT for x in ["appendGpxDigestPerformanceDiagnostics", "providerName",
                                "fallbackBytesRead", "lastSnapshotDurationNanos",
                                "maxSnapshotDurationNanos"]))
check("diagnostic output does not display GPX file paths or session identities",
      "getAbsolutePath()" not in EXPERT.split("private void appendGpxDigestPerformanceDiagnostics", 1)[1].split("/** Diagnostics", 1)[0]
      and "sessionId" not in EXPERT.split("private void appendGpxDigestPerformanceDiagnostics", 1)[1].split("/** Diagnostics", 1)[0])
check("cadence boundaries are covered by deterministic JVM tests",
      all(x in POLICY_TEST for x in ["1_999L", "2_000L", "29_999L", "30_000L", "15_100L"]))
check("benchmark compares clone and forced fallback and checks digest equality",
      "run(size, false)" in BENCHMARK and "run(size, true)" in BENCHMARK
      and "clone/fallback SHA-256 mismatch" in BENCHMARK)
check("optional benchmark script compiles only pure Java digest classes",
      "GpxDigestPerformanceSnapshot.java" in BENCH_SCRIPT
      and "GpxPrefixDigestOutputStream.java" in BENCH_SCRIPT
      and "GpxDigestBenchmark.java" in BENCH_SCRIPT
      and "gradle" not in BENCH_SCRIPT.lower())
check("benchmark is intentionally not wired as a flaky CI gate",
      "benchmark_gpx_digest.sh" not in WORKFLOW)
check("workflow invokes the new deterministic performance contract verifier",
      "tools/verify_gpx_digest_performance.py" in WORKFLOW)

failed = [label for label, ok in checks if not ok]
for label, ok in checks:
    print(("OK  " if ok else "FAIL ") + label)
print(f"TOTAL: {len(checks)} contrôles, {len(checks) - len(failed)} réussis, {len(failed)} échec(s).")
if failed:
    raise SystemExit(1)
