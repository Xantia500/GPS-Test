package com.example.gpstest;

/** Publication atomique et remise à zéro des métriques SHA-256 GPX. */
public final class TrackingStateGpxDigestPerformanceTest {
    private static int passed;

    public static void main(String[] args) {
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_100_000L, 10_000L);
        GpxDigestPerformanceSnapshot empty = state.snapshotGpxDigestPerformance();
        check(empty != null && empty.snapshotCount == 0L && !empty.cloneCapabilityKnown,
                "nouvelle session sans diagnostic de digest antérieur");

        GpxDigestPerformanceSnapshot observed = new GpxDigestPerformanceSnapshot(
                "SUN-test", true, false, 8_192L, 3L, 0L, 3L, 0L,
                12_288L, 2_000_000L, 4_000_000L, 9_000_000L,
                8_192L, true, true);
        state.setGpxDigestPerformanceSnapshot(observed);
        check(state.snapshotGpxDigestPerformance() == observed,
                "une seule référence immuable publie les métriques complètes");
        check(state.snapshotGpxDigestPerformance().fallbackBytesRead == 12_288L
                        && !state.snapshotGpxDigestPerformance().cloneSupported,
                "la publication conserve stratégie et coût de relecture");

        state.resetSession(1_800_000_101_000L, 11_000L);
        GpxDigestPerformanceSnapshot reset = state.snapshotGpxDigestPerformance();
        check(reset != observed && reset.snapshotCount == 0L
                        && reset.fallbackBytesRead == 0L && !reset.cloneCapabilityKnown,
                "reset session supprime les métriques du segment précédent");

        System.out.println("TrackingStateGpxDigestPerformanceTest : " + passed + " réussis, 0 échoués");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
