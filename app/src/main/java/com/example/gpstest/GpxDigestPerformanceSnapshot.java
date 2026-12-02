package com.example.gpstest;

/**
 * Instantané immuable et sans donnée personnelle du coût des snapshots SHA-256
 * du segment GPX courant/le plus récent. Les compteurs sont volatils via la
 * publication d'une seule référence dans TrackingState.
 */
final class GpxDigestPerformanceSnapshot {
    final String providerName;
    final boolean cloneCapabilityKnown;
    final boolean cloneSupported;
    final long bytesWritten;
    final long snapshotCount;
    final long cloneSnapshotCount;
    final long fallbackSnapshotCount;
    final long failedSnapshotCount;
    final long fallbackBytesRead;
    final long lastSnapshotDurationNanos;
    final long maxSnapshotDurationNanos;
    final long totalSnapshotDurationNanos;
    final long lastCheckpointLength;
    final boolean lastSnapshotUsedFallback;
    final boolean lastSnapshotSucceeded;

    GpxDigestPerformanceSnapshot(String providerName, boolean cloneCapabilityKnown,
            boolean cloneSupported, long bytesWritten, long snapshotCount,
            long cloneSnapshotCount, long fallbackSnapshotCount, long failedSnapshotCount,
            long fallbackBytesRead, long lastSnapshotDurationNanos,
            long maxSnapshotDurationNanos, long totalSnapshotDurationNanos,
            long lastCheckpointLength, boolean lastSnapshotUsedFallback,
            boolean lastSnapshotSucceeded) {
        this.providerName = providerName == null ? "inconnu" : providerName;
        this.cloneCapabilityKnown = cloneCapabilityKnown;
        this.cloneSupported = cloneSupported;
        this.bytesWritten = Math.max(0L, bytesWritten);
        this.snapshotCount = Math.max(0L, snapshotCount);
        this.cloneSnapshotCount = Math.max(0L, cloneSnapshotCount);
        this.fallbackSnapshotCount = Math.max(0L, fallbackSnapshotCount);
        this.failedSnapshotCount = Math.max(0L, failedSnapshotCount);
        this.fallbackBytesRead = Math.max(0L, fallbackBytesRead);
        this.lastSnapshotDurationNanos = Math.max(0L, lastSnapshotDurationNanos);
        this.maxSnapshotDurationNanos = Math.max(0L, maxSnapshotDurationNanos);
        this.totalSnapshotDurationNanos = Math.max(0L, totalSnapshotDurationNanos);
        this.lastCheckpointLength = Math.max(0L, lastCheckpointLength);
        this.lastSnapshotUsedFallback = lastSnapshotUsedFallback;
        this.lastSnapshotSucceeded = lastSnapshotSucceeded;
    }

    static GpxDigestPerformanceSnapshot empty() {
        return new GpxDigestPerformanceSnapshot("inconnu", false, false, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, false, false);
    }

    long averageSnapshotDurationNanos() {
        return snapshotCount > 0L ? totalSnapshotDurationNanos / snapshotCount : 0L;
    }
}
