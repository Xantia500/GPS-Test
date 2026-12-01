package com.example.gpstest;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** Tests JVM de la liste d'autorisation des URI FileProvider sortantes. */
public final class ExportFilePolicyTest {
    private static int ok;
    private static int ko;

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("gpstest-export-policy-").toFile();
        File gpx = write(root, "track.GPX", "<gpx/>");
        File csv = write(root, "measurements.csv", "a,b\n1,2\n");
        File part = write(root, "track.gpx.part", "partial");
        File text = write(root, "notes.txt", "private");
        File directory = new File(root, "folder");
        directory.mkdir();
        File nested = write(directory, "nested.gpx", "<gpx/>");
        File outside = Files.createTempFile("gpstest-outside-", ".gpx").toFile();

        check("GPX direct et lisible autorisé", ExportFilePolicy.isAllowed(root, gpx));
        check("CSV direct et lisible autorisé", ExportFilePolicy.isAllowed(root, csv));
        check("fichier temporaire .part refusé", !ExportFilePolicy.isAllowed(root, part));
        check("fichier non GPX/CSV refusé", !ExportFilePolicy.isAllowed(root, text));
        check("répertoire refusé", !ExportFilePolicy.isAllowed(root, directory));
        check("fichier dans un sous-répertoire refusé", !ExportFilePolicy.isAllowed(root, nested));
        check("fichier hors du dossier d'export refusé", !ExportFilePolicy.isAllowed(root, outside));

        Path link = root.toPath().resolve("alias.gpx");
        try {
            Files.createSymbolicLink(link, nested.toPath());
            check("lien symbolique sortant du dossier refusé", !ExportFilePolicy.isAllowed(root, link.toFile()));
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
            check("test de lien symbolique ignoré car non pris en charge", true);
        }

        cleanup(root);
        outside.delete();
        System.out.println("ExportFilePolicyTest : " + ok + " réussis, " + ko + " échoués");
        if (ko != 0) throw new AssertionError(ko + " test(s) échoué(s)");
    }

    private static File write(File parent, String name, String content) throws Exception {
        File file = new File(parent, name);
        Files.write(file.toPath(), content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return file;
    }

    private static void cleanup(File dir) {
        File[] children = dir.listFiles();
        if (children != null) for (File child : children) {
            if (child.isDirectory()) cleanup(child); else child.delete();
        }
        dir.delete();
    }

    private static void check(String label, boolean condition) {
        if (condition) ok++;
        else { ko++; System.out.println("  ECHEC : " + label); }
    }
}
