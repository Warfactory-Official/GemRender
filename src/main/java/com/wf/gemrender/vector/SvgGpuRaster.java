package com.wf.gemrender.vector;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.RenderThread;
import com.wf.gemrender.texture.Pixels;
import com.wf.gemrender.ui.Canvas;
import com.wf.gemrender.ui.CanvasTarget;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.lwjgl.opengl.GL33C.*;

/**
 * An SVG drawn by the GPU path into a {@link CanvasTarget} and read back, for callers that need pixels on a
 * loader thread (model textures). The draw runs on the render thread; the caller waits at most
 * {@link #TIMEOUT_MILLIS}, because a resource reload can hold the render thread while it waits for the loaders.
 */
public final class SvgGpuRaster {
    static final long TIMEOUT_MILLIS = 3000;

    private SvgGpuRaster() {
    }

    /** Straight-alpha RGBA, or null when the render thread could not do it in time: the caller falls back to {@link SvgImage#rasterise}. */
    @Nullable
    public static NativeImage render(SvgImage image, int width, int height) {
        if (Boolean.getBoolean("gemrender.svg.cpuTextures")) {
            return null;
        }
        double scale = Math.max(width / (double) image.width(), height / (double) image.height());
        SlugData data = image.bakeNow(Math.max(1, Math.min(32, scale)));
        if (RenderSystem.isOnRenderThread()) {
            Canvas canvas = Canvas.shared();
            if (canvas.active()) {
                return null;
            }
            try {
                return draw(data, image.width(), image.height(), width, height);
            } catch (RuntimeException e) {
                GemRender.LOGGER.warn("SVG {} GPU raster failed ({}), using the CPU raster", image.id(), e.toString());
                return null;
            }
        }
        CompletableFuture<NativeImage> done = new CompletableFuture<>();
        RenderThread.later(() -> {
            try {
                done.complete(draw(data, image.width(), image.height(), width, height));
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        try {
            return done.get(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            done.cancel(false);
            GemRender.LOGGER.warn("SVG {} GPU raster unavailable ({}), using the CPU raster", image.id(), e.toString());
            return null;
        }
    }

    private static NativeImage draw(SlugData data, float docWidth, float docHeight, int width, int height) {
        Canvas canvas = Canvas.shared();
        if (canvas.active()) {
            throw new IllegalStateException("canvas busy");
        }
        try (CanvasTarget target = new CanvasTarget(width, height)) {
            canvas.begin(target, width, height, 0);
            canvas.svg(data, docWidth, docHeight, 0, 0, width, height, 0xFFFFFFFF);
            canvas.end();
            ByteBuffer texels = BufferUtils.createByteBuffer(width * height * 4);
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            glBindTexture(GL_TEXTURE_2D, target.texture());
            glPixelStorei(GL_PACK_ALIGNMENT, 4);
            glPixelStorei(GL_PACK_ROW_LENGTH, 0);
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, texels);
            glBindTexture(GL_TEXTURE_2D, previous);
            NativeImage out = new NativeImage(NativeImage.Format.RGBA, width, height, false);
            try {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int at = (y * width + x) * 4;
                        int r = texels.get(at) & 0xFF;
                        int g = texels.get(at + 1) & 0xFF;
                        int b = texels.get(at + 2) & 0xFF;
                        int a = texels.get(at + 3) & 0xFF;
                        if (a > 0 && a < 255) {
                            r = Math.min(255, (r * 255 + a / 2) / a);
                            g = Math.min(255, (g * 255 + a / 2) / a);
                            b = Math.min(255, (b * 255 + a / 2) / a);
                        }
                        Pixels.set(out, x, y, a << 24 | b << 16 | g << 8 | r);
                    }
                }
            } catch (RuntimeException e) {
                out.close();
                throw e;
            }
            return out;
        }
    }
}
