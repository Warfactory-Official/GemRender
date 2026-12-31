package dev.engine_room.flywheel.backend.engine;

import com.mojang.blaze3d.opengl.GlSampler;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.engine_room.flywheel.backend.Samplers;
import dev.engine_room.flywheel.backend.gl.GlTextureUnit;
import dev.engine_room.flywheel.backend.gl.RealGl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL33C;

import static com.mojang.blaze3d.opengl.GlConst.GL_TEXTURE_2D;

public class TextureBinder {
    public static void bind(ResourceLocation ResourceLocation) {
        GlStateManager._bindTexture(byName(ResourceLocation));
    }

    public static void bindCrumbling(ResourceLocation ResourceLocation) {
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(ResourceLocation);
        setupTexture(Samplers.CRUMBLING, texture.getTextureView(), texture.getSampler());
    }

    public static void bindLightAndOverlay() {
        GameRenderer gameRenderer = Minecraft.getInstance().gameRenderer;
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        setupTexture(Samplers.OVERLAY, gameRenderer.overlayTexture().getTextureView(), sampler);
        setupTexture(Samplers.LIGHT, gameRenderer.lightTexture().getTextureView(), sampler);
    }

    private static void setupTexture(GlTextureUnit unit, GpuTextureView textureView, GpuSampler sampler) {
        unit.makeActive();
        GlTexture texture = RealGl.texture(textureView.texture());
        int target;
        if ((texture.usage() & 16) != 0) {
            target = GL13.GL_TEXTURE_CUBE_MAP;
            GL11.glBindTexture(target, texture.glId());
        } else {
            target = GL_TEXTURE_2D;
            GlStateManager._bindTexture(texture.glId());
        }
        GL33C.glBindSampler(unit.number, ((GlSampler) sampler).getId());
        int mipLevel = textureView.baseMipLevel();
        GlStateManager._texParameter(target, GL12.GL_TEXTURE_BASE_LEVEL, mipLevel);
        GlStateManager._texParameter(target, GL12.GL_TEXTURE_MAX_LEVEL, mipLevel + textureView.mipLevels() - 1);
    }

    public static void resetLightAndOverlay() {
    }

    // Vanilla leaves its sampler objects bound, and they override the parameters of the backend's own textures.
    public static void ownSampler(GlTextureUnit unit) {
        GL33C.glBindSampler(unit.number, ((GlSampler) RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)).getId());
    }

    public static void repeatSampler(GlTextureUnit unit) {
        GL33C.glBindSampler(unit.number, ((GlSampler) RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR)).getId());
    }

    public static void clearSampler(GlTextureUnit unit) {
        GL33C.glBindSampler(unit.number, 0);
    }

    /**
     * Get a built-in texture by its resource location.
     *
     * @param texture The texture's resource location.
     * @return The texture.
     */
    public static int byName(ResourceLocation texture) {
        return RealGl.texture(Minecraft.getInstance().getTextureManager().getTexture(texture).getTexture()).glId();
    }
}
