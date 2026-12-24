package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SheetPlanTest {
    private static final int LOOKS = 3;
    private static final int BANDS = SurfaceBake.PAINTED_BANDS;

    private static SheetPlan plan(int[] sides, int bands, boolean compressed, int device) {
        return SheetPlan.fit(sides, sides, LOOKS, bands, compressed, true, () -> device);
    }

    private static int[] sides(String sides) {
        String[] parts = sides.split(" ");
        int[] out = new int[parts.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Integer.parseInt(parts[i]);
        }
        return out;
    }

    /** Every look and band inside the sheet, whole blocks, no two overlapping. */
    private static void assertHolds(SheetPlan plan, int looks) {
        VariantGrid grid = plan.grid();
        assertThat(grid.capacity()).isGreaterThanOrEqualTo(looks);
        int[][] tiles = new int[looks * grid.bands()][];
        for (int look = 0; look < looks; look++) {
            for (int band = 0; band < grid.bands(); band++) {
                int shrink = grid.shrink(look);
                int x = grid.tileX(look, plan.layout().width());
                int y = grid.tileY(look, band, plan.layout().height());
                int[] tile = {x, y, x + plan.layout().width() / shrink, y + plan.layout().height() / shrink};
                assertThat(tile[2]).isLessThanOrEqualTo(plan.width());
                assertThat(tile[3]).isLessThanOrEqualTo(plan.height());
                for (int i = 0; i < look * grid.bands() + band; i++) {
                    int[] other = tiles[i];
                    assertThat(tile[0] >= other[2] || other[0] >= tile[2] || tile[1] >= other[3]
                            || other[1] >= tile[3]).as("look %d band %d over tile %d", look, band, i).isTrue();
                }
                tiles[look * grid.bands() + band] = tile;
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "a10, 3072, 9228, 6152, false", "av8b, 3072, 9228, 6152, false", "f16c, 3072, 9228, 6152, false",
            "f22a, 3072, 9228, 6152, false", "f35a, 3072, 9228, 6152, false", "su33, 3072, 9228, 6152, false",
            "su47, 3072, 9228, 6152, false", "tornado, 3072, 9228, 6152, false",
            "rafale, 3072 2000, 4620, 10176, true",
            "b2a, 4096, 6156, 8208, true", "c130j, 4096, 6156, 8208, true", "mv22, 4096, 6156, 8208, true",
            "tu95ms, 4096, 6156, 8208, true", "lcac, 4096, 6156, 8208, true",
            "kilo, 4096 2048, 6156, 12320, true", "meko_a200, 4096 2048, 6156, 12320, true",
            "osa, 4096 2048, 6156, 12320, true", "visby, 4096 2048, 6156, 12320, true"})
    @DisplayName("the 18 vehicles keep three looks and the paint band, the clean look at full size")
    void vehiclesKeepPaintAndLooks(String name, String sides, int width, int height, boolean reduced) {
        SheetPlan plan = plan(sides(sides), BANDS, true, 16384);

        assertThat(plan.scale()).isEqualTo(1.0f);
        assertThat(plan.grid().bands()).isEqualTo(BANDS);
        assertThat(plan.grid().reduced()).isEqualTo(reduced);
        assertThat(plan.width()).isEqualTo(width);
        assertThat(plan.height()).isEqualTo(height);
        assertHolds(plan, LOOKS);
        assertThat((long) plan.width() * plan.height()).isLessThanOrEqualTo(SheetPlan.MAX_TEXELS);
    }

    @ParameterizedTest
    @ValueSource(ints = {2048, 4096, 8192, 16384})
    @DisplayName("no size and no device drops a look or a band")
    void sizeNeverRefuses(int device) {
        for (String sides : new String[]{"3072", "4096", "4096 2048", "4096 1024", "8192 4096", "16384", "1 5000"}) {
            for (boolean compressed : new boolean[]{true, false}) {
                for (int bands = 1; bands <= SurfaceBake.BANDS; bands++) {
                    SheetPlan plan = plan(sides(sides), bands, compressed, device);
                    assertThat(plan.grid().bands()).isEqualTo(bands);
                    assertHolds(plan, LOOKS);
                }
            }
        }
    }

    @Test
    @DisplayName("a sheet inside the old limits is laid out as before")
    void smallSheetsUnchanged() {
        for (String sides : new String[]{"64", "1024", "2048", "2720", "1024 1024 1024 1024", "2048 1024 512", "2000"}) {
            for (int looks = 1; looks <= 5; looks++) {
                int[] s = sides(sides);
                AtlasLayout layout = AtlasLayout.pack(s, s, ModelAtlas.PADDING, ModelAtlas.MAX_COMPRESSED_SIZE,
                        BlockCompressor.BLOCK);
                VariantGrid grid = VariantGrid.fit(looks, layout.width(), layout.height(), BANDS,
                        ModelAtlas.MAX_COMPRESSED_SIZE);
                if (grid == null) {
                    continue;
                }
                SheetPlan plan = SheetPlan.fit(s, s, looks, BANDS, true, true, () -> {
                    throw new AssertionError("asked the device");
                });
                assertThat(plan.grid()).isEqualTo(grid);
                assertThat(plan.scale()).isEqualTo(1.0f);
                for (int i = 0; i < s.length; i++) {
                    assertThat(plan.layout().sprite(i)).isEqualTo(layout.sprite(i));
                    assertThat(plan.layout().cell(i)).isEqualTo(layout.cell(i));
                }
            }
        }
    }

    @Test
    @DisplayName("nothing to lose => still refused")
    void withoutPaintOrLooksRefused() {
        int[] sides = {4096, 4096, 4096, 4096, 4096};
        assertThat(SheetPlan.fit(sides, sides, 1, 1, true, false, () -> 16384)).isNull();
    }

    /** {@code skin_lbs.glsl}, gemrender_variantUv. */
    private static float[] shader(float u, float v, VariantUv offset) {
        return offset.u() < 4.0f ? new float[]{u + offset.u(), v + offset.v()}
                : new float[]{u * 0.5f + (offset.u() - 4.0f), v * 0.5f + offset.v()};
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4, 5})
    @DisplayName("a mesh uv reads its own material, look and band; the reduced looks as the mean of 2x2 texels")
    void uvsLandOnReducedLooks(int looks) {
        int[] widths = {64, 30, 7};
        int[] heights = {48, 30, 5};
        AtlasLayout layout = AtlasLayout.pack(widths, heights, ModelAtlas.PADDING, 4096, 8);
        VariantGrid grid = VariantGrid.reduced(looks, BANDS);
        Random random = new Random(18);

        try (NativeImage sheet = new NativeImage(grid.sheetWidth(layout.width()), grid.sheetHeight(layout.height()),
                true)) {
            int[][][][] sources = new int[widths.length][looks][BANDS][];
            for (int i = 0; i < widths.length; i++) {
                for (int look = 0; look < looks; look++) {
                    for (int band = 0; band < BANDS; band++) {
                        int[] pixels = random.ints(widths[i] * heights[i]).toArray();
                        sources[i][look][band] = pixels;
                        try (NativeImage image = new NativeImage(widths[i], heights[i], true)) {
                            for (int p = 0; p < pixels.length; p++) {
                                Pixels.set(image, p % widths[i], p / widths[i], pixels[p]);
                            }
                            ModelAtlas.blit(image, sheet, layout, i, grid, look, band);
                        }
                    }
                }
            }

            for (int i = 0; i < widths.length; i++) {
                SpriteUv uv = grid.onSheet(layout.uv(i));
                for (int look = 0; look < looks; look++) {
                    int step = grid.shrink(look);
                    for (int band = 0; band < BANDS; band++) {
                        for (int y = 0; y + step <= heights[i]; y += step) {
                            for (int x = 0; x + step <= widths[i]; x += step) {
                                float[] at = shader(uv.u((x + step / 2.0f) / widths[i]),
                                        uv.v((y + step / 2.0f) / heights[i]), grid.offset(look));
                                int texel = Pixels.get(sheet, (int) (at[0] * sheet.getWidth()),
                                        (int) ((at[1] + band / (float) BANDS) * sheet.getHeight()));
                                int red = 0;
                                for (int k = 0; k < step * step; k++) {
                                    red += sources[i][look][band][(y + k / step) * widths[i] + x + k % step] & 0xFF;
                                }
                                assertThat(texel & 0xFF).as("material %d look %d band %d at %d,%d", i, look, band, x, y)
                                        .isEqualTo((red + step * step / 2) / (step * step));
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("half size keeps solid and pattern coverage apart")
    void reducedCoverageNeverCrossesTheGap() {
        AtlasLayout layout = AtlasLayout.pack(new int[]{64}, new int[]{64}, ModelAtlas.PADDING, 4096, 8);
        VariantGrid grid = VariantGrid.reduced(LOOKS, BANDS);
        Random random = new Random(120);
        int[] levels = {0, 120, 255};
        try (NativeImage sheet = new NativeImage(grid.sheetWidth(layout.width()), grid.sheetHeight(layout.height()),
                true); NativeImage image = new NativeImage(64, 64, true)) {
            for (int p = 0; p < 64 * 64; p++) {
                Pixels.set(image, p % 64, p / 64, levels[random.nextInt(3)] << 24);
            }
            ModelAtlas.blit(image, sheet, layout, 0, grid, 1, 1);
            int x0 = grid.tileX(1, layout.width());
            int y0 = grid.tileY(1, 1, layout.height());
            for (int y = 0; y < layout.height() / 2; y++) {
                for (int x = 0; x < layout.width() / 2; x++) {
                    assertThat(Pixels.get(sheet, x0 + x, y0 + y) >>> 24).matches(a -> a <= 120 || a == 255);
                }
            }
        }
    }

    @Test
    @DisplayName("preview of a reduced sheet: the same uvs")
    void previewKeepsReducedUvs() {
        AtlasLayout layout = AtlasLayout.pack(new int[]{200, 90}, new int[]{200, 90}, ModelAtlas.PADDING, 4096, 8);
        VariantGrid grid = VariantGrid.reduced(LOOKS, BANDS);
        try (NativeImage sheet = new NativeImage(grid.sheetWidth(layout.width()), grid.sheetHeight(layout.height()),
                true)) {
            for (int look = 0; look < LOOKS; look++) {
                for (int band = 0; band < BANDS; band++) {
                    for (int i = 0; i < 2; i++) {
                        AtlasLayout.Sprite sprite = layout.sprite(i);
                        try (NativeImage flat = new NativeImage(sprite.width(), sprite.height(), true)) {
                            for (int p = 0; p < sprite.width() * sprite.height(); p++) {
                                Pixels.set(flat, p % sprite.width(), p / sprite.width(), colour(look, band, i));
                            }
                            ModelAtlas.blit(flat, sheet, layout, i, grid, look, band);
                        }
                    }
                }
            }
            for (int factor = 2; factor <= 7; factor++) {
                try (NativeImage preview = SheetPreview.of(sheet, layout, grid, factor)) {
                    for (int look = 0; look < LOOKS; look++) {
                        for (int band = 0; band < BANDS; band++) {
                            for (int i = 0; i < 2; i++) {
                                SpriteUv uv = grid.onSheet(layout.uv(i));
                                float[] at = shader(uv.u(0.5f), uv.v(0.5f), grid.offset(look));
                                assertThat(Pixels.get(preview, (int) (at[0] * preview.getWidth()),
                                        (int) ((at[1] + band / (float) BANDS) * preview.getHeight())))
                                        .isEqualTo(colour(look, band, i));
                            }
                        }
                    }
                }
            }
        }
    }

    private static int colour(int look, int band, int material) {
        return 200 << 24 | 40 + 50 * look << 16 | 40 + 50 * band << 8 | 40 + 50 * material;
    }

    @Test
    void reducedOffsetsAreTilePositions() {
        for (int looks = 2; looks <= 5; looks++) {
            VariantGrid grid = VariantGrid.reduced(looks, BANDS);
            for (int look = 1; look < looks; look++) {
                assertThat(grid.offset(look).u() - VariantUv.REDUCED)
                        .isCloseTo(grid.tileX(look, 4104) / (float) grid.sheetWidth(4104), within(1e-6f));
                assertThat(grid.offset(look).v())
                        .isCloseTo(grid.tileY(look, 0, 6160) / (float) grid.sheetHeight(6160), within(1e-6f));
            }
        }
    }
}
