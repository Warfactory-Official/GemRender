package com.wf.gemrender.vector;

import com.wf.gemrender.asset.ModelCache;
import net.minecraft.resources.ResourceLocation;

import java.util.concurrent.ForkJoinPool;

/** Declared SVG assets; re-parsed after every resource reload ({@code GemRenderModels} drives it). */
public final class SvgImages {
    /** Model loader pool FORBIDDEN: its startup queue held HUD icons back 55 s. */
    private static final ModelCache<SvgImage> CACHE = ModelCache.rendered("GemRender SVG", SvgImage::load,
            (id, image) -> image.dispose(), ForkJoinPool.commonPool());

    private SvgImages() {
    }

    /** Lazy and idempotent; hold in a {@code static final}. {@code get()} is null until parsed. */
    public static ModelCache.Handle<SvgImage> handle(ResourceLocation id) {
        return CACHE.handle(id);
    }

    public static void reload() {
        CACHE.reload();
    }

    public static void quiesce() {
        CACHE.quiesce();
    }
}
