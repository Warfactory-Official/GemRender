package com.wf.gemrender.mixin.iris;

import com.wf.gemrender.light.PackLightShaders;
import net.irisshaders.iris.shaderpack.programs.ProgramSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** Iris (vanilla, Sodium), the guest programs and the Flywheel bridges all read a pack's stages here. */
@Mixin(value = ProgramSource.class, remap = false)
abstract class ProgramSourceMixin {
    @Shadow
    @Final
    private String name;
    @Shadow
    @Final
    private String vertexSource;
    @Shadow
    @Final
    private String geometrySource;
    @Shadow
    @Final
    private String tessControlSource;
    @Shadow
    @Final
    private String fragmentSource;

    @Unique
    private boolean gemrender$patched;
    @Unique
    private PackLightShaders.Stages gemrender$lit;

    @Unique
    private PackLightShaders.Stages gemrender$lit() {
        if (!gemrender$patched) {
            gemrender$patched = true;
            gemrender$lit = PackLightShaders.patch(name, vertexSource, fragmentSource,
                    geometrySource != null || tessControlSource != null);
        }
        return gemrender$lit;
    }

    @Inject(method = "getVertexSource", at = @At("RETURN"), cancellable = true)
    private void gemrender$litVertex(CallbackInfoReturnable<Optional<String>> cir) {
        PackLightShaders.Stages lit = gemrender$lit();
        if (lit != null) {
            cir.setReturnValue(Optional.of(lit.vertex()));
        }
    }

    @Inject(method = "getFragmentSource", at = @At("RETURN"), cancellable = true)
    private void gemrender$litFragment(CallbackInfoReturnable<Optional<String>> cir) {
        PackLightShaders.Stages lit = gemrender$lit();
        if (lit != null) {
            cir.setReturnValue(Optional.of(lit.fragment()));
        }
    }
}
