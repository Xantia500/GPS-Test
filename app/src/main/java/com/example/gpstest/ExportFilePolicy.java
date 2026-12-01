package com.example.gpstest;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/** Allow-list for files that may receive an outbound FileProvider URI. */
public final class ExportFilePolicy {
    private ExportFilePolicy() { }

    /**
     * Only regular, readable GPX/CSV files directly inside the app export
     * directory are shareable. Canonical-path comparison rejects symlinks
     * and traversal into staging, map, registry or private subdirectories.
     */
    public static boolean isAllowed(File exportRoot, File candidate) {
        if (exportRoot == null || candidate == null) return false;
        try {
            File root = exportRoot.getCanonicalFile();
            File file = candidate.getCanonicalFile();
            if (!file.isFile() || !file.canRead()) return false;
            File parent = file.getParentFile();
            if (parent == null || !root.equals(parent)) return false;
            String name = file.getName().toLowerCase(Locale.ROOT);
            return name.endsWith(".gpx") || name.endsWith(".csv");
        } catch (IOException | SecurityException error) {
            return false;
        }
    }
}
