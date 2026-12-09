package com.wf.gemrender.mixin.texture;

import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(TextureManager.class)
public interface TextureManagerAccessor {
    /** Registered textures; lookup without {@code getTexture}'s load-on-miss. */
    @Accessor("byPath")
    Map<ResourceLocation, AbstractTexture> gemrender$byPath();
}
