#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques de complexité bornée et d'observabilité cartographique R4.26."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
TESTS = ROOT / "tests"
TOOLS = ROOT / "tools"
WORKFLOW = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
SIMPLIFIER = (JAVA / "MapTraceSimplifier.java").read_text(encoding="utf-8")
ACTIVITY = (JAVA / "MapActivity.java").read_text(encoding="utf-8")
RENDER_BUDGET = (JAVA / "MapTraceRenderBudget.java").read_text(encoding="utf-8")
TEST = (TESTS / "MapTraceSimplifierTest.java").read_text(encoding="utf-8")
RENDER_BUDGET_TEST = (TESTS / "MapTraceRenderBudgetTest.java").read_text(encoding="utf-8")
SEGMENTER = (JAVA / "MapTraceSegmenter.java").read_text(encoding="utf-8")
SEGMENT_TEST = (TESTS / "MapTraceSegmenterTest.java").read_text(encoding="utf-8")
BENCHMARK = (TESTS / "MapTraceSimplifierBenchmark.java").read_text(encoding="utf-8")
BENCH_SCRIPT = (TOOLS / "benchmark_map_trace_simplifier.sh").read_text(encoding="utf-8")

checks = []
def check(label: str, condition: bool) -> None:
    checks.append((label, bool(condition)))

check("Douglas-Peucker exposes a deterministic finite work budget",
      "DP_EVALUATIONS_PER_POINT = 16L" in SIMPLIFIER
      and "MIN_DP_EVALUATIONS = 32_768L" in SIMPLIFIER
      and "MAX_DP_EVALUATIONS = 2_000_000L" in SIMPLIFIER)
check("budget scales by input size and is clamped at both bounds",
      "Math.max(MIN_DP_EVALUATIONS, Math.min(MAX_DP_EVALUATIONS, scaled))" in SIMPLIFIER)
check("each distance evaluation consumes budget before geometry work",
      "if (!budget.tryConsume()) return false;" in SIMPLIFIER)
check("tolerance retries have a hard pass ceiling",
      "MAX_TOLERANCE_PASSES = 64" in SIMPLIFIER
      and "while (passes < MAX_TOLERANCE_PASSES)" in SIMPLIFIER)
check("bounded fallback is invoked when DP budget or pass ceiling is exhausted",
      "boundedBucketFallback(input, maxPoints, budget.evaluations" in SIMPLIFIER)
check("fallback has a linear bucket scan and caps output to requested points",
      "bucketCount = Math.max(1, (maxPoints - 1) / 2)" in SIMPLIFIER
      and "for (int bucket = 0; bucket < bucketCount; bucket++)" in SIMPLIFIER
      and "if (output.size() > maxPoints)" in SIMPLIFIER)
check("both fast path and fallback preserve the exact source endpoints",
      "input.get(0)" in SIMPLIFIER and "input.get(n - 1)" in SIMPLIFIER
      and "output.get(output.size() - 1) != input.get(n - 1)" in SIMPLIFIER)
check("fallback has a separate bounded evaluation counter",
      "fallbackEvaluations++" in SIMPLIFIER
      and "maximumResult.fallbackEvaluations <= maximumTrace.size()" in TEST
      and "maximumResult.points.size() <= 2_000" in TEST)
check("result diagnostics are immutable and expose DP/fallback work separately",
      "Collections.unmodifiableList(new ArrayList<>(points))" in SIMPLIFIER
      and "douglasPeuckerEvaluations" in SIMPLIFIER
      and "fallbackEvaluations" in SIMPLIFIER
      and "boundedFallbackUsed" in SIMPLIFIER)
check("total distance evaluation count uses saturating addition",
      "saturatingAdd(douglasPeuckerEvaluations, fallbackEvaluations)" in SIMPLIFIER)
check("primitive range stack avoids one int[] allocation per split",
      "int[] rangeStack = new int[64]" in SIMPLIFIER
      and "rangeStack = Arrays.copyOf(rangeStack, nextLength)" in SIMPLIFIER
      and "new int[]{start, farthest}" not in SIMPLIFIER
      and "ArrayDeque<int[]>" not in SIMPLIFIER)
check("compatibility simplify API delegates to detailed contract",
      "return simplifyDetailed(input, toleranceMeters, maxPoints).points;" in SIMPLIFIER)
check("MapActivity uses detailed simplification and monotonic elapsed measurement",
      "MapTraceSimplifier.simplifyDetailed(" in ACTIVITY
      and "long simplifyStartedNanos = System.nanoTime()" in ACTIVITY
      and "System.nanoTime() - simplifyStartedNanos" in ACTIVITY)
check("global render plan reserves endpoints for the bounded number of segments",
      "MapTraceRenderBudget.calculate(" in ACTIVITY
      and "(long) maxPoints - endpointReserve" in RENDER_BUDGET
      and "2L * renderableSegments" in RENDER_BUDGET
      and "upperBoundPoints" in RENDER_BUDGET)
