#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques de sérialisation des abonnements et diagnostics GNSS."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
STATE = JAVA / "TrackingState.java"
SERVICE = JAVA / "TrackingService.java"
EXPERT = JAVA / "ExpertActivity.java"
WORKFLOW = ROOT / ".github/workflows/android-build.yml"


def read(path: Path) -> str:
    if not path.is_file():
        raise SystemExit("ERREUR — fichier absent : " + str(path.relative_to(ROOT)))
    return path.read_text(encoding="utf-8")


def require(condition: bool, label: str) -> None:
    if not condition:
        raise SystemExit("ERREUR — " + label)
    print("OK — " + label)


def body(source: str, signature: str, next_signature: str) -> str:
    start = source.find(signature)
    end = source.find(next_signature, start + len(signature))
    if start < 0 or end < 0:
        raise SystemExit("ERREUR — bloc source introuvable : " + signature)
    return source[start:end]


def main() -> int:
    state, service, expert, workflow = map(read, (STATE, SERVICE, EXPERT, WORKFLOW))
    subscribe = body(service, "private void subscribeSensors()", "@SuppressLint(\"MissingPermission\")")
    unsubscribe = body(service, "private void unsubscribeSensors()", "private void unsubscribeSensorsLocked()")
    unsubscribe_locked = body(service, "private void unsubscribeSensorsLocked()", "private void publishGnssSubscriptionSnapshot()")
    require("synchronized (gnssProcessingLock)" in subscribe,
            "les inscriptions sont sérialisées avec le pipeline et les callbacks")
    require("if (!running || serviceDestroying || state.isSuspended()) return;" in service,
            "un retry tardif ne peut pas réabonner un service suspendu ou détruit")
    suspend = body(service, "private void suspendTracking(String source)", "private void resumeTracking(String source)")
    require(suspend.find("synchronized (gnssProcessingLock)") < suspend.find("state.setSuspended(true);")
            < suspend.find("unsubscribeSensors();"),
            "la suspension ferme la porte logique avant de désinscrire les callbacks")
    prefs = body(service, "private void registerPrefsListener()", "private void unregisterPrefsListener()")
    require("synchronized (gnssProcessingLock)" in prefs
            and "subscribeSensorsLocked();" in prefs
            and "locationCallbackGeneration.invalidate();" in prefs,
            "le changement de cadence invalide et remplace l'abonnement sous un seul verrou")
    require("subscribeSensorsLocked();" in subscribe,
            "le chemin d'inscription possède un corps verrouillé unique")
    require("synchronized (gnssProcessingLock)" in unsubscribe
            and "unsubscribeSensorsLocked();" in unsubscribe,
            "les désinscriptions utilisent le même verrou de transition")
    require("gnssCallbacksEnabled = false;" in unsubscribe_locked
            and "gnssSubscriptionGeneration.incrementAndGet();" in unsubscribe_locked
            and "locationCallbackGeneration.invalidate();" in unsubscribe_locked
            and "statusCallbackGeneration.invalidate();" in unsubscribe_locked
            and "nmeaCallbackGeneration.invalidate();" in unsubscribe_locked,
            "les anciens callbacks sont désactivés et leurs générations invalidées")
    subscribe_locked = body(service, "private void subscribeSensorsLocked()", "private void unsubscribeSensors()")
    require("gnssCallbacksEnabled = true;" in subscribe_locked
            and "activePipeline.isRunning()" in subscribe_locked
            and "synchronized (gnssProcessingLock)" in subscribe,
            "les callbacks sont activés sous le verrou après inscription, uniquement si le pipeline est actif")
    require("activePipeline.post(() ->" not in subscribe_locked,
            "aucune activation différée ne laisse perdre les premiers callbacks déjà en file")
    require("public static final class GnssSubscriptionSnapshot" in state
            and "private volatile GnssSubscriptionSnapshot gnssSubscriptionSnapshot" in state
            and "state.setGnssSubscriptionSnapshot(" in service,
            "état des abonnements publié en une seule référence")
    require("public static final class GnssCallbackDiagnosticsSnapshot" in state
            and "private volatile GnssCallbackDiagnosticsSnapshot gnssCallbackDiagnosticsSnapshot" in state,
            "diagnostics immuables publiés atomiquement")
    require("requestedLocationIntervalMs" in state and "nextRawMeasurementsRetryElapsedMs" in state
            and "locationSubscriptionSinceElapsedMs" in state,
            "l'instantané d'abonnement expose cadence demandée et échéances indépendantes")
    for method, calls in (
        ("recordLocationCallback", ("state.recordLocationCallback(callbackReceivedElapsedMs, fixAgeAtReceiptMs);",)),
        ("recordSatelliteCallback", ("state.recordSatelliteCallback(frame.elapsedMs);",)),
        ("recordNmeaCallback", ("state.recordNmeaCallback(nmeaElapsedMs);",)),
        ("recordMeasurementCallback", ("state.recordMeasurementCallback(callbackElapsedMs);",)),
    ):
        require(method in state and all(call in service for call in calls),
                "observation monotone du canal " + method)
    require("android.os.SystemClock.elapsedRealtime()" in service
            and "private static long interval(" in state
            and "private static long monotonicMaximum(" in state
            and "fixAgeAtReceiptMs" in service,
            "intervalles et âge du fix calculés dans le même domaine monotone")
    for method in ("recordLocationProcessingDuration", "recordSatelliteProcessingDuration",
                   "recordNmeaProcessingDuration", "recordMeasurementProcessingDuration"):
        require(method in state and method in service,
                "durée de traitement mesurée pour le canal " + method)
    require("requestedLocationIntervalMs" in expert
            and "nextRawMeasurementsRetryElapsedMs" in expert
            and "Durée de traitement locale (dernier / maximum)" in expert
            and "Âge du fix Location à réception" in expert,
            "diagnostics Expert exposent cadence demandée, âge du fix et durée locale")
    require("CALLBACKS REÇUS — cadence observée par l'application" in expert
            and "elles ne révèlent pas la latence interne du chipset" in expert
            and "ui.postDelayed(this, 1000L);" in expert,
            "les limites de mesure sont explicites et les âges se rafraîchissent même en silence")
    require("measurementCallbackGeneration" in service
            and "registeredMeasurementsCallback" in service
            and "createRegisteredMeasurementsCallback()" in service
            and "LocationManagerCompat.unregisterGnssMeasurementsCallback(locationManager, callback)" in service,
            "les mesures brutes utilisent une génération invalidable et le même callback au retrait")
    require("eventLogger.snapshot().generation == eventLoggerGeneration" in service,
            "un événement brut ancien ne peut pas rejoindre un nouveau CSV")
    require("appendGnssRuntimeDiagnostics(details" in expert
            and "ÉTAT DES ABONNEMENTS GNSS" in expert,
            "état des abonnements et diagnostics accessibles dans l'écran Expert")
    require("Verify GNSS lifecycle and callback diagnostics contract" in workflow
            and "tools/verify_gnss_lifecycle_diagnostics.py" in workflow,
            "contrat cycle de vie/diagnostics exécuté par GitHub Actions")
    print("OK : contrats statiques cycle de vie et diagnostics vérifiés.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
