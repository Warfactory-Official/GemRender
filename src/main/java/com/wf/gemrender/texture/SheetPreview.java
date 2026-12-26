package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;

/** Box-filtered stand-in for a sheet: same grid, every tile, band and cell reduced on its own. */
final class SheetPreview {
    private static final int CHANNELS = 4;

    /** Inside {@link SurfaceBake}'s coverage gap: solid below, pattern above. */
    private static final int PATTERN = 128;

    private SheetPreview() {
    }

    /** Smallest whole reduction that brings the longer side to about {@code maxSize}; 1 = fits already. */
    static int factor(int width, int height, int maxSize) {
        return Math.max(1, (Math.max(width, height) + maxSize - 1) / maxSize);
    }

    static NativeImage of(NativeImage sheet, AtlasLayout layout, VariantGrid grid, int factor) {
        int whole = grid.reduced() ? 2 : 1;
        int width = (layout.width() + factor * whole - 1) / (factor * whole) * whole;
        int height = (layout.height() + factor * whole - 1) / (factor * whole) * whole;

        NativeImage out = new NativeImage(grid.sheetWidth(width), grid.sheetHeight(height), true);
        int[][] cells = new int[3][];
        for (int variant = 0; variant < grid.capacity(); variant++) {
            int shrink = grid.shrink(variant);
            if (cells[shrink] == null) {
                cells[shrink] = cells(layout, width / shrink, height / shrink);
            }
        }
        Spread.over(grid.capacity() * grid.bands(), part -> {
            int variant = part / grid.bands();
            int band = part % grid.bands();
            int shrink = grid.shrink(variant);
            tile(sheet, grid.tileX(variant, layout.width()), grid.tileY(variant, band, layout.height()),
                    out, grid.tileX(variant, width), grid.tileY(variant, band, height),
                    width / shrink, height / shrink, layout, cells[shrink], shrink,
                    grid.bands() > 1 && band == grid.bands() - 1);
        });
        return out;
    }

    private static void tile(NativeImage sheet, int fromX, int fromY, NativeImage out, int toX, int toY, int width,
                             int height, AtlasLayout layout, int[] cells, int shrink, boolean coverage) {
        int tileWidth = layout.width() / shrink;
        int tileHeight = layout.height() / shrink;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = cells[y * width + x];
                if (index < 0) {
                    continue;
                }
                AtlasLayout.Sprite cell = layout.cell(index);
                int x0 = Math.max(cell.x() / shrink, start(x, tileWidth, width));
                int x1 = Math.min((cell.x() + cell.width()) / shrink, end(x, tileWidth, width));
                int y0 = Math.max(cell.y() / shrink, start(y, tileHeight, height));
                int y1 = Math.min((cell.y() + cell.height()) / shrink, end(y, tileHeight, height));
                Pixels.set(out, toX + x, toY + y, average(sheet, fromX, fromY, x0, y0, x1, y1, coverage));
            }
        }
    }

    /** Cell under each preview texel's centre, -1 = none. */
    private static int[] cells(AtlasLayout layout, int width, int height) {
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            int cy = (int) ((2L * y + 1) * layout.height() / (2L * height));
            for (int x = 0; x < width; x++) {
                int cx = (int) ((2L * x + 1) * layout.width() / (2L * width));
                out[y * width + x] = cellAt(layout, cx, cy);
            }
        }
        return out;
    }

    private static int cellAt(AtlasLayout layout, int x, int y) {
        for (int i = 0; i < layout.count(); i++) {
            AtlasLayout.Sprite cell = layout.cell(i);
            if (x >= cell.x() && x < cell.x() + cell.width() && y >= cell.y() && y < cell.y() + cell.height()) {
                return i;
            }
        }
        return -1;
    }

    static int start(int texel, int full, int reduced) {
        return (int) ((long) texel * full / reduced);
    }

    static int end(int texel, int full, int reduced) {
        return (int) (((texel + 1L) * full + reduced - 1) / reduced);
    }

    /** {@code coverage}: solid or pattern texels, whichever are more, never a mean across the gap. */
    static int average(NativeImage sheet, int tileX, int tileY, int x0, int y0, int x1, int y1,
                               boolean coverage) {
        int[] sum = new int[CHANNELS];
        int pattern = 0;
        int patternSum = 0;
        int count = (x1 - x0) * (y1 - y0);

        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int pixel = Pixels.get(sheet, tileX + x, tileY + y);
                for (int channel = 0; channel < CHANNELS; channel++) {
                    sum[channel] += pixel >>> 8 * channel & 0xFF;
                }
                int alpha = pixel >>> 24;
                if (alpha >= PATTERN) {
                    pattern++;
                    patternSum += alpha;
                }
            }
        }

        int alpha = round(sum[3], count);
        if (coverage) {
            alpha = 2 * pattern >= count ? round(patternSum, pattern) : round(sum[3] - patternSum, count - pattern);
        }
        return alpha << 24 | round(sum[2], count) << 16 | round(sum[1], count) << 8 | round(sum[0], count);
    }

    private static int round(int sum, int count) {
        return (sum + count / 2) / count;
    }
}
