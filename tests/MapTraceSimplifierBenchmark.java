package com.example.gpstest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Benchmark manuel ; ne doit pas devenir un gate CI chronométrique. */
public final class MapTraceSimplifierBenchmark {
    private static final int WARMUP_RUNS = 2;
    private static final int MEASURED_RUNS = 5;

    public static void main(String[] args) {
        int[] sizes = {4_000, 8_000, 12_000, 20_000};
        for (int size : sizes) {
            benchmark("zigzag", zigzag(size), Math.min(2_000, size));
            benchmark("smooth", smooth(size), Math.min(2_000, size));
        }
    }

    private static void benchmark(String scenario, List<MapPoint> points, int maxPoints) {
        for (int i = 0; i < WARMUP_RUNS; i++) runAndVerify(points, maxPoints);
        long[] samples = new long[MEASURED_RUNS];
        MapTraceSimplifier.Result last = null;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            long started = System.nanoTime();
            last = runAndVerify(points, maxPoints);
            samples[i] = Math.max(0L, System.nanoTime() - started);
        }
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT,
                "scenario=%s n=%d out=%d dp=%d fallback=%d passes=%d boundedFallback=%s "
                        + "median=%.2f ms min=%.2f ms max=%.2f ms%n",
                scenario, points.size(), last.points.size(), last.douglasPeuckerEvaluations,
                last.fallbackEvaluations, last.tolerancePasses, last.boundedFallbackUsed,
                samples[samples.length / 2] / 1_000_000.0,
                samples[0] / 1_000_000.0,
                samples[samples.length - 1] / 1_000_000.0);
    }

    private static MapTraceSimplifier.Result runAndVerify(List<MapPoint> points, int maxPoints) {
        MapTraceSimplifier.Result result = MapTraceSimplifier.simplifyDetailed(points, 0.1, maxPoints);
        int size = points.size();
        if (result.points.size() > maxPoints
                || result.douglasPeuckerEvaluations
                    > MapTraceSimplifier.maxDouglasPeuckerEvaluations(size)
                || result.fallbackEvaluations > size
                || result.points.get(0) != points.get(0)
                || result.points.get(result.points.size() - 1) != points.get(size - 1)) {
            throw new AssertionError("Contrat du simplificateur violé pour n=" + size);
        }
        return result;
    }

    private static List<MapPoint> zigzag(int count) {
        ArrayList<MapPoint> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double latitude = 46.0 + ((i & 1) == 0 ? 0.00010 : -0.00010);
            points.add(new MapPoint(latitude, i * 0.000005));
        }
        return points;
    }

    private static List<MapPoint> smooth(int count) {
        ArrayList<MapPoint> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double x = i / (double) Math.max(1, count - 1);
            double longitude = -2.0 + x * 4.0;
            double latitude = 46.0 + Math.sin(x * Math.PI * 4.0) * 0.02;
            points.add(new MapPoint(latitude, longitude));
        }
        return points;
    }
}
