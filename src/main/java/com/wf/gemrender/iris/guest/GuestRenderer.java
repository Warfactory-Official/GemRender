package com.wf.gemrender.iris.guest;

import com.wf.gemrender.render.GlState;
import com.mojang.blaze3d.platform.GlStateManager;
import com.wf.gemrender.direct.DirectGuest;
import com.wf.gemrender.direct.DirectMaterial;
import com.wf.gemrender.direct.DirectPass;
import com.wf.gemrender.mixin.iris.IrisRenderingPipelineAccessor;
import com.wf.gemrender.render.PassState;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ExtendedShader;
import net.irisshaders.iris.targets.RenderTargets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL11C.GL_ALPHA;
import static org.lwjgl.opengl.GL11C.GL_BLEND;
import static org.lwjgl.opengl.GL11C.GL_EQUAL;
import static org.lwjgl.opengl.GL11C.GL_LEQUAL;
import static org.lwjgl.opengl.GL11C.GL_SRC_COLOR;
import static org.lwjgl.opengl.GL11C.GL_ZERO;
import static org.lwjgl.opengl.GL11C.GL_ONE;
import static org.lwjgl.opengl.GL11C.GL_ONE_MINUS_SRC_ALPHA;
import static org.lwjgl.opengl.GL11C.GL_SRC_ALPHA;
import static org.lwjgl.opengl.GL11C.GL_TEXTURE_2D;
import static org.lwjgl.opengl.GL11C.glEnable;
import static org.lwjgl.opengl.GL14C.GL_FUNC_ADD;
import static org.lwjgl.opengl.GL14C.GL_MAX;
import static org.lwjgl.opengl.GL14C.glBlendEquation;
import static org.lwjgl.opengl.GL14C.glBlendFuncSeparate;
import static org.lwjgl.opengl.GL20C.glUniform1i;
import static org.lwjgl.opengl.GL20C.glUniform4f;
import static org.lwjgl.opengl.GL30C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_SWIZZLE_A;

/**
 * Draws a direct pass through the pack: the program Iris would pick for the vanilla entity render type, bound and
 * fed exactly as a vanilla draw at this point would be. Blended copies take wavelet OIT when {@link ForwardOit}
 * accepts the translucent program, else source-over in queue order with depth written (entity translucent).
 */
final class GuestRenderer {
    /** Iris's SHADOW_ENTITIES_CUTOUT alpha test, which it gives translucent entities too. */
    private static final float SHADOW_TRANSLUCENT_CUTOFF = 0.1f;

    private static final PassState STATE = new PassState();

    private GuestRenderer() {
    }

