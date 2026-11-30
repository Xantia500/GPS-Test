package com.example.gpstest;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Vérification explicite, en lecture seule, d'une copie récupérée suivie.
 *
 * Le vérificateur compare séparément la copie privée et le document SAF aux
 * longueur/SHA-256 enregistrés lors de la publication. Il ne modifie aucun
 * fichier, registre ou document SAF. Les flux sont parcourus en mémoire
 * constante et la lecture est arrêtée dès qu'un octet excédentaire est établi.
 */
public final class GpxRecoveryVerifier {
    private static final int BUFFER_SIZE = 32 * 1024;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public enum PermissionState { GRANTED, READ_ONLY, MISSING, CHECK_FAILED }

    public interface SafAccess {
        PermissionState checkReadWritePermission(String treeUri);
        InputStream openRead(String documentUri) throws IOException;
    }

    public enum LocalStatus {
        VERIFIED,
        INVALID_ENTRY,
        DIRECTORY_UNAVAILABLE,
        OUTSIDE_RECOVERY_DIRECTORY,
        MISSING,
        NOT_A_REGULAR_FILE,
        NOT_READABLE,
        LENGTH_MISMATCH,
        HASH_MISMATCH,
        CHANGED_DURING_READ,
        READ_FAILED
    }

    public enum SafStatus {
        VERIFIED,
        VERIFIED_READ_ONLY_PERMISSION,
        INVALID_ENTRY,
        NO_PERMISSION,
        PERMISSION_CHECK_FAILED,
        LENGTH_MISMATCH,
        HASH_MISMATCH,
        READ_FAILED
    }

    public static final class Result {
        public final LocalStatus localStatus;
        public final SafStatus safStatus;
        public final long localBytesRead;
        public final String localSha256;
        public final long safBytesRead;
        public final String safSha256;

        private Result(LocalStatus localStatus, SafStatus safStatus,
                       long localBytesRead, String localSha256,
                       long safBytesRead, String safSha256) {
            this.localStatus = localStatus;
            this.safStatus = safStatus;
            this.localBytesRead = localBytesRead;
            this.localSha256 = localSha256 == null ? "" : localSha256;
            this.safBytesRead = safBytesRead;
            this.safSha256 = safSha256 == null ? "" : safSha256;
        }

        public boolean isFullyVerified() {
            return localStatus == LocalStatus.VERIFIED
                    && (safStatus == SafStatus.VERIFIED
                        || safStatus == SafStatus.VERIFIED_READ_ONLY_PERMISSION);
        }
    }

    private static final class ReadResult {
        final long bytesRead;
        final String sha256;
        final boolean exceedsExpectedLength;

        ReadResult(long bytesRead, String sha256, boolean exceedsExpectedLength) {
            this.bytesRead = bytesRead;
            this.sha256 = sha256 == null ? "" : sha256;
            this.exceedsExpectedLength = exceedsExpectedLength;
        }
    }

    private GpxRecoveryVerifier() { }

    /** Effectue les deux contrôles indépendamment afin de fournir un diagnostic complet. */
    public static Result verify(RecoveryRetentionRegistry.Entry entry,
                                File recoveryDirectory, SafAccess safAccess) {
        if (!isValidEntry(entry)) {
            return new Result(LocalStatus.INVALID_ENTRY, SafStatus.INVALID_ENTRY,
                    -1L, "", -1L, "");
        }
        LocalCheck local = verifyLocal(entry, recoveryDirectory);
        SafCheck saf = verifySaf(entry, safAccess);
        return new Result(local.status, saf.status, local.bytesRead, local.sha256,
                saf.bytesRead, saf.sha256);
    }

    private static final class LocalCheck {
        final LocalStatus status;
        final long bytesRead;
        final String sha256;
        LocalCheck(LocalStatus status, long bytesRead, String sha256) {
            this.status = status;
            this.bytesRead = bytesRead;
            this.sha256 = sha256;
        }
    }

