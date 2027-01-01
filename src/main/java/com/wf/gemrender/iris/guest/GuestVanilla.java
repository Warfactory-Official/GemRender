package com.wf.gemrender.iris.guest;

import com.mojang.blaze3d.systems.RenderSystem;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ExtendedShader;
import net.irisshaders.iris.targets.RenderTargets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

//? if >=1.21.11 {
/*import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.opengl.Uniform;
import com.wf.gemrender.direct.DirectVanilla;
import com.wf.gemrender.mixin.direct26.GlBufferAccessor;
import com.wf.gemrender.render.Vanilla;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL31C;

import java.util.HashMap;
*///?} else {
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
//?}

/** What vanilla hands an Iris program with a draw. */
final class GuestVanilla {
    private GuestVanilla() {
    }

    //? if >=1.21.11 {
    /*//? if >=26.1 {
    /^// Iris binds white over units 1 and 2 unless the draw brought these.
    private static final HashMap<String, Object> SAMPLERS = new HashMap<>();

    static {
        SAMPLERS.put("Sampler1", null);
        SAMPLERS.put("Sampler2", null);
    }
    ^///?}

    record Frame(GpuBufferSlice transforms) {
    }

    static Frame frame(Matrix4f textureMatrix) {
        return new Frame(RenderSystem.getDynamicUniforms()
                .writeTransform(new Matrix4f(RenderSystem.getModelViewMatrix()), new Vector4f(1.0f), new Vector3f(),
                        textureMatrix));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void apply(IrisRenderingPipeline pipeline, ExtendedShader shader, Frame frame, ResourceLocation texture) {
        AbstractTexture albedo = Minecraft.getInstance()
                .getTextureManager()
                .getTexture(texture);
        pipeline.onSetAlbedoTex(albedo.getTextureView());
        //? if >=26.1 {
        /^shader.iris$setupState((HashMap) SAMPLERS, albedo.getTextureView());
        ^///?} else {
        shader.iris$setupState(albedo.getTextureView());
        //?}
        DirectVanilla.bindTexture(0, texture);
        DirectVanilla.bindLightAndOverlay(1, 2);
        block(shader, "DynamicTransforms", frame.transforms());
        block(shader, "Projection", RenderSystem.getProjectionMatrixBuffer());
        block(shader, "Fog", RenderSystem.getShaderFog());
        block(shader, "Globals", RenderSystem.getGlobalSettingsUniform()
                .slice());
    }

    private static void block(ExtendedShader shader, String name, GpuBufferSlice slice) {
        if (shader.getUniform(name) instanceof Uniform.Ubo block) {
            GL31C.glBindBufferRange(GL31C.GL_UNIFORM_BUFFER, block.blockBinding(),
                    ((GlBufferAccessor) slice.buffer()).gemrender$handle(), slice.offset(), slice.length());
        }
    }

    static void clear(ExtendedShader shader) {
        shader.iris$clearState();
    }

    static void endGlint() {
        releaseTextures();
    }

    static void lightAndOverlay() {
    }

    static void releaseTextures() {
        DirectVanilla.unbindTextures(0, 1, 2);
    }

    static int id(ExtendedShader shader) {
        return shader.getProgramId();
    }

    static int id(AbstractTexture texture) {
        return Vanilla.textureId(texture.getTexture());
    }

    static int depth(RenderTargets targets) {
        return Vanilla.textureId(targets.getDepthTexture());
    }
    *///?} else {
    record Frame(Matrix4f modelView, Matrix4f projection, Window window) {
    }

    static Frame frame(Matrix4f textureMatrix) {
        RenderSystem.setTextureMatrix(textureMatrix);
        return new Frame(new Matrix4f(RenderSystem.getModelViewMatrix()),
                new Matrix4f(RenderSystem.getProjectionMatrix()), Minecraft.getInstance()
                .getWindow());
    }

    static void clear(ExtendedShader shader) {
        shader.clear();
    }

    static void endGlint() {
        RenderSystem.resetTextureMatrix();
    }

    static void lightAndOverlay() {
        GameRenderer renderer = Minecraft.getInstance().gameRenderer;
        renderer.lightTexture()
                .turnOnLightLayer();
        renderer.overlayTexture()
                .setupOverlayColor();
    }

    static void releaseTextures() {
        GameRenderer renderer = Minecraft.getInstance().gameRenderer;
        renderer.lightTexture()
                .turnOffLightLayer();
        renderer.overlayTexture()
                .teardownOverlayColor();
    }

    static int id(ExtendedShader shader) {
        return shader.getId();
    }

    static int id(AbstractTexture texture) {
        return texture.getId();
    }

    static int depth(RenderTargets targets) {
        return targets.getDepthTexture();
    }
    //?}

    //? if >=1.21 && <1.21.11 {
    static void apply(IrisRenderingPipeline pipeline, ExtendedShader shader, Frame frame, ResourceLocation texture) {
        RenderSystem.setShaderTexture(0, texture);
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, frame.modelView(), frame.projection(), frame.window());
        shader.apply();
    }
    //?}

    //? if <1.21 {
    /*static void apply(IrisRenderingPipeline pipeline, ExtendedShader shader, Frame frame, ResourceLocation texture) {
        RenderSystem.setShaderTexture(0, texture);
        // 1.20.1 has no setDefaultUniforms: VertexBuffer._drawWithShader's sequence.
        for (int i = 0; i < 12; i++) {
            shader.setSampler("Sampler" + i, RenderSystem.getShaderTexture(i));
        }
        set(shader.MODEL_VIEW_MATRIX, u -> u.set(frame.modelView()));
        set(shader.PROJECTION_MATRIX, u -> u.set(frame.projection()));
        set(shader.INVERSE_VIEW_ROTATION_MATRIX, u -> u.set(RenderSystem.getInverseViewRotationMatrix()));
        set(shader.COLOR_MODULATOR, u -> u.set(RenderSystem.getShaderColor()));
        set(shader.GLINT_ALPHA, u -> u.set(RenderSystem.getShaderGlintAlpha()));
        set(shader.FOG_START, u -> u.set(RenderSystem.getShaderFogStart()));
        set(shader.FOG_END, u -> u.set(RenderSystem.getShaderFogEnd()));
        set(shader.FOG_COLOR, u -> u.set(RenderSystem.getShaderFogColor()));
        set(shader.FOG_SHAPE, u -> u.set(RenderSystem.getShaderFogShape().getIndex()));
        set(shader.TEXTURE_MATRIX, u -> u.set(RenderSystem.getTextureMatrix()));
        set(shader.GAME_TIME, u -> u.set(RenderSystem.getShaderGameTime()));
        set(shader.SCREEN_SIZE, u -> u.set((float) frame.window().getWidth(), (float) frame.window().getHeight()));
        set(shader.LINE_WIDTH, u -> u.set(RenderSystem.getShaderLineWidth()));
        RenderSystem.setupShaderLights(shader);
        shader.apply();
    }

    private static void set(@org.jetbrains.annotations.Nullable com.mojang.blaze3d.shaders.Uniform uniform,
                            java.util.function.Consumer<com.mojang.blaze3d.shaders.Uniform> value) {
        if (uniform != null) {
            value.accept(uniform);
        }
    }
    *///?}
}
