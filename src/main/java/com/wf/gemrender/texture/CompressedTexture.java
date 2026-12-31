package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

//? if >=1.21.11 {
/*import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import com.wf.gemrender.render.Vanilla;
*///?}

public final class CompressedTexture extends AbstractTexture {
    private static final int STRIP_BYTES = 2 << 20;
    /** Render thread. Kept: a fresh buffer per sheet spends more on page faults than on the copy. */
    private static ByteBuffer strip;

    private final int width;
    private final int height;
    private final int glFormat;
    private final int bands;
    private byte[] blocks;
    private int uploaded;

    public CompressedTexture(BlockCompressor.Blocks compressed, int bands) {
        this.width = compressed.width();
        this.height = compressed.height();
        this.glFormat = compressed.glFormat();
        this.blocks = compressed.data();
        this.bands = bands;
    }

    public int bands() {
        return bands;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int byteSize() {
        return BlockCompressor.blockBytes(width, height);
    }

    /** One strip; true => complete. Register it only then. */
    boolean upload() {
        RenderSystem.assertOnRenderThread();
        if (blocks == null) {
            return true;
        }
        if (uploaded == 0) {
            allocate();
        }
        strip();
        if (uploaded < blocks.length) {
            return false;
        }
        blocks = null;
        return true;
    }

    /** Never registered. */
    void discard() {
        blocks = null;
        //? if >=1.21.11 {
        /*close();
         *///?} else {
        releaseId();
        //?}
    }

    private void allocate() {
        //? if >=1.21.11 {
        /*// Declared RGBA8, stored BC7: GlDevice allocates with glTexImage2D (mutable) => level 0 respecified.
        // Sampling is format-agnostic; nothing copies into or out of this texture.
        texture = RenderSystem.getDevice().createTexture(() -> "gemrender:bc7_atlas", GpuTexture.USAGE_TEXTURE_BINDING,
                TextureFormat.RGBA8, width, height, 1, 1);
        GlStateManager._bindTexture(Vanilla.textureId(texture));
        storage();
        sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        textureView = RenderSystem.getDevice().createTextureView(texture);
        *///?} else {
        GlStateManager._bindTexture(getId());

        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

        storage();

        blur = false;
        mipmap = false;
        //?}
    }

    private void storage() {
        GL13C.nglCompressedTexImage2D(GL11.GL_TEXTURE_2D, 0, glFormat, width, height, 0, blocks.length, MemoryUtil.NULL);
    }

    private void strip() {
        int rowBytes = BlockCompressor.blockBytes(width, 4);
        int bytes = Math.min(blocks.length - uploaded, Math.max(1, STRIP_BYTES / rowBytes) * rowBytes);
        if (strip == null || strip.capacity() < bytes) {
            MemoryUtil.memFree(strip);
            strip = MemoryUtil.memAlloc(Math.max(bytes, STRIP_BYTES));
        }
        strip.clear()
                .put(blocks, uploaded, bytes)
                .flip();
        int y = uploaded / rowBytes * 4;
        //? if >=1.21.11 {
        /*GlStateManager._bindTexture(Vanilla.textureId(texture));
         *///?} else {
        GlStateManager._bindTexture(getId());
        //?}
        GL13C.glCompressedTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, y, width, Math.min(bytes / rowBytes * 4, height - y),
                glFormat, strip);
        uploaded += bytes;
    }

    //? if <1.21.11 {
    @Override
    public void load(ResourceManager resourceManager) {
    }
    //?}
}
