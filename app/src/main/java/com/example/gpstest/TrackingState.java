package com.example.gpstest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ÉTAT PARTAGÉ entre l'Activity et le Service.
 *
 * C'est un singleton volontairement simple : il survit à la rotation de l'écran
 * (l'Activity est détruite et recréée, pas cet objet) et il est accessible depuis
 * le service d'arrière-plan. Pour un projet d'apprentissage c'est le bon compromis ;
 * sur une vraie app de production on utiliserait un ViewModel + LiveData/Flow.
 *
 * Aucun import Android : la classe est testable hors appareil.
 */
public final class TrackingState {

    private static final TrackingState INSTANCE = new TrackingState();

    public static TrackingState get() {
        return INSTANCE;
    }

    /** Instantané cohérent et immuable de la dernière position recevable. */
    public static final class PositionSnapshot {
        public final boolean hasFix;
        public final double latitude;
        public final double longitude;
        public final double altitude;
        public final float accuracy;
        public final float speedMps;
        public final float bearingDeg;
        public final boolean hasAltitudeFix;

        private PositionSnapshot(boolean hasFix, double latitude, double longitude,
                                 double altitude, float accuracy, float speedMps,
                                 float bearingDeg, boolean hasAltitudeFix) {
            this.hasFix = hasFix;
            this.latitude = latitude;
            this.longitude = longitude;
            this.altitude = altitude;
            this.accuracy = accuracy;
            this.speedMps = speedMps;
            this.bearingDeg = bearingDeg;
            this.hasAltitudeFix = hasAltitudeFix;
        }

        private static PositionSnapshot empty() {
            return new PositionSnapshot(false, Double.NaN, Double.NaN, Double.NaN,
                    Float.NaN, Float.NaN, Float.NaN, false);
        }

        private PositionSnapshot withHasFix(boolean value) {
            return new PositionSnapshot(value, latitude, longitude, altitude,
                    accuracy, speedMps, bearingDeg, hasAltitudeFix);
        }

        private PositionSnapshot withHasAltitudeFix(boolean value) {
            return new PositionSnapshot(hasFix, latitude, longitude, altitude,
                    accuracy, speedMps, bearingDeg, value);
        }

        private PositionSnapshot withLatitude(double value) {
            return new PositionSnapshot(hasFix, value, longitude, altitude,
                    accuracy, speedMps, bearingDeg, hasAltitudeFix);
        }

        private PositionSnapshot withLongitude(double value) {
            return new PositionSnapshot(hasFix, latitude, value, altitude,
                    accuracy, speedMps, bearingDeg, hasAltitudeFix);
        }

        private PositionSnapshot withAltitude(double value) {
            return new PositionSnapshot(hasFix, latitude, longitude, value,
                    accuracy, speedMps, bearingDeg, hasAltitudeFix);
        }

        private PositionSnapshot withAccuracy(float value) {
            return new PositionSnapshot(hasFix, latitude, longitude, altitude,
                    value, speedMps, bearingDeg, hasAltitudeFix);
        }

        private PositionSnapshot withSpeedMps(float value) {
            return new PositionSnapshot(hasFix, latitude, longitude, altitude,
                    accuracy, value, bearingDeg, hasAltitudeFix);
        }

        private PositionSnapshot withBearingDeg(float value) {
            return new PositionSnapshot(hasFix, latitude, longitude, altitude,
                    accuracy, speedMps, value, hasAltitudeFix);
        }
    }

    /**
     * Instantané immuable d'une seule trame GSA.
     * HDOP, VDOP, PDOP, dimension 2D/3D et horodatage monotone ont la même
     * origine et ne doivent pas être lus depuis plusieurs getters successifs.
     */
    public static final class ReceiverDopSnapshot {
        public final double hdop;
        public final double vdop;
        public final double pdop;
        /** 1 = aucun fix, 2 = 2D, 3 = 3D, 0 = inconnu. */
        public final int fixType;
        /** Instant monotone de réception de la trame GSA, en millisecondes. */
        public final long elapsedMs;

        private ReceiverDopSnapshot(double hdop, double vdop, double pdop,
                                    int fixType, long elapsedMs) {
            this.hdop = hdop;
            this.vdop = vdop;
            this.pdop = pdop;
            this.fixType = (fixType >= 1 && fixType <= 3) ? fixType : 0;
            this.elapsedMs = Math.max(0L, elapsedMs);
        }

        private static ReceiverDopSnapshot empty() {
            return new ReceiverDopSnapshot(Double.NaN, Double.NaN, Double.NaN, 0, 0L);
        }

        public boolean isFresh(long nowElapsedMs, long maxAgeMs) {
            return elapsedMs > 0L && nowElapsedMs >= elapsedMs
                    && maxAgeMs >= 0L && nowElapsedMs - elapsedMs <= maxAgeMs;
        }

        public double freshHdop(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? hdop : Double.NaN;
        }

        public double freshVdop(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? vdop : Double.NaN;
        }

        public double freshPdop(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? pdop : Double.NaN;
        }

        public int freshFixType(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? fixType : 0;
        }
    }

    /** Renvoie une référence immuable : tous les champs décrivent la même publication. */
    public PositionSnapshot snapshotPosition() {
        return position;
    }

    /** Une lecture volatile unique capture tous les champs de la même trame GSA. */
    public ReceiverDopSnapshot snapshotReceiverDop() {
        return receiverDop;
    }

    /** Publie un fix recevable en une seule opération atomique. */
    public synchronized void setPosition(double latitude, double longitude, double altitude,
                                         float accuracy, float speedMps, float bearingDeg,
                                         boolean hasFix, boolean hasAltitudeFix) {
        position = new PositionSnapshot(hasFix, latitude, longitude, altitude,
                accuracy, speedMps, bearingDeg, hasAltitudeFix);
    }

    /**
     * Publie un nouveau fix accepté en conservant atomiquement la dernière
     * altitude connue lorsque le nouveau Location n'en fournit pas une fiable.
     */
    public synchronized void publishAcceptedPosition(double latitude, double longitude,
                                                      double altitudeCandidate,
                                                      boolean replaceAltitude,
                                                      float accuracy, float speedMps,
                                                      float bearingDeg,
                                                      boolean hasAltitudeFix) {
        PositionSnapshot current = position;
        double retainedAltitude = replaceAltitude
                ? altitudeCandidate : current.altitude;
        position = new PositionSnapshot(true, latitude, longitude, retainedAltitude,
                accuracy, speedMps, bearingDeg, hasAltitudeFix);
    }

    /** Marque la position comme non actuelle sans effacer les dernières coordonnées. */
    public synchronized void markFixUnavailable(boolean clearMotion) {
        PositionSnapshot current = position;
        position = new PositionSnapshot(false, current.latitude, current.longitude,
                current.altitude, current.accuracy,
                clearMotion ? Float.NaN : current.speedMps,
                clearMotion ? Float.NaN : current.bearingDeg,
                current.hasAltitudeFix);
    }

    private synchronized void resetPositionSnapshot() {
        position = PositionSnapshot.empty();
    }

    // ------------------------------------------------------------------
    // Intention de l'utilisateur (persiste tant qu'il n'appuie pas sur ARRÊTER)
    // ------------------------------------------------------------------
    private volatile boolean userWantsTracking = false;

    // ------------------------------------------------------------------
    // Session
    // ------------------------------------------------------------------
    /** Horloge civile : historique/journal uniquement. */
    private volatile long sessionStartMs = 0;
    private volatile long firstFixMs = -1;
    /** Horloge monotone : durées et TTFF, jamais currentTimeMillis(). */
    private volatile long sessionStartElapsedMs = 0;
    private volatile long firstFixElapsedMs = -1;

    // ------------------------------------------------------------------
    // Position — publication atomique par référence immuable
    // ------------------------------------------------------------------
    /**
     * Les champs d'une position appartiennent au même Location. Une série de
     * champs volatile isolés ne garantit pas qu'un lecteur voie la même
     * génération pour latitude, longitude, altitude et précision. Cette
     * référence volatile publie un instantané complet en une seule écriture.
     */
    private volatile PositionSnapshot position = PositionSnapshot.empty();

    // ------------------------------------------------------------------
    // Satellites
    // ------------------------------------------------------------------
    private final List<SatInfo> satellites = new ArrayList<>();
    private volatile int satellitesSeen = 0;
    private volatile int satellitesUsed = 0;
    /** Constellations DISTINCTES ayant au moins un satellite utilisé. */
    private volatile int activeConstellations = 0;

    // Chaîne de traitement GPX : accepté -> mis en file -> écrit.
    // Les compteurs sont cumulatifs pendant l'enregistrement ; queueDepth est
    // dérivé et doit revenir à zéro après vidage ou fermeture.
    /** Epoch protects counters from delayed writes of a previous GPX segment. */
    private int trackCounterEpoch = 0;
    private volatile int pointsAccepted = 0;
    private volatile int pointsQueued = 0;
    private volatile int pointsWritten = 0;
    private volatile int pointsFailedBeforeQueue = 0;
    private volatile int pointsFailedAfterQueue = 0;
    private volatile int gpxWriteQueueDepth = 0;
    private volatile int pointsSkipped = 0;
    // hasAltitudeFix est inclus dans PositionSnapshot pour rester cohérent
    // avec l'altitude conservée lors d'un fix 2D.

    /** Raison du rejet par le mode (précision), ou null. */
    private volatile String modeReject = null;

    /** Résultat du nettoyage de fin de session, ou null. */
    private volatile String cleanResult = null;
    private volatile float maxCn0 = 0f;
    private volatile String bandCounters = null;
    private volatile String bandSupport = null;

    // ------------------------------------------------------------------
    // DOP
    // ------------------------------------------------------------------
    /** Publication atomique des valeurs et de l'horodatage issus d'une trame GSA. */
    private volatile ReceiverDopSnapshot receiverDop = ReceiverDopSnapshot.empty();
    /** HDOP rapporté par GGA : source de secours indépendante du GSA. */
    private volatile double ggaHdop = Double.NaN;
    private volatile long ggaHdopElapsedMs = 0L;
    /** Qualité GGA, indépendante de la dimension GSA et datée pour expirer. */
    private volatile String fixQuality = null;
    private volatile long fixQualityElapsedMs = 0L;
    private volatile DopCalculator.Dop calcDop = null;
    private volatile long calcDopElapsedMs = 0L;
    private volatile String nmeaGnsSummary = null;
    private volatile long nmeaGnsSummaryElapsedMs = 0L;
    private volatile String nmeaGstSummary = null;
    private volatile long nmeaGstSummaryElapsedMs = 0L;

    // ------------------------------------------------------------------
    // NMEA secondaire et télémétrie GNSS brute (mode Expert)
    // ------------------------------------------------------------------
    private volatile String gpsTime = null;
    private volatile long gpsTimeElapsedMs = 0L;
    private volatile String nmeaSpeed = null;
    private volatile long nmeaSpeedElapsedMs = 0L;
    private volatile boolean rawMeasurementsSupportKnown = false;
    private volatile boolean rawMeasurementsSupported = false;
    private volatile boolean rawMeasurementsSubscribed = false;
    /** L'Expert demande un aperçu brut tant que sa page est visible. */
    private volatile boolean expertPageVisible = false;
    /** Vrai pendant l'ouverture, l'acquisition ou la fermeture du journal CSV. */
    private volatile boolean rawCsvRequested = false;
    /** Propriétaire du CSV courant ; empêche un ancien service de polluer la session suivante. */
    private volatile long rawCsvGeneration = 0L;
    private volatile String rawCsvStatus = "Aucun journal GNSS brut actif";
    private volatile String rawCsvPath = null;
    private volatile String rawCsvError = null;
    private volatile String rawCsvDurabilityWarning = null;
    private volatile String rawMeasurementsLastCallbackStatus = "";
    private volatile int rawCsvEventsReceived = 0;
    private volatile int rawCsvRowsQueued = 0;
    private volatile int rawCsvRowsPending = 0;
    private volatile int rawCsvRowsWritten = 0;
    private volatile int rawCsvRowsDropped = 0;
    private volatile String rawMeasurementsPreview = "";
    private final List<String> expertNmeaLines = new ArrayList<>();
    private static final int MAX_EXPERT_NMEA_LINES = 200;

    // ------------------------------------------------------------------
    // Qualité du signal (v5.6)
    //
    // POURQUOI CES TROIS CHAMPS SONT SÉPARÉS DE `hasFix` :
    //   hasFix     = « a-t-on déjà eu une position dans cette session ? »
    //   signalOk   = « a-t-on une position VALIDE MAINTENANT ? »
    // Ce sont deux questions différentes. Les confondre était le bug : hasFix
    // restait vrai après un tunnel, et l'écran affichait une position périmée.
    // ------------------------------------------------------------------
    /** true si la réception est valide À CET INSTANT. */
    private volatile boolean signalOk = false;
    /** Âge du dernier bon fix, en ms (-1 si aucun). */
    private volatile long fixAgeMs = -1L;
    /** Durée de l'épisode de perte courant, en ms (-1 si pas en perte). */
    private volatile long lostForMs = -1L;
    /** Raison du dernier rejet, pour l'afficher sans mentir. */
    private volatile String rejectReason = null;

    // ------------------------------------------------------------------
    // Statistiques de session
    // ------------------------------------------------------------------
    private volatile int maxSatellitesSeen = 0;
    private volatile float maxCn0Seen = 0f;

    // ------------------------------------------------------------------
    // Enregistrement GPX
    // ------------------------------------------------------------------
    private volatile boolean recording = false;
    private volatile int trackPoints = 0;
    private volatile String lastGpxFile = null;
    private volatile String gpxError = null;
    /** Défaut ou avertissement du suivi GNSS/service, indépendant des erreurs de fichier. */
    private volatile String trackingNotice = null;
    /** Synchronisation physique GPX non confirmée : les points restent écrits/visibles. */
    private volatile String gpxDurabilityWarning = null;
    /** Message d'information persistant (ex. « session précédente interrompue »).
     *  Distinct de gpxError : une erreur d'écriture est urgente, une notice
     *  d'historique ne l'est pas. Les mélanger finit par masquer l'un ou l'autre. */
    private volatile String sessionNotice = null;

    /** Destination EXTERNE de la trace (choix de l'utilisateur), lue au
     *  démarrage de l'enregistrement. null = dossier privé de l'application.
     *  Volontairement figée pendant toute la trace : si l'utilisateur change
     *  de répertoire en cours de route, la trace courante ne doit pas se
     *  retrouver à moitié dans deux dossiers différents. */
    private volatile String destLabel = null;
    /** Dernier état de la publication externe, pour l'afficher sans mentir :
     *  null = pas de destination externe, "ok" = publiée, "err:…" = échec. */
    private volatile String publishStatus = null;
    /** Nom du fichier publié dans le répertoire de l'utilisateur. */
    private volatile String publishedName = null;

    // ------------------------------------------------------------------
    // Politique d'arrière-plan + état de l'écran (v5)
    //
    // Pourquoi ici et pas seulement dans les préférences : le service ET
    // l'Activity doivent lire la même valeur au même instant. Le
    // SharedPreferences est le stockage (il survit au redémarrage), ce champ
    // est le reflet en mémoire (il est lu des dizaines de fois par seconde).
    // ------------------------------------------------------------------
    private volatile BackgroundPolicy.Policy policy = BackgroundPolicy.Policy.CONTINUE;
    /** true = écran allumé, false = éteint. */
    private volatile boolean screenOn = true;
    /** true dès que le premier ACTION_SCREEN_* a été reçu. Avant, on ne sait pas. */
    private volatile boolean screenStateKnown = false;
    /** true si le suivi est actuellement suspendu par la politique. */
    private volatile boolean suspended = false;
    /** Numéro du segment GPX courant (0 = première trace de la session). */
    private volatile int gpxSegment = 0;

    // ------------------------------------------------------------------
    // Écouteurs (l'Activity s'abonne au retour au premier plan)
    // ------------------------------------------------------------------
    public interface Listener {
        void onTrackingStateChanged();
    }

    private final List<Listener> listeners =
            Collections.synchronizedList(new ArrayList<>());

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Notifie l'UI. Toujours appelé sur le thread principal par le service. */
    public void notifyChanged() {
        List<Listener> copy;
        synchronized (listeners) {
            copy = new ArrayList<>(listeners);
        }
        for (Listener l : copy) {
            l.onTrackingStateChanged();
        }
    }

    /** Appelé quand l'utilisateur démarre une nouvelle session. */
    public void resetSession(long nowMs) {
        resetSession(nowMs, 0L);
    }

    public void resetSession(long nowWallMs, long nowElapsedMs) {
        signalOk = false;
        fixAgeMs = -1L;
        lostForMs = -1L;
        rejectReason = null;
        sessionStartMs = nowWallMs;
        firstFixMs = -1;
        sessionStartElapsedMs = Math.max(0L, nowElapsedMs);
        firstFixElapsedMs = -1L;
        resetPositionSnapshot();
        synchronized (satellites) { satellites.clear(); }
        satellitesSeen = 0;
        satellitesUsed = 0;
        activeConstellations = 0;
        // Invalide aussi les tâches I/O d'une session précédente. Un segment
        // peut terminer sa fermeture asynchrone après le redémarrage du suivi ;
        // son epoch ancien l'empêche alors de modifier les nouveaux compteurs.
        resetTrackCountersAndGetEpoch();
        gpxDurabilityWarning = null;
        trackingNotice = null;
        // L'instantané vide remet également hasAltitudeFix à false.
        modeReject = null;
        cleanResult = null;
        maxCn0 = 0f;
        bandCounters = null;
        resetReceiverDopSnapshot();
        ggaHdop = Double.NaN;
        ggaHdopElapsedMs = 0L;
        fixQuality = null;
        fixQualityElapsedMs = 0L;
        calcDop = null;
        calcDopElapsedMs = 0L;
        nmeaGnsSummary = null;
        nmeaGnsSummaryElapsedMs = 0L;
        nmeaGstSummary = null;
        nmeaGstSummaryElapsedMs = 0L;
        gpsTime = null;
        gpsTimeElapsedMs = 0L;
        nmeaSpeed = null;
        nmeaSpeedElapsedMs = 0L;
        maxSatellitesSeen = 0;
        maxCn0Seen = 0f;
    }

    /** Copie défensive : l'UI peut parcourir la liste sans risque de mutation. */
    public List<SatInfo> snapshotSatellites() {
        synchronized (satellites) {
            return new ArrayList<>(satellites);
        }
    }

    public void replaceSatellites(List<SatInfo> newList) {
        synchronized (satellites) {
            satellites.clear();
            if (newList != null) satellites.addAll(newList);
        }
    }

    // ------------------------------------------------------------------
    // Getters / setters
    // ------------------------------------------------------------------

    public boolean isUserWantsTracking() { return userWantsTracking; }
    public void setUserWantsTracking(boolean v) { this.userWantsTracking = v; }

    public long getSessionStartMs() { return sessionStartMs; }
    public long getFirstFixMs() { return firstFixMs; }
    public void setFirstFixMs(long v) { this.firstFixMs = v; }
    public long getSessionStartElapsedMs() { return sessionStartElapsedMs; }
    public long getFirstFixElapsedMs() { return firstFixElapsedMs; }
    public void setFirstFixElapsedMs(long v) { this.firstFixElapsedMs = v; }
    public boolean hasFix() { return position.hasFix; }
    public synchronized void setHasFix(boolean v) {
        PositionSnapshot current = position;
        position = current.withHasFix(v);
    }

    /** Getters historiques conservés ; l'UI qui lit plusieurs champs doit utiliser snapshotPosition(). */
    public double getLatitude() { return position.latitude; }
    public synchronized void setLatitude(double v) {
        PositionSnapshot current = position;
        position = current.withLatitude(v);
    }
    public double getLongitude() { return position.longitude; }
    public synchronized void setLongitude(double v) {
        PositionSnapshot current = position;
        position = current.withLongitude(v);
    }
    public double getAltitude() { return position.altitude; }
    public synchronized void setAltitude(double v) {
        PositionSnapshot current = position;
        position = current.withAltitude(v);
    }
    public float getAccuracy() { return position.accuracy; }
    public synchronized void setAccuracy(float v) {
        PositionSnapshot current = position;
        position = current.withAccuracy(v);
    }
    public float getSpeedMps() { return position.speedMps; }
    public synchronized void setSpeedMps(float v) {
        PositionSnapshot current = position;
        position = current.withSpeedMps(v);
    }
    public float getBearingDeg() { return position.bearingDeg; }
    public synchronized void setBearingDeg(float v) {
        PositionSnapshot current = position;
        position = current.withBearingDeg(v);
    }

    public int getSatellitesSeen() { return satellitesSeen; }
    public void setSatellitesSeen(int v) { this.satellitesSeen = v; }
    public int getSatellitesUsed() { return satellitesUsed; }
    public int getActiveConstellations() { return activeConstellations; }
    public void setActiveConstellations(int v) { this.activeConstellations = v; }

    /** Points sérialisés avec succès par BufferedWriter (pas une garantie de fsync). */
    public String getCleanResult() { return cleanResult; }
    public void setCleanResult(String r) { this.cleanResult = r; }

    public String getModeReject() { return modeReject; }
    public void setModeReject(String r) { this.modeReject = r; }

    public int getPointsAccepted() { return pointsAccepted; }
    public void setPointsAccepted(int v) { this.pointsAccepted = Math.max(0, v); }
    public int getPointsQueued() { return pointsQueued; }
    public void setPointsQueued(int v) { this.pointsQueued = Math.max(0, v); }
    public int getPointsWritten() { return pointsWritten; }
    public void setPointsWritten(int v) { this.pointsWritten = Math.max(0, v); }
    /** Total des échecs : points non mis en file + écritures ayant échoué. */
    public synchronized int getPointsFailed() {
        return pointsFailedBeforeQueue + pointsFailedAfterQueue;
    }
    public synchronized int getPointsFailedBeforeQueue() { return pointsFailedBeforeQueue; }
    public synchronized int getPointsFailedAfterQueue() { return pointsFailedAfterQueue; }

    /**
     * Réinitialise les compteurs d'une nouvelle trace.
     * À appeler comme barrière dans la FIFO du writer, après la fermeture
     * du segment précédent, sinon ses dernières écritures pourraient être
     * comptabilisées dans la nouvelle trace.
     */
    public synchronized void resetTrackCounters() {
        resetTrackCountersAndGetEpoch();
    }

    /**
     * Commence une nouvelle génération de compteurs et renvoie son identifiant.
     * Une ancienne tâche GPX peut terminer après le démarrage d'une nouvelle
     * trace : les mises à jour portant l'ancien epoch sont alors ignorées.
     * Cela évite une barrière d'E/S bloquante et la course reset/append.
     */
    public synchronized int resetTrackCountersAndGetEpoch() {
        trackCounterEpoch++;
        pointsAccepted = 0;
        pointsQueued = 0;
        pointsWritten = 0;
        pointsFailedBeforeQueue = 0;
        pointsFailedAfterQueue = 0;
        gpxWriteQueueDepth = 0;
        pointsSkipped = 0;
        trackPoints = 0;
        return trackCounterEpoch;
    }

    public synchronized int getTrackCounterEpoch() { return trackCounterEpoch; }

    /** Mutation atomique des compteurs. Les overloads epoch protègent contre les tâches obsolètes. */
    public synchronized void incrementPointsAccepted() { pointsAccepted++; }
    public synchronized void incrementPointsAccepted(int epoch) {
        if (epoch == trackCounterEpoch) pointsAccepted++;
    }
    public synchronized void incrementPointsQueued() { pointsQueued++; updateQueueDepth(); }
    public synchronized void incrementPointsQueued(int epoch) {
        if (epoch == trackCounterEpoch) { pointsQueued++; updateQueueDepth(); }
    }
    public synchronized void incrementPointsWritten() {
        pointsWritten++; trackPoints = pointsWritten; updateQueueDepth();
    }
    public synchronized void incrementPointsWritten(int epoch) {
        if (epoch == trackCounterEpoch) {
            pointsWritten++; trackPoints = pointsWritten; updateQueueDepth();
        }
    }
    /** Échec avant la file (post refusé ou segment déjà défaillant). */
    public synchronized void incrementPointsFailedBeforeQueue() {
        pointsFailedBeforeQueue++; updateQueueDepth();
    }
    public synchronized void incrementPointsFailedBeforeQueue(int epoch) {
        if (epoch == trackCounterEpoch) { pointsFailedBeforeQueue++; updateQueueDepth(); }
    }
    /** Échec d'une tâche déjà comptée dans pointsQueued. */
    public synchronized void incrementPointsFailedAfterQueue() {
        pointsFailedAfterQueue++; updateQueueDepth();
    }
    public synchronized void incrementPointsFailedAfterQueue(int epoch) {
        if (epoch == trackCounterEpoch) { pointsFailedAfterQueue++; updateQueueDepth(); }
    }
    private void updateQueueDepth() {
        // Les échecs pré-file ne doivent PAS être soustraits aux travaux
        // réellement en attente : seuls les travaux échoués après enqueue
        // sont des éléments terminés de la file.
        gpxWriteQueueDepth = Math.max(0,
                pointsQueued - pointsWritten - pointsFailedAfterQueue);
    }
    public int getGpxWriteQueueDepth() { return gpxWriteQueueDepth; }
    public void setGpxWriteQueueDepth(int v) { this.gpxWriteQueueDepth = Math.max(0, v); }
    public boolean hasAltitudeFix() { return position.hasAltitudeFix; }
    public synchronized void setHasAltitudeFix(boolean v) {
        PositionSnapshot current = position;
        position = current.withHasAltitudeFix(v);
    }

    /** Points valides mais écartés par la politique d'espacement. */
    public int getPointsSkipped() { return pointsSkipped; }
    public void setPointsSkipped(int v) { this.pointsSkipped = v; }
    public void setSatellitesUsed(int v) { this.satellitesUsed = v; }
    public float getMaxCn0() { return maxCn0; }
    public void setMaxCn0(float v) { this.maxCn0 = v; }
    public String getBandCounters() { return bandCounters; }
    public void setBandCounters(String v) { this.bandCounters = v; }
    public String getBandSupport() { return bandSupport; }
    public void setBandSupport(String v) { this.bandSupport = v; }

    public double getRxHdop() { return receiverDop.hdop; }
    public synchronized void setRxHdop(double v) {
        ReceiverDopSnapshot current = receiverDop;
        receiverDop = new ReceiverDopSnapshot(v, current.vdop, current.pdop,
                current.fixType, current.elapsedMs);
    }
    public double getRxVdop() { return receiverDop.vdop; }
    public synchronized void setRxVdop(double v) {
        ReceiverDopSnapshot current = receiverDop;
        receiverDop = new ReceiverDopSnapshot(current.hdop, v, current.pdop,
                current.fixType, current.elapsedMs);
    }
    public double getRxPdop() { return receiverDop.pdop; }
    public synchronized void setRxPdop(double v) {
        ReceiverDopSnapshot current = receiverDop;
        receiverDop = new ReceiverDopSnapshot(current.hdop, current.vdop, v,
                current.fixType, current.elapsedMs);
    }

    /** Publie les trois DOP, le type de fix et la date issus de la même trame GSA. */
    public synchronized void setReceiverDop(double h, double v, double p,
                                             int fixType, long elapsedMs) {
        receiverDop = new ReceiverDopSnapshot(h, v, p, fixType, elapsedMs);
    }

    private synchronized void resetReceiverDopSnapshot() {
        receiverDop = ReceiverDopSnapshot.empty();
    }

    public double getFreshRxHdop(long nowElapsedMs, long maxAgeMs) {
        return receiverDop.freshHdop(nowElapsedMs, maxAgeMs);
    }
    public double getFreshRxVdop(long nowElapsedMs, long maxAgeMs) {
        return receiverDop.freshVdop(nowElapsedMs, maxAgeMs);
    }
    public double getFreshRxPdop(long nowElapsedMs, long maxAgeMs) {
        return receiverDop.freshPdop(nowElapsedMs, maxAgeMs);
    }
    public synchronized void setGgaHdop(double value, long elapsedMs) {
        ggaHdop = value;
        ggaHdopElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized double getFreshGgaHdop(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, ggaHdopElapsedMs, maxAgeMs) ? ggaHdop : Double.NaN;
    }
    public int getFreshNmeaFixType(long nowElapsedMs, long maxAgeMs) {
        return receiverDop.freshFixType(nowElapsedMs, maxAgeMs);
    }
    private static boolean isFresh(long now, long sample, long maxAge) {
        return sample > 0L && now >= sample && maxAge >= 0L && now - sample <= maxAge;
    }

    /** Compatibilité ancienne : valeur non datée, donc non considérée fraîche. */
    public synchronized String getFixQuality() { return fixQuality; }
    public synchronized void setFixQuality(String v) {
        this.fixQuality = v;
        this.fixQualityElapsedMs = 0L;
    }
    public synchronized void setFixQuality(String value, long elapsedMs) {
        fixQuality = value;
        fixQualityElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized String getFreshFixQuality(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, fixQualityElapsedMs, maxAgeMs) ? fixQuality : null;
    }
    public DopCalculator.Dop getCalcDop() { return calcDop; }
    public void setCalcDop(DopCalculator.Dop v) { this.calcDop = v; }
    public synchronized void setCalcDop(DopCalculator.Dop v, long elapsedMs) {
        calcDop = v;
        calcDopElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized DopCalculator.Dop getFreshCalcDop(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, calcDopElapsedMs, maxAgeMs) ? calcDop : null;
    }

    public synchronized void setNmeaGnsSummary(String value, long elapsedMs) {
        nmeaGnsSummary = value;
        nmeaGnsSummaryElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized String getFreshNmeaGnsSummary(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, nmeaGnsSummaryElapsedMs, maxAgeMs) ? nmeaGnsSummary : null;
    }
    public synchronized void setNmeaGstSummary(String value, long elapsedMs) {
        nmeaGstSummary = value;
        nmeaGstSummaryElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized String getFreshNmeaGstSummary(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, nmeaGstSummaryElapsedMs, maxAgeMs) ? nmeaGstSummary : null;
    }

    /** Valeur brute conservée pour compatibilité ; l'UI doit préférer la variante fraîche. */
    public String getGpsTime() { return gpsTime; }
    public synchronized void setGpsTime(String v) {
        this.gpsTime = v;
        this.gpsTimeElapsedMs = 0L;
    }
    public synchronized void setGpsTime(String value, long elapsedMs) {
        gpsTime = value;
        gpsTimeElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized String getFreshGpsTime(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, gpsTimeElapsedMs, maxAgeMs) ? gpsTime : null;
    }

    /** Vitesse sol provenant de NMEA (RMC/VTG), distincte de Location.getSpeed(). */
    public String getNmeaSpeed() { return nmeaSpeed; }
    public synchronized void setNmeaSpeed(String v) {
        this.nmeaSpeed = v;
        this.nmeaSpeedElapsedMs = 0L;
    }
    public synchronized void setNmeaSpeed(String value, long elapsedMs) {
        nmeaSpeed = value;
        nmeaSpeedElapsedMs = Math.max(0L, elapsedMs);
    }
    public synchronized String getFreshNmeaSpeed(long nowElapsedMs, long maxAgeMs) {
        return isFresh(nowElapsedMs, nmeaSpeedElapsedMs, maxAgeMs) ? nmeaSpeed : null;
    }

    public boolean isRawMeasurementsSupportKnown() { return rawMeasurementsSupportKnown; }
    public void setRawMeasurementsSupportKnown(boolean v) { rawMeasurementsSupportKnown = v; }
    public boolean isRawMeasurementsSupported() { return rawMeasurementsSupported; }
    public void setRawMeasurementsSupported(boolean v) { rawMeasurementsSupported = v; }
    public boolean isRawMeasurementsSubscribed() { return rawMeasurementsSubscribed; }
    public void setRawMeasurementsSubscribed(boolean v) { rawMeasurementsSubscribed = v; }
    public boolean isExpertPageVisible() { return expertPageVisible; }
    public void setExpertPageVisible(boolean v) { expertPageVisible = v; }
    public boolean isRawCsvRequested() { return rawCsvRequested; }
    public void setRawCsvRequested(boolean v) { rawCsvRequested = v; }
    public long getRawCsvGeneration() { return rawCsvGeneration; }
    public void setRawCsvGeneration(long v) { rawCsvGeneration = v; }
    public String getRawCsvStatus() { return rawCsvStatus; }
    public void setRawCsvStatus(String v) { rawCsvStatus = v == null ? "" : v; }
    public String getRawCsvPath() { return rawCsvPath; }
    public void setRawCsvPath(String v) { rawCsvPath = v; }
    public String getRawCsvError() { return rawCsvError; }
    public void setRawCsvError(String v) { rawCsvError = v; }
    public String getRawCsvDurabilityWarning() { return rawCsvDurabilityWarning; }
    public void setRawCsvDurabilityWarning(String v) { rawCsvDurabilityWarning = v; }
    public String getRawMeasurementsLastCallbackStatus() { return rawMeasurementsLastCallbackStatus; }
    public void setRawMeasurementsStatusLastCallback(String v) {
        rawMeasurementsLastCallbackStatus = v == null ? "" : v;
    }
    public int getRawCsvEventsReceived() { return rawCsvEventsReceived; }
    public int getRawCsvRowsQueued() { return rawCsvRowsQueued; }
    public int getRawCsvRowsPending() { return rawCsvRowsPending; }
    public int getRawCsvRowsWritten() { return rawCsvRowsWritten; }
    public int getRawCsvRowsDropped() { return rawCsvRowsDropped; }
    public synchronized void setRawCsvCounters(int events, int queued, int pending,
            int written, int dropped) {
        rawCsvEventsReceived = Math.max(0, events);
        rawCsvRowsQueued = Math.max(0, queued);
        rawCsvRowsPending = Math.max(0, pending);
        rawCsvRowsWritten = Math.max(0, written);
        rawCsvRowsDropped = Math.max(0, dropped);
    }
    public String getRawMeasurementsPreview() { return rawMeasurementsPreview; }
    public void setRawMeasurementsPreview(String v) {
        rawMeasurementsPreview = v == null ? "" : v;
    }
    public synchronized void appendExpertNmeaLine(String line) {
        if (line == null) return;
        String normalized = line.trim();
        if (normalized.isEmpty()) return;
        expertNmeaLines.add(normalized);
        while (expertNmeaLines.size() > MAX_EXPERT_NMEA_LINES) {
            expertNmeaLines.remove(0);
        }
    }
    public synchronized String getExpertNmeaText() {
        StringBuilder out = new StringBuilder(expertNmeaLines.size() * 48);
        for (String line : expertNmeaLines) out.append(line).append('\n');
        return out.toString();
    }
    public synchronized void clearExpertNmeaLines() { expertNmeaLines.clear(); }

    /**
     * Remet les deux maxima à zéro.
     *
     * Le service relit ces valeurs à chaque callback GNSS : il compare le
     * maximum observé au champ courant. Comme la comparaison est
     * `if (v > max) max = v`, remettre à zéro suffit — le service repart
     * naturellement de la nouvelle valeur au callback suivant, sans avoir
     * besoin d'être notifié.
     */
    public void resetPeaks() {
        maxSatellitesSeen = 0;
        maxCn0Seen = 0f;
    }

    public int getMaxSatellitesSeen() { return maxSatellitesSeen; }
    public void setMaxSatellitesSeen(int v) { this.maxSatellitesSeen = v; }
    public float getMaxCn0Seen() { return maxCn0Seen; }
    public void setMaxCn0Seen(float v) { this.maxCn0Seen = v; }

    public boolean isSignalOk() { return signalOk; }
    public void setSignalOk(boolean v) { this.signalOk = v; }
    public long getFixAgeMs() { return fixAgeMs; }
    public void setFixAgeMs(long v) { this.fixAgeMs = v; }
    public long getLostForMs() { return lostForMs; }
    public void setLostForMs(long v) { this.lostForMs = v; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String v) { this.rejectReason = v; }

    public boolean isRecording() { return recording; }
    public void setRecording(boolean v) { this.recording = v; }
    public int getTrackPoints() { return trackPoints; }
    public void setTrackPoints(int v) { this.trackPoints = v; }
    public String getLastGpxFile() { return lastGpxFile; }
    public void setLastGpxFile(String v) { this.lastGpxFile = v; }
    public String getGpxError() { return gpxError; }
    public void setGpxError(String v) { this.gpxError = v; }
    public String getTrackingNotice() { return trackingNotice; }
    public void setTrackingNotice(String v) { this.trackingNotice = v; }
    public String getGpxDurabilityWarning() { return gpxDurabilityWarning; }
    public void setGpxDurabilityWarning(String v) { this.gpxDurabilityWarning = v; }
    public String getSessionNotice() { return sessionNotice; }
    public void setSessionNotice(String v) { this.sessionNotice = v; }

    public String getDestLabel() { return destLabel; }
    public void setDestLabel(String v) { this.destLabel = v; }
    public String getPublishStatus() { return publishStatus; }
    public void setPublishStatus(String v) { this.publishStatus = v; }
    public String getPublishedName() { return publishedName; }
    public void setPublishedName(String v) { this.publishedName = v; }

    // --- Politique d'arrière-plan / écran (v5) ---

    public BackgroundPolicy.Policy getPolicy() { return policy; }
    public void setPolicy(BackgroundPolicy.Policy p) {
        this.policy = p != null ? p : BackgroundPolicy.Policy.CONTINUE;
    }

    public boolean isScreenOn() { return screenOn; }
    public void setScreenOn(boolean v) { this.screenOn = v; }
    public boolean isScreenStateKnown() { return screenStateKnown; }
    public void setScreenStateKnown(boolean v) { this.screenStateKnown = v; }
    public boolean isSuspended() { return suspended; }
    public void setSuspended(boolean v) { this.suspended = v; }
    public int getGpxSegment() { return gpxSegment; }
    public void setGpxSegment(int v) { this.gpxSegment = v; }
}
