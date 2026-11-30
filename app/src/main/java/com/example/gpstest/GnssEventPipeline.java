package com.example.gpstest;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * File bornée de traitement des événements GNSS à débit modéré.
 *
 * Les API Android qui imposent un Handler utilisent un thread d'entrée léger.
 * Les wrappers de callbacks copient les données nécessaires puis soumettent
 * leur traitement à la file bornée. L'Executor des API récentes soumet déjà
 * directement sur cette file. Les mesures brutes restent sur leur worker CSV
 * dédié afin de ne pas retarder les fixes.
 *
 * La file borne le travail applicatif en attente (512 tâches par défaut).
 * En surcharge, le nouvel événement est rejeté et comptabilisé par canal ; il
 * n'est jamais exécuté sur le thread appelant en guise de faux repli.
 */
public final class GnssEventPipeline {
    public static final int MAX_PENDING_TASKS = 512;

    public enum Channel { POSITION, SATELLITE, NMEA, INTERNAL }

    public interface SnapshotListener {
        void onSnapshot(Snapshot snapshot);
    }

    /** Télémétrie immuable de la file ; pending désigne les tâches en attente. */
    public static final class Snapshot {
        public final long submitted;
        public final long completed;
        public final long rejected;
        /** Rejets d'entrées invalides/volumineuses avant mise en file. */
        public final long inputRejected;
        /** Saturations de capacité de la file applicative. */
        public final long overflow;
        public final long failed;
        public final int pending;
        public final int peakPending;
        public final long lastQueueDelayNanos;
        public final long maxQueueDelayNanos;
        public final long positionOverflow;
        public final long satelliteOverflow;
        public final long nmeaOverflow;
        public final long internalOverflow;
        public final long positionInputRejected;
        public final long satelliteInputRejected;
        public final long nmeaInputRejected;
        public final long internalInputRejected;

        private Snapshot(long submitted, long completed, long rejected,
                long inputRejected, long overflow, long failed, int pending, int peakPending,
                long lastQueueDelayNanos, long maxQueueDelayNanos,
                long positionOverflow, long satelliteOverflow,
                long nmeaOverflow, long internalOverflow,
                long positionInputRejected, long satelliteInputRejected,
                long nmeaInputRejected, long internalInputRejected) {
            this.submitted = Math.max(0L, submitted);
            this.completed = Math.max(0L, completed);
            this.rejected = Math.max(0L, rejected);
            this.inputRejected = Math.max(0L, inputRejected);
            this.overflow = Math.max(0L, overflow);
            this.failed = Math.max(0L, failed);
            this.pending = Math.max(0, pending);
            this.peakPending = Math.max(0, peakPending);
            this.lastQueueDelayNanos = Math.max(-1L, lastQueueDelayNanos);
            this.maxQueueDelayNanos = Math.max(0L, maxQueueDelayNanos);
            this.positionOverflow = Math.max(0L, positionOverflow);
            this.satelliteOverflow = Math.max(0L, satelliteOverflow);
            this.nmeaOverflow = Math.max(0L, nmeaOverflow);
            this.internalOverflow = Math.max(0L, internalOverflow);
            this.positionInputRejected = Math.max(0L, positionInputRejected);
            this.satelliteInputRejected = Math.max(0L, satelliteInputRejected);
            this.nmeaInputRejected = Math.max(0L, nmeaInputRejected);
            this.internalInputRejected = Math.max(0L, internalInputRejected);
        }

        public static Snapshot empty() {
            return new Snapshot(0L, 0L, 0L, 0L, 0L, 0L,
                    0, 0, -1L, 0L, 0L, 0L, 0L, 0L,
                    0L, 0L, 0L, 0L);
        }
    }

    private HandlerThread processingThread;
    private HandlerThread ingressThread;
    private Handler processingHandler;
    private Handler ingressHandler;
    private final AtomicLong submitted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong inputRejected = new AtomicLong();
    private final AtomicLong overflow = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicInteger peakPending = new AtomicInteger();
    private final AtomicLong lastQueueDelayNanos = new AtomicLong(-1L);
    private final AtomicLong maxQueueDelayNanos = new AtomicLong();
    private final AtomicLong positionOverflow = new AtomicLong();
    private final AtomicLong satelliteOverflow = new AtomicLong();
    private final AtomicLong nmeaOverflow = new AtomicLong();
    private final AtomicLong internalOverflow = new AtomicLong();
    private final AtomicLong positionInputRejected = new AtomicLong();
    private final AtomicLong satelliteInputRejected = new AtomicLong();
    private final AtomicLong nmeaInputRejected = new AtomicLong();
    private final AtomicLong internalInputRejected = new AtomicLong();
    private final ThreadLocal<Boolean> processingTask = new ThreadLocal<>();
    private volatile SnapshotListener snapshotListener;
    /** Un pipeline arrêté est terminal : un redémarrage crée une nouvelle instance. */
    private boolean stopped;

