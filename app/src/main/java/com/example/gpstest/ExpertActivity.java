package com.example.gpstest;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ScrollView;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Écran Expert GNSS.
 *
 * Important : cette Activity ne s'abonne plus directement aux capteurs.
 * Les abonnements GNSS/NMEA et l'enregistrement CSV appartiennent à
 * TrackingService. Quitter cet écran ne ferme donc pas un fichier en cours.
 */
public class ExpertActivity extends AppCompatActivity {

    private TextView tvHeader;
    private TextView tvMeasurements;
    private TextView tvNmea;
    private TextView tvClock7SegLabel;
    private SevenSegmentView clock7seg;
    private ScrollView scrollMeasurements;
    private ScrollView scrollNmea;
    private View panelMeasurements;
    private View panelNmea;
    private Button btnExpertTabMeasurements;
    private Button btnExpertTabNmea;
    private boolean expertDualPane;
    private int activeExpertPanel;
    private static final String STATE_EXPERT_PANEL = "expert_panel";
    private static final String STATE_MEASUREMENTS_SCROLL = "expert_measurements_scroll";
    private static final String STATE_NMEA_SCROLL = "expert_nmea_scroll";
    private Button btnLog;
    private Button btnClear;
    private Button btnSave;
    private Button btnNmeaClear;
    private CheckBox cbCsvTime;
    private CheckBox cbCsvSignal;
    private CheckBox cbCsvDoppler;
    private CheckBox cbCsvPhase;
    private CheckBox cbCsvNmea;
    private CheckBox cbFullTracking;

    private final TrackingState state = TrackingState.get();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final TrackingState.Listener stateListener = this::renderState;

