#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique du snapshot atomique de phrase GGA."""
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
    require("public static final class GgaSnapshot" in state,
            "modèle GGA immuable déclaré final")
    for field, value_type in {
        "fixQuality": "int", "qualityLabel": "String",
        "satellitesReported": "int", "hdop": "double", "elapsedMs": "long",
    }.items():
        require(f"public final {value_type} {field};" in state,
                "champ du snapshot GGA présent : " + field)
    require("private volatile GgaSnapshot ggaSnapshot = GgaSnapshot.empty();" in state,
            "une seule référence volatile publie la phrase GGA")
    require("public synchronized void setGgaSnapshot(int quality, String qualityLabel," in state,
            "publication atomique de la qualité, du HDOP, du nombre et de la date")
    require("state.setGgaSnapshot(gga.fixQuality, gga.qualityLabel()," in service
            and "gga.numSatellites, gga.hdop, nmeaElapsedMs);" in service,
            "une phrase GGA valide est publiée une seule fois")
    for forbidden in ("state.setFixQuality(gga.qualityLabel()", "state.setGgaHdop(gga.hdop"):
        require(forbidden not in service,
                "aucune publication GGA fractionnée dans le service : " + forbidden)
    require("final TrackingState.GgaSnapshot gga = state.snapshotGga();" in activity
            and "gga.freshQualityLabel(" in activity and "gga.freshHdop(" in activity,
            "MainActivity capture et utilise une unique GGA pour le label et le HDOP de secours")
    for forbidden in ("state.getFreshFixQuality(", "state.getFreshGgaHdop("):
        require(forbidden not in activity,
                "MainActivity n'assemble plus des getters GGA séparés : " + forbidden)
    require("GGA (type de correction) et GSA (dimension 2D/3D)" in activity
            and "receiverDop.freshHdop(" in activity
            and 'rxHSource = "GGA"' in activity,
            "GGA reste une source de secours distincte du HDOP GSA")
    require("Verify atomic GNSS GGA sentence snapshot contract" in workflow
            and "tools/verify_tracking_gga_snapshot.py" in workflow,
            "contrat GGA exécuté par GitHub Actions")
    print("OK : contrat statique GGA vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
