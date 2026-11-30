package com.example.gpstest;

/** Vérifie que le tampon d'affichage NMEA est borné en lignes et en caractères. */
public final class TrackingStateNmeaBufferTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        TrackingState state = TrackingState.get();
        state.clearExpertNmeaLines();
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 5000; i++) huge.append('X');
        state.appendExpertNmeaLine(huge.toString());
        check(state.getExpertNmeaLinesTruncated() == 1L,
                "une trame excessive est tronquée pour l'affichage et comptée");
        check(state.getExpertNmeaText().length() < 1200,
                "une seule trame ne peut dépasser le plafond de rendu");
        for (int i = 0; i < 250; i++) state.appendExpertNmeaLine("$GPTEST," + i);
        String text = state.getExpertNmeaText();
        int lineCount = text.isEmpty() ? 0 : text.split("\n").length;
        check(lineCount <= 200, "le tampon conserve au plus 200 lignes");
        check(state.getExpertNmeaLinesEvicted() > 0L,
                "les anciennes lignes évincées sont comptabilisées");
        check(text.length() <= 32 * 1024,
                "le tampon total reste plafonné à 32 Kio de caractères");
        state.clearExpertNmeaLines();
        check(state.getExpertNmeaLinesTruncated() == 0L
                && state.getExpertNmeaLinesEvicted() == 0L,
                "clear remet aussi les compteurs d'affichage à zéro");
        System.out.printf("TrackingStateNmeaBufferTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean ok, String label) {
        if (ok) { passed++; System.out.println("OK   " + label); }
        else { failed++; System.err.println("FAIL " + label); }
    }
}
