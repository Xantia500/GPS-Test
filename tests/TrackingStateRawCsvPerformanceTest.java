package com.example.gpstest;

public final class TrackingStateRawCsvPerformanceTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        TrackingState state = TrackingState.get();
        state.resetSession(1_700_000_000_000L, 10_000L);
        state.setRawCsvPerformanceMetrics(17, 1_200_000L, 3_000_000L,
                12L, 500_000L, 900_000L, 4L, 1L, 2_000_000L, 4_000_000L);
        check("pic de pression FIFO CSV publié", state.getRawCsvMaxRowsPending() == 17);
        check("attente FIFO CSV publiée", state.getRawCsvLastQueueDelayNanos() == 1_200_000L
                && state.getRawCsvMaxQueueDelayNanos() == 3_000_000L);
        check("durées de flush publiées", state.getRawCsvFlushCount() == 12L
                && state.getRawCsvLastFlushDurationNanos() == 500_000L
                && state.getRawCsvMaxFlushDurationNanos() == 900_000L);
        check("durées et échecs de sync publiés", state.getRawCsvSyncAttempts() == 4L
                && state.getRawCsvSyncFailures() == 1L
                && state.getRawCsvLastSyncDurationNanos() == 2_000_000L
                && state.getRawCsvMaxSyncDurationNanos() == 4_000_000L);

        state.setRawCsvPerformanceMetrics(99_999, -5L, -10L, -1L, -2L, -3L,
                2L, 9L, -4L, -5L);
        check("métriques invalides bornées sans syncFailures supérieur aux tentatives",
                state.getRawCsvLastQueueDelayNanos() == -1L
                        && state.getRawCsvMaxQueueDelayNanos() == 0L
                        && state.getRawCsvMaxRowsPending() == RawMeasurementsCsvLogger.MAX_PENDING_ROWS
                        && state.getRawCsvFlushCount() == 0L
                        && state.getRawCsvSyncAttempts() == 2L
                        && state.getRawCsvSyncFailures() == 2L
                        && state.getRawCsvLastSyncDurationNanos() == -1L);

        state.setRawCsvPerformanceMetrics(3, 1L, 2L, 3L, 4L, 5L, 6L, 1L, 7L, 8L);
        state.resetSession(1_700_000_001_000L, 11_000L);
        check("nouvelle session efface les anciennes mesures de performance CSV",
                state.getRawCsvLastQueueDelayNanos() == -1L
                        && state.getRawCsvMaxQueueDelayNanos() == 0L
                        && state.getRawCsvMaxRowsPending() == 0
                        && state.getRawCsvFlushCount() == 0L
                        && state.getRawCsvSyncAttempts() == 0L
                        && state.getRawCsvSyncFailures() == 0L);
        System.out.printf("TrackingStateRawCsvPerformanceTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) throw new AssertionError(failed + " tests échoués");
    }

    private static void check(String label, boolean condition) {
        if (condition) passed++; else failed++;
        System.out.println((condition ? "OK   " : "FAIL ") + label);
    }
}
