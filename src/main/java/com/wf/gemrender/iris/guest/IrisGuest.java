package com.wf.gemrender.iris.guest;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.direct.DirectGuest;
import com.wf.gemrender.direct.DirectPass;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.direct.DirectVanilla;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shadows.ShadowRenderer;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.List;

/** Loaded only once Iris is known present. */
public final class IrisGuest implements DirectGuest {
    private IrisGuest() {
    }

    public static void install() {
        DirectRenderer.installGuest(new IrisGuest());
    }

    @Override
    public boolean active() {
        // Iris keeps the last world's pipeline on the title screen, where nothing composites its targets
        return Minecraft.getInstance().level != null && Iris.getPipelineManager()
                .getPipelineNullable() instanceof IrisRenderingPipeline;
    }

    @Override
    public boolean shadowPass() {
        return ShadowRenderer.ACTIVE;
    }

    @Override
    public Matrix4f viewProjection(Matrix4f out) {
        return out.set(DirectVanilla.projection())
                .mul(RenderSystem.getModelViewMatrix());
    }

    @Override
    public void flush(DirectPass pass, List<? extends Batch> batches) {
        GuestRenderer.flush((IrisRenderingPipeline) Iris.getPipelineManager()
                .getPipelineNullable(), pass, batches);
    }

    @Override
    public void flushGlint(DirectPass pass, List<? extends Batch> batches, ResourceLocation texture,
                           Matrix4f textureMatrix) {
        GuestRenderer.flushGlint((IrisRenderingPipeline) Iris.getPipelineManager()
                .getPipelineNullable(), batches, texture, textureMatrix);
    }

    @Override
    public void release() {
        GuestPrograms.release();
    }
}
