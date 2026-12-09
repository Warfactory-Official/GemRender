package com.wf.gemrender.direct;

import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.texture.SpriteUv;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Equal geometry from separate imports (reskins) => one arena span, held until its last user is deleted. */
@Tag("gl")
class MeshSharingGlTest {
    private static MeshGeometry triangle(float x) {
        return MeshGeometry.of(new float[] {x, 0, 0, x + 1, 0, 0, x, 1, 0}, null, new float[6], new int[] {0, 1, 2},
                VertexSkinning.rigid(3, 0), SpriteUv.IDENTITY, 0);
    }

    @Test
    void equalGeometrySharesOneSpanUntilItsLastUser() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            MeshArena.forget();
            ResidentMesh first = ResidentMesh.upload(triangle(0));
            ResidentMesh reskin = ResidentMesh.upload(triangle(0));
            ResidentMesh other = ResidentMesh.upload(triangle(5));
            assertThat(reskin).isSameAs(first);
            assertThat(other).isNotSameAs(first);
            assertThat(MeshArena.direct()
                    .uniqueMeshes()).isEqualTo(2);

            first.delete();
            assertThat(ResidentMesh.upload(triangle(0))).as("still resident for the reskin")
                    .isSameAs(reskin);
            reskin.delete();
            reskin.delete();
            assertThat(MeshArena.direct()
                    .uniqueMeshes()).isEqualTo(1);
            ResidentMesh again = ResidentMesh.upload(triangle(0));
            assertThat(again).as("freed with its last user").isNotSameAs(first);
            assertThat(again.firstVertex()).as("span reused").isEqualTo(first.firstVertex());
            again.delete();
            other.delete();
        }
    }
}
