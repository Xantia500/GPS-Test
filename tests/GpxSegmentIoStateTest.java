package com.example.gpstest;

/** Tests JVM de la machine d'état de l'ouverture asynchrone d'un segment GPX. */
public final class GpxSegmentIoStateTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        GpxSegmentIoState state = new GpxSegmentIoState();
        check(state.phase() == GpxSegmentIoState.Phase.OPENING,
                "un segment neuf commence en ouverture");
        check(state.isOpening(), "l'ouverture en attente est explicite");
        check(!state.canWrite(), "aucun point ne peut être écrit avant l'en-tête");
        check(state.markReady(), "l'ouverture réussie passe à READY");
        check(state.canWrite(), "le segment READY accepte les écritures");
        check(!state.isOpening(), "READY n'est plus un état d'ouverture");
        check(!state.markReady(), "une ouverture ne peut pas réussir deux fois");
        check(!state.failOpen(), "un segment ouvert ne peut plus devenir un échec d'ouverture");
        check(state.finishClose(), "la fermeture d'un segment READY confirme qu'un flux était ouvert");
        check(state.phase() == GpxSegmentIoState.Phase.CLOSED, "la fermeture mène à CLOSED");
        check(!state.canWrite(), "un segment fermé n'est plus inscriptible");
        check(!state.finishClose(), "une seconde fermeture est idempotente");

        GpxSegmentIoState failedOpen = new GpxSegmentIoState();
        check(failedOpen.failOpen(), "l'échec d'en-tête passe à FAILED");
        check(failedOpen.phase() == GpxSegmentIoState.Phase.FAILED, "FAILED est observable");
        check(!failedOpen.canWrite(), "un segment dont l'en-tête a échoué n'accepte aucun point");
        check(!failedOpen.markReady(), "un segment FAILED ne peut pas redevenir READY");
        check(!failedOpen.finishClose(), "fermer un segment FAILED ne prétend pas avoir un flux valide");
        check(failedOpen.phase() == GpxSegmentIoState.Phase.CLOSED,
                "le segment FAILED est finalement fermé");

        GpxSegmentIoState failedWrite = new GpxSegmentIoState();
        check(failedWrite.markReady(), "le segment devient prêt avant l'injection d'une erreur d'écriture");
        check(failedWrite.markWriteFailed(), "une erreur d'écriture est publiée dans l'état partagé");
        check(failedWrite.hasWriteFailed(), "l'échec d'écriture est observable par les autres threads");
        check(!failedWrite.isAcceptingPoints(), "un échec bloque immédiatement les nouvelles soumissions GNSS");
        check(!failedWrite.canWrite(), "un segment en erreur ne peut plus accepter de données sur le worker");
        check(failedWrite.phase() == GpxSegmentIoState.Phase.FAILED,
                "l'état de phase reflète l'échec d'écriture");
        check(!failedWrite.markWriteFailed(), "la publication répétée du même échec est idempotente");
        check(!failedWrite.finishClose(), "un segment en erreur n'est pas annoncé comme fermeture normale");
        check(failedWrite.isClosed(), "le segment en erreur peut ensuite être fermé");

        GpxSegmentIoState openFailureAfterReady = new GpxSegmentIoState();
        check(openFailureAfterReady.markReady(), "le flux atteint READY avant le premier checkpoint");
        check(openFailureAfterReady.markOpenFailed(),
                "un échec pendant le premier checkpoint requalifie la transaction d'ouverture");
        check(openFailureAfterReady.hasOpenFailed() && !openFailureAfterReady.canWrite(),
                "un échec post-READY de l'ouverture bloque toute écriture ultérieure");

        GpxSegmentIoState failedBeforeReady = new GpxSegmentIoState();
        check(failedBeforeReady.markWriteFailed(),
                "un échec de mise en file peut arriver pendant que l'ouverture attend");
        check(!failedBeforeReady.markReady(),
                "une ouverture en attente ne peut pas rétablir READY après un échec déjà publié");
        check(!failedBeforeReady.canWrite() && !failedBeforeReady.isAcceptingPoints(),
                "l'échec précoce reste terminal pour les soumissions et écritures");

        GpxSegmentIoState openFailure = new GpxSegmentIoState();
        check(openFailure.failOpen(), "l'échec d'ouverture bloque le segment");
        check(openFailure.hasOpenFailed() && openFailure.hasWriteFailed(),
                "l'échec d'en-tête est distingué d'un échec d'écriture après ouverture");
        check(!openFailure.isAcceptingPoints(), "un échec d'ouverture interdit immédiatement les points");

        concurrentReadyAndCloseNeverResurrects();

        GpxSegmentIoState neverStarted = new GpxSegmentIoState();
        check(!neverStarted.finishClose(),
                "le repli ferme un segment dont l'ouverture n'a pas abouti sans prétendre avoir un flux prêt");
        check(neverStarted.phase() == GpxSegmentIoState.Phase.CLOSED,
                "le repli rend l'état terminal");
        check(!neverStarted.markReady(), "une ouverture tardive ne peut pas ressusciter un segment fermé");

        System.out.printf("GpxSegmentIoStateTest : %d réussis, %d échoués%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void concurrentReadyAndCloseNeverResurrects() {
        final int rounds = 200;
        for (int i = 0; i < rounds; i++) {
            GpxSegmentIoState state = new GpxSegmentIoState();
            java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            Thread opener = new Thread(() -> {
                ready.countDown();
                await(start);
                state.markReady();
            }, "segment-open-race");
            Thread closer = new Thread(() -> {
                ready.countDown();
                await(start);
                state.stopAcceptingPoints();
                state.finishClose();
            }, "segment-close-race");
            opener.start();
            closer.start();
            try {
                if (!ready.await(2, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new AssertionError("les threads de course ne sont pas prêts");
                }
                start.countDown();
                opener.join(2_000L);
                closer.join(2_000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("course ouverture/fermeture interrompue", interrupted);
            }
            check(!opener.isAlive() && !closer.isAlive(),
                    "course ouverture/fermeture terminée " + i);
            check(state.isClosed() && !state.canWrite() && !state.isAcceptingPoints(),
                    "aucune ouverture tardive ne ressuscite le segment fermé " + i);
            check(!state.markReady(), "READY est refusé après fermeture " + i);
        }
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            if (!latch.await(2, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new AssertionError("barrière de synchronisation non libérée");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("attente interrompue", interrupted);
        }
    }

    private static void check(boolean condition, String message) {
        if (condition) {
            passed++;
            System.out.println("OK   " + message);
        } else {
            failed++;
            System.err.println("FAIL " + message);
        }
    }
}
