package dev.engine_room.flywheel.impl.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.engine_room.flywheel.lib.model.baked.BakedItemModelBufferer.ItemMeshEmitterProvider;
import dev.engine_room.flywheel.lib.model.baked.DualVertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;

// Glint buffers must stay separable while an item model is being buffered into meshes.
@Mixin(ItemRenderer.class)
abstract class ItemRendererMixin {
    @WrapOperation(method = "getSpecialFoilBuffer(Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/renderer/rendertype/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;)Lcom/mojang/blaze3d/vertex/VertexConsumer;", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexMultiConsumer;create(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/VertexConsumer;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private static VertexConsumer flywheel$specialFoilBuffer(VertexConsumer first, VertexConsumer second, Operation<VertexConsumer> original,
                                                             @Local(argsOnly = true) MultiBufferSource provider) {
        if (provider instanceof ItemMeshEmitterProvider) {
            return new DualVertexConsumer(first, second);
        }
        return original.call(first, second);
    }

    @WrapOperation(method = "getFoilBuffer(Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/renderer/rendertype/RenderType;ZZ)Lcom/mojang/blaze3d/vertex/VertexConsumer;", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexMultiConsumer;create(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/VertexConsumer;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private static VertexConsumer flywheel$foilBuffer(VertexConsumer first, VertexConsumer second, Operation<VertexConsumer> original,
                                                      @Local(argsOnly = true) MultiBufferSource provider) {
        if (provider instanceof ItemMeshEmitterProvider) {
            return new DualVertexConsumer(first, second);
        }
        return original.call(first, second);
    }
}
