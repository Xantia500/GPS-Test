package com.example.gpstest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.function.BooleanSupplier;

/** Carte vectorielle légère de sélection des régions, dessinée depuis les .poly. */
public final class MapRegionSelectionView extends View {
    public static final int STATE_AVAILABLE = 0;
    public static final int STATE_INSTALLED = 1;
    public static final int STATE_UPDATE = 2;

    public static final class RegionItem {
        public final String regionId;
        public final String displayName;
        public final MapsforgePolyParser.Polygon polygon;
        public final int state;
        public final Object tag;
        public RegionItem(String regionId, String displayName,
                MapsforgePolyParser.Polygon polygon, int state, Object tag) {
            this.regionId = regionId;
            this.displayName = displayName;
            this.polygon = polygon;
            this.state = state;
            this.tag = tag;
        }
    }

    /**
     * Géométrie préparée sur le worker de chargement des frontières.
     * Les Path sont totalement construits avant publication vers le thread UI,
     * puis ne sont plus mutés. Cela évite de trier jusqu'à 180 000 longitudes
     * et de construire les Path pendant le premier onDraw().
     */
    public static final class PreparedGeometry {
        private final MapRegionProjection.Bounds bounds;
        private final IdentityHashMap<MapsforgePolyParser.Polygon, Path> paths;
        private final IdentityHashMap<MapsforgePolyParser.Polygon, Boolean> polygons;

        private PreparedGeometry(MapRegionProjection.Bounds bounds,
                IdentityHashMap<MapsforgePolyParser.Polygon, Path> paths,
                IdentityHashMap<MapsforgePolyParser.Polygon, Boolean> polygons) {
            this.bounds = bounds;
            this.paths = paths;
            this.polygons = polygons;
        }

        private boolean matches(List<RegionItem> items) {
            IdentityHashMap<MapsforgePolyParser.Polygon, Boolean> observed =
                    new IdentityHashMap<>();
            if (items != null) {
                for (RegionItem item : items) {
                    if (item == null || item.polygon == null) continue;
                    if (!polygons.containsKey(item.polygon)) return false;
                    observed.put(item.polygon, Boolean.TRUE);
                }
            }
            // La comparaison porte sur les identités uniques, pas sur le nombre
            // d'entrées : deux régions peuvent exceptionnellement partager le
            // même objet Polygon sans invalider le paquet préparé.
            return observed.size() == polygons.size();
        }
    }

    /** Prépare les limites et Path hors thread UI. Les objets source sont immuables. */
    public static PreparedGeometry prepareGeometry(List<RegionItem> items) {
        return prepareGeometry(items, () -> false);
    }

    /** Préparation annulable : un ancien dossier ne monopolise pas le worker. */
    public static PreparedGeometry prepareGeometry(List<RegionItem> items,
            BooleanSupplier cancelled) {
        BooleanSupplier cancellation = cancelled == null ? () -> false : cancelled;
        if (cancellation.getAsBoolean()) return null;
        ArrayList<MapsforgePolyParser.Polygon> source = new ArrayList<>();
        IdentityHashMap<MapsforgePolyParser.Polygon, Boolean> seen = new IdentityHashMap<>();
        if (items != null) {
            int itemIndex = 0;
            for (RegionItem item : items) {
                if ((itemIndex++ & 31) == 0 && cancellation.getAsBoolean()) return null;
                if (item != null && item.polygon != null && !seen.containsKey(item.polygon)) {
                    source.add(item.polygon);
                    seen.put(item.polygon, Boolean.TRUE);
                }
            }
        }
        MapRegionProjection.Bounds preparedBounds = MapRegionProjection.fromPolygons(source);
        if (cancellation.getAsBoolean()) return null;
        IdentityHashMap<MapsforgePolyParser.Polygon, Path> preparedPaths = new IdentityHashMap<>();
        for (MapsforgePolyParser.Polygon polygon : source) {
            if (cancellation.getAsBoolean()) return null;
            Path path = buildWorldPath(polygon, preparedBounds, cancellation);
            if (cancellation.getAsBoolean()) return null;
            if (path != null) preparedPaths.put(polygon, path);
        }
        return cancellation.getAsBoolean()
                ? null : new PreparedGeometry(preparedBounds, preparedPaths, seen);
    }

