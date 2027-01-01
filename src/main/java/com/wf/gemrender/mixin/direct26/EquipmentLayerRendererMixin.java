package com.wf.gemrender.mixin.direct26;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.direct.ArmorAppearance;
import com.wf.gemrender.direct.ArmorAppearances;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link ArmorAppearances} pieces drawn instead of the whole vanilla equipment draw (layers, trim, glint). */
@Mixin(EquipmentLayerRenderer.class)
public class EquipmentLayerRendererMixin {
    @Inject(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;"
            + "Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;"
            + "Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/SubmitNodeCollector;I"
            + "Lnet/minecraft/resources/ResourceLocation;II)V",
            at = @At("HEAD"), cancellable = true)
    private void gemrender$submitDirectArmour(EquipmentClientInfo.LayerType layerType,
                                              ResourceKey<EquipmentAsset> equipmentAssetId, Model<?> model, Object state, ItemStack itemStack,
                                              PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords,
                                              ResourceLocation playerTextureOverride, int outlineColor, int order, CallbackInfo ci) {
        // The wings layer passes every chest piece again, offset back; the armour layer already drew it.
        if (layerType == EquipmentClientInfo.LayerType.WINGS) {
            return;
        }
        ArmorAppearance appearance = ArmorAppearances.get(itemStack);
        if (appearance != null) {
            ci.cancel();
            ArmorAppearances.submit26(appearance, itemStack, poseStack, model, state, lightCoords,
                    OverlayTexture.NO_OVERLAY);
        }
    }
}
