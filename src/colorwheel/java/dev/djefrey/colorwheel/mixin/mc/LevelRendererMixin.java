package dev.djefrey.colorwheel.mixin.mc;

import dev.djefrey.colorwheel.Colorwheel;
import net.irisshaders.iris.NeoLambdas;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.sugar.Local;
import net.irisshaders.iris.MojLambdas;
import net.minecraft.client.renderer.state.level.LevelRenderState;
*///?} else {
import net.minecraft.client.Minecraft;
//?}

// After Iris
@Mixin(value = LevelRenderer.class, priority = 2000)
public class LevelRendererMixin
{
    @Shadow
    @Nullable
    private ClientLevel level;

    //? if >=26.1 {
    /*@Inject(method = { MojLambdas.RENDER_MAIN_PASS, NeoLambdas.NEO_RENDER_MAIN_PASS },
            require = 1,
            at = @At(value = "INVOKE",
                     target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;renderTranslucentParticles()V"))
    public void colorwheel$injectRenderTranslucents(CallbackInfo ci, @Local(ordinal = 0, argsOnly = true) LevelRenderState levelRenderState)
    {
    *///?} else {
    // The main pass lambda, unmapped on Fabric (Iris has no MojLambdas here). Its "string" section follows the
    // translucent terrain.
    @Inject(method = { "method_62214", NeoLambdas.NEO_RENDER_MAIN_PASS },
            require = 1,
            at = @At(value = "CONSTANT", args = "stringValue=string"))
    public void colorwheel$injectRenderTranslucents(CallbackInfo ci)
    {
    //?}
        if (Colorwheel.getSafeFlw().isColorwheelCurrentBackend())
        {
            var modelViewMatrix = CapturedRenderingState.INSTANCE.getGbufferModelView();
            var projection = CapturedRenderingState.INSTANCE.getGbufferProjection();
            var deltaTick = CapturedRenderingState.INSTANCE.getTickDelta();

            //? if >=26.1 {
            /*Colorwheel.getSafeFlw().submitTranslucentRenderContext(level, levelRenderState.cameraRenderState, levelRenderState, modelViewMatrix, projection, deltaTick);
            *///?} else {
            Colorwheel.getSafeFlw().submitTranslucentRenderContext(level, Minecraft.getInstance().gameRenderer.getMainCamera(), modelViewMatrix, projection, deltaTick);
            //?}
        }
    }
}
