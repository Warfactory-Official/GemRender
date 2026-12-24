package com.wf.gemrender.gl;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.lwjgl.opengl.GL46C.*;

/** {@code skinned.vert} then a material's vertex stage, in Flywheel's order. */
@Tag("gl")
class VariantUvGlTest {
    private static final String STAND_INS = """
            #version 460 core
            vec4 flw_vertexPos;
            vec4 flw_vertexColor;
            vec2 flw_vertexTexCoord;
            ivec2 flw_vertexOverlay;
            vec2 flw_vertexLight;
            vec3 flw_vertexNormal;
            uint flw_vertexId;
            struct FlwInstance {
                vec4 color; uvec2 light; uint boneBase; uint morphBase; vec4 boneSphere; mat4 pose; vec2 uvOffset;
                uint jointUvBase; uint paint; float paintScale; uint paintReference; uint paintRestBase;
            };
            """;

    private static final String MAIN = """

            uniform vec2 offset;
            uniform bool perJoint;
            out vec2 sampled;
            void main() {
                FlwInstance i;
                i.color = vec4(1.0);
                i.light = uvec2(0u);
                i.boneBase = 0u;
                i.morphBase = 0u;
                i.pose = mat4(1.0);
                i.uvOffset = perJoint ? vec2(9.0) : offset;
                i.jointUvBase = perJoint ? 16u : 0xFFFFFFFFu;
                i.paint = 0xFFFFFFFFu;
                flw_vertexPos = vec4(0.0, 0.0, 0.0, 1.0);
                flw_vertexNormal = vec3(0.0, 1.0, 0.0);
                flw_vertexColor = vec4(1.0, 0.0, 0.0, 0.0);
                flw_vertexLight = vec2(0.0);
                flw_vertexOverlay = ivec2(0);
                flw_vertexId = 0u;
                flw_vertexTexCoord = vec2(0.25, 0.5);
                flw_instanceVertex(i);
                flw_materialVertex();
                sampled = flw_vertexTexCoord;
                gl_Position = flw_vertexPos;
            }
            """;

    @ParameterizedTest
    @CsvSource({"false, 0.5, 0.125, 0.75, 0.625", "false, 4.5, 0.125, 0.625, 0.375", "true, 0.5, 0.125, 0.25, 0.5",
            "true, 4.5, 0.125, 0.25, 0.5"})
    void variantOffset(boolean offSheet, float u, float v, float expectedU, float expectedV) {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            String skinned = ShaderSources.inlined("instance/skinned.vert");
            String material = offSheet ? ShaderSources.read("assets/gemrender/flywheel/material/off_sheet.vert")
                    : "void flw_materialVertex() {}";
            int shader = glCreateShader(GL_VERTEX_SHADER);
            glShaderSource(shader, STAND_INS + skinned + '\n' + material + MAIN);
            glCompileShader(shader);
            assertThat(glGetShaderi(shader, GL_COMPILE_STATUS)).as(glGetShaderInfoLog(shader)).isEqualTo(GL_TRUE);
            int program = glCreateProgram();
            glAttachShader(program, shader);
            glTransformFeedbackVaryings(program, "sampled", GL_INTERLEAVED_ATTRIBS);
            glLinkProgram(program);
            assertThat(glGetProgrami(program, GL_LINK_STATUS)).as(glGetProgramInfoLog(program)).isEqualTo(GL_TRUE);

            float[] bones = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, u, v};
            int boneBuffer = glGenBuffers();
            glBindBuffer(GL_TEXTURE_BUFFER, boneBuffer);
            glBufferData(GL_TEXTURE_BUFFER, bones, GL_STATIC_DRAW);
            int boneTexture = glGenTextures();
            glBindTexture(GL_TEXTURE_BUFFER, boneTexture);
            glTexBuffer(GL_TEXTURE_BUFFER, GL_R32F, boneBuffer);
            int capture = glGenBuffers();
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, capture);
            glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER, 8L, GL_STREAM_READ);
            int vao = glGenVertexArrays();
            glBindVertexArray(vao);
            glUseProgram(program);
            glUniform2f(glGetUniformLocation(program, "offset"), u, v);
            glEnable(GL_RASTERIZER_DISCARD);
            for (int perJoint = 0; perJoint < 2; perJoint++) {
                glUniform1i(glGetUniformLocation(program, "perJoint"), perJoint);
                glBeginTransformFeedback(GL_POINTS);
                glDrawArrays(GL_POINTS, 0, 1);
                glEndTransformFeedback();
                float[] out = new float[2];
                glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER, 0L, out);
                assertThat(out[0]).isCloseTo(expectedU, within(1e-6f));
                assertThat(out[1]).isCloseTo(expectedV, within(1e-6f));
            }
            glDisable(GL_RASTERIZER_DISCARD);
            assertThat(glGetError()).isEqualTo(GL_NO_ERROR);
            glUseProgram(0);
            glDeleteProgram(program);
            glDeleteShader(shader);
            glDeleteBuffers(new int[]{boneBuffer, capture});
            glDeleteTextures(boneTexture);
            glDeleteVertexArrays(vao);
        }
    }
}
