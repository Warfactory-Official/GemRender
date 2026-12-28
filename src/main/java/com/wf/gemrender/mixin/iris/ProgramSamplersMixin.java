package com.wf.gemrender.mixin.iris;

import com.google.common.collect.ImmutableSet;
import com.wf.gemrender.render.TextureUnits;
import net.irisshaders.iris.gl.program.ProgramSamplers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Set;

/** Light textures stay bound for the whole level frame: Iris must not hand their units to a pack sampler. */
@Mixin(value = ProgramSamplers.class, remap = false)
abstract class ProgramSamplersMixin {
    @ModifyVariable(method = "builder", at = @At("HEAD"), argsOnly = true)
    private static Set<Integer> gemrender$reserveLightUnits(Set<Integer> reserved) {
        return ImmutableSet.<Integer>builder()
                .addAll(reserved)
                .add(TextureUnits.LIGHT_COOKIES, TextureUnits.LIGHT_GRID, TextureUnits.LIGHT_SHADOWS)
                .build();
    }
}
