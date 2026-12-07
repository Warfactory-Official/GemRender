package com.wf.gemrender.gl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

import java.nio.FloatBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

/** The shipped bloom shaders chained as {@code Bloom} chains them, on one bright emission texel. */
@Tag("gl")
class BloomGlTest {

	private static final int N = 64;

	private static final int LEVELS = 4;

	private static final float INTENSITY = 0.6f;

	private static int program(String vert, String frag) {
		int v = shader(GL_VERTEX_SHADER, "#version 420 core\n" + ShaderSources.read("assets/gemrender/shaders/" + vert));
		int f = shader(GL_FRAGMENT_SHADER, "#version 420 core\n" + ShaderSources.read("assets/gemrender/shaders/" + frag));
		int p = glCreateProgram();
		glAttachShader(p, v);
		glAttachShader(p, f);
		glLinkProgram(p);
		assertThat(glGetProgrami(p, GL_LINK_STATUS)).as(frag + ": " + glGetProgramInfoLog(p)).isEqualTo(GL_TRUE);
		return p;
	}

	private static int shader(int type, String source) {
		int s = glCreateShader(type);
		glShaderSource(s, source);
		glCompileShader(s);
		assertThat(glGetShaderi(s, GL_COMPILE_STATUS)).as(glGetShaderInfoLog(s)).isEqualTo(GL_TRUE);
		return s;
	}

	private static int texture(int w, int h, int format, int filter, FloatBuffer data) {
		int t = glGenTextures();
		glBindTexture(GL_TEXTURE_2D, t);
		glTexImage2D(GL_TEXTURE_2D, 0, format, w, h, 0, GL_RGBA, GL_FLOAT, data);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		return t;
	}

	private static int fbo(int texture) {
		int f = glGenFramebuffers();
		glBindFramebuffer(GL_FRAMEBUFFER, f);
		glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
		assertThat(glCheckFramebufferStatus(GL_FRAMEBUFFER)).isEqualTo(GL_FRAMEBUFFER_COMPLETE);
		return f;
	}

	private static void bind(int unit, int texture) {
		glActiveTexture(GL_TEXTURE0 + unit);
		glBindTexture(GL_TEXTURE_2D, texture);
	}

	@Test
	@DisplayName("one hot texel blooms into a smooth, finite halo that decays with distance")
	void haloFromOneTexel() {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			FloatBuffer emission = MemoryUtil.memCallocFloat(N * N * 4);
			emission.put((N / 2 * N + N / 2) * 4, 100f).put((N / 2 * N + N / 2) * 4 + 1, 60f)
					.put((N / 2 * N + N / 2) * 4 + 2, 10f);
			int full = texture(N, N, GL_RGBA32F, GL_NEAREST, emission);
			MemoryUtil.memFree(emission);
			int reduced = texture(1, 1, GL_RGBA32F, GL_NEAREST, null);

			int[] tex = new int[LEVELS];
			int[] fbo = new int[LEVELS];
			int[] size = new int[LEVELS];
			int s = N;
			for (int i = 0; i < LEVELS; i++) {
				s /= 2;
				size[i] = s;
				tex[i] = texture(s, s, GL_RGBA16F, GL_LINEAR, null);
				fbo[i] = fbo(tex[i]);
			}
			int target = texture(N, N, GL_RGBA32F, GL_NEAREST, null);
			int targetFbo = fbo(target);
			glBindFramebuffer(GL_FRAMEBUFFER, targetFbo);
			glClearColor(0f, 0f, 0f, 0f);
			glClear(GL_COLOR_BUFFER_BIT);

			int vao = glGenVertexArrays();
			glBindVertexArray(vao);
			glDisable(GL_BLEND);
			glDisable(GL_DEPTH_TEST);

			int prefilter = program("water_split.vert", "bloom_down0.frag");
			glUseProgram(prefilter);
			glUniform1i(glGetUniformLocation(prefilter, "_gr_full"), 0);
			glUniform1i(glGetUniformLocation(prefilter, "_gr_reduced"), 1);
			glUniform1i(glGetUniformLocation(prefilter, "_gr_factor"), 0);
			glBindFramebuffer(GL_FRAMEBUFFER, fbo[0]);
			glViewport(0, 0, size[0], size[0]);
			bind(0, full);
			bind(1, reduced);
			glDrawArrays(GL_TRIANGLES, 0, 3);

			int down = program("water_split.vert", "bloom_down.frag");
			glUseProgram(down);
			glUniform1i(glGetUniformLocation(down, "_gr_src"), 0);
			for (int i = 1; i < LEVELS; i++) {
				glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
				glViewport(0, 0, size[i], size[i]);
				bind(0, tex[i - 1]);
				glDrawArrays(GL_TRIANGLES, 0, 3);
			}

			int up = program("water_split.vert", "bloom_up.frag");
			glUseProgram(up);
			glUniform1i(glGetUniformLocation(up, "_gr_src"), 0);
			glEnable(GL_BLEND);
			glBlendFunc(GL_ONE, GL_ONE);
			glUniform1f(glGetUniformLocation(up, "_gr_scale"), 1f);
			for (int i = LEVELS - 2; i >= 0; i--) {
				glBindFramebuffer(GL_FRAMEBUFFER, fbo[i]);
				glViewport(0, 0, size[i], size[i]);
				glUniform2f(glGetUniformLocation(up, "_gr_dst"), size[i], size[i]);
				bind(0, tex[i + 1]);
				glDrawArrays(GL_TRIANGLES, 0, 3);
			}
			glBindFramebuffer(GL_FRAMEBUFFER, targetFbo);
			glViewport(0, 0, N, N);
			glUniform2f(glGetUniformLocation(up, "_gr_dst"), N, N);
			glUniform1f(glGetUniformLocation(up, "_gr_scale"), INTENSITY);
			bind(0, tex[0]);
			glDrawArrays(GL_TRIANGLES, 0, 3);

			FloatBuffer out = MemoryUtil.memAllocFloat(N * N * 4);
			glBindTexture(GL_TEXTURE_2D, target);
			glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_FLOAT, out);
			try {
				float[] red = new float[N * N];
				double sum = 0;
				for (int i = 0; i < N * N; i++) {
					red[i] = out.get(i * 4);
					assertThat(Float.isFinite(red[i])).as("texel " + i).isTrue();
					assertThat(red[i]).isGreaterThanOrEqualTo(0f);
					sum += red[i];
				}
				float centre = red[N / 2 * N + N / 2];
				float near = red[N / 2 * N + N / 2 + 6];
				float mid = red[N / 2 * N + N / 2 + 16];
				float far = red[2 * N + 2];
				assertThat(centre).as("centre").isGreaterThan(0f);
				assertThat(near).as("spreads 6 texels out").isGreaterThan(0f);
				assertThat(centre).isGreaterThan(near);
				assertThat(near).isGreaterThan(mid);
				assertThat(mid).as("still lit 16 texels out").isGreaterThan(0f);
				assertThat(far).as("corner").isLessThan(centre * 0.01f);
				// Prefilter keeps ~1/16 of the texel per 4x4 block set, upsample tents sum to 1: finite, non-trivial energy.
				assertThat(sum).as("energy").isBetween(100.0 * INTENSITY * 0.05, 100.0 * INTENSITY * 20);
			} finally {
				MemoryUtil.memFree(out);
			}
		}
	}
}
