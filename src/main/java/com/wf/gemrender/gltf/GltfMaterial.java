package com.wf.gemrender.gltf;

import com.wf.gemrender.Ids;

import com.wf.gemrender.GemRender;
import com.wf.gemrender.texture.SurfaceBake;
import dev.engine_room.flywheel.api.material.*;
import dev.engine_room.flywheel.lib.material.CutoutShaders;
import dev.engine_room.flywheel.lib.material.SimpleMaterial;
import dev.engine_room.flywheel.lib.material.SimpleMaterialShaders;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

public record GltfMaterial(@Nullable ResourceLocation texture, AlphaMode alphaMode, float alphaCutoff,
                           boolean doubleSided, int bands) {
    public static final ResourceLocation UNTEXTURED =
            Ids.of(GemRender.MOD_ID, "untextured");
    /** {@link #bands} of a texture of its own in a model with a variant sheet: ignores variant and paint. */
    public static final int OFF_SHEET = 0;
    public static final float[] CUTOUTS = {0.0f, 0.1f, 0.5f};
    private static final boolean OIT = !"false".equalsIgnoreCase(System.getProperty("gemrender.oit"));
    private static final MaterialShaders PBR_SHADERS = new SimpleMaterialShaders(
            Ids.of("flywheel", "material/default.vert"),
            Ids.of(GemRender.MOD_ID, "material/pbr.frag"));
    private static final MaterialShaders PAINTED_SHADERS = new SimpleMaterialShaders(
            Ids.of("flywheel", "material/default.vert"),
            Ids.of(GemRender.MOD_ID, "material/painted.frag"));
    private static final MaterialShaders OFF_SHEET_SHADERS = new SimpleMaterialShaders(
            Ids.of(GemRender.MOD_ID, "material/off_sheet.vert"),
            Ids.of(GemRender.MOD_ID, "material/off_sheet.frag"));

    public GltfMaterial(@Nullable ResourceLocation texture, AlphaMode alphaMode, float alphaCutoff,
                        boolean doubleSided) {
        this(texture, alphaMode, alphaCutoff, doubleSided, 1);
    }

    public GltfMaterial {
        alphaCutoff = alphaMode == AlphaMode.MASK ? quantiseCutoff(alphaCutoff) : 0.0f;
    }

    @Nullable
    public static Material depthPassFor(Material colour) {
        if (colour.transparency() != Transparency.TRANSLUCENT || colour.writeMask()
                .depth()) {
            return null;
        }

        return SimpleMaterial.builderOf(colour)
                .writeMask(WriteMask.DEPTH)
                .cutout(CutoutShaders.EPSILON)
                .build();
    }

    public static float quantiseCutoff(float cutoff) {
        float chosen = CUTOUTS[0];
        for (float candidate : CUTOUTS) {
            if (Math.abs(cutoff - candidate) < Math.abs(cutoff - chosen)) {
                chosen = candidate;
            }
        }

        if (Math.abs(cutoff - chosen) > 0.05f) {
            GemRender.LOGGER.warn("glTF alphaCutoff {} has no Flywheel cutout shader; using {} instead. "
                            + "Fragments between the two thresholds will render as though masked at {}.",
                    cutoff, chosen, chosen);
        }
        return chosen;
    }

    /** {@link #bands} of the material {@code material} came from ({@link #toFlywheel}). */
    public static int bands(Material material) {
        return material.shaders() == PBR_SHADERS ? SurfaceBake.BANDS
                : material.shaders() == PAINTED_SHADERS ? SurfaceBake.PAINTED_BANDS
                : material.shaders() == OFF_SHEET_SHADERS ? OFF_SHEET : 1;
    }

    public boolean banded() {
        return bands > 1;
    }

    /** {@code bands}: of the sheet {@code replacement} is, 1 = drawn as a plain texture, or {@link #OFF_SHEET}. */
    public GltfMaterial onTexture(ResourceLocation replacement, int bands) {
        return new GltfMaterial(replacement, alphaMode, alphaCutoff, doubleSided, bands);
    }

    public boolean orderIndependent() {
        return OIT && alphaMode == AlphaMode.BLEND;
    }

    public Material toFlywheel() {
        SimpleMaterial.Builder builder = SimpleMaterial.builder();
        if (!UNTEXTURED.equals(texture) && texture != null) {
            builder.texture(texture);
        }

        if (banded()) {
            builder.shaders(bands == SurfaceBake.BANDS ? PBR_SHADERS : PAINTED_SHADERS);

            builder.cardinalLightingMode(CardinalLightingMode.OFF);
        } else if (bands == OFF_SHEET) {
            builder.shaders(OFF_SHEET_SHADERS);
        }

        builder.mipmap(false);

        builder.backfaceCulling(!doubleSided);

        switch (alphaMode) {
            case OPAQUE -> {
                builder.transparency(Transparency.OPAQUE);
                builder.cutout(CutoutShaders.OFF);
            }
            case MASK -> {
                builder.transparency(Transparency.OPAQUE);
                builder.cutout(cutout());
            }
            case BLEND -> {
                if (orderIndependent()) {
                    builder.transparency(Transparency.ORDER_INDEPENDENT);
                } else {
                    builder.transparency(Transparency.TRANSLUCENT);
                    builder.writeMask(WriteMask.COLOR);
                }

                builder.cutout(CutoutShaders.OFF);
            }
        }

        return builder.build();
    }

    private CutoutShader cutout() {
        if (alphaCutoff >= 0.5f) {
            return CutoutShaders.HALF;
        }
        return alphaCutoff >= 0.1f ? CutoutShaders.ONE_TENTH : CutoutShaders.EPSILON;
    }

    public String describe() {
        return switch (alphaMode) {
            case OPAQUE -> "opaque";
            case MASK -> "mask@" + alphaCutoff;

            case BLEND -> orderIndependent() ? "blend/oit" : "blend/sorted+depth";
        } + (doubleSided ? " two-sided" : "") + (bands == SurfaceBake.BANDS ? " pbr" : banded() ? " painted" : "");
    }

    public enum AlphaMode {
        OPAQUE,

        MASK,

        BLEND
    }
}
