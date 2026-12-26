package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.GemRender;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

public final class SurfaceBake implements AutoCloseable {
    /** Base, surface, emissive + coverage. */
    public static final int BANDS = 3;

    /** Base, coverage: every material metallic 0, roughness 1, no normal map, no emission. */
    public static final int PAINTED_BANDS = 2;

    private static final int FLAT_NORMAL = 128;

    /** Surface texel every material of a {@link #PAINTED_BANDS} sheet would bake to. */
    public static final int INERT_SURFACE = pack(FLAT_NORMAL, FLAT_NORMAL, 255, 0);

    private final NativeImage[] bands;
    private final int width;
    private final int height;

    private SurfaceBake(NativeImage[] bands, int width, int height) {
        this.bands = bands;
        this.width = width;
        this.height = height;
    }

    @Nullable
    public static SurfaceBake of(MaterialMaps maps, int bands) {
        NativeImage base = read(maps.baseColor());
        if (maps.baseColor() != null && base == null) {
            return null;
        }

        NativeImage normal = read(maps.normal());
        NativeImage orm = read(maps.metallicRoughness());
        NativeImage occlusion = read(maps.occlusion());
        NativeImage emissive = read(maps.emissive());
        NativeImage paint = read(maps.paint());
        NativeImage solid = read(ModelTextures.sibling(maps.paint(), MaterialMaps.SOLID_SUFFIX));

        try {
            SurfaceBake bake = bake(maps, bands, base, normal, orm, occlusion, emissive, paint, solid);
            if (bake.bands[0] == base) {
                base = null;
            }
            return bake;
        } finally {
            close(base);
            close(normal);
            close(orm);
            close(occlusion);
            close(emissive);
            close(paint);
            close(solid);
        }
    }

    /** Takes {@code base} as its first band when nothing changes it; every other image stays the caller's. */
    static SurfaceBake bake(MaterialMaps maps, int bands, @Nullable NativeImage base, @Nullable NativeImage normal,
                            @Nullable NativeImage orm, @Nullable NativeImage occlusion,
                            @Nullable NativeImage emissive, @Nullable NativeImage paint,
                            @Nullable NativeImage solid) {
        int width = size(base, normal, orm, occlusion, emissive, true);
        int height = size(base, normal, orm, occlusion, emissive, false);

        NativeImage[] out = new NativeImage[bands];
        out[0] = base != null && maps.baseColorUnmodified() ? base : bakeBase(maps, base, occlusion, width, height);
        if (bands == BANDS) {
            out[1] = bakeSurface(maps, normal, orm, width, height);
        }
        if (bands > 1) {
            out[bands - 1] = bakeEmissive(maps, emissive, paint, solid, width, height);
        }
        return new SurfaceBake(out, width, height);
    }

    private static NativeImage bakeBase(MaterialMaps maps, @Nullable NativeImage base,
                                        @Nullable NativeImage occlusion, int width, int height) {
        Source bases = new Source(base, width, height, 0xFFFFFFFF);
        Source shades = new Source(occlusion, width, height, 0xFFFFFFFF);
        int[] a = scaled(maps.baseColorA());
        int[] r = scaled(maps.baseColorR());
        int[] g = scaled(maps.baseColorG());
        int[] b = scaled(maps.baseColorB());
        return rows(width, height, (y, row) -> {
            int[] from = bases.row(y);
            if (occlusion == null) {
                for (int x = 0; x < width; x++) {
                    int pixel = from[x];
                    row[x] = pack(r[red(pixel)], g[green(pixel)], b[blue(pixel)], a[alpha(pixel)]);
                }
                return;
            }
            int[] shaded = shades.row(y);
            for (int x = 0; x < width; x++) {
                int pixel = from[x];
                float sampled = red(shaded[x]) / 255.0f;
                float shade = 1.0f + maps.occlusionStrength() * (sampled - 1.0f);
                row[x] = pack(
                        scale(red(pixel), maps.baseColorR() * shade),
                        scale(green(pixel), maps.baseColorG() * shade),
                        scale(blue(pixel), maps.baseColorB() * shade),
                        a[alpha(pixel)]);
            }
        });
    }

    private static NativeImage bakeSurface(MaterialMaps maps, @Nullable NativeImage normal,
                                           @Nullable NativeImage orm, int width, int height) {
        // Unmapped material on a painted sheet: glTF's default metallic 1 would turn it to metal.
        int[] roughness = scaled(maps.pbr() ? maps.roughnessFactor() : 1.0f);
        int[] metallic = scaled(maps.pbr() ? maps.metallicFactor() : 0.0f);
        int[] slope = new int[256];
        for (int i = 0; i < 256; i++) {
            slope[i] = scaleAbout(i, maps.normalScale());
        }
        Source normals = new Source(normal, width, height, 0);
        Source orms = new Source(orm, width, height, 0xFFFFFFFF);
        return rows(width, height, (y, row) -> {
            int[] normalRow = normals.row(y);
            int[] ormRow = orms.row(y);
            for (int x = 0; x < width; x++) {
                int nx = normal == null ? FLAT_NORMAL : slope[red(normalRow[x])];
                int ny = normal == null ? FLAT_NORMAL : slope[green(normalRow[x])];
                row[x] = pack(nx, ny, roughness[green(ormRow[x])], metallic[blue(ormRow[x])]);
            }
        });
    }

