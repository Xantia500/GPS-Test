#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique du snapshot atomique de position GNSS partagé avec l'UI."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
STATE = JAVA / "TrackingState.java"
SERVICE = JAVA / "TrackingService.java"
MAIN = JAVA / "MainActivity.java"
MAP = JAVA / "MapActivity.java"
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
    state = read(STATE)
    service = read(SERVICE)
    activity = read(MAIN)
    map_activity = read(MAP)
    workflow = read(WORKFLOW)

    require("public static final class PositionSnapshot" in state,
            "modèle de position dédié déclaré final")
    fields = {
        "hasFix": "boolean", "latitude": "double", "longitude": "double",
        "altitude": "double", "accuracy": "float", "speedMps": "float",
        "bearingDeg": "float", "hasAltitudeFix": "boolean",
    }
    for field, value_type in fields.items():
        require(f"public final {value_type} {field};" in state,
                "champ immuable de position présent : " + field)
    require("private volatile PositionSnapshot position = PositionSnapshot.empty();" in state,
            "publication par une unique référence volatile")
    require("public PositionSnapshot snapshotPosition()" in state,
            "lecteur obtient une référence immuable cohérente")
    require("public synchronized void publishAcceptedPosition(" in state
            and "boolean replaceAltitude" in state and "? altitudeCandidate : current.altitude" in state,
            "publication synchronisée et conservation atomique de la dernière altitude fiable")
    require("public synchronized void markFixUnavailable(boolean clearMotion)" in state,
            "invalidation du fix publiée en un seul snapshot sans effacer les coordonnées")
    require("private synchronized void resetPositionSnapshot()" in state
            and "resetPositionSnapshot();" in state,
            "nouvelle session publie atomiquement un snapshot vide")

    require("state.publishAcceptedPosition(" in service,
            "TrackingService publie chaque fix accepté en une seule opération")
    require("state.markFixUnavailable(false);" in service
            and "state.markFixUnavailable(true);" in service,
            "perte de fix et suspension publient leur état cohérent sans écriture séparée")
    for forbidden in ("state.setHasFix(", "state.setLatitude(", "state.setLongitude(",
                      "state.setAltitude(", "state.setAccuracy(",
                      "state.setSpeedMps(", "state.setBearingDeg("):
        require(forbidden not in service,
                "aucune publication du fix en champs séparés dans TrackingService : " + forbidden)

    for label, source in (("MainActivity", activity), ("MapActivity", map_activity)):
        require("snapshotPosition()" in source,
                label + " lit des instantanés de position")
        for forbidden in ("state.getLatitude(", "state.getLongitude(", "state.getAltitude(",
                          "state.getAccuracy(", "state.getSpeedMps(", "state.getBearingDeg(",
                          "state.hasAltitudeFix(", "st.getLatitude(", "st.getLongitude("):
            require(forbidden not in source,
                    label + " ne relit pas séparément les champs position : " + forbidden)
    require("TrackingState.PositionSnapshot position = state.snapshotPosition();" in activity
            and "private void renderHud(TrackingState.PositionSnapshot position," in activity
            and "boolean signalOk, long renderElapsedMs)" in activity
            and "renderHud(position, receiverDop, satellites, signalOk, renderElapsedMs);" in activity
            and "position.hasAltitudeFix" in activity,
            "le bandeau et les données détaillées utilisent le même snapshot de rendu")
    require("renderDatumAndAstro(position)" in activity,
            "datum et calculs astronomiques utilisent le snapshot du rendu courant")

    require("Verify atomic GNSS position snapshot contract" in workflow
            and "tools/verify_tracking_position_snapshot.py" in workflow,
            "le contrôle statique du snapshot est exécuté par GitHub Actions")
    print("OK : contrat statique LOT 8C-R4.1 vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
