package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.asset.ModelCache;
import com.wf.gemrender.mixin.texture.NativeImageAccessor;
import com.wf.gemrender.render.RenderThread;
import java.io.File;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ModelAtlas {
    public static final int PADDING = 2;

    public static final int MAX_SIZE = 4096;

    /**
     * Block-compressed sheets: a quarter of the bytes per texel. Both limits are passed rather than lose a paint or
     * a variant ({@link SheetPlan}).
     */
    public static final int MAX_COMPRESSED_SIZE = 8192;

    private static final boolean DUMP = Boolean.getBoolean("gemrender.dumpatlas");

    private static final boolean COMPRESS =
            !"false".equalsIgnoreCase(System.getProperty("gemrender.compress", "true"));

    private static final int MIN_COMPRESSED_AREA = 256 * 256;

    /** Longer side of the uncompressed stand-in drawn until a sheet missing from the block cache is encoded. */
    private static final int PREVIEW_SIZE = 2048;

    private static final SheetUpgrades UPGRADES = new SheetUpgrades(ModelCache.background(), RenderThread::later);

    private static boolean warnedAboutPixels;

    private final ResourceLocation texture;
    private final Map<MaterialMaps, SpriteUv> sprites;
    private final int width;
    private final int height;
    private final int bands;
    private final List<VariantUv> variants;

    private ModelAtlas(ResourceLocation texture, Map<MaterialMaps, SpriteUv> sprites,
                       int width, int height, int bands, List<VariantUv> variants) {
        this.texture = texture;
        this.sprites = sprites;
        this.width = width;
        this.height = height;
        this.bands = bands;
        this.variants = List.copyOf(variants);
    }

    public static ModelAtlas stitch(ResourceLocation atlasId, List<MaterialMaps> materials) {
        return stitch(atlasId, materials, List.of(Map.of()));
    }

    public static ModelAtlas stitch(ResourceLocation atlasId, List<MaterialMaps> materials,
                                    List<Map<ResourceLocation, ResourceLocation>> variants) {
        int wanted = Math.max(1, variants.size());

        int bands = 1;
        boolean surfaceMapped = false;
        for (Map<ResourceLocation, ResourceLocation> swaps : variants) {
            for (MaterialMaps material : materials) {
                MaterialMaps swapped = material.swapped(swaps);
                bands = Math.max(bands, swapped.bands());
                surfaceMapped |= swapped.surfaceMapped();
            }
        }

        // Lone material off the sheet keeps its texture only: baseColorFactor needs the bake.
        if (materials.size() < 2 && bands == 1 && wanted < 2
                && (materials.isEmpty() || materials.get(0).baseColorUnmodified())) {
            return null;
        }

        boolean alignable = COMPRESS && !surfaceMapped;
        SheetSources sources = SheetSources.of(materials, variants, bands, deviceSize());
        String key = alignable && !DUMP ? sources.key : null;
        ModelAtlas cached = key == null ? null : cached(atlasId, materials, wanted, bands, key);
        if (cached != null) {
            return cached;
        }

        long painting = sources.paintingBytes();
        SurfaceBake[] bakes = new SurfaceBake[materials.size()];
        NativeImage sheet = null;
        PixelBudget.Lease lease = PixelBudget.HERE.take(painting);
        try {
            int sheetBands = bands;
            Spread.over(bakes.length, i -> bakes[i] = SurfaceBake.of(materials.get(i)
                    .swapped(variants.get(0)), sheetBands));

            int[] widths = new int[bakes.length];
            int[] heights = new int[bakes.length];
            for (int i = 0; i < bakes.length; i++) {
                if (bakes[i] == null) {
                    return refuse(atlasId, materials, "could not read " + materials.get(i)
                            .baseColor());
                }
                widths[i] = bakes[i].width();
                heights[i] = bakes[i].height();
            }

            SheetPlan plan = SheetPlan.fit(widths, heights, wanted, bands, alignable, wanted > 1 || painted(materials),
                    ModelAtlas::deviceSize);
            if (plan == null) {
                return refuse(atlasId, materials, "its " + materials.size() + " materials in " + bands
                        + " band(s) do not fit in " + (alignable ? MAX_COMPRESSED_SIZE : MAX_SIZE) + "px");
            }
            AtlasLayout layout = plan.layout();
            VariantGrid grid = plan.grid();
            if (plan.scale() < 1.0f) {
                GemRender.LOGGER.warn("{} is too large for one sheet: its textures are stored at {}% size", atlasId,
                        Math.round(plan.scale() * 100));
            }
            if (grid.reduced()) {
                GemRender.LOGGER.info("{}: every variant but the first at half size", atlasId);
            }

            int width = plan.width();
            int height = plan.height();

            Recipe recipe = new Recipe(atlasId, List.copyOf(materials), List.copyOf(variants), widths, heights,
                    layout, grid, key, painting);
            sheet = recipe.paint(bakes);

            dump(atlasId, sheet);

            UPGRADES.cancel(atlasId);
            if (alignable && (long) width * height >= MIN_COMPRESSED_AREA) {
                publishCompressed(recipe, sheet);
            } else {
                register(atlasId, sheet, bands);

                GemRender.LOGGER.info(
                        "Atlased {} materials x {} variant(s) into {} ({}x{} in {} band(s), {}% occupied, "
                                + "{} KB)",
                        materials.size(), wanted, atlasId, width, height, bands,
                        Math.round(layout.occupancy() * 100), (long) width * height * 4 / 1024);
            }
            sheet = null;

            return placed(atlasId, materials, wanted, plan);
        } finally {
            lease.close();
            for (SurfaceBake bake : bakes) {
                if (bake != null) {
                    bake.close();
                }
            }
            if (sheet != null) {
                sheet.close();
            }
        }
    }

    private static ModelAtlas placed(ResourceLocation atlasId, List<MaterialMaps> materials, int wanted,
                                     SheetPlan plan) {
        VariantGrid grid = plan.grid();
        Map<MaterialMaps, SpriteUv> uvs = new LinkedHashMap<>();
        for (int i = 0; i < materials.size(); i++) {
            uvs.put(materials.get(i), grid.onSheet(plan.layout()
                    .uv(i)));
        }
        List<VariantUv> offsets = new ArrayList<>(wanted);
        for (int variant = 0; variant < wanted; variant++) {
            offsets.add(grid.offset(variant));
        }
        return new ModelAtlas(atlasId, uvs, plan.width(), plan.height(), grid.bands(), offsets);
    }

    /** From the block cache by its source files, no pixel decoded; null => paint it. */
    @Nullable
    private static ModelAtlas cached(ResourceLocation atlasId, List<MaterialMaps> materials, int wanted, int bands,
                                     String key) {
        long start = System.nanoTime();
        BlockCache.Painted painted = BlockCache.instance()
                .find(key);
        if (painted == null || painted.widths().length != materials.size()) {
            return null;
        }
        SheetPlan plan = SheetPlan.fit(painted.widths(), painted.heights(), wanted, bands, true,
                wanted > 1 || painted(materials), ModelAtlas::deviceSize);
        BlockCompressor.Blocks blocks = plan == null ? null : BlockCache.instance()
                .read(painted.blocks());
        if (blocks == null || blocks.width() != plan.width() || blocks.height() != plan.height()) {
            return null;
        }
        UPGRADES.cancel(atlasId);
        publish(atlasId, blocks, bands);
        logCompressed(atlasId, blocks, bands, "found by its files", start);
        return placed(atlasId, materials, wanted, plan);
    }

    @Nullable
    private static ModelAtlas refuse(ResourceLocation atlasId, List<MaterialMaps> materials, String reason) {
        if (painted(materials)) {
            GemRender.LOGGER.error("Not atlasing {}: {}. It has a paint mask: its paint and every variant but the "
                    + "first are lost", atlasId, reason);
        } else {
            GemRender.LOGGER.warn("Not atlasing {}: {}", atlasId, reason);
        }
        return null;
    }

    private static boolean painted(Collection<MaterialMaps> materials) {
        return materials.stream()
                .anyMatch(material -> material.paint() != null);
    }

    private static void dump(ResourceLocation atlasId, NativeImage sheet) {
        if (!DUMP) {
            return;
        }
        try {
            File out = new File(Minecraft.getInstance().gameDirectory,
                    "gemrender_atlases/" + atlasId.getPath()
                            .replace('/', '_') + ".png");
            out.getParentFile()
                    .mkdirs();
            sheet.writeToFile(out);
            GemRender.LOGGER.info("Dumped atlas to {}", out);
        } catch (IOException e) {
            GemRender.LOGGER.warn("Could not dump atlas {}", atlasId, e);
        }
    }

    /** Cached blocks => the full sheet at once; else a preview, and the encode in the background. */
    private static void publishCompressed(Recipe recipe, NativeImage sheet) {
        ResourceLocation atlasId = recipe.atlasId;
        int width = sheet.getWidth();
        int height = sheet.getHeight();
        int bands = recipe.grid.bands();

        long start = System.nanoTime();
        String key = BlockCache.key(width, height, pixels(sheet, width, height));
        if (recipe.sources != null) {
            BlockCache.instance()
                    .remember(recipe.sources, new BlockCache.Painted(recipe.widths, recipe.heights, key));
        }
        BlockCompressor.Blocks blocks = BlockCache.instance()
                .read(key);
        if (blocks != null) {
            publish(atlasId, blocks, bands);
            sheet.close();
            logCompressed(atlasId, blocks, bands, "read from the block cache", start);
            return;
        }

        int factor = SheetPreview.factor(width, height, PREVIEW_SIZE);
        NativeImage preview = sheet;
        if (factor > 1) {
            preview = SheetPreview.of(sheet, recipe.layout, recipe.grid, factor);
            sheet.close();
        }
        GemRender.LOGGER.info("Previewing {} at {}x{} until its {}x{} sheet is encoded", atlasId,
                preview.getWidth(), preview.getHeight(), width, height);
        register(atlasId, preview, bands);
        UPGRADES.request(atlasId, () -> full(recipe));
    }

    /** Encoder thread. Bakes the sheet again: a queued encode holds no pixels. */
    @Nullable
    private static SheetUpgrades.Swap full(Recipe recipe) {
        ResourceLocation atlasId = recipe.atlasId;
        int bands = recipe.grid.bands();
        PixelBudget.Lease lease = PixelBudget.HERE.take(recipe.painting);
        NativeImage sheet = null;
        try {
            sheet = recipe.paint(null);
            int width = sheet.getWidth();
            int height = sheet.getHeight();
            BlockCompressor.Blocks blocks;
            try {
                blocks = encode(atlasId, sheet, bands);
            } catch (IOException | RuntimeException | LinkageError e) {
                // LinkageError: libktx native absent (lwjgl-ktx natives not on the runtime), not a bad sheet.
                if (Math.max(width, height) > MAX_SIZE) {
                    GemRender.LOGGER.error("Could not compress {}; {}x{} is too large uncompressed, so it stays at "
                            + "preview resolution", atlasId, width, height, e);
                    return null;
                }
                GemRender.LOGGER.warn("Could not compress {}, keeping it as RGBA8 ({})", atlasId, e.toString());
                SheetUpgrades.Swap raw = new RawSwap(atlasId, sheet, bands);
                sheet = null;
                return raw;
            }

            CompressedTexture texture = new CompressedTexture(blocks, bands);
            RenderThread.steps(texture::upload);
            return new SheetUpgrades.Swap() {
                @Override
                public void apply() {
                    register(atlasId, texture);
                }

                @Override
                public void discard() {
                    texture.discard();
                }
            };
        } finally {
            lease.close();
            if (sheet != null) {
                sheet.close();
            }
        }
    }

    /** Key from the pixels just baked: a reload may have changed them since the preview. */
    private static BlockCompressor.Blocks encode(ResourceLocation atlasId, NativeImage sheet, int bands)
            throws IOException {
        long start = System.nanoTime();
        int width = sheet.getWidth();
        int height = sheet.getHeight();
        ByteBuffer pixels = pixels(sheet, width, height);
        BlockCache cache = BlockCache.instance();
        String key = BlockCache.key(width, height, pixels);

        BlockCompressor.Blocks blocks = cache.read(key);
        boolean cached = blocks != null;
        if (!cached) {
            blocks = BlockCompute.HERE.encode(width, height, pixels);
            if (blocks == null) {
                blocks = BlockCompressor.toBc7(width, height, pixels);
            }
            cache.write(key, blocks);
        }
        logCompressed(atlasId, blocks, bands, cached ? "read from the block cache" : "encoded", start);
        return blocks;
    }

    private static void logCompressed(ResourceLocation atlasId, BlockCompressor.Blocks blocks, int bands,
                                      String origin, long start) {
        GemRender.LOGGER.info("Atlased into {} ({}x{} in {} band(s), BC7, {} KB, down from {} KB, {} in {} ms)",
                atlasId, blocks.width(), blocks.height(), bands, blocks.data().length / 1024,
                blocks.uncompressedBytes() / 1024, origin, (System.nanoTime() - start) / 1_000_000L);
    }

    /** {@code atlasId} is going away: an encode still pending for it must not bring it back. */
    static void cancelUpgrade(ResourceLocation atlasId) {
        UPGRADES.cancel(atlasId);
    }

    private static ByteBuffer pixels(NativeImage sheet, int width, int height) {
        long expected = (long) width * height * KtxImage.BYTES_PER_PIXEL;
        try {
            NativeImageAccessor accessor = (NativeImageAccessor) (Object) sheet;
            long address = accessor.gemrender$pixels();
            if (address != 0L && accessor.gemrender$size() == expected && expected <= Integer.MAX_VALUE) {
                return MemoryUtil.memByteBuffer(address, (int) expected);
            }
        } catch (Throwable e) {
            if (!warnedAboutPixels) {
                warnedAboutPixels = true;
                GemRender.LOGGER.warn("Reading atlas pixels a row at a time; NativeImageAccessor did not "
                        + "apply ({})", e.toString());
            }
        }
        return ByteBuffer.wrap(rgba(sheet, width, height));
    }

    private static byte[] rgba(NativeImage sheet, int width, int height) {
        byte[] out = new byte[width * height * KtxImage.BYTES_PER_PIXEL];

        int i = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = Pixels.get(sheet, x, y);
                out[i] = (byte) pixel;
                out[i + 1] = (byte) (pixel >> 8);
                out[i + 2] = (byte) (pixel >> 16);
                out[i + 3] = (byte) (pixel >>> 24);
                i += KtxImage.BYTES_PER_PIXEL;
            }
        }
        return out;
    }

    private static void register(ResourceLocation atlasId, NativeImage sheet, int bands) {
        RenderThread.later(() -> Minecraft.getInstance()
                .getTextureManager()
                .register(atlasId, new AtlasTexture(sheet, bands)));
    }

    private static void publish(ResourceLocation atlasId, BlockCompressor.Blocks blocks, int bands) {
        CompressedTexture texture = new CompressedTexture(blocks, bands);
        RenderThread.steps(texture::upload);
        RenderThread.later(() -> register(atlasId, texture));
    }

    /** Render thread. Replaces and frees whatever holds the id. */
    private static void register(ResourceLocation atlasId, CompressedTexture texture) {
        Minecraft.getInstance()
                .getTextureManager()
                .register(atlasId, texture);
    }

    private static int deviceSize() {
        //? if >=1.21.11 {
        /*return RenderSystem.getDevice().getMaxTextureSize();
         *///?} else {
        // Any thread: Window's constructor has already probed it.
        return RenderSystem.maxSupportedTextureSize();
        //?}
    }

    /** One material's {@code band} into {@code variant}'s tile. */
    static void blit(NativeImage from, NativeImage sheet, AtlasLayout layout, int sprite, VariantGrid grid, int variant,
                     int band) {
        int x = grid.tileX(variant, layout.width());
        int y = grid.tileY(variant, band, layout.height());
        if (grid.shrink(variant) == 1) {
            blit(from, sheet, layout.sprite(sprite), layout.cell(sprite), x, y);
        } else {
            blitHalved(from, sheet, layout.sprite(sprite), layout.cell(sprite), x, y,
                    band > 0 && band == grid.bands() - 1);
        }
    }

    private static void blitHalved(NativeImage from, NativeImage sheet, AtlasLayout.Sprite sprite,
                                   AtlasLayout.Sprite cell, int xOffset, int yOffset, boolean coverage) {
        for (int y = cell.y(); y < cell.y() + cell.height(); y += 2) {
            int y0 = Mth.clamp(y - sprite.y(), 0, sprite.height() - 1);
            int y1 = Mth.clamp(y + 1 - sprite.y(), 0, sprite.height() - 1);
            for (int x = cell.x(); x < cell.x() + cell.width(); x += 2) {
                int x0 = Mth.clamp(x - sprite.x(), 0, sprite.width() - 1);
                int x1 = Mth.clamp(x + 1 - sprite.x(), 0, sprite.width() - 1);
                Pixels.set(sheet, xOffset + x / 2, yOffset + y / 2,
                        SheetPreview.average(from, 0, 0, x0, y0, x1 + 1, y1 + 1, coverage));
            }
        }
    }

    private static void blit(NativeImage from, NativeImage sheet, AtlasLayout.Sprite sprite,
                             AtlasLayout.Sprite cell, int xOffset, int yOffset) {
        Rows source = new Rows(from);
        Rows target = new Rows(sheet);
        int[] row = new int[cell.width()];
        int left = sprite.x() - cell.x();
        int right = left + sprite.width();
        for (int y = cell.y(); y < cell.y() + cell.height(); y++) {
            source.read(0, Mth.clamp(y - sprite.y(), 0, sprite.height() - 1), row, left, sprite.width());
            Arrays.fill(row, 0, left, row[left]);
            Arrays.fill(row, right, row.length, row[right - 1]);
            target.write(xOffset + cell.x(), yOffset + y, row, 0, row.length);
        }
    }

    public ResourceLocation texture() {
        return texture;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int bands() {
        return bands;
    }

    /** Some material carries a paint mask: every mesh on the sheet reads its coverage. */
    public boolean painted() {
        return painted(sprites.keySet());
    }

    public List<VariantUv> variants() {
        return variants;
    }

    public SpriteUv uv(MaterialMaps material) {
        return sprites.getOrDefault(material, SpriteUv.IDENTITY);
    }

    public boolean contains(MaterialMaps material) {
        return sprites.containsKey(material);
    }

    private record RawSwap(ResourceLocation atlasId, NativeImage sheet, int bands) implements SheetUpgrades.Swap {
        @Override
        public void apply() {
            register(atlasId, sheet, bands);
        }

        @Override
        public void discard() {
            sheet.close();
        }
    }

    private record Recipe(ResourceLocation atlasId, List<MaterialMaps> materials,
                          List<Map<ResourceLocation, ResourceLocation>> variants, int[] widths, int[] heights,
                          AtlasLayout layout, VariantGrid grid, @Nullable String sources, long painting) {
        /** {@code first}: variant 0 already baked, else null. Stays the caller's to close. */
        NativeImage paint(@Nullable SurfaceBake[] first) {
            // Zeroed: the gaps between cells are part of the block cache key.
            NativeImage sheet = new NativeImage(grid.sheetWidth(layout.width()), grid.sheetHeight(layout.height()),
                    true);
            try {
                Spread.over(variants.size() * materials.size(), part -> {
                    int variant = part / materials.size();
                    int index = part % materials.size();
                    if (variant == 0 && first != null) {
                        blit(first[index], sheet, variant, index);
                        return;
                    }
                    try (SurfaceBake bake = bake(materials.get(index), variant, index)) {
                        blit(bake, sheet, variant, index);
                    }
                });
                return sheet;
            } catch (RuntimeException | Error e) {
                sheet.close();
                throw e;
            }
        }

        private SurfaceBake bake(MaterialMaps material, int variant, int index) {
            SurfaceBake bake = SurfaceBake.of(material.swapped(variants.get(variant)), grid.bands());
            if (bake == null) {
                throw new IllegalArgumentException(atlasId + " variant " + variant
                        + " could not read a texture for " + material.baseColor());
            }
            if (bake.width() != widths[index] || bake.height() != heights[index]) {
                String size = bake.width() + "x" + bake.height();
                bake.close();
                throw new IllegalArgumentException(atlasId + " variant " + variant + " bakes "
                        + material.baseColor() + " at " + size + ", but variant 0 is " + widths[index]
                        + "x" + heights[index] + ". Every variant shares one packed layout, so its textures "
                        + "have to be the same size as the first one's.");
            }
            return bake;
        }

        private void blit(SurfaceBake bake, NativeImage sheet, int variant, int index) {
            AtlasLayout.Sprite sprite = layout.sprite(index);
            SurfaceBake stored = bake.width() == sprite.width() && bake.height() == sprite.height() ? bake
                    : bake.shrunk(sprite.width(), sprite.height());
            try {
                for (int band = 0; band < grid.bands(); band++) {
                    ModelAtlas.blit(stored.band(band), sheet, layout, index, grid, variant, band);
                }
            } finally {
                if (stored != bake) {
                    stored.close();
                }
            }
        }
    }
}
