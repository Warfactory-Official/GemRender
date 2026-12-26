package com.wf.gemrender.texture;

import com.wf.gemrender.Hardware;
import com.wf.gemrender.asset.LoadPace;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;

/** One sheet's independent parts over helper threads. The caller works too => finishes even with every helper busy. */
final class Spread {
    private static final int WIDTH = Hardware.HERE.workers("gemrender.sheetHelpers", 0.5, 16);
    private static final Executor HELPERS = helpers();

    private Spread() {
    }

    private static Executor helpers() {
        AtomicInteger counter = new AtomicInteger();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(WIDTH, WIDTH, 10, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), work -> {
            Thread thread = new Thread(work, "GemRender sheet helper #" + counter.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    /** Runs {@code part} for 0..count-1; returns when all have ended, throwing the first failure. */
    static void over(int count, IntConsumer part) {
        AtomicInteger next = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch left = new CountDownLatch(count);
        Runnable work = () -> {
            for (int i = next.getAndIncrement(); i < count; i = next.getAndIncrement()) {
                try {
                    if (failure.get() == null) {
                        part.accept(i);
                    }
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                } finally {
                    left.countDown();
                }
            }
        };
        int helpers = Math.min(count, LoadPace.HERE.threads(WIDTH)) - 1;
        for (int i = 0; i < helpers; i++) {
            HELPERS.execute(work);
        }
        work.run();

        boolean interrupted = false;
        while (true) {
            try {
                left.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Throwable thrown = failure.get();
        if (thrown instanceof RuntimeException e) {
            throw e;
        }
        if (thrown instanceof Error e) {
            throw e;
        }
    }
}
