#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrôles statiques reproductibles du projet Android GPS-Test.

Ce script ne remplace ni AAPT2/Gradle, ni Android Lint, ni un test appareil.
Il vérifie les invariants du manifeste, des ressources, du SDK et des versions.
"""
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app"
MAIN = APP / "src/main"
JAVA = MAIN / "java/com/example/gpstest"
RES = MAIN / "res"
ANDROID = "{http://schemas.android.com/apk/res/android}"
errors = []
notes = []


def require(condition, message):
    if not condition:
        errors.append(message)


def local_name(tag):
    return tag.rsplit("}", 1)[-1]


def validate_aapt_string_text(text):
    """Return AAPT2-compatible string escape errors for one resource value.

    AAPT2 treats unescaped apostrophes outside double-quoted spans as errors.
    Its Gradle-facing diagnostic can be misleading; validate the source before
    resource merging. Unicode escapes must contain exactly four hex digits.
    """
    errors_found = []
    in_double_quotes = False
    i = 0
    while i < len(text):
        ch = text[i]
        if ch == "\\":
            if i + 1 >= len(text):
                errors_found.append("barre oblique inverse finale")
                i += 1
                continue
            escaped = text[i + 1]
            if escaped == "u":
                digits = text[i + 2:i + 6]
                if len(digits) != 4 or not all(c in "0123456789abcdefABCDEF" for c in digits):
                    errors_found.append("séquence Unicode \\u invalide (quatre chiffres hexadécimaux attendus)")
                    i += 2
                    continue
                codepoint = int(digits, 16)
                if 0xD800 <= codepoint <= 0xDFFF:
                    errors_found.append("échappement Unicode isolé dans la plage surrogate")
                i += 6
                continue
            # AAPT2 consumes the next character for normal escapes, including \'.
            i += 2
            continue
        if ch == '"':
            in_double_quotes = not in_double_quotes
        elif ch == "'" and not in_double_quotes:
            errors_found.append("apostrophe non échappée (utiliser \\')")
        i += 1
    return errors_found


def _java_advance_state(source, index, state):
    """Advance over one Java character while ignoring comments and literals."""
    char = source[index]
    following = source[index + 1] if index + 1 < len(source) else ""
    if state == "line_comment":
        return ("code" if char == "\n" else state), index
    if state == "block_comment":
        if char == "*" and following == "/":
            return "code", index + 1
        return state, index
    if state == "string":
        if char == "\\":
            return state, index + 1
        if char == '"':
            return "code", index
        return state, index
    if state == "character":
        if char == "\\":
            return state, index + 1
        if char == "'":
            return "code", index
        return state, index
    if char == "/" and following == "/":
        return "line_comment", index + 1
    if char == "/" and following == "*":
        return "block_comment", index + 1
    if char == '"':
        return "string", index
    if char == "'":
        return "character", index
    return "code", index


def _matching_java_paren(source, opening):
    """Return the matching ')' while ignoring Java comments and literals."""
    if opening >= len(source) or source[opening] != "(":
        return -1
    depth = 1
    state = "code"
    index = opening + 1
    while index < len(source):
        char = source[index]
        following = source[index + 1] if index + 1 < len(source) else ""
        if state != "code":
            state, extra = _java_advance_state(source, index, state)
            index += 1 + (extra - index)
            continue
        state, extra = _java_advance_state(source, index, state)
        if state != "code":
            index += 1 + (extra - index)
            continue
        if char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return index
        index += 1
    return -1


def _iter_textview_set_text_arguments(source):
    """Yield the argument text of Java setText(...) calls, ignoring comments."""
    index = 0
    state = "code"
    while index < len(source):
        char = source[index]
        following = source[index + 1] if index + 1 < len(source) else ""
        if state != "code":
            state, extra = _java_advance_state(source, index, state)
            index += 1 + (extra - index)
            continue
        state, extra = _java_advance_state(source, index, state)
        if state != "code":
            index += 1 + (extra - index)
            continue
        if source.startswith("setText", index):
            before_ok = index == 0 or not (source[index - 1].isalnum() or source[index - 1] in "_$)")
            after_name = index + len("setText")
            after_ok = after_name == len(source) or not (source[after_name].isalnum() or source[after_name] in "_$")
            if before_ok and after_ok:
                opening = after_name
                while opening < len(source) and source[opening].isspace():
                    opening += 1
                if opening < len(source) and source[opening] == "(":
                    closing = _matching_java_paren(source, opening)
                    if closing >= 0:
                        yield source[opening + 1:closing]
                        index = closing + 1
                        continue
        index += 1


def _first_java_argument(arguments_text):
    """Split the first argument on a comma outside nested Java delimiters."""
    paren = bracket = brace = 0
    state = "code"
    index = 0
    while index < len(arguments_text):
        char = arguments_text[index]
        following = arguments_text[index + 1] if index + 1 < len(arguments_text) else ""
        if state != "code":
            state, extra = _java_advance_state(arguments_text, index, state)
            index += 1 + (extra - index)
            continue
        state, extra = _java_advance_state(arguments_text, index, state)
        if state != "code":
            index += 1 + (extra - index)
            continue
        if char == "(":
            paren += 1
        elif char == ")":
            paren -= 1
        elif char == "[":
            bracket += 1
        elif char == "]":
            bracket -= 1
        elif char == "{":
            brace += 1
        elif char == "}":
            brace -= 1
        elif char == "," and paren == bracket == brace == 0:
            return arguments_text[:index].strip()
        index += 1
    return arguments_text.strip()


def _strip_java_outer_parentheses(expression):
    """Remove balanced parentheses that wrap an entire Java expression."""
    result = expression.strip()
    while result.startswith("("):
        closing = _matching_java_paren(result, 0)
        if closing != len(result) - 1:
            break
        result = result[1:-1].strip()
    return result


def _split_top_level_ternary(expression):
    """Return the two arms of the outermost ?:, or None when absent."""
    paren = bracket = brace = 0
    question = -1
    nested_questions = 0
    state = "code"
    index = 0
    while index < len(expression):
        char = expression[index]
        following = expression[index + 1] if index + 1 < len(expression) else ""
        if state != "code":
            state, extra = _java_advance_state(expression, index, state)
            index += 1 + (extra - index)
            continue
        state, extra = _java_advance_state(expression, index, state)
        if state != "code":
            index += 1 + (extra - index)
            continue
        if char == "(":
            paren += 1
        elif char == ")":
            paren -= 1
        elif char == "[":
            bracket += 1
        elif char == "]":
            bracket -= 1
        elif char == "{":
            brace += 1
        elif char == "}":
            brace -= 1
        elif paren == bracket == brace == 0 and char == "?":
            if question < 0:
                question = index
            nested_questions += 1
        elif paren == bracket == brace == 0 and char == ":" and nested_questions:
            nested_questions -= 1
            if nested_questions == 0:
                return expression[:question].strip(), expression[question + 1:index].strip(), expression[index + 1:].strip()
        index += 1
    return None


def _is_direct_string_resource(expression):
    value = _strip_java_outer_parentheses(expression)
    return bool(re.fullmatch(r"R\s*\.\s*string\s*\.\s*[A-Za-z_][A-Za-z0-9_]*", value))


def _is_string_resource_id_expression(expression):
    """Recognize a raw R.string id or a nested ternary made only of such ids."""
    value = _strip_java_outer_parentheses(expression)
    if _is_direct_string_resource(value):
        return True
    nested = _split_top_level_ternary(value)
    return bool(nested and _is_string_resource_id_expression(nested[1])
                and _is_string_resource_id_expression(nested[2]))


def mixed_set_text_resource_ternaries(source):
    """Find setText ternaries mixing an int R.string id and a CharSequence.

    TextView.setText(int) and setText(CharSequence) are both valid overloads,
    but Java cannot type a ternary whose one arm is a raw resource id and whose
    other arm is a String. Convert the resource arm with getString(), or use
    resource ids in both arms.
    """
    problems = []
    for arguments in _iter_textview_set_text_arguments(source):
        first = _first_java_argument(arguments)
        ternary = _split_top_level_ternary(_strip_java_outer_parentheses(first))
        if ternary is None:
            continue
        _, when_true, when_false = ternary
        true_is_id = _is_string_resource_id_expression(when_true)
        false_is_id = _is_string_resource_id_expression(when_false)
        if true_is_id != false_is_id:
            problems.append((when_true, when_false))
    return problems


# Vérifications unitaires du scanner AAPT2 : les ressources invalides doivent
# échouer avant d'atteindre la compilation Android, et les formes valides passer.
for sample, expected_error, label in (
        (r"L'état", True, "apostrophe brute"),
        (r"L\'état", False, "apostrophe échappée"),
        ("\"l'état\"", False, "apostrophe dans une plage entre guillemets"),
        (r"\u2014", False, "échappement Unicode valide"),
        (r"\u20ZZ", True, "échappement Unicode non hexadécimal"),
        (r"\u12", True, "échappement Unicode tronqué"),
        (r"\\u20ZZ", False, "antislash littéral suivi de u")):
    require(bool(validate_aapt_string_text(sample)) == expected_error,
            f"Auto-test du validateur AAPT2 incorrect : {label}")

# Vérifier aussi les surcharges TextView.setText(int) / setText(CharSequence).
# Une ternaire ne doit pas mélanger un identifiant R.string brut et une String.
for sample, expected_problem, label in (
        ("view.setText(empty ? R.string.none : buildSummary());", True, "ressource int contre String"),
        ("view.setText(empty ? R.string.none : R.string.other);", False, "deux identifiants de ressource"),
        ("view.setText(empty ? getString(R.string.none) : buildSummary());", False, "deux branches CharSequence"),
        ("view.setText(empty ? (R.string.none) : (R.string.other));", False, "ressources entourées de parenthèses"),
        ("view.setText(empty ? R.string.none : (other ? R.string.a : R.string.b));", False, "branche ressource imbriquée"),
        ("view.setText(empty ? R.string.none : (other ? \"a\" : \"b\"));", True, "branche textuelle imbriquée"),
        ("// view.setText(empty ? R.string.none : buildSummary());\nview.setText(\"ok\");", False, "appel présent seulement dans un commentaire")):
    require(bool(mixed_set_text_resource_ternaries(sample)) == expected_problem,
            f"Auto-test des types setText incorrect : {label}")

# 1) XML bien formés.
xml_files = sorted(p for p in MAIN.rglob("*.xml") if p.is_file())
xml_trees = {}
for path in xml_files:
    try:
        xml_trees[path] = ET.parse(path).getroot()
    except ET.ParseError as exc:
        errors.append(f"XML invalide : {path.relative_to(ROOT)} : {exc}")

# 2) Inventaire des ressources Android.
resources = {}
ids = set()
for path, root in xml_trees.items():
    rel = path.relative_to(RES) if path.is_relative_to(RES) else None
    if rel:
        folder = rel.parts[0].split("-", 1)[0]
        name = path.stem
        if folder in {"layout", "drawable", "mipmap", "xml", "menu", "anim", "animator", "color", "font", "raw"}:
            resources.setdefault(folder, set()).add(name)
    for node in root.iter():
        for key, value in node.attrib.items():
            if key == ANDROID + "id" and value.startswith("@+id/"):
                ids.add(value.split("/", 1)[1])
            for m in re.finditer(r"@\+id/([A-Za-z0-9_]+)", value):
                ids.add(m.group(1))
        if node.text:
            for m in re.finditer(r"@\+id/([A-Za-z0-9_]+)", node.text):
                ids.add(m.group(1))

values = {"string": set(), "color": set(), "style": set(), "dimen": set(),
          "integer": set(), "bool": set(), "array": set(), "plurals": set(), "attr": set()}
for path, root in xml_trees.items():
    if not path.is_relative_to(RES) or not path.parent.name.startswith("values"):
        continue
    for node in root:
        name = node.attrib.get("name")
        typ = local_name(node.tag)
        if name and typ in values:
            values[typ].add(name)
resources.update(values)
resources["id"] = ids

# Binary mipmaps/drawables.
for folder in RES.glob("mipmap-*/*"):
    if folder.is_file():
        resources.setdefault("mipmap", set()).add(folder.stem)
for folder in RES.glob("drawable-*/*"):
    if folder.is_file():
        resources.setdefault("drawable", set()).add(folder.stem)

# 3) Contrôle des références de ressources dans XML.
resource_ref_pattern = re.compile(r"(?<![A-Za-z0-9_])@(?!android:|\*android:)(?:\+)?([a-zA-Z_][\w]*)/([A-Za-z0-9_.]+)")
for path in xml_files:
    try:
        text = path.read_text(encoding="utf-8")
    except OSError:
        continue
    for typ, name in resource_ref_pattern.findall(text):
        if typ in resources and name not in resources[typ]:
            errors.append(f"Référence XML sans ressource @{typ}/{name} dans {path.relative_to(ROOT)}")

# 3b) Échappement des textes Android : détecter avant AAPT2 les apostrophes
# non échappées et les séquences \uXXXX mal formées dans les ressources values.
for path, root in xml_trees.items():
    if not path.is_relative_to(RES) or not path.parent.name.startswith("values"):
        continue
    for node in root.iter():
        if local_name(node.tag) not in {"string", "item"}:
            continue
        value = "".join(node.itertext())
        if not value:
            continue
        resource_name = node.attrib.get("name", "<sans nom>")
        for issue in validate_aapt_string_text(value):
            errors.append(
                f"Texte Android invalide dans {path.relative_to(ROOT)} "
                f"(ressource {resource_name}) : {issue}"
            )

# 4) Contrôle des références R.* dans le Java.
java_files = sorted(JAVA.glob("*.java"))
r_ref_pattern = re.compile(r"(?<![A-Za-z0-9_.])R\.(id|layout|string|drawable|mipmap|color|style|xml|menu|anim|animator|dimen|integer|bool|array|plurals)\.([A-Za-z0-9_]+)")
for path in java_files:
    text = path.read_text(encoding="utf-8", errors="replace")
    for typ, name in r_ref_pattern.findall(text):
        if name not in resources.get(typ, set()) and not (typ == "style" and name.replace("_", ".") in resources.get(typ, set())):
            errors.append(f"Référence Java sans ressource R.{typ}.{name} dans {path.relative_to(ROOT)}")
    for true_arm, false_arm in mixed_set_text_resource_ternaries(text):
        errors.append(
            f"Ternaire setText mélange un identifiant R.string (int) et un texte (CharSequence) "
            f"dans {path.relative_to(ROOT)} : {true_arm} : {false_arm} ; convertir la ressource avec getString()"
        )

# 5) Manifest : composants, permissions et foreground service.
manifest_path = MAIN / "AndroidManifest.xml"
manifest = xml_trees.get(manifest_path)
require(manifest is not None, "AndroidManifest.xml absent ou illisible")
if manifest is not None:
    permission_names = {n.attrib.get(ANDROID + "name", "") for n in manifest.findall("uses-permission")}
    for perm in ("android.permission.ACCESS_FINE_LOCATION",
                 "android.permission.FOREGROUND_SERVICE",
                 "android.permission.FOREGROUND_SERVICE_LOCATION",
                 "android.permission.POST_NOTIFICATIONS",
                 "android.permission.INTERNET"):
        require(perm in permission_names, f"Permission manifeste manquante : {perm}")
    app_node = manifest.find("application")
    require(app_node is not None, "Balise application absente")
    if app_node is not None:
        for tag in ("activity", "service", "receiver", "provider"):
            for node in app_node.findall(tag):
                raw = node.attrib.get(ANDROID + "name", "")
                if raw.startswith("."):
                    cls = raw[1:]
                elif raw and "." not in raw:
                    cls = raw
                else:
                    continue
                source = JAVA / (cls.split(".")[-1] + ".java")
                if tag in ("activity", "service", "receiver", "provider"):
                    require(source.exists(), f"Composant manifeste sans source Java : {raw}")
        service = app_node.find("service")
        require(service is not None, "Service de suivi absent du manifeste")
        if service is not None:
            require(service.attrib.get(ANDROID + "foregroundServiceType") == "location",
                    "TrackingService doit déclarer foregroundServiceType=location")
            require(service.attrib.get(ANDROID + "exported") == "false",
                    "TrackingService doit rester non exporté")

# 6) Build configuration / compatibility.
root_build = (ROOT / "build.gradle").read_text(encoding="utf-8")
app_build = (APP / "build.gradle").read_text(encoding="utf-8")
require("com.android.application' version '9.5.2'" in root_build,
        "AGP attendu 9.5.2 (mettre à jour explicitement ce contrôle lors d'une future migration)")
require(bool(re.search(r"compileSdk\s+37\b", app_build)), "compileSdk doit être 37")
require(bool(re.search(r"compileSdkMinor\s+2\b", app_build)), "compileSdkMinor doit être 2 (plateforme Android 37.2)")
require(bool(re.search(r"minSdk\s+24\b", app_build)), "minSdk doit être 24")
require(bool(re.search(r"targetSdk\s+36\b", app_build)), "targetSdk doit être 36")
require("JavaVersion.VERSION_17" in app_build, "La compatibilité du bytecode Java 17 doit être déclarée")
require("androidx.appcompat:appcompat:1.8.0" in app_build,
        "AppCompat stable 1.8.0 attendu")
require("androidx.core:core:1.19.1" in app_build,
        "AndroidX Core stable 1.19.1 attendu")
require("com.google.android.material:material:1.14.0" in app_build,
        "Material Components stable 1.14.0 attendu")
require("androidx.work:work-runtime:2.12.0" in app_build,
        "WorkManager 2.12.0 attendu : sa minSdk 24 correspond au projet")
require("org.mapsforge:mapsforge-map-android:0.25.0" in app_build,
        "Dépendance Mapsforge Android épinglée non trouvée")
gitattributes = (ROOT / ".gitattributes").read_text(encoding="utf-8")
require("* text=auto eol=lf" in gitattributes,
        "Les fins de ligne LF doivent être stabilisées par .gitattributes")
editorconfig = (ROOT / ".editorconfig").read_text(encoding="utf-8")
require("end_of_line = lf" in editorconfig,
        "EditorConfig doit imposer LF aux éditeurs compatibles")
workflow = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
require("gradle-version: '9.9.2'" in workflow,
        "La CI doit installer Gradle 9.9.2")
require('"platforms;android-37.2"' in workflow,
        "La CI doit installer Android SDK Platform 37.2")
require('"build-tools;36.0.0"' in workflow,
        "La CI doit installer Android Build Tools 36.0.0")
require((ROOT / "tools/run_jvm_tests.py").is_file()
        and "TIMEOUT_SECONDS" in (ROOT / "tools/run_jvm_tests.py").read_text(encoding="utf-8"),
        "Le lanceur JVM isolé avec délai maximal par suite doit être présent")

# 6b) Signatures de plateformes Android réelles : ne pas utiliser des symboles
# confondus avec ceux de Google Play Services ou absents du framework public.
offline_maps = (JAVA / "OfflineMapsActivity.java").read_text(encoding="utf-8")
fix_quality = (JAVA / "FixQuality.java").read_text(encoding="utf-8")
require("ERROR_HTTP_NOT_FOUND" not in offline_maps,
        "DownloadManager ne définit pas ERROR_HTTP_NOT_FOUND ; utiliser ERROR_UNHANDLED_HTTP_CODE")
require("case DownloadManager.ERROR_UNHANDLED_HTTP_CODE" in offline_maps,
        "Les réponses HTTP non prises en charge doivent être expliquées à l'utilisateur")
require(".setMaxUpdateAgeMillis(" not in (JAVA / "TrackingService.java").read_text(encoding="utf-8"),
        "android.location.LocationRequest.Builder ne définit pas setMaxUpdateAgeMillis")
require("MAX_FIX_AGE_MS" in fix_quality and "getElapsedRealtimeNanos()" in (JAVA / "TrackingService.java").read_text(encoding="utf-8"),
        "La fraîcheur des positions doit rester contrôlée sur l'horloge monotone")
# Une variable locale modifiée pendant le décodage de GnssMeasurementsEvent ne
# peut pas être capturée directement par ui.post() : figer le texte avant la lambda.
tracking_source = (JAVA / "TrackingService.java").read_text(encoding="utf-8")
require("final String fullTrackingStatus" in tracking_source,
        "Le statut Full tracking doit être figé avant publication UI")
try:
    ui_lambda = tracking_source.split("final String fullTrackingStatus", 1)[1]
    ui_lambda = ui_lambda.split("ui.post(() -> {", 1)[1].split("});", 1)[0]
    require("fullTrackingStatus" in ui_lambda
            and re.search(r"\bfullTracking\b", ui_lambda) is None,
            "La lambda UI ne doit capturer que fullTrackingStatus, pas la variable mutable fullTracking")
except (IndexError, ValueError):
    require(False, "Publication UI du statut Full tracking introuvable")
# Le helper de zoom travaille en pixels entiers. dp() produit un float :
# convertir explicitement évite une erreur Java float -> int dans le renderer Android.
map_renderer = (JAVA / "MapsforgeMapRenderer.java").read_text(encoding="utf-8")
require("selectedTileSize, Math.round(dp(32))" in map_renderer,
        "Le padding du cadrage initial Mapsforge doit convertir dp(float) en int")
require("tileSize, Math.round(dp(48))" in map_renderer,
        "Le padding du cadrage des traces Mapsforge doit convertir dp(float) en int")

# 7) Activités : helper edge-to-edge présent sur tous les écrans déclarés.
if manifest is not None:
    app_node = manifest.find("application")
    if app_node is not None:
        for node in app_node.findall("activity"):
            raw = node.attrib.get(ANDROID + "name", "")
            cls = raw.rsplit(".", 1)[-1]
            source = JAVA / f"{cls}.java"
            if source.exists():
                body = source.read_text(encoding="utf-8", errors="replace")
                require("EdgeToEdge.apply(this)" in body,
                        f"EdgeToEdge.apply(this) absent dans {source.name}")

# 8) Niveau d'API : gardes explicites des appels connus à API récentes.
tracking = (JAVA / "TrackingService.java").read_text(encoding="utf-8")
edge = (JAVA / "EdgeToEdge.java").read_text(encoding="utf-8")
require("if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)" in tracking
        and "new android.location.LocationRequest.Builder(locationIntervalMs)" in tracking,
        "LocationRequest.Builder API 31 doit être gardé par API S")
require(bool(re.search(
            r"if \(Build\.VERSION\.SDK_INT >= Build\.VERSION_CODES\.S\) \{\s*"
            r"// GnssCapabilities\.hasMeasurements\(\) est disponible à partir de l'API 31\."
            r"[\s\S]*?supported = locationManager\.getGnssCapabilities\(\)\.hasMeasurements\(\);",
            tracking)),
        "GnssCapabilities.hasMeasurements API 31 doit être protégé par API S")
require("if (Build.VERSION.SDK_INT >= 34)" in tracking
        and "getGnssSignalTypes()" in tracking,
        "GnssCapabilities.getGnssSignalTypes API 34 doit être gardé")
# Les méthodes de GnssAutomaticGainControl sont API 33. La lecture et surtout
# l'exploitation de ces objets doivent toutes deux rester dans une garde API 33.
require(bool(re.search(
            r"if \(options\.signal && Build\.VERSION\.SDK_INT >= Build\.VERSION_CODES\.TIRAMISU\) \{\s*"
            r"for \(android\.location\.GnssAutomaticGainControl agcInfo : eventAgcs\)",
            tracking)),
        "Les getters GnssAutomaticGainControl doivent être protégés par API 33")
require("if (Build.VERSION.SDK_INT >= 29)" in edge
        and "setStatusBarContrastEnforced" in edge,
        "Window contrast enforcement API 29 doit être gardé")
# LocationListener.onStatusChanged est encore abstraite sur API 24–29.
require("public void onStatusChanged(@NonNull String provider, int status" in tracking
        and "@SuppressWarnings(\"deprecation\")" in tracking,
        "LocationListener.onStatusChanged doit être implémenté pour minSdk 24")
for legacy_callback in ("public void onProviderEnabled(@NonNull String provider)",
                        "public void onProviderDisabled(@NonNull String provider)"):
    require(legacy_callback in tracking,
            f"LocationListener doit implémenter {legacy_callback} pour minSdk 24")
# Les callbacks enregistrés au framework doivent capturer un jeton indépendant
# afin qu'un callback déjà en file ne contamine pas le nouvel abonnement.
for token in ("createRegisteredLocationListener()", "createRegisteredGnssCallback()",
              "createRegisteredNmeaListener()", "locationCallbackGeneration.isCurrent(generation)",
              "statusCallbackGeneration.isCurrent(generation)",
              "nmeaCallbackGeneration.isCurrent(generation)"):
    require(token in tracking, f"Protection de génération des callbacks absente : {token}")
require("registeredLocationListener = callback" in tracking
        and "removeUpdates(registeredLocationListener)" in tracking,
        "Le listener exact enregistré doit être conservé pour le désabonnement")

# 9) Hors ligne : le contrôle spécialisé est exécuté séparément ; ce script veille aussi
# à ce que le build Gradle ne réintroduise pas osmdroid.
require("osmdroid" not in app_build.lower(), "Dépendance osmdroid réintroduite dans Gradle")

# 10) Le projet n'embarque pas encore le Wrapper : pas d'affirmation trompeuse.
wrapper_props = ROOT / "gradle/wrapper/gradle-wrapper.properties"
wrapper_jar = ROOT / "gradle/wrapper/gradle-wrapper.jar"
if not (wrapper_props.exists() and wrapper_jar.exists()):
    notes.append("Gradle Wrapper non encore versionné : le workflow le génère avec Gradle 9.9.2, le vérifie et publie gradle-wrapper-bootstrap pour ajout au dépôt.")

if errors:
    print(f"ÉCHEC — {len(errors)} problème(s), {len(xml_files)} XML analysés, {len(java_files)} Java examinés")
    for item in errors:
        print(" - " + item)
    for note in notes:
        print("NOTE : " + note)
    sys.exit(1)

print(f"OK — {len(xml_files)} XML analysés ; {len(java_files)} sources Java auditées ; échappements de chaînes AAPT2 valides ; ressources R cohérentes ; manifeste/permissions/FGS cohérents ; SDK 37.2/target 36/min 24 ; Edge-to-Edge présent.")
for note in notes:
    print("NOTE : " + note)
