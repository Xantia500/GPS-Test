#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique du snapshot atomique de GnssStatus."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
STATE = JAVA / "TrackingState.java"
SERVICE = JAVA / "TrackingService.java"
MAIN = JAVA / "MainActivity.java"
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
    state, service, activity, workflow = map(read, (STATE, SERVICE, MAIN, WORKFLOW))
    require("public static final class SatelliteSnapshot" in state,
            "modèle satellite immuable déclaré final")
    for field, value_type in {
        "satellites": "List<SatInfo>", "seen": "int", "used": "int",
        "activeConstellations": "int", "bestCn0": "float",
        "bandCounters": "String", "calculatedDop": "DopCalculator.Dop",
        "elapsedMs": "long",
    }.items():
        require(f"public final {value_type} {field};" in state,
                "champ du snapshot satellite présent : " + field)
    require("Collections.unmodifiableList(copy)" in state,
            "la liste et ses entrées immuables ne sont pas modifiables par les lecteurs")
    require("private volatile SatelliteSnapshot satelliteSnapshot = SatelliteSnapshot.empty();" in state,
            "une seule référence volatile publie le statut satellites")
    require("public synchronized void publishSatelliteStatus(" in state,
            "publication atomique du statut et de ses dérivés")
    require("state.publishSatelliteStatus(frame.satellites, frame.seen, frame.used," in service
            and "BandSupport.bandCounters(frame.satellites)," in service
            and "DopCalculator.compute(frame.satellites), frame.elapsedMs" in service,
            "liste, compteurs, bandes observées et DOP sont publiés depuis le même callback")
    require("final TrackingState.SatelliteSnapshot satelliteStatus =" in service
            and "satelliteStatus.isFresh(" in service
            and "nowElapsed, statusFreshnessMs);" in service,
            "décision de fix utilise un seul statut satellite daté")
    for forbidden in ("state.replaceSatellites(list);", "state.setSatellitesSeen(status.getSatelliteCount());",
                      "state.setSatellitesUsed(used);", "state.setActiveConstellations(",
                      "state.setMaxCn0(best);", "state.setBandCounters(BandSupport.bandCounters(list));",
                      "state.setCalcDop(DopCalculator.compute(list)"):
        require(forbidden not in service,
                "aucune publication satellite fractionnée en production : " + forbidden)
    require("final TrackingState.SatelliteSnapshot satellites = state.snapshotSatelliteStatus();" in activity
            and "renderHud(position, receiverDop, satellites, signalOk, renderElapsedMs," in activity
            and "satelliteFreshness);" in activity
            and "satellites.satellites" in activity and "satellites.freshCalculatedDop(" in activity,
            "HUD, compteurs, liste et DOP du rendu partagent le même snapshot")
    require("Verify atomic GNSS satellite status snapshot contract" in workflow
            and "tools/verify_tracking_satellite_snapshot.py" in workflow,
            "contrat satellite exécuté par GitHub Actions")
    print("OK : contrat statique satellite vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
