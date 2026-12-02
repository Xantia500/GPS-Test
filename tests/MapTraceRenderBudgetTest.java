package com.example.gpstest;

public final class MapTraceRenderBudgetTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        MapTraceRenderBudget.Plan manySegments = MapTraceRenderBudget.calculate(
                250_000, 2_000, 20_000, 2_000);
        check("250 000 points et 2 000 segments restent sous le budget global",
                manySegments.upperBoundPoints <= 20_000
                        && manySegments.renderableSegments == 2_000
                        && manySegments.regularPointBudget == 16_000);
        check("les extrémités de 2 000 segments sont réservées dans le budget",
                manySegments.stride == 16 && manySegments.upperBoundPoints == 19_625);

        MapTraceRenderBudget.Plan oneSegment = MapTraceRenderBudget.calculate(
                250_000, 1, 20_000, 2_000);
        check("une longue trace conserve un budget proche du maximum global",
                oneSegment.renderableSegments == 1
                        && oneSegment.regularPointBudget == 19_998
                        && oneSegment.upperBoundPoints <= 20_000);

        MapTraceRenderBudget.Plan belowBudget = MapTraceRenderBudget.calculate(
                12_345, 150, 20_000, 2_000);
        check("une trace déjà sous le plafond conserve tous ses points",
                belowBudget.stride == 1 && belowBudget.upperBoundPoints == 12_345);

        MapTraceRenderBudget.Plan segmentLimit = MapTraceRenderBudget.calculate(
                250_000, 5_000, 20_000, 2_000);
        check("les segments non affichables ne gonflent pas la réserve d'extrémités",
                segmentLimit.renderableSegments == 2_000
                        && segmentLimit.upperBoundPoints <= 20_000);

        MapTraceRenderBudget.Plan tiny = MapTraceRenderBudget.calculate(2, 1, 1, 10);
        check("budget demandé inférieur à deux points reste sûr pour les extrémités",
                tiny.stride >= 1 && tiny.upperBoundPoints <= 2
                        && tiny.renderableSegments == 1);

        java.util.ArrayList<java.util.List<MapPoint>> splitLines = new java.util.ArrayList<>();
        for (int segment = 0; segment < 2_000; segment++) {
            java.util.ArrayList<MapPoint> line = new java.util.ArrayList<>();
            for (int point = 0; point < 12; point++) {
                line.add(new MapPoint(45.0 + point * 0.00001, -2.0 + segment * 0.00001));
            }
            splitLines.add(line);
        }
        MapTraceRenderBudget.CompactionResult compacted =
                MapTraceRenderBudget.compactOverlayLines(splitLines, 20_000, 2_000);
        check("compaction après split limite 24 000 points à 20 000",
                compacted.sourcePoints == 24_000 && compacted.renderedPoints <= 20_000
                        && compacted.compacted && compacted.lines.size() == 2_000);
        check("la compaction conserve les extrémités de chaque overlay",
                compacted.lines.get(0).get(0) == splitLines.get(0).get(0)
                        && compacted.lines.get(0).get(compacted.lines.get(0).size() - 1)
                            == splitLines.get(0).get(11)
                        && compacted.lines.get(1).get(compacted.lines.get(1).size() - 1)
                            == splitLines.get(1).get(11));
        check("les lignes compactées sont immuables",
                isImmutable(compacted.lines.get(0)) && isImmutableLines(compacted.lines));

        java.util.ArrayList<MapPoint> mutableSourceLine = new java.util.ArrayList<>();
        MapPoint sourceFirst = new MapPoint(48.0, 2.0);
        MapPoint sourceMiddle = new MapPoint(48.1, 2.1);
        MapPoint sourceLast = new MapPoint(48.2, 2.2);
        mutableSourceLine.add(sourceFirst);
        mutableSourceLine.add(sourceMiddle);
        mutableSourceLine.add(sourceLast);
        java.util.ArrayList<java.util.List<MapPoint>> mutableSource = new java.util.ArrayList<>();
        mutableSource.add(mutableSourceLine);
        MapTraceRenderBudget.CompactionResult published =
                MapTraceRenderBudget.compactOverlayLines(mutableSource, 10, 10);
        mutableSourceLine.set(1, new MapPoint(0.0, 0.0));
        mutableSource.clear();
        check("le résultat publié ne conserve aucun alias mutable des listes sources",
                published.lines.size() == 1 && published.lines.get(0).size() == 3
                        && published.lines.get(0).get(0) == sourceFirst
                        && published.lines.get(0).get(1) == sourceMiddle
                        && published.lines.get(0).get(2) == sourceLast);

        MapTraceRenderBudget.Plan empty = MapTraceRenderBudget.calculate(0, 0, 20_000, 2_000);
        check("entrée vide ne réserve aucun point", empty.upperBoundPoints == 0
                && empty.renderableSegments == 0);

        java.util.Random random = new java.util.Random(0x426L);
        boolean randomCasesBounded = true;
        boolean randomCasesKeepEndpoints = true;
        for (int run = 0; run < 40; run++) {
            java.util.ArrayList<java.util.List<MapPoint>> source = new java.util.ArrayList<>();
            int segmentCount = 1 + random.nextInt(80);
            for (int segment = 0; segment < segmentCount; segment++) {
                int length = 2 + random.nextInt(180);
                java.util.ArrayList<MapPoint> line = new java.util.ArrayList<>(length);
                for (int i = 0; i < length; i++) {
                    line.add(new MapPoint(40.0 + segment * 0.00001 + i * 0.000001,
                            -3.0 + segment * 0.00001 + i * 0.000002));
                }
                source.add(line);
            }
            MapTraceRenderBudget.CompactionResult result =
                    MapTraceRenderBudget.compactOverlayLines(source, 1_000, 80);
            randomCasesBounded &= result.renderedPoints <= 1_000 && result.lines.size() <= 80;
            for (int i = 0; i < result.lines.size(); i++) {
                java.util.List<MapPoint> original = source.get(i);
                java.util.List<MapPoint> actual = result.lines.get(i);
                randomCasesKeepEndpoints &= actual.size() >= 2
                        && actual.get(0) == original.get(0)
                        && actual.get(actual.size() - 1) == original.get(original.size() - 1);
            }
        }
        check("40 distributions déterministes restent sous le budget global",
                randomCasesBounded);
        check("les 40 distributions conservent les extrémités de chaque overlay gardé",
                randomCasesKeepEndpoints);

        System.out.printf("MapTraceRenderBudgetTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) throw new AssertionError(failed + " tests échoués");
    }

    private static boolean isImmutable(java.util.List<MapPoint> lines) {
        try { lines.add(new MapPoint(0.0, 0.0)); return false; }
        catch (UnsupportedOperationException expected) { return true; }
    }

    private static boolean isImmutableLines(java.util.List<java.util.List<MapPoint>> lines) {
        try { lines.add(java.util.Collections.emptyList()); return false; }
        catch (UnsupportedOperationException expected) { return true; }
    }

    private static void check(String label, boolean condition) {
        if (condition) passed++; else failed++;
        System.out.println((condition ? "OK   " : "FAIL ") + label);
    }
}
