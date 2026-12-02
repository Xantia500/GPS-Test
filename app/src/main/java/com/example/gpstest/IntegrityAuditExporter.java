package com.example.gpstest;

import android.content.Context;
import android.net.Uri;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Exporte un rapport d'audit expurgé via une zone cache dédiée de FileProvider. */
public final class IntegrityAuditExporter {
    private static final String DIRECTORY = "integrity-audit";
    private static final String PREFIX = "gpstest-integrity-audit-";
    private static final String SUFFIX = ".txt";
    private static final int MAX_REPORTS = 5;

    private IntegrityAuditExporter() { }

    /**
     * Écrit/synchronise un rapport en cache, le publie par renommage et renvoie
     * une URI FileProvider en lecture seule. Aucun chemin externe ni URI SAF
     * n'est ajouté au document ; le contenu provient du rapport expurgé.
     */
    public static Uri export(Context context, RecoveryIntegrityAudit.Report report)
            throws IOException {
        if (context == null || report == null) throw new IOException("Rapport d'audit indisponible");
        File cache = context.getCacheDir();
        if (cache == null) throw new IOException("Cache applicatif indisponible");
        File directory = new File(cache, DIRECTORY);
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory())
            throw new IOException("Impossible de préparer le cache du rapport");
        File canonicalDirectory = directory.getCanonicalFile();
        if (!canonicalDirectory.isDirectory()) throw new IOException("Dossier du rapport invalide");

        File temporary = File.createTempFile(".audit-", ".part", canonicalDirectory);
        File target = null;
        boolean published = false;
        try {
            byte[] content = report.toRedactedText().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream output = new FileOutputStream(temporary, false)) {
                output.write(content);
                output.flush();
                output.getFD().sync();
            }
            for (int suffix = 0; suffix < 100; suffix++) {
                String name = PREFIX + report.capturedAtMs + (suffix == 0 ? "" : "-" + suffix) + SUFFIX;
                File candidate = new File(canonicalDirectory, name);
                if (!candidate.exists()) { target = candidate; break; }
            }
            if (target == null) throw new IOException("Impossible de réserver le nom du rapport");
            if (!canonicalDirectory.equals(target.getCanonicalFile().getParentFile()))
                throw new IOException("Destination du rapport hors du cache autorisé");
            if (!temporary.renameTo(target)) throw new IOException("Publication du rapport impossible");
            published = true;
            pruneOldReports(canonicalDirectory, target);
            return FileProvider.getUriForFile(context,
                    context.getPackageName() + ".files", target);
        } finally {
            if (!published && temporary.exists()) temporary.delete();
        }
    }

    /** Ne retire que les anciens rapports générés par cette classe dans son cache dédié. */
    private static void pruneOldReports(File directory, File keep) {
        File[] candidates = directory.listFiles((dir, name) -> name.startsWith(PREFIX)
                && name.endsWith(SUFFIX));
        if (candidates == null || candidates.length <= MAX_REPORTS) return;
        java.util.Arrays.sort(candidates, (left, right) ->
                Long.compare(left.lastModified(), right.lastModified()));
        int remove = candidates.length - MAX_REPORTS;
        for (File candidate : candidates) {
            if (remove <= 0) break;
            if (candidate.equals(keep)) continue;
            try {
                if (directory.getCanonicalFile().equals(candidate.getCanonicalFile().getParentFile())
                        && candidate.isFile() && candidate.getName().startsWith(PREFIX)
                        && candidate.getName().endsWith(SUFFIX) && candidate.delete()) {
                    remove--;
                }
            } catch (IOException | SecurityException ignored) {
                // Le cache peut être nettoyé par le système ; ne jamais élargir le périmètre.
            }
        }
    }
}
