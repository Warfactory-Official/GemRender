package com.wf.gemrender.render;

import com.mojang.blaze3d.systems.RenderSystem;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;

public final class RenderThread {
    /** Own queue: RenderSystem.recordRenderCall replays everything in one frame, 14 sheets = 420 ms. */
    private static final Steps QUEUE = new Steps();

    private RenderThread() {
    }

    /** Now on the render thread, else queued; one FIFO queue for every caller. */
    public static void later(Runnable work) {
        steps(() -> {
            work.run();
            return true;
        });
    }

    /** As {@link #later}; {@code step} is called until it answers true, over as many frames as that takes. */
    public static void steps(BooleanSupplier step) {
        if (!RenderSystem.isOnRenderThread()) {
            QUEUE.add(step);
            return;
        }
        while (!step.getAsBoolean()) {
            Thread.onSpinWait();
        }
    }

    /** Render thread. */
    static void run(long nanos) {
        QUEUE.run(nanos);
    }

    /** Render thread. Everything queued, however long it takes. */
    public static void finish() {
        QUEUE.run(Long.MAX_VALUE);
    }

    static final class Steps {
        private final ConcurrentLinkedQueue<BooleanSupplier> steps = new ConcurrentLinkedQueue<>();

        void add(BooleanSupplier step) {
            steps.add(step);
        }

        /** The last step may overrun {@code nanos}. */
        void run(long nanos) {
            long start = System.nanoTime();
            BooleanSupplier next;
            while ((next = steps.peek()) != null) {
                boolean done = true;
                try {
                    done = next.getAsBoolean();
                } finally {
                    if (done) {
                        steps.remove();
                    }
                }
                if (System.nanoTime() - start >= nanos) {
                    return;
                }
            }
        }
    }
}
