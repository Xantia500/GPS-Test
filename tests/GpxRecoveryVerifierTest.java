package com.example.gpstest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;

/** Tests JVM du contrôle individuel local + SAF, exclusivement en lecture seule. */
public final class GpxRecoveryVerifierTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "gpstest-recovery-verifier-" + System.nanoTime());
        check(root.mkdirs(), "dossier temporaire créé");
        byte[] source = "<?xml version=\"1.0\"?><gpx><trk/></gpx>\n".getBytes("UTF-8");
        RecoveryRetentionRegistry.Entry entry = entry(source, "sample");
        FakeSafAccess saf = new FakeSafAccess(source);
        write(new File(root, entry.recoveredName), source);

        GpxRecoveryVerifier.Result match = GpxRecoveryVerifier.verify(entry, root, saf);
        check(match.isFullyVerified(), "copie locale et document SAF conformes par longueur + SHA-256");
        check(match.localStatus == GpxRecoveryVerifier.LocalStatus.VERIFIED,
                "état local conforme");
        check(match.safStatus == GpxRecoveryVerifier.SafStatus.VERIFIED,
                "état SAF conforme");
        check(match.localSha256.equals(entry.sha256) && match.safSha256.equals(entry.sha256),
                "les deux empreintes recalculées correspondent à l'empreinte publiée");
        check(saf.openReadCount == 1 && saf.permissionCheckCount == 1,
                "la vérification consulte l'autorisation puis relit une seule fois le document SAF");

        byte[] localCorrupt = "<?xml version=\"1.0\"?><gpx><BAD/></gpx>\n".getBytes("UTF-8");
        check(localCorrupt.length == source.length, "fixture de divergence locale de même longueur");
        write(new File(root, entry.recoveredName), localCorrupt);
        GpxRecoveryVerifier.Result localHashMismatch = GpxRecoveryVerifier.verify(entry, root, saf);
        check(localHashMismatch.localStatus == GpxRecoveryVerifier.LocalStatus.HASH_MISMATCH,
                "une altération locale de même longueur est détectée par SHA-256");
        check(localHashMismatch.safStatus == GpxRecoveryVerifier.SafStatus.VERIFIED,
                "une divergence locale n'empêche pas le diagnostic SAF indépendant");
        check(localHashMismatch.localSha256.length() == 64,
                "l'empreinte locale recalculée est conservée pour le diagnostic");

        byte[] localWrongLength = "short".getBytes("UTF-8");
        write(new File(root, entry.recoveredName), localWrongLength);
        GpxRecoveryVerifier.Result localLengthMismatch = GpxRecoveryVerifier.verify(entry, root, saf);
        check(localLengthMismatch.localStatus == GpxRecoveryVerifier.LocalStatus.LENGTH_MISMATCH,
                "une longueur locale différente est détectée avant le calcul du hash");
        check(localLengthMismatch.safStatus == GpxRecoveryVerifier.SafStatus.VERIFIED,
                "le contrôle du document SAF reste indépendant d'une longueur locale divergente");

        write(new File(root, entry.recoveredName), source);
        saf.bytes = "different-size".getBytes("UTF-8");
        GpxRecoveryVerifier.Result safLengthMismatch = GpxRecoveryVerifier.verify(entry, root, saf);
        check(safLengthMismatch.localStatus == GpxRecoveryVerifier.LocalStatus.VERIFIED,
                "la copie locale reste vérifiée quand le document SAF diverge");
        check(safLengthMismatch.safStatus == GpxRecoveryVerifier.SafStatus.LENGTH_MISMATCH,
                "une longueur SAF différente est détectée");

        saf.bytes = "<?xml version=\"1.0\"?><gpx><BAD/></gpx>\n".getBytes("UTF-8");
        check(saf.bytes.length == source.length, "fixture SAF de divergence de même longueur");
        GpxRecoveryVerifier.Result safHashMismatch = GpxRecoveryVerifier.verify(entry, root, saf);
        check(safHashMismatch.safStatus == GpxRecoveryVerifier.SafStatus.HASH_MISMATCH,
                "une altération SAF de même longueur est détectée par SHA-256");
        check(!safHashMismatch.isFullyVerified(), "une divergence SAF interdit le statut global conforme");

        saf.bytes = source;
        saf.permission = GpxRecoveryVerifier.PermissionState.MISSING;
        int readsBeforeMissingPermission = saf.openReadCount;
        GpxRecoveryVerifier.Result noPermission = GpxRecoveryVerifier.verify(entry, root, saf);
        check(noPermission.localStatus == GpxRecoveryVerifier.LocalStatus.VERIFIED,
                "la copie locale est contrôlée même si la permission SAF manque");
        check(noPermission.safStatus == GpxRecoveryVerifier.SafStatus.NO_PERMISSION,
                "permission SAF absente signalée distinctement");
        check(saf.openReadCount == readsBeforeMissingPermission,
                "aucune ouverture du document SAF sans permission persistante");

        saf.permission = GpxRecoveryVerifier.PermissionState.READ_ONLY;
        int readsBeforeReadOnlyPermission = saf.openReadCount;
        GpxRecoveryVerifier.Result readOnlyPermission = GpxRecoveryVerifier.verify(entry, root, saf);
        check(readOnlyPermission.isFullyVerified()
                        && readOnlyPermission.safStatus
                        == GpxRecoveryVerifier.SafStatus.VERIFIED_READ_ONLY_PERMISSION,
                "une permission persistante en lecture seule permet de vérifier le contenu sans prétendre au droit d'écriture");
        check(saf.openReadCount == readsBeforeReadOnlyPermission + 1,
                "un document lisible reste vérifié même si le droit d'écriture SAF a été révoqué");

        saf.permission = GpxRecoveryVerifier.PermissionState.CHECK_FAILED;
        GpxRecoveryVerifier.Result permissionError = GpxRecoveryVerifier.verify(entry, root, saf);
        check(permissionError.safStatus == GpxRecoveryVerifier.SafStatus.PERMISSION_CHECK_FAILED,
                "échec de consultation des permissions distingué d'une permission absente");

        saf.permission = GpxRecoveryVerifier.PermissionState.GRANTED;
        saf.throwOnRead = true;
        GpxRecoveryVerifier.Result providerError = GpxRecoveryVerifier.verify(entry, root, saf);
        check(providerError.safStatus == GpxRecoveryVerifier.SafStatus.READ_FAILED,
                "fournisseur SAF indisponible ou flux illisible signalé sans écriture");
        saf.throwOnRead = false;

        File missing = new File(root, entry.recoveredName);
        check(missing.delete(), "fixture locale supprimée pour le scénario absent");
        GpxRecoveryVerifier.Result localMissing = GpxRecoveryVerifier.verify(entry, root, saf);
        check(localMissing.localStatus == GpxRecoveryVerifier.LocalStatus.MISSING,
                "copie locale absente détectée");
        check(localMissing.safStatus == GpxRecoveryVerifier.SafStatus.VERIFIED,
                "le document SAF peut rester vérifié si la copie locale manque");

        File directoryAtFilePath = new File(root, entry.recoveredName);
        check(directoryAtFilePath.mkdir(), "répertoire créé à la place du fichier local");
        GpxRecoveryVerifier.Result notFile = GpxRecoveryVerifier.verify(entry, root, saf);
        check(notFile.localStatus == GpxRecoveryVerifier.LocalStatus.NOT_A_REGULAR_FILE,
                "un répertoire portant le nom attendu n'est pas accepté comme fichier");
        check(directoryAtFilePath.delete(), "répertoire fixture supprimé");

        GpxRecoveryVerifier.Result noDirectory = GpxRecoveryVerifier.verify(entry, null, saf);
        check(noDirectory.localStatus == GpxRecoveryVerifier.LocalStatus.DIRECTORY_UNAVAILABLE,
                "dossier local indisponible signalé");

        File outside = new File(root.getParentFile(), "gpstest-verifier-outside-" + System.nanoTime());
        write(outside, source);
        boolean symlinkCreated = false;
        try {
            Files.createSymbolicLink(new File(root, entry.recoveredName).toPath(), outside.toPath());
            symlinkCreated = true;
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            // Les systèmes ne permettant pas les liens symboliques restent testables sans ce cas.
        }
        if (symlinkCreated) {
            GpxRecoveryVerifier.Result outsideResult = GpxRecoveryVerifier.verify(entry, root, saf);
            check(outsideResult.localStatus == GpxRecoveryVerifier.LocalStatus.OUTSIDE_RECOVERY_DIRECTORY,
                    "un lien symbolique sortant du dossier de récupération est rejeté");
            check(new File(root, entry.recoveredName).delete(), "lien symbolique fixture supprimé");
        } else {
            check(true, "plateforme sans lien symbolique : scénario de confinement sauté");
        }
        check(outside.delete(), "fichier extérieur fixture supprimé");

        byte[] shortBytes = new byte[] {1, 2, 3};
        FakeSafAccess zeroRead = new FakeSafAccess(shortBytes) {
            @Override public InputStream openRead(String documentUri) {
                openReadCount++;
                return new ZeroOnceInputStream(bytes);
            }
        };
        RecoveryRetentionRegistry.Entry shortEntry = entry(shortBytes, "zero-read");
        write(new File(root, shortEntry.recoveredName), shortBytes);
        GpxRecoveryVerifier.Result zeroResult = GpxRecoveryVerifier.verify(shortEntry, root, zeroRead);
        check(zeroResult.isFullyVerified(), "un flux retournant temporairement zéro progresse sans boucle infinie");

        FakeSafAccess longSaf = new FakeSafAccess(new byte[source.length + 100_000]);
        GpxRecoveryVerifier.Result tooLong = GpxRecoveryVerifier.verify(entry, root, longSaf);
        check(tooLong.safStatus == GpxRecoveryVerifier.SafStatus.LENGTH_MISMATCH,
                "le premier octet SAF excédentaire suffit à détecter une longueur trop grande");
        check(tooLong.safBytesRead <= source.length + 1L,
                "la lecture SAF s'arrête au plus à longueur attendue + 1 octet");

        write(new File(root, entry.recoveredName), source);
        GpxRecoveryVerifier.Result invalid = GpxRecoveryVerifier.verify(null, root, saf);
        check(invalid.localStatus == GpxRecoveryVerifier.LocalStatus.INVALID_ENTRY
                        && invalid.safStatus == GpxRecoveryVerifier.SafStatus.INVALID_ENTRY,
                "entrée absente rejetée sans accès au stockage SAF");

        check(java.util.Arrays.equals(source, Files.readAllBytes(new File(root, entry.recoveredName).toPath())),
                "la vérification n'altère pas la copie locale conforme");
        check(java.util.Arrays.equals(source, saf.bytes),
                "la vérification n'altère pas les octets du document SAF simulé");

        deleteTree(root);
        System.out.println("GpxRecoveryVerifierTest : " + passed + " réussis, " + failed + " échoués");
        if (failed > 0) System.exit(1);
    }

    private static RecoveryRetentionRegistry.Entry entry(byte[] bytes, String suffix) throws Exception {
        return RecoveryRetentionRegistry.Entry.published(idFor(suffix), "session-" + suffix,
                2L, "source-" + suffix + ".gpx", "source-" + suffix + "_RECUPEREE.gpx",
                bytes.length, sha256(bytes), "content://provider/tree",
                "content://provider/document/" + suffix, "published-" + suffix + ".gpx",
                1_700_000_000_000L);
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder out = new StringBuilder(64);
        for (byte value : digest) out.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }

    private static void write(File file, byte[] bytes) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
            out.flush();
            out.getFD().sync();
        }
    }

    private static String idFor(String value) {
        String hex = Integer.toUnsignedString(value.hashCode(), 16);
        StringBuilder out = new StringBuilder(64);
        for (int i = hex.length(); i < 8; i++) out.append('0');
        out.append(hex);
        while (out.length() < 64) out.append('a');
        return out.toString();
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        if (file.exists() || Files.isSymbolicLink(file.toPath())) file.delete();
    }

    private static void check(boolean condition, String label) {
        if (condition) passed++;
        else { failed++; System.out.println("ECHEC : " + label); }
    }

    private static class FakeSafAccess implements GpxRecoveryVerifier.SafAccess {
        byte[] bytes;
        GpxRecoveryVerifier.PermissionState permission = GpxRecoveryVerifier.PermissionState.GRANTED;
        boolean throwOnRead;
        int permissionCheckCount;
        int openReadCount;

        FakeSafAccess(byte[] bytes) { this.bytes = bytes; }

        @Override public GpxRecoveryVerifier.PermissionState checkReadWritePermission(String treeUri) {
            permissionCheckCount++;
            return permission;
        }

        @Override public InputStream openRead(String documentUri) throws IOException {
            openReadCount++;
            if (throwOnRead) throw new IOException("provider unavailable");
            return new ByteArrayInputStream(bytes);
        }
    }

    private static final class ZeroOnceInputStream extends InputStream {
        private final ByteArrayInputStream delegate;
        private boolean zero = true;
        ZeroOnceInputStream(byte[] bytes) { delegate = new ByteArrayInputStream(bytes); }
        @Override public int read(byte[] buffer, int offset, int length) {
            if (zero) { zero = false; return 0; }
            return delegate.read(buffer, offset, length);
        }
        @Override public int read() { return delegate.read(); }
    }
}
