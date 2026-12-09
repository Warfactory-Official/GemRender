package com.wf.gemrender.mixin.direct;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wf.gemrender.direct.EntityCapture;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
//? if forge {
/*import org.spongepowered.asm.mixin.injection.Redirect;
*///?} else {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
//?}

/**
 * {@link com.wf.gemrender.direct.EntityAppearances} bodies. Priority 500: applied first => innermost wrap of
 * {@code renderToBuffer}, so other mods' wraps (arm poses around the body draw) run around the GemRender pose.
 */
// Forge 1.20.1 ships no MixinExtras: @Redirect there.
@Mixin(value = LivingEntityRenderer.class, priority = 500)
abstract class LivingEntityRendererMixin<T extends LivingEntity, M extends EntityModel<T>> {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String GET_RENDER_TYPE = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getRenderType(Lnet/minecraft/world/entity/LivingEntity;ZZZ)Lnet/minecraft/client/renderer/RenderType;";
    private static final String GET_BUFFER = "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;";

    @Shadow
    protected M model;

    //? if forge {
    /*@Shadow
    protected abstract RenderType getRenderType(T entity, boolean body, boolean translucent, boolean glowing);

    @Redirect(method = RENDER, at = @At(value = "INVOKE", target = GET_RENDER_TYPE))
    private RenderType gemrender$look(LivingEntityRenderer<T, M> self, T entity, boolean body, boolean translucent,
                                      boolean glowing) {
        RenderType type = getRenderType(entity, body, translucent, glowing);
        if (type != null) {
            EntityCapture.begin(entity, model, self.getTextureLocation(entity), body, translucent, glowing);
        }
        return type;
    }

    @Redirect(method = RENDER, at = @At(value = "INVOKE", target = GET_BUFFER))
    private VertexConsumer gemrender$buffer(MultiBufferSource buffers, RenderType type) {
        return EntityCapture.active() ? EntityCapture.buffer(buffers, type) : buffers.getBuffer(type);
    }

    @Redirect(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"))
    private void gemrender$body(EntityModel<?> drawn, PoseStack pose, VertexConsumer consumer, int light,
                                int overlay, float red, float green, float blue, float alpha) {
        if (!EntityCapture.active()) {
            drawn.renderToBuffer(pose, consumer, light, overlay, red, green, blue, alpha);
        } else if (!EntityCapture.draw(drawn, pose, light, overlay, argb(red, green, blue, alpha))) {
            drawn.renderToBuffer(pose, EntityCapture.fallback(), light, overlay, red, green, blue, alpha);
        }
    }
    *///?} else {
    @WrapOperation(method = RENDER, at = @At(value = "INVOKE", target = GET_RENDER_TYPE))
    private RenderType gemrender$look(LivingEntityRenderer<T, M> self, T entity, boolean body, boolean translucent,
                                      boolean glowing, Operation<RenderType> original) {
        RenderType type = original.call(self, entity, body, translucent, glowing);
        if (type != null) {
            EntityCapture.begin(entity, model, self.getTextureLocation(entity), body, translucent, glowing);
        }
        return type;
    }

    @WrapOperation(method = RENDER, at = @At(value = "INVOKE", target = GET_BUFFER))
    private VertexConsumer gemrender$buffer(MultiBufferSource buffers, RenderType type,
                                            Operation<VertexConsumer> original) {
        return EntityCapture.active() ? EntityCapture.buffer(buffers, type) : original.call(buffers, type);
    }
    //?}

    //? if !forge && >=1.21 {
    @WrapOperation(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void gemrender$body(EntityModel<?> drawn, PoseStack pose, VertexConsumer consumer, int light,
                                int overlay, int color, Operation<Void> original) {
        if (!EntityCapture.active()) {
            original.call(drawn, pose, consumer, light, overlay, color);
        } else if (!EntityCapture.draw(drawn, pose, light, overlay, color)) {
            original.call(drawn, pose, EntityCapture.fallback(), light, overlay, color);
        }
    }
    //?} else if !forge {
    /*@WrapOperation(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"))
    private void gemrender$body(EntityModel<?> drawn, PoseStack pose, VertexConsumer consumer, int light,
                                int overlay, float red, float green, float blue, float alpha,
                                Operation<Void> original) {
        if (!EntityCapture.active()) {
            original.call(drawn, pose, consumer, light, overlay, red, green, blue, alpha);
        } else if (!EntityCapture.draw(drawn, pose, light, overlay, argb(red, green, blue, alpha))) {
            original.call(drawn, pose, EntityCapture.fallback(), light, overlay, red, green, blue, alpha);
        }
    }
    *///?}

    //? if <1.21 {
    /*private static int argb(float red, float green, float blue, float alpha) {
        return (int) (alpha * 255.0f) << 24 | (int) (red * 255.0f) << 16 | (int) (green * 255.0f) << 8
                | (int) (blue * 255.0f);
    }
    *///?}
}
