package com.example.gpstest;

/** Contrats d'état des abonnements et de télémétrie observée des callbacks. */
public final class TrackingStateGnssRuntimeSnapshotTest {
    private static int passed;

    public static void main(String[] args) {
        TrackingState state = TrackingState.get();
        state.resetSession(1_800_000_000_000L, 1_000L);
        TrackingState.GnssSubscriptionSnapshot empty = state.snapshotGnssSubscriptions();
        check(!empty.locationSubscribed && !empty.satelliteStatusSubscribed
                        && !empty.nmeaSubscribed && !empty.rawMeasurementsSubscribed
                        && !empty.callbacksEnabled && !empty.coreComplete(),
                "nouvelle session sans abonnement annoncé");

        state.setGnssSubscriptionSnapshot(3L, true, true, false,
                false, false, false, 2, 2_000L, 7_000L,
                1_000L, 1_500L, 12_000L);
        TrackingState.GnssSubscriptionSnapshot partial = state.snapshotGnssSubscriptions();
        check(partial.locationSubscribed && partial.satelliteStatusSubscribed
                        && !partial.nmeaSubscribed && !partial.coreComplete(),
                "un abonnement partiel reste explicitement partiel");
        check(partial.generation == 3L && partial.attemptCount == 2
                        && partial.lastAttemptElapsedMs == 2_000L
                        && partial.nextRetryElapsedMs == 7_000L
                        && partial.requestedLocationIntervalMs == 1_000L
                        && partial.locationSubscriptionSinceElapsedMs == 1_500L
                        && partial.nextRawMeasurementsRetryElapsedMs == 12_000L
                        && partial.retryPending(6_999L)
                        && !partial.retryPending(7_000L),
                "génération, tentatives et échéance de retry sont cohérentes");

        state.setGnssSubscriptionSnapshot(4L, true, true, true,
                true, true, false, 3, 7_000L, 0L,
                2_000L, 7_100L, 0L);
        TrackingState.GnssSubscriptionSnapshot complete = state.snapshotGnssSubscriptions();
        check(complete.coreComplete() && complete.rawMeasurementsSubscribed
                        && complete.callbacksEnabled && !complete.retryPending(9_000L),
                "l'état complet distingue le canal brut et l'activation des callbacks");

        state.recordLocationCallback(1_000L, 100L);
        state.recordLocationCallback(1_500L, 140L);
        state.recordLocationCallback(1_400L, 500L); // anomalie synthétique : l'horloge ne doit pas reculer.
        state.recordLocationCallback(1_800L, 80L);
        state.recordSatelliteCallback(2_000L);
        state.recordSatelliteCallback(2_800L);
        state.recordNmeaCallback(2_100L);
        state.recordNmeaCallback(2_350L);
        state.recordMeasurementCallback(3_000L);
        state.recordMeasurementCallback(5_000L);
        state.recordLocationProcessingDuration(1_500_000L);
        state.recordLocationProcessingDuration(2_000_000L);
        state.recordSatelliteProcessingDuration(800_000L);
        state.recordNmeaProcessingDuration(200_000L);
        state.recordMeasurementProcessingDuration(4_000_000L);
        TrackingState.GnssCallbackDiagnosticsSnapshot diagnostics =
                state.snapshotGnssCallbackDiagnostics();
        check(diagnostics.locationCount == 4L
                        && diagnostics.lastLocationElapsedMs == 1_800L
                        && diagnostics.lastLocationIntervalMs == 300L
                        && diagnostics.maxLocationIntervalMs == 500L,
                "les callbacks position comptent et les intervalles sont monotones");
        check(diagnostics.satelliteCount == 2L
                        && diagnostics.lastSatelliteIntervalMs == 800L,
                "les intervalles de statut satellites sont calculés séparément");
        check(diagnostics.nmeaCount == 2L && diagnostics.lastNmeaIntervalMs == 250L,
                "les intervalles NMEA sont calculés séparément");
        check(diagnostics.measurementCount == 2L
                        && diagnostics.lastMeasurementIntervalMs == 2_000L,
                "les mesures brutes possèdent leur propre compteur et intervalle");
        check(diagnostics.lastLocationFixAgeMs == 80L
                        && diagnostics.maxLocationFixAgeMs == 500L,
                "l'âge du fix livré est conservé séparément et le maximum reste observable");
        check(diagnostics.lastLocationProcessingNanos == 2_000_000L
                        && diagnostics.maxLocationProcessingNanos == 2_000_000L
                        && diagnostics.lastSatelliteProcessingNanos == 800_000L
                        && diagnostics.lastNmeaProcessingNanos == 200_000L
                        && diagnostics.lastMeasurementProcessingNanos == 4_000_000L,
                "les durées locales de traitement sont suivies par canal sans les confondre avec l'âge du fix");
        check(TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(2_300L,
                        diagnostics.lastLocationElapsedMs) == 500L
                        && TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(1_700L,
                        diagnostics.lastLocationElapsedMs) == -1L,
                "l'âge est calculé uniquement si l'instant monotone est cohérent");

        state.resetSession(1_800_000_001_000L, 6_000L);
        TrackingState.GnssCallbackDiagnosticsSnapshot reset =
                state.snapshotGnssCallbackDiagnostics();
        check(reset.locationCount == 0L && reset.satelliteCount == 0L
                        && reset.nmeaCount == 0L && reset.measurementCount == 0L
                        && reset.lastLocationFixAgeMs == -1L
                        && reset.lastLocationProcessingNanos == -1L
                        && reset.maxLocationProcessingNanos == 0L,
                "reset efface les compteurs et durées d'une session précédente");
        check(state.snapshotGnssSubscriptions().generation == 0L
                        && !state.snapshotGnssSubscriptions().coreComplete(),
                "reset efface l'annonce d'abonnement de la session précédente");

        System.out.println("TOTAL : " + passed + " réussis, 0 échoués");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
