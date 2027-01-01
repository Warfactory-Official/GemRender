package com.wf.gemrender.gl;

import org.lwjgl.opengl.GL46C;

import static org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MAJOR;
import static org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MINOR;
import static org.lwjgl.glfw.GLFW.GLFW_OPENGL_CORE_PROFILE;
import static org.lwjgl.glfw.GLFW.GLFW_OPENGL_PROFILE;
import static org.lwjgl.glfw.GLFW.GLFW_VISIBLE;
import static org.lwjgl.glfw.GLFW.glfwCreateWindow;
import static org.lwjgl.glfw.GLFW.glfwDestroyWindow;
import static org.lwjgl.glfw.GLFW.glfwInit;
import static org.lwjgl.glfw.GLFW.glfwMakeContextCurrent;
import static org.lwjgl.glfw.GLFW.glfwTerminate;
import static org.lwjgl.glfw.GLFW.glfwWindowHint;
import static org.lwjgl.opengl.GL46C.GL_COMPILE_STATUS;
import static org.lwjgl.opengl.GL46C.GL_COMPUTE_SHADER;
import static org.lwjgl.opengl.GL46C.GL_LINK_STATUS;
import static org.lwjgl.opengl.GL46C.GL_RENDERER;
import static org.lwjgl.opengl.GL46C.GL_TRUE;
import static org.lwjgl.opengl.GL46C.GL_VERSION;
import static org.lwjgl.opengl.GL46C.glAttachShader;
import static org.lwjgl.opengl.GL46C.glCompileShader;
import static org.lwjgl.opengl.GL46C.glCreateProgram;
import static org.lwjgl.opengl.GL46C.glCreateShader;
import static org.lwjgl.opengl.GL46C.glDeleteShader;
import static org.lwjgl.opengl.GL46C.glGetProgramInfoLog;
import static org.lwjgl.opengl.GL46C.glGetProgrami;
import static org.lwjgl.opengl.GL46C.glGetShaderInfoLog;
import static org.lwjgl.opengl.GL46C.glGetShaderi;
import static org.lwjgl.opengl.GL46C.glGetString;
import static org.lwjgl.opengl.GL46C.glGetUniformLocation;
import static org.lwjgl.opengl.GL46C.glLinkProgram;
import static org.lwjgl.opengl.GL46C.glShaderSource;
import static org.lwjgl.opengl.GL46C.glUniform1i;

import org.junit.jupiter.api.Assumptions;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

public final class HeadlessGl implements AutoCloseable {
	private final long window;

	private HeadlessGl(long window) {
		this.window = window;
	}

	public static HeadlessGl createOrSkip() {
		Assumptions.assumeTrue(glfwInit(), "GLFW could not initialise; no display or no GPU");

		glfwWindowHint(GLFW_VISIBLE, GLFW.GLFW_FALSE);
		glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4);
		glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 6);
		glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);

		long window = glfwCreateWindow(1, 1, "gemrender-test", MemoryUtil.NULL, MemoryUtil.NULL);
		if (window == MemoryUtil.NULL) {
			glfwTerminate();
			Assumptions.abort("No OpenGL 4.6 core context available on this machine");
		}

		glfwMakeContextCurrent(window);
		GL.createCapabilities();

		System.out.println("[gemrender] GL context: " + glGetString(GL_RENDERER) + " / " + glGetString(GL_VERSION));
		return new HeadlessGl(window);
	}

	public long window() {
		return window;
	}

	public int computeProgram(String source) {
		int shader = glCreateShader(GL_COMPUTE_SHADER);
		glShaderSource(shader, source);
		glCompileShader(shader);

		if (glGetShaderi(shader, GL_COMPILE_STATUS) != GL_TRUE) {
			String log = glGetShaderInfoLog(shader);
			glDeleteShader(shader);
			throw new AssertionError("Compute shader failed to compile:\n" + log + "\n--- source ---\n"
					+ numberLines(source));
		}

		int program = glCreateProgram();
		glAttachShader(program, shader);
		glLinkProgram(program);
		glDeleteShader(shader);

		if (glGetProgrami(program, GL_LINK_STATUS) != GL_TRUE) {
			throw new AssertionError("Compute program failed to link:\n" + glGetProgramInfoLog(program));
		}
		return program;
	}

	private static String numberLines(String source) {
		String[] lines = source.split("\n", -1);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < lines.length; i++) {
			sb.append(String.format("%4d | %s%n", i + 1, lines[i]));
		}
		return sb.toString();
	}

	public static void samplerUnit(int program, String name, int unit) {
		glUniform1i(glGetUniformLocation(program, name), unit);
	}

	/**
	 * Every active sampler still on unit 0 except {@code keep} -> its own empty unit (from 24): unassigned samplers alias
	 * unit 0 => two types on one unit => GL_INVALID_OPERATION on draw. Program in use.
	 */
	public static void spareSamplers(int program, String keep) {
		int spare = 24;
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			java.nio.IntBuffer size = stack.mallocInt(1);
			java.nio.IntBuffer type = stack.mallocInt(1);
			for (int i = 0, n = glGetProgrami(program, GL46C.GL_ACTIVE_UNIFORMS); i < n; i++) {
				String name = GL46C.glGetActiveUniform(program, i, size, type);
				int location = glGetUniformLocation(program, name);
				if (!name.equals(keep) && isSampler(type.get(0)) && GL46C.glGetUniformi(program, location) == 0) {
					glUniform1i(location, spare++);
				}
			}
		}
	}

	private static boolean isSampler(int type) {
		return switch (type) {
			case GL46C.GL_SAMPLER_1D, GL46C.GL_SAMPLER_2D, GL46C.GL_SAMPLER_3D, GL46C.GL_SAMPLER_CUBE, GL46C.GL_SAMPLER_2D_SHADOW, GL46C.GL_SAMPLER_2D_ARRAY,
				 GL46C.GL_SAMPLER_BUFFER, GL46C.GL_INT_SAMPLER_BUFFER, GL46C.GL_UNSIGNED_INT_SAMPLER_BUFFER, GL46C.GL_INT_SAMPLER_2D,
				 GL46C.GL_UNSIGNED_INT_SAMPLER_2D, GL46C.GL_SAMPLER_2D_MULTISAMPLE -> true;
			default -> false;
		};
	}

	@Override
	public void close() {
		glfwMakeContextCurrent(MemoryUtil.NULL);
		glfwDestroyWindow(window);
		glfwTerminate();
	}
}
