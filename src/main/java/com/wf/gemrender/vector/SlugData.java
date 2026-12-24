package com.wf.gemrender.vector;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.system.MemoryUtil;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Arrays;

import static org.lwjgl.opengl.GL33C.*;

/**
 * Baked Slug data for one SVG: a single RGBA32F texture, 4096 texels wide, addressed linearly
 * ({@code x = i & 4095, y = i >> 12}). Layout, all in document units:
 * <pre>
 * [0, 256 * paletteRows)  gradient palettes, straight RGBA 0..1
 * per shape at base:
 *   base+0  band transform (sx, sy, ox, oy)
 *   base+1  (bandMaxX, bandMaxY, bandBase >> 12, bandBase & 4095)
 *   base+2  (g0, g1, g2, paletteRow or -1)       u = g0 x + g1 y + g2
 *   base+3  (g3, g4, g5, spread + 4 * radial + 8 * evenOdd)    v = g3 x + g4 y + g5
 *   base+4  (fx, fy, unit) focus in gradient space; curve data = document units * unit (unit = 1 / extent)
 *   bandBase: bandMaxY+1 horizontal then bandMaxX+1 vertical headers (count, offset >> 12, offset & 4095,
 *             offset from bandBase), then per band its curves inline: texel (p1, p2), texel (p3, -)
 * Indices are split hi / lo so they stay exact floats at any size.
 * </pre>
 */
public final class SlugData {
    public static final int WIDTH_LOG = 12;
    public static final int WIDTH = 1 << WIDTH_LOG;
    static final int PALETTE = 256;

    private final float[] texels;
    private final int texelCount;
    private final Item[] items;
    private final BufferedImage[] images;

    /** Island pixels, for tests. */
    int imageCount() {
        return images.length;
    }

    BufferedImage image(int island) {
        return images[island];
    }

    private final int[] imageTextures;
    private final float islandScale;
    private final float[] docRect;
    private int texture;

    SlugData(float[] texels, int texelCount, Item[] items, BufferedImage[] images, float islandScale, float[] docRect) {
        this.islandScale = islandScale;
        this.docRect = docRect;
        this.texels = texels;
        this.texelCount = texelCount;
        this.items = items;
        this.images = images;
        this.imageTextures = new int[images.length];
    }

    /**
     * Draw-order item. Shape ({@code island < 0}): document-space bounds, texel index of the record,
     * tint. Island: {@code quad} = 4 document-space corners (x, y pairs) for uv (0,0) (0,1) (1,1) (1,0).
     */
    public record Item(float x0, float y0, float x1, float y1, int base, int argb, int island, float[] quad) {
        public boolean isIsland() {
            return island >= 0;
        }
    }

    /** Document rectangle (x0, y0, x1, y1) a tile bake covers, null for the whole image. */
    public float[] docRect() {
        return docRect;
    }

    /** Pixels per document unit the islands were rendered at. */
    public float islandScale() {
        return islandScale;
    }

    public Item[] items() {
        return items;
    }

    /** Shapes only, in draw order. */
    public Item[] shapes() {
        return Arrays.stream(items).filter(i -> !i.isIsland()).toArray(Item[]::new);
    }

    /** Render thread. */
    public int islandTexture(int island) {
        if (imageTextures[island] != 0) {
            return imageTextures[island];
        }
        RenderSystem.assertOnRenderThread();
        BufferedImage image = images[island];
        int w = image.getWidth();
        int h = image.getHeight();
        ByteBuffer pixels = MemoryUtil.memAlloc(w * h * 4);
        try {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = image.getRGB(x, y);
                    pixels.put((byte) (argb >>> 16)).put((byte) (argb >>> 8)).put((byte) argb).put((byte) (argb >>> 24));
                }
            }
            pixels.flip();
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            int previousUnpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            int id = glGenTextures();
            com.wf.gemrender.ui.CanvasTarget.own(id);
            GlStateManager._bindTexture(id);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            GlStateManager._bindTexture(previous);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, previousUnpack);
            imageTextures[island] = id;
        } finally {
            MemoryUtil.memFree(pixels);
        }
        return imageTextures[island];
    }

    public int texelCount() {
        return texelCount;
    }

    int index(int texel, int channel) {
        return (int) texel(texel, channel) << WIDTH_LOG | (int) texel(texel, channel + 1);
    }

    float texel(int index, int channel) {
        return texels[index * 4 + channel];
    }

    /** Render thread. */
    public int texture() {
        if (texture != 0) {
            return texture;
        }
        RenderSystem.assertOnRenderThread();
        int rows = Math.max(1, (texelCount + WIDTH - 1) >> WIDTH_LOG);
        FloatBuffer pixels = MemoryUtil.memAllocFloat(rows * WIDTH * 4);
        try {
            pixels.put(texels, 0, texelCount * 4);
            pixels.position(0);
            pixels.limit(rows * WIDTH * 4);
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
            int previousUnpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            texture = glGenTextures();
            com.wf.gemrender.ui.CanvasTarget.own(texture);
            GlStateManager._bindTexture(texture);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, WIDTH, rows, 0, GL_RGBA, GL_FLOAT, pixels);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            GlStateManager._bindTexture(previous);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, previousUnpack);
            int error = glGetError();
            if (error != 0) {
                com.wf.gemrender.GemRender.LOGGER.warn("SVG texture upload GL error 0x{} ({} texels)", Integer.toHexString(error), texelCount);
            }
        } finally {
            MemoryUtil.memFree(pixels);
        }
        return texture;
    }

    /** Render thread. */
    public void dispose() {
        if (texture != 0) {
            com.wf.gemrender.ui.CanvasTarget.disown(texture);
            GlStateManager._deleteTexture(texture);
            texture = 0;
        }
        for (int i = 0; i < imageTextures.length; i++) {
            if (imageTextures[i] != 0) {
                com.wf.gemrender.ui.CanvasTarget.disown(imageTextures[i]);
                GlStateManager._deleteTexture(imageTextures[i]);
                imageTextures[i] = 0;
            }
        }
    }
}
