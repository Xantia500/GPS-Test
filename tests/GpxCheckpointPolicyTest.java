package com.example.gpstest;

/** Vérifie les frontières monotones de la cadence historique flush/sync. */
public final class GpxCheckpointPolicyTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        check(GpxCheckpointPolicy.FLUSH_INTERVAL_MS == 2_000L,
                "la cadence nominale de flush reste à 2 s");
        check(GpxCheckpointPolicy.SYNC_INTERVAL_MS == 30_000L,
                "la cadence nominale de sync reste à 30 s");
        check(GpxCheckpointPolicy.IDLE_FLUSH_INTERVAL_MS == 15_000L,
                "le jalon idle reste à 15 s");
        check(!GpxCheckpointPolicy.shouldFlush(1_999L, 0L),
                "pas de flush avant la frontière de 2 s");
        check(GpxCheckpointPolicy.shouldFlush(2_000L, 0L),
                "flush exactement à 2 s");
        check(!GpxCheckpointPolicy.shouldFlush(99L, 100L),
                "un temps monotone antérieur ne déclenche pas de flush");
        check(!GpxCheckpointPolicy.shouldSync(29_999L, 0L),
                "pas de sync avant la frontière de 30 s");
        check(GpxCheckpointPolicy.shouldSync(30_000L, 0L),
                "sync exactement à 30 s");
        check(!GpxCheckpointPolicy.shouldSync(900L, 1_000L),
                "un temps monotone antérieur ne déclenche pas de sync");
        check(GpxCheckpointPolicy.shouldIdleFlush(10L, 0L),
                "premier jalon idle planifié immédiatement");
        check(!GpxCheckpointPolicy.shouldIdleFlush(15_099L, 100L),
                "le jalon idle ne se répète pas avant 15 s après le premier flush");
        check(GpxCheckpointPolicy.shouldIdleFlush(15_100L, 100L),
                "le jalon idle se déclenche à la frontière exacte de 15 s");
        check(!GpxCheckpointPolicy.shouldIdleFlush(19_999L, 5_000L),
                "le jalon idle respecte le dernier flush périodique");
        check(GpxCheckpointPolicy.shouldIdleFlush(20_000L, 5_000L),
                "le jalon idle se déclenche à la frontière exacte");
        check(!GpxCheckpointPolicy.shouldIdleFlush(4_999L, 5_000L),
                "le jalon idle refuse une horloge monotone antérieure");
        System.out.printf("GpxCheckpointPolicyTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean value, String name) {
        if (value) passed++; else { failed++; System.out.println("ECHEC : " + name); }
    }
}
