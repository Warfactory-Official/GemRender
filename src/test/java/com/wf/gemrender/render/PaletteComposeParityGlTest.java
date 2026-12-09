package com.wf.gemrender.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.GltfPose;
import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.gltf.RigFixture;
import com.wf.gemrender.gltf.morph.GltfMorphLayout;
import org.joml.Matrix4f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

@Tag("gl")
class PaletteComposeParityGlTest {
    private static final String SHADER = "assets/gemrender/shaders/palette_compose.comp";

    /** {@code depth}-deep chain plus a side branch per level. */
    private static GltfPaletteLayout chain(int depth) {
        int nodes = depth * 2;
        String[] names = new String[nodes];
        int[] parents = new int[nodes];
        for (int i = 0; i < depth; i++) {
            names[i] = "c" + i;
            parents[i] = i - 1;
            names[depth + i] = "b" + i;
            parents[depth + i] = i;
        }
        float[] trs = new float[nodes * NodeTable.TRS_STRIDE];
        for (int i = 0; i < nodes; i++) {
            trs[i * NodeTable.TRS_STRIDE + 6] = 1.0f;
            trs[i * NodeTable.TRS_STRIDE + 7] = trs[i * NodeTable.TRS_STRIDE + 8] = trs[i * NodeTable.TRS_STRIDE + 9] = 1;
        }
        return GltfPaletteLayout.ofNodes(NodeTable.ofNodes(names, parents, trs));
    }

    /** |q| in [0.5, 1.5], scale in +-[0.25, 2]. */
    private static float[] randomState(Random random, NodeTable table) {
        float[] state = table.newScratch();
        for (int slot = 0; slot < table.nodeCount(); slot++) {
            int at = slot * NodeTable.TRS_STRIDE;
            for (int axis = 0; axis < 3; axis++) {
                state[at + axis] = random.nextFloat() * 8 - 4;
            }
            float x = random.nextFloat() * 2 - 1, y = random.nextFloat() * 2 - 1, z = random.nextFloat() * 2 - 1,
                    w = random.nextFloat() * 2 - 1;
            float scale = (0.5f + random.nextFloat()) / (float) Math.sqrt(x * x + y * y + z * z + w * w);
            state[at + 3] = x * scale;
            state[at + 4] = y * scale;
            state[at + 5] = z * scale;
            state[at + 6] = w * scale;
            for (int axis = 0; axis < 3; axis++) {
                float s = 0.25f + random.nextFloat() * 1.75f;
                state[at + 7 + axis] = random.nextInt(4) == 0 ? -s : s;
            }
        }
        return state;
    }

    private static float[] heap(BoneBuffer bones, int base, int matrices) {
        glBindTexture(GL_TEXTURE_BUFFER, bones.textureId());
        int store = glGetTexLevelParameteri(GL_TEXTURE_BUFFER, 0, GL_TEXTURE_BUFFER_DATA_STORE_BINDING);
        float[] out = new float[matrices * 16];
        glBindBuffer(GL_TEXTURE_BUFFER, store);
        glGetBufferSubData(GL_TEXTURE_BUFFER, (long) base * 64L, out);
        glBindBuffer(GL_TEXTURE_BUFFER, 0);
        return out;
    }

    /** Elements whose GPU value != GltfPose's (float ==: +0 == -0), over 4 seeds x layouts x states. */
    private static long mismatches(String source) {
        BoneBuffer bones = BoneBuffer.direct();
        long differing = 0;
        try {
            PaletteJobs.init(ComputeProgram.compile("palette_compose.comp", source));
            List<GltfPaletteLayout> layouts = List.of(chain(3), chain(12), RigFixture.layout());
            for (int seed = 0; seed < 4; seed++) {
                Random random = new Random(seed);
                List<GltfPaletteLayout> used = new ArrayList<>();
                List<float[]> states = new ArrayList<>();
                List<Integer> bases = new ArrayList<>();
                for (GltfPaletteLayout layout : layouts) {
                    for (int i = 0; i < 40; i++) {
                        float[] state = randomState(random, layout.nodeTable());
                        used.add(layout);
                        states.add(state);
                        bases.add(bones.addState(layout, state));
                    }
                }
                bones.uploadAndBind();
                GltfPose.Scratch scratch = new GltfPose.Scratch();
                float[] want = new float[16];
                for (int k = 0; k < states.size(); k++) {
                    GltfPaletteLayout layout = used.get(k);
                    Matrix4f[] expected = new Matrix4f[layout.size()];
                    for (int i = 0; i < expected.length; i++) {
                        expected[i] = new Matrix4f();
                    }
                    GltfPose.evaluate(layout, states.get(k), expected, GltfMorphLayout.NONE, null, scratch);
                    float[] actual = heap(bones, bases.get(k), layout.size());
                    for (int m = 0; m < expected.length; m++) {
                        expected[m].get(want);
                        for (int e = 0; e < 16; e++) {
                            if (actual[m * 16 + e] != want[e]) {
                                differing++;
                            }
                        }
                    }
                }
                bones.endFrame();
                bones.endFrame();
            }
        } finally {
            bones.delete();
            PaletteJobs.delete();
        }
        return differing;
    }

    @Test
    @DisplayName("GPU compose == CPU GltfPose bitwise for unnormalised quaternions and negative scale; the "
            + "pre-JOML-order shader does not")
    void bitwiseParity() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            String shipped = ShaderSources.read(SHADER);
            assertThat(mismatches(shipped)).isZero();

            int trs = shipped.indexOf("mat4 trs(int at) {");
            int end = shipped.indexOf("// JOML Matrix4f.mulAffine");
            String quaternionForm = shipped.substring(0, trs) + """
                    mat4 trs(int at) {
                        float tx = inputs[at], ty = inputs[at + 1], tz = inputs[at + 2];
                        float qx = inputs[at + 3], qy = inputs[at + 4], qz = inputs[at + 5], qw = inputs[at + 6];
                        float sx = inputs[at + 7], sy = inputs[at + 8], sz = inputs[at + 9];
                        float w2 = qw * qw, x2 = qx * qx, y2 = qy * qy, z2 = qz * qz;
                        float dzw = 2.0 * qz * qw, dxy = 2.0 * qx * qy, dxz = 2.0 * qx * qz;
                        float dyw = 2.0 * qy * qw, dyz = 2.0 * qy * qz, dxw = 2.0 * qx * qw;
                        return mat4(
                                sx * (w2 + x2 - z2 - y2), sx * (dxy + dzw), sx * (dxz - dyw), 0.0,
                                sy * (dxy - dzw), sy * (y2 - z2 + w2 - x2), sy * (dyz + dxw), 0.0,
                                sz * (dyw + dxz), sz * (dyz - dxw), sz * (z2 - y2 - x2 + w2), 0.0,
                                tx, ty, tz, 1.0);
                    }

                    """ + shipped.substring(end);
            assertThat(mismatches(quaternionForm)).as("previous trs()").isPositive();
            String builtinMul = shipped.replace("mulAffine(nodes[parent], local)", "nodes[parent] * local");
            assertThat(builtinMul).isNotEqualTo(shipped);
            assertThat(mismatches(builtinMul)).as("GLSL mat4 product").isPositive();
        }
    }
}