    /** {@link DirectGuest#flushGlint}: vanilla glint state (added, depth equal, no depth write). */
    static void flushGlint(IrisRenderingPipeline pipeline, List<? extends DirectGuest.Batch> batches,
                           ResourceLocation texture, Matrix4f textureMatrix) {
        GuestPrograms.track(pipeline);
        GuestProgram program = GuestPrograms.get(pipeline, Role.GLINT, 0.0f, null);
        if (program == null || batches.isEmpty()) {
            return;
        }
        GuestVanilla.Frame frame = GuestVanilla.frame(textureMatrix);
        STATE.saveDeep();
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_EQUAL);
        GlState.colorMask(true, true, true, true);
        try {
            for (DirectGuest.Batch batch : batches) {
                GlState.enableBlend();
                GlStateManager._blendFuncSeparate(GL_SRC_COLOR, GL_ONE, GL_ZERO, GL_ONE);
                GlStateManager._depthMask(false);
                cull(!batch.material()
                        .doubleSided());
                ExtendedShader shader = apply(pipeline, program, batch, frame, texture, true);
                batch.draw();
                GuestVanilla.clear(shader);
            }
        } finally {
            GuestVanilla.endGlint();
            GlStateManager._depthFunc(GL_LEQUAL);
            GlStateManager._depthMask(true);
            STATE.restore();
        }
    }

    static void flush(IrisRenderingPipeline pipeline, DirectPass pass, List<? extends DirectGuest.Batch> batches) {
        GuestPrograms.track(pipeline);

        GuestVanilla.Frame frame = GuestVanilla.frame(new Matrix4f());
        STATE.saveDeep();
        GuestVanilla.lightAndOverlay();
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_LEQUAL);
        GlState.colorMask(true, true, true, true);
        try {
            if (pass == DirectPass.SHADOW) {
                for (DirectGuest.Batch batch : batches) {
                    DirectMaterial material = batch.material();
                    float cutoff = batch.blended() ? SHADOW_TRANSLUCENT_CUTOFF : material.alphaCutoff();
                    draw(pipeline, GuestPrograms.get(pipeline, Role.SHADOW, cutoff, null), batch, frame, false, false);
                }
                return;
            }

            Role opaque = pass == DirectPass.HAND ? Role.HAND : Role.ENTITIES;
            Role translucent = pass == DirectPass.HAND ? Role.HAND_TRANSLUCENT : Role.ENTITIES_TRANSLUCENT;
            List<DirectGuest.Batch> blended = new ArrayList<>();
            for (DirectGuest.Batch batch : batches) {
                DirectMaterial material = batch.material();
                if (batch.blended()) {
                    blended.add(batch);
                } else {
                    draw(pipeline, GuestPrograms.get(pipeline, opaque, material.alphaCutoff(), null), batch, frame, false,
                            !material.doubleSided());
                }
            }
            if (blended.isEmpty()) {
                return;
            }
            ForwardOit oit = GuestPrograms.oit(pipeline, translucent);
            if (oit == null || !oit(pipeline, translucent, oit, blended, frame)) {
                for (DirectGuest.Batch batch : blended) {
                    DirectMaterial material = batch.material();
                    draw(pipeline, GuestPrograms.get(pipeline, translucent, material.alphaCutoff(), null), batch, frame, true,
                            !material.doubleSided());
                }
            }
        } finally {
            GuestVanilla.releaseTextures();
            GlState.blendEquation(GL_FUNC_ADD);
            STATE.restore();
        }
    }

    /** {@code program} null => pack lacks it; logged at build. */
    private static void draw(IrisRenderingPipeline pipeline, GuestProgram program, DirectGuest.Batch batch, GuestVanilla.Frame frame, boolean blend,
                             boolean cull) {
        if (program == null) {
            return;
        }
        if (blend) {
            GlState.enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        } else {
            GlState.disableBlend();
        }
        GlStateManager._depthMask(true);
        cull(cull);
        // TODO per-pixel glow: packs take emission from LabPBR specular only; the whole slot is full bright.
        if (batch.emissionMask()) {
            alpha(batch.texture(), GL_ONE);
        }
        ExtendedShader shader = apply(pipeline, program, batch, frame);
        batch.draw();
        GuestVanilla.clear(shader);
        if (batch.emissionMask()) {
            alpha(batch.texture(), GL_ALPHA);
        }
    }

    /** What a sample of {@code texture} returns as alpha. */
    private static void alpha(ResourceLocation texture, int source) {
        GlStateManager._bindTexture(GuestVanilla.id(Minecraft.getInstance()
                .getTextureManager()
                .getTexture(texture)));
        GlStateManager._texParameter(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_A, source);
    }

    private static ExtendedShader apply(IrisRenderingPipeline pipeline, GuestProgram program, DirectGuest.Batch batch, GuestVanilla.Frame frame) {
        return apply(pipeline, program, batch, frame, batch.texture(), false);
    }

    private static ExtendedShader apply(IrisRenderingPipeline pipeline, GuestProgram program, DirectGuest.Batch batch, GuestVanilla.Frame frame,
                                        ResourceLocation texture, boolean glint) {
        ExtendedShader shader = program.shader();
        GuestVanilla.apply(pipeline, shader, frame, texture);
        glUniform1i(program.glintUv(), glint ? 1 : 0);
        TextureAtlasSprite sprite = batch.sprite();
        if (sprite == null) {
            glUniform4f(program.uvRegion(), 0.0f, 0.0f, 1.0f, 1.0f);
        } else {
            glUniform4f(program.uvRegion(), sprite.getU0(), sprite.getV0(), sprite.getU1() - sprite.getU0(),
                    sprite.getV1() - sprite.getV0());
        }
        return shader;
    }

    private static void cull(boolean cull) {
        if (cull) {
            GlStateManager._enableCull();
        } else {
            GlStateManager._disableCull();
        }
    }

    /** False: a producer failed to build (logged); caller draws native. */
    private static boolean oit(IrisRenderingPipeline pipeline, Role role, ForwardOit oit,
                               List<DirectGuest.Batch> batches, GuestVanilla.Frame frame) {
        GuestProgram target = GuestPrograms.get(pipeline, role, 0.0f, null);
        if (target == null) {
            return false;
        }
        GuestProgram[][] producers = new GuestProgram[OitPass.values().length][batches.size()];
        for (OitPass pass : OitPass.values()) {
            for (int i = 0; i < batches.size(); i++) {
                producers[pass.ordinal()][i] = GuestPrograms.get(pipeline, role, batches.get(i)
                        .material()
                        .alphaCutoff(), pass);
                if (producers[pass.ordinal()][i] == null) {
                    return false;
                }
            }
        }

        RenderTargets renderTargets = ((IrisRenderingPipelineAccessor) pipeline).gemrender$renderTargets();
        GuestOitTargets targets = GuestOit.targets(oit);
        targets.prepare(GuestVanilla.depth(renderTargets), renderTargets.getCurrentWidth(),
                renderTargets.getCurrentHeight());

        for (OitPass pass : OitPass.values()) {
            int framebuffer = switch (pass) {
                case DEPTH_RANGE -> targets.depthRangeFbo();
                case COEFFICIENTS -> targets.coefficientsFbo();
                case EVALUATE -> targets.accumulateFbo();
            };
            for (int i = 0; i < batches.size(); i++) {
                DirectGuest.Batch batch = batches.get(i);
                ExtendedShader shader = apply(pipeline, producers[pass.ordinal()][i], batch, frame);
                // apply() bound the pack's framebuffer and blend, per buffer behind GlStateManager's cache:
                // producers own both, set uncached.
                GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
                GlState.enableBlend();
                glEnable(GL_BLEND);
                int equation = pass == OitPass.DEPTH_RANGE ? GL_MAX : GL_FUNC_ADD;
                GlState.blendEquation(equation);
                glBlendEquation(equation);
                GlStateManager._blendFuncSeparate(GL_ONE, GL_ONE, GL_ONE, GL_ONE);
                glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ONE, GL_ONE);
                GlStateManager._depthMask(false);
                cull(!batch.material()
                        .doubleSided());
                GuestOit.bindProducerTextures(oit, pass);
                batch.draw();
                GuestVanilla.clear(shader);
            }
        }
        GuestOit.unbindProducerTextures(oit);
        GlState.blendEquation(GL_FUNC_ADD);

        target.target(pipeline)
                .bind();
        GuestOit.composite(oit);
        return true;
    }
}
