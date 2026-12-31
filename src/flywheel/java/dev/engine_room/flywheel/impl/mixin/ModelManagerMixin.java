package dev.engine_room.flywheel.impl.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.sugar.Local;

import dev.engine_room.flywheel.lib.model.baked.PartialModelEventHandler;
import net.minecraft.client.resources.model.ModelDiscovery;
import net.minecraft.client.resources.model.ModelManager;

@Mixin(ModelManager.class)
abstract class ModelManagerMixin {
    // NeoForge moves the body into an overload with one more argument, and a bare name takes only the first overload.
    @Inject(method = "discoverModelDependencies*", at = @At(value = "NEW", target = "(Lnet/minecraft/client/resources/model/ResolvedModel;Ljava/util/Map;)Lnet/minecraft/client/resources/model/ModelManager$ResolvedModels;"))
    private static void flywheel$discoverPartialModels(CallbackInfoReturnable<?> cir, @Local ModelDiscovery discovery) {
        PartialModelEventHandler.getRegisterAdditional().keySet().forEach(discovery::getOrCreateModel);
    }
}
