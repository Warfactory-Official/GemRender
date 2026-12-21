package com.wf.gemrender.asset;

/**
 * Holds a loader thread back while the heap is tight and another import is running.
 *
 * <p>Never deadlocks: the only import running is always admitted, and a waiter gives up after
 * {@link #MAX_WAIT_MS}, so pressure thins concurrency but cannot stop a reload.
 */
final class Admission {
    private static final double HIGH_WATER = 0.80;
    private static final long MAX_WAIT_MS = 500;
    private static final long POLL_MS = 25;
    private static final Object LOCK = new Object();
    private static int active;

    private Admission() {
    }

    static void enter() {
        synchronized (LOCK) {
            long deadline = System.nanoTime() + MAX_WAIT_MS * 1_000_000L;
            while (active > 0 && pressured() && System.nanoTime() < deadline) {
                try {
                    LOCK.wait(POLL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread()
                            .interrupt();
                    break;
                }
            }
            active++;
        }
    }

    static void leave() {
        synchronized (LOCK) {
            active--;
            LOCK.notifyAll();
        }
    }

    private static boolean pressured() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory() > HIGH_WATER * runtime.maxMemory();
    }
}
