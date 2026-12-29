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
    //?}

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void gemrender$endLevel(CallbackInfo ci) {
        DirectRenderer.endLevel();
    }
}
