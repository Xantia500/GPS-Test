package com.example.gpstest;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Tests de la publication différée du résultat GPX nettoyé. */
public final class TrackCleanerDurabilityTest {
    private static int ok;
    private static int ko;

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("gpstest-cleaner-durable-").toFile();
        File source = new File(dir, "recording.gpx");
        StringBuilder xml = new StringBuilder(GpxWriter.header(
                GpxWriter.Version.V11, "Test", 1_795_000_000_000L));
        for (int i = 0; i < 4; i++) {
            GpxWriter.TrackPoint point = new GpxWriter.TrackPoint(
                    1_795_000_000_000L + i * 10_000L,
                    48.0 + i * 0.001, 2.0 + i * 0.001, 35.0 + i);
            xml.append(GpxWriter.pointXml(point, GpxWriter.Version.V11));
        }
        xml.append(GpxWriter.footer());
        byte[] sourceBytes = xml.toString().getBytes(StandardCharsets.UTF_8);
        Files.write(source.toPath(), sourceBytes);

        TrackCleaner.Outcome outcome = TrackCleaner.clean(source, 0.1d, 100d,
                GpxWriter.Version.V11, null);
        check("le nettoyage produit une copie distincte", outcome.success
                && outcome.file != null && !outcome.file.equals(source));
        check("la sortie publiée est un document GPX complet", outcome.success
                && GpxRecovery.isCompleteGpx(outcome.file));
        check("l'original reste identique octet pour octet", Arrays.equals(
                sourceBytes, Files.readAllBytes(source.toPath())));
        check("aucun fichier temporaire de nettoyage ne subsiste",
                countPrefix(dir, ".gpstest-clean-") == 0);
        check("aucun marqueur de réservation ne subsiste après succès",
                countSuffix(dir, ".reserve") == 0);

        cleanup(dir);
        System.out.println("TrackCleanerDurabilityTest : " + ok + " réussis, " + ko + " échoués");
        if (ko != 0) throw new AssertionError(ko + " test(s) échoué(s)");
    }

    private static int countPrefix(File dir, String prefix) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int count = 0;
        for (File file : files) if (file.getName().startsWith(prefix)) count++;
        return count;
    }

    private static int countSuffix(File dir, String suffix) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int count = 0;
        for (File file : files) if (file.getName().endsWith(suffix)) count++;
        return count;
    }

    private static void cleanup(File dir) {
        File[] children = dir.listFiles();
        if (children != null) for (File child : children) child.delete();
        dir.delete();
    }

    private static void check(String label, boolean condition) {
        if (condition) ok++;
        else { ko++; System.out.println("  ECHEC : " + label); }
    }
}
