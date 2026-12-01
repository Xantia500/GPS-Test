#!/usr/bin/env python3
"""Contrat statique de conservation/restauration du cadrage MapActivity."""
from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
MODEL = JAVA / "MapViewportSnapshot.java"
RENDERER = JAVA / "MapRenderer.java"
MAPSFORGE = JAVA / "MapsforgeMapRenderer.java"
PLACEHOLDER = JAVA / "OfflinePlaceholderMapRenderer.java"
PROJECTION = JAVA / "MapRegionProjection.java"
ACTIVITY = JAVA / "MapActivity.java"
TEST = ROOT / "tests/MapViewportSnapshotTest.java"


def clean_java(source: str) -> str:
    source = re.sub(r"/\*.*?\*/", " ", source, flags=re.S)
    source = re.sub(r"//[^\n]*", " ", source)
    source = re.sub(r'"(?:\\.|[^"\\\r\n])*"', '""', source)
    source = re.sub(r"'(?:\\.|[^'\\\r\n])*'", "''", source)
    return source


def body_after(source: str, marker: str) -> str:
    start = source.find(marker)
    if start < 0:
        return ""
    brace = source.find("{", start)
    if brace < 0:
        return ""
    depth = 0
    for index in range(brace, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[brace + 1:index]
    return ""


def check(label: str, condition: bool) -> None:
    print(("OK — " if condition else "ERREUR — ") + label)
    if not condition:
        raise SystemExit(1)


model = clean_java(MODEL.read_text(encoding="utf-8"))
renderer = clean_java(RENDERER.read_text(encoding="utf-8"))
mapsforge = clean_java(MAPSFORGE.read_text(encoding="utf-8"))
placeholder = clean_java(PLACEHOLDER.read_text(encoding="utf-8"))
projection = clean_java(PROJECTION.read_text(encoding="utf-8"))
activity = clean_java(ACTIVITY.read_text(encoding="utf-8"))
test = TEST.read_text(encoding="utf-8")

check("snapshot caméra déclaré final", bool(re.search(r"public\s+final\s+class\s+MapViewportSnapshot", model)))
for field in ("latitude", "longitude", "zoom"):
    check(f"champ caméra immuable présent : {field}", bool(re.search(rf"public\s+final\s+double\s+{field}\s*;", model)))
check("snapshot valide strictement les coordonnées et le zoom", all(x in model for x in (
    "Double.isFinite(latitude)", "Double.isFinite(longitude)", "Double.isFinite(zoom)",
    "MAX_MERCATOR_LATITUDE", "MIN_ZOOM", "MAX_ZOOM")))
check("contrat MapRenderer expose capture et restauration", "MapViewportSnapshot captureViewport()" in renderer
      and "void restoreViewport(MapViewportSnapshot snapshot)" in renderer)
check("Mapsforge capture le centre courant et le zoom réel", "position.getCenter()" in mapsforge
      and "position.getZoom()" in mapsforge)
check("Mapsforge restaure centre et zoom sans animation", "position.setCenter(new LatLong(snapshot.latitude, snapshot.longitude))" in mapsforge
      and "position.setZoom(zoom, false)" in mapsforge)
check("Mapsforge diffère la restauration avant layout et la capture restitue le pending",
      "pendingViewportSnapshot = snapshot;" in mapsforge
      and "if (pendingViewportSnapshot != null) return pendingViewportSnapshot;" in mapsforge
      and "applyPendingViewportSnapshot();" in mapsforge)
layout_listener = body_after(mapsforge, "onLayoutChange(View changed")
check("le viewport en attente est appliqué avant le fit initial Mapsforge",
      layout_listener.find("applyPendingViewportSnapshot()") >= 0
      and layout_listener.find("applyPendingViewportSnapshot()") < layout_listener.find("MapZoomCalculator.fit("))
check("un recentrage explicite GNSS annule le viewport Mapsforge différé",
      "pendingViewportSnapshot = null;" in body_after(mapsforge, "@Override public void animateTo(MapPoint point)"))
check("placeholder conserve les coordonnées écran en double jusqu'à unproject",
      "private double[] unproject(double screenX, double screenY)" in placeholder
      and "unproject(getWidth() * 0.5d, getHeight() * 0.5d)" in placeholder
      and "private double[] unproject(float screenX, float screenY)" not in placeholder)
check("la projection inverse accepte et transmet les deux coordonnées en double",
      bool(re.search(
          r"public\s+static\s+double\[\]\s+unproject\(\s*double\s+screenX\s*,\s*double\s+screenY\s*,",
          projection))
      and "MapRegionProjection.unproject(screenX, screenY, bounds," in placeholder)
check("placeholder diffère l'application jusqu'à une taille mesurable", "pendingViewportSnapshot" in placeholder
      and "onSizeChanged(int width, int height" in placeholder
      and "applyPendingViewportSnapshot();" in placeholder)
check("interactions manuelles et nouveau GPX invalident un viewport en attente", placeholder.count("pendingViewportSnapshot = null;") >= 3)
check("ViewModel conserve uniquement un MapViewportSnapshot", "private MapViewportSnapshot viewportSnapshot;" in activity)
check("Activity capture le cadrage avant destruction du renderer", "renderer.captureViewport()" in activity
      and "mapActivityViewModel.setViewportSnapshot(snapshot)" in activity)
check("Activity restaure le cadrage et vide le snapshot consommé", "renderer.restoreViewport(restoredViewportSnapshot)" in activity
      and "mapActivityViewModel.clearViewportSnapshot()" in activity)
create = body_after(activity, "protected void onCreate(Bundle savedInstanceState)")
trace_index = create.find("drawPreparedTrace(currentPreparedTrace)")
restore_index = create.find("renderer.restoreViewport(restoredViewportSnapshot)")
position_index = create.find("updateMyPosition();", restore_index)
check("ordre sûr : trace, cadrage restauré, puis position GNSS", trace_index >= 0 and restore_index > trace_index and position_index > restore_index)
destroy = body_after(activity, "protected void onDestroy()")
check("capture avant renderer.destroy et uniquement si Activity non finissante", destroy.find("renderer.captureViewport()") >= 0
      and destroy.find("renderer.captureViewport()") < destroy.find("renderer.destroy()")
      and "!isFinishing()" in destroy)
check("ViewModel ne retient aucun objet Android ou renderer", not any(token in body_after(activity, "public static final class MapActivityViewModel")
      for token in ("Context ", "Activity ", "View ", "MapRenderer ", "ExecutorService ", "Handler ")))
check("tests JVM couvrent limites, invalides, égalité et immutabilité", all(token in test for token in (
    "latitude au-delà", "longitude hors limites", "zoom inférieur", "zoom supérieur",
    "hashCode cohérent", "snapshot immuable")))

print("OK — contrat de conservation du viewport cartographique vérifié")
