package com.example.gpstest;

import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;

/**
 * Classe les erreurs de stockage sans confondre une donnée GNSS absente et une
 * défaillance du support. Les errno Android sont prioritaires ; les messages
 * ne servent que de repli quand la couche Java masque l'errno.
 */
public final class StorageFailureClassifier {

    public enum Kind {
        NO_SPACE,
        READ_ONLY,
        PERMISSION_DENIED,
        IO_ERROR,
        UNKNOWN
    }

    private static final int MAX_CAUSE_DEPTH = 16;

    private StorageFailureClassifier() { }

    public static Kind classify(Throwable failure) {
        if (failure == null) return Kind.UNKNOWN;
        Set<Throwable> visited = Collections.newSetFromMap(
                new IdentityHashMap<Throwable, Boolean>());
        Throwable current = failure;
        boolean ioExceptionSeen = false;
        StringBuilder messages = new StringBuilder();
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (!visited.add(current)) break;
            if (current instanceof ErrnoException) {
                Kind errnoKind = classifyErrno(((ErrnoException) current).errno);
                if (errnoKind != Kind.UNKNOWN) return errnoKind;
            }
            if (current instanceof IOException) ioExceptionSeen = true;
            String message = current.getMessage();
            if (message != null && !message.isEmpty()) {
                if (messages.length() > 0) messages.append(' ');
                messages.append(message);
            }
            current = current.getCause();
        }

        String normalized = messages.toString().toUpperCase(Locale.ROOT);
        if (containsAny(normalized, "ENOSPC", "NO SPACE LEFT ON DEVICE", "DISK FULL",
                "QUOTA EXCEEDED", "ESPACE DE STOCKAGE INSUFFISANT", "QUOTA DÉPASSÉ")) {
            return Kind.NO_SPACE;
        }
        if (containsAny(normalized, "EROFS", "READ-ONLY FILE SYSTEM",
                "READ ONLY FILE SYSTEM", "SYSTÈME DE FICHIERS EN LECTURE SEULE")) {
            return Kind.READ_ONLY;
        }
        if (containsAny(normalized, "EACCES", "EPERM", "PERMISSION DENIED",
                "ACCESS DENIED", "PERMISSION REFUSÉE", "ACCÈS REFUSÉ")) {
            return Kind.PERMISSION_DENIED;
        }
        if (containsAny(normalized, "EIO", "INPUT/OUTPUT ERROR", "I/O ERROR",
                "ERREUR D'ENTRÉE/SORTIE")) {
            return Kind.IO_ERROR;
        }
        return ioExceptionSeen ? Kind.IO_ERROR : Kind.UNKNOWN;
    }

    /** Message stable et exploitable par l'utilisateur, sans chemin de fichier privé. */
    public static String describe(Throwable failure) {
        Kind kind = classify(failure);
        switch (kind) {
            case NO_SPACE:
                return "Espace de stockage insuffisant (ENOSPC/quota)";
            case READ_ONLY:
                return "Support de stockage en lecture seule (EROFS)";
            case PERMISSION_DENIED:
                return "Accès au stockage refusé (EACCES/EPERM)";
            case IO_ERROR:
                return "Erreur d'entrée/sortie du stockage (EIO/IOException)";
            default:
                return failure == null ? "Erreur inconnue" : failure.getClass().getSimpleName();
        }
    }

    public static String withContext(String context, Throwable failure) {
        String prefix = context == null || context.trim().isEmpty()
                ? "Opération de stockage" : context.trim();
        return prefix + " — " + describe(failure);
    }

    private static Kind classifyErrno(int errno) {
        if (errno == OsConstants.ENOSPC || errno == OsConstants.EDQUOT) return Kind.NO_SPACE;
        if (errno == OsConstants.EROFS) return Kind.READ_ONLY;
        if (errno == OsConstants.EACCES || errno == OsConstants.EPERM) {
            return Kind.PERMISSION_DENIED;
        }
        if (errno == OsConstants.EIO) return Kind.IO_ERROR;
        return Kind.UNKNOWN;
    }

    private static boolean containsAny(String value, String... needles) {
        for (String needle : needles) if (value.contains(needle)) return true;
        return false;
    }
}
