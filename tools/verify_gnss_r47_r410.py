#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques du lot intégré GNSS R4.7 à R4.10."""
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
    fix = read(JAVA / "FixQuality.java")
    service = read(JAVA / "TrackingService.java")
    pipeline = read(JAVA / "GnssEventPipeline.java")
    ordering = read(JAVA / "LocationBatchOrdering.java")
    raw = read(JAVA / "RawMeasurementsCsvLogger.java")
    nmea = read(JAVA / "NmeaParser.java")
    state = read(JAVA / "TrackingState.java")
    expert = read(JAVA / "ExpertActivity.java")
    workflow = read(WORKFLOW)

    # R4.7 — transition, perte et ordre monotone.
    require("OUT_OF_ORDER" in fix and "fixElapsedMs < prevElapsedMs" in fix,
            "un fix strictement antérieur au dernier point est rejeté")
    require("public static final class TrackerSnapshot" in fix
            and "public final long transitionCount;" in fix
            and "public final TransitionCause lastTransitionCause;" in fix,
            "la machine de qualité publie un instantané immuable de ses transitions")
    require("lostEpisodeCount++;" in fix
            and "TransitionCause.CALLBACK_TIMEOUT" in fix,
            "le watchdog compte une perte une seule fois à la transition vers NO_SIGNAL")
    require("public void forceLoss(long nowElapsedMs, TransitionCause cause)" in fix
            and "if (signalState != SignalState.NO_SIGNAL) lostEpisodeCount++;" in fix,
            "les pertes explicites ne dupliquent pas un épisode déjà ouvert")
    require("publishFixTrackerSnapshot(nowElapsed);" in service
            and "state.setFixQualitySnapshot(snapshot);" in service,
            "le service publie ensemble état, âges, rejet et transition")

    # R4.8 — ingress, FIFO bornée, batch copié et ordonné.
    require("MAX_PENDING_TASKS = 512" in pipeline
            and '"gnss-events"' in pipeline and '"gnss-ingress"' in pipeline,
            "pipeline avec ingress léger et file applicative de traitement bornée")
    require("public static final class Snapshot" in pipeline
            and "positionOverflow" in pipeline and "satelliteOverflow" in pipeline
            and "nmeaOverflow" in pipeline and "lastQueueDelayNanos" in pipeline
            and "inputRejected" in pipeline and "nmeaInputRejected" in pipeline
            and "private synchronized void publishSnapshot()" in pipeline,
            "télémétrie de file et surcharge exposées par canal")
    require("private boolean stopped;" in pipeline
            and "if (stopped) return false;" in pipeline
            and "stopped = true;" in pipeline,
            "une instance arrêtée est terminale et ne peut pas redémarrer en parallèle de son ancienne file")
    require("public static final int MAX_BATCH_LOCATIONS = 256" in ordering
            and "new Location(item)" in ordering
            and "getElapsedRealtimeNanos()" in ordering
            and "Collections.unmodifiableList(copy)" in ordering,
            "les batches Location sont copiés, bornés et triés uniquement sur temps monotone connu")
    require("fixAgeAtReceiptMs(List<Location> ordered, long callbackReceivedElapsedMs)" in ordering
            and "callbackReceivedElapsedMs - newestFixElapsedMs" in ordering
            and "callbackReceivedElapsedMs >= newestFixElapsedMs" in ordering,
            "l'âge du fix batch est mesuré à la réception réelle, sans âge négatif ni horloge murale")
    require("dispatchLocationCallback(generation, Collections.singletonList(detached)," in service
            and "dispatchLocationCallback(generation, detached, callbackReceivedElapsedMs)" in service
            and "state.recordLocationCallback(callbackReceivedElapsedMs, fixAgeAtReceiptMs);" in service,
            "un batch compte comme un callback unique et conserve l'instant de livraison framework")
    require("callbackReceivedElapsedMs" in fix
            and "lastCallbackElapsedMs = Math.max(lastCallbackElapsedMs, safeCallbackElapsedMs);" in fix
            and "latestAcceptedCallbackElapsedMs" in fix,
            "le watchdog utilise l'heure de réception, sans modifier l'instant de validation du fix")
    require("AtomicReference<LocationCallbackMarker> lastLocationCallbackMarker" in service
            and "latestLocationCallbackElapsedMs()" in service
            and "previous.generation > generation" in service,
            "le watchdog lit un marqueur atomique par génération sans attendre le verrou métier")
    require("? fixElapsedNanos / 1_000_000L : callbackReceivedElapsedMs;" in service,
            "une Location sans horodatage monotone utilise sa réception et non son heure tardive de traitement")
    require("activeNmeaCallbackReceivedElapsedNanos" in service
            and "activeNmeaCallbackReceivedWallMs" in service
            and "RawMeasurementsFormatter.nmeaCsvLine(\n                                    nmeaWallMs, nmeaElapsedNanos, message)" in service,
            "les horloges NMEA monotone et civile sont capturées avant la FIFO et réutilisées au traitement")
    require("LocationBatchOrdering.copyAndOrder(locations)" in service
            and "dispatchCallback(GnssEventPipeline.Channel.POSITION" in service
            and "dispatchCallback(GnssEventPipeline.Channel.SATELLITE" in service
            and "dispatchCallback(GnssEventPipeline.Channel.NMEA" in service,
            "les trois canaux principaux rejoignent la FIFO applicative")
    require("class SatelliteStatusFrame" in service
            and "captureSatelliteStatus(status)" in service,
            "GnssStatus est détaché du callback framework avant traitement différé")
    require("gnssCallback = new GnssStatus.Callback" not in service,
            "aucun ancien callback satellite direct ne contourne le pipeline")

    # R4.9 — débit et mémoire des mesures brutes / NMEA.
    require("MAX_ROW_CHARACTERS = 65_536" in raw
            and "oversizedRowsDropped" in raw
            and "eventsReceived" in raw and "rowsWritten" in raw,
            "lignes CSV brutes bornées et compteurs cumulatifs 64 bits")
    require("row.length() > MAX_ROW_CHARACTERS" in raw,
            "une ligne CSV géante est comptée puis écartée avant mise en file")
    require("MAX_SENTENCE_LENGTH_CHARS = 4096" in nmea
            and "line.length() > MAX_SENTENCE_LENGTH_CHARS" in nmea,
            "les phrases NMEA sont rejetées avant trim/split si elles dépassent 4096 caractères")
    require("MAX_EXPERT_NMEA_LINES = 200" in state
            and "MAX_EXPERT_NMEA_LINE_CHARS = 1024" in state
            and "MAX_EXPERT_NMEA_TOTAL_CHARS = 32 * 1024" in state,
            "le tampon NMEA Expert possède des bornes de lignes et de mémoire")

    # R4.10 — diagnostics honnêtes, domaine monotone et limitations explicites.
    require("FIFO GNSS (maximum " in expert
            and "Saturations FIFO par canal" in expert
            and "Attente FIFO dernier / maximum" in expert
            and "entrées invalides/volumineuses" in expert
            and "Entrées invalides par canal" in expert,
            "l'écran Expert expose capacité et diagnostics de surcharge/attente")
    require("Âge du fix Location à réception" in expert
            and "Durée de traitement locale (dernier / maximum)" in expert
            and "elles ne révèlent pas la latence interne du chipset" in expert,
            "les mesures d'âge et de traitement sont distinguées de la latence matérielle")
    require("Verify integrated GNSS R4.7-R4.10 robustness contract" in workflow
            and "tools/verify_gnss_r47_r410.py" in workflow,
            "le nouveau contrat R4.7-R4.10 est exécuté par GitHub Actions")

    # Test presence prevents silently dropping a whole workstream from JVM CI.
    for test_file, description in (
        ("FixQualityTest.java", "tests de transitions de qualité et ordre temporel"),
        ("GnssEventPipelineTest.java", "tests FIFO, saturation, erreurs et cycle de vie"),
        ("LocationBatchOrderingTest.java", "tests des batches Location et âge à réception"),
        ("RawMeasurementsCsvLoggerTest.java", "tests de bornage CSV et rejets"),
        ("NmeaRobustnessTest.java", "tests de robustesse NMEA"),
    ):
        require((TESTS / test_file).is_file(), description)

    print("OK : contrats statiques intégrés R4.7 à R4.10 vérifiés.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
