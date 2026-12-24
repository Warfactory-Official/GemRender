package com.wf.gemrender.texture;

import org.jetbrains.annotations.Nullable;

/**
 * Tiles of a variant sheet. {@code reduced}: variant 0 at full size, the others at half size beside it, two to a
 * column; {@code cols} = those columns, {@code rows} = 1, tile sides a multiple of 2.
 */
public record VariantGrid(int cols, int rows, int bands, boolean reduced) {
    public VariantGrid {
        if (cols < 1 || rows < 1 || bands < 1) {
            throw new IllegalArgumentException("a variant grid is at least 1x1 in 1 band, not " + cols + "x"
                    + rows + " in " + bands);
        }
    }

    public VariantGrid(int cols, int rows, int bands) {
        this(cols, rows, bands, false);
    }

    public static VariantGrid single(int bands) {
        return new VariantGrid(1, 1, bands);
    }

    @Nullable
    public static VariantGrid fit(int wanted, int tileWidth, int tileHeight, int bands, int maxSize) {
        VariantGrid best = null;
        long bestArea = Long.MAX_VALUE;

        for (int cols = 1; cols <= Math.max(1, wanted); cols++) {
            int rows = (Math.max(1, wanted) + cols - 1) / cols;

            long width = (long) tileWidth * cols;
            long height = (long) tileHeight * rows * bands;
            if (width > maxSize || height > maxSize) {
                continue;
            }

            long area = width * height;
            if (area < bestArea) {
                bestArea = area;
                best = new VariantGrid(cols, rows, bands);
            }
        }
        return best;
    }

    /** {@code wanted >= 2}. */
    static VariantGrid reduced(int wanted, int bands) {
        return new VariantGrid(wanted / 2, 1, bands, true);
    }

    public int capacity() {
        return reduced ? 1 + 2 * cols : cols * rows;
    }

    public int tilesDown() {
        return rows * bands;
    }

    public int sheetWidth(int tileWidth) {
        return reduced ? tileWidth + cols * (tileWidth / 2) : tileWidth * cols;
    }

    public int sheetHeight(int tileHeight) {
        return tileHeight * tilesDown();
    }

    /** Full-size texels per texel of {@code variant}'s tile, per side. */
    public int shrink(int variant) {
        return reduced && variant > 0 ? 2 : 1;
    }

    public int column(int variant) {
        return reduced ? (variant + 1) / 2 : variant % cols;
    }

    public int row(int variant) {
        return reduced ? variant == 0 ? 0 : (variant - 1) % 2 : variant / cols;
    }

    public int tileX(int variant, int tileWidth) {
        return reduced && variant > 0 ? tileWidth + (column(variant) - 1) * (tileWidth / 2)
                : column(variant) * tileWidth;
    }

    public int tileY(int variant, int band, int tileHeight) {
        return band * rows * tileHeight + row(variant) * (tileHeight / shrink(variant));
    }

    public VariantUv offset(int variant) {
        if (reduced && variant > 0) {
            return VariantUv.reduced((column(variant) + 1) / (cols + 2.0f), row(variant) / (2.0f * bands));
        }
        return new VariantUv(column(variant) / (float) cols, row(variant) / (float) tilesDown());
    }

    public SpriteUv onSheet(SpriteUv tileUv) {
        float across = reduced ? 1.0f + cols / 2.0f : cols;
        return new SpriteUv(tileUv.uOffset() / across, tileUv.vOffset() / tilesDown(),
                tileUv.uScale() / across, tileUv.vScale() / tilesDown());
    }
}
