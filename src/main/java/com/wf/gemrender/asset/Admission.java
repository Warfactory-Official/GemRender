package com.wf.gemrender.asset;

import net.minecraft.client.Minecraft;

/**
 * Holds a loader thread back while the heap is tight and another import is running, and, with a level open, past half
 * the pool: a screen asking for fifty models at once took every core from the frame.
 *
 * <p>Never deadlocks: the only import running is always admitted, and a waiter gives up after
 * {@link #MAX_WAIT_MS}, so pressure thins concurrency but cannot stop a reload.
 */
final class Admission {
    private static final double HIGH_WATER = 0.80;
    private static final long MAX_WAIT_MS = 500;
    private static final long POLL_MS = 25;
    private static final int MIN_IN_LEVEL = 2;
    private static final Object LOCK = new Object();
    private static int active;

    private Admission() {
    }

    /** {@code pool}: loader threads. */
    static void enter(int pool) {
        synchronized (LOCK) {
            while (active >= Math.max(MIN_IN_LEVEL, pool / 2) && inLevel()) {
                if (!await()) {
                    break;
                }
            }
            long deadline = System.nanoTime() + MAX_WAIT_MS * 1_000_000L;
            while (active > 0 && pressured() && System.nanoTime() < deadline) {
                if (!await()) {
                    break;
                }
            }
            active++;
        }
    }

    /** No client (unit tests) => false. */
    private static boolean inLevel() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft != null && minecraft.level != null;
    }

    /** Lock held; false => interrupted. */
    private static boolean await() {
        try {
            LOCK.wait(POLL_MS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread()
                    .interrupt();
            return false;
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
