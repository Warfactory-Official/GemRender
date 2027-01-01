package dev.djefrey.colorwheel.util;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
//? if >=26.1 {
/*import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import dev.engine_room.flywheel.backend.engine.TextureBinder;
import dev.engine_room.flywheel.lib.util.ResourceLocationUtil;
*///?} else {
import com.mojang.blaze3d.opengl.GlSampler;
import com.mojang.blaze3d.opengl.GlTexture;
import dev.engine_room.flywheel.backend.gl.RealGl;
import dev.engine_room.flywheel.lib.util.ResourceUtil;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL33C;
//?}

/** Where upstream Flywheel 1.0.7 and the vendored 1.21.11 engine, and their Minecraft versions, differ. */
public final class FlwCompat
{
    private FlwCompat()
    {
    }

    /** A Flywheel-namespaced id. */
    public static ResourceLocation id(String path)
    {
        //? if >=26.1 {
        /*return ResourceLocationUtil.id(path);
        *///?} else {
        return ResourceUtil.rl(path);
        //?}
    }

    public static String debugName(ResourceLocation location)
    {
        //? if >=26.1 {
        /*return ResourceLocationUtil.toDebugFileNameNoExtension(location);
        *///?} else {
        return ResourceUtil.toDebugFileNameNoExtension(location);
        //?}
    }

    public static void bindTexture(int unit, ResourceLocation texture, GpuSampler sampler)
    {
        bindTexture(unit, Minecraft.getInstance().getTextureManager().getTexture(texture).getTextureView(), sampler);
    }

    public static void bindTexture(int unit, GpuTextureView view, GpuSampler sampler)
    {
        //? if >=26.1 {
        /*TextureBinder.bind(unit, view, sampler);
        *///?} else {
        // TextureBinder.setupTexture, private in the vendored engine.
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
        GlTexture texture = RealGl.texture(view.texture());
        int target;

        if ((texture.usage() & GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0)
        {
            target = GL13.GL_TEXTURE_CUBE_MAP;
            GL11.glBindTexture(target, texture.glId());
        }
        else
        {
            target = GL11.GL_TEXTURE_2D;
            GlStateManager._bindTexture(texture.glId());
        }

        GL33C.glBindSampler(unit, ((GlSampler) sampler).getId());
        int mipLevel = view.baseMipLevel();
        GlStateManager._texParameter(target, GL12.GL_TEXTURE_BASE_LEVEL, mipLevel);
        GlStateManager._texParameter(target, GL12.GL_TEXTURE_MAX_LEVEL, mipLevel + view.mipLevels() - 1);
        //?}
    }

    /** The GL texture name, past NeoForge's validation wrapper in 1.21.11 dev runs. */
    public static int glId(GpuTexture texture)
    {
        //? if >=26.1 {
        /*return ((GlTexture) texture).glId();
        *///?} else {
        return RealGl.texture(texture).glId();
        //?}
    }

    public static void colorMask(boolean write)
    {
        //? if >=26.1 {
        /*GlStateManager._colorMask(write ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE);
        *///?} else {
        GlStateManager._colorMask(write, write, write, write);
        //?}
    }

    /** The far plane of the level's projection. */
    public static float depthFar()
    {
        //? if >=26.1 {
        /*return Minecraft.getInstance().gameRenderer.getGameRenderState().levelRenderState.cameraRenderState.depthFar;
        *///?} else {
        return Minecraft.getInstance().gameRenderer.getDepthFar();
        //?}
    }

    public static void chat(LocalPlayer player, Component message)
    {
        //? if >=26.1 {
        /*player.sendSystemMessage(message);
        *///?} else {
        player.displayClientMessage(message, false);
        //?}
    }
}
