package com.wf.gemrender.mixin.direct26;

//? if <26.1 {
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.wf.gemrender.direct.DirectVanilla;
import net.minecraft.client.renderer.CachedPerspectiveProjectionMatrixBuffer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The matrix is only built when the size changes, and is then written to the one slice. */
@Mixin(CachedPerspectiveProjectionMatrixBuffer.class)
public class CachedPerspectiveProjectionMixin {
    @Shadow
    @Final
    private GpuBufferSlice bufferSlice;

    @Inject(method = "createProjectionMatrix(IIF)Lorg/joml/Matrix4f;", at = @At("RETURN"))
    private void gemrender$recordProjection(int width, int height, float fov, CallbackInfoReturnable<Matrix4f> cir) {
        DirectVanilla.recordProjection(bufferSlice, cir.getReturnValue());
    }
}
//?}
