package com.example.gpstest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Contrats de publication atomique et de lecture immuable de la position GNSS. */
public final class TrackingStatePositionSnapshotTest {
    private static int passed;

    public static void main(String[] args) throws Exception {
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_000_000L, 1_000L);

        TrackingState.PositionSnapshot empty = state.snapshotPosition();
        check(!empty.hasFix, "une nouvelle session commence sans fix");
        check(Double.isNaN(empty.latitude) && Double.isNaN(empty.longitude),
                "les coordonnées initiales restent inconnues");
        check(Double.isNaN(empty.altitude) && !empty.hasAltitudeFix,
                "l'altitude initiale reste inconnue et non résolue");

        state.setPosition(48.5, 2.1, 125.5, 3.25f, 4.5f, 181.0f, true, true);
        TrackingState.PositionSnapshot first = state.snapshotPosition();
        check(first.hasFix && first.hasAltitudeFix, "un fix accepté publie ses indicateurs");
        check(first.latitude == 48.5 && first.longitude == 2.1,
                "latitude et longitude sont publiées ensemble");
        check(first.altitude == 125.5 && first.accuracy == 3.25f,
                "altitude et précision appartiennent au même instantané");
        check(first.speedMps == 4.5f && first.bearingDeg == 181.0f,
                "vitesse et cap appartiennent au même instantané");
        check(state.getLatitude() == first.latitude && state.getLongitude() == first.longitude,
                "les accesseurs historiques lisent la publication courante");

        state.setPosition(48.6, 2.2, Double.NaN, 3.0f, 0.0f, 0.0f, true, true);
        TrackingState.PositionSnapshot missingAltitude = state.snapshotPosition();
        check(!missingAltitude.hasAltitudeFix && Double.isNaN(missingAltitude.altitude),
                "un snapshot ne peut pas déclarer un fix vertical avec altitude NaN");
        state.setPosition(48.7, 2.3, 10_000.1, 3.0f, 0.0f, 0.0f, true, true);
        TrackingState.PositionSnapshot excessiveAltitude = state.snapshotPosition();
        check(!excessiveAltitude.hasAltitudeFix && Double.isNaN(excessiveAltitude.altitude),
                "une altitude hors bornes ne peut pas être conservée comme mesure verticale valide");

        state.setPosition(48.5, 2.1, 125.5, 3.25f, 4.5f, 181.0f, true, true);
        state.publishAcceptedPosition(49.0, 3.0, Double.NaN, true,
                2.5f, 5.0f, 90.0f, true);
        TrackingState.PositionSnapshot invalidCandidate = state.snapshotPosition();
        check(invalidCandidate.altitude == 125.5 && !invalidCandidate.hasAltitudeFix,
                "un candidat NaN annoncé remplaçable conserve l'ancienne altitude sans l'annoncer actuelle");

        state.publishAcceptedPosition(49.0, 3.0, 10_000.0, true,
                2.5f, 5.0f, 90.0f, true);
        TrackingState.PositionSnapshot boundaryAltitude = state.snapshotPosition();
        check(boundaryAltitude.altitude == 10_000.0 && boundaryAltitude.hasAltitudeFix,
                "la borne supérieure ±10 000 m est inclusive dans le snapshot");

        state.publishAcceptedPosition(49.1, 3.1, -10_000.0, true,
                2.5f, 5.0f, 90.0f, true);
        TrackingState.PositionSnapshot lowerBoundaryAltitude = state.snapshotPosition();
        check(lowerBoundaryAltitude.altitude == -10_000.0 && lowerBoundaryAltitude.hasAltitudeFix,
                "la borne inférieure −10 000 m est inclusive dans le snapshot");

