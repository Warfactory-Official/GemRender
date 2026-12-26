package com.wf.gemrender.texture;

import com.wf.gemrender.gl.GlBindings;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import com.wf.gemrender.render.ComputeProgram;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntBinaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL43C.*;

@Tag("gl")
class BlockComputeGlTest {
    private static ByteBuffer picture(int width, int height, IntBinaryOperator abgr) {
        ByteBuffer out = MemoryUtil.memAlloc(width * height * 4);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = abgr.applyAsInt(x, y);
                out.put((byte) pixel)
                        .put((byte) (pixel >> 8))
                        .put((byte) (pixel >> 16))
                        .put((byte) (pixel >>> 24));
            }
        }
        return out.flip();
    }

    /** Largest difference of any channel; {@code mean[0]}: mean square. */
    private static int worst(BlockCompute compute, int width, int height, ByteBuffer picture, double[] mean) {
        CompletableFuture<BlockCompressor.Blocks> encoding =
                CompletableFuture.supplyAsync(() -> compute.encode(width, height, picture));
        while (!encoding.isDone()) {
            compute.frame(true);
        }
        BlockCompressor.Blocks blocks = encoding.join();
        assertThat(blocks).isNotNull();
        ByteBuffer data = MemoryUtil.memAlloc(blocks.data().length);
        ByteBuffer decoded = MemoryUtil.memAlloc(width * height * 4);
        int texture = glGenTextures();
        try {
            data.put(blocks.data())
                    .flip();
            glBindTexture(GL_TEXTURE_2D, texture);
            glCompressedTexImage2D(GL_TEXTURE_2D, 0, blocks.glFormat(), width, height, 0, data);
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, decoded);
            int worst = 0;
            double squares = 0;
            for (int i = 0; i < decoded.capacity(); i++) {
                int off = Math.abs((decoded.get(i) & 0xFF) - (picture.get(i) & 0xFF));
                worst = Math.max(worst, off);
                squares += off * off;
            }
            mean[0] = squares / decoded.capacity();
            return worst;
        } finally {
            glDeleteTextures(texture);
            MemoryUtil.memFree(data);
            MemoryUtil.memFree(decoded);
            MemoryUtil.memFree(picture);
        }
    }

    @Test
    @DisplayName("sheets over many slices decode to the picture; every flat colour and opaque alpha exact")
    void decodes() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            BlockCompute compute = new BlockCompute();
            compute.init(ComputeProgram.compile("bc7_encode.comp",
                    ShaderSources.read("assets/gemrender/shaders/bc7_encode.comp")));
            try {
                double[] mean = new double[1];
                int[] colours = new Random(3).ints(256 * 64)
                        .toArray();
                assertThat(worst(compute, 1024, 256, picture(1024, 256, (x, y) -> colours[y / 4 * 256 + x / 4]), mean))
                        .as("flat blocks").isZero();

                Random noise = new Random(5);
                assertThat(worst(compute, 1022, 1538, picture(1022, 1538, (x, y) -> 0xFF000000
                        | (x / 8 + noise.nextInt(4)) << 16 | y / 8 << 8 | (x + y) / 16), mean))
                        .as("smooth, opaque").isLessThanOrEqualTo(4);
                assertThat(mean[0]).isLessThan(1.0);

                assertThat(worst(compute, 512, 512, picture(512, 512, (x, y) -> (x / 2) << 24 | 0x406080), mean))
                        .as("alpha ramp").isLessThanOrEqualTo(2);

                ByteBuffer bound = picture(256, 256, (x, y) -> x * y | 0xFF000000);
                try (GlBindings seeded = GlBindings.seed()) {
                    long[] before = GlBindings.snapshot();
                    CompletableFuture<BlockCompressor.Blocks> encoding =
                            CompletableFuture.supplyAsync(() -> compute.encode(256, 256, bound));
                    while (!encoding.isDone()) {
                        compute.frame(false);
                    }
                    assertThat(GlBindings.diff(before, GlBindings.snapshot())).as("bindings restored").isNull();
                }
                MemoryUtil.memFree(bound);
                assertThat(glGetError()).isZero();
            } finally {
                compute.delete();
            }
        }
    }

    @Test
    @DisplayName("no frame => the caller gets its pixels back")
    void stalls() {
        ByteBuffer picture = picture(16, 16, (x, y) -> x);
        assertThat(new BlockCompute().encode(16, 16, picture)).isNull();
        MemoryUtil.memFree(picture);
    }
}
