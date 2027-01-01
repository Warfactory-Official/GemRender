package dev.engine_room.flywheel.impl.mixin;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;

import dev.engine_room.flywheel.lib.model.baked.PartialModelEventHandler;
import net.minecraft.client.renderer.block.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.SpriteGetter;
import net.minecraft.util.thread.ParallelMapTransform;

@Mixin(ModelBakery.class)
abstract class ModelBakeryMixin {
    @ModifyReturnValue(method = "bakeModels(Lnet/minecraft/client/resources/model/SpriteGetter;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;", at = @At("RETURN"))
    private CompletableFuture<ModelBakery.BakingResult> flywheel$bakePartialModels(CompletableFuture<ModelBakery.BakingResult> original,
                                                                                  @Local(argsOnly = true) Executor executor,
                                                                                  @Local ModelBakery.ModelBakerImpl baker) {
        return ParallelMapTransform.schedule(PartialModelEventHandler.getRegisterAdditional(), (id, model) -> {
            SimpleModelWrapper baked = (SimpleModelWrapper) SimpleModelWrapper.bake(baker, id, BlockModelRotation.IDENTITY);
            PartialModelEventHandler.onBakingCompleted(model, baked);
            return baked;
        }, executor).thenAccept(PartialModelEventHandler::onBakingCompleted).thenCompose(v -> original);
    }
}
