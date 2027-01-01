package com.wf.gemrender.direct;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
//? if >=1.21.11 {
/*import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.equipment.Equippable;
import org.jetbrains.annotations.ApiStatus;
*///?}

/**
 * Armour drawn by GemRender instead of vanilla's armour model, per item.
 *
 * <p>A registered piece replaces the whole vanilla armour draw for its slot: material layers, trim and glint (drawn by
 * GemRender: {@link ArmorAppearance#TRIM_SLOT}, {@link ArmorAppearance#glint}). The piece is drawn once per slot it is
 * equipped in, posed from the wearer's humanoid parts (rotation and pivot) and then {@link #rig()}.
 */
public final class ArmorAppearances {
    private static final Map<Item, ArmorAppearance> BY_ITEM = new ConcurrentHashMap<>();
    /** Render thread. */
    private static final Map<ArmorAppearance, WornModel> WORN = new IdentityHashMap<>();

    @Nullable
    private static volatile ArmorRig rig;

    private ArmorAppearances() {
    }

    /** Client setup. A later registration for the same item replaces the earlier one. */
    public static void register(ItemLike item, ArmorAppearance appearance) {
        BY_ITEM.put(item.asItem(), appearance);
    }

    @Nullable
    public static ArmorAppearance get(ItemStack stack) {
        return stack.isEmpty() ? null : BY_ITEM.get(stack.getItem());
    }

    /** Installs the wearer body rig; before armour models load (import-time patch). */
    public static void setRig(@Nullable ArmorRig body) {
        rig = body;
    }

    @Nullable
    public static ArmorRig rig() {
        return rig;
    }

    /**
     * Draws {@code stack} as {@code appearance} on {@code parent}'s posed parts, for a custom layer (a backpack, a
     * lamp); the armour layer calls it for registered items. {@code pose} = the layer's stack (vanilla model space).
     * Render thread.
     *
     * @return the posed piece, valid until {@code appearance}'s next draw; null => nothing drawn
     */
    @Nullable
    public static WornPose draw(@Nullable LivingEntity wearer, HumanoidModel<?> parent, ItemStack stack,
                                EquipmentSlot slot, ArmorAppearance appearance, PoseStack pose, int light,
                                int overlay) {
        return worn(appearance).draw(wearer, parent, stack, slot, pose, light, overlay);
    }

    private static WornModel worn(ArmorAppearance appearance) {
        WornModel worn = WORN.get(appearance);
        if (worn == null) {
            worn = new WornModel(appearance);
            WORN.put(appearance, worn);
        }
        return worn;
    }

    //? if >=1.21.11 {
    /*@Nullable
    private static HumanoidModel<HumanoidRenderState> parts;

    /^*
     * Equipment layer draw of a registered piece, slot from the stack. The wearer's parts are {@code model}'s
     * (zombie arms, armour stand poses), posed here because vanilla only poses it when the frame is flushed.
     ^/
    @SuppressWarnings("unchecked")
    @ApiStatus.Internal
    public static void submit26(ArmorAppearance appearance, ItemStack stack, PoseStack pose, Model<?> model,
                                Object state, int light, int overlay) {
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null) {
            return;
        }
        HumanoidModel<?> wearer;
        if (model instanceof HumanoidModel<?> humanoid) {
            ((Model<Object>) model).setupAnim(state);
            wearer = humanoid;
        } else {
            if (parts == null) {
                parts = new HumanoidModel<>(Minecraft.getInstance()
                        .getEntityModels()
                        .bakeLayer(ModelLayers.PLAYER_ARMOR.chest()));
            }
            if (state instanceof HumanoidRenderState humanoid) {
                parts.setupAnim(humanoid);
            }
            wearer = parts;
        }
        draw(null, wearer, stack, equippable.slot(), appearance, pose, light, overlay);
    }
    *///?}
}
