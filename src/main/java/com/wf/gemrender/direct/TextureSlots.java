package com.wf.gemrender.direct;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Texture per slot name ({@link com.wf.gemrender.gltf.GemRenderGltfModel#slotMeshes}) for one submit; {@code null} =>
 * that slot's meshes not drawn. Batched per (mesh, texture).
 */
@FunctionalInterface
public interface TextureSlots {
    TextureSlots NONE = slot -> null;

    /** Every slot -> {@code texture}; interned per texture (no allocation after the first call). Render thread. */
    static TextureSlots all(ResourceLocation texture) {
        return AllSlots.of(texture);
    }

    @Nullable
    ResourceLocation texture(String slot);

    /** Non-null => {@code slot}'s UV 0..1 spans this sprite in its atlas; {@link #texture} unused for {@code slot}. */
    @Nullable
    default TextureAtlasSprite sprite(String slot) {
        return null;
    }

    /** {@code true} => {@code slot}'s meshes unlit: texture colour as is, no shading, lightmap or dynamic lights. */
    default boolean emissive(String slot) {
        return false;
    }

    /**
     * {@code true} (and not {@link #emissive}) => {@code slot}'s texture alpha is a per-pixel emission mask: 1 = unlit,
     * 0 = lit as the vehicle is; alpha is not coverage.
     */
    default boolean emissionMask(String slot) {
        return false;
    }
}
