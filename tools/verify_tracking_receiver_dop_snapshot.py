#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique du snapshot atomique DOP récepteur / dimension GSA."""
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
    state = read(STATE)
    service = read(SERVICE)
    activity = read(MAIN)
    workflow = read(WORKFLOW)

    require("public static final class ReceiverDopSnapshot" in state,
            "modèle immuable de trame GSA déclaré final")
    for field, value_type in {
        "hdop": "double", "vdop": "double", "pdop": "double",
        "fixType": "int", "elapsedMs": "long",
    }.items():
        require(f"public final {value_type} {field};" in state,
                "champ immuable GSA présent : " + field)
    require("private volatile ReceiverDopSnapshot receiverDop = ReceiverDopSnapshot.empty();" in state,
            "une seule référence volatile publie DOP, dimension et horodatage")
    require("public ReceiverDopSnapshot snapshotReceiverDop()" in state,
            "les lecteurs capturent une seule trame GSA immuable")
    require("receiverDop = new ReceiverDopSnapshot(h, v, p, fixType, elapsedMs);" in state,
            "le producteur remplace atomiquement les cinq champs de la trame GSA")
    require("public double freshHdop(long nowElapsedMs, long maxAgeMs)" in state
            and "public int freshFixType(long nowElapsedMs, long maxAgeMs)" in state,
            "fraîcheur DOP et dimension évaluée depuis le même horodatage")

    require("final TrackingState.ReceiverDopSnapshot receiverDop =" in service
            and "state.snapshotReceiverDop();" in service,
            "TrackingService capture le snapshot GSA une fois par callback position")
    require("receiverDop.freshFixType(nowElapsed, 5_000L)" in service
            and "receiverDop.freshHdop(nowElapsed, 5_000L)" in service,
            "décision d'altitude et métadonnée HDOP GPX utilisent la même trame GSA")
    for forbidden in ("state.getFreshNmeaFixType(", "state.getFreshRxHdop(",
                      "state.getFreshRxVdop(", "state.getFreshRxPdop("):
        require(forbidden not in service,
                "TrackingService ne relit pas séparément un champ de la trame GSA : " + forbidden)

    require("final TrackingState.ReceiverDopSnapshot receiverDop = state.snapshotReceiverDop();" in activity,
            "MainActivity capture un snapshot GSA par rendu")
    require("renderHud(position, receiverDop, satellites, signalOk, renderElapsedMs);" in activity,
            "bandeau et écran utilisent le même snapshot GSA du rendu")
    for method in ("freshFixType", "freshHdop", "freshVdop", "freshPdop"):
        require(f"receiverDop.{method}(" in activity,
                "MainActivity utilise la vue snapshot pour " + method)
    for forbidden in ("state.getFreshNmeaFixType(", "state.getFreshRxHdop(",
                      "state.getFreshRxVdop(", "state.getFreshRxPdop("):
        require(forbidden not in activity,
                "MainActivity ne relit pas séparément un champ GSA : " + forbidden)

    require("Verify atomic GNSS receiver DOP snapshot contract" in workflow
            and "tools/verify_tracking_receiver_dop_snapshot.py" in workflow,
            "le contrat snapshot GSA est exécuté par GitHub Actions")
    print("OK : contrat statique LOT 8C-R4.2 vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
