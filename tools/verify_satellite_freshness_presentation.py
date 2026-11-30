#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Guard the UI contract for fresh, stale, absent and inconsistent satellite data."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
MAIN = JAVA / "MainActivity.java"
PRESENTATION = JAVA / "SatelliteStatusPresentation.java"
LAYOUT = ROOT / "app/src/main/res/layout/activity_main.xml"
STRINGS = ROOT / "app/src/main/res/values/strings.xml"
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
    activity, helper, layout, strings, workflow = map(
        read, (MAIN, PRESENTATION, LAYOUT, STRINGS, WORKFLOW))

    require("public enum State" in helper and all(
        token in helper for token in (
            "NOT_RECEIVED", "CURRENT", "STALE", "FUTURE_TIMESTAMP", "INVALID_WINDOW")),
        "la classification distingue absence, fraîcheur, péremption, horloge future et fenêtre invalide")
    require("snapshot.isFresh(nowElapsedMs, maxAgeMs)" in helper
            and "ageSecondsCeiling" in helper,
            "le calcul de fraîcheur réutilise le contrat du snapshot et refuse les âges négatifs")
    require("GnssAcquisitionConfig.statusFreshnessMs(" in activity
            and "Prefs.readGnssIntervalMs(this)" in activity
            and "SatelliteStatusPresentation.classify(satellites, renderElapsedMs" in activity,
            "la vue utilise la même fenêtre dynamique que le jugement de fix du service")
    require("switch (satelliteFreshness)" in activity and all(
        token in activity for token in (
            "case CURRENT", "case NOT_RECEIVED", "case STALE",
            "case FUTURE_TIMESTAMP", "case INVALID_WINDOW")),
        "les cinq états de fraîcheur ont un rendu explicite")
    require("tvSatelliteStatusNote" in activity and "R.string.satellite_status_stale" in activity,
            "une note visible précise l'âge et le caractère historique des données")
    require("R.string.hud_sats_stale" in activity and "R.string.hud_sats_none" in activity,
            "le bandeau compact ne présente pas un compteur périmé comme actuel")
    require("android:id=\"@+id/tvSatelliteStatusNote\"" in layout,
            "le layout réserve une ligne dédiée à la fraîcheur des données satellites")
    for key in ("satellite_status_waiting", "satellite_status_stale",
                "satellite_status_clock_inconsistent", "satellite_status_freshness_unavailable",
                "hud_sats_stale", "position_last_known_recording",
                "position_last_known_not_recording", "position_last_known_age_unknown"):
        require(f'name="{key}"' in strings, "ressource de statut présente : " + key)
    require("fixStatus.ageSinceLastGoodAt(renderElapsedMs)" in activity
            and "tvSignalNote.setText(getString(message, ageSeconds))" in activity,
            "l'âge de la dernière position valide est affiché depuis le tracker monotone")
    require("grpPosition.setAlpha" not in activity and "grpPosition" not in activity,
            "aucune réduction d'opacité ne détruit le contraste des coordonnées conservées")
    require("Verify satellite freshness and historical display contract" in workflow
            and "tools/verify_satellite_freshness_presentation.py" in workflow,
            "contrat de fraîcheur inclus dans GitHub Actions")
    print("OK : contrat de fraîcheur/presentation satellites vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
