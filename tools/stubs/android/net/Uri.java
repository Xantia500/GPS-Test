package android.net;
public abstract class Uri {
    public static Uri parse(String value) {
        return new Uri() {
            @Override public String toString() { return value; }
        };
    }
    @Override public abstract String toString();
}
