package com.example.gpstest;

public final class MapViewportSnapshotTest {
    private static int passed;
    private static int failed;

    private static void check(String label, boolean condition) {
        if (condition) passed++; else failed++;
        System.out.println((condition ? "  OK   " : "  FAIL ") + label);
    }

    private static void rejects(String label, double latitude, double longitude, double zoom) {
        boolean rejected = false;
        try { new MapViewportSnapshot(latitude, longitude, zoom); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(label, rejected);
    }

    public static void main(String[] args) {
        MapViewportSnapshot snapshot = new MapViewportSnapshot(48.8566, 2.3522, 12.5);
        check("centre et zoom conservés sans arrondi", snapshot.latitude == 48.8566
                && snapshot.longitude == 2.3522 && snapshot.zoom == 12.5);
        check("snapshot immuable exposant uniquement des primitives finales",
                java.lang.reflect.Modifier.isFinal(MapViewportSnapshot.class.getModifiers())
                        && java.lang.reflect.Modifier.isFinal(field("latitude").getModifiers())
                        && java.lang.reflect.Modifier.isFinal(field("longitude").getModifiers())
                        && java.lang.reflect.Modifier.isFinal(field("zoom").getModifiers()));
        check("valeurs aux limites Mercator acceptées",
                new MapViewportSnapshot(MapRegionProjection.MAX_MERCATOR_LATITUDE, 180.0, 20.0).latitude
                        == MapRegionProjection.MAX_MERCATOR_LATITUDE
                        && new MapViewportSnapshot(-MapRegionProjection.MAX_MERCATOR_LATITUDE, -180.0, 3.0).longitude
                        == -180.0);
        check("égalité de snapshots identiques", snapshot.equals(
                new MapViewportSnapshot(48.8566, 2.3522, 12.5)));
        check("hashCode cohérent avec equals", snapshot.hashCode() ==
                new MapViewportSnapshot(48.8566, 2.3522, 12.5).hashCode());
        rejects("latitude au-delà du domaine Mercator rejetée", 86.0, 0.0, 4.0);
        rejects("latitude non finie rejetée", Double.NaN, 0.0, 4.0);
        rejects("longitude hors limites rejetée", 0.0, 180.1, 4.0);
        rejects("longitude infinie rejetée", 0.0, Double.POSITIVE_INFINITY, 4.0);
        rejects("zoom inférieur au minimum rejeté", 0.0, 0.0, 0.1);
        rejects("zoom supérieur au maximum rejeté", 0.0, 0.0, 24.1);
        rejects("zoom NaN rejeté", 0.0, 0.0, Double.NaN);
        System.out.println("RESULTAT : " + passed + " réussis, " + failed + " échoués");
        if (failed > 0) throw new AssertionError(failed + " tests échoués");
    }

    private static java.lang.reflect.Field field(String name) {
        try { return MapViewportSnapshot.class.getDeclaredField(name); }
        catch (NoSuchFieldException error) { throw new AssertionError(error); }
    }
}
