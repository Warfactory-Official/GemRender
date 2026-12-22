package com.wf.gemrender.mixin;

import com.wf.gemrender.render.GlState;
//? if water {
import com.wf.gemrender.water.WaterSplit;
//?}
import dev.engine_room.flywheel.api.instance.InstanceType;
import dev.engine_room.flywheel.backend.compile.PipelineCompiler;
import dev.engine_room.flywheel.backend.engine.LightStorage;
import dev.engine_room.flywheel.backend.engine.embed.EnvironmentStorage;
import dev.engine_room.flywheel.backend.engine.indirect.IndirectCullingGroup;
import dev.engine_room.flywheel.backend.engine.indirect.IndirectDrawManager;
import dev.engine_room.flywheel.backend.engine.indirect.OitFramebuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(value = IndirectDrawManager.class, remap = false)
abstract class IndirectDrawManagerMixin {
    @Shadow
    @Final
    private Map<InstanceType<?>, IndirectCullingGroup<?>> cullingGroups;

    @Shadow
    @Final
    private OitFramebuffer oitFramebuffer;

    @Unique
    private void gemrender$submitEvaluate() {
        for (IndirectCullingGroup<?> group : cullingGroups.values()) {
            //? if >=26.1 {
            /*group.submitOrderIndependent(PipelineCompiler.OitMode.EVALUATE);
            *///?} else {
            group.submitTransparent(PipelineCompiler.OitMode.EVALUATE);
            //?}
        }
    }

    @Unique
    private int gemrender$parameterBuffer;

    @Inject(method = "renderCrumbling", at = @At("HEAD"))
    private void gemrender$unbindParameterBuffer(CallbackInfo ci) {
        gemrender$parameterBuffer = GlState.unbindParameterBuffer();
    }

    @Inject(method = "renderCrumbling", at = @At("RETURN"))
    private void gemrender$restoreParameterBuffer(CallbackInfo ci) {
        GlState.restoreParameterBuffer(gemrender$parameterBuffer);
    }

    //? if water {
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/engine_room/flywheel/backend/engine/indirect/OitFramebuffer;composite()V"))
    private void gemrender$beforeComposite(LightStorage lightStorage, EnvironmentStorage environmentStorage,
                                           CallbackInfo ci) {
        WaterSplit.getInstance()
                .beforeOitComposite(oitFramebuffer, this::gemrender$submitEvaluate);
    }
    //?}
}
