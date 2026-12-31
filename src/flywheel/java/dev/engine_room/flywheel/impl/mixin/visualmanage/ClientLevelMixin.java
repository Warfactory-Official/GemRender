package dev.engine_room.flywheel.impl.mixin.visualmanage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.impl.visualization.VisualizationEventHandler;
import dev.engine_room.flywheel.lib.visualization.VisualizationHelper;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    // Keeps a skipped block entity out of the set vanilla renders globally.
    @Inject(method = "onBlockEntityAdded(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", at = @At(value = "INVOKE", target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"), cancellable = true)
    private void flywheel$skipGlobalBlockEntity(BlockEntity blockEntity, CallbackInfo ci) {
        if (VisualizationManager.supportsVisualization(blockEntity.getLevel()) && VisualizationHelper.skipVanillaRender(blockEntity)) {
            ci.cancel();
        }
    }

    @Inject(method = "addEntity(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void flywheel$onEntityJoin(Entity entity, CallbackInfo ci) {
        VisualizationEventHandler.onEntityJoinLevel((ClientLevel) (Object) this, entity);
    }
}
