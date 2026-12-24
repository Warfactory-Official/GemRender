package com.wf.gemrender.texture;

import org.jetbrains.annotations.Nullable;

import java.util.function.IntSupplier;

/**
 * One tile and where its variants go. {@code layout} is packed from the sources at {@code scale}.
 */
record SheetPlan(AtlasLayout layout, VariantGrid grid, float scale) {
    /** Texels of a compressed sheet whose variants are all full size: 64 MB. RGBA8: a quarter, same bytes. */
    static final long FULL_TEXELS = 8192L * 8192L;

    /** Texels of a compressed sheet at all: 96 MB. */
    static final long MAX_TEXELS = FULL_TEXELS * 3 / 2;

    private static final int DEVICE_LIMIT = 16384;

    private static final float STEP = 0.98f;

    /**
     * Within {@link ModelAtlas}'s side limit, else ({@code keep}) past it: every variant full size, else all but the
     * first at half size, else the sources shrunk until one of the two fits. Null only without {@code keep}.
     */
    @Nullable
    static SheetPlan fit(int[] widths, int[] heights, int variants, int bands, boolean compressed, boolean keep,
                         IntSupplier deviceSize) {
        int side = compressed ? ModelAtlas.MAX_COMPRESSED_SIZE : ModelAtlas.MAX_SIZE;
        int block = compressed ? BlockCompressor.BLOCK : 1;
        SheetPlan plan = full(widths, heights, variants, bands, block, side, Long.MAX_VALUE, 1.0f);
        if (plan != null || !keep) {
            return plan;
        }

        int device = Math.min(DEVICE_LIMIT, deviceSize.getAsInt());
        int bytes = compressed ? 1 : KtxImage.BYTES_PER_PIXEL;
        for (float scale = 1.0f; ; scale *= STEP) {
            int[] w = scaled(widths, scale);
            int[] h = scaled(heights, scale);
            plan = full(w, h, variants, bands, block, device, FULL_TEXELS / bytes, scale);
            if (plan == null && variants > 1) {
                plan = reduced(w, h, variants, bands, device, MAX_TEXELS / bytes, scale);
            }
            if (plan != null) {
                return plan;
            }
        }
    }

    @Nullable
    private static SheetPlan full(int[] widths, int[] heights, int variants, int bands, int block, int side,
                                  long texels, float scale) {
        AtlasLayout layout = AtlasLayout.pack(widths, heights, ModelAtlas.PADDING, side, block);
        VariantGrid grid = layout == null ? null
                : VariantGrid.fit(variants, layout.width(), layout.height(), bands, side);
        return grid == null ? null : within(new SheetPlan(layout, grid, scale), side, texels);
    }

    /** Cells twice a block: still whole blocks at half size. */
    @Nullable
    private static SheetPlan reduced(int[] widths, int[] heights, int variants, int bands, int side, long texels,
                                     float scale) {
        AtlasLayout layout = AtlasLayout.pack(widths, heights, ModelAtlas.PADDING, side, 2 * BlockCompressor.BLOCK);
        return layout == null ? null
                : within(new SheetPlan(layout, VariantGrid.reduced(variants, bands), scale), side, texels);
    }

    @Nullable
    private static SheetPlan within(SheetPlan plan, int side, long texels) {
        return plan.width() <= side && plan.height() <= side && (long) plan.width() * plan.height() <= texels
                ? plan : null;
    }

    private static int[] scaled(int[] sizes, float scale) {
        int[] out = new int[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            out[i] = Math.max(1, Math.round(sizes[i] * scale));
        }
        return out;
    }

    int width() {
        return grid.sheetWidth(layout.width());
    }

    int height() {
        return grid.sheetHeight(layout.height());
    }
}
