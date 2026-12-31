package com.wf.gemrender.mixin;

import com.wf.gemrender.render.GlState;
//? if <26.1 {
import com.wf.gemrender.render.LateOit;
//?}
//? if water {
import com.wf.gemrender.water.WaterSplit;
//?}
import dev.engine_room.flywheel.api.instance.InstanceType;
import dev.engine_room.flywheel.backend.compile.PipelineCompiler;
import dev.engine_room.flywheel.backend.engine.LightStorage;
//? if <26.1 {
import dev.engine_room.flywheel.backend.engine.MaterialRenderState;
import dev.engine_room.flywheel.backend.engine.TextureBinder;
//?}
import dev.engine_room.flywheel.backend.engine.embed.EnvironmentStorage;
import dev.engine_room.flywheel.backend.engine.indirect.IndirectCullingGroup;
import dev.engine_room.flywheel.backend.engine.indirect.IndirectDrawManager;
//? if <26.1 {
import dev.engine_room.flywheel.backend.engine.indirect.LightBuffers;
import dev.engine_room.flywheel.backend.engine.indirect.MatrixBuffer;
//?}
import dev.engine_room.flywheel.backend.engine.indirect.OitFramebuffer;
//? if <26.1 {
import dev.engine_room.flywheel.backend.engine.uniform.Uniforms;
import dev.engine_room.flywheel.backend.gl.array.GlVertexArray;
//?}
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

    //? if <26.1 {
    @Shadow
    @Final
    private GlVertexArray vertexArray;

    @Shadow
    @Final
    private LightBuffers lightBuffers;

    @Shadow
    @Final
    private MatrixBuffer matrixBuffer;
    //?}

    @Unique
    private void gemrender$submit(PipelineCompiler.OitMode mode) {
        for (IndirectCullingGroup<?> group : cullingGroups.values()) {
            //? if >=26.1 {
            /*group.submitOrderIndependent(mode);
            *///?} else {
            group.submitTransparent(mode);
            //?}
        }
    }

    //? if <26.1 {
    @Inject(method = "render", cancellable = true, at = @At(value = "INVOKE",
            target = "Ldev/engine_room/flywheel/backend/engine/indirect/OitFramebuffer;prepare()V"))
    private void gemrender$holdOit(LightStorage lightStorage, EnvironmentStorage environmentStorage, CallbackInfo ci) {
        MaterialRenderState.reset();
        TextureBinder.resetLightAndOverlay();
        LateOit.hold(this::gemrender$lateOit);
        ci.cancel();
    }

    @Unique
    private void gemrender$lateOit() {
        Uniforms.bindAll();
        TextureBinder.bindLightAndOverlay();
        vertexArray.bindForDraw();
        lightBuffers.bind();
        matrixBuffer.bind();
        //? if >=1.21.11 {
        /*// Nothing leaves the main target bound here, and OitFramebuffer.prepare() sets no viewport.
        MaterialRenderState.setupFrameBuffer();
        *///?}

        oitFramebuffer.prepare();
        oitFramebuffer.depthRange();
        gemrender$submit(PipelineCompiler.OitMode.DEPTH_RANGE);
        oitFramebuffer.renderTransmittance();
        gemrender$submit(PipelineCompiler.OitMode.GENERATE_COEFFICIENTS);
        oitFramebuffer.renderDepthFromTransmittance();
        vertexArray.bindForDraw();
        oitFramebuffer.accumulate();
        gemrender$submit(PipelineCompiler.OitMode.EVALUATE);
        //? if water {
        WaterSplit.getInstance()
                .beforeOitComposite(oitFramebuffer, () -> gemrender$submit(PipelineCompiler.OitMode.EVALUATE));
        //?}
        oitFramebuffer.composite();

        MaterialRenderState.reset();
        TextureBinder.resetLightAndOverlay();
    }
    //?}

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

    //? if water && >=26.1 {
    /*@Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/engine_room/flywheel/backend/engine/indirect/OitFramebuffer;composite()V"))
    private void gemrender$beforeComposite(LightStorage lightStorage, EnvironmentStorage environmentStorage,
                                           CallbackInfo ci) {
        WaterSplit.getInstance()
                .beforeOitComposite(oitFramebuffer, () -> gemrender$submit(PipelineCompiler.OitMode.EVALUATE));
    }
    *///?}
}
