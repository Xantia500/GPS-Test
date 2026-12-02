package com.example.gpstest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Coupe les polylignes au passage +/-180° et ajoute les points d'intersection réels. */
public final class MapTraceSegmenter {
    private MapTraceSegmenter() { }

    /** Résultat de découpe bornée : aucune liste n'est construite au-delà du plafond. */
    public static final class Result {
        public final List<List<MapPoint>> segments;
        public final boolean truncated;
        public final int processedPoints;

        private Result(List<List<MapPoint>> segments, boolean truncated, int processedPoints) {
            // Les lignes sont figées au moment de leur transfert dans la liste
            // locale du découpeur : seule l'enveloppe externe doit être copiée.
            this.segments = Collections.unmodifiableList(new ArrayList<>(segments));
            this.truncated = truncated;
            this.processedPoints = Math.max(0, processedPoints);
        }
    }

    /** Compatibilité historique : retourne tous les segments. */
    public static List<List<MapPoint>> splitAtAntimeridian(List<MapPoint> input) {
        return splitAtAntimeridianBounded(input, Integer.MAX_VALUE).segments;
    }

    /**
     * Variante bornée. Dès que la création d'un segment supplémentaire ferait
     * dépasser maxSegments, le parcours s'arrête sans allouer les parties suivantes.
     * La dernière partie déjà complète reste disponible et le résultat marque la troncature.
     */
    public static Result splitAtAntimeridianBounded(List<MapPoint> input, int maxSegments) {
        if (input == null || input.size() < 2) {
            return new Result(Collections.emptyList(), false, 0);
        }
        if (maxSegments <= 0) return new Result(Collections.emptyList(), true, 0);

        ArrayList<List<MapPoint>> result = new ArrayList<>(Math.min(maxSegments, 16));
        ArrayList<MapPoint> current = new ArrayList<>();
        MapPoint previous = null;
        int processed = 0;
        boolean truncated = false;
        for (MapPoint point : input) {
            processed++;
            if (point == null) continue;
            if (previous != null) {
                double delta = point.longitude - previous.longitude;
                if (Math.abs(delta) > 180.0) {
                    boolean crossesEast = delta < -180.0;
                    double adjustedLongitude = point.longitude + (crossesEast ? 360.0 : -360.0);
                    double boundary = crossesEast ? 180.0 : -180.0;
                    double denominator = adjustedLongitude - previous.longitude;
                    double fraction = denominator == 0.0 ? 0.0
                            : (boundary - previous.longitude) / denominator;
                    fraction = Math.max(0.0, Math.min(1.0, fraction));
                    double crossingLatitude = previous.latitude
                            + (point.latitude - previous.latitude) * fraction;
                    MapPoint firstEdge = new MapPoint(crossingLatitude, boundary);
                    MapPoint otherEdge = new MapPoint(crossingLatitude, -boundary);
                    current.add(firstEdge);
                    if (current.size() >= 2) result.add(Collections.unmodifiableList(current));
                    current = new ArrayList<>();
                    current.add(otherEdge);
                    if (result.size() >= maxSegments) {
                        truncated = true;
                        break;
                    }
                }
            }
            current.add(point);
            previous = point;
        }
        if (!truncated && current.size() >= 2) {
            if (result.size() < maxSegments) result.add(Collections.unmodifiableList(current));
            else truncated = true;
        }
        return new Result(result, truncated, processed);
    }

    public static List<List<MapPoint>> splitAll(List<List<MapPoint>> input) {
        if (input == null || input.isEmpty()) return Collections.emptyList();
        ArrayList<List<MapPoint>> result = new ArrayList<>();
        for (List<MapPoint> line : input) result.addAll(splitAtAntimeridian(line));
        return Collections.unmodifiableList(result);
    }

}
