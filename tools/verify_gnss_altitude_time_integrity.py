#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrats statiques de vérité temporelle et de validité verticale GNSS R4.17."""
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
    service = read(JAVA / "TrackingService.java")
    fix = read(JAVA / "FixQuality.java")
    state = read(JAVA / "TrackingState.java")
    altitude = read(JAVA / "GnssAltitudePolicy.java")
    writer = read(JAVA / "GpxWriter.java")
    fix_test = read(TESTS / "FixQualityTest.java")
    altitude_test = read(TESTS / "GnssAltitudePolicyTest.java")
    position_test = read(TESTS / "TrackingStatePositionSnapshotTest.java")
    gpx_test = read(TESTS / "AdvancedTest.java")
    workflow = read(WORKFLOW)

    require("final long fixWall = location.getTime();" in service
            and "location.getTime() > 0 ? location.getTime() : nowWall" not in service
            and "location.getTime() > 0 ? location.getTime() : System.currentTimeMillis()" not in service,
            "le service ne remplace jamais une heure de fix absente par l'heure murale courante")
    require("if (fixWall > 0L && state.getFirstFixMs() < 0L)" in service
            and "if (!fixTracker.isEpochSet() && fixWall > 0L)" in service,
            "firstFix et l'époque GPX ne sont établis qu'avec une vraie heure civile positive")
    require("if (epochSet || firstFixWallMs <= 0L || t0ElapsedMs < 0L) return;" in fix,
            "une époque UTC invalide est refusée et une époque valide reste immuable")
    require("if (!epochSet || nowElapsedMs < epochElapsedMs) return -1L;" in fix
            and "if (!epochSet || nowElapsedMs < epochElapsedMs) return Long.MIN_VALUE;" in fix,
            "temps GPX et dérive restent explicitement inconnus sans ancre valide")
    require("if (p.timeUtcMs > 0)" in writer
            and "Un fix réel ne doit jamais être daté de 1970" in fix,
            "le writer omet le temps de point tant qu'aucune heure UTC ne peut être établie")

    require("Double.isFinite(altitudeMeters)" in altitude
            and "MIN_ALTITUDE_METERS = -10_000.0" in altitude
            and "MAX_ALTITUDE_METERS = 10_000.0" in altitude,
            "la politique d'altitude impose finitude et bornes inclusives ±10 000 m")
    require("freshReceiverFixType != 2" in altitude,
            "une trame GSA 2D récente empêche de déclarer une mesure verticale actuelle")
    require("GnssAltitudePolicy.isUsableAltitude(" in service
            and "location.hasAltitude(), altitudeMeters, freshGsaFixType" in service,
            "le même verdict d'altitude alimente la qualification du fix")
    require("GnssAltitudePolicy.isValidAltitudeValue(altitude)" in state
            and "candidateUsable ? altitudeCandidate : current.altitude" in state
            and "this.hasAltitudeFix = hasAltitudeFix && validAltitude;" in state,
            "le snapshot normalise les valeurs et ne peut pas annoncer une altitude invalide")
    require((TESTS / "GnssAltitudePolicyTest.java").is_file()
            and (TESTS / "TrackingStatePositionSnapshotTest.java").is_file()
            and "epochTimeMs(T0E) == -1L" in fix_test
            and "Double.NaN" in altitude_test
            and "invalidCandidate" in position_test
            and "lowerBoundaryAltitude" in position_test
            and "!noUtcTimeXml.contains(\"<time>\")" in gpx_test,
            "les tests couvrent heure absente, altitudes invalides et omission GPX")
    require("Verify GNSS altitude and UTC integrity contract" in workflow
            and "tools/verify_gnss_altitude_time_integrity.py" in workflow,
            "le contrat R4.17 est intégré au workflow GitHub Actions")

    print("OK : contrats statiques de vérité temporelle et de validité verticale GNSS R4.17 vérifiés.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
