package dev.engine_room.flywheel.impl.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

// Culling lives on the renderer since 1.21.2 and both methods are protected.
@Mixin(EntityRenderer.class)
public interface EntityRendererAccessor<T extends Entity> {
    @Invoker("getBoundingBoxForCulling")
    AABB flywheel$getBoundingBoxForCulling(T entity);

    @Invoker("affectedByCulling")
    boolean flywheel$affectedByCulling(T entity);
}
