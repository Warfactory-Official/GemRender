package com.wf.gemrender.gl;

import static org.lwjgl.opengl.GL46C.*;

/** Buffer / image / program bindings a compute pass may disturb: seeded non-default, compared after. */
public final class GlBindings implements AutoCloseable {
	/** SSBO indices compared: Flywheel's 0..7 and GemRender's 8..18. */
	public static final int SSBO_INDICES = 19;
	public static final int IMAGE_UNITS = 2;

	private final int buffer;
	private final int texture;
	private final int program;

	private GlBindings(int buffer, int texture, int program) {
		this.buffer = buffer;
		this.texture = texture;
		this.program = program;
	}

	/**
	 * Every SSBO index bound to a distinct range of one buffer, image units at level 1 / layer 2 / RGBA8 / read-only,
	 * generic buffer targets and a program all non-zero.
	 */
	public static GlBindings seed() {
		int align = Math.max(4, glGetInteger(GL_SHADER_STORAGE_BUFFER_OFFSET_ALIGNMENT));
		int buffer = glGenBuffers();
		glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
		glBufferData(GL_COPY_WRITE_BUFFER, (long) align * (SSBO_INDICES + 2), GL_STATIC_DRAW);
		for (int i = 0; i < SSBO_INDICES; i++) {
			glBindBufferRange(GL_SHADER_STORAGE_BUFFER, i, buffer, (long) align * (i + 1), 16L + i * 4L);
		}
		int texture = glGenTextures();
		glBindTexture(GL_TEXTURE_2D_ARRAY, texture);
		glTexStorage3D(GL_TEXTURE_2D_ARRAY, 2, GL_RGBA8, 4, 4, 4);
		glBindTexture(GL_TEXTURE_2D_ARRAY, 0);
		for (int unit = 0; unit < IMAGE_UNITS; unit++) {
			glBindImageTexture(unit, texture, 1, false, 2, GL_READ_ONLY, GL_RGBA8);
		}
		glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffer);
		glBindBuffer(GL_COPY_READ_BUFFER, buffer);
		glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
		glBindBuffer(GL_ARRAY_BUFFER, buffer);
		glBindBuffer(GL_DRAW_INDIRECT_BUFFER, buffer);
		int shader = glCreateShader(GL_COMPUTE_SHADER);
		glShaderSource(shader, "#version 430\nlayout(local_size_x = 1) in;\nvoid main() {}\n");
		glCompileShader(shader);
		int program = glCreateProgram();
		glAttachShader(program, shader);
		glLinkProgram(program);
		glDeleteShader(shader);
		glUseProgram(program);
		return new GlBindings(buffer, texture, program);
	}

	public static long[] snapshot() {
		long[] out = new long[1 + SSBO_INDICES * 3 + IMAGE_UNITS * 6 + 5];
		int at = 0;
		out[at++] = glGetInteger(GL_CURRENT_PROGRAM);
		for (int i = 0; i < SSBO_INDICES; i++) {
			out[at++] = glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING, i);
			out[at++] = glGetInteger64i(GL_SHADER_STORAGE_BUFFER_START, i);
			out[at++] = glGetInteger64i(GL_SHADER_STORAGE_BUFFER_SIZE, i);
		}
		for (int unit = 0; unit < IMAGE_UNITS; unit++) {
			out[at++] = glGetIntegeri(GL_IMAGE_BINDING_NAME, unit);
			out[at++] = glGetIntegeri(GL_IMAGE_BINDING_LEVEL, unit);
			out[at++] = glGetIntegeri(GL_IMAGE_BINDING_LAYERED, unit);
			out[at++] = glGetIntegeri(GL_IMAGE_BINDING_LAYER, unit);
			out[at++] = glGetIntegeri(GL_IMAGE_BINDING_ACCESS, unit);
			out[at++] = glGetIntegeri(GL_IMAGE_BINDING_FORMAT, unit);
		}
		out[at++] = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
		out[at++] = glGetInteger(GL_COPY_READ_BUFFER_BINDING);
		out[at++] = glGetInteger(GL_COPY_WRITE_BUFFER_BINDING);
		out[at++] = glGetInteger(GL_ARRAY_BUFFER_BINDING);
		out[at] = glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);
		return out;
	}

	/** First differing entry, named; null => equal. */
	public static String diff(long[] before, long[] after) {
		for (int i = 0; i < before.length; i++) {
			if (before[i] != after[i]) {
				return "entry " + i + " (" + name(i) + "): " + before[i] + " -> " + after[i];
			}
		}
		return null;
	}

	private static String name(int i) {
		if (i == 0) {
			return "program";
		}
		i--;
		if (i < SSBO_INDICES * 3) {
			return "ssbo " + i / 3 + " " + new String[] {"buffer", "start", "size"}[i % 3];
		}
		i -= SSBO_INDICES * 3;
		if (i < IMAGE_UNITS * 6) {
			return "image " + i / 6 + " " + new String[] {"name", "level", "layered", "layer", "access", "format"}[i % 6];
		}
		i -= IMAGE_UNITS * 6;
		return new String[] {"generic ssbo", "copy read", "copy write", "array", "draw indirect"}[i];
	}

	@Override
	public void close() {
		glUseProgram(0);
		glDeleteProgram(program);
		glDeleteTextures(texture);
		glDeleteBuffers(buffer);
	}
}
