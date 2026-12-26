package com.wf.gemrender.asset;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;

/**
 * Loader threads over two lanes. Urgent = something draws it now; passive = wanted later, runs only while no urgent
 * task waits. {@link LoadPace} sets how many run at once.
 */
final class LoadQueue implements Executor {
    /** An admission limit can move without a signal: frame times, heap. */
    private static final long POLL_MS = 25;

    private final String name;
    private final int width;
    private final LoadPace pace;
    private final ArrayDeque<Task> urgent = new ArrayDeque<>();
    private final ArrayDeque<Task> passive = new ArrayDeque<>();
    private int threads;
    private int idle;
    private int active;

    LoadQueue(String name, int width, LoadPace pace) {
        this.name = name;
        this.width = width;
        this.pace = pace;
    }

    static final class Task {
        private final Runnable work;

        private Task(Runnable work) {
            this.work = work;
        }
    }

    @Override
    public void execute(Runnable work) {
        submit(work, true);
    }

    synchronized Task submit(Runnable work, boolean now) {
        Task task = new Task(work);
        (now ? urgent : passive).add(task);
        if (idle == 0 && threads < width) {
            Thread thread = new Thread(this::run, name + " #" + ++threads);
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.start();
        }
        notifyAll();
        return task;
    }

    /** Passive lane, in order, never two at once. */
    Executor serial() {
        return new Executor() {
            private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
            private boolean running;

            @Override
            public synchronized void execute(Runnable work) {
                waiting.add(work);
                if (!running) {
                    next();
                }
            }

            private synchronized void next() {
                Runnable work = waiting.poll();
                running = work != null;
                if (running) {
                    submit(() -> {
                        try {
                            work.run();
                        } finally {
                            next();
                        }
                    }, false);
                }
            }
        };
    }

    /** No-op once started. */
    synchronized void promote(Task task) {
        if (passive.remove(task)) {
            urgent.add(task);
            notifyAll();
        }
    }

    /** False => already started; it will finish. */
    synchronized boolean cancel(Task task) {
        return urgent.remove(task) || passive.remove(task);
    }

    private void run() {
        while (true) {
            Task task = take();
            try {
                task.work.run();
            } finally {
                synchronized (this) {
                    active--;
                    pace.loading(active > 0);
                    notifyAll();
                }
            }
        }
    }

    private synchronized Task take() {
        idle++;
        while (true) {
            ArrayDeque<Task> lane = urgent.isEmpty() ? passive : urgent;
            // One always runs: a tight heap or a slow frame thins loading, never stops it.
            if (!lane.isEmpty() && (active == 0 || active < pace.limit(width, lane == urgent))) {
                idle--;
                active++;
                pace.loading(true);
                return lane.poll();
            }
            try {
                wait(lane.isEmpty() ? 0 : POLL_MS);
            } catch (InterruptedException e) {
                // Daemon pool, never interrupted by design.
            }
        }
    }
}
