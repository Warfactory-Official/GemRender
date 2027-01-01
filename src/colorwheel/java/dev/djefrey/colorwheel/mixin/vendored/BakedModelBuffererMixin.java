package dev.djefrey.colorwheel.mixin.vendored;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.djefrey.colorwheel.vendored.ClrwlMeshBlock;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(targets = "dev.engine_room.flywheel.lib.model.baked.BakedModelBufferer")
public class BakedModelBuffererMixin
{
    @Inject(method = "bufferBlocks", at = @At("HEAD"))
    private static void colorwheel$beginTerrain(CallbackInfo ci)
    {
        ClrwlMeshBlock.get().terrain(true);
    }

    @Inject(method = "bufferBlocks", at = @At("RETURN"))
    private static void colorwheel$endTerrain(CallbackInfo ci)
    {
        ClrwlMeshBlock.get().terrain(false);
    }

    // Overloads are spelled out: Loom's static remap would pick one of them for a bare name.
    @WrapOperation(method = {
            "bufferModel(Lnet/minecraft/client/renderer/block/model/SimpleModelWrapper;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lcom/mojang/blaze3d/vertex/PoseStack;Ldev/engine_room/flywheel/lib/model/baked/BakedModelBufferer$ResultConsumer;)V",
            "bufferModel(Lnet/minecraft/client/renderer/block/model/BlockStateModel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lcom/mojang/blaze3d/vertex/PoseStack;Ldev/engine_room/flywheel/lib/model/baked/BakedModelBufferer$ResultConsumer;)V",
            "bufferBlocks"},
                   at = @At(value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;tesselateBlock(Lnet/minecraft/world/level/BlockAndTintGetter;Ljava/util/List;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZI)V"))
    private static void colorwheel$tesselateBlock(ModelBlockRenderer renderer, BlockAndTintGetter level, List<BlockModelPart> parts,
                                                  BlockState state, BlockPos pos, PoseStack poseStack, VertexConsumer consumer,
                                                  boolean checkSides, int overlay, Operation<Void> original)
    {
        var meshBlock = ClrwlMeshBlock.get();
        meshBlock.beginBlock(state, pos);
        original.call(renderer, level, parts, state, pos, poseStack, consumer, checkSides, overlay);
        meshBlock.endBlock();
    }

    // Fluids are written straight into the emitter's buffer, behind the transforming wrapper.
    @ModifyArg(method = "bufferBlocks",
               at = @At(value = "INVOKE",
                        target = "Ldev/engine_room/flywheel/lib/model/baked/TransformingVertexConsumer;prepare(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/PoseStack;)V"),
               index = 0)
    private static VertexConsumer colorwheel$captureFluidBuffer(VertexConsumer consumer)
    {
        ClrwlMeshBlock.get().fluidBuffer(consumer instanceof BufferBuilder buffer ? buffer : null);
        return consumer;
    }

    @WrapOperation(method = "bufferBlocks",
                   at = @At(value = "INVOKE",
                            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderLiquid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private static void colorwheel$renderLiquid(BlockRenderDispatcher dispatcher, BlockPos pos, BlockAndTintGetter level,
                                                VertexConsumer consumer, BlockState state, FluidState fluid,
                                                Operation<Void> original)
    {
        var meshBlock = ClrwlMeshBlock.get();
        var buffer = meshBlock.fluidBuffer();
        meshBlock.beginFluid(state, fluid.createLegacyBlock(), pos);
        meshBlock.begin(buffer);
        original.call(dispatcher, pos, level, consumer, state, fluid);
        meshBlock.end(buffer);
        meshBlock.endBlock();
        meshBlock.fluidBuffer(null);
    }
}
