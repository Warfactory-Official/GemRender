package com.wf.gemrender.vector;

import com.wf.gemrender.asset.ModelCache;
import net.minecraft.resources.ResourceLocation;

/** Declared SVG assets; re-parsed after every resource reload ({@code GemRenderModels} drives it). */
public final class SvgImages {
    private static final ModelCache<SvgImage> CACHE =
            ModelCache.rendered("GemRender SVG", SvgImage::load, (id, image) -> image.dispose());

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
