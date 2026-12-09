package com.wf.gemrender.volume;

import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.gl.GlBindings;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL43C.*;

@Tag("gl")
class VolumeComputeGlTest {
    private static final int TILE = VolumeAtlas.TILE;
    private static final int VOXELS = TILE * TILE * TILE;

    /** GPU tile minus CPU raster per voxel, as unsigned bytes. */
    private static int[] diff(float[] boxes, int count) {
        int texture = glGenTextures();
        ByteBuffer gpu = MemoryUtil.memAlloc(VOXELS);
        try {
            glBindTexture(GL_TEXTURE_3D, texture);
            glTexStorage3D(GL_TEXTURE_3D, 1, GL_R8, TILE, TILE, TILE);
            try (GlBindings seeded = GlBindings.seed()) {
                long[] before = GlBindings.snapshot();
                VolumeCompute.build(texture, 0, boxes, count);
                assertThat(GlBindings.diff(before, GlBindings.snapshot())).as("bindings restored").isNull();
            }
            glMemoryBarrier(GL_TEXTURE_UPDATE_BARRIER_BIT);
            glPixelStorei(GL_PACK_ALIGNMENT, 1);
            glGetTexImage(GL_TEXTURE_3D, 0, GL_RED, GL_UNSIGNED_BYTE, gpu);

            float[] coverage = new float[VOXELS];
            VolumeField.raster(boxes, count, coverage, new float[VOXELS]);
            int[] out = new int[VOXELS];
            for (int i = 0; i < VOXELS; i++) {
                out[i] = (gpu.get(i) & 0xFF) - (VolumeField.quantize(coverage[i]) & 0xFF);
            }
            return out;
        } finally {
            MemoryUtil.memFree(gpu);
            glDeleteTextures(texture);
        }
    }

    @Test
    @DisplayName("compute raster matches the CPU fallback within one step, edges zero, empty field zero")
    void matchesCpuRaster() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            VolumeCompute.init(ComputeProgram.compile("volume_field.comp",
                    ShaderSources.read("assets/gemrender/shaders/volume_field.comp")));
            try {
                Random random = new Random(42);
                int count = 300;
                float[] boxes = new float[count * 6];
                for (int i = 0; i < count; i++) {
                    for (int axis = 0; axis < 3; axis++) {
                        float a = -2.0f + random.nextFloat() * 36.0f;
                        float size = random.nextFloat() * 6.0f;
                        boxes[i * 6 + axis] = a;
                        boxes[i * 6 + 3 + axis] = a + size;
                    }
                }
                int[] d = diff(boxes, count);
                int worst = 0;
                int off = 0;
                for (int v : d) {
                    worst = Math.max(worst, Math.abs(v));
                    off += v != 0 ? 1 : 0;
                }
                assertThat(worst).as("max |gpu - cpu| over %d voxels, %d differ", VOXELS, off).isLessThanOrEqualTo(1);

                assertThat(diff(boxes, 0)).containsOnly(0);
            } finally {
                VolumeCompute.delete();
            }
        }
    }
}
