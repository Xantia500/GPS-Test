#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques de classification du stockage et de durabilité CSV R4.21."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
TESTS = ROOT / "tests"
WORKFLOW = ROOT / ".github/workflows/android-build.yml"


def read(path: Path) -> str:
    if not path.is_file():
        raise SystemExit("ERREUR — fichier absent : " + str(path.relative_to(ROOT)))
    return path.read_text(encoding="utf-8")


def require(condition: bool, label: str) -> None:
    if not condition:
        raise SystemExit("ERREUR — " + label)
    print("OK — " + label)


def main() -> int:
    classifier = read(JAVA / "StorageFailureClassifier.java")
    logger = read(JAVA / "RawMeasurementsCsvLogger.java")
    state = read(JAVA / "TrackingState.java")
    service = read(JAVA / "TrackingService.java")
    expert = read(JAVA / "ExpertActivity.java")
    cleaner = read(JAVA / "TrackCleaner.java")
    recovery = read(JAVA / "GpxRecovery.java")
    classifier_test = read(TESTS / "StorageFailureClassifierTest.java")
    logger_test = read(TESTS / "RawMeasurementsCsvLoggerTest.java")
    workflow = read(WORKFLOW)

    require("instanceof ErrnoException" in classifier
            and "OsConstants.ENOSPC" in classifier
            and "OsConstants.EDQUOT" in classifier
            and "OsConstants.EROFS" in classifier
            and "OsConstants.EACCES" in classifier
            and "OsConstants.EPERM" in classifier
            and "OsConstants.EIO" in classifier,
            "les errno Android ENOSPC/EDQUOT/EROFS/EACCES/EPERM/EIO sont classés explicitement")
    require("IdentityHashMap" in classifier and "MAX_CAUSE_DEPTH = 16" in classifier,
            "la traversée des causes est bornée et protégée contre les cycles")
    require("NO_SPACE" in classifier and "READ_ONLY" in classifier
            and "PERMISSION_DENIED" in classifier and "IO_ERROR" in classifier,
            "les causes de panne stockage ont des catégories distinctes")
    require("public static String withContext" in classifier
            and "sans chemin de fichier privé" in classifier,
            "le diagnostic fournit un contexte sans divulguer le chemin privé")

    require("rowsSyncConfirmed" in logger
            and "rowsSyncConfirmed = rowsWritten" in logger
            and "private void syncMeasured" in logger
            and "syncOperation.sync(targetOutput)" in logger
            and "syncMeasured(token, currentOutput)" in logger,
            "le compteur sync-confirmé n'avance qu'après le succès du helper sync instrumenté")
    require("rowsSyncConfirmed < rowsWritten" in logger
            and "Durabilité partielle" in logger,
            "les lignes postérieures au dernier sync sont signalées comme non confirmées")
    require("Synchronisation finale non confirmée" in logger
            and "if (closeError == null) closeError = warning" in logger,
            "l'échec du sync final remonte au callback de fermeture")
    require("rawCsvRowsSyncConfirmed" in state
            and "Math.min(rawCsvRowsWritten" in state,
            "TrackingState expose un compteur sync-confirmé borné au sérialisé")
    require("snapshot.rowsSyncConfirmed" in service
            and "CSV fermé — durabilité non confirmée" in service,
            "le service transmet la preuve sync et distingue une fermeture incertaine")
    require("Lignes couvertes par un sync confirmé" in expert
            and "getRawCsvRowsSyncConfirmed()" in expert,
            "l'écran Expert sépare lignes sérialisées et lignes sync-confirmées")
    require("StorageFailureClassifier.withContext(\"Écriture GPX\"" in service
            and "Synchronisation stockage GPX non confirmée" in service
            and "StorageFailureClassifier.withContext(\"Journal CSV GNSS\"" in logger
            and "StorageFailureClassifier.withContext(" in cleaner
            and "StorageFailureClassifier.classify(e)" in recovery,
            "les chemins GPX, CSV, nettoyage et récupération affichent les classes d'erreur stockage")
    require("ENOSPC" in classifier_test and "EDQUOT" in classifier_test and "EROFS" in classifier_test
            and "EACCES" in classifier_test and "EPERM" in classifier_test
            and "EIO" in classifier_test and "errno imbriqué prioritaire" in classifier_test,
            "les tests couvrent les errno et causes imbriquées")
    require("testFinalSyncFailureIsNotReportedDurable" in logger_test
            and "rowsSyncConfirmed == 0L" in logger_test
            and "l'avertissement de durabilité classe le stockage plein" in logger_test,
            "un échec injecté du sync final n'est jamais présenté comme durable")
    require("Verify storage failure classification and CSV durability telemetry" in workflow
            and "tools/verify_storage_diagnostics.py" in workflow,
            "la garde R4.21 est exécutée par GitHub Actions")

    print("OK : contrats statiques de classification stockage et observabilité de durabilité R4.21 vérifiés.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
