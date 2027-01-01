package com.wf.gemrender.mixin;

//? if >=1.21.11 {
/*import com.mojang.blaze3d.pipeline.RenderTarget;
import com.wf.gemrender.render.LevelStage;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Sodium picks its terrain target per pass; the water split's prepass swaps in its own. Empty below 1.21.11. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass", remap = false)
abstract class SodiumTerrainPassMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "getTarget", at = @At("HEAD"), cancellable = true)
    private void gemrender$captureTerrain(CallbackInfoReturnable<RenderTarget> cir) {
        if (LevelStage.terrainCapture != null) {
            cir.setReturnValue(LevelStage.terrainCapture);
        }
    }
    *///?}
}
