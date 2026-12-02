package com.example.gpstest;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.nio.file.Files;
import java.util.Locale;

/** Benchmark optionnel clone vs relecture ; exécuté manuellement, jamais dans les tests CI. */
public final class GpxDigestBenchmark {
    private static final int BUFFER_SIZE = 32 * 1024;

    public static void main(String[] args) throws Exception {
        long[] sizes = args.length == 0
                ? new long[] {1L << 20, 16L << 20, 64L << 20} : parseSizes(args);
        System.out.println("environment=JVM benchmark; durations are local observations, not Android claims");
        for (long size : sizes) {
            Result clone = run(size, false);
            Result fallback = run(size, true);
            if (!clone.sha256.equals(fallback.sha256))
                throw new IllegalStateException("clone/fallback SHA-256 mismatch for " + size);
            print(clone);
            print(fallback);
        }
    }

    private static long[] parseSizes(String[] args) {
        long[] values = new long[args.length];
        for (int i = 0; i < args.length; i++) {
            values[i] = Long.parseLong(args[i]);
            if (values[i] <= 0L) throw new IllegalArgumentException("size must be positive");
        }
        return values;
    }

    private static Result run(long length, boolean forceFallback) throws Exception {
        File file = Files.createTempFile("gpstest-digest-bench-", ".gpx").toFile();
        try (FileOutputStream raw = new FileOutputStream(file, false)) {
            GpxPrefixDigestOutputStream digest;
            if (forceFallback) {
                digest = new GpxPrefixDigestOutputStream(raw,
                        MessageDigest.getInstance("SHA-256"),
                        source -> { throw new CloneNotSupportedException("benchmark fallback"); });
            } else {
                digest = new GpxPrefixDigestOutputStream(raw);
            }
            byte[] buffer = new byte[BUFFER_SIZE];
            for (int i = 0; i < buffer.length; i++) buffer[i] = (byte) ((i * 31 + 17) & 0xff);
            long remaining = length;
            while (remaining > 0L) {
                int count = (int) Math.min((long) buffer.length, remaining);
                digest.write(buffer, 0, count);
                remaining -= count;
            }
            digest.flush();
            long start = System.nanoTime();
            String hash = digest.snapshotSha256(file, length);
            long duration = Math.max(0L, System.nanoTime() - start);
            return new Result(forceFallback ? "fallback" : "provider",
                    digest.performanceSnapshot(), hash, duration);
        } finally {
            if (file.exists() && !file.delete()) file.deleteOnExit();
        }
    }

    private static void print(Result value) {
        GpxDigestPerformanceSnapshot stats = value.stats;
        System.out.printf(Locale.ROOT,
                "strategy=%s provider=%s bytes=%d duration_ms=%.3f fallback_bytes=%d clone_supported=%s%n",
                value.strategy, stats.providerName, stats.bytesWritten,
                value.durationNanos / 1_000_000.0, stats.fallbackBytesRead,
                stats.cloneCapabilityKnown ? Boolean.toString(stats.cloneSupported) : "unknown");
    }

    private static final class Result {
        final String strategy;
        final GpxDigestPerformanceSnapshot stats;
        final String sha256;
        final long durationNanos;
        Result(String strategy, GpxDigestPerformanceSnapshot stats, String sha256, long durationNanos) {
            this.strategy = strategy;
            this.stats = stats;
            this.sha256 = sha256;
            this.durationNanos = durationNanos;
        }
    }
}
