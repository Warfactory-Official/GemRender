package dev.djefrey.colorwheel.mixin.mc;

//? if >=26.1 {
/*import com.mojang.blaze3d.systems.GpuDevice;
*///?}
import com.mojang.blaze3d.systems.RenderSystem;
import dev.djefrey.colorwheel.util.GlCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
public class RenderSystemMixin
{
    @Inject(method = "initRenderer", at = @At("RETURN"), remap = false)
    //? if >=26.1 {
    /*private static void colorwheel$init(GpuDevice device, CallbackInfo ci)
    *///?} else {
    private static void colorwheel$init(CallbackInfo ci)
    //?}
    {
        GlCompat.init();
    }
}
