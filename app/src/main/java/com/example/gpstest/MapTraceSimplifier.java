package com.example.gpstest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Simplification Douglas-Peucker avec budget de travail borné.
 *
 * Sur une polyligne pathologique (zigzag/bruit), Douglas-Peucker peut être O(n²).
 * Le calcul est donc limité à un budget déterministe. Si le budget est épuisé,
 * un échantillonnage par enveloppe de buckets conserve les extrémités et le
 * point le plus éloigné de chaque corde locale, en O(n) supplémentaire.
 * Le fallback garantit le budget de points demandé et évite de monopoliser le
 * worker d'import sur une longue trace.
 */
public final class MapTraceSimplifier {
    private static final double EARTH_RADIUS_M = 6_371_008.8;
    private static final long MIN_DP_EVALUATIONS = 32_768L;
    private static final long MAX_DP_EVALUATIONS = 2_000_000L;
    private static final long DP_EVALUATIONS_PER_POINT = 16L;
    private static final int MAX_TOLERANCE_PASSES = 64;

    private MapTraceSimplifier() { }

    /** Résultat immutable permettant de diagnostiquer le coût de préparation cartographique. */
    public static final class Result {
        public final List<MapPoint> points;
        public final long douglasPeuckerEvaluations;
        public final long fallbackEvaluations;
        public final int tolerancePasses;
        public final boolean boundedFallbackUsed;

        private Result(List<MapPoint> points, long douglasPeuckerEvaluations,
                long fallbackEvaluations, int tolerancePasses, boolean boundedFallbackUsed) {
            this.points = Collections.unmodifiableList(new ArrayList<>(points));
            this.douglasPeuckerEvaluations = Math.max(0L, douglasPeuckerEvaluations);
            this.fallbackEvaluations = Math.max(0L, fallbackEvaluations);
            this.tolerancePasses = Math.max(0, tolerancePasses);
            this.boundedFallbackUsed = boundedFallbackUsed;
        }

        public long totalDistanceEvaluations() {
            return saturatingAdd(douglasPeuckerEvaluations, fallbackEvaluations);
        }
    }

    /** Compatibilité avec les appelants historiques. */
    public static List<MapPoint> simplify(List<MapPoint> input, double toleranceMeters,
                                           int maxPoints) {
        return simplifyDetailed(input, toleranceMeters, maxPoints).points;
    }

    /**
     * Variante détaillée. Le budget ne dépend que de la taille de l'entrée,
     * pas de la vitesse ou de la charge de l'appareil : les tests restent déterministes.
     */
    public static Result simplifyDetailed(List<MapPoint> input, double toleranceMeters,
                                           int requestedMaxPoints) {
        if (input == null || input.isEmpty()) {
            return new Result(Collections.emptyList(), 0L, 0L, 0, false);
        }
        if (input.size() <= 2) {
            return new Result(input, 0L, 0L, 0, false);
        }

        final int maxPoints = Math.max(2, requestedMaxPoints);
        double tolerance = Double.isFinite(toleranceMeters) && toleranceMeters > 0.0
                ? toleranceMeters : 2.0;
        final long maxEvaluations = maxDouglasPeuckerEvaluations(input.size());
        final WorkBudget budget = new WorkBudget(maxEvaluations);
        final boolean[] keep = new boolean[input.size()];
        int passes = 0;

        while (passes < MAX_TOLERANCE_PASSES) {
            passes++;
            Arrays.fill(keep, false);
            boolean completed = simplifyMask(input, tolerance, budget, keep);
            if (!completed) {
                return boundedBucketFallback(input, maxPoints, budget.evaluations,
                        passes, true);
            }
            int kept = count(keep);
            if (kept <= maxPoints) {
                return new Result(pointsFromMask(input, keep, kept), budget.evaluations,
                        0L, passes, false);
            }

            double nextTolerance = tolerance * 1.7;
            if (!Double.isFinite(nextTolerance) || nextTolerance >= 100_000_000.0) break;
            tolerance = nextTolerance;
        }

        // Le plafond de passes évite aussi une boucle de tolérance sans progrès
        // en cas de géométries dégénérées ou de valeurs extrêmes.
        return boundedBucketFallback(input, maxPoints, budget.evaluations, passes, true);
    }

