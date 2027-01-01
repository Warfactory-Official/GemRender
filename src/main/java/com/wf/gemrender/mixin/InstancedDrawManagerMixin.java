package com.wf.gemrender.mixin;

//? if <26.1 {
import com.wf.gemrender.render.LateOit;
//?}
import com.wf.gemrender.water.Absorbance;
//? if water {
import com.wf.gemrender.water.WaterSplit;
//?}
import dev.engine_room.flywheel.backend.compile.PipelineCompiler;
import dev.engine_room.flywheel.backend.engine.LightStorage;
//? if <26.1 {
import dev.engine_room.flywheel.backend.engine.MaterialRenderState;
import dev.engine_room.flywheel.backend.engine.TextureBinder;
//?}
import dev.engine_room.flywheel.backend.engine.embed.EnvironmentStorage;
import dev.engine_room.flywheel.backend.engine.indirect.OitFramebuffer;
import dev.engine_room.flywheel.backend.engine.instancing.InstancedDrawManager;
//? if <26.1 {
import dev.engine_room.flywheel.backend.engine.instancing.InstancedLight;
//?}
//? if <26.1 {
import dev.engine_room.flywheel.backend.engine.uniform.Uniforms;
import dev.engine_room.flywheel.backend.gl.array.GlVertexArray;
//?}
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
//? if <26.1 {
import org.spongepowered.asm.mixin.Unique;
//?}
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = InstancedDrawManager.class, remap = false)
abstract class InstancedDrawManagerMixin {
    @Shadow
    @Final
    private OitFramebuffer oitFramebuffer;

    @Shadow
    protected abstract void submitOitDraws(PipelineCompiler.OitMode mode);

    @Inject(method = "submitOitDraws", at = @At("HEAD"), cancellable = true)
    private void gemrender$skipCoefficientPasses(PipelineCompiler.OitMode mode, CallbackInfo ci) {
        if (Absorbance.getInstance()
                .skips(mode)) {
            ci.cancel();
        }
    }

    //? if <26.1 {
    @Shadow
    @Final
    private GlVertexArray vao;

    @Shadow
    @Final
    private InstancedLight light;
    //?}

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
        vao.bindForDraw();
        light.bind();
        //? if >=1.21.11 {
        /*// Nothing leaves the main target bound here, and OitFramebuffer.prepare() sets no viewport.
        MaterialRenderState.setupFrameBuffer();
        *///?}

        oitFramebuffer.prepare();
        oitFramebuffer.depthRange();
        submitOitDraws(PipelineCompiler.OitMode.DEPTH_RANGE);
        oitFramebuffer.renderTransmittance();
        submitOitDraws(PipelineCompiler.OitMode.GENERATE_COEFFICIENTS);
        oitFramebuffer.renderDepthFromTransmittance();
        vao.bindForDraw();
        oitFramebuffer.accumulate();
        submitOitDraws(PipelineCompiler.OitMode.EVALUATE);
        //? if water {
        WaterSplit.getInstance()
                .beforeOitComposite(oitFramebuffer, () -> submitOitDraws(PipelineCompiler.OitMode.EVALUATE));
        //?}
        oitFramebuffer.composite();

        MaterialRenderState.reset();
        TextureBinder.resetLightAndOverlay();
    }
    //?}

    //? if water && >=26.1 {
    /*@Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/engine_room/flywheel/backend/engine/indirect/OitFramebuffer;composite()V"))
    private void gemrender$beforeComposite(LightStorage lightStorage, EnvironmentStorage environmentStorage,
                                           CallbackInfo ci) {
        WaterSplit.getInstance()
                .beforeOitComposite(oitFramebuffer, () -> submitOitDraws(PipelineCompiler.OitMode.EVALUATE));
    }
    *///?}
}
