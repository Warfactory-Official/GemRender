package com.wf.gemrender.water;

import com.mojang.blaze3d.platform.GlStateManager;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.GlPrograms;
import com.wf.gemrender.render.Vanilla;

import java.io.IOException;
import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE0;
import static org.lwjgl.opengl.GL20C.*;
import static org.lwjgl.opengl.GL30C.*;

/**
 * Bloom of the glow emission: {@link Absorbance} emission (whole stack, {@code E} before transmittance) ->
 * Karis-weighted half-res prefilter -> 13-tap downsample chain -> tent upsample accumulating back up -> added to the
 * bound frame target. Linear in {@code E}: whole-stack emission blurred once, whichever half composites it.
 * {@code -Dgemrender.bloom=false} off; {@code -Dgemrender.bloomIntensity} scale (default 0.6).
 */
final class Bloom {
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("gemrender.bloom"));
    private static final float INTENSITY = Float.parseFloat(System.getProperty("gemrender.bloomIntensity", "0.6"));
    private static final int LEVELS = 6;
    private static final int MIN_SIZE = 4;
    private static final String MOD = GemRender.MOD_ID;
    private static final String VERSION = "#version 420 core\n";
    private static final int UNIT_FULL = 0;
    private static final int UNIT_REDUCED = 1;

    private int prefilter;
    private int down;
    private int up;
    private int vao;
    private int prefilterFactorLoc;
    private int upDstLoc;
    private int upScaleLoc;
    private final int[] texture = new int[LEVELS];
    private final int[] fbo = new int[LEVELS];
    private final int[] width = new int[LEVELS];
    private final int[] height = new int[LEVELS];
    private int levels;
    private int sizeW = -1;
    private int sizeH = -1;
    private boolean created;
    private boolean failed;

    private boolean ensureCreated() {
        if (created) {
            return true;
        }
        if (failed) {
            return false;
        }
        try {
            String vert = VERSION + GlPrograms.resource(MOD, "shaders/water_split.vert");
            prefilter = GlPrograms.link("bloom_down0", vert,
                    VERSION + GlPrograms.resource(MOD, "shaders/bloom_down0.frag"));
            GlStateManager._glUseProgram(prefilter);
            glUniform1i(glGetUniformLocation(prefilter, "_gr_full"), UNIT_FULL);
            glUniform1i(glGetUniformLocation(prefilter, "_gr_reduced"), UNIT_REDUCED);
            prefilterFactorLoc = glGetUniformLocation(prefilter, "_gr_factor");
            down = GlPrograms.link("bloom_down", vert, VERSION + GlPrograms.resource(MOD, "shaders/bloom_down.frag"));
            GlStateManager._glUseProgram(down);
            glUniform1i(glGetUniformLocation(down, "_gr_src"), UNIT_FULL);
            up = GlPrograms.link("bloom_up", vert, VERSION + GlPrograms.resource(MOD, "shaders/bloom_up.frag"));
            GlStateManager._glUseProgram(up);
            glUniform1i(glGetUniformLocation(up, "_gr_src"), UNIT_FULL);
            upDstLoc = glGetUniformLocation(up, "_gr_dst");
            upScaleLoc = glGetUniformLocation(up, "_gr_scale");
            GlStateManager._glUseProgram(0);
            vao = glGenVertexArrays();
            created = true;
            return true;
        } catch (RuntimeException | IOException e) {
            failed = true;
            GemRender.LOGGER.error("Bloom disabled: its shaders failed to build. Glow keeps its plain emission.", e);
            return false;
        }
    }

    private void ensureTargets(int w, int h) {
        if (sizeW == w && sizeH == h) {
            return;
        }
        release();
        sizeW = w;
        sizeH = h;
        levels = 0;
        int lw = w;
        int lh = h;
        int previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
        int previousFbo = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            for (int i = 0; i < LEVELS; i++) {
                lw = Math.max(1, (lw + 1) / 2);
                lh = Math.max(1, (lh + 1) / 2);
                if (i > 0 && (lw < MIN_SIZE || lh < MIN_SIZE)) {
                    break;
                }
                width[i] = lw;
                height[i] = lh;
                texture[i] = glGenTextures();
                GlStateManager._bindTexture(texture[i]);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, lw, lh, 0, GL_RGBA, GL_FLOAT, (ByteBuffer) null);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                fbo[i] = glGenFramebuffers();
                GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture[i], 0);
                levels++;
            }
        } finally {
            GlStateManager._bindTexture(previousTexture);
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, previousFbo);
        }
    }

    private void release() {
        for (int i = 0; i < levels; i++) {
            glDeleteTextures(texture[i]);
            glDeleteFramebuffers(fbo[i]);
        }
        levels = 0;
    }

    /** Adds this frame's glow bloom to the draw target bound now. No-op without glow this frame. */
    void apply(Absorbance a) {
        if (!ENABLED || INTENSITY <= 0f || !a.glowFrame() || !ensureCreated()) {
            return;
        }
        int w = Vanilla.mainTarget().width;
        int h = Vanilla.mainTarget().height;
        ensureTargets(w, h);
        int prevFbo = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int prevProgram = glGetInteger(GL_CURRENT_PROGRAM);
        int prevVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int prevActive = glGetInteger(GL_ACTIVE_TEXTURE);
        int[] viewport = new int[4];
        glGetIntegerv(GL_VIEWPORT, viewport);
        boolean prevDepthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
        boolean prevBlend = glIsEnabled(GL_BLEND);
        boolean prevDepthTest = glIsEnabled(GL_DEPTH_TEST);
        int[] prevBound = new int[2];
        for (int i = 0; i < 2; i++) {
            GlStateManager._activeTexture(GL_TEXTURE0 + i);
            prevBound[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
        }
        try {
            GlStateManager._disableDepthTest();
            GlStateManager._depthMask(false);
            GlStateManager._disableBlend();
            GlStateManager._glBindVertexArray(vao);

            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, fbo[0]);
            GlStateManager._viewport(0, 0, width[0], height[0]);
            GlStateManager._glUseProgram(prefilter);
            glUniform1i(prefilterFactorLoc, a.reducedFrame() ? a.frameFactor() : 0);
            bind(UNIT_FULL, a.emissionTexture());
            bind(UNIT_REDUCED, a.reducedFrame() ? a.reducedEmissionTexture() : 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);

            GlStateManager._glUseProgram(down);
            for (int i = 1; i < levels; i++) {
                GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
                GlStateManager._viewport(0, 0, width[i], height[i]);
                bind(UNIT_FULL, texture[i - 1]);
                glDrawArrays(GL_TRIANGLES, 0, 3);
            }

            GlStateManager._glUseProgram(up);
            GlStateManager._enableBlend();
            GlStateManager._blendFuncSeparate(GL_ONE, GL_ONE, GL_ONE, GL_ONE);
            glUniform1f(upScaleLoc, 1f);
            for (int i = levels - 2; i >= 0; i--) {
                GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
                GlStateManager._viewport(0, 0, width[i], height[i]);
                glUniform2f(upDstLoc, width[i], height[i]);
                bind(UNIT_FULL, texture[i + 1]);
                glDrawArrays(GL_TRIANGLES, 0, 3);
            }

            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, prevFbo);
            GlStateManager._viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            glUniform2f(upDstLoc, viewport[2], viewport[3]);
            glUniform1f(upScaleLoc, INTENSITY);
            bind(UNIT_FULL, texture[0]);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        } finally {
            for (int i = 1; i >= 0; i--) {
                GlStateManager._activeTexture(GL_TEXTURE0 + i);
                GlStateManager._bindTexture(prevBound[i]);
            }
            GlStateManager._activeTexture(prevActive);
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            if (prevBlend) {
                GlStateManager._enableBlend();
            } else {
                GlStateManager._disableBlend();
            }
            if (prevDepthTest) {
                GlStateManager._enableDepthTest();
            }
            GlStateManager._depthMask(prevDepthMask);
            GlStateManager._glBindVertexArray(prevVao);
            GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, prevFbo);
            GlStateManager._glUseProgram(prevProgram);
        }
    }

    private static void bind(int unit, int texture) {
        GlStateManager._activeTexture(GL_TEXTURE0 + unit);
        GlStateManager._bindTexture(texture);
    }
}
