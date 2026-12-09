package com.wf.gemrender.mixin.direct;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.direct.ArmorAppearance;
import com.wf.gemrender.direct.ArmorAppearances;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link ArmorAppearances} pieces drawn instead of the whole vanilla piece (layers, trim, glint): vanilla's
 * {@code getBuffer} calls skipped too (render type switch => wearer batch flushed per piece).
 */
@Mixin(HumanoidArmorLayer.class)
public class HumanoidArmorLayerMixin {
    //? if neoforge && >=1.21 {
    @Inject(method = "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void gemrender$piece(PoseStack pose, MultiBufferSource buffers, LivingEntity entity, EquipmentSlot slot,
                                 int light, HumanoidModel<?> model, float limbSwing, float limbSwingAmount,
                                 float partialTick, float ageInTicks, float netHeadYaw, float headPitch,
                                 CallbackInfo ci) {
        piece(pose, entity, slot, light, ci);
    }
    //?} else {
    /*@Inject(method = "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;)V",
            at = @At("HEAD"), cancellable = true)
    private void gemrender$piece(PoseStack pose, MultiBufferSource buffers, LivingEntity entity, EquipmentSlot slot,
                                 int light, HumanoidModel<?> model, CallbackInfo ci) {
        piece(pose, entity, slot, light, ci);
    }
    *///?}

    private void piece(PoseStack pose, LivingEntity entity, EquipmentSlot slot, int light, CallbackInfo ci) {
        ItemStack stack = entity.getItemBySlot(slot);
        ArmorAppearance appearance = ArmorAppearances.get(stack);
        if (appearance == null) {
            return;
        }
        ci.cancel();
        Equipable equipable = Equipable.get(stack);
        if (equipable != null && equipable.getEquipmentSlot() == slot
                && ((RenderLayer<?, ?>) (Object) this).getParentModel() instanceof HumanoidModel<?> parent) {
            ArmorAppearances.draw(entity, parent, stack, slot, appearance, pose, light, OverlayTexture.NO_OVERLAY);
        }
    }
}
