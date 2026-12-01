package com.example.gpstest;

/**
 * État synchronisé du cycle de vie d'un segment GPX partagé entre les threads
 * GNSS, fichier et fermeture du service.
 *
 * Les drapeaux d'acceptation/échec/fermeture sont conservés dans le même objet
 * monitoré que la phase d'ouverture. Cela évite de publier des booléens depuis
 * ioFile puis de les lire sans relation happens-before depuis le pipeline GNSS.
 */
final class GpxSegmentIoState {
    enum Phase { OPENING, READY, FAILED, CLOSED }

    private Phase phase = Phase.OPENING;
    private boolean acceptingPoints = true;
    private boolean openFailed;
    private boolean writeFailed;

    synchronized boolean isOpening() {
        return phase == Phase.OPENING;
    }

    synchronized boolean markReady() {
        // Un échec peut avoir été publié pendant que l'ouverture était encore
        // en file (par exemple si une soumission de point n'a pas été acceptée).
        // Ne jamais laisser cette ouverture tardive rétablir READY.
        if (phase != Phase.OPENING || openFailed || writeFailed) return false;
        phase = Phase.READY;
        return true;
    }

    /** Échec de l'en-tête : aucun point ne doit plus rejoindre ce segment. */
    synchronized boolean failOpen() {
        if (phase != Phase.OPENING) return false;
        return markOpenFailedLocked();
    }

    /**
     * Échec de la transaction d'ouverture, y compris si le flux avait atteint
     * READY avant l'échec du premier flush/checkpoint. Cette variante est
     * réservée au catch de openRecordingSegmentOnIo().
     */
    synchronized boolean markOpenFailed() {
        if (phase == Phase.CLOSED || openFailed) return false;
        return markOpenFailedLocked();
    }

    private boolean markOpenFailedLocked() {
        openFailed = true;
        writeFailed = true;
        acceptingPoints = false;
        phase = Phase.FAILED;
        return true;
    }

    /** Échec d'une écriture : bloque immédiatement les nouvelles soumissions GNSS. */
    synchronized boolean markWriteFailed() {
        if (phase == Phase.CLOSED || writeFailed) return false;
        writeFailed = true;
        acceptingPoints = false;
        if (phase == Phase.READY) phase = Phase.FAILED;
        return true;
    }

    synchronized boolean canWrite() {
        return phase == Phase.READY && !writeFailed;
    }

    synchronized boolean isAcceptingPoints() {
        return acceptingPoints && phase != Phase.CLOSED && !openFailed && !writeFailed;
    }

    synchronized boolean isClosed() {
        return phase == Phase.CLOSED;
    }

    synchronized boolean hasOpenFailed() {
        return openFailed;
    }

    synchronized boolean hasWriteFailed() {
        return writeFailed;
    }

    /** Bloque les nouvelles soumissions avant d'ajouter la fermeture à la FIFO. */
    synchronized void stopAcceptingPoints() {
        acceptingPoints = false;
    }

    /** Termine le cycle ; true signifie qu'un flux READY était encore ouvert. */
    synchronized boolean finishClose() {
        if (phase == Phase.CLOSED) return false;
        boolean wasReady = phase == Phase.READY && !writeFailed;
        acceptingPoints = false;
        phase = Phase.CLOSED;
        return wasReady;
    }

    synchronized Phase phase() {
        return phase;
    }
}
