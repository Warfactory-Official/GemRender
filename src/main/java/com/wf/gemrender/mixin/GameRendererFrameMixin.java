package com.wf.gemrender.mixin;

import com.wf.gemrender.render.FrameBoundary;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererFrameMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void gemrender$frameBoundary(CallbackInfo ci) {
        FrameBoundary.run();
    }
}
