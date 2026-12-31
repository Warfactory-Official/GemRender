package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.texture.DynamicTexture;

public final class AtlasTexture extends DynamicTexture {
    private final int bands;
    private final int width;
    private final int height;

    public AtlasTexture(NativeImage sheet, int bands) {

        //? if >=1.21.11 {
        /*super(() -> "gemrender:model_atlas", sheet);
         *///?} else {
        super(sheet);
        //?}
        this.bands = bands;
        this.width = sheet.getWidth();
        this.height = sheet.getHeight();
        // Uploaded by super; the copy would stay as long as the model.
        setPixels(null);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int bands() {
        return bands;
    }
}
