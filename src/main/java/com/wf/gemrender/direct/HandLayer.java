package com.wf.gemrender.direct;

import com.mojang.blaze3d.platform.GlStateManager;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.GlPrograms;
import com.wf.gemrender.render.GlState;

import static org.lwjgl.opengl.GL33C.*;

/**
 * {@link DirectPass#HAND} supersampling: the pass draws into an {@code n}x layer (own depth, cleared transparent),
 * box-downsampled over the target ({@code ONE, ONE_MINUS_SRC_ALPHA}; the layer holds premultiplied colour). Iris guest
 * path and 26.1: not applied.
 */
public final class HandLayer {
    private static final int MAX_SIDE = 8192;
    private static final String VERSION = "#version 330 core\n";

    private static int factor = 1;
    private static boolean failed;
    private static boolean active;
    private static boolean logged;

    private static int framebuffer;
    private static int color;
    private static int mask;
    private static int depth;
    private static int width;
    private static int height;
    private static int program;
    private static int vao;
    private static int scaleLoc;
    private static int originLoc;
    private static int blurLoc;
    private static int viewSizeLoc;
    private static float blurNext;
    private static float blur;

    private static int previousFramebuffer;
    private static boolean previousScissor;
    private static int effective;
    private static final int[] VIEWPORT = new int[4];

    private HandLayer() {
    }

    /** Next HAND flush only; {@code n} < 2 => off. Layer depth is not in the target: depth-tested overlays drawn after the flush (scope lens, reticle) need {@code 1}. */
    public static void supersample(int n) {
        factor = n;
    }

    /** Next HAND flush only; rear-sight defocus radius, final-resolution px; 0 => off. */
    public static void rearBlur(float px) {
        blurNext = px;
    }

    static boolean active() {
        return active;
    }

    static boolean begin() {
        //? if >=1.21.11 {
        /*return false;
        *///?} else {
        active = false;
        int requested = factor;
        factor = 1;
        blur = blurNext;
        blurNext = 0;
        if (requested < 2 || failed) {
            return false;
        }
        glGetIntegerv(GL_VIEWPORT, VIEWPORT);
        if (VIEWPORT[2] <= 0 || VIEWPORT[3] <= 0) {
            return false;
        }
        effective = Math.min(requested, MAX_SIDE / Math.max(VIEWPORT[2], VIEWPORT[3]));
        if (effective < 2) {
            return false;
        }
        try {
            ensure(VIEWPORT[2] * effective, VIEWPORT[3] * effective);
        } catch (RuntimeException e) {
            failed = true;
            GemRender.LOGGER.error("Hand supersampling disabled", e);
            return false;
        }
        previousFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        previousScissor = glIsEnabled(GL_SCISSOR_TEST);
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        GlStateManager._viewport(0, 0, width, height);
        GlStateManager._disableScissorTest();
        GlState.colorMask(true, true, true, true);
        GlStateManager._depthMask(true);
        GlState.clearColor(0, 0, 0, 0);
        glClearDepth(1.0);
        GlState.clear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        if (!logged) {
            logged = true;
            GemRender.LOGGER.info("Hand supersampling {}x: {}x{} layer", effective, width, height);
        }
        active = true;
        return true;
        //?}
    }

    /** Restores framebuffer + viewport, composites. Callers restore blend / depth / program. */
    static void end() {
        if (!active) {
            return;
        }
        active = false;
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, previousFramebuffer);
        GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
        if (previousScissor) {
            GlStateManager._enableScissorTest();
        }

        GlStateManager._glUseProgram(program);
        glUniform1i(scaleLoc, effective);
        glUniform2i(originLoc, VIEWPORT[0], VIEWPORT[1]);
        glUniform1f(blurLoc, blur * effective);
        glUniform2f(viewSizeLoc, VIEWPORT[2], VIEWPORT[3]);
        GlStateManager._activeTexture(GL_TEXTURE0);
        int boundTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
        int boundSampler = glGetInteger(GL_SAMPLER_BINDING);
        glBindSampler(0, 0);
        GlStateManager._bindTexture(color);
        GlStateManager._activeTexture(GL_TEXTURE1);
        int boundMask = glGetInteger(GL_TEXTURE_BINDING_2D);
        int boundMaskSampler = glGetInteger(GL_SAMPLER_BINDING);
        glBindSampler(1, 0);
        GlStateManager._bindTexture(mask);
        GlStateManager._activeTexture(GL_TEXTURE0);

        GlState.enableBlend();
        GlStateManager._blendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask(false);
        GlStateManager._disableCull();
        GlState.colorMask(true, true, true, true);
        GlStateManager._glBindVertexArray(vao);
        glDrawArrays(GL_TRIANGLES, 0, 3);

        GlStateManager._bindTexture(boundTexture);
        glBindSampler(0, boundSampler);
        GlStateManager._activeTexture(GL_TEXTURE1);
        GlStateManager._bindTexture(boundMask);
        glBindSampler(1, boundMaskSampler);
        GlStateManager._activeTexture(GL_TEXTURE0);
    }

    private static void ensure(int w, int h) {
        if (program == 0) {
            try {
                program = GlPrograms.link("hand_layer",
                        VERSION + GlPrograms.resource(GemRender.MOD_ID, "shaders/hand_layer.vert"),
                        VERSION + GlPrograms.resource(GemRender.MOD_ID, "shaders/hand_layer.frag"));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            scaleLoc = glGetUniformLocation(program, "_gr_scale");
            originLoc = glGetUniformLocation(program, "_gr_origin");
            blurLoc = glGetUniformLocation(program, "_gr_blur");
            viewSizeLoc = glGetUniformLocation(program, "_gr_viewSize");
            int previous = glGetInteger(GL_CURRENT_PROGRAM);
            GlStateManager._glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "_gr_layer"), 0);
            glUniform1i(glGetUniformLocation(program, "_gr_mask"), 1);
            GlStateManager._glUseProgram(previous);
            int previousVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
            vao = glGenVertexArrays();
            GlStateManager._glBindVertexArray(previousVao);
        }
        if (framebuffer != 0 && w == width && h == height) {
            return;
        }
        int previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
        int previousRenderbuffer = glGetInteger(GL_RENDERBUFFER_BINDING);
        int previousDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        if (framebuffer == 0) {
            framebuffer = glGenFramebuffers();
            color = glGenTextures();
            mask = glGenTextures();
            depth = glGenRenderbuffers();
        }
        width = w;
        height = h;
        for (int texture : new int[]{color, mask}) {
            GlStateManager._bindTexture(texture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        }
        glBindRenderbuffer(GL_RENDERBUFFER, depth);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h);
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT2, GL_TEXTURE_2D, mask, 0);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth);
        glDrawBuffers(new int[]{GL_COLOR_ATTACHMENT0, GL_NONE, GL_COLOR_ATTACHMENT2});
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, previousDraw);
        glBindRenderbuffer(GL_RENDERBUFFER, previousRenderbuffer);
        GlStateManager._bindTexture(previousTexture);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Hand layer incomplete: 0x" + Integer.toHexString(status));
        }
    }
}
