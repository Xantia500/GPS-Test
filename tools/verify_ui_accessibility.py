#!/usr/bin/env python3
"""Static contracts for the adaptive, accessible GPS-Test UI."""
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
PASS = 0
FAIL = 0


def ok(condition: bool, message: str) -> None:
    global PASS, FAIL
    if condition:
        PASS += 1
        print(f"OK — {message}")
    else:
        FAIL += 1
        print(f"ERREUR — {message}")


def dp_value(value: str | None) -> float | None:
    if not value:
        return None
    match = re.fullmatch(r"\s*([0-9]+(?:\.[0-9]+)?)dp\s*", value)
    return float(match.group(1)) if match else None


def id_name(value: str | None) -> str | None:
    if not value:
        return None
    return value.rsplit("/", 1)[-1]


def parse_layout(path: Path) -> ET.Element:
    try:
        return ET.parse(path).getroot()
    except ET.ParseError as error:
        ok(False, f"XML valide : {path.relative_to(ROOT)} ({error})")
        return ET.Element("invalid")


def find_id(root: ET.Element, wanted: str) -> ET.Element | None:
    for element in root.iter():
        if id_name(element.attrib.get(ANDROID + "id")) == wanted:
            return element
    return None


print("=== Cibles tactiles et layouts ===")
layout_dirs = [ROOT / "app/src/main/res/layout"]
layout_dirs.extend(p for p in (ROOT / "app/src/main/res").glob("layout-*" ) if p.is_dir())
interactive = {"Button", "CheckBox", "RadioButton", "Switch", "SwitchCompat",
               "Spinner", "EditText", "ImageButton", "ToggleButton", "MaterialButton"}
for directory in layout_dirs:
    for path in sorted(directory.glob("*.xml")):
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as error:
            ok(False, f"XML valide : {path.relative_to(ROOT)} ({error})")
            continue
        for element in root.iter():
            tag = element.tag.rsplit("}", 1)[-1]
            if tag not in interactive:
                continue
            height = dp_value(element.attrib.get(ANDROID + "layout_height"))
            minimum = dp_value(element.attrib.get(ANDROID + "minHeight"))
            # wrap_content controls must publish a 48dp minimum; fixed controls may use height.
            accepted = (minimum is not None and minimum >= 48) or (height is not None and height >= 48)
            view_id = id_name(element.attrib.get(ANDROID + "id")) or tag
            ok(accepted, f"cible tactile >= 48dp : {path.relative_to(ROOT)} / {view_id}")
            if tag == "ImageButton":
                content_desc = element.attrib.get(ANDROID + "contentDescription", "")
                ok(bool(content_desc.strip()),
                   f"ImageButton décrit pour l'accessibilité : {path.relative_to(ROOT)} / {view_id}")

print("\n=== Écran Expert adaptatif ===")
phone_path = ROOT / "app/src/main/res/layout/activity_expert.xml"
tablet_path = ROOT / "app/src/main/res/layout-sw600dp/activity_expert.xml"
phone = parse_layout(phone_path)
tablet = parse_layout(tablet_path)
required_expert_ids = {
    "tvExpertHeader", "clock7seg", "tvClock7Seg", "cbCsvTime", "cbCsvSignal",
    "cbCsvDoppler", "cbCsvPhase", "cbCsvNmea", "cbFullTracking", "btnLog",
    "btnClear", "btnSave", "btnNmeaClear", "expertDataContainer", "expertDataTabs",
    "btnExpertTabMeasurements", "btnExpertTabNmea", "frameExpertData", "panelMeasurements",
    "panelNmea", "scrollMeasurements", "scrollNmea", "tvMeasurements", "tvNmea"
}
phone_ids = {id_name(e.attrib.get(ANDROID + "id")) for e in phone.iter() if e.attrib.get(ANDROID + "id")}
tablet_ids = {id_name(e.attrib.get(ANDROID + "id")) for e in tablet.iter() if e.attrib.get(ANDROID + "id")}
ok(required_expert_ids.issubset(phone_ids), "tous les identifiants attendus présents dans l'écran Expert téléphone")
ok(required_expert_ids.issubset(tablet_ids), "tous les identifiants attendus présents dans l'écran Expert tablette")
ok(phone_ids == tablet_ids, "même contrat d'identifiants entre les deux variantes Expert")
phone_tabs = find_id(phone, "expertDataTabs")
tablet_tabs = find_id(tablet, "expertDataTabs")
phone_nmea = find_id(phone, "panelNmea")
phone_measurements = find_id(phone, "panelMeasurements")
tablet_frame = find_id(tablet, "frameExpertData")
ok(phone_tabs is not None and phone_tabs.attrib.get(ANDROID + "visibility") != "gone",
   "onglets Mesures/NMEA visibles sur téléphone")
