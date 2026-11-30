#!/usr/bin/env python3
"""Static guard for off-thread, bounded and reusable Mapsforge region geometry."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
VIEW = (ROOT / "app/src/main/java/com/example/gpstest/MapRegionSelectionView.java").read_text(encoding="utf-8")
ACTIVITY = (ROOT / "app/src/main/java/com/example/gpstest/OfflineMapsActivity.java").read_text(encoding="utf-8")
LAYOUT = (ROOT / "app/src/main/res/layout/activity_offline_maps.xml").read_text(encoding="utf-8")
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


def body_after(source: str, signature: str) -> str:
    start = source.find(signature)
    if start < 0:
        return ""
    brace = source.find("{", start)
    if brace < 0:
        return ""
    depth = 0
    in_string = False
    in_char = False
    escape = False
    line_comment = False
    block_comment = False
    i = brace
    while i < len(source):
        c = source[i]
        n = source[i + 1] if i + 1 < len(source) else ""
        if line_comment:
            if c == "\n": line_comment = False
        elif block_comment:
            if c == "*" and n == "/": block_comment = False; i += 1
        elif in_string or in_char:
            if escape: escape = False
            elif c == "\\": escape = True
            elif in_string and c == '"': in_string = False
            elif in_char and c == "'": in_char = False
        elif c == "/" and n == "/": line_comment = True; i += 1
        elif c == "/" and n == "*": block_comment = True; i += 1
        elif c == '"': in_string = True
        elif c == "'": in_char = True
        elif c == "{": depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0: return source[brace + 1:i]
        i += 1
    return ""


cache_decl = re.search(
    r"IdentityHashMap\s*<\s*MapsforgePolyParser\.Polygon\s*,\s*Path\s*>\s+geometryCache",
    VIEW,
)
ok(cache_decl is not None, "cache de Path indexé par identité du polygone")

prepared = body_after(VIEW, "public static PreparedGeometry prepareGeometry(List<RegionItem> items,\n            BooleanSupplier cancelled)")
ok(
    "MapRegionProjection.fromPolygons(source)" in prepared
    and "buildWorldPath(polygon, preparedBounds, cancellation)" in prepared,
    "les limites Mercator et tous les Path sont préparés hors vue, sur le worker appelant",
)
ok(
    "IdentityHashMap<MapsforgePolyParser.Polygon, Path> preparedPaths" in prepared
    and "new PreparedGeometry(preparedBounds, preparedPaths, seen)" in prepared,
    "le paquet préparé conserve les géométries par identité et publie un objet dédié",
)
ok(
    "BooleanSupplier cancelled" in VIEW
    and "token::get" in ACTIVITY
    and "preparedGeometry == null" in ACTIVITY
    and "(i & 1023) == 0 && cancelled.getAsBoolean()" in VIEW,
    "la construction des chemins est annulable par blocs et le résultat annulé n'est jamais publié",
)

matches = body_after(VIEW, "private boolean matches(List<RegionItem> items)")
ok(
    "polygons.containsKey(item.polygon)" in matches
    and "IdentityHashMap<MapsforgePolyParser.Polygon, Boolean> observed" in matches
    and "observed.put(item.polygon, Boolean.TRUE)" in matches
    and "observed.size() == polygons.size()" in matches,
    "le paquet préparé compare les ensembles d'identités uniques, y compris les références partagées",
)

geometry = body_after(VIEW, "private Path geometryFor(")
ok(
    "geometryCache.get(polygon)" in geometry and "geometryCache.put(polygon, built)" in geometry,
    "geometryFor réutilise le Path et ne le construit qu'en repli/cache miss",
)
on_draw = body_after(VIEW, "protected void onDraw(")
ok(
    "geometryFor(region.polygon)" in on_draw and "buildWorldPath(" not in on_draw,
    "onDraw ne reconstruit pas les chemins monde à chaque image",
)

builder = body_after(VIEW, "private static Path buildWorldPath(")
ok(
    "new Path()" in builder and "MapsforgePolygonSampler.stride(size)" in builder,
    "le constructeur de Path conserve l'échantillonnage de sommets existant",
)
ok(
    "double[]" not in builder,
    "aucun tableau de projection double[] n'est alloué par sommet dans le constructeur de Path",
)

set_regions = body_after(VIEW, "public void setRegions(List<RegionItem> items, PreparedGeometry prepared)")
ok(
    "geometryCache.clear()" in set_regions
    and "prepared.matches(regions)" in set_regions
    and "bounds = prepared.bounds" in set_regions
    and "geometryCache.putAll(prepared.paths)" in set_regions
    and "recomputeBounds()" in set_regions,
    "setRegions adopte le paquet préparé après validation exacte, sinon utilise le repli conservateur",
)
preserve = body_after(VIEW, "public void setRegionsPreservingView(")
ok(
    "geometryCache.clear()" not in preserve and "recomputeBounds()" not in preserve,
    "les filtres conservent caméra, limites et cache géométrique du même dossier",
)
ok(
    "canvas.scale((float) scale, (float) -scale)" in on_draw
    and "desiredStroke / scale" in on_draw,
    "pan/zoom appliqués par matrice et épaisseur du contour conservée à l'écran",
)

load_boundaries = body_after(ACTIVITY, "private void loadBoundariesForCurrentDirectory()")
prepare_positions = [m.start() for m in re.finditer(r"MapRegionSelectionView\.prepareGeometry\(loaded,\s*token::get\)", load_boundaries)]
ui_positions = [m.start() for m in re.finditer(r"ui\.post\(\(\)\s*->", load_boundaries)]
ok(
    "boundaryWorker.execute(() ->" in load_boundaries
    and len(prepare_positions) >= 2
    and len(ui_positions) >= 2
    and all(any(p < u for p in prepare_positions) for u in ui_positions),
    "les branches succès et erreur préparent les géométries sur boundaryWorker avant ui.post",
)
ok(
    "regionSelectionView.setRegions(boundaryItems, preparedGeometry)" in load_boundaries,
    "l'Activity transmet le paquet préparé à la vue sans recalcul sur le thread UI",
)

ok(
    "MAX_BOUNDARY_POLYGONS = 160" in ACTIVITY
    and "MAX_BOUNDARY_POINTS_TOTAL = 180_000" in ACTIVITY
    and "MAX_BOUNDARY_BYTES_TOTAL = 8L * 1024L * 1024L" in ACTIVITY,
    "cache borné par les limites existantes de polygones, sommets et octets",
)
ok(
    'android:layout_height="0dp"' in LAYOUT
    and 'android:layout_weight="0.85"' in LAYOUT
    and 'android:minHeight="160dp"' in LAYOUT,
    "zone de carte régionale adaptative avec hauteur minimale",
)

if FAIL:
    print(f"\nÉCHEC — {FAIL} contrôles, {PASS} réussis")
    sys.exit(1)
print(f"\nOK — {PASS} contrôles réussis, aucun échec")
