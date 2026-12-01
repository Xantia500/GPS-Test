package android.system;

/** JVM test stub matching the Android platform exception type. */
public class ErrnoException extends Exception {
    public final String functionName;
    public final int errno;

    public ErrnoException(String functionName, int errno) {
        super(functionName + " failed (errno=" + errno + ")");
        this.functionName = functionName;
        this.errno = errno;
    }
}
