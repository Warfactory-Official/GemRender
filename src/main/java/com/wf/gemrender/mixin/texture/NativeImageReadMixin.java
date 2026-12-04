package com.wf.gemrender.mixin.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.texture.WebpImages;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.nio.ByteBuffer;

@Mixin(NativeImage.class)
public abstract class NativeImageReadMixin {
    //? if <26.1 {
    @Inject(method = "read(Lcom/mojang/blaze3d/platform/NativeImage$Format;Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/platform/NativeImage;",
            at = @At("HEAD"), cancellable = true)
    private static void gemrender$webp(NativeImage.Format format, ByteBuffer buffer,
                                       CallbackInfoReturnable<NativeImage> cir) throws IOException {
        if (WebpImages.isWebp(buffer)) {
            cir.setReturnValue(WebpImages.read(format, buffer));
        }
    }
    //?}
}