ok(phone_nmea is not None and phone_nmea.attrib.get(ANDROID + "visibility") == "gone",
   "panneau NMEA initialement masqué sur téléphone, accessible par son onglet")
ok(phone_measurements is not None and phone_measurements.attrib.get(ANDROID + "visibility") != "gone",
   "panneau Mesures initialement visible sur téléphone")
ok(tablet_tabs is not None and tablet_tabs.attrib.get(ANDROID + "visibility") == "gone",
   "onglets masqués en double panneau tablette")
ok(tablet_frame is not None and tablet_frame.attrib.get(ANDROID + "orientation") == "horizontal",
   "panneaux Mesures et NMEA juxtaposés sur tablette")
for view_id in ("tvMeasurements", "tvNmea"):
    element = find_id(phone, view_id)
    size = element.attrib.get(ANDROID + "textSize", "") if element is not None else ""
    match = re.fullmatch(r"([0-9]+(?:\.[0-9]+)?)sp", size)
    ok(match is not None and float(match.group(1)) >= 12,
       f"texte technique {view_id} >= 12sp sur téléphone")

print("\n=== Vues Canvas et navigation accessible ===")
java = ROOT / "app/src/main/java/com/example/gpstest"
for filename in ("SkyView.java", "CompassView.java", "SevenSegmentView.java", "MapRegionSelectionView.java"):
    source = (java / filename).read_text(encoding="utf-8")
    ok("setFocusable(true)" in source, f"{filename} focalisable au clavier/lecteur d'écran")
    ok("IMPORTANT_FOR_ACCESSIBILITY_YES" in source, f"{filename} exposée à l'accessibilité")
    ok("setContentDescription(" in source, f"{filename} possède une description dynamique")
map_view = (java / "MapRegionSelectionView.java").read_text(encoding="utf-8")
strings = (ROOT / "app/src/main/res/values/strings.xml").read_text(encoding="utf-8")
ok("region_map_accessibility_summary" in map_view and "liste accessible" in strings,
   "la carte régionale annonce une alternative textuelle sous forme de liste")
compass = (java / "CompassView.java").read_text(encoding="utf-8")
ok("setContentDescription(c.getString(R.string.compass_waiting))" in compass,
   "la boussole possède un état accessible avant la première mesure")
ok("scaledDensity" in compass and "sp(float" in compass,
   "les textes de la boussole tiennent compte de l'échelle de police système")

print("\n=== Contrat du thème et des activités ===")
manager = (java / "ThemeManager.java").read_text(encoding="utf-8")
ok("AppCompatDelegate.setDefaultNightMode(wanted)" in manager and "updateConfiguration(" not in manager,
   "thème appliqué via AppCompatDelegate, sans updateConfiguration dépréciée")
for filename in ("MainActivity.java", "ExpertActivity.java", "SettingsActivity.java",
                 "RecoveryManagementActivity.java", "MapActivity.java", "OfflineMapsActivity.java"):
    source = (java / filename).read_text(encoding="utf-8")
    ok(re.search(r"class\s+\w+\s+extends\s+AppCompatActivity", source) is not None,
       f"{filename} participe au contrat AppCompat DayNight")

print("\n=== Boutons dynamiques ===")
offline = (java / "OfflineMapsActivity.java").read_text(encoding="utf-8")
recovery = (java / "RecoveryManagementActivity.java").read_text(encoding="utf-8")
ok("button.setMinHeight(touchTarget)" in offline and "48f * getResources().getDisplayMetrics().density" in offline,
   "boutons dynamiques du catalogue mesurés en 48dp")
ok("verifyButton.setMinHeight(dp(48))" in recovery,
   "bouton de vérification des copies récupérées mesuré en 48dp")

if FAIL:
    print(f"\nÉCHEC — {FAIL} contrôles, {PASS} réussis")
    sys.exit(1)
print(f"\nOK — {PASS} contrôles réussis, aucun échec")
