#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$(mktemp -d "${TMPDIR:-/tmp}/gpstest-digest-bench.XXXXXX")"
trap 'rm -rf "$OUT"' EXIT
cd "$ROOT"
javac -encoding UTF-8 -d "$OUT" \
  app/src/main/java/com/example/gpstest/GpxDigestPerformanceSnapshot.java \
  app/src/main/java/com/example/gpstest/GpxPrefixDigestOutputStream.java \
  tests/GpxDigestBenchmark.java
java -cp "$OUT" com.example.gpstest.GpxDigestBenchmark "$@"
