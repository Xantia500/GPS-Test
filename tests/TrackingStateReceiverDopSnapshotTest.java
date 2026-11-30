package com.example.gpstest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Contrats de publication atomique d'une trame GSA (DOP + dimension + fraîcheur). */
public final class TrackingStateReceiverDopSnapshotTest {
    private static int passed;

    public static void main(String[] args) throws Exception {
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_000_000L, 1_000L);

        TrackingState.ReceiverDopSnapshot empty = state.snapshotReceiverDop();
        check(Double.isNaN(empty.hdop) && Double.isNaN(empty.vdop)
                        && Double.isNaN(empty.pdop),
                "une nouvelle session commence sans DOP récepteur");
        check(empty.fixType == 0 && empty.elapsedMs == 0L,
                "une nouvelle session commence sans dimension GSA ni horodatage");

        state.setReceiverDop(1.2, 1.8, 2.1, 3, 2_000L);
        TrackingState.ReceiverDopSnapshot first = state.snapshotReceiverDop();
        check(first.hdop == 1.2 && first.vdop == 1.8 && first.pdop == 2.1,
                "HDOP, VDOP et PDOP appartiennent à la même trame GSA");
        check(first.fixType == 3 && first.elapsedMs == 2_000L,
                "dimension 3D et fraîcheur appartiennent à la même trame GSA");
        check(first.isFresh(7_000L, 5_000L),
                "la trame GSA reste fraîche à la limite exacte");
        check(first.freshHdop(7_000L, 5_000L) == 1.2
                        && first.freshVdop(7_000L, 5_000L) == 1.8
                        && first.freshPdop(7_000L, 5_000L) == 2.1
                        && first.freshFixType(7_000L, 5_000L) == 3,
                "tous les champs frais sont exposés depuis le même instantané");
        check(Double.isNaN(first.freshHdop(7_001L, 5_000L))
                        && Double.isNaN(first.freshVdop(7_001L, 5_000L))
                        && Double.isNaN(first.freshPdop(7_001L, 5_000L))
                        && first.freshFixType(7_001L, 5_000L) == 0,
                "tous les champs GSA expirent ensemble après la fenêtre de fraîcheur");
        check(!first.isFresh(1_999L, 5_000L),
                "une horloge monotone antérieure à la réception ne rend pas la trame fraîche");

        state.setReceiverDop(4.0, 5.0, 6.0, 2, 8_000L);
        TrackingState.ReceiverDopSnapshot second = state.snapshotReceiverDop();
        check(second.hdop == 4.0 && second.vdop == 5.0
                        && second.pdop == 6.0 && second.fixType == 2,
                "une nouvelle trame remplace tous les champs ensemble");
        check(first.hdop == 1.2 && first.vdop == 1.8 && first.pdop == 2.1
                        && first.fixType == 3 && first.elapsedMs == 2_000L,
                "un ancien instantané GSA reste immuable après une nouvelle trame");
        check(state.getFreshRxHdop(8_000L, 5_000L) == 4.0
                        && state.getFreshRxVdop(8_000L, 5_000L) == 5.0
                        && state.getFreshRxPdop(8_000L, 5_000L) == 6.0
                        && state.getFreshNmeaFixType(8_000L, 5_000L) == 2,
                "les anciens getters de fraîcheur délèguent au snapshot courant");

        state.setRxHdop(7.0);
        TrackingState.ReceiverDopSnapshot legacy = state.snapshotReceiverDop();
        check(legacy.hdop == 7.0 && legacy.vdop == 5.0 && legacy.pdop == 6.0
                        && legacy.fixType == 2 && legacy.elapsedMs == 8_000L,
                "le setter HDOP historique conserve les autres champs et la date source");
        state.setReceiverDop(2.2, 3.3, 4.4, 9, 9_000L);
        check(state.snapshotReceiverDop().fixType == 0,
                "un type GSA hors domaine devient inconnu sans inventer une dimension");

        state.resetSession(1_800_000_001_000L, 10_000L);
        TrackingState.ReceiverDopSnapshot reset = state.snapshotReceiverDop();
        check(Double.isNaN(reset.hdop) && Double.isNaN(reset.vdop)
                        && Double.isNaN(reset.pdop) && reset.fixType == 0
                        && reset.elapsedMs == 0L,
                "la remise à zéro efface le snapshot GSA en une seule publication");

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
                    state.setReceiverDop(i, i * 2.0, i * 3.0, (i % 3) + 1, i);
                }
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            } finally {
                finished.set(true);
            }
        }, "receiver-dop-snapshot-writer");

        Thread reader = new Thread(() -> {
            try {
                start.await();
                while (!finished.get()) assertCoherent(state.snapshotReceiverDop(), observed);
                assertCoherent(state.snapshotReceiverDop(), observed);
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            }
        }, "receiver-dop-snapshot-reader");

        writer.start();
        reader.start();
        start.countDown();
        writer.join(10_000L);
        reader.join(10_000L);
        check(!writer.isAlive() && !reader.isAlive(),
                "les publications et lectures GSA concurrentes terminent sans blocage");
        check(error.get() == null,
                "aucune lecture concurrente ne mélange les champs de deux trames GSA");
        check(observed.get(), "le lecteur a observé au moins une trame GSA publiée");
    }

    private static void assertCoherent(TrackingState.ReceiverDopSnapshot snapshot,
                                      AtomicBoolean observed) {
        if (snapshot.elapsedMs <= 0L) return;
        observed.set(true);
        long generation = snapshot.elapsedMs;
        if (snapshot.hdop != generation
                || snapshot.vdop != generation * 2.0
                || snapshot.pdop != generation * 3.0
                || snapshot.fixType != (generation % 3L) + 1L) {
            throw new AssertionError("instantané GSA déchiré : t=" + generation
                    + ", H=" + snapshot.hdop + ", V=" + snapshot.vdop
                    + ", P=" + snapshot.pdop + ", fix=" + snapshot.fixType);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
