package com.example.gpstest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Contrats de cohérence d'une seule phrase NMEA GGA. */
public final class TrackingStateGgaSnapshotTest {
    private static int passed;

    public static void main(String[] args) throws Exception {
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_000_000L, 1_000L);

        TrackingState.GgaSnapshot empty = state.snapshotGga();
        check(empty.qualityLabel == null && Double.isNaN(empty.hdop)
                        && empty.fixQuality == -1 && empty.satellitesReported == 0
                        && empty.elapsedMs == 0L,
                "nouvelle session sans données GGA");
        check(!empty.isFresh(10_000L, 5_000L), "snapshot GGA vide non frais");

        state.setGgaSnapshot(4, "RTK fixé", 12, 0.9, 2_000L);
        TrackingState.GgaSnapshot first = state.snapshotGga();
        check(first.fixQuality == 4 && "RTK fixé".equals(first.qualityLabel)
                        && first.satellitesReported == 12 && first.hdop == 0.9
                        && first.elapsedMs == 2_000L,
                "qualité, nombre annoncé, HDOP et date proviennent de la même phrase");
        check(first.isFresh(7_000L, 5_000L), "GGA fraîche à la limite exacte");
        check("RTK fixé".equals(first.freshQualityLabel(7_000L, 5_000L))
                        && first.freshHdop(7_000L, 5_000L) == 0.9,
                "tous les champs sont frais depuis le même timestamp");
        check(first.freshQualityLabel(7_001L, 5_000L) == null
                        && Double.isNaN(first.freshHdop(7_001L, 5_000L)),
                "qualité et HDOP expirent ensemble");
        check(!first.isFresh(1_999L, 5_000L), "horloge antérieure rejetée");

        state.setGgaSnapshot(0, "Aucun fix", 0, Double.NaN, 8_000L);
        TrackingState.GgaSnapshot noFix = state.snapshotGga();
        check(noFix.fixQuality == 0 && "Aucun fix".equals(noFix.qualityLabel)
                        && Double.isNaN(noFix.hdop),
                "une GGA valide sans fix reste une information explicite, sans HDOP inventé");
        check("RTK fixé".equals(first.qualityLabel) && first.hdop == 0.9,
                "un ancien snapshot reste immuable après une nouvelle GGA");

        state.setGgaSnapshot(99, "Qualité fournisseur", 250, -1.0, 9_000L);
        TrackingState.GgaSnapshot sanitized = state.snapshotGga();
        check(sanitized.fixQuality == -1 && sanitized.satellitesReported == 99
                        && Double.isNaN(sanitized.hdop),
                "valeurs GGA hors domaine neutralisées sans fabriquer de mesure");

        // Les setters unitaires historiques ne doivent jamais dater artificiellement
        // un groupe dont les champs ne sont pas garantis issus de la même trame.
        state.setFixQuality("compatibilité", 10_000L);
        check(state.snapshotGga().elapsedMs == 0L
                        && state.getFreshFixQuality(10_000L, 5_000L) == null,
                "setter qualité historique non transactionnel non déclaré frais");
        state.setGgaHdop(1.2, 11_000L);
        check(state.snapshotGga().elapsedMs == 0L
                        && Double.isNaN(state.getFreshGgaHdop(11_000L, 5_000L)),
                "setter HDOP historique non transactionnel non déclaré frais");

        state.resetSession(1_800_000_001_000L, 12_000L);
        check(state.snapshotGga().elapsedMs == 0L
                        && state.snapshotGga().qualityLabel == null
                        && Double.isNaN(state.snapshotGga().hdop),
                "reset efface GGA par une seule publication");

        concurrentSnapshotsNeverMixFields(state);
        System.out.println("TOTAL : " + passed + " réussis, 0 échoués");
    }

    private static void concurrentSnapshotsNeverMixFields(TrackingState state) throws Exception {
        final int updates = 25_000;
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicBoolean observed = new AtomicBoolean(false);
        final AtomicReference<Throwable> error = new AtomicReference<>();

        Thread writer = new Thread(() -> {
            try {
                start.await();
                for (int i = 1; i <= updates; i++) {
                    state.setGgaSnapshot(i % 10, "Q" + i, i % 100,
                            i * 0.125, i);
                }
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            } finally {
                finished.set(true);
            }
        }, "gga-snapshot-writer");
        Thread reader = new Thread(() -> {
            try {
                start.await();
                while (!finished.get()) assertCoherent(state.snapshotGga(), observed);
                assertCoherent(state.snapshotGga(), observed);
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            }
        }, "gga-snapshot-reader");
        writer.start();
        reader.start();
        start.countDown();
        writer.join(10_000L);
        reader.join(10_000L);
        check(!writer.isAlive() && !reader.isAlive(), "lectures/écritures GGA concurrentes sans blocage");
        check(error.get() == null, "aucune génération GGA mélangée sous concurrence");
        check(observed.get(), "le lecteur a observé une GGA publiée");
    }

    private static void assertCoherent(TrackingState.GgaSnapshot value, AtomicBoolean observed) {
        if (value.elapsedMs <= 0L) return;
        observed.set(true);
        long generation = value.elapsedMs;
        if (value.fixQuality != generation % 10
                || !(("Q" + generation).equals(value.qualityLabel))
                || value.satellitesReported != generation % 100
                || Math.abs(value.hdop - generation * 0.125) > 1e-9) {
            throw new AssertionError("instantané GGA déchiré pour génération " + generation);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
