package com.example.gpstest;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * Scénario de reprise bout-en-bout avec arrêt simulé à différentes frontières :
 * checkpoint committé, nouvelle session active, récupération locale, crash avant
 * acquittement puis retry idempotent et acquittement conditionnel.
 */
public final class SessionRecoveryCrashMatrixTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("gpstest-recovery-crash-matrix-").toFile();
        File files = new File(root, "internal");
        File external = new File(root, "external");
        files.mkdirs();
        external.mkdirs();
        TestContext context = new TestContext(files, external);
        File gpxDirectory = context.getExternalFilesDir(null);

        String prefix = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<gpx version=\"1.1\" creator=\"GPS Test\" "
                + "xmlns=\"http://www.topografix.com/GPX/1/1\">"
                + "<trk><name>interrupted</name><trkseg>"
                + "<trkpt lat=\"48.8566\" lon=\"2.3522\"><ele>35.0</ele></trkpt>";
        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        byte[] unsynchronizedTail = "TAIL_NOT_COVERED_BY_CHECKPOINT".getBytes(StandardCharsets.UTF_8);
        byte[] sourceBytes = new byte[prefixBytes.length + unsynchronizedTail.length];
        System.arraycopy(prefixBytes, 0, sourceBytes, 0, prefixBytes.length);
        System.arraycopy(unsynchronizedTail, 0, sourceBytes, prefixBytes.length,
                unsynchronizedTail.length);
        File source = new File(gpxDirectory, "interrupted-session.gpx");
        Files.write(source.toPath(), sourceBytes);

        section("Checkpoint durable puis rotation vers une nouvelle session");
        SessionJournal interrupted = SessionJournal.of("old-session-id", true,
                1_000L, 2_000L, true, false, 1L, 0, 1L, 0,
                source.getName(), prefixBytes.length, 7L);
        ok(SessionStore.write(context, interrupted),
                "le journal de l'ancienne session est écrit avec son checkpoint");
        SessionJournal newSession = SessionJournal.of("new-session-id", true,
                3_000L, 4_000L, false, false, 0L, 0, 0L, 0, "", 0L, 0L);
        ok(SessionStore.write(context, newSession),
                "une nouvelle session peut remplacer le journal courant");
        SessionJournal current = SessionStore.read(context);
        ok(current != null && "new-session-id".equals(current.sessionId),
                "le journal courant appartient à la nouvelle session");

        List<SessionJournal> pending = SessionStore.readRecoveries(context);
        SessionJournal expected = find(pending, "old-session-id", 7L);
        ok(expected != null, "l'ancien segment reste dans le registre multi-sessions");
        ok(expected != null && expected.safeLengthBytes == prefixBytes.length,
                "le registre conserve exactement l'offset du préfixe synchronisé");

        section("Récupération locale et crash avant acquittement");
        GpxRecovery.Result first = GpxRecovery.recover(gpxDirectory,
                expected.file, expected.safeLengthBytes);
        ok(first.isSuccess(), "le préfixe synchronisé est récupéré");
        File recovered = first.isSuccess()
                ? new File(gpxDirectory, first.recoveredFileName) : null;
        ok(recovered != null && GpxRecovery.isCompleteGpx(recovered),
                "la copie récupérée est un GPX complet");
        ok(Arrays.equals(sourceBytes, Files.readAllBytes(source.toPath())),
                "la source interrompue, y compris sa queue non synchronisée, reste intacte");
        ok(recovered != null && !contains(Files.readAllBytes(recovered.toPath()),
                        "TAIL_NOT_COVERED_BY_CHECKPOINT"),
                "les octets postérieurs au checkpoint ne sont jamais intégrés à la copie");

        // Simule la mort du processus après publication locale mais avant le
        // retrait du registre de récupération.
        GpxRecovery.Result retry = GpxRecovery.recover(gpxDirectory,
                expected.file, expected.safeLengthBytes);
        ok(retry.isSuccess(), "le retry après crash réussit sans intervention");
        ok(first.isSuccess() && retry.isSuccess()
                        && first.recoveredFileName.equals(retry.recoveredFileName),
                "le retry réutilise la même copie déterministe");
        ok(countRecoveredFiles(gpxDirectory) == 1,
                "le retry ne crée pas une seconde copie récupérée");

        section("Acquittement conditionnel et protection de la session courante");
        ok(SessionStore.clearRecoveryIfUnchanged(context, expected),
                "l'ancien snapshot peut être acquitté après récupération vérifiée");
        SessionJournal afterAck = SessionStore.read(context);
        ok(afterAck != null && "new-session-id".equals(afterAck.sessionId),
                "l'acquittement ancien ne supprime pas le journal de la nouvelle session");
        ok(find(SessionStore.readRecoveries(context), "old-session-id", 7L) == null,
                "seule l'entrée ancienne acquittée est retirée du registre");
        ok(Arrays.equals(sourceBytes, Files.readAllBytes(source.toPath())),
                "la source originale reste intacte après l'acquittement");

        deleteTree(root);
        System.out.printf("SessionRecoveryCrashMatrixTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static SessionJournal find(List<SessionJournal> entries, String id, long generation) {
        if (entries == null) return null;
        for (SessionJournal entry : entries) {
            if (id.equals(entry.sessionId) && generation == entry.segmentGeneration) return entry;
        }
        return null;
    }

    private static int countRecoveredFiles(File directory) {
        File[] files = directory.listFiles((dir, name) -> name.endsWith("_RECUPEREE.gpx"));
        return files == null ? 0 : files.length;
    }

    private static boolean contains(byte[] bytes, String value) {
        return new String(bytes, StandardCharsets.UTF_8).contains(value);
    }

    private static void section(String value) { System.out.println("\n=== " + value + " ==="); }
    private static void ok(boolean condition, String message) {
        if (condition) passed++;
        else { failed++; System.out.println("FAIL " + message); }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }

    private static final class TestContext extends Context {
        private final File files;
        private final File external;
        TestContext(File files, File external) { this.files = files; this.external = external; }
        @Override public File getFilesDir() { return files; }
        @Override public File getExternalFilesDir(String type) { return external; }
    }
}
