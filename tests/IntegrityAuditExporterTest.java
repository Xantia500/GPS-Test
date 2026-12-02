package com.example.gpstest;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Tests JVM de confinement, publication et rétention des rapports d'audit. */
public final class IntegrityAuditExporterTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        exportIsConfinedAndCollisionResistant();
        symlinkedAuditDirectoryIsRejected();
        cleanupOnlyRemovesExpiredGeneratedFiles();
        System.out.printf("IntegrityAuditExporterTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void exportIsConfinedAndCollisionResistant() throws Exception {
        File root = Files.createTempDirectory("gpstest-audit-export-").toFile();
        try {
            File cache = new File(root, "cache");
            File internal = new File(root, "internal");
            cache.mkdirs(); internal.mkdirs();
            TestContext context = new TestContext(cache);
            RecoveryIntegrityAudit.Report report = RecoveryIntegrityAudit.audit(null);

            Uri firstUri = IntegrityAuditExporter.export(context, report);
            Uri secondUri = IntegrityAuditExporter.export(context, report);
            File directory = new File(cache, "integrity-audit");
            File[] reports = directory.listFiles((dir, name) -> name.startsWith("gpstest-integrity-audit-")
                    && name.endsWith(".txt"));
            check(firstUri != null && secondUri != null
                            && firstUri.toString().startsWith("content://com.example.gpstest.files/"),
                    "l'export publie une URI FileProvider de lecture seule");
            check(reports != null && reports.length == 2,
                    "deux exports au même timestamp obtiennent deux noms distincts");
            if (reports != null) {
                for (File file : reports) {
                    String content = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                    check(content.contains("mode=READ_ONLY") && !content.contains("content://private"),
                            "le fichier publié ne contient que le rapport expurgé");
                    check(file.getParentFile().getCanonicalFile().equals(directory.getCanonicalFile()),
                            "le rapport final reste dans le sous-dossier cache dédié");
                }
            }
            File[] temps = directory.listFiles((dir, name) -> name.startsWith(".audit-") && name.endsWith(".part"));
            check(temps != null && temps.length == 0, "aucun fichier temporaire n'est laissé après publication");
        } finally {
            deleteTree(root);
        }
    }

    private static void symlinkedAuditDirectoryIsRejected() throws Exception {
        File root = Files.createTempDirectory("gpstest-audit-symlink-").toFile();
        try {
            File cache = new File(root, "cache");
            File outside = new File(root, "outside");
            cache.mkdirs(); outside.mkdirs();
            Files.createSymbolicLink(new File(cache, "integrity-audit").toPath(), outside.toPath());
            boolean rejected = false;
            try {
                IntegrityAuditExporter.export(new TestContext(cache), RecoveryIntegrityAudit.audit(null));
            } catch (java.io.IOException expected) {
                rejected = true;
            }
            check(rejected, "un dossier integrity-audit redirigé par lien symbolique est refusé");
            String[] leftovers = outside.list();
            check(leftovers != null && leftovers.length == 0,
                    "aucun rapport n'est écrit hors du cache en présence d'un lien symbolique");
        } finally {
            deleteTree(root);
        }
    }

    private static void cleanupOnlyRemovesExpiredGeneratedFiles() throws Exception {
        File root = Files.createTempDirectory("gpstest-audit-cleanup-").toFile();
        try {
            File cache = new File(root, "cache");
            File directory = new File(cache, "integrity-audit");
            directory.mkdirs();
            File expired = new File(directory, "gpstest-integrity-audit-expired.txt");
            Files.write(expired.toPath(), "expired".getBytes(StandardCharsets.UTF_8));
            expired.setLastModified(System.currentTimeMillis() - 31L * 24L * 60L * 60L * 1000L);
            File abandoned = new File(directory, ".audit-abandoned.part");
            Files.write(abandoned.toPath(), "partial".getBytes(StandardCharsets.UTF_8));
            abandoned.setLastModified(System.currentTimeMillis() - 25L * 60L * 60L * 1000L);
            File recent = new File(directory, "gpstest-integrity-audit-recent.txt");
            Files.write(recent.toPath(), "recent".getBytes(StandardCharsets.UTF_8));
            File unrelated = new File(directory, "user-note.txt");
            Files.write(unrelated.toPath(), "keep".getBytes(StandardCharsets.UTF_8));

            IntegrityAuditExporter.export(new TestContext(cache), RecoveryIntegrityAudit.audit(null));
            check(!expired.exists(), "un ancien rapport de plus de 30 jours est nettoyé");
            check(!abandoned.exists(), "un temporaire abandonné de plus de 24 heures est nettoyé");
            check(recent.isFile(), "un rapport récent potentiellement partagé est conservé");
            check(unrelated.isFile(), "un fichier non généré par l'exporteur n'est jamais supprimé");
        } finally {
            deleteTree(root);
        }
    }

    private static final class TestContext extends Context {
        private final File cache;
        TestContext(File cache) { this.cache = cache; }
        @Override public File getCacheDir() { return cache; }
        @Override public String getPackageName() { return "com.example.gpstest"; }
    }

    private static void check(boolean value, String message) {
        if (value) passed++;
        else { failed++; System.err.println("ECHEC : " + message); }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists() && !Files.isSymbolicLink(file.toPath())) return;
        if (Files.isSymbolicLink(file.toPath())) { file.delete(); return; }
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
