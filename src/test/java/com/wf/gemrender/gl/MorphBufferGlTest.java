package com.wf.gemrender.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.render.MorphBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.GL_TEXTURE0;
import static org.lwjgl.opengl.GL46C.GL_TEXTURE_BUFFER_DATA_STORE_BINDING;
import static org.lwjgl.opengl.GL46C.GL_TEXTURE_BUFFER;
import static org.lwjgl.opengl.GL46C.glActiveTexture;
import static org.lwjgl.opengl.GL46C.glBindBuffer;
import static org.lwjgl.opengl.GL46C.glBindTexture;
import static org.lwjgl.opengl.GL46C.glGetBufferSubData;
import static org.lwjgl.opengl.GL46C.glGetTexLevelParameteri;

@Tag("gl")
class MorphBufferGlTest {

	private static float[] block(int length, float seed) {
		float[] out = new float[length];
		for (int i = 0; i < length; i++) {
			out[i] = seed + i;
		}
		return out;
	}

	/** First {@code count} floats of the buffer the morph texture samples. */
	private static float[] resident(MorphBuffer buffer, int count) {
		glActiveTexture(GL_TEXTURE0 + MorphBuffer.TEXTURE_UNIT);
		glBindTexture(GL_TEXTURE_BUFFER, buffer.textureId());
		int store = glGetTexLevelParameteri(GL_TEXTURE_BUFFER, 0, GL_TEXTURE_BUFFER_DATA_STORE_BINDING);
		float[] out = new float[count];
		glBindBuffer(GL_TEXTURE_BUFFER, store);
		glGetBufferSubData(GL_TEXTURE_BUFFER, 0L, out);
		glBindBuffer(GL_TEXTURE_BUFFER, 0);
		return out;
	}

	private static float[] concat(float[]... parts) {
		int n = 0;
		for (float[] p : parts) {
			n += p.length;
		}
		float[] out = new float[n];
		int at = 0;
		for (float[] p : parts) {
			System.arraycopy(p, 0, out, at, p.length);
			at += p.length;
		}
		return out;
	}

	@Test
	@DisplayName("appended blocks and a grown buffer keep every earlier block; reset starts over")
	void appendsGrowsAndResets() {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			if (!RenderSystem.isOnRenderThread()) {
				RenderSystem.initRenderThread();
			}
			MorphBuffer buffer = MorphBuffer.getInstance();
			buffer.delete();
			try {
				float[] a = block(3000, 0.0f);
				float[] b = block(5000, 10_000.0f);
				float[] c = block(100, 20_000.0f);

				assertThat(buffer.register(a)).isZero();
				buffer.uploadAndBind();
				assertThat(resident(buffer, 3000)).containsExactly(a);

				assertThat(buffer.register(b)).isEqualTo(3000);
				buffer.uploadAndBind();
				assertThat(resident(buffer, 8000)).containsExactly(concat(a, b));

				assertThat(buffer.register(c)).isEqualTo(8000);
				buffer.uploadAndBind();
				assertThat(resident(buffer, 8100)).containsExactly(concat(a, b, c));

				buffer.reset();
				float[] d = block(50, 30_000.0f);
				assertThat(buffer.register(d)).isZero();
				buffer.uploadAndBind();
				assertThat(resident(buffer, 50)).containsExactly(d);
			} finally {
				buffer.delete();
			}
		}
	}
}
