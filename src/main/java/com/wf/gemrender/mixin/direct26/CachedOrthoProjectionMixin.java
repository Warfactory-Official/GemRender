package com.wf.gemrender.mixin.direct26;

//? if <26.1 {
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.wf.gemrender.direct.DirectVanilla;
import net.minecraft.client.renderer.CachedOrthoProjectionMatrixBuffer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The matrix is only built when the size changes, and is then written to the one slice. */
@Mixin(CachedOrthoProjectionMatrixBuffer.class)
public class CachedOrthoProjectionMixin {
    @Shadow
    @Final
    private GpuBufferSlice bufferSlice;

    @Inject(method = "createProjectionMatrix(FF)Lorg/joml/Matrix4f;", at = @At("RETURN"))
    private void gemrender$recordProjection(float width, float height, CallbackInfoReturnable<Matrix4f> cir) {
        DirectVanilla.recordProjection(bufferSlice, cir.getReturnValue());
    }
}
//?}