    public GnssEventPipeline() { }

    public GnssEventPipeline(SnapshotListener listener) {
        snapshotListener = listener;
    }

    public void setSnapshotListener(SnapshotListener listener) {
        snapshotListener = listener;
        publishSnapshot();
    }

    /** Démarre idempotemment les files d'entrée et de traitement. */
    public synchronized boolean start() {
        if (stopped) return false;
        if (processingHandler != null && ingressHandler != null) return true;

        HandlerThread processor = new HandlerThread(
                "gnss-events", Process.THREAD_PRIORITY_DEFAULT);
        HandlerThread ingress = new HandlerThread(
                "gnss-ingress", Process.THREAD_PRIORITY_DEFAULT);
        try {
            processor.start();
            Looper processingLooper = processor.getLooper();
            if (processingLooper == null) {
                stopped = true;
                processor.quitSafely();
                ingress.quitSafely();
                return false;
            }
            ingress.start();
            Looper ingressLooper = ingress.getLooper();
            if (ingressLooper == null) {
                stopped = true;
                processor.quitSafely();
                ingress.quitSafely();
                return false;
            }
            processingThread = processor;
            ingressThread = ingress;
            processingHandler = new Handler(processingLooper);
            ingressHandler = new Handler(ingressLooper);
            publishSnapshot();
            return true;
        } catch (RuntimeException failure) {
            stopped = true;
            try { processor.quitSafely(); } catch (RuntimeException ignored) { }
            try { ingress.quitSafely(); } catch (RuntimeException ignored) { }
            return false;
        }
    }

    /**
     * Handler d'entrée Android. Les callbacks doivent passer par
     * dispatchCallback() afin que leur traitement rejoigne la file bornée.
     */
    public synchronized Handler handler() {
        return ingressHandler;
    }

    /** Executor des API LocationManager récentes, sur la file bornée. */
    public Executor executor() { return executor(Channel.POSITION); }

    public Executor executor(Channel channel) {
        final Channel safeChannel = channel == null ? Channel.INTERNAL : channel;
        return command -> {
            if (command == null || !post(safeChannel, command)) {
                throw new RejectedExecutionException("File GNSS arrêtée, indisponible ou saturée");
            }
        };
    }

    /**
     * Soumet le traitement d'un callback arrivé sur le thread d'entrée.
     * Lorsque l'API récente l'a déjà exécuté dans la file (Executor), le
     * traitement est inline : aucun double passage ni réordonnancement.
     */
    public boolean dispatchCallback(Channel channel, Runnable callback) {
        if (callback == null) return false;
        if (Boolean.TRUE.equals(processingTask.get())) {
            callback.run();
            return true;
        }
        return post(channel, callback);
    }

    public boolean dispatchCallback(Runnable callback) {
        return dispatchCallback(Channel.INTERNAL, callback);
    }

    /** Comptabilise le rejet d'un événement trop volumineux avant mise en file. */
    public void reject(Channel channel) {
        // Entrée invalide/volumineuse : ce n'est pas une saturation de la
        // capacité FIFO. Les deux causes et le canal restent distingués.
        Channel safeChannel = channel == null ? Channel.INTERNAL : channel;
        rejected.incrementAndGet();
        inputRejected.incrementAndGet();
        switch (safeChannel) {
            case POSITION: positionInputRejected.incrementAndGet(); break;
            case SATELLITE: satelliteInputRejected.incrementAndGet(); break;
            case NMEA: nmeaInputRejected.incrementAndGet(); break;
            default: internalInputRejected.incrementAndGet(); break;
        }
        publishSnapshot();
    }

    /** Soumet une tâche à la file bornée, sans traitement de secours inline. */
    public boolean post(Runnable task) {
        return post(Channel.INTERNAL, task);
    }

