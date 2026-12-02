package com.example.gpstest;

import android.content.Context;
import android.net.Uri;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Exporte un rapport d'audit expurgé via une zone cache dédiée de FileProvider. */
public final class IntegrityAuditExporter {
    private static final String DIRECTORY = "integrity-audit";
    private static final String PREFIX = "gpstest-integrity-audit-";
    private static final String SUFFIX = ".txt";
    private static final String TEMP_PREFIX = ".audit-";
    private static final String TEMP_SUFFIX = ".part";
    private static final int MAX_REPORT_BYTES = 256 * 1024;
    private static final long REPORT_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final long TEMP_RETENTION_MS = 24L * 60L * 60L * 1000L;
    private static final Object EXPORT_LOCK = new Object();

    private IntegrityAuditExporter() { }

    /**
     * Écrit/synchronise un rapport en cache, le publie par renommage et renvoie
     * une URI FileProvider en lecture seule. La méthode est sérialisée dans le
     * processus ; les noms finaux utilisent un UUID pour éviter les collisions
     * entre plusieurs exports réalisés au même instant.
     */
    public static Uri export(Context context, RecoveryIntegrityAudit.Report report)
            throws IOException {
        if (context == null || report == null) throw new IOException("Rapport d'audit indisponible");
        synchronized (EXPORT_LOCK) {
            return exportLocked(context, report);
        }
    }

    private static Uri exportLocked(Context context, RecoveryIntegrityAudit.Report report)
            throws IOException {
        File cache = context.getCacheDir();
        if (cache == null) throw new IOException("Cache applicatif indisponible");
        File canonicalCache = cache.getCanonicalFile();
        if (!canonicalCache.isDirectory()) throw new IOException("Cache applicatif invalide");

        File directory = new File(canonicalCache, DIRECTORY);
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory())
            throw new IOException("Impossible de préparer le cache du rapport");
        File canonicalDirectory = directory.getCanonicalFile();
        if (!canonicalDirectory.isDirectory()
                || !canonicalCache.equals(canonicalDirectory.getParentFile())
                || !DIRECTORY.equals(canonicalDirectory.getName())) {
            throw new IOException("Dossier du rapport hors du cache autorisé");
        }

        byte[] content = report.toRedactedText().getBytes(StandardCharsets.UTF_8);
        if (content.length == 0 || content.length > MAX_REPORT_BYTES)
            throw new IOException("Rapport d'audit trop volumineux ou vide");

        File temporary = File.createTempFile(TEMP_PREFIX, TEMP_SUFFIX, canonicalDirectory);
        File target = null;
        boolean published = false;
        try {
            try (FileOutputStream output = new FileOutputStream(temporary, false)) {
                output.write(content);
                output.flush();
                output.getFD().sync();
            }

            for (int attempt = 0; attempt < 8; attempt++) {
                File candidate = new File(canonicalDirectory, PREFIX + report.capturedAtMs
                        + "-" + UUID.randomUUID().toString() + SUFFIX);
                if (!candidate.exists()
                        && canonicalDirectory.equals(candidate.getCanonicalFile().getParentFile())) {
                    target = candidate;
                    break;
                }
            }
            if (target == null) throw new IOException("Impossible de réserver le nom du rapport");
            if (!temporary.renameTo(target)) throw new IOException("Publication du rapport impossible");

            final Uri uri;
            try {
                uri = FileProvider.getUriForFile(context,
                        context.getPackageName() + ".files", target);
            } catch (RuntimeException providerFailure) {
                // Ne conserve pas un rapport orphelin si l'autorité FileProvider est mal configurée.
                if (target.exists()) target.delete();
                throw new IOException("URI FileProvider du rapport indisponible", providerFailure);
            }
            if (uri == null) {
                if (target.exists()) target.delete();
                throw new IOException("URI FileProvider du rapport indisponible");
            }
            published = true;
            try {
                pruneExpiredFiles(canonicalDirectory, target, System.currentTimeMillis());
            } catch (RuntimeException ignored) {
                // Le nettoyage opportuniste du cache ne doit jamais invalider un export déjà publié.
            }
            return uri;
        } finally {
            if (!published && temporary.exists()) temporary.delete();
        }
    }

    /**
     * Ne supprime jamais les rapports récents susceptibles d'être encore lus
     * via une autorisation URI temporaire. Nettoie uniquement les rapports de
     * plus de 30 jours et les temporaires abandonnés depuis plus de 24 heures.
     */
    private static void pruneExpiredFiles(File directory, File keep, long now) {
        File[] candidates = directory.listFiles();
        if (candidates == null) return;
        final File canonicalDirectory;
        try {
            canonicalDirectory = directory.getCanonicalFile();
        } catch (IOException | SecurityException unavailable) {
            return;
        }
        for (File candidate : candidates) {
            if (candidate.equals(keep)) continue;
            String name = candidate.getName();
            boolean report = name.startsWith(PREFIX) && name.endsWith(SUFFIX);
            boolean temporary = name.startsWith(TEMP_PREFIX) && name.endsWith(TEMP_SUFFIX);
            if (!report && !temporary) continue;
            long retention = report ? REPORT_RETENTION_MS : TEMP_RETENTION_MS;
            long modified = candidate.lastModified();
            if (modified <= 0L || now < modified || now - modified < retention) continue;
            try {
                File canonical = candidate.getCanonicalFile();
                if (canonicalDirectory.equals(canonical.getParentFile())
                        && canonical.equals(candidate.getAbsoluteFile())
                        && candidate.isFile()) {
                    candidate.delete();
                }
            } catch (IOException | SecurityException ignored) {
                // Le cache peut être nettoyé par Android ; ne jamais élargir le périmètre.
            }
        }
    }
}
