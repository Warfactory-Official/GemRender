package com.wf.gemrender.texture;

import com.wf.gemrender.GemRender;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Full sheets on their way to replace a preview. A cancelled or superseded one never reaches its id. */
final class SheetUpgrades {
    private final Map<ResourceLocation, Object> live = new ConcurrentHashMap<>();
    private final Executor encoder;
    private final Executor render;

    SheetUpgrades(Executor encoder, Executor render) {
        this.encoder = encoder;
        this.render = render;
    }

    /** {@code full}: encoder thread; null => the preview stays. Queue the preview's registration first. */
    void request(ResourceLocation id, Supplier<Swap> full) {
        Object ticket = new Object();
        live.put(id, ticket);
        encoder.execute(() -> {
            if (live.get(id) != ticket) {
                return;
            }
            Swap swap = build(id, full);
            if (swap == null) {
                live.remove(id, ticket);
                return;
            }
            render.execute(() -> {
                if (live.remove(id, ticket)) {
                    swap.apply();
                } else {
                    swap.discard();
                }
            });
        });
    }

    void cancel(ResourceLocation id) {
        live.remove(id);
    }

    int pending() {
        return live.size();
    }

    @Nullable
    private static Swap build(ResourceLocation id, Supplier<Swap> full) {
        try {
            return full.get();
        } catch (RuntimeException | Error e) {
            GemRender.LOGGER.error("Could not build the full sheet of {}; it stays at preview resolution", id, e);
            return null;
        }
    }

    /** Render thread: exactly one of the two. */
    interface Swap {
        void apply();

        void discard();
    }
}