    private static final class SafCheck {
        final SafStatus status;
        final long bytesRead;
        final String sha256;
        SafCheck(SafStatus status, long bytesRead, String sha256) {
            this.status = status;
            this.bytesRead = bytesRead;
            this.sha256 = sha256;
        }
    }

    private static LocalCheck verifyLocal(RecoveryRetentionRegistry.Entry entry,
                                          File recoveryDirectory) {
        if (recoveryDirectory == null) return local(LocalStatus.DIRECTORY_UNAVAILABLE);
        try {
            File root = recoveryDirectory.getCanonicalFile();
            if (!root.isDirectory()) return local(LocalStatus.DIRECTORY_UNAVAILABLE);

            // Entry.recoveredName est un leaf validé par le registre ; la seconde
            // vérification protège aussi cet accès contre une future évolution du modèle.
            if (!safeRecoveredLeaf(entry.recoveredName))
                return local(LocalStatus.INVALID_ENTRY);
            File candidate = new File(root, entry.recoveredName);
            File canonicalBefore = candidate.getCanonicalFile();
            if (!root.equals(canonicalBefore.getParentFile()))
                return local(LocalStatus.OUTSIDE_RECOVERY_DIRECTORY);
            if (!candidate.exists()) return local(LocalStatus.MISSING);
            if (!candidate.isFile()) return local(LocalStatus.NOT_A_REGULAR_FILE);
            if (!candidate.canRead()) return local(LocalStatus.NOT_READABLE);

            long expectedLength = entry.recoveredLengthBytes;
            long lengthBefore = candidate.length();
            if (lengthBefore != expectedLength)
                return new LocalCheck(LocalStatus.LENGTH_MISMATCH, lengthBefore, "");
            long modifiedBefore = candidate.lastModified();
            ReadResult read;
            try (InputStream input = new FileInputStream(candidate)) {
                read = readAndHash(input, expectedLength);
            }
            if (read.exceedsExpectedLength || read.bytesRead != expectedLength)
                return new LocalCheck(LocalStatus.LENGTH_MISMATCH, read.bytesRead, read.sha256);

            // Refuser un résultat ambigu si le fichier a changé pendant le hash.
            File canonicalAfter = candidate.getCanonicalFile();
            if (!root.equals(canonicalAfter.getParentFile()) || !candidate.isFile()
                    || candidate.length() != lengthBefore
                    || candidate.lastModified() != modifiedBefore) {
                return new LocalCheck(LocalStatus.CHANGED_DURING_READ,
                        read.bytesRead, read.sha256);
            }
            if (!entry.sha256.equals(read.sha256))
                return new LocalCheck(LocalStatus.HASH_MISMATCH, read.bytesRead, read.sha256);
            return new LocalCheck(LocalStatus.VERIFIED, read.bytesRead, read.sha256);
        } catch (SecurityException denied) {
            return local(LocalStatus.READ_FAILED);
        } catch (IOException failure) {
            return local(LocalStatus.READ_FAILED);
        } catch (RuntimeException failure) {
            return local(LocalStatus.READ_FAILED);
        }
    }

