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
//? if direct && >=1.21.11 && <26.1 {
/*import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.render.Vanilla;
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

    //? if direct && >=1.21.11 && <26.1 {
    /*// Blended direct level draws split around translucent terrain, as mixin.direct.LevelRendererMixin does below 1.21.11.
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void gemrender$beginLevel(CallbackInfo ci) {
        DirectRenderer.beginLevel();
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void gemrender$endLevel(CallbackInfo ci) {
        DirectRenderer.endLevel();
    }

    // The main pass lambda by Mojang and intermediary name. After Iris's deferred passes, which run before this push.
    @Inject(method = {"lambda$addMainPass$1", "method_62214"}, at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V",
            args = "ldc=translucent", shift = At.Shift.AFTER))
    private void gemrender$beforeTranslucent(CallbackInfo ci) {
        Vanilla.intoMainTarget(DirectRenderer::beforeTranslucent);
    }

    @Inject(method = {"lambda$addMainPass$1", "method_62214"}, at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
            args = "ldc=string"))
    private void gemrender$afterTranslucent(CallbackInfo ci) {
        DirectRenderer.afterTranslucent();
    }
    *///?}

    //? if >=1.21.11 && <26.1 {
    /*// Clouds, weather and Fabulous's composite are drawn, the view still on the model-view stack. Iris's translucent
    // hand and final passes follow, before the pop.
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V"))
    private void gemrender$afterFrameGraph(CallbackInfo ci) {
        //? if fabric && water {
        /^// Fabric has no event after the cloud and weather passes, which the split's cloud half waits for.
        WaterSplit.getInstance()
                .onAfterWeather();
        ^///?}
        //? if direct {
        Vanilla.intoMainTarget(DirectRenderer::flushLate);
        //?}
    }
    *///?}
}
