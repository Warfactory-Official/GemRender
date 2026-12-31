package dev.djefrey.colorwheel.mixin.vendored;

import dev.djefrey.colorwheel.engine.uniform.ClrwlFogUniforms;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

// The vendored engine's FogUniforms drops the sky and cloud ends, so this hooks vanilla where it does.
@Mixin(FogRenderer.class)
public class FogRendererMixin
{
    @Inject(method = "updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V", at = @At("TAIL"))
    private void colorwheel$updateFog(ByteBuffer buffer, int position, Vector4f color, float environmentalStart, float environmentalEnd,
                                      float renderDistanceStart, float renderDistanceEnd, float skyEnd, float cloudEnd, CallbackInfo ci)
    {
        ClrwlFogUniforms.update(color, environmentalStart, environmentalEnd, renderDistanceStart, renderDistanceEnd, skyEnd, cloudEnd);
    }
}
