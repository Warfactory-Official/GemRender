package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.texture.VariantUv;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Map;

/**
 * Which model a piece of armour draws, per slot; registered with {@link ArmorAppearances#register}.
 *
 * <p>Vanilla asks once per equipment slot; returning {@code null} for a slot draws nothing there (a helmet-only
 * item). {@code entity} is {@code null} on 26.1 (render-state pipeline) and in {@link ArmorAppearances#draw} without
 * a wearer.
 *
 * <p>Trims: {@link #TRIM_SLOT} meshes take the stack's vanilla trim sprite ({@link #slots} ignored for that slot); no
 * trim => not drawn. Their UVs = vanilla armour layer layout (64x32; legs => inner layer, else outer).
 * {@link LayerRig#bake(net.minecraft.client.model.geom.ModelLayerLocation, java.util.List, java.util.Set)} with both
 * slots = vanilla's trimmed piece.
 */
public interface ArmorAppearance {
    String TRIM_SLOT = "trim";

    /** glTF armour frame: y up, face -z, origin at vanilla's model origin. */
    Matrix4fc GLTF = new Matrix4f().scaling(-1.0f, -1.0f, 1.0f);
    /** Vanilla model space (blocks, y down): {@link LayerRig} output. */
    Matrix4fc MODEL = new Matrix4f();

    /** The model this piece draws, or {@code null} for none. */
    @Nullable
    GemRenderGltfModel model(@Nullable LivingEntity entity, ItemStack stack, EquipmentSlot slot);

    /** Which of the model's variants this piece wears. See {@link ItemAppearance#variant}. */
    default VariantUv variant(@Nullable LivingEntity entity, ItemStack stack, EquipmentSlot slot) {
        return VariantUv.NONE;
    }

    /** A tint multiplied over the model's own colours; leather dye, team colour, opaque white for none. */
    default int tint(@Nullable LivingEntity entity, ItemStack stack, EquipmentSlot slot) {
        return 0xFFFFFFFF;
    }

    /** Textures for the model's {@code extras.textureSlot} meshes; {@link TextureSlots#NONE} => none drawn. */
    default TextureSlots slots(@Nullable LivingEntity entity, ItemStack stack, EquipmentSlot slot) {
        return TextureSlots.NONE;
    }

    /** Enchantment glint ({@link DrawLook.Glint#ENTITY}) over the drawn meshes. */
    default boolean glint(@Nullable LivingEntity entity, ItemStack stack, EquipmentSlot slot) {
        return stack.hasFoil();
    }

    /**
     * Vanilla part ({@link ArmorRig#PARTS}) -> node name. A bound node follows its part: rotation and pivot, as the
     * vanilla cube would. A name the asset lacks is skipped.
     */
    default Map<String, String> bones() {
        return ArmorRig.DEFAULT_BONES;
    }

    /** Model frame -> vanilla model space: {@link #GLTF} or {@link #MODEL}. Constant: read once per appearance. */
    default Matrix4fc space() {
        return GLTF;
    }

    /** Child models drawn at this piece's socket nodes (posed), same light and tint. */
    default void attachments(@Nullable LivingEntity entity, ItemStack stack, EquipmentSlot slot, Attachments out) {
    }

    @FunctionalInterface
    interface Attachments {
        /**
         * @param socket node name in the piece's model; missing => skipped, warned once per model
         * @param pose   writes the child's node state (starts at rest); null = rest
         */
        void attach(GemRenderGltfModel child, String socket, @Nullable ChildPose pose);
    }

    @FunctionalInterface
    interface ChildPose {
        void pose(NodeTable table, float[] state);
    }
}
