package com.wf.gemrender.vector;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.RenderThread;
import com.wf.gemrender.texture.Pixels;
import com.wf.gemrender.vendor.jsvg.SVGDocument;
import com.wf.gemrender.vendor.jsvg.view.FloatSize;
import com.wf.gemrender.vendor.jsvg.parser.LoaderContext;
import com.wf.gemrender.vendor.jsvg.parser.SVGLoader;
import com.wf.gemrender.vendor.jsvg.parser.resources.ResourcePolicy;
import com.wf.gemrender.vendor.jsvg.renderer.NullPlatformSupport;
import com.wf.gemrender.vendor.jsvg.view.ViewBox;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A parsed SVG document. Two consumers: {@link #data} for the GPU path (Canvas), {@link #rasterise}
 * for a texture. The GPU path draws fills and strokes with solid, linear and radial paints under
 * clip paths; filters, masks, patterns, raster images and text are not drawn there
 * ({@link #skipped}), the raster path draws everything JSVG does.
 */
public final class SvgImage {
    static {
        if (System.getProperty("java.awt.headless") == null) {
            System.setProperty("java.awt.headless", "true");
        }
    }

    /** Longest side, in pixels, that raster islands (filters, masks, patterns) are rendered for. */
    private static final float ISLAND_PIXELS = 1536;
    private static final float MAX_ISLAND_SCALE = 32;
    private static final float MAX_TILED_SCALE = 256;
    private static final int MAX_READY_TILES = 12;
    /** Device pixels per tile edge. */
    public static final int TILE_PIXELS = 4096;

    private final ResourceLocation id;
    private final SVGDocument document;
    private final float width;
    private final float height;
    private final AtomicBoolean baking = new AtomicBoolean();
    private final AtomicBoolean upgrading = new AtomicBoolean();
    private volatile TileSet tiles;
    private volatile SlugData data;
    private volatile float warmPpu;
    private String cacheKey;
    private volatile int skipped;

    private SvgImage(ResourceLocation id, SVGDocument document) {
        this.id = id;
        this.document = document;
        FloatSize size = document.size();
        this.width = size.width;
        this.height = size.height;
    }

    public static SvgImage load(ResourceLocation id) throws IOException {
        byte[] bytes;
        try (InputStream in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(id).open()) {
            bytes = in.readAllBytes();
        }
        SvgImage image = parse(id, new java.io.ByteArrayInputStream(bytes));
        image.cacheKey = SvgBakeCache.key(bytes);
        return image;
    }

    static SvgImage parse(ResourceLocation id, InputStream in) throws IOException {
        SVGDocument document = new SVGLoader().load(in, null,
                LoaderContext.builder().externalResourcePolicy(ResourcePolicy.DENY_EXTERNAL).build());
        if (document == null) {
            throw new IOException("not a readable SVG: " + id);
        }
        return new SvgImage(id, document);
    }

    public ResourceLocation id() {
        return id;
    }

    /** Intrinsic size in document units. */
    public float width() {
        return width;
    }

    public float height() {
        return height;
    }

    /** Elements the mesh path could not draw, from the most recent bake. */
    public int skipped() {
        return skipped;
    }

    /**
     * As {@link #data()}, and when the SVG has raster islands and is drawn at more than 1.25x their
     * resolution ({@code pixelsPerUnit} on screen), re-bakes the islands at the next power of two (<= 32
     * px per unit) on a worker; the old data keeps drawing until the new lands.
     */
    @Nullable
    public SlugData data(float pixelsPerUnit) {
        SlugData d = data();
        if (d != null && d.imageCount() > 0 && pixelsPerUnit > d.islandScale() * 1.25f
                && d.islandScale() < maxIslandScale() && upgrading.compareAndSet(false, true)) {
            double target = Math.min(maxIslandScale(), Math.pow(2, Math.ceil(Math.log(pixelsPerUnit) / Math.log(2))));
            CompletableFuture.runAsync(() -> {
                try {
                    SlugData fresh = bakeNow(target);
                    SlugData old = data;
                    data = fresh;
                    if (old != null) {
                        RenderThread.later(old::dispose);
                    }
                } catch (RuntimeException | StackOverflowError e) {
                    GemRender.LOGGER.error("SVG {} island upgrade failed", id, e);
                } finally {
                    upgrading.set(false);
                }
            });
        }
        return d;
    }

    /** Island pixels per unit are capped so the longest side stays within 4096 px, and at {@value #MAX_ISLAND_SCALE}. */
    float maxIslandScale() {
        return Math.min(MAX_ISLAND_SCALE, 4096 / Math.max(width, height));
    }

    /** Starts the bake, and the island upgrade for {@code pixelsPerUnit}, ahead of the first draw. */
    public void warm(float pixelsPerUnit) {
        warmPpu = pixelsPerUnit;
        data(pixelsPerUnit);
    }

    /** Baked Slug data; null while the one-off bake runs on a worker. Never blocks. */
    @Nullable
    public SlugData data() {
        SlugData d = data;
        if (d == null && baking.compareAndSet(false, true)) {
            CompletableFuture.runAsync(() -> {
                try {
                    data = cachedOrBaked();
                    if (warmPpu > 0) {
                        data(warmPpu);
                    }
                } catch (RuntimeException | StackOverflowError e) {
                    GemRender.LOGGER.error("SVG {} did not bake", id, e);
                }
            });
        }
        return d;
    }

    private SlugData cachedOrBaked() {
        if (cacheKey != null) {
            int[] cachedSkipped = new int[1];
            SlugData cached = SvgBakeCache.read(cacheKey, cachedSkipped);
            if (cached != null) {
                skipped = cachedSkipped[0];
                return cached;
            }
        }
        long start = System.nanoTime();
        SlugData baked = bakeNow();
        GemRender.LOGGER.info("SVG {} baked in {} ms: {} items, {} texels, {} islands", id, (System.nanoTime() - start) / 1_000_000,
                baked.items().length, baked.texelCount(), baked.imageCount());
        if (cacheKey != null && (System.nanoTime() - start) / 1_000_000 >= SvgBakeCache.MIN_BAKE_MILLIS) {
            SvgBakeCache.write(cacheKey, baked, skipped);
        }
        return baked;
    }

    /** Synchronous bake; for tests and preloading. */
    public SlugData bakeNow() {
        return bakeNow(Math.max(1, Math.min(8, ISLAND_PIXELS / Math.max(width, height))));
    }

    /** {@code scale}: pixels per document unit for raster islands. */
    public SlugData bakeNow(double scale) {
        return bake(scale, 0, 0, 0);
    }

    /** Tile {@code (tx, ty)} of {@link #TILE_PIXELS} device pixels at {@code scale}: whole shapes touching it, rasters only inside it. */
    public SlugData bakeTile(double scale, int tx, int ty) {
        return bake(scale, tx * (double) TILE_PIXELS, ty * (double) TILE_PIXELS, TILE_PIXELS);
    }

    private SlugData bake(double scale, double originX, double originY, int tilePixels) {
        List<Object> fills = new ArrayList<>();
        int[] skippedCount = new int[1];
        synchronized (document) {
            VectorOutput output = new VectorOutput(fills, skippedCount, scale, Math.max(width, height) / 16000.0,
                    originX, originY, tilePixels, tilePixels);
            document.renderWithPlatform(NullPlatformSupport.INSTANCE, output,
                    new ViewBox((float) (width * scale), (float) (height * scale)));
        }
        if (tilePixels == 0) {
            skipped = skippedCount[0];
        }
        double extent = Math.max(width, height);
        float[] rect = tilePixels == 0 ? null : new float[] {(float) (originX / scale), (float) (originY / scale),
                (float) Math.min(width, (originX + tilePixels) / scale), (float) Math.min(height, (originY + tilePixels) / scale)};
        return SlugBaker.bake(fills, extent / 4000, extent, (float) scale, rect);
    }

    /**
     * Past the single-image island cap ({@link #maxIslandScale()}): the same document as a grid of
     * {@link #TILE_PIXELS}-pixel tiles at the next power-of-two scale (<= {@value #MAX_TILED_SCALE}, <= 8 x 8 tiles), each tile baked on
     * demand by {@link TileSet#get}. Null when the whole-image data is fine at this scale.
     */
    @Nullable
    public TileSet tiles(float pixelsPerUnit) {
        SlugData base = data();
        if (base == null || base.imageCount() == 0 || pixelsPerUnit <= Math.max(base.islandScale(), maxIslandScale()) * 1.25f) {
            return null;
        }
        float limit = Math.min(MAX_TILED_SCALE, 8f * TILE_PIXELS / Math.max(width, height));
        float target = Math.min(limit, (float) Math.pow(2, Math.ceil(Math.log(pixelsPerUnit) / Math.log(2))));
        TileSet current = tiles;
        if (current == null || current.scale() != target) {
            TileSet fresh = new TileSet(this, target);
            tiles = fresh;
            if (current != null) {
                RenderThread.later(current::dispose);
            }
            current = fresh;
        }
        return current;
    }

    /** The tiles of one scale; at most {@value #MAX_READY_TILES} stay baked (least recently drawn go first). */
    public static final class TileSet {
        private final SvgImage image;
        private final float scale;
        private final int nx;
        private final int ny;
        private final java.util.LinkedHashMap<Integer, SlugData> ready = new java.util.LinkedHashMap<>(16, 0.75f, true);
        private final java.util.Set<Integer> baking = new java.util.HashSet<>();

        TileSet(SvgImage image, float scale) {
            this.image = image;
            this.scale = scale;
            this.nx = (int) Math.ceil(image.width * scale / TILE_PIXELS);
            this.ny = (int) Math.ceil(image.height * scale / TILE_PIXELS);
        }

        public float scale() {
            return scale;
        }

        public int nx() {
            return nx;
        }

        public int ny() {
            return ny;
        }

        /** Document units per tile edge. */
        public float tileDoc() {
            return TILE_PIXELS / scale;
        }

        public synchronized int readyCount() {
            return ready.size();
        }

        /** Null while the tile bakes on a worker. */
        @Nullable
        public synchronized SlugData get(int tx, int ty) {
            int key = ty * nx + tx;
            SlugData data = ready.get(key);
            if (data != null || !baking.add(key)) {
                return data;
            }
            CompletableFuture.runAsync(() -> {
                try {
                    SlugData tile = image.bakeTile(scale, tx, ty);
                    synchronized (this) {
                        ready.put(key, tile);
                        while (ready.size() > MAX_READY_TILES) {
                            var eldest = ready.entrySet().iterator().next();
                            ready.remove(eldest.getKey());
                            RenderThread.later(eldest.getValue()::dispose);
                        }
                        baking.remove(key);
                    }
                } catch (RuntimeException | StackOverflowError e) {
                    GemRender.LOGGER.error("SVG {} tile {},{} failed", image.id, tx, ty, e);
                    synchronized (this) {
                        baking.remove(key);
                    }
                }
            });
            return null;
        }

        synchronized void dispose() {
            for (SlugData d : ready.values()) {
                d.dispose();
            }
            ready.clear();
        }
    }

    /** JSVG's own raster into {@code g}; the reference the GPU path is verified against. */
    public void rasteriseInto(Graphics2D g, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        synchronized (document) {
            document.render(g, new ViewBox(w, h));
        }
    }

    /** Full JSVG raster, premultiplication-free RGBA, fitted into {@code w} x {@code h}. */
    public NativeImage rasterise(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            rasteriseInto(g, w, h);
        } finally {
            g.dispose();
        }
        NativeImage out = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        try {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = image.getRGB(x, y);
                    Pixels.set(out, x, y, c & 0xFF00FF00 | c >> 16 & 0xFF | (c & 0xFF) << 16);
                }
            }
        } catch (RuntimeException e) {
            out.close();
            throw e;
        }
        return out;
    }

    /** Render thread. */
    public void dispose() {
        TileSet t = tiles;
        tiles = null;
        if (t != null) {
            t.dispose();
        }
        SlugData d = data;
        data = null;
        if (d != null) {
            d.dispose();
        }
    }
}
