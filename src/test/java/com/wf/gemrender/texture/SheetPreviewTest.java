package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SheetPreviewTest {
    /** Every (variant, band, cell) of the sheet one flat colour of its own. */
    private static int flat(int variant, int band, int cell) {
        return (200 + 10 * variant) << 24 | (40 + 60 * band) << 16 | (20 + 90 * cell) << 8 | 10 + 70 * variant;
    }

    private static NativeImage sheet(AtlasLayout layout, VariantGrid grid, int variants) {
        NativeImage sheet = new NativeImage(grid.sheetWidth(layout.width()), grid.sheetHeight(layout.height()), true);
        for (int variant = 0; variant < variants; variant++) {
            for (int band = 0; band < grid.bands(); band++) {
                for (int i = 0; i < layout.count(); i++) {
                    AtlasLayout.Sprite cell = layout.cell(i);
                    fill(sheet, grid.tileX(variant, layout.width()) + cell.x(),
                            grid.tileY(variant, band, layout.height()) + cell.y(), cell.width(), cell.height(),
                            flat(variant, band, i));
                }
            }
        }
        return sheet;
    }

    private static void fill(NativeImage image, int x0, int y0, int width, int height, int pixel) {
        for (int y = y0; y < y0 + height; y++) {
            for (int x = x0; x < x0 + width; x++) {
                Pixels.set(image, x, y, pixel);
            }
        }
    }

    private static int at(NativeImage image, float u, float v) {
        return Pixels.get(image, (int) (u * image.getWidth()), (int) (v * image.getHeight()));
    }

    @ParameterizedTest
    @CsvSource({"4092, 8184, 4", "2048, 2048, 1", "2049, 100, 2", "8192, 8192, 4", "300, 200, 1"})
    void factorBringsTheLongerSideDown(int width, int height, int factor) {
        assertThat(SheetPreview.factor(width, height, 2048)).isEqualTo(factor);
    }

    @ParameterizedTest
    @CsvSource({"2", "3", "4", "5", "7"})
    @DisplayName("tiles, bands and cells never mix, also where the factor does not divide them; uvs still land")
    void keepsTilesBandsAndCellsApart(int factor) {
        AtlasLayout layout = AtlasLayout.pack(new int[]{61, 40}, new int[]{47, 30}, ModelAtlas.PADDING, 4096, 4);
        VariantGrid grid = new VariantGrid(2, 2, SurfaceBake.BANDS);

        try (NativeImage sheet = sheet(layout, grid, 3);
             NativeImage preview = SheetPreview.of(sheet, layout, grid, factor)) {
            assertThat(preview.getWidth() % grid.cols()).isZero();
            assertThat(preview.getHeight() % grid.tilesDown()).isZero();

            for (int variant = 0; variant < 3; variant++) {
                for (int band = 0; band < grid.bands(); band++) {
                    for (int i = 0; i < layout.count(); i++) {
                        SpriteUv uv = grid.onSheet(layout.uv(i));
                        float u = uv.uOffset() + uv.uScale() / 2 + grid.offset(variant)
                                .u();
                        float v = uv.vOffset() + uv.vScale() / 2 + grid.offset(variant)
                                .v() + band / (float) grid.bands();
                        assertThat(at(preview, u, v)).isEqualTo(flat(variant, band, i));
                    }
                }
            }
            for (int y = 0; y < preview.getHeight(); y++) {
                for (int x = 0; x < preview.getWidth(); x++) {
                    int pixel = Pixels.get(preview, x, y);
                    assertThat(pixel == 0 || isFlat(pixel)).isTrue();
                }
            }
        }
    }

    private static boolean isFlat(int pixel) {
        for (int variant = 0; variant < 3; variant++) {
            for (int band = 0; band < SurfaceBake.BANDS; band++) {
                for (int cell = 0; cell < 2; cell++) {
                    if (pixel == flat(variant, band, cell)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Test
    @DisplayName("coverage averages one kind of paint; the other bands average everything")
    void coverageNeverCrossesTheGap() {
        AtlasLayout layout = AtlasLayout.pack(new int[]{8}, new int[]{8}, 0, 4096, 4);
        VariantGrid grid = VariantGrid.single(SurfaceBake.PAINTED_BANDS);

        try (NativeImage sheet = new NativeImage(8, 16, true)) {
            // Left texel of the preview 3:1 solid, right 3:1 pattern.
            fill(sheet, 0, 0, 8, 8, 100 << 24);
            fill(sheet, 0, 0, 1, 8, 200 << 24);
            fill(sheet, 0, 8, 8, 8, 120 << 24);
            fill(sheet, 0, 8, 1, 8, 255 << 24);
            fill(sheet, 5, 8, 3, 8, 200 << 24);
            try (NativeImage preview = SheetPreview.of(sheet, layout, grid, 4)) {
                assertThat(Pixels.get(preview, 0, 0) >>> 24).isEqualTo(125);
                assertThat(Pixels.get(preview, 0, 2) >>> 24).isEqualTo(120);
                assertThat(Pixels.get(preview, 1, 2) >>> 24).isEqualTo(200);
            }
        }
    }
}
