package com.example.gpstest;

import java.io.FilterOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Counts and hashes the exact UTF-8 bytes accepted by the GPX output stream.
 * A checkpoint snapshot is taken only after the caller has flushed the writer
 * and successfully synced the underlying FileDescriptor.
 *
 * Clone support is detected once per stream. Providers that cannot clone the
 * digest use a bounded-memory prefix reread; its actual byte cost and duration
 * are exposed through an immutable diagnostics snapshot.
 */
final class GpxPrefixDigestOutputStream extends FilterOutputStream {
    interface DigestCloner {
        MessageDigest cloneDigest(MessageDigest source) throws CloneNotSupportedException;
    }

    private static final DigestCloner DEFAULT_CLONER = source -> (MessageDigest) source.clone();

    private final MessageDigest digest;
    private final DigestCloner cloner;
    private final String providerName;
    private long bytesWritten;

    // These counters are mutated only on the segment I/O worker. A single
    // immutable snapshot is published through a volatile reference for UI reads.
    private boolean cloneCapabilityKnown;
    private boolean cloneSupported;
    private long snapshotCount;
    private long cloneSnapshotCount;
    private long fallbackSnapshotCount;
    private long failedSnapshotCount;
    private long fallbackBytesRead;
    private long totalSnapshotDurationNanos;
    private long maxSnapshotDurationNanos;
    private volatile GpxDigestPerformanceSnapshot publishedPerformance =
            GpxDigestPerformanceSnapshot.empty();

    GpxPrefixDigestOutputStream(OutputStream out) throws IOException {
        this(out, createSha256(), DEFAULT_CLONER);
    }

    /** Injection point used by deterministic tests for providers without clone support. */
    GpxPrefixDigestOutputStream(OutputStream out, MessageDigest digest, DigestCloner cloner)
            throws IOException {
        super(out);
        if (digest == null || cloner == null) throw new NullPointerException();
        this.digest = digest;
        this.cloner = cloner;
        this.providerName = digest.getProvider() == null
                ? "inconnu" : digest.getProvider().getName();
        publishPerformance(0L, 0L, false, false);
    }

