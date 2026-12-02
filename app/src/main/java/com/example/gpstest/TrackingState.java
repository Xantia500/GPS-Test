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
            boolean validAltitude = GnssAltitudePolicy.isValidAltitudeValue(altitude);
            this.altitude = validAltitude ? altitude : Double.NaN;
            this.accuracy = accuracy;
            this.speedMps = speedMps;
            this.bearingDeg = bearingDeg;
            // Défense en profondeur : l'indicateur ne peut pas annoncer une
            // mesure verticale actuelle si la valeur stockée est non finie ou
            // hors des bornes d'altitude retenues par le projet.
            this.hasAltitudeFix = hasAltitudeFix && validAltitude;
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

    /** Instantané immuable des champs issus d'une seule phrase NMEA GGA. */
    public static final class GgaSnapshot {
        public final int fixQuality;
        public final String qualityLabel;
        public final int satellitesReported;
        public final double hdop;
        public final long elapsedMs;

        private GgaSnapshot(int fixQuality, String qualityLabel, int satellitesReported,
                            double hdop, long elapsedMs) {
            this.fixQuality = fixQuality >= 0 && fixQuality <= 9 ? fixQuality : -1;
            this.qualityLabel = qualityLabel;
            this.satellitesReported = Math.max(0, Math.min(99, satellitesReported));
            this.hdop = Double.isFinite(hdop) && hdop >= 0.0 ? hdop : Double.NaN;
            this.elapsedMs = Math.max(0L, elapsedMs);
        }

        private static GgaSnapshot empty() {
            return new GgaSnapshot(-1, null, 0, Double.NaN, 0L);
        }

        public boolean isFresh(long nowElapsedMs, long maxAgeMs) {
            return elapsedMs > 0L && nowElapsedMs >= elapsedMs
                    && maxAgeMs >= 0L && nowElapsedMs - elapsedMs <= maxAgeMs;
        }

        public String freshQualityLabel(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? qualityLabel : null;
        }

        public double freshHdop(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? hdop : Double.NaN;
        }
    }

    /**
     * Instantané d'un unique GnssStatus.Callback. La liste est copiée et
     * non modifiable ; chaque compteur, C/N0, DOP géométrique et date décrit
     * le même statut Android. Les capacités officielles de bandes restent
     * séparées car elles ne proviennent pas nécessairement de ce callback.
     */
    public static final class SatelliteSnapshot {
        public final List<SatInfo> satellites;
        public final int seen;
        public final int used;
        public final int activeConstellations;
        public final float bestCn0;
        public final String bandCounters;
        public final DopCalculator.Dop calculatedDop;
        public final long elapsedMs;

        private SatelliteSnapshot(List<SatInfo> satellites, int seen, int used,
                                  int activeConstellations, float bestCn0,
                                  String bandCounters, DopCalculator.Dop calculatedDop,
                                  long elapsedMs) {
            ArrayList<SatInfo> copy = new ArrayList<>();
            if (satellites != null) {
                for (SatInfo satellite : satellites) if (satellite != null) copy.add(satellite);
            }
            this.satellites = Collections.unmodifiableList(copy);
            this.seen = Math.max(0, seen);
            this.used = Math.max(0, Math.min(this.seen, used));
            this.activeConstellations = Math.max(0, activeConstellations);
            this.bestCn0 = Float.isFinite(bestCn0) && bestCn0 >= 0f ? bestCn0 : 0f;
            this.bandCounters = bandCounters;
            this.calculatedDop = calculatedDop;
            this.elapsedMs = Math.max(0L, elapsedMs);
        }

        private static SatelliteSnapshot empty() {
            return new SatelliteSnapshot(Collections.emptyList(), 0, 0, 0,
                    0f, null, null, 0L);
        }

        public boolean isFresh(long nowElapsedMs, long maxAgeMs) {
            return elapsedMs > 0L && nowElapsedMs >= elapsedMs
                    && maxAgeMs >= 0L && nowElapsedMs - elapsedMs <= maxAgeMs;
        }

        public DopCalculator.Dop freshCalculatedDop(long nowElapsedMs, long maxAgeMs) {
            return isFresh(nowElapsedMs, maxAgeMs) ? calculatedDop : null;
        }
    }

    /** État cohérent des abonnements principaux et du canal de mesures brutes. */
    public static final class GnssSubscriptionSnapshot {
        public final long generation;
        public final boolean locationSubscribed;
        public final boolean satelliteStatusSubscribed;
        public final boolean nmeaSubscribed;
        public final boolean rawMeasurementsSubscribed;
        public final boolean callbacksEnabled;
        public final boolean suspended;
        public final int attemptCount;
        public final long lastAttemptElapsedMs;
        public final long nextRetryElapsedMs;
        public final long requestedLocationIntervalMs;
        public final long locationSubscriptionSinceElapsedMs;
        public final long nextRawMeasurementsRetryElapsedMs;

        private GnssSubscriptionSnapshot(long generation, boolean locationSubscribed,
                                         boolean satelliteStatusSubscribed, boolean nmeaSubscribed,
                                         boolean rawMeasurementsSubscribed, boolean callbacksEnabled,
                                         boolean suspended, int attemptCount,
                                         long lastAttemptElapsedMs, long nextRetryElapsedMs,
                                         long requestedLocationIntervalMs,
                                         long locationSubscriptionSinceElapsedMs,
                                         long nextRawMeasurementsRetryElapsedMs) {
            this.generation = Math.max(0L, generation);
            this.locationSubscribed = locationSubscribed;
            this.satelliteStatusSubscribed = satelliteStatusSubscribed;
            this.nmeaSubscribed = nmeaSubscribed;
            this.rawMeasurementsSubscribed = rawMeasurementsSubscribed;
            this.callbacksEnabled = callbacksEnabled;
            this.suspended = suspended;
            this.attemptCount = Math.max(0, attemptCount);
            this.lastAttemptElapsedMs = Math.max(0L, lastAttemptElapsedMs);
            this.nextRetryElapsedMs = Math.max(0L, nextRetryElapsedMs);
            this.requestedLocationIntervalMs = Math.max(0L, requestedLocationIntervalMs);
            this.locationSubscriptionSinceElapsedMs = Math.max(0L, locationSubscriptionSinceElapsedMs);
            this.nextRawMeasurementsRetryElapsedMs = Math.max(0L, nextRawMeasurementsRetryElapsedMs);
        }

        private static GnssSubscriptionSnapshot empty() {
            return new GnssSubscriptionSnapshot(0L, false, false, false,
                    false, false, false, 0, 0L, 0L, 0L, 0L, 0L);
        }

        public boolean coreComplete() {
            return locationSubscribed && satelliteStatusSubscribed && nmeaSubscribed;
        }

        public boolean retryPending(long nowElapsedMs) {
            return nextRetryElapsedMs > 0L && nowElapsedMs < nextRetryElapsedMs;
        }
    }

    /**
     * Télémétrie d'observation des callbacks. Les intervalles sont calculés
     * exclusivement avec elapsedRealtime ; ils décrivent l'espacement des
     * callbacks reçus par l'application, pas la latence interne du chipset.
     */
    public static final class GnssCallbackDiagnosticsSnapshot {
        public final long locationCount, satelliteCount, nmeaCount, measurementCount;
        public final long lastLocationElapsedMs, lastSatelliteElapsedMs;
        public final long lastNmeaElapsedMs, lastMeasurementElapsedMs;
        public final long lastLocationIntervalMs, lastSatelliteIntervalMs;
        public final long lastNmeaIntervalMs, lastMeasurementIntervalMs;
        public final long maxLocationIntervalMs, maxSatelliteIntervalMs;
        public final long maxNmeaIntervalMs, maxMeasurementIntervalMs;
        /** Âge du fix Location à son arrivée, calculé sur elapsedRealtimeNanos. */
        public final long lastLocationFixAgeMs, maxLocationFixAgeMs;
        /** Durées de traitement locales ; elles ne mesurent pas la latence du chipset. */
        public final long lastLocationProcessingNanos, maxLocationProcessingNanos;
        public final long lastSatelliteProcessingNanos, maxSatelliteProcessingNanos;
        public final long lastNmeaProcessingNanos, maxNmeaProcessingNanos;
        public final long lastMeasurementProcessingNanos, maxMeasurementProcessingNanos;

        private GnssCallbackDiagnosticsSnapshot(long locationCount, long satelliteCount,
                                                long nmeaCount, long measurementCount,
                                                long lastLocationElapsedMs, long lastSatelliteElapsedMs,
                                                long lastNmeaElapsedMs, long lastMeasurementElapsedMs,
                                                long lastLocationIntervalMs, long lastSatelliteIntervalMs,
                                                long lastNmeaIntervalMs, long lastMeasurementIntervalMs,
                                                long maxLocationIntervalMs, long maxSatelliteIntervalMs,
                                                long maxNmeaIntervalMs, long maxMeasurementIntervalMs,
                                                long lastLocationFixAgeMs, long maxLocationFixAgeMs,
                                                long lastLocationProcessingNanos, long maxLocationProcessingNanos,
                                                long lastSatelliteProcessingNanos, long maxSatelliteProcessingNanos,
                                                long lastNmeaProcessingNanos, long maxNmeaProcessingNanos,
                                                long lastMeasurementProcessingNanos, long maxMeasurementProcessingNanos) {
            this.locationCount = locationCount;
            this.satelliteCount = satelliteCount;
            this.nmeaCount = nmeaCount;
            this.measurementCount = measurementCount;
            this.lastLocationElapsedMs = lastLocationElapsedMs;
            this.lastSatelliteElapsedMs = lastSatelliteElapsedMs;
            this.lastNmeaElapsedMs = lastNmeaElapsedMs;
            this.lastMeasurementElapsedMs = lastMeasurementElapsedMs;
            this.lastLocationIntervalMs = lastLocationIntervalMs;
            this.lastSatelliteIntervalMs = lastSatelliteIntervalMs;
            this.lastNmeaIntervalMs = lastNmeaIntervalMs;
            this.lastMeasurementIntervalMs = lastMeasurementIntervalMs;
            this.maxLocationIntervalMs = maxLocationIntervalMs;
            this.maxSatelliteIntervalMs = maxSatelliteIntervalMs;
            this.maxNmeaIntervalMs = maxNmeaIntervalMs;
            this.maxMeasurementIntervalMs = maxMeasurementIntervalMs;
            this.lastLocationFixAgeMs = lastLocationFixAgeMs;
            this.maxLocationFixAgeMs = maxLocationFixAgeMs;
            this.lastLocationProcessingNanos = lastLocationProcessingNanos;
            this.maxLocationProcessingNanos = maxLocationProcessingNanos;
            this.lastSatelliteProcessingNanos = lastSatelliteProcessingNanos;
            this.maxSatelliteProcessingNanos = maxSatelliteProcessingNanos;
            this.lastNmeaProcessingNanos = lastNmeaProcessingNanos;
            this.maxNmeaProcessingNanos = maxNmeaProcessingNanos;
            this.lastMeasurementProcessingNanos = lastMeasurementProcessingNanos;
            this.maxMeasurementProcessingNanos = maxMeasurementProcessingNanos;
        }

        private static GnssCallbackDiagnosticsSnapshot empty() {
            return new GnssCallbackDiagnosticsSnapshot(0, 0, 0, 0,
                    0, 0, 0, 0, -1, -1, -1, -1, 0, 0, 0, 0,
                    -1, 0, -1, 0, -1, 0, -1, 0, -1, 0);
        }

        public static long ageMs(long nowElapsedMs, long lastElapsedMs) {
            return lastElapsedMs > 0L && nowElapsedMs >= lastElapsedMs
                    ? nowElapsedMs - lastElapsedMs : -1L;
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
        boolean candidateUsable = replaceAltitude && hasAltitudeFix
                && GnssAltitudePolicy.isValidAltitudeValue(altitudeCandidate);
        double retainedAltitude = candidateUsable ? altitudeCandidate : current.altitude;
        position = new PositionSnapshot(true, latitude, longitude, retainedAltitude,
                accuracy, speedMps, bearingDeg, candidateUsable);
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
    private volatile SatelliteSnapshot satelliteSnapshot = SatelliteSnapshot.empty();
    /** Constellations DISTINCTES ayant au moins un satellite utilisé sont dans le snapshot. */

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
    private volatile String bandSupport = null;

    // ------------------------------------------------------------------
    // DOP
    // ------------------------------------------------------------------
    /** Publication atomique des valeurs et de l'horodatage issus d'une trame GSA. */
    private volatile ReceiverDopSnapshot receiverDop = ReceiverDopSnapshot.empty();
    /** Groupe atomique qualité/HDOP/nombre annoncé et date d'une phrase GGA. */
    private volatile GgaSnapshot ggaSnapshot = GgaSnapshot.empty();
    private volatile String nmeaGnsSummary = null;
    private volatile long nmeaGnsSummaryElapsedMs = 0L;
    private volatile String nmeaGstSummary = null;
    private volatile long nmeaGstSummaryElapsedMs = 0L;

    // ------------------------------------------------------------------
    // Cycle de vie GNSS et diagnostics des callbacks
    // ------------------------------------------------------------------
    private volatile GnssSubscriptionSnapshot gnssSubscriptionSnapshot =
            GnssSubscriptionSnapshot.empty();
    private volatile GnssCallbackDiagnosticsSnapshot gnssCallbackDiagnosticsSnapshot =
            GnssCallbackDiagnosticsSnapshot.empty();
    private volatile FixQuality.TrackerSnapshot fixQualitySnapshot =
            new FixQuality.Tracker().snapshot(0L);
    private volatile GnssEventPipeline.Snapshot gnssPipelineSnapshot =
            GnssEventPipeline.Snapshot.empty();
    private long locationCallbackCount, satelliteCallbackCount, nmeaCallbackCount;
    private long measurementCallbackCount;
    private long previousLocationCallbackElapsedMs, previousSatelliteCallbackElapsedMs;
    private long previousNmeaCallbackElapsedMs, previousMeasurementCallbackElapsedMs;
    private long lastLocationCallbackIntervalMs = -1L, lastSatelliteCallbackIntervalMs = -1L;
    private long lastNmeaCallbackIntervalMs = -1L, lastMeasurementCallbackIntervalMs = -1L;
    private long maxLocationCallbackIntervalMs, maxSatelliteCallbackIntervalMs;
    private long maxNmeaCallbackIntervalMs, maxMeasurementCallbackIntervalMs;
    private long lastLocationFixAgeMs = -1L, maxLocationFixAgeMs;
    private long lastLocationProcessingNanos = -1L, maxLocationProcessingNanos;
    private long lastSatelliteProcessingNanos = -1L, maxSatelliteProcessingNanos;
    private long lastNmeaProcessingNanos = -1L, maxNmeaProcessingNanos;
    private long lastMeasurementProcessingNanos = -1L, maxMeasurementProcessingNanos;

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
    private volatile long rawCsvEventsReceived = 0L;
    private volatile long rawCsvRowsQueued = 0L;
    private volatile int rawCsvRowsPending = 0;
    private volatile int rawCsvMaxRowsPending = 0;
    private volatile long rawCsvRowsWritten = 0L;
    private volatile long rawCsvRowsSyncConfirmed = 0L;
    private volatile long rawCsvRowsDropped = 0L;
    private volatile long rawCsvOversizedRowsDropped = 0L;
    private volatile long rawCsvLastQueueDelayNanos = -1L;
    private volatile long rawCsvMaxQueueDelayNanos = 0L;
    private volatile long rawCsvFlushCount = 0L;
    private volatile long rawCsvLastFlushDurationNanos = -1L;
    private volatile long rawCsvMaxFlushDurationNanos = 0L;
    private volatile long rawCsvSyncAttempts = 0L;
    private volatile long rawCsvSyncFailures = 0L;
    private volatile long rawCsvLastSyncDurationNanos = -1L;
    private volatile long rawCsvMaxSyncDurationNanos = 0L;
    private volatile String rawMeasurementsPreview = "";
    private final List<String> expertNmeaLines = new ArrayList<>();
    private int expertNmeaCharacters = 0;
    private long expertNmeaLinesTruncated = 0L;
    private long expertNmeaLinesEvicted = 0L;
    private static final int MAX_EXPERT_NMEA_LINES = 200;
    private static final int MAX_EXPERT_NMEA_LINE_CHARS = 1024;
    private static final int MAX_EXPERT_NMEA_TOTAL_CHARS = 32 * 1024;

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
    /** Diagnostic SHA-256 du segment GPX courant/le plus récent, sans identité de fichier. */
    private volatile GpxDigestPerformanceSnapshot gpxDigestPerformanceSnapshot =
            GpxDigestPerformanceSnapshot.empty();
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

    /**
     * Notifie synchroniquement les listeners sur le thread appelant.
     * Tout producteur asynchrone doit dispatcher sur le thread principal
     * avant cet appel si les listeners peuvent manipuler des vues Android.
     */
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
        resetSatelliteSnapshot();
        // Invalide aussi les tâches I/O d'une session précédente. Un segment
        // peut terminer sa fermeture asynchrone après le redémarrage du suivi ;
        // son epoch ancien l'empêche alors de modifier les nouveaux compteurs.
        resetTrackCountersAndGetEpoch();
        gpxDurabilityWarning = null;
        gpxDigestPerformanceSnapshot = GpxDigestPerformanceSnapshot.empty();
        trackingNotice = null;
        // L'instantané vide remet également hasAltitudeFix à false.
        modeReject = null;
        cleanResult = null;
        resetReceiverDopSnapshot();
        resetGgaSnapshot();
        resetGnssCallbackDiagnostics();
        gnssSubscriptionSnapshot = GnssSubscriptionSnapshot.empty();
        fixQualitySnapshot = new FixQuality.Tracker().snapshot(0L);
        gnssPipelineSnapshot = GnssEventPipeline.Snapshot.empty();
        synchronized (this) {
            expertNmeaLines.clear();
            expertNmeaCharacters = 0;
            expertNmeaLinesTruncated = 0L;
            expertNmeaLinesEvicted = 0L;
        }
        rawCsvEventsReceived = rawCsvRowsQueued = rawCsvRowsWritten = rawCsvRowsSyncConfirmed
                = rawCsvRowsDropped = 0L;
        rawCsvRowsPending = 0;
        rawCsvMaxRowsPending = 0;
        rawCsvOversizedRowsDropped = 0L;
        rawCsvLastQueueDelayNanos = rawCsvLastFlushDurationNanos = rawCsvLastSyncDurationNanos = -1L;
        rawCsvMaxQueueDelayNanos = rawCsvFlushCount = rawCsvMaxFlushDurationNanos = 0L;
        rawCsvSyncAttempts = rawCsvSyncFailures = rawCsvMaxSyncDurationNanos = 0L;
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

    /** Capture atomique de la liste et de toutes les statistiques du même callback. */
    public SatelliteSnapshot snapshotSatelliteStatus() {
        return satelliteSnapshot;
    }

    /** Compatibilité : renvoie une copie modifiable de la liste du dernier statut. */
    public List<SatInfo> snapshotSatellites() {
        return new ArrayList<>(satelliteSnapshot.satellites);
    }

    /**
     * Publication unique d'un GnssStatus et des dérivés calculés depuis sa
     * liste. Les compteurs et le DOP ne peuvent plus provenir de callbacks
     * différents au moment d'un rendu ou d'une décision de fix.
     */
    public synchronized void publishSatelliteStatus(List<SatInfo> newList, int seen,
                                                     int used, int activeConstellations,
                                                     float bestCn0, String bandCounters,
                                                     DopCalculator.Dop calculatedDop,
                                                     long elapsedMs) {
        satelliteSnapshot = new SatelliteSnapshot(newList, seen, used,
                activeConstellations, bestCn0, bandCounters, calculatedDop, elapsedMs);
    }

    /** Compatibilité historique, à ne pas employer pour publier un statut GNSS complet. */
    public synchronized void replaceSatellites(List<SatInfo> newList) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(newList, current.seen, current.used,
                current.activeConstellations, current.bestCn0, current.bandCounters,
                current.calculatedDop, current.elapsedMs);
    }

    private synchronized void resetSatelliteSnapshot() {
        satelliteSnapshot = SatelliteSnapshot.empty();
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

    public int getSatellitesSeen() { return satelliteSnapshot.seen; }
    public synchronized void setSatellitesSeen(int v) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, v, current.used,
                current.activeConstellations, current.bestCn0, current.bandCounters,
                current.calculatedDop, current.elapsedMs);
    }
    public int getSatellitesUsed() { return satelliteSnapshot.used; }
    public int getActiveConstellations() { return satelliteSnapshot.activeConstellations; }
    public synchronized void setActiveConstellations(int v) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, current.seen, current.used,
                v, current.bestCn0, current.bandCounters, current.calculatedDop, current.elapsedMs);
    }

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
    public synchronized void setSatellitesUsed(int v) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, current.seen, v,
                current.activeConstellations, current.bestCn0, current.bandCounters,
                current.calculatedDop, current.elapsedMs);
    }
    public float getMaxCn0() { return satelliteSnapshot.bestCn0; }
    public synchronized void setMaxCn0(float v) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, current.seen, current.used,
                current.activeConstellations, v, current.bandCounters,
                current.calculatedDop, current.elapsedMs);
    }
    public String getBandCounters() { return satelliteSnapshot.bandCounters; }
    public synchronized void setBandCounters(String v) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, current.seen, current.used,
                current.activeConstellations, current.bestCn0, v,
                current.calculatedDop, current.elapsedMs);
    }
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
    /** Capture atomique des champs qualité/HDOP/nombre annoncé issus d'une GGA. */
    public GgaSnapshot snapshotGga() { return ggaSnapshot; }

    public synchronized void setGgaSnapshot(int quality, String qualityLabel,
                                            int satellitesReported, double hdop,
                                            long elapsedMs) {
        ggaSnapshot = new GgaSnapshot(quality, qualityLabel, satellitesReported,
                hdop, elapsedMs);
    }

    private synchronized void resetGgaSnapshot() {
        ggaSnapshot = GgaSnapshot.empty();
    }

    /** Compatibilité historique : mise à jour isolée sans prétendre changer de trame source. */
    public synchronized void setGgaHdop(double value, long elapsedMs) {
        GgaSnapshot current = ggaSnapshot;
        // Un setter isolé ne doit pas dater artificiellement les champs frères.
        ggaSnapshot = new GgaSnapshot(current.fixQuality, current.qualityLabel,
                current.satellitesReported, value, 0L);
    }
    public synchronized double getFreshGgaHdop(long nowElapsedMs, long maxAgeMs) {
        return ggaSnapshot.freshHdop(nowElapsedMs, maxAgeMs);
    }
    public int getFreshNmeaFixType(long nowElapsedMs, long maxAgeMs) {
        return receiverDop.freshFixType(nowElapsedMs, maxAgeMs);
    }
    private static boolean isFresh(long now, long sample, long maxAge) {
        return sample > 0L && now >= sample && maxAge >= 0L && now - sample <= maxAge;
    }

    /** Compatibilité ancienne ; les chemins de production publient setGgaSnapshot(). */
    public synchronized String getFixQuality() { return ggaSnapshot.qualityLabel; }
    public synchronized void setFixQuality(String v) {
        GgaSnapshot current = ggaSnapshot;
        ggaSnapshot = new GgaSnapshot(current.fixQuality, v,
                current.satellitesReported, current.hdop, 0L);
    }
    public synchronized void setFixQuality(String value, long elapsedMs) {
        GgaSnapshot current = ggaSnapshot;
        // Seule setGgaSnapshot() certifie qu'ils proviennent d'une même GGA.
        ggaSnapshot = new GgaSnapshot(current.fixQuality, value,
                current.satellitesReported, current.hdop, 0L);
    }
    public synchronized String getFreshFixQuality(long nowElapsedMs, long maxAgeMs) {
        return ggaSnapshot.freshQualityLabel(nowElapsedMs, maxAgeMs);
    }
    public DopCalculator.Dop getCalcDop() { return satelliteSnapshot.calculatedDop; }
    public synchronized void setCalcDop(DopCalculator.Dop v) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, current.seen,
                current.used, current.activeConstellations, current.bestCn0,
                current.bandCounters, v, current.elapsedMs);
    }
    public synchronized void setCalcDop(DopCalculator.Dop v, long elapsedMs) {
        SatelliteSnapshot current = satelliteSnapshot;
        satelliteSnapshot = new SatelliteSnapshot(current.satellites, current.seen,
                current.used, current.activeConstellations, current.bestCn0,
                current.bandCounters, v, elapsedMs);
    }
    public DopCalculator.Dop getFreshCalcDop(long nowElapsedMs, long maxAgeMs) {
        return satelliteSnapshot.freshCalculatedDop(nowElapsedMs, maxAgeMs);
    }

    /** Publie en une référence les états d'abonnement et le prochain retry. */
    public void setGnssSubscriptionSnapshot(long generation, boolean locationSubscribed,
                                            boolean satelliteStatusSubscribed,
                                            boolean nmeaSubscribed, boolean rawMeasurementsSubscribed,
                                            boolean callbacksEnabled, boolean suspended,
                                            int attemptCount, long lastAttemptElapsedMs,
                                            long nextRetryElapsedMs,
                                            long requestedLocationIntervalMs,
                                            long locationSubscriptionSinceElapsedMs,
                                            long nextRawMeasurementsRetryElapsedMs) {
        gnssSubscriptionSnapshot = new GnssSubscriptionSnapshot(generation,
                locationSubscribed, satelliteStatusSubscribed, nmeaSubscribed,
                rawMeasurementsSubscribed, callbacksEnabled, suspended,
                attemptCount, lastAttemptElapsedMs, nextRetryElapsedMs,
                requestedLocationIntervalMs, locationSubscriptionSinceElapsedMs,
                nextRawMeasurementsRetryElapsedMs);
    }

    public GnssSubscriptionSnapshot snapshotGnssSubscriptions() {
        return gnssSubscriptionSnapshot;
    }

    public GnssCallbackDiagnosticsSnapshot snapshotGnssCallbackDiagnostics() {
        return gnssCallbackDiagnosticsSnapshot;
    }

    /** Publie en une seule référence l'état de transition du moteur de fix. */
    public void setFixQualitySnapshot(FixQuality.TrackerSnapshot snapshot) {
        if (snapshot != null) fixQualitySnapshot = snapshot;
    }

    public FixQuality.TrackerSnapshot snapshotFixQuality() {
        return fixQualitySnapshot;
    }

    /** Dernière télémétrie de la FIFO GNSS, y compris les refus de surcharge. */
    public void setGnssPipelineSnapshot(GnssEventPipeline.Snapshot snapshot) {
        if (snapshot != null) gnssPipelineSnapshot = snapshot;
    }

    public GnssEventPipeline.Snapshot snapshotGnssPipeline() {
        return gnssPipelineSnapshot;
    }

    public synchronized void recordLocationCallback(long elapsedMs) {
        recordLocationCallback(elapsedMs, -1L);
    }

    public synchronized void recordLocationCallback(long elapsedMs, long fixAgeMs) {
        locationCallbackCount++;
        lastLocationCallbackIntervalMs = interval(previousLocationCallbackElapsedMs, elapsedMs);
        if (lastLocationCallbackIntervalMs >= 0L) {
            maxLocationCallbackIntervalMs = Math.max(maxLocationCallbackIntervalMs,
                    lastLocationCallbackIntervalMs);
        }
        previousLocationCallbackElapsedMs = monotonicMaximum(previousLocationCallbackElapsedMs, elapsedMs);
        lastLocationFixAgeMs = fixAgeMs >= 0L ? fixAgeMs : -1L;
        if (fixAgeMs >= 0L) maxLocationFixAgeMs = Math.max(maxLocationFixAgeMs, fixAgeMs);
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordSatelliteCallback(long elapsedMs) {
        satelliteCallbackCount++;
        lastSatelliteCallbackIntervalMs = interval(previousSatelliteCallbackElapsedMs, elapsedMs);
        if (lastSatelliteCallbackIntervalMs >= 0L) {
            maxSatelliteCallbackIntervalMs = Math.max(maxSatelliteCallbackIntervalMs,
                    lastSatelliteCallbackIntervalMs);
        }
        previousSatelliteCallbackElapsedMs = monotonicMaximum(previousSatelliteCallbackElapsedMs, elapsedMs);
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordNmeaCallback(long elapsedMs) {
        nmeaCallbackCount++;
        lastNmeaCallbackIntervalMs = interval(previousNmeaCallbackElapsedMs, elapsedMs);
        if (lastNmeaCallbackIntervalMs >= 0L) {
            maxNmeaCallbackIntervalMs = Math.max(maxNmeaCallbackIntervalMs,
                    lastNmeaCallbackIntervalMs);
        }
        previousNmeaCallbackElapsedMs = monotonicMaximum(previousNmeaCallbackElapsedMs, elapsedMs);
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordMeasurementCallback(long elapsedMs) {
        measurementCallbackCount++;
        lastMeasurementCallbackIntervalMs = interval(previousMeasurementCallbackElapsedMs, elapsedMs);
        if (lastMeasurementCallbackIntervalMs >= 0L) {
            maxMeasurementCallbackIntervalMs = Math.max(maxMeasurementCallbackIntervalMs,
                    lastMeasurementCallbackIntervalMs);
        }
        previousMeasurementCallbackElapsedMs = monotonicMaximum(previousMeasurementCallbackElapsedMs, elapsedMs);
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordLocationProcessingDuration(long durationNanos) {
        lastLocationProcessingNanos = validDuration(durationNanos);
        if (lastLocationProcessingNanos >= 0L) {
            maxLocationProcessingNanos = Math.max(maxLocationProcessingNanos, lastLocationProcessingNanos);
        }
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordSatelliteProcessingDuration(long durationNanos) {
        lastSatelliteProcessingNanos = validDuration(durationNanos);
        if (lastSatelliteProcessingNanos >= 0L) {
            maxSatelliteProcessingNanos = Math.max(maxSatelliteProcessingNanos, lastSatelliteProcessingNanos);
        }
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordNmeaProcessingDuration(long durationNanos) {
        lastNmeaProcessingNanos = validDuration(durationNanos);
        if (lastNmeaProcessingNanos >= 0L) {
            maxNmeaProcessingNanos = Math.max(maxNmeaProcessingNanos, lastNmeaProcessingNanos);
        }
        publishGnssCallbackDiagnostics();
    }

    public synchronized void recordMeasurementProcessingDuration(long durationNanos) {
        lastMeasurementProcessingNanos = validDuration(durationNanos);
        if (lastMeasurementProcessingNanos >= 0L) {
            maxMeasurementProcessingNanos = Math.max(maxMeasurementProcessingNanos, lastMeasurementProcessingNanos);
        }
        publishGnssCallbackDiagnostics();
    }

    private static long validDuration(long durationNanos) {
        return durationNanos >= 0L ? durationNanos : -1L;
    }

    private static long interval(long previousElapsedMs, long currentElapsedMs) {
        return previousElapsedMs > 0L && currentElapsedMs >= previousElapsedMs
                ? currentElapsedMs - previousElapsedMs : -1L;
    }

    private static long monotonicMaximum(long previousElapsedMs, long currentElapsedMs) {
        return currentElapsedMs >= previousElapsedMs
                ? Math.max(0L, currentElapsedMs) : previousElapsedMs;
    }

    private void publishGnssCallbackDiagnostics() {
        gnssCallbackDiagnosticsSnapshot = new GnssCallbackDiagnosticsSnapshot(
                locationCallbackCount, satelliteCallbackCount, nmeaCallbackCount,
                measurementCallbackCount, previousLocationCallbackElapsedMs,
                previousSatelliteCallbackElapsedMs, previousNmeaCallbackElapsedMs,
                previousMeasurementCallbackElapsedMs, lastLocationCallbackIntervalMs,
                lastSatelliteCallbackIntervalMs, lastNmeaCallbackIntervalMs,
                lastMeasurementCallbackIntervalMs, maxLocationCallbackIntervalMs,
                maxSatelliteCallbackIntervalMs, maxNmeaCallbackIntervalMs,
                maxMeasurementCallbackIntervalMs, lastLocationFixAgeMs, maxLocationFixAgeMs,
                lastLocationProcessingNanos, maxLocationProcessingNanos,
                lastSatelliteProcessingNanos, maxSatelliteProcessingNanos,
                lastNmeaProcessingNanos, maxNmeaProcessingNanos,
                lastMeasurementProcessingNanos, maxMeasurementProcessingNanos);
    }

    private synchronized void resetGnssCallbackDiagnostics() {
        locationCallbackCount = satelliteCallbackCount = nmeaCallbackCount = 0L;
        measurementCallbackCount = 0L;
        previousLocationCallbackElapsedMs = previousSatelliteCallbackElapsedMs = 0L;
        previousNmeaCallbackElapsedMs = previousMeasurementCallbackElapsedMs = 0L;
        lastLocationCallbackIntervalMs = lastSatelliteCallbackIntervalMs = -1L;
        lastNmeaCallbackIntervalMs = lastMeasurementCallbackIntervalMs = -1L;
        maxLocationCallbackIntervalMs = maxSatelliteCallbackIntervalMs = 0L;
        maxNmeaCallbackIntervalMs = maxMeasurementCallbackIntervalMs = 0L;
        lastLocationFixAgeMs = -1L;
        maxLocationFixAgeMs = 0L;
        lastLocationProcessingNanos = lastSatelliteProcessingNanos = -1L;
        lastNmeaProcessingNanos = lastMeasurementProcessingNanos = -1L;
        maxLocationProcessingNanos = maxSatelliteProcessingNanos = 0L;
        maxNmeaProcessingNanos = maxMeasurementProcessingNanos = 0L;
        gnssCallbackDiagnosticsSnapshot = GnssCallbackDiagnosticsSnapshot.empty();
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
    public long getRawCsvEventsReceived() { return rawCsvEventsReceived; }
    public long getRawCsvRowsQueued() { return rawCsvRowsQueued; }
    public int getRawCsvRowsPending() { return rawCsvRowsPending; }
    public int getRawCsvMaxRowsPending() { return rawCsvMaxRowsPending; }
    public long getRawCsvRowsWritten() { return rawCsvRowsWritten; }
    public long getRawCsvRowsSyncConfirmed() { return rawCsvRowsSyncConfirmed; }
    public long getRawCsvRowsDropped() { return rawCsvRowsDropped; }
    public long getRawCsvOversizedRowsDropped() { return rawCsvOversizedRowsDropped; }
    public long getRawCsvLastQueueDelayNanos() { return rawCsvLastQueueDelayNanos; }
    public long getRawCsvMaxQueueDelayNanos() { return rawCsvMaxQueueDelayNanos; }
    public long getRawCsvFlushCount() { return rawCsvFlushCount; }
    public long getRawCsvLastFlushDurationNanos() { return rawCsvLastFlushDurationNanos; }
    public long getRawCsvMaxFlushDurationNanos() { return rawCsvMaxFlushDurationNanos; }
    public long getRawCsvSyncAttempts() { return rawCsvSyncAttempts; }
    public long getRawCsvSyncFailures() { return rawCsvSyncFailures; }
    public long getRawCsvLastSyncDurationNanos() { return rawCsvLastSyncDurationNanos; }
    public long getRawCsvMaxSyncDurationNanos() { return rawCsvMaxSyncDurationNanos; }
    public synchronized void setRawCsvPerformanceMetrics(int maxRowsPending,
            long lastQueueDelayNanos, long maxQueueDelayNanos, long flushCount, long lastFlushDurationNanos,
            long maxFlushDurationNanos, long syncAttempts, long syncFailures,
            long lastSyncDurationNanos, long maxSyncDurationNanos) {
        rawCsvMaxRowsPending = Math.max(0, Math.min(RawMeasurementsCsvLogger.MAX_PENDING_ROWS, maxRowsPending));
        rawCsvLastQueueDelayNanos = Math.max(-1L, lastQueueDelayNanos);
        rawCsvMaxQueueDelayNanos = Math.max(0L, maxQueueDelayNanos);
        rawCsvFlushCount = Math.max(0L, flushCount);
        rawCsvLastFlushDurationNanos = Math.max(-1L, lastFlushDurationNanos);
        rawCsvMaxFlushDurationNanos = Math.max(0L, maxFlushDurationNanos);
        rawCsvSyncAttempts = Math.max(0L, syncAttempts);
        rawCsvSyncFailures = Math.min(rawCsvSyncAttempts, Math.max(0L, syncFailures));
        rawCsvLastSyncDurationNanos = Math.max(-1L, lastSyncDurationNanos);
        rawCsvMaxSyncDurationNanos = Math.max(0L, maxSyncDurationNanos);
    }
    public synchronized void setRawCsvCounters(long events, long queued, int pending,
            long written, long syncConfirmed, long dropped, long oversizedDropped) {
        rawCsvEventsReceived = Math.max(0L, events);
        rawCsvRowsQueued = Math.max(0L, queued);
        rawCsvRowsPending = Math.max(0, pending);
        rawCsvRowsWritten = Math.max(0L, written);
        rawCsvRowsSyncConfirmed = Math.min(rawCsvRowsWritten, Math.max(0L, syncConfirmed));
        rawCsvRowsDropped = Math.max(0L, dropped);
        rawCsvOversizedRowsDropped = Math.max(0L, oversizedDropped);
    }
    /** Compatibilité : les anciennes publications ne prouvent aucun sync des lignes. */
    public synchronized void setRawCsvCounters(long events, long queued, int pending,
            long written, long dropped, long oversizedDropped) {
        setRawCsvCounters(events, queued, pending, written, 0L, dropped, oversizedDropped);
    }
    /** Compatibilité pour les anciens appelants/test fixtures. */
    public synchronized void setRawCsvCounters(int events, int queued, int pending,
            int written, int dropped) {
        setRawCsvCounters((long) events, queued, pending, written, 0L, dropped, 0L);
    }
    public String getRawMeasurementsPreview() { return rawMeasurementsPreview; }
    public void setRawMeasurementsPreview(String v) {
        rawMeasurementsPreview = v == null ? "" : v;
    }
    public synchronized void appendExpertNmeaLine(String line) {
        if (line == null) return;
        String normalized = line.trim();
        if (normalized.isEmpty()) return;
        if (normalized.length() > MAX_EXPERT_NMEA_LINE_CHARS) {
            final String suffix = "… [trame tronquée pour l'affichage]";
            final int prefixLength = Math.max(0, MAX_EXPERT_NMEA_LINE_CHARS - suffix.length());
            normalized = normalized.substring(0, prefixLength) + suffix;
            expertNmeaLinesTruncated++;
        }
        expertNmeaLines.add(normalized);
        expertNmeaCharacters += normalized.length() + 1;
        while (expertNmeaLines.size() > MAX_EXPERT_NMEA_LINES
                || expertNmeaCharacters > MAX_EXPERT_NMEA_TOTAL_CHARS) {
            String removed = expertNmeaLines.remove(0);
            expertNmeaCharacters = Math.max(0, expertNmeaCharacters - removed.length() - 1);
            expertNmeaLinesEvicted++;
        }
    }
    public synchronized String getExpertNmeaText() {
        StringBuilder out = new StringBuilder(expertNmeaCharacters);
        for (String line : expertNmeaLines) out.append(line).append('\n');
        return out.toString();
    }
    public synchronized long getExpertNmeaLinesTruncated() { return expertNmeaLinesTruncated; }
    public synchronized long getExpertNmeaLinesEvicted() { return expertNmeaLinesEvicted; }
    public synchronized void clearExpertNmeaLines() {
        expertNmeaLines.clear();
        expertNmeaCharacters = 0;
        expertNmeaLinesTruncated = 0L;
        expertNmeaLinesEvicted = 0L;
    }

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
    public GpxDigestPerformanceSnapshot snapshotGpxDigestPerformance() {
        return gpxDigestPerformanceSnapshot;
    }
    public void setGpxDigestPerformanceSnapshot(GpxDigestPerformanceSnapshot snapshot) {
        gpxDigestPerformanceSnapshot = snapshot == null
                ? GpxDigestPerformanceSnapshot.empty() : snapshot;
    }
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
