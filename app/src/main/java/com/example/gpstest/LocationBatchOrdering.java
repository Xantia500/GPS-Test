package com.example.gpstest;

import android.location.Location;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Copie et ordonne les batches de Location sans se servir de l'heure civile.
 * Si un seul timestamp monotone est absent, l'ordre OEM d'origine est conservé :
 * il est préférable de ne pas deviner plutôt que de mélanger deux domaines.
 */
public final class LocationBatchOrdering {
    public static final int MAX_BATCH_LOCATIONS = 256;

    private LocationBatchOrdering() { }

    /**
     * Retourne une liste indépendante et non modifiable.
     * @throws IllegalArgumentException si le fournisseur livre un batch
     *                                  anormalement grand (> 256 positions)
     */
    public static List<Location> copyAndOrder(List<Location> input) {
        if (input == null || input.isEmpty()) return Collections.emptyList();
        if (input.size() > MAX_BATCH_LOCATIONS) {
            throw new IllegalArgumentException("batch Location trop grand");
        }
        List<Location> copy = new ArrayList<>(input.size());
        boolean allMonotonicKnown = true;
        for (Location item : input) {
            if (item == null) {
                throw new IllegalArgumentException("Location nulle dans le batch");
            }
            Location detached = new Location(item);
            copy.add(detached);
            if (detached.getElapsedRealtimeNanos() <= 0L) allMonotonicKnown = false;
        }
        if (allMonotonicKnown) {
            // Collections.sort est stable : deux timestamps égaux gardent
            // l'ordre relatif communiqué par le fournisseur.
            Collections.sort(copy, Comparator.comparingLong(Location::getElapsedRealtimeNanos));
        }
        return Collections.unmodifiableList(copy);
    }

    /**
     * Calcule l'âge du fix le plus récent au moment où Android a livré le
     * callback (et non au moment, éventuellement plus tardif, où la FIFO le traite).
     * Retourne -1 si un timestamp monotone manque, est futur ou si l'entrée est invalide.
     */
    public static long fixAgeAtReceiptMs(List<Location> ordered, long callbackReceivedElapsedMs) {
        if (ordered == null || ordered.isEmpty() || callbackReceivedElapsedMs <= 0L) return -1L;
        long newestFixElapsedMs = 0L;
        for (Location location : ordered) {
            if (location == null) return -1L;
            long elapsedNanos = location.getElapsedRealtimeNanos();
            if (elapsedNanos <= 0L) return -1L;
            long elapsedMs = elapsedNanos / 1_000_000L;
            if (elapsedMs <= 0L) return -1L;
            newestFixElapsedMs = Math.max(newestFixElapsedMs, elapsedMs);
        }
        return newestFixElapsedMs > 0L && callbackReceivedElapsedMs >= newestFixElapsedMs
                ? callbackReceivedElapsedMs - newestFixElapsedMs : -1L;
    }

}
