package com.example.gpstest;

/** Cadence monotone des flush/checkpoints GPX ; valeurs conservatrices historiques. */
final class GpxCheckpointPolicy {
    static final long FLUSH_INTERVAL_MS = 2_000L;
    static final long SYNC_INTERVAL_MS = 30_000L;
    static final long IDLE_FLUSH_INTERVAL_MS = 15_000L;

    private GpxCheckpointPolicy() { }

    static boolean shouldFlush(long nowElapsedMs, long lastFlushElapsedMs) {
        return elapsedAtLeast(nowElapsedMs, lastFlushElapsedMs, FLUSH_INTERVAL_MS);
    }

    static boolean shouldSync(long nowElapsedMs, long lastSyncElapsedMs) {
        return elapsedAtLeast(nowElapsedMs, lastSyncElapsedMs, SYNC_INTERVAL_MS);
    }

    static boolean shouldIdleFlush(long nowElapsedMs, long lastIdleFlushElapsedMs) {
        return lastIdleFlushElapsedMs <= 0L
                || elapsedAtLeast(nowElapsedMs, lastIdleFlushElapsedMs, IDLE_FLUSH_INTERVAL_MS);
    }

    private static boolean elapsedAtLeast(long now, long then, long interval) {
        return now >= then && now - then >= interval;
    }
}
