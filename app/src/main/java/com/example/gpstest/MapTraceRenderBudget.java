package com.example.gpstest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Répartit un budget global de points cartographiques entre l'échantillonnage
 * et les extrémités de segments, qui sont forcées dans chaque overlay.
 * Classe pure Java : le plafond peut être testé sans Android ni Mapsforge.
 */
public final class MapTraceRenderBudget {
    private MapTraceRenderBudget() { }

    public static final class Plan {
        public final int stride;
        public final int renderableSegments;
        public final int regularPointBudget;
        public final int upperBoundPoints;

        private Plan(int stride, int renderableSegments,
                     int regularPointBudget, int upperBoundPoints) {
            this.stride = Math.max(1, stride);
            this.renderableSegments = Math.max(0, renderableSegments);
            this.regularPointBudget = Math.max(1, regularPointBudget);
            this.upperBoundPoints = Math.max(0, upperBoundPoints);
        }
    }

    /** Résultat immutable de la compaction globale après découpe de l'antiméridien. */
    public static final class CompactionResult {
        public final List<List<MapPoint>> lines;
        public final int sourcePoints;
        public final int renderedPoints;
        public final int stride;
        public final boolean compacted;

        private CompactionResult(List<List<MapPoint>> lines, int sourcePoints,
                                 int renderedPoints, int stride, boolean compacted) {
            // La frontière de publication réalise l'unique copie profonde des
            // listes : aucun appelant ne peut modifier une ligne après coup.
            ArrayList<List<MapPoint>> immutable = new ArrayList<>(lines.size());
            for (List<MapPoint> line : lines) {
                immutable.add(Collections.unmodifiableList(new ArrayList<>(line)));
            }
            this.lines = Collections.unmodifiableList(immutable);
            this.sourcePoints = Math.max(0, sourcePoints);
            this.renderedPoints = Math.max(0, renderedPoints);
            this.stride = Math.max(1, stride);
            this.compacted = compacted;
        }
    }

    public static Plan calculate(int totalPoints, int totalSegments,
                                  int maxRenderPoints, int maxRenderSegments) {
        if (totalPoints <= 0) return new Plan(1, 0, 1, 0);
        final int maxPoints = Math.max(2, maxRenderPoints);
        // Chaque overlay doit conserver ses deux extrémités. Il ne peut donc
        // pas exister plus de maxPoints/2 overlays dans le budget final.
        final int segmentLimit = Math.min(Math.max(0, maxRenderSegments), maxPoints / 2);
        final int renderableSegments = Math.min(Math.max(0, totalSegments), segmentLimit);
        final long endpointReserve = 2L * renderableSegments;
        final int regularBudget = (int) Math.max(1L, (long) maxPoints - endpointReserve);
        final long strideLong = Math.max(1L,
                ((long) totalPoints + regularBudget - 1L) / regularBudget);
        final int stride = (int) Math.min(Integer.MAX_VALUE, strideLong);
        final long regularUpper = ((long) totalPoints + stride - 1L) / stride;
        final long estimatedUpper = Math.min((long) totalPoints,
                regularUpper + 2L * renderableSegments);
        final int upper = (int) Math.min((long) totalPoints, estimatedUpper);
        return new Plan(stride, renderableSegments, regularBudget, upper);
    }

    /**
     * Après split antimeridien, les intersections ajoutées peuvent dépasser le
     * budget de points source. Cette seconde passe ne s'exécute que si nécessaire.
     * Elle garde les deux extrémités de chaque overlay et borne le total final.
     */
    public static CompactionResult compactOverlayLines(List<List<MapPoint>> input,
            int maxRenderPoints, int maxRenderSegments) {
        if (input == null || input.isEmpty()) {
            return new CompactionResult(Collections.emptyList(), 0, 0, 1, false);
        }
        final int maxPoints = Math.max(2, maxRenderPoints);
        final int segmentLimit = Math.min(Math.max(0, maxRenderSegments), maxPoints / 2);
        long totalLong = 0L;
        int acceptedLines = 0;
        for (List<MapPoint> line : input) {
            if (line == null || line.size() < 2 || acceptedLines >= segmentLimit) continue;
            totalLong += line.size();
            acceptedLines++;
        }
        final int sourcePoints = (int) Math.min(Integer.MAX_VALUE, totalLong);
        if (sourcePoints == 0) {
            return new CompactionResult(Collections.emptyList(), 0, 0, 1, false);
        }
        final Plan plan = calculate(sourcePoints, acceptedLines, maxPoints, segmentLimit);
        final int stride = sourcePoints <= maxPoints ? 1 : plan.stride;
        ArrayList<List<MapPoint>> output = new ArrayList<>(acceptedLines);
        int outputCount = 0;
        for (List<MapPoint> line : input) {
            if (line == null || line.size() < 2 || output.size() >= segmentLimit) continue;
            if (stride == 1) {
                // CompactionResult prendra une copie immutable à la frontière.
                output.add(line);
                outputCount = saturatedCount(outputCount, line.size());
                continue;
            }
            ArrayList<MapPoint> sampled = new ArrayList<>(
                    Math.min(line.size(), (line.size() + stride - 1) / stride + 1));
            for (int i = 0; i < line.size(); i++) {
                if (i == 0 || i == line.size() - 1 || i % stride == 0) sampled.add(line.get(i));
            }
            if (sampled.size() >= 2) {
                output.add(sampled);
                outputCount = saturatedCount(outputCount, sampled.size());
            }
        }
        return new CompactionResult(output, sourcePoints, outputCount, stride,
                stride > 1 || output.size() < acceptedLines);
    }

    private static int saturatedCount(int current, int addition) {
        return current > Integer.MAX_VALUE - addition ? Integer.MAX_VALUE : current + addition;
    }
}
