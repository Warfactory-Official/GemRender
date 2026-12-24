package com.wf.gemrender.direct;

import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.render.ComputeBindings;
import com.wf.gemrender.texture.SpriteUv;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.lwjgl.opengl.GL46C.*;

/**
 * Multi program vertex stage reads {@link DirectRenderer#record} from the records SSBO at
 * {@code gl_BaseInstance + gl_InstanceID}: pose, light, colour, overlay, uv offset, texture slot, uv region.
 */
@Tag("gl")
class MultiRecordGlTest {
    private static final String[] CAPTURED = {"gl_Position", "_gr_texCoord", "_gr_lightCoord", "_gr_tint",
            "_gr_overlayCoord", "_gr_array", "_gr_layer"};
    /** vec4 + vec2 + vec2 + vec4 + vec2 + int + float. */
    private static final int WORDS = 16;

    private static int program() {
        String source = "#version 460 core\n#define GR_MULTI\n"
                + ShaderSources.read("assets/gemrender/flywheel/skin_lbs.glsl")
                + ShaderSources.read("assets/gemrender/flywheel/morph.glsl")
                + ShaderSources.read("assets/gemrender/shaders/direct.vert");
        int shader = glCreateShader(GL_VERTEX_SHADER);
        glShaderSource(shader, source);
        glCompileShader(shader);
        assertThat(glGetShaderi(shader, GL_COMPILE_STATUS)).as(glGetShaderInfoLog(shader)).isEqualTo(GL_TRUE);
        int program = glCreateProgram();
        glAttachShader(program, shader);
        glTransformFeedbackVaryings(program, CAPTURED, GL_INTERLEAVED_ATTRIBS);
        glLinkProgram(program);
        glDeleteShader(shader);
        assertThat(glGetProgrami(program, GL_LINK_STATUS)).as(glGetProgramInfoLog(program)).isEqualTo(GL_TRUE);
        return program;
    }

    @ParameterizedTest
    @CsvSource({"0.5, 1.0", "4.5, 0.5"})
    void recordFieldsReachTheVertexStage(float uOffset, float uvScale) {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            MeshArena.forget();
            ResidentMesh padding = ResidentMesh.upload(MeshGeometry.of(new float[9], null, new float[6],
                    new int[] {0, 1, 2}, VertexSkinning.rigid(3, 0), SpriteUv.IDENTITY, 0));
            ResidentMesh mesh = ResidentMesh.upload(MeshGeometry.of(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, null,
                    new float[] {0, 0, 1, 0, 0, 1}, new int[] {0, 1, 2}, VertexSkinning.rigid(3, 0),
                    SpriteUv.IDENTITY, 0));
            int program = program();

            int stride = ResidentMesh.INSTANCE_STRIDE;
            ByteBuffer records = MemoryUtil.memCalloc(3 * stride);
            Matrix4f pose = new Matrix4f().translation(0.25f, -0.5f, 0.125f);
            int light = 0x00F000A0;
            int argb = 0x80FF4020;
            int overlay = 3 | 10 << 16;
            int slot = 3 << 16 | 5;
            DirectRenderer.record(MemoryUtil.memAddress(records) + 2L * stride, pose, 0, 0, light, overlay, argb,
                    uOffset, 0.25f, -1.0f, 0.0f, 0, 0, slot, 0.125f, 0.25f, 0.5f, 0.25f);
            int recordBuffer = glGenBuffers();
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, recordBuffer);
            glBufferData(GL_SHADER_STORAGE_BUFFER, records, GL_STATIC_DRAW);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.DIRECT_RECORDS, recordBuffer);
            MemoryUtil.memFree(records);

            FloatBuffer identity = MemoryUtil.memAllocFloat(16);
            new Matrix4f().get(identity);
            int boneBuffer = glGenBuffers();
            glBindBuffer(GL_TEXTURE_BUFFER, boneBuffer);
            glBufferData(GL_TEXTURE_BUFFER, identity, GL_STATIC_DRAW);
            MemoryUtil.memFree(identity);
            int bones = glGenTextures();
            glBindTexture(GL_TEXTURE_BUFFER, bones);
            glTexBuffer(GL_TEXTURE_BUFFER, GL_R32F, boneBuffer);

            int capture = glGenBuffers();
            glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, capture);
            glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER, 3L * WORDS * 4, GL_STREAM_READ);
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, capture);
            ByteBuffer out = MemoryUtil.memAlloc(3 * WORDS * 4);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                glUseProgram(program);
                FloatBuffer eye = new Matrix4f().get(stack.mallocFloat(16));
                glUniformMatrix4fv(glGetUniformLocation(program, "_gr_modelView"), false, eye);
                glUniformMatrix4fv(glGetUniformLocation(program, "_gr_projection"), false, eye);
                glUniform1i(glGetUniformLocation(program, "_gr_drawBase"), -1);
                glUniform1i(glGetUniformLocation(program, "_gemrender_bones"), 0);
                MeshArena.direct()
                        .bind(true, recordBuffer, 1, 0L);
                glEnable(GL_RASTERIZER_DISCARD);
                glBeginTransformFeedback(GL_TRIANGLES);
                glDrawElementsInstancedBaseVertexBaseInstance(GL_TRIANGLES, 3, GL_UNSIGNED_INT,
                        (long) mesh.firstIndex() * 4L, 1, mesh.firstVertex(), 2);
                glEndTransformFeedback();
                glDisable(GL_RASTERIZER_DISCARD);
                assertThat(glGetError()).isEqualTo(GL_NO_ERROR);
                glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER, 0L, out);

                float[][] positions = {{0, 0}, {1, 0}, {0, 1}};
                float[][] uvs = {{0, 0}, {1, 0}, {0, 1}};
                for (int v = 0; v < 3; v++) {
                    int at = v * WORDS * 4;
                    assertThat(out.getFloat(at)).isCloseTo(positions[v][0] + 0.25f, within(1e-6f));
                    assertThat(out.getFloat(at + 4)).isCloseTo(positions[v][1] - 0.5f, within(1e-6f));
                    assertThat(out.getFloat(at + 8)).isCloseTo(0.125f, within(1e-6f));
                    assertThat(out.getFloat(at + 16)).as("u").isCloseTo(0.125f + (uvs[v][0] * uvScale + 0.5f) * 0.5f,
                            within(1e-6f));
                    assertThat(out.getFloat(at + 20)).as("v").isCloseTo(0.25f + (uvs[v][1] * uvScale + 0.25f) * 0.25f,
                            within(1e-6f));
                    assertThat(out.getFloat(at + 24)).isCloseTo((0xA0 + 8.0f) / 256.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 28)).isCloseTo((0xF0 + 8.0f) / 256.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 32)).as("r").isCloseTo(1.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 36)).as("g").isCloseTo(0x40 / 255.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 40)).as("b").isCloseTo(0x20 / 255.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 44)).as("a").isCloseTo(0x80 / 255.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 48)).isCloseTo(3.5f / 16.0f, within(1e-6f));
                    assertThat(out.getFloat(at + 52)).isCloseTo(10.5f / 16.0f, within(1e-6f));
                    assertThat(out.getInt(at + 56)).as("array").isEqualTo(3);
                    assertThat(out.getFloat(at + 60)).as("layer").isEqualTo(5.0f);
                }
            } finally {
                MemoryUtil.memFree(out);
                glUseProgram(0);
                glDeleteProgram(program);
                glDeleteBuffers(new int[] {recordBuffer, boneBuffer, capture});
                glDeleteTextures(bones);
                mesh.delete();
                padding.delete();
            }
        }
    }
}
