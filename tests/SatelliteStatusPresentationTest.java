package com.example.gpstest;

import java.util.Collections;

/** Contrats de présentation des statuts satellites actuels, anciens ou absents. */
public final class SatelliteStatusPresentationTest {
    private static int passed;

    public static void main(String[] args) {
        check(SatelliteStatusPresentation.classify(null, 10_000L, 5_000L)
                        == SatelliteStatusPresentation.State.NOT_RECEIVED,
                "snapshot null classé sans réception");
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_000_000L, 1_000L);
        TrackingState.SatelliteSnapshot empty = state.snapshotSatelliteStatus();
        check(SatelliteStatusPresentation.classify(empty, 10_000L, 5_000L)
                        == SatelliteStatusPresentation.State.NOT_RECEIVED,
                "snapshot initial sans horodatage classé en attente");

        state.publishSatelliteStatus(Collections.emptyList(), 7, 4, 2, 35f,
                "L1 4/7", null, 2_000L);
        TrackingState.SatelliteSnapshot snapshot = state.snapshotSatelliteStatus();
        check(SatelliteStatusPresentation.classify(snapshot, 7_000L, 5_000L)
                        == SatelliteStatusPresentation.State.CURRENT,
                "la limite exacte de fraîcheur est incluse");
        check(SatelliteStatusPresentation.classify(snapshot, 7_001L, 5_000L)
                        == SatelliteStatusPresentation.State.STALE,
                "un milliseconde au-delà de la fenêtre est ancien");
        check(SatelliteStatusPresentation.ageSecondsCeiling(snapshot, 7_001L) == 6L,
                "l'âge affiché est arrondi vers le haut et n'affiche pas une durée trop courte");
        check(SatelliteStatusPresentation.classify(snapshot, 1_999L, 5_000L)
                        == SatelliteStatusPresentation.State.FUTURE_TIMESTAMP,
                "un horodatage postérieur à l'horloge de rendu est distingué d'un statut ancien");
        check(SatelliteStatusPresentation.ageSecondsCeiling(snapshot, 1_999L) == -1L,
                "aucun âge négatif n'est calculé pour un horodatage futur");
        check(SatelliteStatusPresentation.classify(snapshot, 7_000L, -1L)
                        == SatelliteStatusPresentation.State.INVALID_WINDOW,
                "une fenêtre invalide n'est pas assimilée à un statut actuel");
        check(snapshot.seen == 7 && snapshot.used == 4 && "L1 4/7".equals(snapshot.bandCounters),
                "la classification ne détruit ni ne réécrit les dernières valeurs historiques");

        System.out.println("TOTAL : " + passed + " réussis, 0 échoués");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
