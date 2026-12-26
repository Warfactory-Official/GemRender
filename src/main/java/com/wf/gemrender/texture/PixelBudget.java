package com.wf.gemrender.texture;

import com.wf.gemrender.Hardware;

/** Off-heap pixels of the sheets being painted, all loader threads together. Heap checks do not see them. */
final class PixelBudget {
    static final PixelBudget HERE = new PixelBudget((long) Hardware.HERE.pick("gemrender.loadPixelsMb",
            Hardware.HERE.heap(), 384, 768, 1536) << 20);

    private final long max;
    private long used;

    PixelBudget(long max) {
        this.max = max;
    }

    /** Waits for room; a sheet over the whole budget runs alone. One per thread: nesting deadlocks. */
    synchronized Lease take(long bytes) {
        boolean interrupted = false;
        while (used > 0 && used + bytes > max) {
            try {
                wait();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        used += bytes;
        return () -> give(bytes);
    }

    private synchronized void give(long bytes) {
        used -= bytes;
        notifyAll();
    }

    interface Lease extends AutoCloseable {
        @Override
        void close();
    }
}
