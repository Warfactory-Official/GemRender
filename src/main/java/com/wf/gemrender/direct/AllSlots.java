package com.wf.gemrender.direct;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/** {@link TextureSlots#all} interning. */
final class AllSlots {
    private static final Map<ResourceLocation, TextureSlots> BY_TEXTURE = new HashMap<>();

    private AllSlots() {
    }

    static TextureSlots of(ResourceLocation texture) {
        TextureSlots slots = BY_TEXTURE.get(texture);
        if (slots == null) {
            slots = slot -> texture;
            BY_TEXTURE.put(texture, slots);
        }
        return slots;
    }
}