    static long maxDouglasPeuckerEvaluations(int inputPoints) {
        if (inputPoints <= 0) return 0L;
        long scaled = (long) inputPoints * DP_EVALUATIONS_PER_POINT;
        return Math.max(MIN_DP_EVALUATIONS, Math.min(MAX_DP_EVALUATIONS, scaled));
    }

    private static boolean simplifyMask(List<MapPoint> points, double tolerance,
                                        WorkBudget budget, boolean[] keep) {
        int n = points.size();
        keep[0] = true;
        keep[n - 1] = true;
        // Pile primitive : évite une allocation int[] par sous-segment DP.
        // La capacité initiale est petite et croît uniquement si la géométrie
        // impose une profondeur/frontière supérieure.
        int[] rangeStack = new int[64];
        int stackSize = 0;
        rangeStack[stackSize++] = 0;
        rangeStack[stackSize++] = n - 1;
        double toleranceSquared = tolerance * tolerance;
        while (stackSize > 0) {
            int end = rangeStack[--stackSize];
            int start = rangeStack[--stackSize];
            if (end - start <= 1) continue;
            MapPoint a = points.get(start), b = points.get(end);
            double referenceLat = Math.toRadians((a.latitude + b.latitude) * 0.5);
            double cosLat = Math.max(1e-6, Math.abs(Math.cos(referenceLat)));
            double bx = EARTH_RADIUS_M * Math.toRadians(
                    MapRegionProjection.unwrapLongitude(b.longitude, a.longitude) - a.longitude) * cosLat;
            double by = EARTH_RADIUS_M * Math.toRadians(b.latitude - a.latitude);
            double denominator = bx * bx + by * by;
            double maxDistanceSquared = -1.0;
            int farthest = -1;
            for (int i = start + 1; i < end; i++) {
                if (!budget.tryConsume()) return false;
                MapPoint p = points.get(i);
                double px = EARTH_RADIUS_M * Math.toRadians(
                        MapRegionProjection.unwrapLongitude(p.longitude, a.longitude) - a.longitude) * cosLat;
                double py = EARTH_RADIUS_M * Math.toRadians(p.latitude - a.latitude);
                double t = denominator <= 1e-12 ? 0.0
                        : Math.max(0.0, Math.min(1.0, (px * bx + py * by) / denominator));
                double dx = px - t * bx, dy = py - t * by;
                double distanceSquared = dx * dx + dy * dy;
                if (distanceSquared > maxDistanceSquared) {
                    maxDistanceSquared = distanceSquared;
                    farthest = i;
                }
            }
            if (farthest >= 0 && maxDistanceSquared > toleranceSquared) {
                keep[farthest] = true;
                if (stackSize + 4 > rangeStack.length) {
                    int nextLength = rangeStack.length <= Integer.MAX_VALUE / 2
                            ? rangeStack.length * 2 : Integer.MAX_VALUE - 8;
                    if (nextLength <= rangeStack.length) return false;
                    rangeStack = Arrays.copyOf(rangeStack, nextLength);
                }
                rangeStack[stackSize++] = start;
                rangeStack[stackSize++] = farthest;
                rangeStack[stackSize++] = farthest;
                rangeStack[stackSize++] = end;
            }
        }
        return true;
    }

