package com.wf.gemrender.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.gl.GlBindings;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.NodeTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

@Tag("gl")
class ComputeStateGlTest {
    private static GltfPaletteLayout layout(int salt) {
        String[] names = new String[9];
        int[] parents = {-1, 0, 1, 2, 1, -1, 5, 6, 3};
        float[] trs = new float[names.length * NodeTable.TRS_STRIDE];
        for (int i = 0; i < names.length; i++) {
            names[i] = "n" + i;
            trs[i * NodeTable.TRS_STRIDE] = salt + i;
            trs[i * NodeTable.TRS_STRIDE + 6] = 1.0f;
            trs[i * NodeTable.TRS_STRIDE + 7] = trs[i * NodeTable.TRS_STRIDE + 8] = trs[i * NodeTable.TRS_STRIDE + 9] = 1.0f;
        }
        return GltfPaletteLayout.ofNodes(NodeTable.ofNodes(names, parents, trs));
    }

    @Test
    @DisplayName("save / clobber / restore returns every SSBO range, image tuple, generic target and the program")
    void roundTrip() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip(); GlBindings seeded = GlBindings.seed()) {
            int[] ssbos = new int[GlBindings.SSBO_INDICES];
            for (int i = 0; i < ssbos.length; i++) {
                ssbos[i] = i;
            }
            ComputeState state = new ComputeState(ssbos, new int[]{0, 1}, GL_SHADER_STORAGE_BUFFER,
                    GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, GL_ARRAY_BUFFER, GL_DRAW_INDIRECT_BUFFER);
            long[] before = GlBindings.snapshot();
            state.save();
            glUseProgram(0);
            for (int i = 0; i < ssbos.length; i++) {
                glBindBufferBase(GL_SHADER_STORAGE_BUFFER, i, 0);
            }
            glBindImageTexture(0, 0, 0, false, 0, GL_READ_ONLY, GL_R8);
            glBindImageTexture(1, 0, 0, false, 0, GL_READ_ONLY, GL_R8);
            for (int target : new int[]{GL_SHADER_STORAGE_BUFFER, GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER,
                    GL_ARRAY_BUFFER, GL_DRAW_INDIRECT_BUFFER}) {
                glBindBuffer(target, 0);
            }
            assertThat(GlBindings.diff(before, GlBindings.snapshot())).as("clobbered").isNotNull();
            state.restore();
            assertThat(GlBindings.diff(before, GlBindings.snapshot())).isNull();
        }
    }

    @Test
    @DisplayName("palette compose (rig buffer grown through copy-read) leaves every binding as it found it")
    void paletteComposeRestores() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.initRenderThread();
            }
            BoneBuffer bones = BoneBuffer.direct();
            try {
                PaletteJobs.init(ComputeProgram.compile("palette_compose.comp",
                        ShaderSources.read("assets/gemrender/shaders/palette_compose.comp")));
                GltfPaletteLayout first = layout(-1);
                bones.addState(first, first.nodeTable()
                        .newScratch());
                bones.uploadAndBind();
                for (int i = 0; i < 300; i++) {
                    GltfPaletteLayout grown = layout(i);
                    bones.addState(grown, grown.nodeTable()
                            .newScratch());
                }
                try (GlBindings seeded = GlBindings.seed()) {
                    long[] before = GlBindings.snapshot();
                    bones.uploadAndBind();
                    assertThat(GlBindings.diff(before, GlBindings.snapshot())).isNull();
                }
            } finally {
                bones.delete();
                PaletteJobs.delete();
            }
        }
    }
}
