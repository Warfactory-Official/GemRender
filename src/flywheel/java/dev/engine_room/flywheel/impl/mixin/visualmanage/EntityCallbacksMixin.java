package dev.engine_room.flywheel.impl.mixin.visualmanage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.engine_room.flywheel.impl.visualization.VisualizationEventHandler;
import net.minecraft.world.entity.Entity;

// Not @Shadow this$0: Fabric leaves that field unmapped. The leaving entity is still in its level.
@Mixin(targets = "net.minecraft.client.multiplayer.ClientLevel$EntityCallbacks")
abstract class EntityCallbacksMixin {
    @Inject(method = "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void flywheel$onEntityLeave(Entity entity, CallbackInfo ci) {
        VisualizationEventHandler.onEntityLeaveLevel(entity.level(), entity);
    }
}
