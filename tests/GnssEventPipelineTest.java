package com.example.gpstest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Garantit l'ordre FIFO et l'exécution non concurrente du pipeline GNSS. */
public final class GnssEventPipelineTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        AtomicLong lastPublishedSubmitted = new AtomicLong();
        AtomicLong lastPublishedCompleted = new AtomicLong();
        AtomicLong lastPublishedRejected = new AtomicLong();
        AtomicLong lastPublishedInputRejected = new AtomicLong();
        AtomicBoolean snapshotRegressed = new AtomicBoolean();
        GnssEventPipeline pipeline = new GnssEventPipeline(snapshot -> {
            if (snapshot.submitted < lastPublishedSubmitted.getAndSet(snapshot.submitted)
                    || snapshot.completed < lastPublishedCompleted.getAndSet(snapshot.completed)
                    || snapshot.rejected < lastPublishedRejected.getAndSet(snapshot.rejected)
                    || snapshot.inputRejected < lastPublishedInputRejected.getAndSet(snapshot.inputRejected)) {
                snapshotRegressed.set(true);
            }
        });
        check(pipeline.start(), "le pipeline démarre");
        check(pipeline.start(), "le démarrage est idempotent");

        final int count = 80;
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        for (int i = 0; i < count; i++) {
            final int value = i;
            check(pipeline.post(() -> {
                int now = active.incrementAndGet();
                maxActive.accumulateAndGet(now, Math::max);
                order.add(value);
                active.decrementAndGet();
            }), "événement " + i + " accepté");
        }

        // Une barrière ajoutée après les événements est exécutée par le même
        // Handler FIFO. À son entrée, le finally de chaque événement précédent
        // a donc déjà incrémenté completed : aucun réveil prématuré du test.
        CountDownLatch batchDrained = new CountDownLatch(1);
        AtomicLong completedAtBatchBarrier = new AtomicLong(-1L);
        check(pipeline.post(() -> {
            completedAtBatchBarrier.set(pipeline.completedCount());
            batchDrained.countDown();
        }), "barrière FIFO de fin de lot acceptée");
        check(batchDrained.await(5, TimeUnit.SECONDS),
                "la barrière confirme le traitement de tous les événements");
        check(order.size() == count, "aucun événement n'est perdu");
        boolean fifo = true;
        for (int i = 0; i < order.size(); i++) if (order.get(i) != i) { fifo = false; break; }
        check(fifo, "ordre FIFO conservé");
        check(maxActive.get() == 1, "aucun callback exécuté en concurrence");
        check(pipeline.submittedCount() == count + 1,
                "compteur submitted inclut la barrière FIFO");
        check(completedAtBatchBarrier.get() == count,
                "completed inclut tous les événements avant la barrière");
        check(pipeline.rejectedCount() == 0, "aucune soumission rejetée");

        check(pipeline.post(() -> { throw new IllegalStateException("fixture"); }),
                "un callback qui échouera est accepté dans la file");
        CountDownLatch recoveryBarrier = new CountDownLatch(1);
        AtomicInteger failedAtRecoveryBarrier = new AtomicInteger(-1);
        AtomicLong completedAtRecoveryBarrier = new AtomicLong(-1L);
        check(pipeline.post(() -> {
            // Cette tâche ne peut démarrer qu'après le catch et le finally du
            // callback fautif, grâce à la sérialisation FIFO du même Handler.
            failedAtRecoveryBarrier.set((int) pipeline.failedCount());
            completedAtRecoveryBarrier.set(pipeline.completedCount());
            recoveryBarrier.countDown();
        }), "la file accepte une barrière après le callback fautif");
        check(recoveryBarrier.await(5, TimeUnit.SECONDS),
                "le pipeline reste opérationnel après une exception de callback");
        check(failedAtRecoveryBarrier.get() == 1,
                "l'exception de callback est comptabilisée avant la barrière");
        check(completedAtRecoveryBarrier.get() == count + 2,
                "completed inclut le callback fautif avant la barrière suivante");

        // Un callback exécuté via l'Executor moderne est déjà dans la file :
        // dispatchCallback doit alors rester inline, sans double mise en file.
        CountDownLatch inlineDone = new CountDownLatch(1);
        AtomicLong submittedBeforeInline = new AtomicLong(-1L);
        AtomicLong submittedAfterInline = new AtomicLong(-1L);
        check(pipeline.post(GnssEventPipeline.Channel.POSITION, () -> {
            submittedBeforeInline.set(pipeline.submittedCount());
            pipeline.dispatchCallback(GnssEventPipeline.Channel.NMEA, inlineDone::countDown);
            submittedAfterInline.set(pipeline.submittedCount());
        }), "tâche de test du dispatch inline acceptée");
        check(inlineDone.await(5, TimeUnit.SECONDS), "dispatchCallback inline exécuté");
        CountDownLatch inlineBarrier = new CountDownLatch(1);
        check(pipeline.post(inlineBarrier::countDown), "barrière après dispatch inline acceptée");
        check(inlineBarrier.await(5, TimeUnit.SECONDS), "barrière inline terminée");
        check(submittedBeforeInline.get() == submittedAfterInline.get(),
                "un callback déjà sur la file n'est pas compté ni mis en file deux fois");

        // Le Handler exposé par le pipeline est un thread d'entrée distinct ;
        // son callback rejoint ensuite la file de traitement bornée.
        CountDownLatch ingressDone = new CountDownLatch(1);
        android.os.Handler ingress = pipeline.handler();
        check(ingress != null && ingress.post(() ->
                pipeline.dispatchCallback(GnssEventPipeline.Channel.SATELLITE,
                        ingressDone::countDown)), "callback accepté par le handler d'entrée");
        check(ingressDone.await(5, TimeUnit.SECONDS),
                "callback ingress renvoyé vers le worker de traitement");

        pipeline.reject(GnssEventPipeline.Channel.NMEA);
        GnssEventPipeline.Snapshot inputRejected = pipeline.snapshot();
        check(inputRejected.inputRejected == 1L && inputRejected.rejected == 1L
                        && inputRejected.overflow == 0L
                        && inputRejected.nmeaInputRejected == 1L,
                "une entrée NMEA invalide est distinguée de la saturation FIFO et du canal");

        // Surcharge déterministe : une tâche bloque le worker, puis la borne
        // de 512 tâches en attente doit refuser le 513e événement sans fallback.
        CountDownLatch blockerEntered = new CountDownLatch(1);
        CountDownLatch releaseBlocker = new CountDownLatch(1);
        check(pipeline.post(() -> {
            blockerEntered.countDown();
            try { releaseBlocker.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }), "tâche bloquante acceptée pour tester la borne");
        check(blockerEntered.await(5, TimeUnit.SECONDS), "worker bloqué au point attendu");
        CountDownLatch queuedTail = new CountDownLatch(1);
        boolean allBoundedTasksAccepted = true;
        for (int i = 0; i < GnssEventPipeline.MAX_PENDING_TASKS; i++) {
            final int item = i;
            if (!pipeline.post(GnssEventPipeline.Channel.POSITION, () -> {
                if (item == GnssEventPipeline.MAX_PENDING_TASKS - 1) queuedTail.countDown();
            })) allBoundedTasksAccepted = false;
        }
        check(allBoundedTasksAccepted,
                "les 512 tâches de capacité sont toutes acceptées");
        check(pipeline.pendingCount() == GnssEventPipeline.MAX_PENDING_TASKS,
                "la file d'attente ne dépasse pas 512 tâches");
        check(!pipeline.post(GnssEventPipeline.Channel.NMEA, () -> { }),
                "la 513e tâche en attente est rejetée explicitement");
        GnssEventPipeline.Snapshot overloaded = pipeline.snapshot();
        check(overloaded.overflow == 1L && overloaded.positionOverflow == 0L
                        && overloaded.nmeaOverflow == 1L,
                "la surcharge est attribuée au canal NMEA concerné");
        check(overloaded.peakPending == GnssEventPipeline.MAX_PENDING_TASKS,
                "le pic de file respecte strictement la capacité");
        releaseBlocker.countDown();
        check(queuedTail.await(5, TimeUnit.SECONDS), "les tâches acceptées sont drainées");
        long drainDeadline = System.currentTimeMillis() + 2000L;
        while (pipeline.pendingCount() > 0 && System.currentTimeMillis() < drainDeadline) {
            Thread.sleep(5L);
        }
        check(pipeline.pendingCount() == 0, "la file revient à zéro après drainage");
        check(pipeline.snapshot().maxQueueDelayNanos >= 0L,
                "la durée d'attente FIFO est exposée dans le snapshot");
        CountDownLatch finalSnapshotBarrier = new CountDownLatch(1);
        check(pipeline.post(finalSnapshotBarrier::countDown),
                "barrière finale des snapshots acceptée");
        check(finalSnapshotBarrier.await(5, TimeUnit.SECONDS),
                "barrière finale des snapshots exécutée");
        long completionDeadline = System.currentTimeMillis() + 2000L;
        while (pipeline.completedCount() < pipeline.submittedCount()
                && System.currentTimeMillis() < completionDeadline) {
            Thread.sleep(2L);
        }
        check(pipeline.completedCount() == pipeline.submittedCount(),
                "toutes les tâches acceptées sont terminées avant la vérification des snapshots");
        check(!snapshotRegressed.get(),
                "la publication des diagnostics ne régresse jamais entre threads concurrents");

        pipeline.stop();
        check(!pipeline.isRunning(), "stop libère le handler du pipeline");
        check(!pipeline.start(), "un pipeline arrêté est terminal et ne redémarre pas");
        check(!pipeline.post(() -> { }), "événement refusé après arrêt");
        check(pipeline.rejectedCount() == 3, "compteur rejected inclut entrée invalide, surcharge et arrêt");
        pipeline.stop();
        check(!pipeline.isRunning(), "stop est idempotent");

        // Un arrêt pendant une activité ne doit pas abandonner les tâches
        // déjà acceptées dans la FIFO de traitement.
        GnssEventPipeline draining = new GnssEventPipeline();
        check(draining.start(), "pipeline de drainage démarré");
        CountDownLatch drainBlockerEntered = new CountDownLatch(1);
        CountDownLatch releaseDrainBlocker = new CountDownLatch(1);
        check(draining.post(() -> {
            drainBlockerEntered.countDown();
            try { releaseDrainBlocker.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }), "tâche de drainage bloquante acceptée");
        check(drainBlockerEntered.await(5, TimeUnit.SECONDS), "tâche bloquante de drainage démarrée");
        final int drainCount = 24;
        AtomicInteger drained = new AtomicInteger();
        CountDownLatch drainTail = new CountDownLatch(1);
        boolean allDrainTasksAccepted = true;
        for (int i = 0; i < drainCount; i++) {
            final int item = i;
            if (!draining.post(() -> {
                drained.incrementAndGet();
                if (item == drainCount - 1) drainTail.countDown();
            })) allDrainTasksAccepted = false;
        }
        check(allDrainTasksAccepted, "toutes les tâches avant arrêt sont acceptées");
        draining.stop();
        check(!draining.isRunning() && !draining.start(),
                "l'arrêt désactive les soumissions et interdit la réouverture de la même instance");
        releaseDrainBlocker.countDown();
        check(drainTail.await(5, TimeUnit.SECONDS),
                "la dernière tâche acceptée est drainée après stop()");
        check(drained.get() == drainCount,
                "aucune tâche acceptée avant stop() n'est perdue");

        System.out.printf("GnssEventPipelineTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean condition, String label) {
        if (condition) { passed++; System.out.println("OK   " + label); }
        else { failed++; System.err.println("FAIL " + label); }
    }
}