    private final Runnable clockTicker = new Runnable() {
        @Override public void run() {
            if (clock7seg != null && !isFinishing() && !isDestroyed()) {
                SimpleDateFormat format = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE);
                format.setTimeZone(TimeZone.getDefault());
                clock7seg.setText(format.format(new Date()));
                // Les âges de réception doivent continuer à évoluer même si
                // le GNSS devient silencieux : rafraîchir le panneau Expert
                // à 1 Hz sans déplacer le lecteur dans son texte défilant.
                int previousMeasurementsY = scrollMeasurements != null
                        ? scrollMeasurements.getScrollY() : 0;
                int previousNmeaY = scrollNmea != null ? scrollNmea.getScrollY() : 0;
                renderState();
                if (scrollMeasurements != null) {
                    scrollMeasurements.post(() ->
                            scrollMeasurements.scrollTo(0, previousMeasurementsY));
                }
                if (scrollNmea != null) {
                    scrollNmea.post(() -> scrollNmea.scrollTo(0, previousNmeaY));
                }
                ui.postDelayed(this, 1000L);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTo(this, ThemeManager.read(this));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_expert);
        EdgeToEdge.apply(this);

        tvHeader = findViewById(R.id.tvExpertHeader);
        tvMeasurements = findViewById(R.id.tvMeasurements);
        tvNmea = findViewById(R.id.tvNmea);
        tvClock7SegLabel = findViewById(R.id.tvClock7Seg);
        clock7seg = findViewById(R.id.clock7seg);
        scrollMeasurements = findViewById(R.id.scrollMeasurements);
        scrollNmea = findViewById(R.id.scrollNmea);
        panelMeasurements = findViewById(R.id.panelMeasurements);
        panelNmea = findViewById(R.id.panelNmea);
        btnExpertTabMeasurements = findViewById(R.id.btnExpertTabMeasurements);
        btnExpertTabNmea = findViewById(R.id.btnExpertTabNmea);
        expertDualPane = getResources().getBoolean(R.bool.expert_dual_pane);
        btnLog = findViewById(R.id.btnLog);
        btnClear = findViewById(R.id.btnClear);
        btnSave = findViewById(R.id.btnSave);
        btnNmeaClear = findViewById(R.id.btnNmeaClear);
        cbCsvTime = findViewById(R.id.cbCsvTime);
        cbCsvSignal = findViewById(R.id.cbCsvSignal);
        cbCsvDoppler = findViewById(R.id.cbCsvDoppler);
        cbCsvPhase = findViewById(R.id.cbCsvPhase);
        cbCsvNmea = findViewById(R.id.cbCsvNmea);
        cbFullTracking = findViewById(R.id.cbFullTracking);

        tvClock7SegLabel.setText("Horloge 7 segments — " + TimeZone.getDefault().getID());

        // Les options sont lues depuis le même fichier de préférences que le
        // service. Elles sont figées pour chaque nouveau fichier CSV.
        cbCsvTime.setChecked(Prefs.readRawCsvTime(this));
        cbCsvSignal.setChecked(Prefs.readRawCsvSignal(this));
        cbCsvDoppler.setChecked(Prefs.readRawCsvDoppler(this));
        cbCsvPhase.setChecked(Prefs.readRawCsvPhase(this));
        cbCsvNmea.setChecked(Prefs.readRawCsvNmea(this));
        cbFullTracking.setChecked(Prefs.readRawFullTracking(this));
        cbFullTracking.setEnabled(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S);
        cbCsvTime.setOnCheckedChangeListener((button, checked) -> Prefs.writeRawCsvTime(this, checked));
        cbCsvSignal.setOnCheckedChangeListener((button, checked) -> Prefs.writeRawCsvSignal(this, checked));
        cbCsvDoppler.setOnCheckedChangeListener((button, checked) -> Prefs.writeRawCsvDoppler(this, checked));
        cbCsvPhase.setOnCheckedChangeListener((button, checked) -> Prefs.writeRawCsvPhase(this, checked));
        cbCsvNmea.setOnCheckedChangeListener((button, checked) -> Prefs.writeRawCsvNmea(this, checked));
        cbFullTracking.setOnCheckedChangeListener((button, checked) -> {
            Prefs.writeRawFullTracking(this, checked);
            TrackingService.refreshRawMeasurementsRequest(this);
            renderState();
        });

        btnLog.setOnClickListener(v -> toggleRawLogging());
        btnClear.setOnClickListener(v -> {
            state.setRawMeasurementsPreview("");
            renderState();
        });
        btnSave.setOnClickListener(v -> shareFinalizedCsv());
        btnNmeaClear.setOnClickListener(v -> {
            state.clearExpertNmeaLines();
            renderState();
        });
        btnExpertTabMeasurements.setOnClickListener(v -> showExpertPanel(0));
        btnExpertTabNmea.setOnClickListener(v -> showExpertPanel(1));

        if (expertDualPane) {
            btnExpertTabMeasurements.setVisibility(View.GONE);
            btnExpertTabNmea.setVisibility(View.GONE);
            panelMeasurements.setVisibility(View.VISIBLE);
            panelNmea.setVisibility(View.VISIBLE);
        } else {
            activeExpertPanel = savedInstanceState == null ? 0
                    : Math.max(0, Math.min(1, savedInstanceState.getInt(STATE_EXPERT_PANEL, 0)));
            showExpertPanel(activeExpertPanel);
        }
        if (savedInstanceState != null) {
            final int measurementsY = Math.max(0, savedInstanceState.getInt(STATE_MEASUREMENTS_SCROLL, 0));
            final int nmeaY = Math.max(0, savedInstanceState.getInt(STATE_NMEA_SCROLL, 0));
            scrollMeasurements.post(() -> scrollMeasurements.scrollTo(0, measurementsY));
            scrollNmea.post(() -> scrollNmea.scrollTo(0, nmeaY));
        }

        renderState();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt(STATE_EXPERT_PANEL, activeExpertPanel);
        outState.putInt(STATE_MEASUREMENTS_SCROLL,
                scrollMeasurements == null ? 0 : scrollMeasurements.getScrollY());
        outState.putInt(STATE_NMEA_SCROLL, scrollNmea == null ? 0 : scrollNmea.getScrollY());
        super.onSaveInstanceState(outState);
    }

