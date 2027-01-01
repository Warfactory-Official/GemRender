package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
//? if <1.21.11 {
import java.util.function.Supplier;
//?}

/**
 * A living entity's body drawn by GemRender instead of its model's cubes; registered with
 * {@link EntityAppearances#register}. The renderer's own choice of look is kept: invisible-but-seen (translucent),
 * glowing outline, hurt overlay, light; layers (armour, held items) draw as before.
 *
 * <p>Render thread, once per entity draw. 26.1: registries only, the entity draw is not replaced (render-state
 * pipeline); {@code entity} is null there.
 */
public interface EntityAppearance {
    /** Model drawn instead of {@code model}'s cubes; null => vanilla cubes. */
    @Nullable
    GemRenderGltfModel model(@Nullable LivingEntity entity, EntityModel<?> model);

    /**
     * Final skin matrices (mesh -> vanilla entity model space: blocks, y down, the space {@code renderToBuffer} sees)
     * into {@code palette}, {@code gltf.jointCount()} long, GemRender's scratch per {@code gltf} (previous contents
     * kept). {@code model} is posed ({@code setupAnim} ran). False => vanilla cubes.
     */
    boolean pose(@Nullable LivingEntity entity, EntityModel<?> model, GemRenderGltfModel gltf, Matrix4f[] palette);

    /** {@code texture} = the renderer's {@code getTextureLocation(entity)}. Default: every slot -> texture. */
    default TextureSlots slots(@Nullable LivingEntity entity, EntityModel<?> model, ResourceLocation texture) {
        return TextureSlots.all(texture);
    }

    /** Enchantment glint ({@link DrawLook.Glint#ENTITY}) over the drawn body. */
    default boolean glint(@Nullable LivingEntity entity) {
        return false;
    }

    //? if <1.21.11 {
    /** {@code model}'s nodes follow the vanilla parts they name ({@link PartRig}); a null model => vanilla cubes. */
    static EntityAppearance parts(Supplier<@Nullable GemRenderGltfModel> model, PartRig rig) {
        return new EntityAppearance() {
            @Nullable
            @Override
            public GemRenderGltfModel model(@Nullable LivingEntity entity, EntityModel<?> vanilla) {
                return model.get();
            }

            @Override
            public boolean pose(@Nullable LivingEntity entity, EntityModel<?> vanilla, GemRenderGltfModel gltf,
                                Matrix4f[] palette) {
                return rig.pose(vanilla, gltf, palette);
            }
        };
    }
    //?}
}
