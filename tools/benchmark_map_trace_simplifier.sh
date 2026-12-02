#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$(mktemp -d "${TMPDIR:-/tmp}/gpstest-map-simplifier.XXXXXX")"
trap 'rm -rf "$OUT"' EXIT
cd "$ROOT"
javac -encoding UTF-8 -d "$OUT" \
  -sourcepath "tools/stubs:app/src/main/java:tests" -cp tools/stubs \
  tests/MapTraceSimplifierBenchmark.java
java -cp "$OUT:tools/stubs" com.example.gpstest.MapTraceSimplifierBenchmark "$@"
