package dev.engine_room.flywheel.impl.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.engine_room.flywheel.lib.model.baked.DualVertexConsumer;
import dev.engine_room.flywheel.lib.model.baked.ItemMeshEmitter;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SpriteCoordinateExpander;

@Mixin(Model.class)
abstract class ModelMixin {
    @Shadow
    public abstract ModelPart root();

    @Inject(method = "renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", at = @At("HEAD"), cancellable = true)
    private void flywheel$emitMeshes(PoseStack poseStack, VertexConsumer vertices, int light, int overlay, int color, CallbackInfo ci) {
        if (vertices instanceof ItemMeshEmitter emitter) {
            emitter.emit(root(), poseStack, null, null, light, overlay, color);
            ci.cancel();
        } else if (vertices instanceof SpriteCoordinateExpander expander) {
            if (expander.delegate instanceof ItemMeshEmitter emitter) {
                emitter.emit(root(), poseStack, expander.sprite, null, light, overlay, color);
                ci.cancel();
            }
        } else if (vertices instanceof DualVertexConsumer dual) {
            dual.emit(root(), poseStack, null, light, overlay, color);
            ci.cancel();
        }
    }
}
