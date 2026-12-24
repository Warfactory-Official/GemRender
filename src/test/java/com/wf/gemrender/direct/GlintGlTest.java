package com.wf.gemrender.direct;

import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gl.ShaderSources;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

/** {@code direct.frag} glint branch: glint texel * strength where the base texel survives its cutoff, else nothing. */
@Tag("gl")
class GlintGlTest {
    private static final int SIZE = 8;

    private static final String VERTEX = """
            #version 330 core
            layout(location = 0) in vec2 p;
            out vec3 _gr_posedPos;
            out vec2 _gr_texCoord;
            out vec2 _gr_lightCoord;
            out vec4 _gr_tint;
            out vec3 _gr_shadeNormal;
            out vec2 _gr_overlayCoord;
            out vec3 _gr_paintCoord;
            flat out int _gr_paintLayer;
            flat out int _gr_paintReference;
            out vec2 _gr_glintCoord;
            void main() {
                gl_Position = vec4(p, 0.0, 1.0);
                _gr_posedPos = vec3(0.0);
                _gr_texCoord = p * 0.5 + 0.5;
                _gr_lightCoord = vec2(-1.0);
                _gr_tint = vec4(1.0);
                _gr_shadeNormal = vec3(0.0, 1.0, 0.0);
                _gr_overlayCoord = vec2(0.0);
                _gr_paintCoord = vec3(0.0);
                _gr_paintLayer = -1;
                _gr_paintReference = 0;
                _gr_glintCoord = p * 0.5 + 0.5;
            }
            """;

    private static int program() {
        String fragment = "#version 330 core\n" + ShaderSources.read("assets/gemrender/flywheel/paint_pack.glsl")
                + ShaderSources.read("assets/gemrender/flywheel/paint.glsl")
                .replaceAll("(?m)^#include .*$", "")
                + ShaderSources.read("assets/gemrender/shaders/direct.frag");
        int program = glCreateProgram();
        for (int[] stage : new int[][]{{GL_VERTEX_SHADER, 0}, {GL_FRAGMENT_SHADER, 1}}) {
            int shader = glCreateShader(stage[0]);
            glShaderSource(shader, stage[1] == 0 ? VERTEX : fragment);
            glCompileShader(shader);
            assertThat(glGetShaderi(shader, GL_COMPILE_STATUS)).as(glGetShaderInfoLog(shader))
                    .isEqualTo(GL_TRUE);
            glAttachShader(program, shader);
            glDeleteShader(shader);
        }
        glLinkProgram(program);
        assertThat(glGetProgrami(program, GL_LINK_STATUS)).as(glGetProgramInfoLog(program))
                .isEqualTo(GL_TRUE);
        return program;
    }

    private static int texture(int width, int height, int[] rgba) {
        int texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        ByteBuffer pixels = MemoryUtil.memAlloc(width * height * 4);
        for (int i = 0; i < width * height; i++) {
            pixels.putInt(i * 4, rgba[i % rgba.length]);
        }
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        MemoryUtil.memFree(pixels);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        return texture;
    }

    /** Draws the quad into a cleared target, returns RGBA8 pixels (row 0 = bottom). */
    private static int[] draw(int program, boolean glint) {
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "_gr_glint"), glint ? 1 : 0);
        glUniform1f(glGetUniformLocation(program, "_gr_glintAlpha"), 0.5f);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            glUniformMatrix4fv(glGetUniformLocation(program, "_gr_glintMatrix"), false,
                    new Matrix4f().get(stack.mallocFloat(16)));
        }
        glClearColor(0, 0, 0, 0);
        glClear(GL_COLOR_BUFFER_BIT);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        ByteBuffer out = MemoryUtil.memAlloc(SIZE * SIZE * 4);
        glReadPixels(0, 0, SIZE, SIZE, GL_RGBA, GL_UNSIGNED_BYTE, out);
        int[] pixels = new int[SIZE * SIZE];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = out.getInt(i * 4);
        }
        MemoryUtil.memFree(out);
        return pixels;
    }

    @Test
    void glintOverCoveredTexelsOnly() {
        try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
            int program = program();
            glUseProgram(program);
            String[] samplers = {"_gr_atlas", "_gr_lightmap", "_gr_overlayTex", "_gr_sceneDepth", "_gemrender_paint",
                    "_gr_glintTex", "_gemrender_bones", "_gemrender_morphs"};
            for (int unit = 0; unit < samplers.length; unit++) {
                glUniform1i(glGetUniformLocation(program, samplers[unit]), unit);
            }
            glUniform1f(glGetUniformLocation(program, "_gr_alphaCutoff"), 0.1f);

            // Atlas 2x1, little-endian ABGR ints: left grey opaque, right transparent.
            glActiveTexture(GL_TEXTURE0);
            int atlas = texture(2, 1, new int[]{0xFF404040, 0x00404040});
            glActiveTexture(GL_TEXTURE5);
            int glintTex = texture(1, 1, new int[]{0xFFFE80FE});
            glActiveTexture(GL_TEXTURE0);

            int target = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, target);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, SIZE, SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
            int fbo = glGenFramebuffers();
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0);
            glViewport(0, 0, SIZE, SIZE);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, atlas);

            int vao = glGenVertexArrays();
            glBindVertexArray(vao);
            int vbo = glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBufferData(GL_ARRAY_BUFFER, new float[]{-1, -1, 1, -1, -1, 1, 1, 1}, GL_STATIC_DRAW);
            glEnableVertexAttribArray(0);
            glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0);

            int[] glint = draw(program, true);
            int[] base = draw(program, false);
            glUniform4f(glGetUniformLocation(program, "_gr_fog"), -2, -1, 0, 1);
            glUniform4f(glGetUniformLocation(program, "_gr_fogColour"), 0, 0, 1, 1);
            int[] foggedGlint = draw(program, true);
            int[] fogged = draw(program, false);
            glUniform4f(glGetUniformLocation(program, "_gr_fog"), 1.0e6f, 2.0e6f, 1, 1);
            assertThat(draw(program, false)).as("nearer than the fog").isEqualTo(base);
            assertThat(glGetError()).isEqualTo(GL_NO_ERROR);

            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    int at = y * SIZE + x;
                    if (x < SIZE / 2) {
                        // glint (254, 128, 254) * 0.5, alpha = glint alpha
                        assertThat(glint[at]).as("covered %d,%d", x, y)
                                .isEqualTo(0xFF7F_407F);
                        assertThat(base[at]).as("base %d,%d", x, y)
                                .isEqualTo(0xFF40_4040);
                        assertThat(fogged[at]).as("fog %d,%d", x, y)
                                .isEqualTo(0xFFFF_0000);
                        assertThat(foggedGlint[at] & 0xFFFFFF).as("fogged glint %d,%d", x, y)
                                .isZero();
                    } else {
                        assertThat(glint[at]).as("cut %d,%d", x, y)
                                .isZero();
                    }
                }
            }
            glDeleteFramebuffers(fbo);
            glDeleteTextures(new int[]{atlas, glintTex, target});
            glDeleteBuffers(vbo);
            glDeleteVertexArrays(vao);
            glDeleteProgram(program);
        }
    }
}
