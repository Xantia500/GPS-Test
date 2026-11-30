#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique du snapshot atomique DOP récepteur / dimension GSA."""
from pathlib import Path
import re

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


def extract_method_body(source: str, signature_pattern: str) -> str:
    """Extrait le corps Java sans compter les accolades des commentaires/littéraux."""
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
    """Extrait les arguments d'un appel sans découper les expressions imbriquées."""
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


def parser_self_test() -> bool:
    """Protège le découpage des arguments contre les expressions Java imbriquées."""
    sample = ('renderHud(position, receiverDop, calculate(flag, nested), '
              'new int[]{1, 2}, "texte, avec virgule")')
    expected = [
        "position", "receiverDop", "calculate(flag, nested)",
        "new int[]{1, 2}", '"texte, avec virgule"',
    ]
    return extract_call_arguments(sample, "renderHud") == expected


def main() -> int:
    state = read(STATE)
    service = read(SERVICE)
    activity = read(MAIN)
    workflow = read(WORKFLOW)

    require(parser_self_test(),
            "analyseur Java du vérificateur respecte parenthèses, tableaux et chaînes")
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

    render_state = extract_method_body(
            activity, r"private\s+void\s+renderState\s*\(\s*\)")
    render_hud = extract_method_body(
            activity, r"private\s+void\s+renderHud\s*\(")
    hud_signature = re.search(
            r"private\s+void\s+renderHud\s*\((.*?)\)\s*\{", activity, re.DOTALL)
    hud_arguments = extract_call_arguments(render_state, "renderHud")

    capture = "final TrackingState.ReceiverDopSnapshot receiverDop = state.snapshotReceiverDop();"
    main_render_contract = (
        render_state.count("state.snapshotReceiverDop()") == 1
        and capture in render_state
        and len(re.findall(r"\brenderHud\s*\(", render_state)) == 1
        and len(hud_arguments) >= 5
        and hud_arguments[:5] == ["position", "receiverDop", "satellites",
                                  "signalOk", "renderElapsedMs"]
        and hud_signature is not None
        and re.search(r"TrackingState\.ReceiverDopSnapshot\s+receiverDop",
                      hud_signature.group(1)) is not None
        and "receiverDop.freshFixType(" in render_hud
        and all(f"receiverDop.{method}(" in render_state
                for method in ("freshFixType", "freshHdop", "freshVdop", "freshPdop"))
    )
    require(main_render_contract,
            "bandeau et écran utilisent le même snapshot GSA du rendu")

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