    private static SafCheck verifySaf(RecoveryRetentionRegistry.Entry entry,
                                      SafAccess safAccess) {
        if (safAccess == null) return saf(SafStatus.READ_FAILED);
        final PermissionState permission;
        try {
            permission = safAccess.checkReadWritePermission(entry.treeUri);
        } catch (RuntimeException failure) {
            return saf(SafStatus.PERMISSION_CHECK_FAILED);
        }
        if (permission == null || permission == PermissionState.CHECK_FAILED)
            return saf(SafStatus.PERMISSION_CHECK_FAILED);
        if (permission != PermissionState.GRANTED && permission != PermissionState.READ_ONLY)
            return saf(SafStatus.NO_PERMISSION);
        boolean readOnlyPermission = permission == PermissionState.READ_ONLY;

        try (InputStream input = safAccess.openRead(entry.documentUri)) {
            if (input == null) return saf(SafStatus.READ_FAILED);
            ReadResult read = readAndHash(input, entry.recoveredLengthBytes);
            if (read.exceedsExpectedLength || read.bytesRead != entry.recoveredLengthBytes)
                return new SafCheck(SafStatus.LENGTH_MISMATCH, read.bytesRead, read.sha256);
            if (!entry.sha256.equals(read.sha256))
                return new SafCheck(SafStatus.HASH_MISMATCH, read.bytesRead, read.sha256);
            return new SafCheck(readOnlyPermission ? SafStatus.VERIFIED_READ_ONLY_PERMISSION
                    : SafStatus.VERIFIED, read.bytesRead, read.sha256);
        } catch (SecurityException denied) {
            return saf(SafStatus.READ_FAILED);
        } catch (IOException failure) {
            return saf(SafStatus.READ_FAILED);
        } catch (RuntimeException failure) {
            return saf(SafStatus.READ_FAILED);
        }
    }

    /**
     * Lit au plus expectedLength + 1 octet : le premier octet excédentaire
     * suffit à prouver une divergence et évite de drainer un document anormal.
     */
    private static ReadResult readAndHash(InputStream input, long expectedLength)
            throws IOException {
        MessageDigest digest = sha256Digest();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0L;
        while (true) {
            long remaining = expectedLength - total;
            int request = remaining >= buffer.length
                    ? buffer.length : (int) (remaining + 1L);
            if (request <= 0) request = 1;
            int count = input.read(buffer, 0, request);
            if (count < 0) break;
            if (count == 0) {
                // Certains fournisseurs SAF ont des flux non conformes qui
                // renvoient temporairement zéro ; progresser d'un octet ou EOF.
                int value = input.read();
                if (value < 0) break;
                if (total >= expectedLength)
                    return new ReadResult(total, toHex(digest.digest()), true);
                digest.update((byte) value);
                total++;
                continue;
            }
            if ((long) count > remaining) {
                if (remaining > 0L) digest.update(buffer, 0, (int) remaining);
                return new ReadResult(expectedLength, toHex(digest.digest()), true);
            }
            digest.update(buffer, 0, count);
            total += count;
        }
        return new ReadResult(total, toHex(digest.digest()), false);
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 indisponible", impossible);
        }
    }

    private static String toHex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            result[i * 2] = HEX[value >>> 4];
            result[i * 2 + 1] = HEX[value & 0x0f];
        }
        return new String(result);
    }

    private static boolean isValidEntry(RecoveryRetentionRegistry.Entry entry) {
        return entry != null && entry.recoveredLengthBytes > 0L
                && safeRecoveredLeaf(entry.recoveredName)
                && isLowerHexSha256(entry.sha256)
                && isContentUri(entry.treeUri) && isContentUri(entry.documentUri);
    }

    private static boolean safeRecoveredLeaf(String value) {
        if (value == null || value.isEmpty() || value.length() > 512
                || value.equals(".") || value.equals("..")
                || value.contains("/") || value.contains("\\")
                || !value.toLowerCase(java.util.Locale.ROOT).endsWith(".gpx")
                || !value.toLowerCase(java.util.Locale.ROOT).contains("_recuperee")) return false;
        for (int i = 0; i < value.length(); i++) if (value.charAt(i) < 0x20) return false;
        return true;
    }

    private static boolean isLowerHexSha256(String value) {
        if (value == null || value.length() != 64) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f')) return false;
        }
        return true;
    }

    private static boolean isContentUri(String value) {
        return value != null && value.startsWith("content://") && value.length() <= 8192;
    }

    private static LocalCheck local(LocalStatus status) {
        return new LocalCheck(status, -1L, "");
    }

    private static SafCheck saf(SafStatus status) {
        return new SafCheck(status, -1L, "");
    }
}
