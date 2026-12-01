#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique du snapshot atomique de position GNSS partagé avec l'UI."""
from pathlib import Path
import re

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


def extract_method_body(source: str, signature_pattern: str) -> str:
    """Extrait le corps d'une méthode Java en ignorant commentaires et littéraux.

    Le contrôle reste volontairement ciblé : il ne s'agit pas d'un parseur Java
    complet, mais le comptage des accolades ne doit pas être perturbé par une
    accolade présente dans une chaîne ou un commentaire.
    """
    match = re.search(signature_pattern, source, re.MULTILINE)
    if match is None:
        raise SystemExit("ERREUR — méthode introuvable : " + signature_pattern)

    opening = source.find("{", match.end())
    if opening < 0:
        raise SystemExit("ERREUR — corps absent pour : " + signature_pattern)

    depth = 1
    index = opening + 1
    state = "code"
    while index < len(source):
        char = source[index]
        following = source[index + 1] if index + 1 < len(source) else ""

        if state == "line_comment":
            if char == "\n":
                state = "code"
        elif state == "block_comment":
            if char == "*" and following == "/":
                state = "code"
                index += 1
        elif state == "string":
            if char == "\\":
                index += 1
            elif char == '"':
                state = "code"
        elif state == "character":
            if char == "\\":
                index += 1
            elif char == "'":
                state = "code"
        else:
            if char == "/" and following == "/":
                state = "line_comment"
                index += 1
            elif char == "/" and following == "*":
                state = "block_comment"
                index += 1
            elif char == '"':
                state = "string"
            elif char == "'":
                state = "character"
            elif char == "{":
                depth += 1
            elif char == "}":
                depth -= 1
                if depth == 0:
                    return source[opening + 1:index]
        index += 1

    raise SystemExit("ERREUR — accolades non équilibrées pour : " + signature_pattern)


def extract_call_arguments(source: str, method_name: str) -> list[str]:
    """Extrait les arguments d'un appel, sans confondre les virgules imbriquées.

    Les expressions d'arguments peuvent contenir des appels de méthode, des
    tableaux, des blocs ou des littéraux. Le découpage ne s'effectue donc que
    sur les virgules de premier niveau.
    """
    match = re.search(r"\b" + re.escape(method_name) + r"\s*\(", source)
    if match is None:
        return []
    opening = source.find("(", match.start())
    depth = 1
    index = opening + 1
    state = "code"
    content_start = index
    content_end = -1
    while index < len(source):
        char = source[index]
        following = source[index + 1] if index + 1 < len(source) else ""
        if state == "line_comment":
            if char == "\n":
                state = "code"
        elif state == "block_comment":
            if char == "*" and following == "/":
                state = "code"
                index += 1
        elif state == "string":
            if char == "\\":
                index += 1
            elif char == '"':
                state = "code"
        elif state == "character":
            if char == "\\":
                index += 1
            elif char == "'":
                state = "code"
        else:
            if char == "/" and following == "/":
                state = "line_comment"
                index += 1
            elif char == "/" and following == "*":
                state = "block_comment"
                index += 1
            elif char == '"':
                state = "string"
            elif char == "'":
                state = "character"
            elif char == "(":
                depth += 1
            elif char == ")":
                depth -= 1
                if depth == 0:
                    content_end = index
                    break
        index += 1
    if content_end < 0:
        raise SystemExit("ERREUR — appel non terminé : " + method_name)

    arguments_text = source[content_start:content_end]
    arguments: list[str] = []
    start = 0
    paren_depth = bracket_depth = brace_depth = 0
    index = 0
    state = "code"
    while index < len(arguments_text):
        char = arguments_text[index]
        following = arguments_text[index + 1] if index + 1 < len(arguments_text) else ""
        if state == "line_comment":
            if char == "\n":
                state = "code"
        elif state == "block_comment":
            if char == "*" and following == "/":
                state = "code"
                index += 1
        elif state == "string":
            if char == "\\":
                index += 1
            elif char == '"':
                state = "code"
        elif state == "character":
            if char == "\\":
                index += 1
            elif char == "'":
                state = "code"
        else:
            if char == "/" and following == "/":
                state = "line_comment"
                index += 1
            elif char == "/" and following == "*":
                state = "block_comment"
                index += 1
            elif char == '"':
                state = "string"
            elif char == "'":
                state = "character"
            elif char == "(":
                paren_depth += 1
            elif char == ")":
                paren_depth -= 1
            elif char == "[":
                bracket_depth += 1
            elif char == "]":
                bracket_depth -= 1
            elif char == "{":
                brace_depth += 1
            elif char == "}":
                brace_depth -= 1
            elif char == "," and paren_depth == bracket_depth == brace_depth == 0:
                arguments.append(arguments_text[start:index].strip())
                start = index + 1
        index += 1
    final_argument = arguments_text[start:].strip()
    if final_argument:
        arguments.append(final_argument)
    return arguments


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
            and "boolean replaceAltitude" in state
            and "candidateUsable ? altitudeCandidate : current.altitude" in state
            and "GnssAltitudePolicy.isValidAltitudeValue(altitudeCandidate)" in state,
            "publication synchronisée, validation du candidat et conservation atomique de la dernière altitude fiable")
    require("public synchronized void markFixUnavailable(boolean clearMotion)" in state,
            "invalidation du fix publiée en un seul snapshot sans effacer les coordonnées")
    require("private synchronized void resetPositionSnapshot()" in state
            and "resetPositionSnapshot();" in state,
            "nouvelle session publie atomiquement un snapshot vide")
    require("boolean validAltitude = GnssAltitudePolicy.isValidAltitudeValue(altitude);" in state
            and "this.hasAltitudeFix = hasAltitudeFix && validAltitude;" in state,
            "le constructeur snapshot refuse les altitudes non finies ou hors bornes")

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
    render_state = extract_method_body(
            activity, r"private\s+void\s+renderState\s*\(\s*\)")
    render_hud = extract_method_body(
            activity, r"private\s+void\s+renderHud\s*\(")
    hud_signature = re.search(
            r"private\s+void\s+renderHud\s*\((.*?)\)\s*\{",
            activity, re.DOTALL)
    hud_arguments = extract_call_arguments(render_state, "renderHud")
    require("TrackingState.PositionSnapshot position = state.snapshotPosition();" in render_state
            and render_state.count("state.snapshotPosition()") == 1
            and hud_signature is not None
            and re.search(r"TrackingState\.PositionSnapshot\s+position", hud_signature.group(1))
            is not None
            and re.search(r"boolean\s+signalOk\s*,\s*long\s+renderElapsedMs",
                          hud_signature.group(1)) is not None
            and hud_arguments[:5] == ["position", "receiverDop", "satellites",
                                     "signalOk", "renderElapsedMs"]
            and "position.hasAltitudeFix" in render_hud
            and all(token in render_state for token in (
                "position.latitude", "position.longitude", "position.accuracy",
                "position.speedMps", "position.bearingDeg")),
            "le bandeau et les données détaillées utilisent le même snapshot de rendu")
    require("renderDatumAndAstro(position)" in render_state,
            "datum et calculs astronomiques utilisent le snapshot du rendu courant")

    require("Verify atomic GNSS position snapshot contract" in workflow
            and "tools/verify_tracking_position_snapshot.py" in workflow,
            "le contrôle statique du snapshot est exécuté par GitHub Actions")
    print("OK : contrat statique LOT 8C-R4.1 vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
