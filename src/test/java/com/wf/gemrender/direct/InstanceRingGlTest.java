package com.wf.gemrender.direct;

import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.texture.SpriteUv;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

@Tag("gl")
class InstanceRingGlTest {
	private static final int STRIDE = ResidentMesh.INSTANCE_STRIDE;
	/** Captured per vertex: c0, c3, (bone, morph), (overlay, uv), paint. */
	private static final int CAPTURED_WORDS = 4 + 4 + 2 + 4 + 4;

	private static final String VERTEX = """
			#version 410 core
			layout(location = 0) in vec3 position;
			layout(location = 6) in vec4 c0;
			layout(location = 9) in vec4 c3;
			layout(location = 10) in uint bone;
			layout(location = 11) in uint morph;
			layout(location = 14) in vec4 overlayUv;
			layout(location = 15) in vec4 paint;
			out vec4 oC0;
			out vec4 oC3;
			flat out uvec2 oIds;
			out vec4 oOverlayUv;
			out vec4 oPaint;
			void main() {
			    oC0 = c0;
			    oC3 = c3;
			    oIds = uvec2(bone, morph);
			    oOverlayUv = overlayUv;
			    oPaint = paint;
			    gl_Position = vec4(position, 1.0);
			}
			""";

	/** Word {@code w} of record {@code id}: float {@code id * 32 + w}; words 16, 17 = ints. */
	private static float word(int id, int w) {
		return id * 32 + w;
	}

	private static int program() {
		int shader = glCreateShader(GL_VERTEX_SHADER);
		glShaderSource(shader, VERTEX);
		glCompileShader(shader);
		assertThat(glGetShaderi(shader, GL_COMPILE_STATUS)).as(glGetShaderInfoLog(shader)).isEqualTo(GL_TRUE);
		int program = glCreateProgram();
		glAttachShader(program, shader);
		glTransformFeedbackVaryings(program, new CharSequence[] { "oC0", "oC3", "oIds", "oOverlayUv", "oPaint" },
				GL_INTERLEAVED_ATTRIBS);
		glLinkProgram(program);
		glDeleteShader(shader);
		assertThat(glGetProgrami(program, GL_LINK_STATUS)).as(glGetProgramInfoLog(program)).isEqualTo(GL_TRUE);
		return program;
	}

	private static MeshGeometry triangle() {
		return MeshGeometry.of(new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 }, new float[] { 0, 0, 1, 0, 0, 1, 0, 0, 1 },
				new float[] { 0, 0, 1, 0, 0, 1 }, new int[] { 0, 1, 2 }, VertexSkinning.rigid(3, 0),
				SpriteUv.IDENTITY, 0);
	}

	/**
	 * Flushes of 1..3 draws through a 4-instance-segment ring: oversize flushes grow it, the rest wrap it. Every draw
	 * must read back exactly its own records, from both VAOs (guest re-points at a new generation too).
	 */
	@ParameterizedTest(name = "persistent={0} baseInstance={1}")
	@CsvSource({ "true,true", "true,false", "false,true", "false,false" })
	void everyDrawReadsItsOwnRecords(boolean persistent, boolean baseInstance) {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			MeshArena.forget();
			InstanceRing ring = new InstanceRing(STRIDE, 4, persistent, baseInstance, false);
			ResidentMesh mesh = ResidentMesh.upload(triangle());
			int program = program();

			Random random = new Random(7);
			List<int[]> draws = new ArrayList<>();
			int nextId = 0;
			int totalInstances = 0;
			for (int d = 0; d < 1500; d++) {
				int count = d == 300 ? 40 : 1 + random.nextInt(d < 300 ? 4 : 9);
				draws.add(new int[] { nextId, count, random.nextInt(3) == 0 ? 1 : 0 });
				nextId += count;
				totalInstances += count;
			}

			int captureBytes = totalInstances * 3 * CAPTURED_WORDS * 4;
			int capture = glGenBuffers();
			glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, capture);
			glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER, captureBytes, GL_STREAM_READ);
			glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, capture);

			ByteBuffer records = MemoryUtil.memAlloc(64 * STRIDE);
			long written = 0;
			int generations = ring.generation();
			try {
				glUseProgram(program);
				glEnable(GL_RASTERIZER_DISCARD);
				glBeginTransformFeedback(GL_TRIANGLES);
				int d = 0;
				while (d < draws.size()) {
					if (d % 100 >= 97) {
						// A frame's end: lap-old fences signal, so the ring wraps instead of growing.
						glFinish();
					}
					int flushEnd = Math.min(draws.size(), d + 1 + random.nextInt(3));
					int bytes = 0;
					for (int f = d; f < flushEnd; f++) {
						bytes += draws.get(f)[1] * STRIDE;
					}
					ring.begin(bytes);
					int[] firsts = new int[flushEnd - d];
					for (int f = d; f < flushEnd; f++) {
						int[] draw = draws.get(f);
						long address = MemoryUtil.memAddress(records);
						for (int i = 0; i < draw[1]; i++) {
							int id = draw[0] + i;
							for (int w = 0; w < STRIDE / 4; w++) {
								long at = address + (long) i * STRIDE + w * 4L;
								if (w == 16 || w == 17) {
									MemoryUtil.memPutInt(at, id * 2 + w - 16);
								} else {
									MemoryUtil.memPutFloat(at, word(id, w));
								}
							}
						}
						firsts[f - d] = ring.write(address, draw[1] * STRIDE);
					}
					ring.commit();
					for (int f = d; f < flushEnd; f++) {
						int[] draw = draws.get(f);
						if (draw[2] == 1) {
							mesh.drawGuest(ring, firsts[f - d], draw[1]);
						} else {
							mesh.draw(ring, firsts[f - d], draw[1]);
						}
					}
					written += bytes;
					d = flushEnd;
				}
				glEndTransformFeedback();
				glDisable(GL_RASTERIZER_DISCARD);
				assertThat(glGetError()).isEqualTo(GL_NO_ERROR);
				assertThat(ring.generation()).as("an oversize batch grew the ring").isGreaterThan(generations);
				assertThat(written).as("the ring wrapped").isGreaterThan(ring.capacityBytes());

				IntBuffer out = MemoryUtil.memAllocInt(captureBytes / 4);
				try {
					glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER, 0L, out);
					int vertex = 0;
					for (int[] draw : draws) {
						for (int i = 0; i < draw[1]; i++) {
							int id = draw[0] + i;
							for (int corner = 0; corner < 3; corner++) {
								int base = vertex++ * CAPTURED_WORDS;
								for (int k = 0; k < 4; k++) {
									assertThat(Float.intBitsToFloat(out.get(base + k))).isEqualTo(word(id, k));
									assertThat(Float.intBitsToFloat(out.get(base + 4 + k))).isEqualTo(word(id, 12 + k));
									assertThat(Float.intBitsToFloat(out.get(base + 10 + k))).isEqualTo(word(id, 21 + k));
									if (draw[2] == 0) {
										assertThat(Float.intBitsToFloat(out.get(base + 14 + k)))
												.isEqualTo(word(id, 25 + k));
									}
								}
								assertThat(out.get(base + 8)).isEqualTo(id * 2);
								assertThat(out.get(base + 9)).isEqualTo(id * 2 + 1);
							}
						}
					}
				} finally {
					MemoryUtil.memFree(out);
				}
			} finally {
				MemoryUtil.memFree(records);
				glUseProgram(0);
				glDeleteBuffers(capture);
				glDeleteProgram(program);
				mesh.delete();
				ring.delete();
			}
		}
	}
}
