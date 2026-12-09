package com.wf.gemrender.direct;

import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.texture.SpriteUv;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.lwjgl.opengl.GL46C.*;

/**
 * {@link ResidentMesh} location 5 = (morph set | mesh-local vertex << 8, RGBA8 colour); {@code direct.vert}'s unpack =
 * the ARGB given. Morphed mesh uploaded second: local index != gl_VertexID.
 */
@Tag("gl")
class StaticMeshGlTest {
    private static final String VERTEX = """
            #version 410 core
            layout(location = 0) in vec3 position;
            layout(location = 5) in uvec2 extra;
            flat out uvec2 oExtra;
            out vec4 oColour;
            vec4 gemrender_unpackRgba8(uint c) {
                return vec4(uvec4(c, c >> 8u, c >> 16u, c >> 24u) & 0xFFu) / 255.0;
            }
            void main() {
                oExtra = extra;
                oColour = gemrender_unpackRgba8(extra.y);
                gl_Position = vec4(position, 1.0);
            }
            """;

    private static int program() {
        int shader = glCreateShader(GL_VERTEX_SHADER);
        glShaderSource(shader, VERTEX);
        glCompileShader(shader);
        assertThat(glGetShaderi(shader, GL_COMPILE_STATUS)).as(glGetShaderInfoLog(shader)).isEqualTo(GL_TRUE);
        int program = glCreateProgram();
        glAttachShader(program, shader);
        glTransformFeedbackVaryings(program, new CharSequence[] {"oExtra", "oColour"}, GL_INTERLEAVED_ATTRIBS);
        glLinkProgram(program);
        glDeleteShader(shader);
        assertThat(glGetProgrami(program, GL_LINK_STATUS)).as(glGetProgramInfoLog(program)).isEqualTo(GL_TRUE);
        return program;
    }

    @Test
    void colourAndMorphSetReachTheVertexStage() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            MeshArena.forget();
            int[] argb = {0xFF000000, 0x80FF4020, 0x01020304};
            MeshGeometry coloured = MeshGeometry.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, null,
                    new float[6], new int[] {0, 1, 2}, VertexSkinning.rigid(3, 0), SpriteUv.IDENTITY, 7, argb);
            MeshGeometry plain = MeshGeometry.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, null,
                    new float[6], new int[] {0, 1, 2}, VertexSkinning.rigid(3, 0), SpriteUv.IDENTITY, 0);
            InstanceRing ring = new InstanceRing(ResidentMesh.INSTANCE_STRIDE, 4, false, true, false);
            ResidentMesh plainMesh = ResidentMesh.upload(plain);
            ResidentMesh[] meshes = {ResidentMesh.upload(coloured), plainMesh};
            int program = program();
            int words = 2 + 4;
            int capture = glGenBuffers();
            glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, capture);
            glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER, 2L * 3 * words * 4, GL_STREAM_READ);
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, capture);
            ByteBuffer record = MemoryUtil.memCalloc(ResidentMesh.INSTANCE_STRIDE);
            IntBuffer out = MemoryUtil.memAllocInt(2 * 3 * words);
            try {
                glUseProgram(program);
                glEnable(GL_RASTERIZER_DISCARD);
                ring.begin(ResidentMesh.INSTANCE_STRIDE);
                int first = ring.write(MemoryUtil.memAddress(record), ResidentMesh.INSTANCE_STRIDE);
                ring.commit();
                glBeginTransformFeedback(GL_TRIANGLES);
                meshes[0].draw(ring, first, 1);
                glPauseTransformFeedback();
                glResumeTransformFeedback();
                meshes[1].draw(ring, first, 1);
                glEndTransformFeedback();
                glDisable(GL_RASTERIZER_DISCARD);
                assertThat(glGetError()).isEqualTo(GL_NO_ERROR);
                glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER, 0L, out);
                for (int v = 0; v < 3; v++) {
                    int base = v * words;
                    assertThat(out.get(base) & 0xFF).as("morph set").isEqualTo(7);
                    assertThat(out.get(base) >>> 8).as("mesh-local vertex").isEqualTo(v);
                    int c = argb[v];
                    float[] want = {(c >> 16 & 0xFF) / 255f, (c >> 8 & 0xFF) / 255f, (c & 0xFF) / 255f,
                            (c >>> 24) / 255f};
                    for (int k = 0; k < 4; k++) {
                        // GLSL division: 2.5 ULP, not correctly rounded.
                        assertThat(Float.intBitsToFloat(out.get(base + 2 + k))).as("v%d c%d", v, k)
                                .isCloseTo(want[k], within(1e-6f));
                    }
                    int plainBase = (3 + v) * words;
                    assertThat(out.get(plainBase)).isZero();
                    for (int k = 0; k < 4; k++) {
                        assertThat(Float.intBitsToFloat(out.get(plainBase + 2 + k))).as("white").isEqualTo(1.0f);
                    }
                }
            } finally {
                MemoryUtil.memFree(record);
                MemoryUtil.memFree(out);
                glUseProgram(0);
                glDeleteBuffers(capture);
                glDeleteProgram(program);
                for (ResidentMesh mesh : meshes) {
                    mesh.delete();
                }
                ring.delete();
            }
        }
    }
}
