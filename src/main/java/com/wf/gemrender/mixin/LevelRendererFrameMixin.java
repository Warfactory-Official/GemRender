package com.wf.gemrender.mixin;

//? if >=1.21.11 && <26.1 {
/*import com.mojang.blaze3d.pipeline.RenderTarget;
import com.wf.gemrender.render.LateOit;
import com.wf.gemrender.render.LevelStage;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}
//? if water && >=1.21.11 && <26.1 {
/*import com.wf.gemrender.water.WaterSplit;
*///?}
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Level hooks 1.21.11 has no event or call site for; empty on every other version. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererFrameMixin {
    //? if >=1.21.11 && <26.1 {
    /*// Flywheel draws crumbling at this HEAD too, at priority 1001, so the held chain composites first.
    @Inject(method = "renderBlockDestroyAnimation", at = @At("HEAD"))
    private void gemrender$lateOit(CallbackInfo ci) {
        LateOit.draw();
    }

    @Inject(method = "prepareChunkRenders", at = @At("RETURN"))
    private void gemrender$keepChunks(CallbackInfoReturnable<ChunkSectionsToRender> cir) {
        LevelStage.prepared = cir.getReturnValue();
    }

    // The held chunk draws point into the buffers of the level being left.
    @Inject(method = "setLevel", at = @At("HEAD"))
    private void gemrender$forgetChunks(CallbackInfo ci) {
        LevelStage.prepared = null;
        //? if water {
        WaterSplit.getInstance()
                .forgetLevel();
        //?}
    }

    @Inject(method = "getCloudsTarget", at = @At("HEAD"), cancellable = true)
    private void gemrender$captureClouds(CallbackInfoReturnable<RenderTarget> cir) {
        if (LevelStage.cloudCapture != null) {
            cir.setReturnValue(LevelStage.cloudCapture);
        }
    }
    *///?}

    //? if fabric && water && >=1.21.11 && <26.1 {
    /*// Fabric has no event after the cloud and weather passes, which the split's cloud half waits for.
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V"))
    private void gemrender$afterFrameGraph(CallbackInfo ci) {
        WaterSplit.getInstance()
                .onAfterWeather();
    }
    *///?}
}