    /**
     * Alpha = paint coverage c (mask alpha, else 0): pattern => 136 + 119c, solid ({@code _solid} red >= 128)
     * => 120c. Nearest-sampled; the 121..135 gap absorbs BC7 error. Decoded by {@code paint.glsl}.
     */
    private static NativeImage bakeEmissive(MaterialMaps maps, @Nullable NativeImage emissive,
                                            @Nullable NativeImage paint, @Nullable NativeImage solid,
                                            int width, int height) {
        int[] r = scaled(maps.emissiveR());
        int[] g = scaled(maps.emissiveG());
        int[] b = scaled(maps.emissiveB());
        int[] pattern = new int[256];
        int[] flat = new int[256];
        for (int i = 0; i < 256; i++) {
            pattern[i] = coverage(i, false);
            flat[i] = coverage(i, true);
        }
        Source glows = new Source(emissive, width, height, 0xFFFFFFFF);
        Source paints = new Source(paint, width, height, 0);
        Source solids = new Source(solid, width, height, 0);
        return rows(width, height, (y, row) -> {
            int[] glow = glows.row(y);
            int[] mask = paints.row(y);
            int[] mean = solids.row(y);
            for (int x = 0; x < width; x++) {
                int pixel = glow[x];
                int[] covered = red(mean[x]) >= 128 ? flat : pattern;
                row[x] = pack(r[red(pixel)], g[green(pixel)], b[blue(pixel)], covered[alpha(mask[x])]);
            }
        });
    }

    private interface RowBake {
        void fill(int y, int[] row);
    }

    private static NativeImage rows(int width, int height, RowBake bake) {
        NativeImage out = new NativeImage(width, height, false);
        Rows to = new Rows(out);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            bake.fill(y, row);
            to.write(0, y, row, 0, width);
        }
        return out;
    }

    /** Rows of an image nearest-sampled to {@code width x height}; none => one constant. One thread. */
    private static final class Source {
        @Nullable
        private final Rows rows;
        private final int fromWidth;
        private final int fromHeight;
        private final int height;
        private final int[] read;
        private final int[] row;
        private int held = -1;

        Source(@Nullable NativeImage image, int width, int height, int constant) {
            this.rows = image == null ? null : new Rows(image);
            this.fromWidth = image == null ? width : image.getWidth();
            this.fromHeight = image == null ? height : image.getHeight();
            this.height = height;
            this.row = new int[width];
            this.read = fromWidth == width ? row : new int[fromWidth];
            if (image == null) {
                Arrays.fill(row, constant);
            }
        }

        int[] row(int y) {
            int from = fromHeight == height ? y : Math.min(fromHeight - 1, y * fromHeight / height);
            if (rows == null || from == held) {
                return row;
            }
            held = from;
            rows.read(0, from, read, 0, fromWidth);
            if (read != row) {
                for (int x = 0; x < row.length; x++) {
                    row[x] = read[Math.min(fromWidth - 1, x * fromWidth / row.length)];
                }
            }
            return row;
        }
    }

    private static int[] scaled(float factor) {
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) {
            out[i] = scale(i, factor);
        }
        return out;
    }

    /** This bake at {@code width x height}, no larger than it is. */
    SurfaceBake shrunk(int width, int height) {
        NativeImage[] out = new NativeImage[bands.length];
        for (int band = 0; band < out.length; band++) {
            out[band] = new NativeImage(width, height, false);
            boolean coverage = band > 0 && band == out.length - 1;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    Pixels.set(out[band], x, y, SheetPreview.average(bands[band], 0, 0,
                            SheetPreview.start(x, this.width, width), SheetPreview.start(y, this.height, height),
                            SheetPreview.end(x, this.width, width), SheetPreview.end(y, this.height, height),
                            coverage));
                }
            }
        }
        return new SurfaceBake(out, width, height);
    }

    private static int coverage(int alpha, boolean solid) {
        if (alpha == 0) {
            return 0;
        }
        return solid ? Math.round(alpha * 120 / 255.0f) : 136 + Math.round(alpha * 119 / 255.0f);
    }

    private static int size(@Nullable NativeImage base, @Nullable NativeImage normal,
                            @Nullable NativeImage orm, @Nullable NativeImage occlusion, @Nullable NativeImage emissive,
                            boolean wide) {
        if (base != null) {
            return wide ? base.getWidth() : base.getHeight();
        }

        int largest = 1;
        for (NativeImage image : new NativeImage[]{normal, orm, occlusion, emissive}) {
            if (image != null) {
                largest = Math.max(largest, wide ? image.getWidth() : image.getHeight());
            }
        }
        return largest;
    }

    @Nullable
    private static NativeImage read(@Nullable ResourceLocation source) {
        if (source == null) {
            return null;
        }
        NativeImage image = ModelTextures.read(source);
        if (image == null) {
            GemRender.LOGGER.warn("Could not read {}; the material will bake without it", source);
        }
        return image;
    }

    private static void close(@Nullable NativeImage image) {
        if (image != null) {
            image.close();
        }
    }

    private static int red(int pixel) {
        return pixel & 0xFF;
    }

    private static int green(int pixel) {
        return (pixel >> 8) & 0xFF;
    }

    private static int blue(int pixel) {
        return (pixel >> 16) & 0xFF;
    }

    private static int alpha(int pixel) {
        return (pixel >>> 24) & 0xFF;
    }

    private static int pack(int r, int g, int b, int a) {
        return (a << 24) | (b << 16) | (g << 8) | r;
    }

    private static int scale(int channel, float factor) {
        return Mth.clamp(Math.round(channel * factor), 0, 255);
    }

    private static int scaleAbout(int channel, float factor) {
        return Mth.clamp(Math.round(FLAT_NORMAL + (channel - FLAT_NORMAL) * factor), 0, 255);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int bands() {
        return bands.length;
    }

    public NativeImage band(int index) {
        return bands[index];
    }

    @Override
    public void close() {
        for (NativeImage band : bands) {
            band.close();
        }
    }
}
