package com.example.gpstest;

/**
 * Politique unique de validité d'une altitude GNSS destinée à l'interface et au GPX.
 *
 * Les coordonnées horizontales restent indépendantes : un fix 2D est exploitable
 * pour latitude/longitude, mais ne doit pas promouvoir une altitude héritée ou
 * invalide comme mesure verticale du fix courant.
 */
public final class GnssAltitudePolicy {
    public static final double MIN_ALTITUDE_METERS = -10_000.0;
    public static final double MAX_ALTITUDE_METERS = 10_000.0;

    private GnssAltitudePolicy() { }

    /** Contrôle la valeur seule, conformément aux bornes GPX décidées pour le projet. */
    public static boolean isValidAltitudeValue(double altitudeMeters) {
        return Double.isFinite(altitudeMeters)
                && altitudeMeters >= MIN_ALTITUDE_METERS
                && altitudeMeters <= MAX_ALTITUDE_METERS;
    }

    /**
     * Vrai uniquement si le framework annonce le champ, sa valeur est exploitable
     * et une trame GSA récente ne déclare pas explicitement un fix 2D.
     * Un type GSA 0 (inconnu/absent/périmé) ne bloque pas une altitude Android valide.
     */
    public static boolean isUsableAltitude(boolean hasAltitudeField,
                                           double altitudeMeters,
                                           int freshReceiverFixType) {
        return hasAltitudeField
                && freshReceiverFixType != 2
                && isValidAltitudeValue(altitudeMeters);
    }
}