    private static MessageDigest createSha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("SHA-256 indisponible", unavailable);
        }
    }

    @Override public void write(int value) throws IOException {
        out.write(value);
        digest.update((byte) value);
        bytesWritten = checkedAdd(bytesWritten, 1L);
    }

    @Override public void write(byte[] bytes, int offset, int length) throws IOException {
        if (bytes == null) throw new NullPointerException("bytes");
        if (offset < 0 || length < 0 || length > bytes.length - offset)
            throw new IndexOutOfBoundsException();
        if (length == 0) return;
        out.write(bytes, offset, length);
        digest.update(bytes, offset, length);
        bytesWritten = checkedAdd(bytesWritten, length);
    }

    long bytesWritten() { return bytesWritten; }

    /** Returns SHA-256 of exactly [0, expectedLength), without resetting this stream. */
    String snapshotSha256(File file, long expectedLength) throws IOException {
        final long startedNanos = System.nanoTime();
        boolean usedFallback = false;
        boolean success = false;
        final long[] bytesReadThisSnapshot = new long[] {0L};
        String result = null;
        try {
            if (file == null || expectedLength <= 0L || bytesWritten != expectedLength
                    || file.length() != expectedLength) {
                throw new IOException("Longueur du flux et du fichier incohérente au checkpoint");
            }

            if (!cloneCapabilityKnown || cloneSupported) {
                try {
                    MessageDigest copy = cloner.cloneDigest(digest);
                    cloneCapabilityKnown = true;
                    cloneSupported = true;
                    result = toLowerHex(copy.digest());
                } catch (CloneNotSupportedException unsupported) {
                    cloneCapabilityKnown = true;
                    cloneSupported = false;
                    usedFallback = true;
                }
            } else {
                usedFallback = true;
            }

            if (usedFallback) {
                PrefixDigestResult prefix = sha256PrefixDetailed(file, expectedLength,
                        count -> bytesReadThisSnapshot[0] = saturatedAdd(
                                bytesReadThisSnapshot[0], count));
                result = prefix.sha256;
            }

            if (file.length() != expectedLength || bytesWritten != expectedLength) {
                throw new IOException("Le fichier GPX a changé pendant le calcul de son empreinte");
            }
            if (!isSha256(result)) throw new IOException("Empreinte SHA-256 produite invalide");
            success = true;
            return result;
        } finally {
            final long duration = Math.max(0L, System.nanoTime() - startedNanos);
            snapshotCount = saturatedAdd(snapshotCount, 1L);
            if (usedFallback) {
                fallbackSnapshotCount = saturatedAdd(fallbackSnapshotCount, 1L);
                fallbackBytesRead = saturatedAdd(fallbackBytesRead, bytesReadThisSnapshot[0]);
            } else if (success) {
                cloneSnapshotCount = saturatedAdd(cloneSnapshotCount, 1L);
            }
            if (!success) failedSnapshotCount = saturatedAdd(failedSnapshotCount, 1L);
            totalSnapshotDurationNanos = saturatedAdd(totalSnapshotDurationNanos, duration);
            maxSnapshotDurationNanos = Math.max(maxSnapshotDurationNanos, duration);
            publishPerformance(duration, expectedLength, usedFallback, success);
        }
    }

    GpxDigestPerformanceSnapshot performanceSnapshot() {
        return publishedPerformance;
    }

    private void publishPerformance(long lastDuration, long checkpointLength,
                                    boolean usedFallback, boolean success) {
        publishedPerformance = new GpxDigestPerformanceSnapshot(providerName,
                cloneCapabilityKnown, cloneSupported, bytesWritten, snapshotCount,
                cloneSnapshotCount, fallbackSnapshotCount, failedSnapshotCount,
                fallbackBytesRead, lastDuration, maxSnapshotDurationNanos,
                totalSnapshotDurationNanos, checkpointLength, usedFallback, success);
    }

    static String sha256Prefix(File file, long length) throws IOException {
        return sha256PrefixDetailed(file, length).sha256;
    }

    private interface PrefixReadObserver {
        void onBytesRead(int count);
    }

    private static PrefixDigestResult sha256PrefixDetailed(File file, long length)
            throws IOException {
        return sha256PrefixDetailed(file, length, null);
    }

    private static PrefixDigestResult sha256PrefixDetailed(File file, long length,
            PrefixReadObserver observer) throws IOException {
        if (file == null || length < 0L || !file.isFile() || file.length() < length)
            throw new IOException("Préfixe GPX indisponible pour le calcul SHA-256");
        final MessageDigest readDigest;
        try {
            readDigest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("SHA-256 indisponible", unavailable);
        }
        byte[] buffer = new byte[32 * 1024];
        long remaining = length;
        long readTotal = 0L;
        try (FileInputStream input = new FileInputStream(file)) {
            while (remaining > 0L) {
                int count = input.read(buffer, 0, (int) Math.min((long) buffer.length, remaining));
                if (count < 0) throw new IOException("Fin de fichier avant la longueur du checkpoint");
                if (count == 0) continue;
                readDigest.update(buffer, 0, count);
                remaining -= count;
                readTotal = saturatedAdd(readTotal, count);
                if (observer != null) observer.onBytesRead(count);
            }
        }
        if (file.length() < length) throw new IOException("Fichier GPX raccourci pendant le calcul SHA-256");
        return new PrefixDigestResult(toLowerHex(readDigest.digest()), readTotal);
    }

    private static final class PrefixDigestResult {
        final String sha256;
        final long bytesRead;
        PrefixDigestResult(String sha256, long bytesRead) {
            this.sha256 = sha256;
            this.bytesRead = bytesRead;
        }
    }

    static boolean isSha256(String value) {
        if (value == null || value.length() != 64) return false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f'))) return false;
        }
        return true;
    }

    static String toLowerHex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            result[i * 2] = digits[value >>> 4];
            result[i * 2 + 1] = digits[value & 0x0f];
        }
        return new String(result);
    }

    private static long checkedAdd(long current, long delta) throws IOException {
        if (delta < 0L || current > Long.MAX_VALUE - delta)
            throw new IOException("Compteur d'octets GPX débordé");
        return current + delta;
    }

    private static long saturatedAdd(long current, long delta) {
        if (delta <= 0L) return current;
        return current > Long.MAX_VALUE - delta ? Long.MAX_VALUE : current + delta;
    }
}
