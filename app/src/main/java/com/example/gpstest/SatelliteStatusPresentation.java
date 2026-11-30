package com.example.gpstest;

/**
 * Classification pure de fraîcheur du dernier statut GnssStatus reçu.
 * Les valeurs historiques restent consultables, mais l'interface doit les
 * désigner explicitement comme anciennes. Le temps est monotone (elapsedRealtime).
 */
public final class SatelliteStatusPresentation {
    public enum State {
        NOT_RECEIVED, CURRENT, STALE, FUTURE_TIMESTAMP, INVALID_WINDOW
    }

    private SatelliteStatusPresentation() { }

    public static State classify(TrackingState.SatelliteSnapshot snapshot,
                                 long nowElapsedMs, long maxAgeMs) {
        if (snapshot == null || snapshot.elapsedMs <= 0L) return State.NOT_RECEIVED;
        if (maxAgeMs < 0L) return State.INVALID_WINDOW;
        if (nowElapsedMs < snapshot.elapsedMs) return State.FUTURE_TIMESTAMP;
        return snapshot.isFresh(nowElapsedMs, maxAgeMs) ? State.CURRENT : State.STALE;
    }

    /** Âge arrondi vers le haut en secondes ; -1 si l'horloge ne permet pas de le calculer. */
    public static long ageSecondsCeiling(TrackingState.SatelliteSnapshot snapshot,
                                         long nowElapsedMs) {
        if (snapshot == null || snapshot.elapsedMs <= 0L
                || nowElapsedMs < snapshot.elapsedMs) return -1L;
        long ageMs = nowElapsedMs - snapshot.elapsedMs;
        long seconds = ageMs / 1_000L + (ageMs % 1_000L == 0L ? 0L : 1L);
        return Math.max(1L, seconds);
    }
}
