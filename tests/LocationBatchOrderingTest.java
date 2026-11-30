package com.example.gpstest;

import android.location.Location;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Tests de copie et d'ordre monotone des batches Android Location. */
public final class LocationBatchOrderingTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        Location a = at(300L);
        Location b = at(100L);
        Location c = at(200L);
        List<Location> ordered = LocationBatchOrdering.copyAndOrder(Arrays.asList(a, b, c));
        check(ordered.size() == 3, "les trois positions sont conservées");
        check(ordered.get(0).getElapsedRealtimeNanos() == 100L
                && ordered.get(1).getElapsedRealtimeNanos() == 200L
                && ordered.get(2).getElapsedRealtimeNanos() == 300L,
                "le batch entièrement horodaté est trié sur elapsedRealtimeNanos");
        check(ordered.get(0) != b, "les Location sont copiées pour détacher les objets OEM");
        check(immutable(ordered), "la liste renvoyée est non modifiable");

        List<Location> timed = Arrays.asList(at(1_000_000_000L), at(1_250_000_000L));
        check(LocationBatchOrdering.fixAgeAtReceiptMs(timed, 1_500L) == 250L,
                "l'âge du fix le plus récent est calculé à la réception réelle du batch");
        check(LocationBatchOrdering.fixAgeAtReceiptMs(timed, 1_200L) == -1L,
                "un timestamp de fix postérieur à la réception n'entraîne jamais un âge négatif");
        check(LocationBatchOrdering.fixAgeAtReceiptMs(
                        Arrays.asList(at(1_000_000_000L), at(0L)), 1_500L) == -1L,
                "l'âge du batch reste inconnu si un timestamp monotone manque");
        check(LocationBatchOrdering.fixAgeAtReceiptMs(Collections.emptyList(), 1_500L) == -1L,
                "un batch vide ne fabrique pas d'âge de fix");

        Location unknown = at(0L);
        List<Location> withUnknown = LocationBatchOrdering.copyAndOrder(Arrays.asList(a, unknown, b));
        check(withUnknown.get(0).getElapsedRealtimeNanos() == 300L
                && withUnknown.get(1).getElapsedRealtimeNanos() == 0L
                && withUnknown.get(2).getElapsedRealtimeNanos() == 100L,
                "si un timestamp manque, l'ordre OEM original est conservé");
        List<Location> empty = LocationBatchOrdering.copyAndOrder(null);
        check(empty.isEmpty(), "liste nulle traitée comme batch vide");
        boolean nullElementRejected = false;
        try { LocationBatchOrdering.copyAndOrder(Arrays.asList(at(1_000_000_000L), null)); }
        catch (IllegalArgumentException expected) { nullElementRejected = true; }
        check(nullElementRejected, "un élément Location nul invalide le batch au lieu de le tronquer silencieusement");
        boolean rejected = false;
        List<Location> tooMany = new ArrayList<>();
        for (int i = 0; i <= LocationBatchOrdering.MAX_BATCH_LOCATIONS; i++) tooMany.add(at(i + 1L));
        try { LocationBatchOrdering.copyAndOrder(tooMany); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "batch au-delà de la borne explicite refusé avant allocation/copie complète");

        System.out.printf("LocationBatchOrderingTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static Location at(long elapsed) {
        Location location = new Location("gps");
        location.setElapsedRealtimeNanos(elapsed);
        return location;
    }
    private static boolean immutable(List<Location> items) {
        try { items.add(at(1L)); return false; }
        catch (UnsupportedOperationException expected) { return true; }
    }
    private static void check(boolean ok, String label) {
        if (ok) { passed++; System.out.println("OK   " + label); }
        else { failed++; System.err.println("FAIL " + label); }
    }
}
