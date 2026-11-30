package android.location;
public class Location {
    private long elapsedRealtimeNanos;
    private final String provider;
    public Location(String provider) { this.provider = provider; }
    public Location(Location other) {
        this.provider = other == null ? null : other.provider;
        this.elapsedRealtimeNanos = other == null ? 0L : other.elapsedRealtimeNanos;
    }
    public String getProvider() { return provider; }
    public void setElapsedRealtimeNanos(long value) { elapsedRealtimeNanos = value; }
    public double getLatitude() { return 0; }
    public double getLongitude() { return 0; }
    public boolean hasAltitude() { return false; }
    public double getAltitude() { return 0; }
    public boolean hasAccuracy() { return false; }
    public float getAccuracy() { return 0; }
    public boolean hasSpeed() { return false; }
    public float getSpeed() { return 0; }
    public boolean hasBearing() { return false; }
    public float getBearing() { return 0; }
    public long getTime() { return 0; }
    public long getElapsedRealtimeNanos() { return elapsedRealtimeNanos; }
}
