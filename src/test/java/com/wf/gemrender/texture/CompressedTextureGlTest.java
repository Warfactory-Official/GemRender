package com.wf.gemrender.texture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.gl.HeadlessGl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL42C.*;

@Tag("gl")
class CompressedTextureGlTest {
    @Test
    @DisplayName("strips arrive as the whole sheet, height not a multiple of the strip")
    void strips() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            int width = 2052;
            int height = 4106;
            byte[] blocks = new byte[BlockCompressor.blockBytes(width, height)];
            new Random(7).nextBytes(blocks);
            CompressedTexture texture = new CompressedTexture(new BlockCompressor.Blocks(width, height,
                    GL_COMPRESSED_RGBA_BPTC_UNORM, blocks.clone()), 2);
            int steps = 1;
            while (!texture.upload()) {
                steps++;
            }
            ByteBuffer read = MemoryUtil.memAlloc(blocks.length);
            try {
                glGetCompressedTexImage(GL_TEXTURE_2D, 0, read);
                assertThat(glGetError()).isZero();
                byte[] back = new byte[blocks.length];
                read.get(back);
                assertThat(back).isEqualTo(blocks);
                assertThat(steps).isEqualTo(5);
            } finally {
                MemoryUtil.memFree(read);
                texture.discard();
            }
        }
    }
}
