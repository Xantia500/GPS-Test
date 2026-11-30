#!/usr/bin/env python3
"""Ensure that GPS-Test never backs up private GNSS tracks or device-bound SAF state."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
EXPECTED_DOMAINS = {
    "root", "file", "database", "sharedpref", "external",
    "device_root", "device_file", "device_database", "device_sharedpref",
}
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


def parse(path: Path):
    try:
        return ET.parse(path).getroot()
    except (OSError, ET.ParseError) as error:
        ok(False, f"fichier XML lisible : {path.relative_to(ROOT)} ({error})")
        return ET.Element("invalid")


manifest = parse(ROOT / "app/src/main/AndroidManifest.xml")
app = next((node for node in manifest if node.tag.endswith("application")), None)
ok(app is not None, "élément application présent")
if app is not None:
    ok(app.attrib.get(ANDROID + "allowBackup") == "false", "allowBackup explicitement désactivé")
    ok(app.attrib.get(ANDROID + "fullBackupContent") == "@xml/backup_rules",
       "règles historiques Android <= 30 référencées")
    ok(app.attrib.get(ANDROID + "dataExtractionRules") == "@xml/data_extraction_rules",
       "règles Android >= 31 référencées")

legacy = parse(ROOT / "app/src/main/res/xml/backup_rules.xml")
ok(legacy.tag == "full-backup-content", "racine full-backup-content valide")
legacy_includes = [e for e in legacy.iter() if e.tag.endswith("include")]
legacy_excludes = [e for e in legacy.iter() if e.tag.endswith("exclude")]
ok(not legacy_includes, "aucune inclusion explicite des données privées")
legacy_seen = {e.attrib.get("domain") for e in legacy_excludes if e.attrib.get("path") == "."}
ok(EXPECTED_DOMAINS.issubset(legacy_seen), "tous les domaines historiques sont exclus intégralement")

modern = parse(ROOT / "app/src/main/res/xml/data_extraction_rules.xml")
ok(modern.tag == "data-extraction-rules", "racine data-extraction-rules valide")
for mode in ("cloud-backup", "device-transfer", "cross-platform-transfer"):
    section = next((e for e in modern if e.tag.endswith(mode)), None)
    ok(section is not None, f"mode {mode} explicitement déclaré")
    if section is None:
        continue
    includes = [e for e in section.iter() if e.tag.endswith("include")]
    excludes = [e for e in section.iter() if e.tag.endswith("exclude")]
    seen = {e.attrib.get("domain") for e in excludes if e.attrib.get("path") == "."}
    ok(not includes, f"aucune inclusion dans {mode}")
    ok(EXPECTED_DOMAINS.issubset(seen), f"tous les domaines sont exclus dans {mode}")

cross = next((e for e in modern if e.tag.endswith("cross-platform-transfer")), None)
params = None if cross is None else next(
    (e for e in cross if e.tag.endswith("platform-specific-params")), None)
ok(cross is not None and cross.attrib.get("platform") == "ios",
   "transfert inter-plateforme explicitement associé à iOS")
ok(params is not None
   and params.attrib.get("bundleId") == "com.example.gpstest.no.ios.companion"
   and params.attrib.get("teamId") == "0000000000"
   and params.attrib.get("contentVersion") == "disabled",
   "identité sentinelle documentée : aucun compagnon iOS réel n'est associé")

if FAIL:
    print(f"\nÉCHEC — {FAIL} contrôles, {PASS} réussis")
    sys.exit(1)
print(f"\nOK — {PASS} contrôles réussis, politique de non-sauvegarde explicitement déclarée")
