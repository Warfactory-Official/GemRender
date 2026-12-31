package dev.djefrey.colorwheel.util;

import net.minecraft.client.Minecraft;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class AccumulateTimer
{
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final float delay;

    private ScheduledFuture<?> future = null;

    public AccumulateTimer(float delay)
    {
        this.delay = delay;
    }

    public void request(Runnable task)
    {
        if (future != null && !future.isDone())
        {
            future.cancel(false);
        }

        // Chat lays text out as it is added, and from 1.21.11 baking a glyph off the client thread throws.
        future = scheduler.schedule(() -> Minecraft.getInstance().execute(task), (long) (delay * 1000000), TimeUnit.MICROSECONDS);
    }
}
