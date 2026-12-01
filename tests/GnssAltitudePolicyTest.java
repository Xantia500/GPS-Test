package com.example.gpstest;

/** Tests unitaires de la règle unique de validité verticale GNSS. */
public final class GnssAltitudePolicyTest {
    private static int passed;

    public static void main(String[] args) {
        check(GnssAltitudePolicy.isValidAltitudeValue(0.0),
                "altitude zéro finie acceptée");
        check(GnssAltitudePolicy.isValidAltitudeValue(10_000.0),
                "borne haute inclusive acceptée");
        check(GnssAltitudePolicy.isValidAltitudeValue(-10_000.0),
                "borne basse inclusive acceptée");
        check(GnssAltitudePolicy.isValidAltitudeValue(8_848.86),
                "altitude terrestre élevée dans les bornes acceptée");
        check(!GnssAltitudePolicy.isValidAltitudeValue(10_000.0001),
                "altitude au-dessus de la borne haute rejetée");
        check(!GnssAltitudePolicy.isValidAltitudeValue(-10_000.0001),
                "altitude sous la borne basse rejetée");
        check(!GnssAltitudePolicy.isValidAltitudeValue(Double.NaN),
                "NaN rejeté");
        check(!GnssAltitudePolicy.isValidAltitudeValue(Double.POSITIVE_INFINITY),
                "+Infinity rejeté");
        check(!GnssAltitudePolicy.isValidAltitudeValue(Double.NEGATIVE_INFINITY),
                "-Infinity rejeté");
        check(!GnssAltitudePolicy.isUsableAltitude(false, 125.0, 3),
                "champ d'altitude absent rejeté même si une valeur est fournie");
        check(!GnssAltitudePolicy.isUsableAltitude(true, Double.NaN, 3),
                "altitude NaN rejetée malgré hasAltitude=true");
        check(!GnssAltitudePolicy.isUsableAltitude(true, 12_000.0, 3),
                "altitude hors plage rejetée malgré hasAltitude=true");
        check(!GnssAltitudePolicy.isUsableAltitude(true, 125.0, 2),
                "GSA 2D récent interdit une mesure verticale courante");
        check(GnssAltitudePolicy.isUsableAltitude(true, 125.0, 3),
                "GSA 3D récent et altitude valide acceptés");
        check(GnssAltitudePolicy.isUsableAltitude(true, 125.0, 0),
                "dimension GSA inconnue ne pénalise pas un champ Android valide");
        System.out.println("RESULTAT : " + passed + " reussis, 0 echoues");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
