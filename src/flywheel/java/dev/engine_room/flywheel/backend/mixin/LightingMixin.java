package dev.engine_room.flywheel.backend.mixin;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.platform.Lighting;

import dev.engine_room.flywheel.backend.engine.uniform.LevelUniforms;

@Mixin(Lighting.class)
abstract class LightingMixin {
    @Inject(method = "updateBuffer(Lcom/mojang/blaze3d/platform/Lighting$Entry;Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V", at = @At("TAIL"))
    private void flywheel$onUpdateLights(Lighting.Entry entry, Vector3f light0, Vector3f light1, CallbackInfo ci) {
        LevelUniforms.update(entry, light0, light1);
    }

    @Inject(method = "setupFor(Lcom/mojang/blaze3d/platform/Lighting$Entry;)V", at = @At("TAIL"))
    private void flywheel$onSetupLights(Lighting.Entry entry, CallbackInfo ci) {
        LevelUniforms.set(entry);
    }
}
