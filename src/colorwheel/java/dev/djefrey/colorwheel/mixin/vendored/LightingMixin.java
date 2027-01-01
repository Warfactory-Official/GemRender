package dev.djefrey.colorwheel.mixin.vendored;

import com.mojang.blaze3d.platform.Lighting;
import dev.djefrey.colorwheel.engine.uniform.ClrwlLevelUniforms;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// The level's light directions, as upstream Flywheel keeps them. The vendored engine keeps the last set up, which in
// the shadow pass, before the level's own setup, can be a GUI's.
@Mixin(Lighting.class)
public class LightingMixin
{
    @Inject(method = "updateBuffer(Lcom/mojang/blaze3d/platform/Lighting$Entry;Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V", at = @At("TAIL"))
    private void colorwheel$updateLights(Lighting.Entry entry, Vector3f light0, Vector3f light1, CallbackInfo ci)
    {
        if (entry == Lighting.Entry.LEVEL)
        {
            ClrwlLevelUniforms.levelLights(light0, light1);
        }
    }
}
