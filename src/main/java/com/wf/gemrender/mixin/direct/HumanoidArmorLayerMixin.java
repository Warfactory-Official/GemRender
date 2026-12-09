package com.wf.gemrender.mixin.direct;

import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import org.spongepowered.asm.mixin.Mixin;
//? if neoforge && >=1.21 <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wf.gemrender.direct.GemRenderArmorModel;
import com.wf.gemrender.direct.NoVertices;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.injection.At;
//?}

/**
 * GemRender armour ignores the layer's buffer; fetching it anyway switches the shared buffer's render type => the
 * wearer's batch flushes per piece (1176 armour stands: +10 ms / frame).
 */
// TODO: 1.20.1 (getArmorFoilBuffer) and Fabric (no Model parameter) still fetch it.
@Mixin(HumanoidArmorLayer.class)
public class HumanoidArmorLayerMixin {
    //? if neoforge && >=1.21 <26.1 {
    @WrapOperation(method = "renderModel(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/model/Model;ILnet/minecraft/resources/ResourceLocation;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer gemrender$skipBuffer(MultiBufferSource buffers, RenderType type,
                                                Operation<VertexConsumer> original,
                                                @Local(argsOnly = true) Model model) {
        return model instanceof GemRenderArmorModel ? NoVertices.INSTANCE : original.call(buffers, type);
    }
    //?}
}