        state.setPosition(48.5, 2.1, 125.5, 3.25f, 4.5f, 181.0f, true, true);
        state.publishAcceptedPosition(49.0, 3.0, Double.NaN, false,
                2.5f, 5.0f, 90.0f, false);
        TrackingState.PositionSnapshot second = state.snapshotPosition();
        check(second.latitude == 49.0 && second.longitude == 3.0,
                "le nouveau fix remplace les deux coordonnées ensemble");
        check(second.altitude == 125.5,
                "un fix sans altitude conserve atomiquement la dernière altitude connue");
        check(!second.hasAltitudeFix,
                "la conservation de l'altitude ne prétend pas disposer d'un fix vertical");
        check(first.latitude == 48.5 && first.longitude == 2.1 && first.altitude == 125.5,
                "un ancien instantané reste immuable après une nouvelle publication");

        state.markFixUnavailable(false);
        TrackingState.PositionSnapshot stale = state.snapshotPosition();
        check(!stale.hasFix, "une perte de fix marque la position comme non actuelle");
        check(stale.latitude == 49.0 && stale.longitude == 3.0,
                "la perte de fix conserve les dernières coordonnées connues");
        check(stale.speedMps == 5.0f && stale.bearingDeg == 90.0f,
                "une invalidation non destructive conserve les indications de mouvement historiques");
        state.markFixUnavailable(true);
        TrackingState.PositionSnapshot noMotion = state.snapshotPosition();
        check(Double.isNaN(noMotion.speedMps) && Double.isNaN(noMotion.bearingDeg),
                "la suspension peut invalider vitesse et cap dans la même publication");
        check(noMotion.latitude == 49.0 && noMotion.altitude == 125.5,
                "l'invalidation du mouvement ne détruit pas les coordonnées conservées");

        state.resetSession(1_800_000_001_000L, 2_000L);
        TrackingState.PositionSnapshot reset = state.snapshotPosition();
        check(!reset.hasFix && !reset.hasAltitudeFix
                        && Double.isNaN(reset.latitude) && Double.isNaN(reset.altitude),
                "la remise à zéro de session publie un instantané vide");

        concurrentSnapshotsNeverMixFields(state);
        System.out.println("RESULTAT : " + passed + " reussis, 0 echoues");
    }

    private static void concurrentSnapshotsNeverMixFields(TrackingState state) throws Exception {
        final int updates = 25_000;
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final AtomicBoolean observed = new AtomicBoolean(false);

        Thread writer = new Thread(() -> {
            try {
                start.await();
                for (int i = 1; i <= updates; i++) {
                    state.setPosition(i, -i, i * 0.2,
                            (float) i, (float) -i, (float) (i % 360), true, true);
                }
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            } finally {
                finished.set(true);
            }
        }, "position-snapshot-writer");

        Thread reader = new Thread(() -> {
            try {
                start.await();
                while (!finished.get()) {
                    assertCoherent(state.snapshotPosition(), observed);
                }
                assertCoherent(state.snapshotPosition(), observed);
            } catch (Throwable failure) {
                error.compareAndSet(null, failure);
            }
        }, "position-snapshot-reader");

        writer.start();
        reader.start();
        start.countDown();
        writer.join(10_000L);
        reader.join(10_000L);
        check(!writer.isAlive() && !reader.isAlive(),
                "les lectures et publications concurrentes terminent sans blocage");
        check(error.get() == null,
                "aucun instantané concurrent ne mélange des champs de générations différentes");
        check(observed.get(), "le lecteur a observé au moins une position publiée");
    }

    private static void assertCoherent(TrackingState.PositionSnapshot snapshot,
                                       AtomicBoolean observed) {
        if (!snapshot.hasFix) return;
        observed.set(true);
        double latitude = snapshot.latitude;
        if (snapshot.longitude != -latitude
                || snapshot.altitude != latitude * 0.2
                || snapshot.accuracy != (float) latitude
                || snapshot.speedMps != (float) -latitude
                || snapshot.bearingDeg != (float) (((int) latitude) % 360)
                || !snapshot.hasAltitudeFix) {
            throw new AssertionError("instantané déchiré : latitude=" + latitude
                    + ", longitude=" + snapshot.longitude
                    + ", altitude=" + snapshot.altitude);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
