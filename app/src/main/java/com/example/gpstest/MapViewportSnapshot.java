package com.example.gpstest;

/**
 * État caméra indépendant du moteur cartographique, sûr à conserver dans un ViewModel.
 * Ne contient ni View, ni objet Mapsforge, ni ressource Android.
 */
public final class MapViewportSnapshot {
    public static final double MIN_ZOOM = 0.15d;
    public static final double MAX_ZOOM = 24.0d;

    public final double latitude;
    public final double longitude;
    public final double zoom;

    public MapViewportSnapshot(double latitude, double longitude, double zoom) {
        if (!Double.isFinite(latitude)
                || latitude < -MapRegionProjection.MAX_MERCATOR_LATITUDE
                || latitude > MapRegionProjection.MAX_MERCATOR_LATITUDE) {
            throw new IllegalArgumentException("Latitude de caméra hors limites Mercator");
        }
        if (!Double.isFinite(longitude) || longitude < -180.0d || longitude > 180.0d) {
            throw new IllegalArgumentException("Longitude de caméra hors limites");
        }
        if (!Double.isFinite(zoom) || zoom < MIN_ZOOM || zoom > MAX_ZOOM) {
            throw new IllegalArgumentException("Zoom de caméra hors limites");
        }
        this.latitude = latitude;
        this.longitude = longitude;
        this.zoom = zoom;
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof MapViewportSnapshot)) return false;
        MapViewportSnapshot that = (MapViewportSnapshot) other;
        return Double.compare(latitude, that.latitude) == 0
                && Double.compare(longitude, that.longitude) == 0
                && Double.compare(zoom, that.zoom) == 0;
    }

    @Override public int hashCode() {
        long lat = Double.doubleToLongBits(latitude);
        long lon = Double.doubleToLongBits(longitude);
        long z = Double.doubleToLongBits(zoom);
        int result = (int) (lat ^ (lat >>> 32));
        result = 31 * result + (int) (lon ^ (lon >>> 32));
        result = 31 * result + (int) (z ^ (z >>> 32));
        return result;
    }
}
