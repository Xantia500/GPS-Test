package com.example.gpstest;

import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.IOException;

/** Contrats de classification des erreurs disque et de publication des compteurs. */
public final class StorageFailureClassifierTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        check(StorageFailureClassifier.classify(
                new ErrnoException("write", OsConstants.ENOSPC))
                == StorageFailureClassifier.Kind.NO_SPACE, "ENOSPC identifié comme stockage plein");
        check(StorageFailureClassifier.classify(
                new IOException("wrapper", new ErrnoException("fsync", OsConstants.ENOSPC)))
                == StorageFailureClassifier.Kind.NO_SPACE, "errno imbriqué prioritaire");
        check(StorageFailureClassifier.classify(
                new ErrnoException("write", OsConstants.EDQUOT))
                == StorageFailureClassifier.Kind.NO_SPACE, "EDQUOT identifié comme quota épuisé");
        check(StorageFailureClassifier.classify(
                new ErrnoException("open", OsConstants.EROFS))
                == StorageFailureClassifier.Kind.READ_ONLY, "EROFS identifié comme lecture seule");
        check(StorageFailureClassifier.classify(
                new ErrnoException("open", OsConstants.EACCES))
                == StorageFailureClassifier.Kind.PERMISSION_DENIED, "EACCES identifié comme refus d'accès");
        check(StorageFailureClassifier.classify(
                new ErrnoException("open", OsConstants.EPERM))
                == StorageFailureClassifier.Kind.PERMISSION_DENIED, "EPERM identifié comme refus d'accès");
        check(StorageFailureClassifier.classify(
                new ErrnoException("write", OsConstants.EIO))
                == StorageFailureClassifier.Kind.IO_ERROR, "EIO identifié comme erreur d'entrée/sortie");
        check(StorageFailureClassifier.classify(new IOException("No space left on device"))
                == StorageFailureClassifier.Kind.NO_SPACE, "message système ENOSPC pris en charge");
        check(StorageFailureClassifier.classify(new IOException("generic storage failure"))
                == StorageFailureClassifier.Kind.IO_ERROR, "IOException générique classée E/S");
        check(StorageFailureClassifier.classify(new IllegalArgumentException("bad GPX"))
                == StorageFailureClassifier.Kind.UNKNOWN, "erreur fonctionnelle non classée stockage");
        check(StorageFailureClassifier.describe(new ErrnoException("write", OsConstants.ENOSPC))
                .contains("ENOSPC"), "diagnostic utilisateur stable ENOSPC");
        check(StorageFailureClassifier.withContext("Écriture GPX", new IOException("disk full"))
                .startsWith("Écriture GPX — "), "contexte opérationnel conservé");

        TrackingState state = new TrackingState();
        state.setRawCsvCounters(4L, 3L, 0, 3L, 2L, 1L, 0L);
        check(state.getRawCsvRowsWritten() == 3L
                        && state.getRawCsvRowsSyncConfirmed() == 2L,
                "état distingue les lignes sérialisées des lignes sync-confirmées");
        state.setRawCsvCounters(4L, 3L, 0, 3L, 9L, 1L, 0L);
        check(state.getRawCsvRowsSyncConfirmed() == 3L,
                "compteur durable plafonné au nombre de lignes sérialisées");
        state.setRawCsvCounters(4L, 3L, 0, 3L, 1L, 0L);
        check(state.getRawCsvRowsSyncConfirmed() == 0L,
                "ancienne API de compteurs ne fabrique pas une preuve de sync");

        System.out.printf("StorageFailureClassifierTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean condition, String label) {
        if (condition) { passed++; System.out.println("OK   " + label); }
        else { failed++; System.err.println("FAIL " + label); }
    }
}
