package com.wf.gemrender.direct;

import org.lwjgl.opengl.GL;

import static org.lwjgl.opengl.GL45C.*;

/**
 * radeonsi (navi31, Mesa 26.3.2): Hyper-Z tiles of the level's depth go stale during the frame, draws after it lose
 * 8x8 px tiles, different ones each frame. Depth copied out and back rewrites them; barriers, glFinish and the copy out
 * alone do not. 0.03 ms at 1432x806.
 * TODO: trigger unknown; drop once Mesa is fixed ({@code AMD_DEBUG=nohyperz} = the control).
 */
final class DepthRefresh {
    private static Boolean affected;

    private static int texture;
    private static int framebuffer;
    private static int width;
    private static int height;
    private static int format;

    private DepthRefresh() {
    }

    static void beforeLevel() {
        if (affected == null) {
            String renderer = glGetString(GL_RENDERER);
            affected = renderer != null && renderer.contains("radeonsi") && GL.getCapabilities().OpenGL45;
        }
        if (affected) {
            refresh(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
        }
    }

    static void refresh(int target) {
        if (target == 0 || glGetNamedFramebufferAttachmentParameteri(target, GL_DEPTH_ATTACHMENT,
                GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL_TEXTURE) {
            return;
        }
        int depth = glGetNamedFramebufferAttachmentParameteri(target, GL_DEPTH_ATTACHMENT, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
        allocate(glGetTextureLevelParameteri(depth, 0, GL_TEXTURE_WIDTH), glGetTextureLevelParameteri(depth, 0, GL_TEXTURE_HEIGHT),
                glGetTextureLevelParameteri(depth, 0, GL_TEXTURE_INTERNAL_FORMAT));
        boolean scissor = glIsEnabled(GL_SCISSOR_TEST);
        if (scissor) {
            glDisable(GL_SCISSOR_TEST);
        }
        copy(target, framebuffer);
        copy(framebuffer, target);
        if (scissor) {
            glEnable(GL_SCISSOR_TEST);
        }
    }

    private static void copy(int from, int to) {
        glBlitNamedFramebuffer(from, to, 0, 0, width, height, 0, 0, width, height, GL_DEPTH_BUFFER_BIT, GL_NEAREST);
    }

    /** Blits need equal depth formats. */
    private static void allocate(int newWidth, int newHeight, int newFormat) {
        if (width == newWidth && height == newHeight && format == newFormat) {
            return;
        }
        if (texture != 0) {
            glDeleteTextures(texture);
            glDeleteFramebuffers(framebuffer);
        }
        width = newWidth;
        height = newHeight;
        format = newFormat;
        if (format == GL_DEPTH_COMPONENT) {
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            texture = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, GL_DEPTH_COMPONENT, GL_FLOAT, 0L);
            glBindTexture(GL_TEXTURE_2D, previous);
        } else {
            texture = glCreateTextures(GL_TEXTURE_2D);
            glTextureStorage2D(texture, 1, format, width, height);
        }
        glTextureParameteri(texture, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        framebuffer = glCreateFramebuffers();
        glNamedFramebufferTexture(framebuffer, GL_DEPTH_ATTACHMENT, texture, 0);
        glNamedFramebufferDrawBuffer(framebuffer, GL_NONE);
        glNamedFramebufferReadBuffer(framebuffer, GL_NONE);
    }
}