check("render budget has a 250k-point/2k-segment worst-case test",
      "250_000" in RENDER_BUDGET_TEST and "2_000" in RENDER_BUDGET_TEST
      and "upperBoundPoints <= 20_000" in RENDER_BUDGET_TEST)
check("antimeridian splitter has an early bounded API and preserves the historical API",
      "splitAtAntimeridianBounded(List<MapPoint> input, int maxSegments)" in SEGMENTER
      and "splitAtAntimeridian(List<MapPoint> input)" in SEGMENTER
      and "if (result.size() >= maxSegments)" in SEGMENTER
      and "if (!truncated && current.size() >= 2)" in SEGMENTER)
check("bounded splitter tests a 10k crossing trace and proves early stop",
      "10_000" in SEGMENT_TEST and "bounded.processedPoints < 20" in SEGMENT_TEST
      and "bounded.truncated" in SEGMENT_TEST)
check("MapActivity requests only the remaining overlay segment capacity",
      "splitAtAntimeridianBounded(" in ACTIVITY
      and "MAX_MAP_RENDER_SEGMENTS - lines.size()" in ACTIVITY
      and "truncatedRenderSourceSegments" in ACTIVITY)
check("post-antimeridian compaction bounds synthetic crossing overhead while keeping endpoints",
      "compactOverlayLines(" in ACTIVITY
      and "overlayBudget.renderedPoints" in ACTIVITY
      and "if (i == 0 || i == line.size() - 1 || i % stride == 0)" in RENDER_BUDGET
      and "la compaction conserve les extrémités" in RENDER_BUDGET_TEST)
check("segmenter freezes each line before transfer and copies only its outer result list",
      "Collections.unmodifiableList(current)" in SEGMENTER
      and "Collections.unmodifiableList(new ArrayList<>(segments))" in SEGMENTER)
check("segmenter result is independent of later caller mutation",
      "mutableNormalSource.clear()" in SEGMENT_TEST
      and "ne dépend pas de la structure de la liste source" in SEGMENT_TEST)
check("CompactionResult is the single immutable deep-copy boundary retained by PreparedTrace",
      "Collections.unmodifiableList(new ArrayList<>(line))" in RENDER_BUDGET
      and "this.lines = compactedLines.lines;" in ACTIVITY
      and "immutableLines(" not in ACTIVITY)
check("render budget tests include deterministic multi-segment property cases",
      "new java.util.Random(0x426L)" in RENDER_BUDGET_TEST
      and "run < 40" in RENDER_BUDGET_TEST
      and "40 distributions déterministes" in RENDER_BUDGET_TEST)
check("prepared trace retains cost counters and fallback count",
      all(token in ACTIVITY for token in ["simplificationEvaluations", "simplificationDurationNanos",
                                           "simplificationFallbackSegments", "boundedFallbackUsed"]))
check("map import summary shows simplification observations to user",
      "évaluations" in ACTIVITY and "repli borné sur" in ACTIVITY)
check("20k pathological input test checks bounded work and endpoints",
      "20_000" in TEST and "maxDouglasPeuckerEvaluations" in TEST
      and "maximumResult.fallbackEvaluations <= maximumTrace.size()" in TEST
      and "maximumResult.points.size() <= 2_000" in TEST
      and "maximumResult.points.get(maximumResult.points.size() - 1)" in TEST)
check("no timing threshold makes the deterministic JVM regression flaky",
      "System.nanoTime()" not in TEST and "assertTimeout" not in TEST)
check("benchmark exercises zigzag and smooth traces over four sizes",
      all(token in BENCHMARK for token in ["zigzag", "smooth", "4_000", "8_000", "12_000", "20_000"]))
check("benchmark uses warmups and median of repeated measurements",
      "WARMUP_RUNS = 2" in BENCHMARK and "MEASURED_RUNS = 5" in BENCHMARK
      and "Arrays.sort(samples)" in BENCHMARK and "samples[samples.length / 2]" in BENCHMARK)
check("benchmark checks point budget, operation budget and source endpoints",
      all(token in BENCHMARK for token in ["result.points.size() > maxPoints",
                                           "maxDouglasPeuckerEvaluations(size)",
                                           "result.fallbackEvaluations > size",
                                           "result.points.get(0)",
                                           "result.points.get(result.points.size() - 1)"]))
check("optional benchmark script compiles pure Java sources and never invokes Gradle",
      "MapTraceSimplifierBenchmark.java" in BENCH_SCRIPT
      and "javac" in BENCH_SCRIPT and "gradle" not in BENCH_SCRIPT.lower())
check("benchmark is not used as a wall-clock CI gate",
      "benchmark_map_trace_simplifier.sh" not in WORKFLOW)
check("workflow invokes deterministic simplifier budget verifier",
      "tools/verify_map_trace_simplifier_budget.py" in WORKFLOW)

failed = [label for label, ok in checks if not ok]
for label, ok in checks:
    print(("OK  " if ok else "FAIL ") + label)
print(f"TOTAL: {len(checks)} contrôles, {len(checks) - len(failed)} réussis, {len(failed)} échec(s).")
if failed:
    raise SystemExit(1)
