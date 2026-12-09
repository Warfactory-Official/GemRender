package com.wf.gemrender.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import com.wf.gemrender.gltf.GltfAnimation;
import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.GltfPose;
import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.gltf.RigFixture;
import com.wf.gemrender.gltf.morph.GltfMorphLayout;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.lwjgl.opengl.GL46C.*;

@Tag("gl")
class BoneHeapGlTest {
    /** 9 nodes, two roots, depth 4, non-uniform scale. */
    private static GltfPaletteLayout chain(Random random) {
        String[] names = new String[9];
        int[] parents = {-1, 0, 1, 2, 1, -1, 5, 6, 3};
        float[] trs = new float[names.length * NodeTable.TRS_STRIDE];
        for (int i = 0; i < names.length; i++) {
            names[i] = "n" + i;
            randomTrs(random, trs, i);
        }
        return GltfPaletteLayout.ofNodes(NodeTable.ofNodes(names, parents, trs));
    }

    private static void randomTrs(Random random, float[] state, int slot) {
        int at = slot * NodeTable.TRS_STRIDE;
        Quaternionf q = new Quaternionf().rotationXYZ(random.nextFloat() * 6, random.nextFloat() * 6,
                random.nextFloat() * 6);
        state[at] = random.nextFloat() * 4 - 2;
        state[at + 1] = random.nextFloat() * 4 - 2;
        state[at + 2] = random.nextFloat() * 4 - 2;
        state[at + 3] = q.x;
        state[at + 4] = q.y;
        state[at + 5] = q.z;
        state[at + 6] = q.w;
        state[at + 7] = 0.5f + random.nextFloat();
        state[at + 8] = 0.5f + random.nextFloat();
        state[at + 9] = 0.5f + random.nextFloat();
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

    private static void assertComposed(BoneBuffer bones, GltfPaletteLayout layout, float[] state, int base) {
        Matrix4f[] expected = new Matrix4f[layout.size()];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = new Matrix4f();
        }
        GltfPose.evaluate(layout, state, expected, GltfMorphLayout.NONE, null, new GltfPose.Scratch());
        float[] actual = heap(bones, base, layout.size());
        float[] want = new float[16];
        for (int m = 0; m < expected.length; m++) {
            expected[m].get(want);
            for (int i = 0; i < 16; i++) {
                assertThat(actual[m * 16 + i]).as("matrix %d element %d", m, i)
                        .isCloseTo(want[i], within(2e-5f + Math.abs(want[i]) * 2e-5f));
            }
        }
    }

    /** Clip states (skinned rig, joint blocks) + random chain states composed, each checked against GltfPose. */
    private static void composeParity(BoneBuffer bones) {
        GltfPaletteLayout rig = RigFixture.layout();
        GltfAnimation clip = RigFixture.animation();
        GltfPose.Scratch scratch = new GltfPose.Scratch();
        float[][] rigStates = new float[5][];
        int[] rigBases = new int[5];
        for (int i = 0; i < rigStates.length; i++) {
            rigStates[i] = GltfPose.state(rig, clip, i * RigFixture.CLIP_SECONDS / 4, scratch).clone();
            rigBases[i] = bones.addState(rig, rigStates[i]);
        }
        Random random = new Random(7);
        GltfPaletteLayout chain = chain(random);
        float[][] chainStates = new float[200][];
        int[] chainBases = new int[chainStates.length];
        for (int i = 0; i < chainStates.length; i++) {
            chainStates[i] = chain.nodeTable()
                    .newScratch();
            for (int slot = 0; slot < 9; slot++) {
                randomTrs(random, chainStates[i], slot);
            }
            chainBases[i] = bones.addState(chain, chainStates[i]);
        }
        bones.uploadAndBind();
        for (int i = 0; i < rigStates.length; i++) {
            assertComposed(bones, rig, rigStates[i], rigBases[i]);
        }
        for (int i = 0; i < chainStates.length; i++) {
            assertComposed(bones, chain, chainStates[i], chainBases[i]);
        }
    }

