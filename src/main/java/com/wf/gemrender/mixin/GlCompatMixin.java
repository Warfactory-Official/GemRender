package com.wf.gemrender.mixin;

import com.wf.gemrender.render.GlState;
import dev.engine_room.flywheel.backend.gl.GlCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GlCompat.class, remap = false)
abstract class GlCompatMixin {
    @Unique
    private static int gemrender$parameterBuffer;

    @Inject(method = "safeMultiDrawElementsIndirect", at = @At("HEAD"))
    private static void gemrender$unbindParameterBuffer(CallbackInfo ci) {
        gemrender$parameterBuffer = GlState.unbindParameterBuffer();
    }

    @Inject(method = "safeMultiDrawElementsIndirect", at = @At("RETURN"))
    private static void gemrender$restoreParameterBuffer(CallbackInfo ci) {
        GlState.restoreParameterBuffer(gemrender$parameterBuffer);
    }
}
