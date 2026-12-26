package com.wf.gemrender.asset;

import org.jetbrains.annotations.ApiStatus;

import java.util.Arrays;

/**
 * Share of the loader threads the game can spare: frame times while loading against those just before it. No level
 * open => all of them.
 */
@ApiStatus.Internal
public final class LoadPace {
    public static final LoadPace HERE = new LoadPace();

    static final int WINDOW = 30;
    private static final long PAUSE_NANOS = 1_000_000_000L;
    private static final long UNKNOWN_FRAME = 16_700_000L;
    private static final long SLACK_NANOS = 1_000_000L;
    private static final double START = 0.5;
    private static final double FLOOR = 0.1;
    private static final double PASSIVE = 0.5;
    private static final double HEAP_HIGH = 0.80;

    private final long[] times = new long[WINDOW];
    private int count;
    private long last;
    private long calm;
    private boolean windowLoaded;
    private boolean inLevel;
    private volatile boolean loading;
    private volatile double share = 1.0;

    void loading(boolean now) {
        loading = now;
    }

    /** Render thread, once per frame. */
    public void frame(long now, boolean level) {
        long took = now - last;
        last = now;
        if (level != inLevel) {
            inLevel = level;
            share = level ? START : 1.0;
            calm = 0;
            count = 0;
            return;
        }
        if (!level) {
            return;
        }
        if (took > PAUSE_NANOS) {
            count = 0;
            return;
        }
        if (count == 0) {
            windowLoaded = false;
        }
        windowLoaded |= loading;
        times[count++] = took;
        if (count < WINDOW) {
            return;
        }
        count = 0;
        Arrays.sort(times);
        long slow = times[WINDOW * 9 / 10];
        if (!windowLoaded) {
            calm = slow;
            share = Math.max(share, START);
            return;
        }
        long budget = calm == 0 ? UNKNOWN_FRAME : calm + calm / 5 + SLACK_NANOS;
        share = slow > budget ? Math.max(FLOOR, share * 0.6) : Math.min(1.0, share + 0.15);
    }

    double share() {
        return share;
    }

    /** Threads one encoder may split its work over. */
    public int threads(int most) {
        return Math.max(1, (int) Math.round(most * share));
    }

    int limit(int width, boolean urgent) {
        double part = urgent ? share : share * PASSIVE;
        return Math.max(1, (int) Math.round(width * (pressured() ? part / 4 : part)));
    }

    private static boolean pressured() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory() > HEAP_HIGH * runtime.maxMemory();
    }
}