    public boolean post(Channel channel, Runnable task) {
        if (task == null) return false;
        Channel safeChannel = channel == null ? Channel.INTERNAL : channel;
        synchronized (this) {
            Handler target = processingHandler;
            if (target == null) {
                rejected.incrementAndGet();
                publishSnapshot();
                return false;
            }
            int reserved = pending.incrementAndGet();
            if (reserved > MAX_PENDING_TASKS) {
                pending.decrementAndGet();
                rejected.incrementAndGet();
                overflow.incrementAndGet();
                incrementChannelOverflow(safeChannel);
                publishSnapshot();
                return false;
            }
            updatePeak(reserved);
            final long enqueuedAt = SystemClock.elapsedRealtimeNanos();
            submitted.incrementAndGet();
            boolean accepted;
            try {
                accepted = target.post(() -> runTask(task, enqueuedAt));
            } catch (RuntimeException postFailure) {
                accepted = false;
            }
            if (!accepted) {
                pending.decrementAndGet();
                submitted.decrementAndGet();
                rejected.incrementAndGet();
            }
            publishSnapshot();
            return accepted;
        }
    }

    private void runTask(Runnable task, long enqueuedAtNanos) {
        int waiting = pending.decrementAndGet();
        if (waiting < 0) pending.set(0);
        long now = SystemClock.elapsedRealtimeNanos();
        long delay = enqueuedAtNanos > 0L && now >= enqueuedAtNanos
                ? now - enqueuedAtNanos : -1L;
        lastQueueDelayNanos.set(delay);
        if (delay >= 0L) updatePeakDelay(delay);
        processingTask.set(Boolean.TRUE);
        try {
            task.run();
        } catch (RuntimeException callbackFailure) {
            failed.incrementAndGet();
        } finally {
            processingTask.remove();
            completed.incrementAndGet();
            publishSnapshot();
        }
    }

    private void updatePeak(int candidate) {
        int old;
        do {
            old = peakPending.get();
            if (candidate <= old) return;
        } while (!peakPending.compareAndSet(old, candidate));
    }

    private void updatePeakDelay(long candidate) {
        long old;
        do {
            old = maxQueueDelayNanos.get();
            if (candidate <= old) return;
        } while (!maxQueueDelayNanos.compareAndSet(old, candidate));
    }

    private void incrementChannelOverflow(Channel channel) {
        switch (channel) {
            case POSITION: positionOverflow.incrementAndGet(); break;
            case SATELLITE: satelliteOverflow.incrementAndGet(); break;
            case NMEA: nmeaOverflow.incrementAndGet(); break;
            default: internalOverflow.incrementAndGet(); break;
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(submitted.get(), completed.get(), rejected.get(),
                inputRejected.get(), overflow.get(), failed.get(), pending.get(), peakPending.get(),
                lastQueueDelayNanos.get(), maxQueueDelayNanos.get(),
                positionOverflow.get(), satelliteOverflow.get(),
                nmeaOverflow.get(), internalOverflow.get(),
                positionInputRejected.get(), satelliteInputRejected.get(),
                nmeaInputRejected.get(), internalInputRejected.get());
    }

    /** Sérialise aussi la publication pour qu'un lecteur ne voie jamais un snapshot ancien après un récent. */
    private synchronized void publishSnapshot() {
        SnapshotListener listener = snapshotListener;
        if (listener == null) return;
        try { listener.onSnapshot(snapshot()); }
        catch (RuntimeException ignored) { /* les diagnostics ne doivent pas tuer la file */ }
    }

    /** Arrête sans attente bloquante ; les tâches déjà acceptées sont drainées. */
    public void stop() {
        final HandlerThread oldProcessing;
        final HandlerThread oldIngress;
        synchronized (this) {
            if (stopped) return;
            stopped = true;
            oldProcessing = processingThread;
            oldIngress = ingressThread;
            processingThread = null;
            ingressThread = null;
            processingHandler = null;
            ingressHandler = null;
        }
        if (oldIngress != null) {
            try { oldIngress.quitSafely(); } catch (RuntimeException ignored) { }
        }
        if (oldProcessing != null) {
            try { oldProcessing.quitSafely(); } catch (RuntimeException ignored) { }
        }
        publishSnapshot();
    }

    public synchronized boolean isRunning() {
        return processingThread != null && processingHandler != null
                && ingressThread != null && ingressHandler != null;
    }

    public long submittedCount() { return submitted.get(); }
    public long completedCount() { return completed.get(); }
    public long rejectedCount() { return rejected.get(); }
    public long overflowCount() { return overflow.get(); }
    public long failedCount() { return failed.get(); }
    public int pendingCount() { return pending.get(); }
}
