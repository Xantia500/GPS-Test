#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Verify WCAG 2.2 AA contrast for semantic text tokens in light and dark themes."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
DAY = ROOT / "app/src/main/res/values/colors.xml"
NIGHT = ROOT / "app/src/main/res/values-night/colors.xml"
RES = ROOT / "app/src/main/res"

TOKENS = ("gps_text_warning", "gps_text_error", "gps_text_success")
SURFACES = ("gps_bg", "gps_card")
MIN_RATIO = 4.5


def parse_colors(path: Path) -> dict[str, str]:
    root = ET.parse(path).getroot()
    return {node.attrib["name"]: (node.text or "").strip()
            for node in root.findall("color") if "name" in node.attrib}


def rgb(value: str) -> tuple[float, float, float]:
    text = value.lstrip("#")
    if len(text) == 8:
        text = text[2:]
    if len(text) != 6 or not re.fullmatch(r"[0-9A-Fa-f]{6}", text):
        raise ValueError(f"couleur non opaque ou invalide : {value}")
    channels = [int(text[i:i + 2], 16) / 255.0 for i in (0, 2, 4)]
    return tuple(c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
                 for c in channels)


def luminance(value: str) -> float:
    r, g, b = rgb(value)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def contrast(foreground: str, background: str) -> float:
    first, second = sorted((luminance(foreground), luminance(background)), reverse=True)
    return (first + 0.05) / (second + 0.05)


def require(condition: bool, label: str) -> None:
    if not condition:
        raise SystemExit("ERREUR — " + label)
    print("OK — " + label)


def main() -> int:
    palettes = {"clair": parse_colors(DAY), "sombre": parse_colors(NIGHT)}
    require(set(palettes["clair"]) == set(palettes["sombre"]),
            "les palettes claire et sombre déclarent les mêmes noms de couleurs")
    for theme, colors in palettes.items():
        for token in TOKENS:
            require(token in colors, f"jeton texte {token} défini en mode {theme}")
            for surface in SURFACES:
                require(surface in colors, f"surface {surface} définie en mode {theme}")
                ratio = contrast(colors[token], colors[surface])
                require(ratio >= MIN_RATIO,
                        f"{theme} {token} sur {surface} : {ratio:.2f}:1 (minimum 4.50:1)")

    forbidden = re.compile(r'android:textColor\s*=\s*"@color/gps_(?:warn|amber|red|danger|green)"')
    offenders = []
    for path in RES.rglob("*.xml"):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if forbidden.search(line):
                offenders.append(f"{path.relative_to(ROOT)}:{number}")
    require(not offenders,
            "aucun accent décoratif de signal n'est directement utilisé comme couleur de texte" \
            + (" : " + ", ".join(offenders) if offenders else ""))

    fix = (ROOT / "app/src/main/java/com/example/gpstest/FixStatePresentation.java").read_text(encoding="utf-8")
    require(all(f"R.color.{token}" in fix for token in TOKENS),
            "le bandeau du fix utilise les jetons sémantiques texte success/warning/error")
    print("OK : palette de texte conforme au seuil WCAG AA vérifiée.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
