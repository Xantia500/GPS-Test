package com.example.gpstest;

import java.util.ArrayList;
import java.util.List;

public final class MapTraceSimplifierTest {
    private static int passed;
    private static int failed;

    private static void check(String label, boolean condition) {
        if (condition) passed++; else failed++;
        System.out.println((condition ? "  OK   " : "  FAIL ") + label);
    }

    public static void main(String[] args) {
        ArrayList<MapPoint> straight = new ArrayList<>();
        for (int i = 0; i <= 1000; i++) {
            straight.add(new MapPoint(48.0 + i * 0.00001, 2.0 + i * 0.00001));
        }
        MapTraceSimplifier.Result straightResult =
                MapTraceSimplifier.simplifyDetailed(straight, 5.0, 2000);
        List<MapPoint> simplified = straightResult.points;
        check("une ligne droite est simplifiée même si le budget dépasse l'entrée", simplified.size() <= 3);
        check("premier et dernier points conservés",
                simplified.get(0) == straight.get(0)
                        && simplified.get(simplified.size() - 1) == straight.get(straight.size() - 1));
        check("une trace simple n'utilise pas le fallback borné",
                !straightResult.boundedFallbackUsed && straightResult.fallbackEvaluations == 0L);

        ArrayList<MapPoint> bend = new ArrayList<>();
        bend.add(new MapPoint(0, 0));
        bend.add(new MapPoint(0, 0.001));
        bend.add(new MapPoint(0.001, 0.001));
        bend.add(new MapPoint(0.002, 0.001));
        List<MapPoint> preservedBend = MapTraceSimplifier.simplify(bend, 5.0, 10);
        check("un virage dépassant la tolérance est conservé", preservedBend.size() >= 3);

        ArrayList<MapPoint> noisy = new ArrayList<>();
        for (int i = 0; i < 4000; i++) {
            double lon = i * 0.00001;
            double lat = 45 + ((i & 1) == 0 ? 0.00008 : -0.00008);
            noisy.add(new MapPoint(lat, lon));
        }
        MapTraceSimplifier.Result noisyResult = MapTraceSimplifier.simplifyDetailed(noisy, 0.1, 250);
        List<MapPoint> bounded = noisyResult.points;
        check("budget de points respecté pour une trace bruitée", bounded.size() <= 250);
        check("budget minimal conserve les deux extrémités",
                bounded.get(0) == noisy.get(0) && bounded.get(bounded.size() - 1) == noisy.get(noisy.size() - 1));
        check("le fallback est signalé et borne les évaluations DP",
                noisyResult.boundedFallbackUsed
                        && noisyResult.douglasPeuckerEvaluations
                            <= MapTraceSimplifier.maxDouglasPeuckerEvaluations(noisy.size())
                        && noisyResult.fallbackEvaluations <= noisy.size());
        check("le fallback conserve des représentants de la géométrie bruitée",
                bounded.size() > 2 && (bounded.get(1).latitude != noisy.get(0).latitude
                        || bounded.get(1).latitude != noisy.get(1).latitude));

        // Cas proche du vrai plafond de rendu utilisé par MapActivity.
        ArrayList<MapPoint> maximumTrace = new ArrayList<>(20_000);
        for (int i = 0; i < 20_000; i++) {
            double lon = i * 0.000005;
            double lat = 46.0 + ((i & 1) == 0 ? 0.00010 : -0.00010);
            maximumTrace.add(new MapPoint(lat, lon));
        }
        MapTraceSimplifier.Result maximumResult =
                MapTraceSimplifier.simplifyDetailed(maximumTrace, 0.1, 2_000);
        check("une trace pathologique de 20 000 points termine dans un budget de travail fixe",
                maximumResult.boundedFallbackUsed
                        && maximumResult.douglasPeuckerEvaluations
                            <= MapTraceSimplifier.maxDouglasPeuckerEvaluations(maximumTrace.size())
                        && maximumResult.fallbackEvaluations <= maximumTrace.size());
        check("le résultat pathologique reste inférieur au budget de 2 000 points",
                maximumResult.points.size() <= 2_000);
        check("les extrémités exactes de la trace de 20 000 points sont conservées",
                maximumResult.points.get(0) == maximumTrace.get(0)
                        && maximumResult.points.get(maximumResult.points.size() - 1)
                            == maximumTrace.get(maximumTrace.size() - 1));
        check("la liste retournée est immuable", isImmutable(maximumResult.points));

        List<MapPoint> twoPointBudget = MapTraceSimplifier.simplify(noisy, 0.1, 2);
        check("un budget de deux points conserve exactement les extrémités",
                twoPointBudget.size() == 2 && twoPointBudget.get(0) == noisy.get(0)
                        && twoPointBudget.get(1) == noisy.get(noisy.size() - 1));
        check("entrée vide renvoie une liste vide", MapTraceSimplifier.simplify(null, 1, 10).isEmpty());
        List<MapPoint> shortTrace = MapTraceSimplifier.simplify(bend, 1, 10);
        check("trace courte garde ses extrémités et son virage", shortTrace.size() >= 3
                && shortTrace.get(0) == bend.get(0)
                && shortTrace.get(shortTrace.size() - 1) == bend.get(bend.size() - 1));
        System.out.println("RESULTAT : " + passed + " réussis, " + failed + " échoués");
        if (failed > 0) throw new AssertionError(failed + " tests échoués");
    }

    private static boolean isImmutable(List<MapPoint> values) {
        try {
            values.add(new MapPoint(0, 0));
            return false;
        } catch (UnsupportedOperationException expected) {
            return true;
        }
    }
}
