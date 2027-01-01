package com.wf.gemrender.mixin.direct26;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.wf.gemrender.direct.DirectVanilla;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? if >=26.1 {
/*import net.minecraft.client.renderer.ProjectionMatrixBuffer;

@Mixin(ProjectionMatrixBuffer.class)
public class ProjectionMatrixBufferMixin {
    @Inject(method = "writeBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;",
            at = @At("RETURN"))
    private void gemrender$recordProjection(Matrix4f projectionMatrix,
                                            CallbackInfoReturnable<GpuBufferSlice> cir) {
        DirectVanilla.recordProjection(cir.getReturnValue(), projectionMatrix);
    }
}
*///?} else {
import net.minecraft.client.renderer.PerspectiveProjectionMatrixBuffer;

/** The level's projection. The hand's and the GUI's are cached, see the two {@code Cached*} mixins. */
@Mixin(PerspectiveProjectionMatrixBuffer.class)
public class ProjectionMatrixBufferMixin {
    @Inject(method = "getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;",
            at = @At("RETURN"))
    private void gemrender$recordProjection(Matrix4f projectionMatrix,
                                            CallbackInfoReturnable<GpuBufferSlice> cir) {
        DirectVanilla.recordProjection(cir.getReturnValue(), projectionMatrix);
    }
}
//?}
