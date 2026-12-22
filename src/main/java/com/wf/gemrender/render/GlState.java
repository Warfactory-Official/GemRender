package com.wf.gemrender.render;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL46C;
import org.lwjgl.opengl.GLCapabilities;

public final class GlState {
    private GlState() {
    }

    /**
     * Rebinds a program saved by {@code GL_CURRENT_PROGRAM}. Saved one deleted while current (vanilla pipeline compile,
     * reload) is freed once unbound => rebinding it = GL_INVALID_VALUE; 0 then.
     */
    public static void restoreProgram(int previous) {
        org.lwjgl.opengl.GL20C.glUseProgram(previous != 0 && org.lwjgl.opengl.GL20C.glIsProgram(previous) ? previous : 0);
    }

    /**
     * Mesa: bound {@code GL_PARAMETER_BUFFER} => its first word caps non-count indirect draws; Voxy leaves its count
     * buffer bound. Before every such draw; result -> {@link #restoreParameterBuffer}.
     */
    public static int unbindParameterBuffer() {
        GLCapabilities caps = GL.getCapabilities();
        if (!caps.OpenGL46 && !caps.GL_ARB_indirect_parameters) {
            return 0;
        }
        int previous = GL11C.glGetInteger(GL46C.GL_PARAMETER_BUFFER_BINDING);
        if (previous != 0) {
            GL15C.glBindBuffer(GL46C.GL_PARAMETER_BUFFER, 0);
        }
        return previous;
    }

    public static void restoreParameterBuffer(int previous) {
        if (previous != 0) {
            GL15C.glBindBuffer(GL46C.GL_PARAMETER_BUFFER, previous);
        }
    }

    public static void colorMask(boolean red, boolean green, boolean blue, boolean alpha) {

        //? if >=26.1 {
		/*GlStateManager._colorMask(
				(red ? com.mojang.blaze3d.pipeline.ColorTargetState.WRITE_RED : 0)
						| (green ? com.mojang.blaze3d.pipeline.ColorTargetState.WRITE_GREEN : 0)
						| (blue ? com.mojang.blaze3d.pipeline.ColorTargetState.WRITE_BLUE : 0)
						| (alpha ? com.mojang.blaze3d.pipeline.ColorTargetState.WRITE_ALPHA : 0));
        *///?} else {
        GlStateManager._colorMask(red, green, blue, alpha);
        //?}
    }

    public static void enableBlend() {
        GlStateManager._enableBlend();
    }

    public static void disableBlend() {
        GlStateManager._disableBlend();
    }

    public static void blendEquation(int mode) {
        //? if >=26.1 {
        /*GL14C.glBlendEquation(mode);
        *///?} else {
        GlStateManager._blendEquation(mode);
        //?}
    }

    public static void clearColor(float red, float green, float blue, float alpha) {
        //? if >=26.1 {
        /*GL11C.glClearColor(red, green, blue, alpha);
        *///?} else {
        GlStateManager._clearColor(red, green, blue, alpha);
        //?}
    }

    public static void clear(int mask) {
        //? if >=26.1 {
        /*GlStateManager._clear(mask);
        *///?} else {
        GlStateManager._clear(mask, false);
        //?}
    }

    public static int pointSampler(int unit) {
        //? if >=26.1 {
		/*int previous = GL11C.glGetInteger(org.lwjgl.opengl.GL33C.GL_SAMPLER_BINDING);
		org.lwjgl.opengl.GL33C.glBindSampler(unit,
				((com.mojang.blaze3d.opengl.GlSampler) com.mojang.blaze3d.systems.RenderSystem
						.getSamplerCache()
						.getClampToEdge(com.mojang.blaze3d.textures.FilterMode.NEAREST)).getId());
		return previous;
        *///?} else {
        return 0;
        //?}
    }

    public static void restoreSampler(int unit, int sampler) {
        //? if >=26.1 {
        /*org.lwjgl.opengl.GL33C.glBindSampler(unit, sampler);
        *///?}
    }

    public static int activeTexture() {
        //? if >=26.1 {
        /*return GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        *///?} else {
        return GlStateManager._getActiveTexture();
        //?}
    }

    /** Default unpack layout before a client-memory upload: vanilla's NativeImage uploads leave ROW_LENGTH / SKIP_* set. */
    public static void resetUnpack() {
        GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, 0);
        GL11C.glPixelStorei(GL12C.GL_UNPACK_IMAGE_HEIGHT, 0);
        GL11C.glPixelStorei(GL12C.GL_UNPACK_SKIP_IMAGES, 0);
    }
}