    private void showExpertPanel(int panel) {
        activeExpertPanel = panel == 1 ? 1 : 0;
        if (expertDualPane || panelMeasurements == null || panelNmea == null) return;
        panelMeasurements.setVisibility(activeExpertPanel == 0 ? View.VISIBLE : View.GONE);
        panelNmea.setVisibility(activeExpertPanel == 1 ? View.VISIBLE : View.GONE);
        btnExpertTabMeasurements.setSelected(activeExpertPanel == 0);
        btnExpertTabNmea.setSelected(activeExpertPanel == 1);
        btnExpertTabMeasurements.setContentDescription(
                getString(R.string.expert_tab_accessibility, getString(R.string.section_measurements),
                        activeExpertPanel == 0 ? getString(R.string.accessibility_selected)
                                : getString(R.string.accessibility_not_selected)));
        btnExpertTabNmea.setContentDescription(
                getString(R.string.expert_tab_accessibility, getString(R.string.section_nmea),
                        activeExpertPanel == 1 ? getString(R.string.accessibility_selected)
                                : getString(R.string.accessibility_not_selected)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        state.addListener(stateListener);
        TrackingService.setExpertPageVisible(true);
        ui.removeCallbacks(clockTicker);
        ui.post(clockTicker);
        renderState();
    }

    @Override
    protected void onPause() {
        // Ne pas arrêter le CSV ici : l'écran Expert n'est plus propriétaire
        // du flux. Android peut suspendre la livraison des mesures brutes en
        // arrière-plan, mais le service conserve le journal et ses compteurs.
        ui.removeCallbacks(clockTicker);
        TrackingService.setExpertPageVisible(false);
        state.removeListener(stateListener);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(clockTicker);
        state.removeListener(stateListener);
        super.onDestroy();
    }

    private void toggleRawLogging() {
        if (state.isRawCsvRequested()) {
            TrackingService.stopRawMeasurementsLogging(this);
            return;
        }
        if (!state.isUserWantsTracking()) {
            Toast.makeText(this,
                    "Démarre d'abord le suivi GPS depuis l'écran principal.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!TrackingService.startRawMeasurementsLogging(this)) {
            Toast.makeText(this, "Impossible de demander le démarrage du journal GNSS brut.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void renderState() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            ui.post(this::renderState);
            return;
        }
        if (isFinishing() || isDestroyed()) return;

        boolean tracking = state.isUserWantsTracking();
        boolean logging = state.isRawCsvRequested();
        boolean supportKnown = state.isRawMeasurementsSupportKnown();
        boolean supported = state.isRawMeasurementsSupported();

        StringBuilder header = new StringBuilder();
        header.append(tracking ? "Suivi GNSS : actif" : "Suivi GNSS : inactif");
        if (state.isSuspended()) header.append(" · suspendu");
        header.append('\n');
        if (supportKnown) {
            header.append(supported ? "Mesures brutes : support annoncé par le chipset"
                    : "Mesures brutes : non supportées par le chipset");
        } else {
            header.append("Support des mesures brutes : inconnu (essai d'abonnement à la demande)");
        }
        header.append("\nNMEA et mesures brutes : Android les délivre uniquement lorsque l'application est au premier plan.");
        long nmeaNow = android.os.SystemClock.elapsedRealtime();
        String gnsSummary = state.getFreshNmeaGnsSummary(nmeaNow, 10_000L);
        String gstSummary = state.getFreshNmeaGstSummary(nmeaNow, 10_000L);
        if (gnsSummary != null) header.append("\n").append(gnsSummary);
        if (gstSummary != null) header.append("\n").append(gstSummary);
        tvHeader.setText(header.toString());

        btnLog.setText(logging ? "Arrêter CSV" : getString(R.string.btn_log_start));
        btnLog.setEnabled(logging || !state.isSuspended());
        cbCsvTime.setEnabled(!logging);
        cbCsvSignal.setEnabled(!logging);
        cbCsvDoppler.setEnabled(!logging);
        cbCsvPhase.setEnabled(!logging);
        cbCsvNmea.setEnabled(!logging);
        cbFullTracking.setEnabled(!logging
                && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S);

        StringBuilder details = new StringBuilder();
        details.append("État : ").append(state.getRawCsvStatus()).append('\n');
        if (state.isRawMeasurementsSubscribed()) {
            details.append(logging
                    ? "Abonnement mesures : inscrit pour le CSV (sans garantie de livraison en arrière-plan)\n"
                    : "Abonnement mesures : aperçu en direct, non enregistré en CSV\n");
        } else {
            details.append("Abonnement mesures : inactif\n");
        }
        details.append(String.format(Locale.FRANCE,
                "Événements de journal reçus (mesures + NMEA) : %d\nLignes confiées au worker : %d\nLignes en attente : %d\nLignes sérialisées : %d\nLignes couvertes par un sync confirmé : %d\nLignes perdues : %d\nLignes trop longues écartées (> %d caractères) : %d\n",
                state.getRawCsvEventsReceived(), state.getRawCsvRowsQueued(),
                state.getRawCsvRowsPending(), state.getRawCsvRowsWritten(),
                state.getRawCsvRowsSyncConfirmed(), state.getRawCsvRowsDropped(),
                RawMeasurementsCsvLogger.MAX_ROW_CHARACTERS,
                state.getRawCsvOversizedRowsDropped()));
        details.append("\nPERFORMANCE DU WORKER CSV\n");
        details.append("Lignes en attente actuelles / pic : ")
                .append(state.getRawCsvRowsPending()).append(" / ")
                .append(state.getRawCsvMaxRowsPending()).append(" (plafond ")
                .append(RawMeasurementsCsvLogger.MAX_PENDING_ROWS).append(")\n");
        details.append("Attente file dernier / maximum : ")
                .append(formatNanosMs(state.getRawCsvLastQueueDelayNanos())).append(" / ")
                .append(String.format(Locale.ROOT, "%.2f ms", state.getRawCsvMaxQueueDelayNanos() / 1_000_000.0))
                .append("\n");
        details.append("Flushs : ").append(state.getRawCsvFlushCount())
                .append(" · durée dernier / maximum : ")
                .append(formatNanosMs(state.getRawCsvLastFlushDurationNanos())).append(" / ")
                .append(String.format(Locale.ROOT, "%.2f ms", state.getRawCsvMaxFlushDurationNanos() / 1_000_000.0))
                .append("\n");
        details.append("Syncs : ").append(state.getRawCsvSyncAttempts())
                .append(" · échecs : ").append(state.getRawCsvSyncFailures())
                .append(" · durée dernier / maximum : ")
                .append(formatNanosMs(state.getRawCsvLastSyncDurationNanos())).append(" / ")
                .append(String.format(Locale.ROOT, "%.2f ms", state.getRawCsvMaxSyncDurationNanos() / 1_000_000.0))
                .append("\n");
        details.append("Ces durées sont des observations locales du worker, pas une mesure du débit physique garanti du stockage.\n");
        details.append("Trames NMEA Expert tronquées pour affichage : ")
                .append(state.getExpertNmeaLinesTruncated())
                .append(" · anciennes lignes évincées de la mémoire : ")
                .append(state.getExpertNmeaLinesEvicted()).append('\n');
        details.append("\nHorodatages de réception : UTC (ms Unix) et temps monotone (ns depuis le démarrage).\n");
        appendGnssRuntimeDiagnostics(details, android.os.SystemClock.elapsedRealtime());
        appendGpxDigestPerformanceDiagnostics(details, state.snapshotGpxDigestPerformance());
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            details.append("Full tracking demandé : ")
                    .append(Prefs.readRawFullTracking(this)
                            ? "oui (duty-cycling réduit ; consommation supérieure ; peut affecter les autres clients GNSS)\n"
                            : "non (mode économe du chipset)\n");
        } else {
            details.append("Full tracking : disponible à partir d'Android 12 (API 31).\n");
        }
        String lastEvent = state.getRawMeasurementsLastCallbackStatus();
        if (lastEvent != null && !lastEvent.isEmpty()) details.append(lastEvent).append('\n');
        details.append("Pseudodistance : non calculée ; elle n'est pas fournie directement par GnssMeasurement.\n");
        String durabilityWarning = state.getRawCsvDurabilityWarning();
        if (durabilityWarning != null && !durabilityWarning.isEmpty()) {
            details.append("Avertissement stockage : ").append(durabilityWarning).append('\n');
        }
        String path = state.getRawCsvPath();
        if (path != null && !path.trim().isEmpty()) details.append("Fichier : ").append(path).append('\n');
        String error = state.getRawCsvError();
        if (error != null && !error.trim().isEmpty()) details.append("Erreur : ").append(error).append('\n');
        tvMeasurements.setText(details + "\n" + state.getRawMeasurementsPreview());

        String nmea = state.getExpertNmeaText();
        tvNmea.setText(nmea.isEmpty() ? "Aucune trame NMEA reçue dans cette session." : nmea);

        boolean canShare = false;
        if (!logging && path != null && !path.trim().isEmpty()) {
            try { canShare = new File(path).isFile(); } catch (RuntimeException ignored) { }
        }
        btnSave.setEnabled(canShare);
    }


    private static String formatNanosMs(long nanos) {
        return nanos >= 0L
                ? String.format(Locale.ROOT, "%.2f ms", nanos / 1_000_000.0) : "—";
    }

    /** Coût SHA-256 observé localement pour le segment GPX courant/le plus récent. */
    private void appendGpxDigestPerformanceDiagnostics(StringBuilder out,
            GpxDigestPerformanceSnapshot digest) {
        out.append("\nCHECKPOINT GPX / PERFORMANCE SHA-256\n");
        if (digest == null || digest.snapshotCount == 0L) {
            out.append("Aucun checkpoint SHA-256 observé dans cette session.\n");
            return;
        }
        out.append("Provider : ").append(digest.providerName).append("\n");
        out.append("Clonage MessageDigest : ");
        if (!digest.cloneCapabilityKnown) out.append("non encore mesuré\n");
        else out.append(digest.cloneSupported ? "supporté\n" : "non supporté — relecture du préfixe\n");
        out.append("Snapshots : ").append(digest.snapshotCount)
                .append(" · clone : ").append(digest.cloneSnapshotCount)
                .append(" · relecture : ").append(digest.fallbackSnapshotCount)
                .append(" · échecs : ").append(digest.failedSnapshotCount).append('\n');
        out.append("Octets GPX comptés : ").append(digest.bytesWritten)
                .append(" · octets cumulés relus : ").append(digest.fallbackBytesRead).append('\n');
        out.append(String.format(Locale.ROOT,
                "Durée snapshot dernier / moyenne / maximum : %.2f / %.2f / %.2f ms\n",
                digest.lastSnapshotDurationNanos / 1_000_000.0,
                digest.averageSnapshotDurationNanos() / 1_000_000.0,
                digest.maxSnapshotDurationNanos / 1_000_000.0));
        out.append("Dernier checkpoint : ").append(digest.lastCheckpointLength)
                .append(" octets · stratégie : ");
        if (!digest.lastSnapshotSucceeded && !digest.lastSnapshotUsedFallback) {
            out.append("non déterminée");
        } else {
            out.append(digest.lastSnapshotUsedFallback
                    ? "relecture bornée 32 Kio" : "clone du digest");
        }
        out.append(digest.lastSnapshotSucceeded ? " · confirmé" : " · non confirmé")
                .append('\n');
        out.append("Cadence configurée : flush ").append(GpxCheckpointPolicy.FLUSH_INTERVAL_MS)
                .append(" ms · sync ").append(GpxCheckpointPolicy.SYNC_INTERVAL_MS)
                .append(" ms · flush inactif ").append(GpxCheckpointPolicy.IDLE_FLUSH_INTERVAL_MS)
                .append(" ms. Ces valeurs ne sont pas adaptées automatiquement sans mesure terrain.\n");
    }

    /** Diagnostics observés par l'application ; aucun âge n'utilise l'heure civile. */
    private void appendGnssRuntimeDiagnostics(StringBuilder out, long nowElapsedMs) {
        FixQuality.TrackerSnapshot fix = state.snapshotFixQuality();
        out.append("\nMACHINE À ÉTATS DU FIX\n");
        out.append("État : ").append(fix.signalState)
                .append(" · fixes fiables consécutifs : ").append(fix.consecutiveGoodFixes)
                .append(" · épisodes de perte : ").append(fix.lostEpisodes).append('\n');
        out.append("Dernière raison : ")
                .append(fix.lastReject.isOk() ? "aucun rejet" : fix.lastReject.label)
                .append(" · âge du dernier bon fix : ")
                .append(fix.ageSinceLastGoodMs >= 0L ? fix.ageSinceLastGoodMs + " ms" : "inconnu")
                .append(" · silence callback : ")
                .append(fix.callbackAgeMs >= 0L ? fix.callbackAgeMs + " ms" : "inconnu")
                .append('\n');
        out.append("Transitions : ").append(fix.transitionCount)
                .append(" · dernière cause : ").append(fix.lastTransitionCause)
                .append(" · depuis : ");
        long transitionAge = TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(
                nowElapsedMs, fix.lastTransitionElapsedMs);
        out.append(transitionAge >= 0L ? transitionAge + " ms" : "inconnu").append('\n');

        GnssEventPipeline.Snapshot pipeline = state.snapshotGnssPipeline();
        out.append("\nFIFO GNSS (maximum ").append(GnssEventPipeline.MAX_PENDING_TASKS)
                .append(" tâches en attente)\n");
        out.append("Soumises : ").append(pipeline.submitted)
                .append(" · terminées : ").append(pipeline.completed)
                .append(" · en attente : ").append(pipeline.pending)
                .append(" · pic : ").append(pipeline.peakPending).append('\n');
        out.append("Rejetées : ").append(pipeline.rejected)
                .append(" · entrées invalides/volumineuses : ").append(pipeline.inputRejected)
                .append(" · saturation FIFO : ").append(pipeline.overflow)
                .append(" · erreurs de traitement : ").append(pipeline.failed).append('\n');
        out.append("Saturations FIFO par canal — position/satellites/NMEA/interne : ")
                .append(pipeline.positionOverflow).append(" / ")
                .append(pipeline.satelliteOverflow).append(" / ")
                .append(pipeline.nmeaOverflow).append(" / ")
                .append(pipeline.internalOverflow).append('\n');
        out.append("Entrées invalides par canal — position/satellites/NMEA/interne : ")
                .append(pipeline.positionInputRejected).append(" / ")
                .append(pipeline.satelliteInputRejected).append(" / ")
                .append(pipeline.nmeaInputRejected).append(" / ")
                .append(pipeline.internalInputRejected).append('\n');
        out.append("Attente FIFO dernier / maximum : ")
                .append(pipeline.lastQueueDelayNanos >= 0L
                        ? String.format(Locale.ROOT, "%.2f", pipeline.lastQueueDelayNanos / 1_000_000.0) + " / " : "— / ")
                .append(String.format(Locale.ROOT, "%.2f ms", pipeline.maxQueueDelayNanos / 1_000_000.0))
                .append(" (temps avant début du traitement)\n");

        TrackingState.GnssSubscriptionSnapshot subscriptions =
                state.snapshotGnssSubscriptions();
        TrackingState.GnssCallbackDiagnosticsSnapshot callbacks =
                state.snapshotGnssCallbackDiagnostics();
        out.append("\nÉTAT DES ABONNEMENTS GNSS\n");
        out.append("Position : ").append(subscriptionLabel(subscriptions.locationSubscribed))
                .append(" · satellites : ").append(subscriptionLabel(subscriptions.satelliteStatusSubscribed))
                .append(" · NMEA : ").append(subscriptionLabel(subscriptions.nmeaSubscribed))
                .append(" · mesures brutes : ").append(subscriptionLabel(subscriptions.rawMeasurementsSubscribed))
                .append('\n');
        out.append("Callbacks activés : ").append(subscriptions.callbacksEnabled ? "oui" : "non")
                .append(" · suivi suspendu : ").append(subscriptions.suspended ? "oui" : "non")
                .append(" · génération : ").append(subscriptions.generation)
                .append(" · tentatives depuis démarrage du service : ").append(subscriptions.attemptCount)
                .append('\n');
        out.append("Position demandée : ")
                .append(subscriptions.requestedLocationIntervalMs > 0L
                        ? subscriptions.requestedLocationIntervalMs + " ms" : "inconnue")
                .append(" · abonnement actif depuis : ");
        long subscriptionAge = TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(
                nowElapsedMs, subscriptions.locationSubscriptionSinceElapsedMs);
        out.append(subscriptionAge >= 0L ? subscriptionAge + " ms" : "—").append('\n');
        if (subscriptions.nextRetryElapsedMs > 0L) {
            long remaining = Math.max(0L, subscriptions.nextRetryElapsedMs - nowElapsedMs);
            out.append("Prochaine tentative abonnements principaux : ")
                    .append(remaining).append(" ms (temps monotone)\n");
        } else {
            out.append("Prochaine tentative abonnements principaux : aucune planifiée\n");
        }
        if (subscriptions.nextRawMeasurementsRetryElapsedMs == Long.MAX_VALUE) {
            out.append("Prochaine tentative mesures brutes : bloquée (support, permission ou API)\n");
        } else if (subscriptions.nextRawMeasurementsRetryElapsedMs > 0L) {
            long remaining = Math.max(0L,
                    subscriptions.nextRawMeasurementsRetryElapsedMs - nowElapsedMs);
            out.append("Prochaine tentative mesures brutes : ").append(remaining)
                    .append(" ms (temps monotone)\n");
        } else {
            out.append("Prochaine tentative mesures brutes : aucune planifiée\n");
        }

        out.append("\nCALLBACKS REÇUS — cadence observée par l'application\n");
        appendCallbackLine(out, "Position", callbacks.locationCount,
                callbacks.lastLocationElapsedMs, callbacks.lastLocationIntervalMs,
                callbacks.maxLocationIntervalMs, nowElapsedMs);
        appendCallbackLine(out, "Statut satellites", callbacks.satelliteCount,
                callbacks.lastSatelliteElapsedMs, callbacks.lastSatelliteIntervalMs,
                callbacks.maxSatelliteIntervalMs, nowElapsedMs);
        appendCallbackLine(out, "NMEA", callbacks.nmeaCount,
                callbacks.lastNmeaElapsedMs, callbacks.lastNmeaIntervalMs,
                callbacks.maxNmeaIntervalMs, nowElapsedMs);
        appendCallbackLine(out, "Mesures brutes", callbacks.measurementCount,
                callbacks.lastMeasurementElapsedMs, callbacks.lastMeasurementIntervalMs,
                callbacks.maxMeasurementIntervalMs, nowElapsedMs);
        out.append("Durée de traitement locale (dernier / maximum) :\n");
        appendProcessingLine(out, "Position", callbacks.lastLocationProcessingNanos,
                callbacks.maxLocationProcessingNanos);
        appendProcessingLine(out, "Statut satellites", callbacks.lastSatelliteProcessingNanos,
                callbacks.maxSatelliteProcessingNanos);
        appendProcessingLine(out, "NMEA", callbacks.lastNmeaProcessingNanos,
                callbacks.maxNmeaProcessingNanos);
        appendProcessingLine(out, "Mesures brutes", callbacks.lastMeasurementProcessingNanos,
                callbacks.maxMeasurementProcessingNanos);
        out.append("Âge du fix Location à réception : ")
                .append(callbacks.lastLocationFixAgeMs >= 0L
                        ? callbacks.lastLocationFixAgeMs + " ms" : "inconnu (timestamp monotone absent/invalide)")
                .append(" · maximum observé : ")
                .append(callbacks.maxLocationFixAgeMs > 0L
                        ? callbacks.maxLocationFixAgeMs + " ms" : "—")
                .append('\n');

        TrackingState.GgaSnapshot gga = state.snapshotGga();
        long ggaAge = TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(
                nowElapsedMs, gga.elapsedMs);
        out.append("\nDernière GGA : ")
                .append(ggaAge >= 0L ? ggaAge + " ms" : "jamais / horodatage inconnu")
                .append(" · qualité ").append(gga.qualityLabel == null ? "—" : gga.qualityLabel)
                .append(" · satellites annoncés par GGA : ").append(gga.satellitesReported)
                .append(" · HDOP GGA : ").append(Double.isFinite(gga.hdop)
                        ? String.format(Locale.ROOT, "%.2f", gga.hdop) : "—")
                .append('\n');

        TrackingState.ReceiverDopSnapshot gsa = state.snapshotReceiverDop();
        long gsaAge = TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(
                nowElapsedMs, gsa.elapsedMs);
        int gsaFixType = gsa.freshFixType(nowElapsedMs, 60_000L);
        out.append("Dernière GSA : ")
                .append(gsaAge >= 0L ? gsaAge + " ms" : "jamais / horodatage inconnu")
                .append(" · dimension : ").append(gsaFixType == 2 ? "2D" : gsaFixType == 3 ? "3D" : "—")
                .append(" · HDOP/VDOP/PDOP : ")
                .append(formatDopValue(gsa.freshHdop(nowElapsedMs, 60_000L))).append(" / ")
                .append(formatDopValue(gsa.freshVdop(nowElapsedMs, 60_000L))).append(" / ")
                .append(formatDopValue(gsa.freshPdop(nowElapsedMs, 60_000L))).append('\n');

        TrackingState.SatelliteSnapshot satelliteStatus = state.snapshotSatelliteStatus();
        long satelliteAge = TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(
                nowElapsedMs, satelliteStatus.elapsedMs);
        out.append("Dernier statut satellites : ")
                .append(satelliteAge >= 0L ? satelliteAge + " ms" : "jamais / horodatage inconnu")
                .append(" · visibles : ").append(satelliteStatus.seen)
                .append(" · utilisés dans le fix : ").append(satelliteStatus.used)
                .append(" · constellations actives : ").append(satelliteStatus.activeConstellations)
                .append('\n');
        out.append("Les âges et intervalles utilisent elapsedRealtime / elapsedRealtimeNanos. Les durées de traitement mesurent uniquement le travail exécuté dans le callback de l'application ; elles ne révèlent pas la latence interne du chipset ni le délai IPC exact du fournisseur Android.\n");
    }

    private static String subscriptionLabel(boolean subscribed) {
        return subscribed ? "inscrit" : "non inscrit";
    }

    private static void appendCallbackLine(StringBuilder out, String label, long count,
                                           long lastElapsedMs, long lastIntervalMs,
                                           long maxIntervalMs, long nowElapsedMs) {
        long age = TrackingState.GnssCallbackDiagnosticsSnapshot.ageMs(
                nowElapsedMs, lastElapsedMs);
        out.append(label).append(" : ").append(count).append(" reçus · dernier il y a ")
                .append(age >= 0L ? age + " ms" : "—")
                .append(" · intervalle récent ")
                .append(lastIntervalMs >= 0L ? lastIntervalMs + " ms" : "—")
                .append(" · intervalle max observé ")
                .append(maxIntervalMs > 0L ? maxIntervalMs + " ms" : "—")
                .append('\n');
    }

    private static String formatDopValue(double value) {
        return Double.isFinite(value) && value > 0d
                ? String.format(Locale.ROOT, "%.2f", value) : "—";
    }

    private static void appendProcessingLine(StringBuilder out, String label,
                                             long lastNanos, long maxNanos) {
        out.append(label).append(" : ")
                .append(formatDurationNanos(lastNanos)).append(" / ")
                .append(formatDurationNanos(maxNanos)).append('\n');
    }

    private static String formatDurationNanos(long nanos) {
        if (nanos < 0L) return "—";
        if (nanos < 1_000_000L) {
            return String.format(Locale.ROOT, "%.1f µs", nanos / 1_000d);
        }
        return String.format(Locale.ROOT, "%.2f ms", nanos / 1_000_000d);
    }

    private void shareFinalizedCsv() {
        String path = state.getRawCsvPath();
        if (path == null || path.trim().isEmpty() || state.isRawCsvRequested()) {
            Toast.makeText(this, "Arrête d'abord le CSV et attends sa finalisation.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        File file = new File(path);
        if (!file.isFile()) {
            Toast.makeText(this, "Le fichier CSV n'est plus disponible.", Toast.LENGTH_LONG).show();
            return;
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.expert_csv_saved_title)
                .setMessage(getString(R.string.expert_csv_saved_message,
                        file.getAbsolutePath(), file.length()))
                .setPositiveButton("Partager…", (dialog, which) -> shareCsv(file))
                .setNegativeButton(R.string.expert_csv_ok, null)
                .show();
    }

    private void shareCsv(File file) {
        try {
            android.net.Uri uri = ExportHelper.uriFor(this, file);
            if (uri == null) {
                Toast.makeText(this, "Partage refusé : le CSV est hors du dossier d'export autorisé.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/csv");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(android.content.ClipData.newRawUri("journal GNSS CSV", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Partager le journal GNSS CSV"));
        } catch (Exception error) {
            Toast.makeText(this, "Partage impossible : " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }
}
