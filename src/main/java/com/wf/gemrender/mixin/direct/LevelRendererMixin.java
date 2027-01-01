package com.wf.gemrender.mixin.direct;

import com.wf.gemrender.direct.DirectRenderer;
//? if <26.1 {
import com.wf.gemrender.render.LateOit;
//?}
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void gemrender$beginLevel(CallbackInfo ci) {
        DirectRenderer.beginLevel();
    }

    //? if <26.1 {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
            args = "ldc=destroyProgress"))
    private void gemrender$lateOit(CallbackInfo ci) {
        LateOit.draw();
    }

    // After every other injector there: Iris's deferred passes have run.
    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
            args = "ldc=translucent", shift = At.Shift.AFTER))
    private void gemrender$beforeTranslucent(CallbackInfo ci) {
        DirectRenderer.beforeTranslucent();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
            args = "ldc=string"))
    private void gemrender$afterTranslucent(CallbackInfo ci) {
        DirectRenderer.afterTranslucent();
    }

    // Not AFTER_WEATHER: under Fabulous the targets are composited after it; on 1.20.1 the view is on the model-view
    // stack there, and poses already carry it.
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderDebug(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/Camera;)V"))
    private void gemrender$late(CallbackInfo ci) {
        DirectRenderer.flushLate();
    }
    //?}

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void gemrender$endLevel(CallbackInfo ci) {
        DirectRenderer.endLevel();
    }
}
