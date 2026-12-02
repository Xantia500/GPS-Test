package com.example.gpstest;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicInteger;

/** Tests JVM du SHA-256 de préfixe transmis au writer GPX, sans reset du flux actif. */
public final class GpxPrefixDigestOutputStreamTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        File file = Files.createTempFile("gpstest-prefix-digest-", ".gpx").toFile();
        try (FileOutputStream raw = new FileOutputStream(file, false)) {
            GpxPrefixDigestOutputStream digest = new GpxPrefixDigestOutputStream(raw);
            byte[] first = "abc".getBytes(StandardCharsets.UTF_8);
            digest.write(first, 0, first.length);
            digest.flush();
            check(digest.bytesWritten() == 3L, "le compteur suit les octets UTF-8 réellement transmis");
            String firstHash = digest.snapshotSha256(file, 3L);
            check("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad".equals(firstHash),
                    "le premier snapshot correspond au SHA-256 standard de abc");

            digest.write("def".getBytes(StandardCharsets.UTF_8));
            digest.flush();
            String secondHash = digest.snapshotSha256(file, 6L);
            check("bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721".equals(secondHash),
                    "le second snapshot couvre exactement abcdef");
            check(!firstHash.equals(secondHash), "un snapshot n'a pas réinitialisé le digest vivant");
            check(digest.bytesWritten() == file.length(), "longueur du digest et du fichier concordent");

            boolean lengthRejected = false;
            try { digest.snapshotSha256(file, 5L); }
            catch (java.io.IOException expected) { lengthRejected = true; }
            check(lengthRejected, "un checkpoint de longueur différente du flux est refusé");
            check(GpxPrefixDigestOutputStream.isSha256(secondHash), "empreinte canonique en hexadécimal acceptée");
            check(!GpxPrefixDigestOutputStream.isSha256("ABC" + secondHash.substring(3)),
                    "hexadécimal majuscule/non canonique refusé");
            GpxDigestPerformanceSnapshot stats = digest.performanceSnapshot();
            check(stats.snapshotCount == 3L, "les deux snapshots et l'essai invalide sont comptabilisés");
            check(stats.cloneSnapshotCount + stats.fallbackSnapshotCount == 2L,
                    "chaque snapshot réussi utilise une stratégie mesurée");
            check(stats.failedSnapshotCount == 1L, "l'essai de longueur incohérente est compté comme échec");
            check(stats.bytesWritten == 6L && stats.lastCheckpointLength == 5L,
                    "le diagnostic expose les octets et la dernière longueur demandée");
            check(!stats.lastSnapshotSucceeded, "le diagnostic ne masque pas l'échec le plus récent");
            check(stats.lastSnapshotDurationNanos >= 0L
                            && stats.maxSnapshotDurationNanos >= stats.lastSnapshotDurationNanos,
                    "les durées monotones restent cohérentes");
            check(!stats.providerName.isEmpty(), "le nom du provider est diagnostiqué");
        } finally {
            file.delete();
        }
        File fallbackFile = Files.createTempFile("gpstest-prefix-fallback-", ".gpx").toFile();
        try (FileOutputStream raw = new FileOutputStream(fallbackFile, false)) {
            AtomicInteger cloneAttempts = new AtomicInteger();
            MessageDigest realDigest = MessageDigest.getInstance("SHA-256");
            GpxPrefixDigestOutputStream fallback = new GpxPrefixDigestOutputStream(
                    raw, realDigest, source -> {
                        cloneAttempts.incrementAndGet();
                        throw new CloneNotSupportedException("provider simulé non clonable");
                    });
            fallback.write("abc".getBytes(StandardCharsets.UTF_8));
            fallback.flush();
            check("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
                            .equals(fallback.snapshotSha256(fallbackFile, 3L)),
                    "le repli relit le préfixe et conserve le vecteur SHA standard");
            fallback.write("def".getBytes(StandardCharsets.UTF_8));
            fallback.flush();
            check("bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721"
                            .equals(fallback.snapshotSha256(fallbackFile, 6L)),
                    "le repli produit le hash du préfixe étendu");
            GpxDigestPerformanceSnapshot fallbackStats = fallback.performanceSnapshot();
            check(cloneAttempts.get() == 1,
                    "l'absence de clonage est détectée une fois et mise en cache");
            check(fallbackStats.cloneCapabilityKnown && !fallbackStats.cloneSupported,
                    "le diagnostic distingue un provider non clonable");
            check(fallbackStats.fallbackSnapshotCount == 2L
                            && fallbackStats.fallbackBytesRead == 9L,
                    "les relectures cumulées sont comptabilisées exactement");
            check(fallbackStats.cloneSnapshotCount == 0L,
                    "aucun snapshot fallback n'est présenté comme un clone");
            check(fallbackStats.lastSnapshotUsedFallback && fallbackStats.lastSnapshotSucceeded,
                    "la stratégie et le résultat du dernier snapshot sont visibles");
        } finally {
            fallbackFile.delete();
        }

        System.out.printf("GpxPrefixDigestOutputStreamTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean value, String name) {
        if (value) passed++; else { failed++; System.out.println("ECHEC : " + name); }
    }
}