    /**
     * Fallback linéaire : une enveloppe par bucket. Chaque bucket conserve son
     * point de déviation maximale par rapport à la corde de ses extrémités,
     * puis sa fin. Le nombre de points est <= maxPoints.
     */
    private static Result boundedBucketFallback(List<MapPoint> input, int maxPoints,
            long dpEvaluations, int passes, boolean usedFallback) {
        final int n = input.size();
        if (maxPoints <= 2) {
            ArrayList<MapPoint> endpoints = new ArrayList<>(2);
            endpoints.add(input.get(0));
            endpoints.add(input.get(n - 1));
            return new Result(endpoints, dpEvaluations, 0L, passes, usedFallback);
        }

        final int bucketCount = Math.max(1, (maxPoints - 1) / 2);
        ArrayList<MapPoint> output = new ArrayList<>(Math.min(maxPoints, bucketCount * 2 + 1));
        output.add(input.get(0));
        long fallbackEvaluations = 0L;
        int start = 0;
        for (int bucket = 0; bucket < bucketCount; bucket++) {
            int end = (int) (((long) (bucket + 1) * (n - 1)) / bucketCount);
            if (end <= start) continue;
            int farthest = -1;
            double maxDistanceSquared = -1.0;
            MapPoint a = input.get(start), b = input.get(end);
            double referenceLat = Math.toRadians((a.latitude + b.latitude) * 0.5);
            double cosLat = Math.max(1e-6, Math.abs(Math.cos(referenceLat)));
            double bx = EARTH_RADIUS_M * Math.toRadians(
                    MapRegionProjection.unwrapLongitude(b.longitude, a.longitude) - a.longitude) * cosLat;
            double by = EARTH_RADIUS_M * Math.toRadians(b.latitude - a.latitude);
            double denominator = bx * bx + by * by;
            for (int i = start + 1; i < end; i++) {
                fallbackEvaluations++;
                MapPoint p = input.get(i);
                double px = EARTH_RADIUS_M * Math.toRadians(
                        MapRegionProjection.unwrapLongitude(p.longitude, a.longitude) - a.longitude) * cosLat;
                double py = EARTH_RADIUS_M * Math.toRadians(p.latitude - a.latitude);
                double t = denominator <= 1e-12 ? 0.0
                        : Math.max(0.0, Math.min(1.0, (px * bx + py * by) / denominator));
                double dx = px - t * bx, dy = py - t * by;
                double distanceSquared = dx * dx + dy * dy;
                if (distanceSquared > maxDistanceSquared) {
                    maxDistanceSquared = distanceSquared;
                    farthest = i;
                }
            }
            if (farthest > start && farthest < end && maxDistanceSquared > 0.0) {
                output.add(input.get(farthest));
            }
            output.add(input.get(end));
            start = end;
        }
        // Defensive: the final bucket construction must retain the final source point.
        if (output.get(output.size() - 1) != input.get(n - 1)) output.add(input.get(n - 1));
        if (output.size() > maxPoints) {
            // Should be unreachable by construction; retain endpoints if arithmetic is changed.
            output = uniformEndpointsPreservingSample(input, maxPoints);
        }
        return new Result(output, dpEvaluations, fallbackEvaluations, passes, usedFallback);
    }

    private static ArrayList<MapPoint> uniformEndpointsPreservingSample(List<MapPoint> input,
                                                                          int maxPoints) {
        ArrayList<MapPoint> output = new ArrayList<>(maxPoints);
        int n = input.size();
        output.add(input.get(0));
        for (int i = 1; i < maxPoints - 1; i++) {
            int index = (int) (((long) i * (n - 1)) / (maxPoints - 1));
            output.add(input.get(index));
        }
        output.add(input.get(n - 1));
        return output;
    }

    private static List<MapPoint> pointsFromMask(List<MapPoint> input, boolean[] keep, int count) {
        ArrayList<MapPoint> out = new ArrayList<>(count);
        for (int i = 0; i < keep.length; i++) if (keep[i]) out.add(input.get(i));
        return out;
    }

    private static int count(boolean[] values) {
        int total = 0;
        for (boolean value : values) if (value) total++;
        return total;
    }

    private static long saturatingAdd(long left, long right) {
        if (right <= 0L) return Math.max(0L, left);
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private static final class WorkBudget {
        final long maximum;
        long evaluations;
        WorkBudget(long maximum) { this.maximum = Math.max(0L, maximum); }
        boolean tryConsume() {
            if (evaluations >= maximum) return false;
            evaluations++;
            return true;
        }
    }
}
