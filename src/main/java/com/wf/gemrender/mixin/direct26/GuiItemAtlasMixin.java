package com.wf.gemrender.mixin.direct26;

import com.wf.gemrender.direct.DirectPass;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.render.Vanilla;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if >=26.1 {
/*import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.ItemStackRenderState;

@Mixin(GuiItemAtlas.class)
public class GuiItemAtlasMixin {
    @Inject(method = "drawToSlot(IIZLnet/minecraft/client/renderer/item/ItemStackRenderState;)V",
            at = @At("HEAD"))
    private void gemrender$beginSlot(int slotX, int slotY, boolean clear, ItemStackRenderState item,
                                     CallbackInfo ci) {
        DirectRenderer.beginSink(DirectPass.GUI);
    }

    @Inject(method = "drawToSlot(IIZLnet/minecraft/client/renderer/item/ItemStackRenderState;)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;disableScissorForRenderTypeDraws()V"))
    private void gemrender$endSlot(int slotX, int slotY, boolean clear, ItemStackRenderState item,
                                   CallbackInfo ci) {

        Vanilla.intoOutputOverride(DirectRenderer::endSink);
    }
}
*///?} else {
import net.minecraft.client.gui.render.GuiRenderer;

/** The item atlas is part of {@link GuiRenderer} here. */
@Mixin(GuiRenderer.class)
public class GuiItemAtlasMixin {
    @Inject(method = "renderItemToAtlas", at = @At("HEAD"))
    private void gemrender$beginSlot(CallbackInfo ci) {
        DirectRenderer.beginSink(DirectPass.GUI);
    }

    @Inject(method = "renderItemToAtlas",
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;disableScissorForRenderTypeDraws()V"))
    private void gemrender$endSlot(CallbackInfo ci) {
        Vanilla.intoOutputOverride(DirectRenderer::endSink);
    }
}
//?}
