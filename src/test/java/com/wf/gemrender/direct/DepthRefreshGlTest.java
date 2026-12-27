package com.wf.gemrender.direct;

import com.wf.gemrender.gl.HeadlessGl;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

@Tag("gl")
class DepthRefreshGlTest {
	private static final int WIDTH = 143, HEIGHT = 81;

	@Test
	void depthAndStencilStayAsTheyWere() {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			for (int format : new int[] { GL_DEPTH_COMPONENT, GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT32F, GL_DEPTH24_STENCIL8, GL_DEPTH32F_STENCIL8 }) {
				boolean stencil = format == GL_DEPTH24_STENCIL8 || format == GL_DEPTH32F_STENCIL8;
				int depth = glGenTextures();
				glBindTexture(GL_TEXTURE_2D, depth);
				if (format == GL_DEPTH_COMPONENT) {
					glTexImage2D(GL_TEXTURE_2D, 0, format, WIDTH, HEIGHT, 0, GL_DEPTH_COMPONENT, GL_FLOAT, 0L);
				} else {
					glTexStorage2D(GL_TEXTURE_2D, 1, format, WIDTH, HEIGHT);
				}
				int target = glCreateFramebuffers();
				glNamedFramebufferTexture(target, stencil ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT, depth, 0);
				glNamedFramebufferDrawBuffer(target, GL_NONE);
				glNamedFramebufferReadBuffer(target, GL_NONE);
				glBindFramebuffer(GL_FRAMEBUFFER, target);
				glEnable(GL_SCISSOR_TEST);
				for (int x = 0; x < WIDTH; x++) {
					glScissor(x, 0, 1, HEIGHT);
					glClearDepth((x + 1.0) / (WIDTH + 1));
					glClearStencil(x);
					glClear(GL_DEPTH_BUFFER_BIT | (stencil ? GL_STENCIL_BUFFER_BIT : 0));
				}
				float[] before = read();

				DepthRefresh.refresh(target);

				assertThat(glGetError()).as("0x%x", format).isEqualTo(GL_NO_ERROR);
				assertThat(glIsEnabled(GL_SCISSOR_TEST)).isTrue();
				assertThat(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)).isEqualTo(target);
				assertThat(before[WIDTH - 1]).isGreaterThan(before[0]);
				assertThat(read()).as("0x%x", format).isEqualTo(before);
				if (stencil) {
					int[] value = new int[1];
					glReadPixels(77, 5, 1, 1, GL_STENCIL_INDEX, GL_UNSIGNED_INT, value);
					assertThat(value[0]).isEqualTo(77);
				}
				glDisable(GL_SCISSOR_TEST);
				glBindFramebuffer(GL_FRAMEBUFFER, 0);
				glDeleteFramebuffers(target);
				glDeleteTextures(depth);
			}
		}
	}

	private static float[] read() {
		float[] depths = new float[WIDTH * HEIGHT];
		glReadPixels(0, 0, WIDTH, HEIGHT, GL_DEPTH_COMPONENT, GL_FLOAT, depths);
		return depths;
	}
}