    public interface OnRegionClickListener { void onRegionClick(RegionItem item); }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint graticule = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coordinateLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<RegionItem> regions = new ArrayList<>();
    // Polygones immuables : géométrie Mercator mise en cache par identité.
    // Le pan/zoom est appliqué par matrice Canvas, sans reprojeter chaque sommet.
    private final IdentityHashMap<MapsforgePolyParser.Polygon, Path> geometryCache =
            new IdentityHashMap<>();
    private OnRegionClickListener listener;
    private String selectedId;
    private MapRegionProjection.Bounds bounds = MapRegionProjection.worldBounds();
    private float zoom = 1f, panX, panY;
    private float downX, downY, lastX, lastY, lastPinchDistance;
    private float pinchFocusX, pinchFocusY;
    private double pinchAnchorLatitude = Double.NaN, pinchAnchorLongitude = Double.NaN;
    private boolean moved, pinching;
    private final int touchSlop;

    public MapRegionSelectionView(Context context) {
        super(context);
        // Laisser le rendu accéléré Android : les contours régionaux peuvent
        // représenter des dizaines de milliers de sommets au total.
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(1.3f));
        label.setTextSize(sp(12));
        label.setTextAlign(Paint.Align.CENTER);
        hint.setTextSize(sp(13));
        hint.setTextAlign(Paint.Align.CENTER);
        hint.setColor(0xFFB8C4D2);
        graticule.setStyle(Paint.Style.STROKE);
        graticule.setStrokeWidth(dp(0.7f));
        graticule.setColor(0x254F7796);
        coordinateLabel.setTextSize(sp(11));
        coordinateLabel.setColor(0xFF8195A9);
        coordinateLabel.setShadowLayer(dp(1), 0, 0, 0xCC101923);
        setBackgroundColor(0xFF101923);
        setFocusable(true);
        setClickable(true);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateAccessibilityDescription();
    }

    public void setOnRegionClickListener(OnRegionClickListener listener) { this.listener = listener; }

    /** Charge un nouveau dossier et ajuste la caméra pour cadrer ses régions. */
    public void setRegions(List<RegionItem> items) {
        setRegions(items, null);
    }

    /**
     * Variante préférée : accepte les limites et Path calculés sur le worker.
     * Si le paquet ne correspond pas exactement aux identités des polygones,
     * repli conservateur sur le calcul local (cas d'un appelant ancien).
     */
    public void setRegions(List<RegionItem> items, PreparedGeometry prepared) {
        regions.clear();
        if (items != null) regions.addAll(items);
        selectedId = null;
        zoom = 1f; panX = 0; panY = 0;
        geometryCache.clear();
        if (prepared != null && prepared.matches(regions)) {
            bounds = prepared.bounds;
            geometryCache.putAll(prepared.paths);
        } else {
            recomputeBounds();
        }
        updateAccessibilityDescription();
        invalidate();
    }

    /** Met à jour un filtre/état sans réinitialiser le zoom et le panoramique utilisateur. */
    public void setRegionsPreservingView(List<RegionItem> items) {
        // Cette méthode sert aux changements de filtre/état du même dossier.
        // Garder les bounds de la caméra : recalculer l'emprise sur le sous-ensemble
        // filtré modifierait l'échelle et ferait sauter la carte sous le doigt.
        regions.clear();
        if (items != null) regions.addAll(items);
        if (selectedId != null) {
            boolean stillPresent = false;
            for (RegionItem item : regions) {
                if (item != null && selectedId.equals(item.regionId)) { stillPresent = true; break; }
            }
            if (!stillPresent) selectedId = null;
        }
        updateAccessibilityDescription();
        invalidate();
    }

    public void select(String regionId) {
        selectedId = regionId;
        updateAccessibilityDescription();
        invalidate();
    }

    /** Replace la caméra sur l'emprise du dossier courant. */
    public void resetView() {
        zoom = 1f;
        panX = 0f;
        panY = 0f;
        invalidate();
    }

    /** Sélection d'une région à partir de coordonnées géographiques. */
    public boolean selectAt(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) return false;
        for (int i = regions.size() - 1; i >= 0; i--) {
            RegionItem item = regions.get(i);
            if (item != null && item.polygon != null
                    && item.polygon.contains(latitude, longitude)) {
                selectedId = item.regionId;
                updateAccessibilityDescription();
                invalidate();
                sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);
                if (listener != null) listener.onRegionClick(item);
                return true;
            }
        }
        return false;
    }

    private void recomputeBounds() {
        ArrayList<MapsforgePolyParser.Polygon> polygons = new ArrayList<>(regions.size());
        for (RegionItem item : regions) if (item != null && item.polygon != null) polygons.add(item.polygon);
        bounds = MapRegionProjection.fromPolygons(polygons);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xFF101923);
        drawGraticule(canvas);
        if (regions.isEmpty()) {
            canvas.drawText("Aucune frontière disponible dans ce dossier", getWidth() / 2f,
                    getHeight() / 2f, hint);
            canvas.drawText("Choisissez un continent ou une région dans la liste", getWidth() / 2f,
                    getHeight() / 2f + dp(22), hint);
            return;
        }

        // Transforme une géométrie Mercator pré-calculée. Le pan et le zoom
        // ne provoquent plus une allocation Path/double[] pour chaque sommet.
        double scale = MapRegionProjection.scale(bounds, getWidth(), getHeight(), zoom,
                Math.round(dp(32)), Math.round(dp(40)));
        if (!Double.isFinite(scale) || scale <= 0d) return;
        double centerX = (bounds.minX + bounds.maxX) * 0.5d;
        double centerY = (bounds.minY + bounds.maxY) * 0.5d;
        int geometrySave = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.translate((float) (getWidth() * 0.5d + panX - centerX * scale),
                (float) (getHeight() * 0.5d + panY + centerY * scale));
        canvas.scale((float) scale, (float) -scale);

        for (RegionItem region : regions) {
            if (region == null || region.polygon == null) continue;
            Path path = geometryFor(region.polygon);
            if (path == null) continue;
            fill.setColor(fillColor(region));
            stroke.setColor(strokeColor(region));
            float desiredStroke = region.regionId.equals(selectedId) ? dp(2.4f) : dp(1.1f);
            stroke.setStrokeWidth((float) (desiredStroke / scale));
            canvas.drawPath(path, fill);
            canvas.drawPath(path, stroke);
        }
        canvas.restoreToCount(geometrySave);

        // Les libellés restent en coordonnées écran pour conserver une taille
        // typographique constante malgré le zoom cartographique.
        for (RegionItem region : regions) {
            if (region == null || region.polygon == null) continue;
            if (zoom <= 4.2f || region.regionId.equals(selectedId)) {
                double lon = MapRegionProjection.polygonCenterLongitude(region.polygon);
                double lat = (region.polygon.minLatitude + region.polygon.maxLatitude) / 2d;
                double[] xy = project(lat, lon);
                if (xy[0] > 4 && xy[0] < getWidth() - 4
                        && xy[1] > 14 && xy[1] < getHeight() - 6) {
                    label.setColor(0xFFEAF0F6);
                    label.setShadowLayer(dp(2), 0, 0, 0xCC000000);
                    canvas.drawText(region.displayName, (float) xy[0], (float) xy[1], label);
                    label.clearShadowLayer();
                }
            }
        }
        hint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("Pincer pour zoomer · déplacer · toucher une région",
                dp(10), getHeight() - dp(12), hint);
        hint.setTextAlign(Paint.Align.CENTER);
    }

    private Path geometryFor(MapsforgePolyParser.Polygon polygon) {
        Path cached = geometryCache.get(polygon);
        if (cached != null) return cached;
        Path built = buildWorldPath(polygon, bounds, () -> false);
        if (built != null) geometryCache.put(polygon, built);
        return built;
    }

    private void updateAccessibilityDescription() {
        if (regions.isEmpty()) {
            setContentDescription(getContext().getString(
                    R.string.region_map_accessibility_empty));
            return;
        }
        if (selectedId != null) {
            for (RegionItem item : regions) {
                if (item != null && selectedId.equals(item.regionId)) {
                    setContentDescription(getContext().getString(
                            R.string.region_map_accessibility_selected, item.displayName));
                    return;
                }
            }
        }
        setContentDescription(getContext().getString(
                R.string.region_map_accessibility_summary, regions.size()));
    }

    /** Graticule discret : repères géographiques constants même sans carte déjà installée. */
    private void drawGraticule(Canvas canvas) {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        double step = zoom >= 5f ? 5.0 : zoom >= 2.2f ? 15.0 : 30.0;
        double start = Math.floor((bounds.centerLongitude - 180.0) / step) * step;
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        for (double longitude = start; longitude <= bounds.centerLongitude + 180.0; longitude += step) {
            double[] a = project(-MapRegionProjection.MAX_MERCATOR_LATITUDE, longitude);
            double[] b = project(MapRegionProjection.MAX_MERCATOR_LATITUDE, longitude);
            canvas.drawLine((float) a[0], (float) a[1], (float) b[0], (float) b[1], graticule);
            if (b[0] >= 3 && b[0] <= getWidth() - 3) {
                canvas.drawText(formatCoordinate(longitude), (float) b[0] + dp(2),
                        getHeight() - dp(4), coordinateLabel);
            }
        }
        double latStep = step >= 30.0 ? 20.0 : step >= 15.0 ? 10.0 : 5.0;
        for (double latitude = -80.0; latitude <= 80.0; latitude += latStep) {
            double[] a = project(latitude, bounds.centerLongitude - 180.0);
            double[] b = project(latitude, bounds.centerLongitude + 180.0);
            canvas.drawLine((float) a[0], (float) a[1], (float) b[0], (float) b[1], graticule);
            if (a[1] >= dp(11) && a[1] <= getHeight() - dp(18)) {
                canvas.drawText(formatCoordinate(latitude), dp(4), (float) a[1] - dp(2), coordinateLabel);
            }
        }
        canvas.restore();
    }

    private static String formatCoordinate(double value) {
        long rounded = Math.round(value);
        return rounded + "°";
    }

    /** Construit une seule fois les coordonnées Mercator indépendantes du viewport. */
    private static Path buildWorldPath(MapsforgePolyParser.Polygon polygon,
                                        MapRegionProjection.Bounds bounds,
                                        BooleanSupplier cancelled) {
        Path path = new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        boolean any = false;
        for (MapsforgePolyParser.Ring ring : polygon.rings) {
            if (cancelled.getAsBoolean()) return null;
            if (ring == null || ring.points.size() < 3) continue;
            MapsforgePolyParser.Point first = ring.points.get(0);
            double previousLongitude = MapRegionProjection.unwrapLongitude(
                    first.longitude, bounds.centerLongitude);
            path.moveTo((float) Math.toRadians(previousLongitude),
                    (float) MapRegionProjection.mercatorY(first.latitude));
            int size = ring.points.size();
            int stride = MapsforgePolygonSampler.stride(size);
            for (int i = 1; i < size - 1; i += stride) {
                if ((i & 1023) == 0 && cancelled.getAsBoolean()) return null;
                MapsforgePolyParser.Point point = ring.points.get(i);
                previousLongitude = MapRegionProjection.unwrapLongitude(
                        point.longitude, previousLongitude);
                path.lineTo((float) Math.toRadians(previousLongitude),
                        (float) MapRegionProjection.mercatorY(point.latitude));
            }
            MapsforgePolyParser.Point last = ring.points.get(size - 1);
            previousLongitude = MapRegionProjection.unwrapLongitude(
                    last.longitude, previousLongitude);
            path.lineTo((float) Math.toRadians(previousLongitude),
                    (float) MapRegionProjection.mercatorY(last.latitude));
            path.close();
            any = true;
        }
        return any ? path : null;
    }

    private double[] project(double latitude, double longitude) {
        return MapRegionProjection.project(latitude, longitude, bounds, getWidth(), getHeight(),
                zoom, panX, panY, Math.round(dp(32)), Math.round(dp(40)));
    }

    private double[] unproject(float x, float y) {
        return MapRegionProjection.unproject(x, y, bounds, getWidth(), getHeight(), zoom,
                panX, panY, Math.round(dp(32)), Math.round(dp(40)));
    }

    private int fillColor(RegionItem item) {
        if (item.regionId.equals(selectedId)) return 0x8879C5FF;
        if (item.state == STATE_INSTALLED) return 0x6643C77B;
        if (item.state == STATE_UPDATE) return 0x66F1A340;
        return 0x553C8DCE;
    }

    private int strokeColor(RegionItem item) {
        if (item.regionId.equals(selectedId)) return 0xFFFFD166;
        if (item.state == STATE_INSTALLED) return 0xFF42C57B;
        if (item.state == STATE_UPDATE) return 0xFFFFB454;
        return 0xFF6DA9D8;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = event.getX(); downY = lastY = event.getY();
                moved = false; pinching = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.getPointerCount() >= 2) {
                    lastPinchDistance = distance(event);
                    pinchFocusX = midpointX(event);
                    pinchFocusY = midpointY(event);
                    double[] anchor = unproject(pinchFocusX, pinchFocusY);
                    pinchAnchorLatitude = anchor[0];
                    pinchAnchorLongitude = anchor[1];
                    pinching = true;
                    moved = true;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() >= 2) {
                    float distance = distance(event);
                    float focusX = midpointX(event), focusY = midpointY(event);
                    if (lastPinchDistance > 0 && distance > 0) {
                        zoom = Math.max(0.8f, Math.min(12f, zoom * distance / lastPinchDistance));
                        // Conserver le point géographique sous les doigts pendant
                        // le zoom, y compris si le milieu des doigts se déplace.
                        double[] screen = project(pinchAnchorLatitude, pinchAnchorLongitude);
                        panX += focusX - (float) screen[0];
                        panY += focusY - (float) screen[1];
                        invalidate();
                    }
                    lastPinchDistance = distance;
                    pinchFocusX = focusX;
                    pinchFocusY = focusY;
                    pinching = true;
                    moved = true;
                } else if (!pinching) {
                    float x = event.getX(), y = event.getY();
                    float dx = x - lastX, dy = y - lastY;
                    panX += dx; panY += dy;
                    if (Math.abs(x - downX) > touchSlop || Math.abs(y - downY) > touchSlop) moved = true;
                    lastX = x; lastY = y;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                pinching = false;
                lastPinchDistance = 0;
                if (event.getPointerCount() > 1) {
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    lastX = event.getX(remaining);
                    lastY = event.getY(remaining);
                    downX = lastX; downY = lastY;
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!moved && !regions.isEmpty()) {
                    double[] coordinate = unproject(event.getX(), event.getY());
                    for (int i = regions.size() - 1; i >= 0; i--) {
                        RegionItem item = regions.get(i);
                        if (item.polygon.contains(coordinate[0], coordinate[1])) {
                            selectedId = item.regionId;
                            updateAccessibilityDescription();
                            invalidate();
                            performClick();
                            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);
                            announceForAccessibility(item.displayName);
                            if (listener != null) listener.onRegionClick(item);
                            return true;
                        }
                    }
                }
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                pinching = false;
                lastPinchDistance = 0;
                return true;
            default: return true;
        }
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    private static float distance(MotionEvent event) {
        if (event.getPointerCount() < 2) return 0;
        float dx = event.getX(0) - event.getX(1);
        float dy = event.getY(0) - event.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
    private static float midpointX(MotionEvent event) { return (event.getX(0) + event.getX(1)) / 2f; }
    private static float midpointY(MotionEvent event) { return (event.getY(0) + event.getY(1)) / 2f; }
    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private float sp(float value) { return value * getResources().getDisplayMetrics().scaledDensity; }
}
