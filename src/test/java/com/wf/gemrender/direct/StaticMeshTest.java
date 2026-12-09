package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.GltfMaterial;
import com.wf.gemrender.gltf.MeshGeometry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StaticMeshTest {
    private static void quad(StaticMesh.Builder b, float x, int argb) {
        int v0 = b.vertex(x, 0, 0, 0, 0, 0, 0, 1, argb);
        int v1 = b.vertex(x + 1, 0, 0, 1, 0, 0, 0, 1, argb);
        int v2 = b.vertex(x + 1, 1, 0, 1, 1, 0, 0, 1, argb);
        int v3 = b.vertex(x, 1, 0, 0, 1, 0, 0, 1, argb);
        b.quad(v0, v1, v2, v3);
    }

    @Test
    void equalSectionsMergeColoursCarriedOneRigidNode() {
        StaticMesh.Builder b = StaticMesh.builder("t");
        b.section("blocks", StaticMesh.Alpha.CUTOUT, true);
        quad(b, 0, 0xFF102030);
        b.section("blocks", StaticMesh.Alpha.BLENDED, true);
        quad(b, 2, 0x80FFFFFF);
        b.section("blocks", StaticMesh.Alpha.CUTOUT, true);
        quad(b, 4, 0xFF405060);
        GemRenderGltfModel model = b.build();

        assertThat(model.jointCount()).isEqualTo(1);
        assertThat(model.slotMeshes()).hasSize(2);
        GemRenderGltfModel.SlotMesh cutout = model.slotMeshes().get(0);
        assertThat(cutout.material().alphaMode()).isEqualTo(GltfMaterial.AlphaMode.MASK);
        assertThat(cutout.material().doubleSided()).isTrue();
        MeshGeometry merged = cutout.mesh().geometry();
        assertThat(merged.vertexCount()).isEqualTo(8);
        assertThat(merged.indexCount()).isEqualTo(12);
        assertThat(merged.index(6)).as("second quad rebased").isEqualTo(4);
        assertThat(merged.color(0)).isEqualTo(0xFF102030);
        assertThat(merged.color(7)).isEqualTo(0xFF405060);
        assertThat(model.slotMeshes().get(1).material().alphaMode()).isEqualTo(GltfMaterial.AlphaMode.BLEND);
        assertThat(model.slotMeshes().get(1).mesh().geometry().color(0)).isEqualTo(0x80FFFFFF);
    }

    @Test
    void concatFillsWhiteForUncolouredParts() {
        MeshGeometry plain = MeshGeometry.of(new float[9], null, new float[6], new int[] {0, 1, 2},
                com.wf.gemrender.gltf.skin.VertexSkinning.rigid(3, 0), com.wf.gemrender.texture.SpriteUv.IDENTITY, 0);
        MeshGeometry coloured = MeshGeometry.of(new float[9], null, new float[6], new int[] {0, 1, 2},
                com.wf.gemrender.gltf.skin.VertexSkinning.rigid(3, 0), com.wf.gemrender.texture.SpriteUv.IDENTITY, 0,
                new int[] {1, 2, 3});
        MeshGeometry both = MeshGeometry.concat(java.util.List.of(plain, coloured));
        assertThat(both.color(0)).isEqualTo(-1);
        assertThat(both.color(5)).isEqualTo(3);
        assertThat(plain.color(1)).isEqualTo(-1);
    }

    @Test
    void misuseFailsFast() {
        assertThatThrownBy(() -> StaticMesh.builder("t").vertex(0, 0, 0, 0, 0, 0, 1, 0, -1))
                .isInstanceOf(IllegalStateException.class);
        StaticMesh.Builder b = StaticMesh.builder("t").section("s", StaticMesh.Alpha.OPAQUE, false);
        b.vertex(0, 0, 0, 0, 0, 0, 1, 0, -1);
        assertThatThrownBy(() -> b.triangle(0, 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StaticMesh.builder("t").build()).isInstanceOf(IllegalStateException.class);
    }
}