    @Test
    @DisplayName("GPU-composed palettes match GltfPose; so does the CPU fallback")
    void composeMatchesCpu() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            BoneBuffer bones = BoneBuffer.direct();
            try {
                PaletteJobs.init(ComputeProgram.compile("palette_compose.comp",
                        ShaderSources.read("assets/gemrender/shaders/palette_compose.comp")));
                composeParity(bones);
                bones.delete();
                PaletteJobs.forceCpu();
                composeParity(bones);
            } finally {
                bones.delete();
                PaletteJobs.delete();
            }
        }
    }

    @Test
    @DisplayName("unchanged content stays resident: same base, nothing written; unused a frame => freed and reused")
    void residentReuse() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            BoneBuffer bones = BoneBuffer.direct();
            try {
                PaletteJobs.init(ComputeProgram.compile("palette_compose.comp",
                        ShaderSources.read("assets/gemrender/shaders/palette_compose.comp")));
                GltfPaletteLayout rig = RigFixture.layout();
                float[] rest = rig.nodeTable()
                        .newScratch();
                Matrix4f[] palette = RigFixture.pose(RigFixture.animation(), 0.3f);

                int stateBase = bones.addState(rig, rest);
                int paletteBase = bones.addPalette(palette, palette.length);
                float[] block = {1, 2, 3, 4, 5};
                int blockBase = bones.addMorphBlock(block, block.length);
                bones.uploadAndBind();
                assertThat(bones.lastUploadedCount()).isEqualTo(rig.size() + palette.length + 1);

                for (int frame = 0; frame < 3; frame++) {
                    bones.endFrame();
                    assertThat(bones.addState(rig, rest.clone())).isEqualTo(stateBase);
                    assertThat(bones.addPalette(RigFixture.pose(RigFixture.animation(), 0.3f), palette.length))
                            .isEqualTo(paletteBase);
                    assertThat(bones.addMorphBlock(block.clone(), block.length)).isEqualTo(blockBase);
                    bones.uploadAndBind();
                    assertThat(bones.lastUploadedCount()).isZero();
                }
                assertComposed(bones, rig, rest, stateBase);

                float[] moved = rest.clone();
                moved[3 * NodeTable.TRS_STRIDE] += 0.25f;
                int movedBase = bones.addState(rig, moved);
                assertThat(movedBase).isNotEqualTo(stateBase);
                bones.uploadAndBind();
                assertThat(bones.lastUploadedCount()).isEqualTo(rig.size());
                assertComposed(bones, rig, moved, movedBase);
                assertThat(bones.residentBlocks()).isEqualTo(4);

                bones.endFrame();
                bones.addState(rig, moved);
                bones.endFrame();
                assertThat(bones.residentBlocks()).isEqualTo(1);
                bones.uploadAndBind();
                int again = bones.addState(rig, rest);
                assertThat(again).as("freed span reused").isEqualTo(stateBase);
                bones.uploadAndBind();
                assertComposed(bones, rig, rest, again);
                assertComposed(bones, rig, moved, movedBase);
            } finally {
                bones.delete();
                PaletteJobs.delete();
            }
        }
    }

    @Test
    @DisplayName("1000 GUI uploads + 3 level renders in one frame evict nothing; next frame: all hit, 0 composed")
    void boundaryOncePerFrame() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            BoneBuffer bones = BoneBuffer.direct();
            try {
                PaletteJobs.init(ComputeProgram.compile("palette_compose.comp",
                        ShaderSources.read("assets/gemrender/shaders/palette_compose.comp")));
                Random random = new Random(3);
                GltfPaletteLayout chain = chain(random);
                float[][] states = new float[50][];
                int[] bases = new int[states.length];
                for (int i = 0; i < states.length; i++) {
                    states[i] = chain.nodeTable()
                            .newScratch();
                    for (int slot = 0; slot < 9; slot++) {
                        randomTrs(random, states[i], slot);
                    }
                    bases[i] = bones.addState(chain, states[i]);
                }
                bones.uploadAndBind();
                Matrix4f[] gui = {new Matrix4f()};
                for (int upload = 0; upload < 1000; upload++) {
                    if (upload % 333 == 0) {
                        DirectRenderer.beginLevel();
                        DirectRenderer.endLevel();
                    }
                    gui[0].translation(upload, 0, 0);
                    bones.addPalette(gui, 1);
                    bones.uploadAndBind();
                }
                bones.endFrame();

                bones.resetStats();
                for (int i = 0; i < states.length; i++) {
                    assertThat(bones.addState(chain, states[i].clone())).isEqualTo(bases[i]);
                }
                bones.uploadAndBind();
                assertThat(bones.lastUploadedCount()).isZero();
                assertThat(bones.stats()).contains("hits=50/50,", "composed=0,", "sentKiB=0,");
            } finally {
                bones.delete();
                PaletteJobs.delete();
            }
        }
    }

    @Test
    @DisplayName("CPU compose path: composed misses allocate nothing once warm")
    void cpuComposeAllocatesNothing() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            BoneBuffer bones = BoneBuffer.direct();
            try {
                PaletteJobs.forceCpu();
                Random random = new Random(5);
                GltfPaletteLayout chain = chain(random);
                GltfPaletteLayout rig = RigFixture.layout();
                float[][][] sets = new float[3][20][];
                for (float[][] set : sets) {
                    for (int i = 0; i < set.length; i++) {
                        GltfPaletteLayout layout = i % 2 == 0 ? chain : rig;
                        set[i] = layout.nodeTable()
                                .newScratch();
                        for (int slot = 0; slot < layout.nodeTable()
                                .nodeCount(); slot++) {
                            randomTrs(random, set[i], slot);
                        }
                    }
                }
                com.sun.management.ThreadMXBean bean =
                        (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
                // LWJGL 3.4 / JDK 25: every glGetInteger allocates (MemoryStack segment) => per-frame floor != 0;
                // invariant = no bytes per miss.
                long many = allocated(bean, bones, sets, chain, rig, 20);
                long one = allocated(bean, bones, sets, chain, rig, 1);
                assertThat(bones.stats()).doesNotContain("composed=0,");
                assertThat(many - one).as("extra bytes over 100 frames of 19 more composed misses").isLessThan(1024L);
            } finally {
                bones.delete();
                PaletteJobs.delete();
            }
        }
    }

    /** Bytes allocated over 100 warm frames of {@code misses} composed misses each. */
    private static long allocated(com.sun.management.ThreadMXBean bean, BoneBuffer bones, float[][][] sets,
                                  GltfPaletteLayout chain, GltfPaletteLayout rig, int misses) {
        long before = 0;
        for (int frame = 0; frame < 300; frame++) {
            if (frame == 200) {
                before = bean.getCurrentThreadAllocatedBytes();
            }
            float[][] set = sets[frame % 3];
            for (int i = 0; i < misses; i++) {
                bones.addState(i % 2 == 0 ? chain : rig, set[i]);
            }
            bones.uploadAndBind();
            bones.endFrame();
        }
        return bean.getCurrentThreadAllocatedBytes() - before;
    }
}
