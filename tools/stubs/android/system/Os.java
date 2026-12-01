package android.system;

import java.io.File;
import java.io.IOException;

/** JVM test stub; Android production uses the same-filesystem POSIX rename. */
public final class Os {
    private Os() { }

    public static void rename(String oldPath, String newPath) throws ErrnoException {
        File source = new File(oldPath);
        File target = new File(newPath);
        if (!source.renameTo(target)) {
            throw new ErrnoException("rename", 5);
        }
    }
}
