package com.example.gpstest;

import android.content.Context;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Toast;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Consultation des copies GPX récupérées et publiées.
 *
 * L'écran est strictement non destructif : il ne propose aucune suppression,
 * ne modifie aucun registre et ne relit pas spontanément les fournisseurs SAF.
 * Le statut SAF décrit la vérification faite au moment de la publication.
 */
public final class RecoveryManagementActivity extends AppCompatActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean loading = new AtomicBoolean(false);
    /** Ensemble manipulé uniquement sur le thread UI ; une seule vérification à la fois. */
    private final Set<String> verifyingPublications = new HashSet<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "recovery-retention-screen");
        thread.setDaemon(true);
        return thread;
    });

    private TextView tvSummary;
    private TextView tvStatus;
    private TextView tvEmpty;
    private ProgressBar progress;
    private LinearLayout rowsContainer;
    private Button btnRefresh;
    private Button btnIntegrityAudit;

    private static final class DisplayRow {
        final RecoveryRetentionPresentation.Row row;
        final GpxRecoveryVerifier.PermissionState safPermissionState;
        final boolean isCurrentDestination;

        DisplayRow(RecoveryRetentionPresentation.Row row,
                   GpxRecoveryVerifier.PermissionState permissionState,
                   boolean currentDestination) {
            this.row = row;
            safPermissionState = permissionState == null
                    ? GpxRecoveryVerifier.PermissionState.CHECK_FAILED : permissionState;
            isCurrentDestination = currentDestination;
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTo(this, ThemeManager.read(this));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recovery_management);
        EdgeToEdge.apply(this);

        tvSummary = findViewById(R.id.tvRetentionSummary);
        tvStatus = findViewById(R.id.tvRetentionStatus);
        tvEmpty = findViewById(R.id.tvRetentionEmpty);
        progress = findViewById(R.id.pbRetentionLoading);
        rowsContainer = findViewById(R.id.containerRetentionEntries);
        btnRefresh = findViewById(R.id.btnRefreshRetention);
        btnIntegrityAudit = findViewById(R.id.btnIntegrityAudit);
        Button btnClose = findViewById(R.id.btnCloseRetention);

        btnRefresh.setOnClickListener(view -> refreshRegistry());
        btnIntegrityAudit.setOnClickListener(view -> runIntegrityAudit());
        btnClose.setOnClickListener(view -> finish());
    }

    @Override protected void onResume() {
        super.onResume();
        refreshRegistry();
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void refreshRegistry() {
        if (!verifyingPublications.isEmpty() || !loading.compareAndSet(false, true)) return;
        progress.setVisibility(View.VISIBLE);
        btnRefresh.setEnabled(false);
        btnIntegrityAudit.setEnabled(false);
        tvStatus.setText(R.string.retention_loading);
        tvEmpty.setVisibility(View.GONE);
        io.execute(() -> {
            RecoveryRetentionRegistry registry;
            List<DisplayRow> displayRows = new ArrayList<>();
            RecoveryRetentionPolicy.Summary summary;
            String error = null;
            long now = System.currentTimeMillis();
            try {
                Context app = getApplicationContext();
                registry = new RecoveryRetentionStore(app).read();
                summary = RecoveryRetentionPolicy.summarize(registry, now);
                java.io.File directory = app.getExternalFilesDir(null);
                List<RecoveryRetentionPresentation.Row> rows =
                        RecoveryRetentionPresentation.buildRows(registry, directory, now);
                Uri activeTree = Destination.treeUri(app);
                String activeTreeText = activeTree == null ? "" : activeTree.toString();
                SafRecoveryAccess saf = new SafRecoveryAccess(app);
                for (RecoveryRetentionPresentation.Row row : rows) {
                    GpxRecoveryVerifier.PermissionState permission =
                            saf.checkReadWritePermission(row.entry.treeUri);
                    boolean current = !activeTreeText.isEmpty()
                            && activeTreeText.equals(row.entry.treeUri);
                    displayRows.add(new DisplayRow(row, permission, current));
                }
            } catch (Exception failure) {
                summary = null;
                error = failure.getClass().getSimpleName()
                        + (failure.getMessage() == null ? "" : " : " + failure.getMessage());
            }
            final RecoveryRetentionPolicy.Summary resultSummary = summary;
            final String resultError = error;
            final List<DisplayRow> resultRows = displayRows;
            main.post(() -> {
                loading.set(false);
                if (isFinishing() || isDestroyed()) return;
                progress.setVisibility(View.GONE);
                btnRefresh.setEnabled(verifyingPublications.isEmpty());
                btnIntegrityAudit.setEnabled(verifyingPublications.isEmpty());
                if (resultError != null || resultSummary == null) {
                    tvStatus.setText(getString(R.string.retention_registry_error, resultError));
                    tvSummary.setText(R.string.retention_no_summary_on_error);
                    tvEmpty.setVisibility(View.GONE);
                    rowsContainer.removeAllViews();
                    return;
                }
                renderSummary(resultSummary, resultRows);
            });
        });
    }

    /** Audit croisé sans effet de bord ; les lectures .bak/.new ne restaurent rien. */
    private void runIntegrityAudit() {
        if (!verifyingPublications.isEmpty() || !loading.compareAndSet(false, true)) return;
        progress.setVisibility(View.VISIBLE);
        btnRefresh.setEnabled(false);
        btnIntegrityAudit.setEnabled(false);
        tvStatus.setText(R.string.integrity_audit_running);
        Context app = getApplicationContext();
        try {
            io.execute(() -> {
                RecoveryIntegrityAudit.Report report = null;
                RuntimeException error = null;
                try {
                    report = RecoveryIntegrityAuditReader.read(app);
                } catch (IOException | RuntimeException failure) {
                    error = failure instanceof RuntimeException
                            ? (RuntimeException) failure : new IllegalStateException("Audit interrompu ou indisponible", failure);
                }
                if (Thread.currentThread().isInterrupted()) return;
                final RecoveryIntegrityAudit.Report result = report;
                final RuntimeException failure = error;
                main.post(() -> {
                    loading.set(false);
                    if (isFinishing() || isDestroyed()) return;
                    progress.setVisibility(View.GONE);
                    btnRefresh.setEnabled(verifyingPublications.isEmpty());
                    btnIntegrityAudit.setEnabled(verifyingPublications.isEmpty());
                    if (failure != null || result == null) {
                        tvStatus.setText(R.string.integrity_audit_unavailable);
                        return;
                    }
                    tvStatus.setText(getString(R.string.integrity_audit_completed,
                            result.errorCount, result.warningCount, result.infoCount));
                    showIntegrityAuditReport(result);
                });
            });
        } catch (RuntimeException rejected) {
            loading.set(false);
            progress.setVisibility(View.GONE);
            btnRefresh.setEnabled(true);
            btnIntegrityAudit.setEnabled(true);
            tvStatus.setText(R.string.integrity_audit_unavailable);
        }
    }

    private void showIntegrityAuditReport(RecoveryIntegrityAudit.Report report) {
        TextView content = new TextView(this);
        content.setText(report.toRedactedText());
        content.setTextColor(color(R.color.gps_text));
        content.setTextSize(12);
        content.setTextIsSelectable(true);
        int padding = dp(14);
        content.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.integrity_audit_title)
                .setView(scroll)
                .setPositiveButton(R.string.integrity_audit_share, (shown, which) -> shareIntegrityAudit(report))
                .setNegativeButton(R.string.integrity_audit_close, null)
                .create();
        dialog.show();
    }

    /** L'écriture et le fsync du rapport restent hors du thread UI. */
    private void shareIntegrityAudit(RecoveryIntegrityAudit.Report report) {
        if (report == null || !loading.compareAndSet(false, true)) return;
        progress.setVisibility(View.VISIBLE);
        btnRefresh.setEnabled(false);
        btnIntegrityAudit.setEnabled(false);
        tvStatus.setText(R.string.integrity_audit_sharing);

        final Context app = getApplicationContext();
        final String subject = getString(R.string.integrity_audit_subject);
        final String title = getString(R.string.integrity_audit_title);
        final String chooser = getString(R.string.integrity_audit_chooser);
        try {
            io.execute(() -> {
                Uri uri = null;
                Exception error = null;
                try {
                    uri = IntegrityAuditExporter.export(app, report);
                } catch (IOException | RuntimeException failure) {
                    error = failure;
                }
                if (Thread.currentThread().isInterrupted()) return;
                final Uri resultUri = uri;
                final Exception resultError = error;
                main.post(() -> {
                    loading.set(false);
                    if (isFinishing() || isDestroyed()) return;
                    progress.setVisibility(View.GONE);
                    btnRefresh.setEnabled(verifyingPublications.isEmpty());
                    btnIntegrityAudit.setEnabled(verifyingPublications.isEmpty());
                    if (resultError != null || resultUri == null) {
                        Toast.makeText(this, R.string.integrity_audit_share_failed, Toast.LENGTH_LONG).show();
                        return;
                    }
                    try {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_SUBJECT, subject);
                        send.putExtra(Intent.EXTRA_TEXT, subject);
                        send.putExtra(Intent.EXTRA_STREAM, resultUri);
                        send.setClipData(ClipData.newUri(getContentResolver(), title, resultUri));
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(send, chooser));
                    } catch (RuntimeException failure) {
                        Toast.makeText(this, R.string.integrity_audit_share_failed, Toast.LENGTH_LONG).show();
                    }
                });
            });
        } catch (RejectedExecutionException rejected) {
            loading.set(false);
            progress.setVisibility(View.GONE);
            btnRefresh.setEnabled(true);
            btnIntegrityAudit.setEnabled(true);
            Toast.makeText(this, R.string.integrity_audit_share_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void renderSummary(RecoveryRetentionPolicy.Summary summary,
                               List<DisplayRow> rows) {
        int localMissing = 0;
        int permissionMissing = 0;
        int permissionReadOnly = 0;
        int permissionCheckFailed = 0;
        for (DisplayRow item : rows) {
            if (!item.row.isLocalCopyConsistentByLength()) localMissing++;
            if (item.safPermissionState == GpxRecoveryVerifier.PermissionState.MISSING) permissionMissing++;
            else if (item.safPermissionState == GpxRecoveryVerifier.PermissionState.READ_ONLY)
                permissionReadOnly++;
            else if (item.safPermissionState == GpxRecoveryVerifier.PermissionState.CHECK_FAILED)
                permissionCheckFailed++;
        }

        StringBuilder text = new StringBuilder();
        text.append(getString(R.string.retention_summary_counts,
                summary.trackedCopies, summary.stillRetained, summary.readyForReview));
        text.append('\n').append(getString(R.string.retention_summary_size,
                formatBytes(summary.trackedBytes)));
        if (summary.softQuotaExceeded) {
            text.append('\n').append(getString(R.string.retention_quota_warning,
                    formatBytes(RecoveryRetentionPolicy.SOFT_QUOTA_BYTES)));
        }
        if (localMissing > 0) {
            text.append('\n').append(getString(R.string.retention_local_attention, localMissing));
        }
        if (permissionMissing > 0) {
            text.append('\n').append(getString(R.string.retention_permission_attention,
                    permissionMissing));
        }
        if (permissionReadOnly > 0) {
            text.append('\n').append(getString(R.string.retention_permission_read_only_attention,
                    permissionReadOnly));
        }
        if (permissionCheckFailed > 0) {
            text.append('\n').append(getString(R.string.retention_permission_check_attention,
                    permissionCheckFailed));
        }
        tvSummary.setText(text.toString());
        tvStatus.setText(R.string.retention_registry_read_ok);
        rowsContainer.removeAllViews();
        if (rows.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            return;
        }
        tvEmpty.setVisibility(View.GONE);
        for (DisplayRow display : rows) rowsContainer.addView(createEntryCard(display));
    }

    private View createEntryCard(DisplayRow display) {
        RecoveryRetentionPresentation.Row row = display.row;
        RecoveryRetentionRegistry.Entry entry = row.entry;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color(R.color.gps_card));
        background.setCornerRadius(dp(8));
        background.setStroke(dp(1), color(R.color.gps_bg));
        card.setBackground(background);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(dp(10), 0, dp(10), dp(10));
        card.setLayoutParams(cardParams);

        addLine(card, entry.displayName, 16, color(R.color.gps_text_success), true, false);
        addLine(card, getString(R.string.retention_local_copy, entry.recoveredName),
                12, color(R.color.gps_text), true, false);
        addLine(card, getString(R.string.retention_source_file, entry.sourceName),
                11, color(R.color.gps_text_dim), false, false);
        addLine(card, getString(R.string.retention_session_segment,
                        entry.sessionId, entry.segmentGeneration),
                10, color(R.color.gps_text_dim), false, true);
        addLine(card, getString(R.string.retention_published_at,
                        formatDateTime(entry.publishedAtMs), ageText(row.ageDays)),
                12, color(R.color.gps_text), false, false);
        addLine(card, retentionDeadlineText(row), 12,
                row.isReadyForExplicitReview() ? color(R.color.gps_text_warning) : color(R.color.gps_text),
                true, false);
        addLine(card, getString(R.string.retention_file_size, formatBytes(entry.recoveredLengthBytes)),
                12, color(R.color.gps_text), false, false);
        addLine(card, localCopyText(row.localCopyState), 12,
                row.isLocalCopyConsistentByLength() ? color(R.color.gps_text_success) : color(R.color.gps_text_warning),
                true, false);
        int permissionLabel = safPermissionLabel(display.safPermissionState);
        boolean fullPermission = display.safPermissionState
                == GpxRecoveryVerifier.PermissionState.GRANTED;
        addLine(card, getString(R.string.retention_saf_verification,
                        getString(permissionLabel)),
                12, fullPermission ? color(R.color.gps_text_success) : color(R.color.gps_text_warning),
                false, false);
        addLine(card, getString(display.isCurrentDestination
                ? R.string.retention_destination_current
                : R.string.retention_destination_historical),
                11, color(R.color.gps_text_dim), false, false);
        addLine(card, getString(R.string.retention_sha256, entry.sha256),
                10, color(R.color.gps_text_dim), false, true);
        addLine(card, getString(R.string.retention_tree_uri, entry.treeUri),
                10, color(R.color.gps_text_dim), false, true);
        addLine(card, getString(R.string.retention_document_uri, entry.documentUri),
                10, color(R.color.gps_text_dim), false, true);
        addLine(card, getString(R.string.retention_publication_id, entry.publicationId),
                9, color(R.color.gps_text_dim), false, true);

        TextView verificationStatus = new TextView(this);
        verificationStatus.setText(R.string.retention_verify_idle);
        verificationStatus.setTextSize(11);
        verificationStatus.setTextColor(color(R.color.gps_text_dim));
        verificationStatus.setPadding(0, dp(6), 0, dp(4));
        verificationStatus.setTextIsSelectable(true);
        card.addView(verificationStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button verifyButton = new Button(this);
        verifyButton.setText(R.string.retention_verify_now);
        verifyButton.setTextColor(color(R.color.gps_text_success));
        verifyButton.setTextSize(11);
        verifyButton.setMinHeight(dp(48));
        verifyButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                color(R.color.gps_bg)));
        verifyButton.setOnClickListener(view -> verifyEntry(entry, verifyButton, verificationStatus));
        card.addView(verifyButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private void verifyEntry(RecoveryRetentionRegistry.Entry expected, Button button,
                             TextView statusView) {
        if (expected == null || !verifyingPublications.isEmpty()) return;
        verifyingPublications.add(expected.publicationId);
        button.setEnabled(false);
        btnRefresh.setEnabled(false);
        statusView.setText(R.string.retention_verify_running);
        Context app = getApplicationContext();
        try {
            io.execute(() -> {
                GpxRecoveryVerifier.Result verification = null;
                boolean registryChanged = false;
                String registryError = null;
                try {
                    RecoveryRetentionRegistry current = new RecoveryRetentionStore(app).read();
                    RecoveryRetentionRegistry.Entry currentEntry =
                            current.find(expected.publicationId);
                    if (currentEntry == null || !currentEntry.sameRecord(expected)) {
                        registryChanged = true;
                    } else {
                        verification = GpxRecoveryVerifier.verify(currentEntry,
                                app.getExternalFilesDir(null), new SafRecoveryAccess(app));
                    }
                } catch (Exception failure) {
                    registryError = failure.getClass().getSimpleName()
                            + (failure.getMessage() == null ? "" : " : " + failure.getMessage());
                }
                final GpxRecoveryVerifier.Result finalVerification = verification;
                final boolean finalRegistryChanged = registryChanged;
                final String finalRegistryError = registryError;
                main.post(() -> {
                    verifyingPublications.remove(expected.publicationId);
                    if (isFinishing() || isDestroyed()) return;
                    button.setEnabled(true);
                    btnRefresh.setEnabled(!loading.get() && verifyingPublications.isEmpty());
                    statusView.setText(formatVerificationResult(finalVerification,
                            finalRegistryChanged, finalRegistryError));
                });
            });
        } catch (RuntimeException rejected) {
            verifyingPublications.remove(expected.publicationId);
            button.setEnabled(true);
            btnRefresh.setEnabled(!loading.get() && verifyingPublications.isEmpty());
            statusView.setText(R.string.retention_verify_start_failed);
        }
    }

    private String formatVerificationResult(GpxRecoveryVerifier.Result result,
                                            boolean registryChanged, String registryError) {
        if (registryChanged) return getString(R.string.retention_verify_registry_changed);
        if (registryError != null) {
            return getString(R.string.retention_verify_registry_error, registryError);
        }
        if (result == null) return getString(R.string.retention_verify_no_result);
        StringBuilder text = new StringBuilder(getString(result.isFullyVerified()
                ? R.string.retention_verify_success : R.string.retention_verify_attention));
        text.append('\n').append(getString(R.string.retention_verify_local_label,
                localVerificationText(result.localStatus)));
        if (!result.localSha256.isEmpty()
                && result.localStatus == GpxRecoveryVerifier.LocalStatus.HASH_MISMATCH) {
            text.append(getString(R.string.retention_verify_hash, result.localSha256));
        }
        text.append('\n').append(getString(R.string.retention_verify_saf_label,
                safVerificationText(result.safStatus)));
        if (!result.safSha256.isEmpty()
                && result.safStatus == GpxRecoveryVerifier.SafStatus.HASH_MISMATCH) {
            text.append(getString(R.string.retention_verify_hash, result.safSha256));
        }
        return text.toString();
    }

    private String localVerificationText(GpxRecoveryVerifier.LocalStatus status) {
        switch (status) {
            case VERIFIED: return getString(R.string.retention_verify_local_ok);
            case DIRECTORY_UNAVAILABLE: return getString(R.string.retention_verify_local_directory);
            case OUTSIDE_RECOVERY_DIRECTORY: return getString(R.string.retention_verify_local_outside);
            case MISSING: return getString(R.string.retention_verify_local_missing);
            case NOT_A_REGULAR_FILE: return getString(R.string.retention_verify_local_not_file);
            case NOT_READABLE: return getString(R.string.retention_verify_local_not_readable);
            case LENGTH_MISMATCH: return getString(R.string.retention_verify_local_length);
            case HASH_MISMATCH: return getString(R.string.retention_verify_local_hash);
            case CHANGED_DURING_READ: return getString(R.string.retention_verify_local_changed);
            case READ_FAILED: return getString(R.string.retention_verify_local_read_failed);
            case INVALID_ENTRY:
            default: return getString(R.string.retention_verify_invalid_entry);
        }
    }

    private String safVerificationText(GpxRecoveryVerifier.SafStatus status) {
        switch (status) {
            case VERIFIED: return getString(R.string.retention_verify_saf_ok);
            case VERIFIED_READ_ONLY_PERMISSION:
                return getString(R.string.retention_verify_saf_ok_read_only);
            case NO_PERMISSION: return getString(R.string.retention_verify_saf_permission_missing);
            case PERMISSION_CHECK_FAILED: return getString(R.string.retention_verify_saf_permission_error);
            case LENGTH_MISMATCH: return getString(R.string.retention_verify_saf_length);
            case HASH_MISMATCH: return getString(R.string.retention_verify_saf_hash);
            case READ_FAILED: return getString(R.string.retention_verify_saf_read_failed);
            case INVALID_ENTRY:
            default: return getString(R.string.retention_verify_invalid_entry);
        }
    }

    private int safPermissionLabel(GpxRecoveryVerifier.PermissionState state) {
        if (state == GpxRecoveryVerifier.PermissionState.GRANTED)
            return R.string.retention_permission_present;
        if (state == GpxRecoveryVerifier.PermissionState.READ_ONLY)
            return R.string.retention_permission_read_only;
        if (state == GpxRecoveryVerifier.PermissionState.MISSING)
            return R.string.retention_permission_missing;
        return R.string.retention_permission_check_failed;
    }

    private String retentionDeadlineText(RecoveryRetentionPresentation.Row row) {
        if (row.retentionDecision == RecoveryRetentionPolicy.Decision.READY_FOR_EXPLICIT_REVIEW) {
            return getString(R.string.retention_review_due, formatDate(row.reviewAfterMs));
        }
        if (row.retentionDecision == RecoveryRetentionPolicy.Decision.CLOCK_MOVED_BACKWARDS) {
            return getString(R.string.retention_clock_warning);
        }
        if (row.retentionDecision == RecoveryRetentionPolicy.Decision.INVALID_ENTRY
                || row.reviewAfterMs <= 0L) {
            return getString(R.string.retention_deadline_invalid);
        }
        return getString(R.string.retention_review_after,
                formatDate(row.reviewAfterMs), row.daysUntilReview);
    }

    private String localCopyText(RecoveryRetentionPresentation.LocalCopyState state) {
        switch (state) {
            case PRESENT_LENGTH_MATCHES: return getString(R.string.retention_local_ok);
            case MISSING: return getString(R.string.retention_local_missing);
            case NOT_A_REGULAR_FILE: return getString(R.string.retention_local_not_file);
            case NOT_READABLE: return getString(R.string.retention_local_not_readable);
            case LENGTH_MISMATCH: return getString(R.string.retention_local_length_mismatch);
            case OUTSIDE_RECOVERY_DIRECTORY: return getString(R.string.retention_local_outside);
            case DIRECTORY_UNAVAILABLE: return getString(R.string.retention_local_directory_unavailable);
            case CHECK_FAILED:
            default: return getString(R.string.retention_local_check_failed);
        }
    }

    private String ageText(long days) {
        if (days < 0L) return getString(R.string.retention_age_unknown);
        return getResources().getQuantityString(R.plurals.retention_age_days, (int) Math.min(days, Integer.MAX_VALUE), days);
    }

    private void addLine(LinearLayout parent, String value, int sp, int textColor,
                         boolean bold, boolean selectable) {
        TextView line = new TextView(this);
        line.setText(value);
        line.setTextSize(sp);
        line.setTextColor(textColor);
        line.setPadding(0, dp(3), 0, dp(3));
        if (bold) line.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (selectable) {
            // TextView utilise déjà BREAK_STRATEGY_HIGH_QUALITY par défaut.
            // Ne pas fixer explicitement la stratégie ici : cela est redondant et
            // déclenchait le contrôle Lint WrongConstant avec les constantes Layout.
            line.setTextIsSelectable(true);
        }
        parent.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private String formatDateTime(long timeMs) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT,
                Locale.getDefault()).format(new Date(timeMs));
    }

    private String formatDate(long timeMs) {
        return DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault())
                .format(new Date(timeMs));
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " o";
        final String[] units = {"Kio", "Mio", "Gio", "Tio"};
        double value = bytes;
        int unit = -1;
        do {
            value /= 1024.0;
            unit++;
        } while (value >= 1024.0 && unit < units.length - 1);
        return String.format(Locale.getDefault(), "%.1f %s", value, units[unit]);
    }

    private int color(int resource) { return getResources().getColor(resource, getTheme()); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
