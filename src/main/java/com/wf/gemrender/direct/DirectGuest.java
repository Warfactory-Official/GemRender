package com.wf.gemrender.direct;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Shaderpack route for {@link DirectPass#LEVEL}, {@link DirectPass#HAND} and {@link DirectPass#SHADOW}: copies draw
 * through the pack's own programs. {@link DirectPass#GUI} never takes it.
 */
public interface DirectGuest {
    boolean active();

    boolean shadowPass();

    /** {@code out} = projection * modelView the next {@link #flush} draws with (shadow camera in the shadow pass). */
    Matrix4f viewProjection(Matrix4f out);

    /** Bones and morphs uploaded and bound; {@code batches} non-empty. */
    void flush(DirectPass pass, List<? extends Batch> batches);

    /**
     * Glint copies of {@link #flush}ed batches through the pack's glint program: {@code texture} scrolled by
     * {@code textureMatrix} over the mesh-position glint coordinate, added, depth equal.
     */
    void flushGlint(DirectPass pass, List<? extends Batch> batches, ResourceLocation texture, Matrix4f textureMatrix);

    /** Resource reload: GemRender's GLSL may have changed. */
    void release();

    interface Batch {
        DirectMaterial material();

        /** Blended pile: the material's mode or a translucent submit. */
        boolean blended();

        ResourceLocation texture();

        /** Non-null => slot UV spans this sprite of {@link #texture}. */
        @Nullable
        TextureAtlasSprite sprite();

        /** {@link TextureSlots#emissionMask}: alpha of {@link #texture} is no opacity. */
        boolean emissionMask();

        int instances();

        /** Guest VAO: locations 0..14 as {@code direct.vert}, 15 = {@code ResidentMesh} extras. */
        void draw();
    }
}
