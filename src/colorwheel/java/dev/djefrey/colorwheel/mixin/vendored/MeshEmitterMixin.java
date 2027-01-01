package dev.djefrey.colorwheel.mixin.vendored;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.djefrey.colorwheel.vendored.ClrwlMeshBlock;
import dev.djefrey.colorwheel.vendored.ClrwlVertexFormats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.engine_room.flywheel.lib.model.baked.MeshEmitter")
public class MeshEmitterMixin
{
    // Both overloads, spelled out for Loom's static remap.
    @Unique
    private static final String PUT_QUAD = "putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;FFFFII)V";
    @Unique
    private static final String PUT_QUAD_AO = "putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;[FFFFF[II)V";

    @Shadow
    private BufferBuilder bufferBuilder;

    @ModifyArg(method = "prepareForGeometry(Z)V",
               at = @At(value = "INVOKE",
                        target = "Lcom/mojang/blaze3d/vertex/BufferBuilder;<init>(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder;Lcom/mojang/blaze3d/vertex/VertexFormat$Mode;Lcom/mojang/blaze3d/vertex/VertexFormat;)V"),
               index = 2)
    private VertexFormat colorwheel$flywheelFormat(VertexFormat format)
    {
        return ClrwlVertexFormats.FLYWHEEL_BLOCK;
    }

    @Inject(method = {PUT_QUAD, PUT_QUAD_AO},
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                     target = "Ldev/engine_room/flywheel/lib/model/baked/MeshEmitter;prepareForGeometry(Lnet/minecraft/client/renderer/block/model/BakedQuad;)V"))
    private void colorwheel$beginBlock(CallbackInfo ci)
    {
        ClrwlMeshBlock.get().begin(bufferBuilder);
    }

    @Inject(method = {PUT_QUAD, PUT_QUAD_AO}, at = @At("RETURN"))
    private void colorwheel$endBlock(CallbackInfo ci)
    {
        ClrwlMeshBlock.get().end(bufferBuilder);
    }
}
