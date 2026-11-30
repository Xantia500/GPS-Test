package com.example.gpstest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Contrats d'un GnssStatus et de ses statistiques publiés atomiquement. */
public final class TrackingStateSatelliteSnapshotTest {
    private static int passed;

    public static void main(String[] args) throws Exception {
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_000_000L, 1_000L);
        TrackingState.SatelliteSnapshot empty = state.snapshotSatelliteStatus();
        check(empty.seen == 0 && empty.used == 0 && empty.activeConstellations == 0
                        && empty.satellites.isEmpty() && empty.elapsedMs == 0L,
                "nouvelle session sans statut satellites");
        check(!empty.isFresh(10_000L, 5_000L), "statut vide non frais");

        List<SatInfo> source = new ArrayList<>();
        source.add(new SatInfo("GPS", 17, 120f, 35f, 42f, true, 1_575_420_000d));
        DopCalculator.Dop dop = new DopCalculator.Dop(2.0, 1.5, 1.0, 1.1, 1.3, 8, 2);
        state.publishSatelliteStatus(source, 1, 1, 1, 42f, "L1 1/1", dop, 2_000L);
        source.clear();
        TrackingState.SatelliteSnapshot first = state.snapshotSatelliteStatus();
        check(first.satellites.size() == 1 && first.satellites.get(0).svid == 17,
                "la liste source est copiée à la publication");
        check(first.seen == 1 && first.used == 1 && first.activeConstellations == 1
                        && first.bestCn0 == 42f && "L1 1/1".equals(first.bandCounters)
                        && first.calculatedDop == dop && first.elapsedMs == 2_000L,
                "compteurs, signal, bandes, DOP et date appartiennent au même statut");
        check(first.isFresh(7_000L, 5_000L)
                        && first.freshCalculatedDop(7_000L, 5_000L) == dop,
                "statut et DOP calculé partagent la même fenêtre de fraîcheur");
        check(!first.isFresh(7_001L, 5_000L)
                        && first.freshCalculatedDop(7_001L, 5_000L) == null,
                "tout le statut expire selon son horodatage commun");
        boolean immutable = false;
        try { first.satellites.add(new SatInfo("GALILEO", 4, 0, 30, 30, false, Double.NaN)); }
        catch (UnsupportedOperationException expected) { immutable = true; }
        check(immutable, "la liste publiée ne peut pas être modifiée par un lecteur");
        List<SatInfo> copy = state.snapshotSatellites();
        copy.clear();
        check(state.snapshotSatelliteStatus().satellites.size() == 1,
                "l'adaptateur historique renvoie une copie modifiable isolée");

        state.publishSatelliteStatus(null, 0, 0, 0, 0f, null, null, 8_000L);
        check(state.snapshotSatelliteStatus().satellites.isEmpty()
                        && state.snapshotSatelliteStatus().seen == 0,
                "une trame sans satellite remplace aussi les anciennes données");
        check(first.satellites.size() == 1 && first.calculatedDop == dop,
                "l'instantané précédemment capturé reste immuable");

        state.resetSession(1_800_000_001_000L, 9_000L);
        check(state.snapshotSatelliteStatus().elapsedMs == 0L
                        && state.snapshotSatelliteStatus().calculatedDop == null,
                "reset vide le statut satellites et son DOP en une publication");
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
                    List<SatInfo> list = new ArrayList<>();
                    list.add(new SatInfo("SYS-" + i, i, 1f, 30f, 40f, true, Double.NaN));
                    state.publishSatelliteStatus(list, i, i, i % 5, i % 63,
                            "B" + i, null, i);
                }
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            } finally {
                finished.set(true);
            }
        }, "satellite-snapshot-writer");
        Thread reader = new Thread(() -> {
            try {
                start.await();
                while (!finished.get()) assertCoherent(state.snapshotSatelliteStatus(), observed);
                assertCoherent(state.snapshotSatelliteStatus(), observed);
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            }
        }, "satellite-snapshot-reader");
        writer.start();
        reader.start();
        start.countDown();
        writer.join(10_000L);
        reader.join(10_000L);
        check(!writer.isAlive() && !reader.isAlive(), "publications/lectures satellites sans blocage");
        check(error.get() == null, "aucun compteur satellite mélangé sous concurrence");
        check(observed.get(), "le lecteur a observé des statuts satellites");
    }

    private static void assertCoherent(TrackingState.SatelliteSnapshot value,
                                      AtomicBoolean observed) {
        if (value.elapsedMs <= 0L) return;
        observed.set(true);
        long generation = value.elapsedMs;
        if (value.seen != generation || value.used != generation
                || value.activeConstellations != generation % 5
                || value.bestCn0 != (float) (generation % 63)
                || !(("B" + generation).equals(value.bandCounters))
                || value.satellites.size() != 1
                || value.satellites.get(0).svid != (int) generation
                || !(("SYS-" + generation).equals(value.satellites.get(0).constellation))) {
            throw new AssertionError("instantané satellites déchiré pour génération " + generation);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
