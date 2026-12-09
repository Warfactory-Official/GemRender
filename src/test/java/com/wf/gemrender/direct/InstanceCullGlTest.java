package com.wf.gemrender.direct;

import com.wf.gemrender.gl.GlBindings;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.BoneAttributeCodec;
import com.wf.gemrender.gltf.skin.SkinnedBounds;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.render.BoneBuffer;
import com.wf.gemrender.texture.SpriteUv;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

@Tag("gl")
class InstanceCullGlTest {
	private static final int STRIDE = ResidentMesh.INSTANCE_STRIDE;
	private static final int JOINTS = 4;
	private static final int PALETTES = 16;

	private static final String VERTEX = """
			#version 410 core
			layout(location = 0) in vec3 position;
			layout(location = 10) in uint bone;
			layout(location = 11) in uint morph;
			flat out uvec2 oIds;
			out float oX;
			void main() {
			    oIds = uvec2(bone, morph);
			    oX = position.x;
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
		glTransformFeedbackVaryings(program, new CharSequence[] { "oIds", "oX" }, GL_INTERLEAVED_ATTRIBS);
		glLinkProgram(program);
		glDeleteShader(shader);
		assertThat(glGetProgrami(program, GL_LINK_STATUS)).as(glGetProgramInfoLog(program)).isEqualTo(GL_TRUE);
		return program;
	}

	private static MeshGeometry triangle() {
		return triangle(0.0f);
	}

	/** Vertex x in {@code x}, {@code x + 1}: tells meshes apart in the capture. */
	private static MeshGeometry triangle(float x) {
		return MeshGeometry.of(new float[] { x, 0, 0, x + 1, 0, 0, x, 1, 0 }, new float[] { 0, 0, 1, 0, 0, 1, 0, 0, 1 },
				new float[] { 0, 0, 1, 0, 0, 1 }, new int[] { 0, 1, 2 }, VertexSkinning.rigid(3, 0),
				SpriteUv.IDENTITY, 0);
	}

	/** Vertices on joints 0..3, a third blended between two. */
	private static MeshGeometry skinned(Random random) {
		int count = 48;
		float[] positions = new float[count * 3];
		int[] slots = new int[count * 4];
		float[] weights = new float[count * 4];
		for (int v = 0; v < count; v++) {
			for (int k = 0; k < 3; k++) {
				positions[v * 3 + k] = random.nextFloat() - 0.5f;
			}
			int joint = v % JOINTS;
			slots[v * 4] = joint;
			slots[v * 4 + 1] = (joint + 1) % JOINTS;
			slots[v * 4 + 2] = joint;
			slots[v * 4 + 3] = joint;
			float w = v % 3 == 0 ? 0.3f + 0.4f * random.nextFloat() : 1.0f;
			weights[v * 4] = w;
			weights[v * 4 + 1] = 1.0f - w;
		}
		int[] indices = new int[count];
		for (int i = 0; i < count; i++) {
			indices[i] = i;
		}
		return MeshGeometry.of(positions, new float[count * 3], new float[count * 2], indices,
				VertexSkinning.weighted(count, slots, weights), SpriteUv.IDENTITY, 0);
	}

	private static Matrix4f randomRigid(Random random, float spread) {
		return new Matrix4f().translation((random.nextFloat() - 0.5f) * spread, (random.nextFloat() - 0.5f) * spread,
						(random.nextFloat() - 0.5f) * spread)
				.rotateXYZ(random.nextFloat() * 6.3f, random.nextFloat() * 6.3f, random.nextFloat() * 6.3f)
				.scale(0.5f + random.nextFloat());
	}

	/** Shader weight = byte-normalised channel; skinned point homogeneous (w = weight sum). */
	private static Vector4f skin(MeshGeometry g, int v, Matrix4f[] palette, int base) {
		Vector4f sum = new Vector4f();
		Vector4f p = new Vector4f(g.position(v, 0), g.position(v, 1), g.position(v, 2), 1.0f);
		for (int i = 0; i < BoneAttributeCodec.INFLUENCES; i++) {
			float w = (int) (g.weightChannel(v, i) * 255.0f) / 255.0f;
			if (w > 0.0f) {
				Vector4f t = palette[base + BoneAttributeCodec.unpackJoint(g.packedJoints(v), i)].transform(p,
						new Vector4f());
				sum.add(t.mul(w));
			}
		}
		return sum;
	}

	/** Same box test as the shader, double precision; signed min over planes of the box's farthest-inside distance. */
	private static double boundMargin(SkinnedBounds bounds, Matrix4f[] palette, int base, Matrix4f clip) {
		double[] lo = { Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE };
		double[] hi = { -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };
		float[] box = new float[6];
		for (int b = 0; b < bounds.size(); b++) {
			bounds.box(b, box);
			Matrix4f m = palette[base + bounds.slot(b)];
			for (int corner = 0; corner < 8; corner++) {
				Vector4f p = m.transform(new Vector4f(box[(corner & 1) != 0 ? 3 : 0], box[(corner & 2) != 0 ? 4 : 1],
						box[(corner & 4) != 0 ? 5 : 2], 1.0f));
				lo[0] = Math.min(lo[0], p.x);
				lo[1] = Math.min(lo[1], p.y);
				lo[2] = Math.min(lo[2], p.z);
				hi[0] = Math.max(hi[0], p.x);
				hi[1] = Math.max(hi[1], p.y);
				hi[2] = Math.max(hi[2], p.z);
			}
		}
		double worst = Double.MAX_VALUE;
		for (int axis = 0; axis < 3; axis++) {
			for (int side = -1; side <= 1; side += 2) {
				double best = -Double.MAX_VALUE;
				for (int corner = 0; corner < 8; corner++) {
					Vector4f p = clip.transform(new Vector4f((float) ((corner & 1) != 0 ? hi[0] : lo[0]),
							(float) ((corner & 2) != 0 ? hi[1] : lo[1]), (float) ((corner & 4) != 0 ? hi[2] : lo[2]),
							1.0f));
					best = Math.max(best, p.w + side * p.get(axis));
				}
				worst = Math.min(worst, best);
			}
		}
		return worst;
	}

	/**
	 * Random skinned instances in batches of 1..150 (several 64-lane chunks) over flushes of 1..5 batches through a
	 * small culling ring (grows, wraps). GPU keep/cull = CPU box test wherever that is not within rounding of a
	 * plane; any instance with a vertex inside the clip volume kept; each batch's survivors drawn in submit order.
	 * Every fourth batch uncullable: copied whole, drawn direct from the mirror. Batches alternate two arena meshes;
	 * {@code multi}: each flush one {@code glMultiDrawElementsIndirect} over its table.
	 */
	@ParameterizedTest(name = "persistent={0} multi={1}")
	@CsvSource({ "true,false", "false,false", "true,true", "false,true" })
	void culledDrawsKeepExactlyTheVisibleInstancesInOrder(boolean persistent, boolean multi) {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			MeshArena.forget();
			assertThat(InstanceCull.available()).isTrue();
			Random random = new Random(11);
			MeshGeometry shape = skinned(random);
			long registered = InstanceCull.register(shape, null);
			int firstBox = (int) (registered >>> 32);
			int boxCount = (int) registered;
			assertThat(boxCount).isEqualTo(JOINTS);
			SkinnedBounds reference = new SkinnedBounds.Builder().add(shape.positions(), shape.vertexCount(),
					VertexSkinning.weighted(shape.vertexCount(), joints(shape), channels(shape))).build();

			Matrix4f[] palette = new Matrix4f[PALETTES * JOINTS];
			FloatBuffer bones = MemoryUtil.memAllocFloat(palette.length * 16);
			for (int i = 0; i < palette.length; i++) {
				palette[i] = randomRigid(random, 4.0f);
				palette[i].get(i * 16, bones);
			}
			int boneBuffer = glGenBuffers();
			glBindBuffer(GL_TEXTURE_BUFFER, boneBuffer);
			glBufferData(GL_TEXTURE_BUFFER, bones, GL_STATIC_DRAW);
			MemoryUtil.memFree(bones);
			int boneTexture = glGenTextures();
			glActiveTexture(GL_TEXTURE0 + BoneBuffer.direct()
					.unit());
			glBindTexture(GL_TEXTURE_BUFFER, boneTexture);
			glTexBuffer(GL_TEXTURE_BUFFER, GL_R32F, boneBuffer);
			glActiveTexture(GL_TEXTURE0);

			Matrix4f viewProjection = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 100f);

			InstanceRing ring = new InstanceRing(STRIDE, 64, persistent, true, true);
			ResidentMesh[] meshes = { ResidentMesh.upload(triangle(0.0f)), ResidentMesh.upload(triangle(10.0f)) };
			int program = program();

			List<int[]> batches = new ArrayList<>();
			List<Matrix4f> poses = new ArrayList<>();
			List<Integer> bases = new ArrayList<>();
			int nextId = 0;
			for (int b = 0; b < 400; b++) {
				int count = b == 200 ? 400 : 1 + random.nextInt(b % 7 == 0 ? 150 : 8);
				batches.add(new int[] { nextId, count });
				for (int i = 0; i < count; i++) {
					poses.add(new Matrix4f().translation((random.nextFloat() - 0.5f) * 80f,
									(random.nextFloat() - 0.5f) * 50f, 10f - random.nextFloat() * 90f)
							.rotateXYZ(random.nextFloat() * 6.3f, random.nextFloat() * 6.3f, random.nextFloat() * 6.3f));
					bases.add(random.nextInt(PALETTES) * JOINTS);
				}
				nextId += count;
			}

			boolean[] expectKeep = new boolean[nextId];
			boolean[] decided = new boolean[nextId];
			boolean[] mustKeep = new boolean[nextId];
			for (int id = 0; id < nextId; id++) {
				Matrix4f clip = viewProjection.mul(poses.get(id), new Matrix4f());
				double margin = boundMargin(reference, palette, bases.get(id), clip);
				decided[id] = Math.abs(margin) > 1e-3;
				expectKeep[id] = margin >= 0.0;
				for (int v = 0; v < shape.vertexCount(); v++) {
					Vector4f p = clip.transform(skin(shape, v, palette, bases.get(id)));
					if (p.w > 0 && Math.abs(p.x) < 0.99f * p.w && Math.abs(p.y) < 0.99f * p.w
							&& Math.abs(p.z) < 0.99f * p.w) {
						mustKeep[id] = true;
					}
				}
			}

			int captureBytes = nextId * 3 * 12;
			int capture = glGenBuffers();
			glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, capture);
			glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER, captureBytes, GL_STREAM_READ);
			glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, capture);
			int query = glGenQueries();

			ByteBuffer records = MemoryUtil.memAlloc(400 * STRIDE);
			ByteBuffer table = MemoryUtil.memAlloc(8 * InstanceCull.ENTRY_BYTES + STRIDE);
			int generations = ring.generation();
			long written = 0;
			try (GlBindings seeded = GlBindings.seed()) {
				glEnable(GL_RASTERIZER_DISCARD);
				glUseProgram(program);
				glBeginQuery(GL_TRANSFORM_FEEDBACK_PRIMITIVES_WRITTEN, query);
				glBeginTransformFeedback(GL_TRIANGLES);
				glPauseTransformFeedback();
				int b = 0;
				int flushes = 0;
				while (b < batches.size()) {
					if (flushes++ % 10 == 9) {
						glFinish();
					}
					int end = Math.min(batches.size(), b + 1 + random.nextInt(5));
					int recordBytes = 0;
					for (int f = b; f < end; f++) {
						recordBytes += batches.get(f)[1] * STRIDE;
					}
					int entries = end - b;
					int tableBytes = (entries * InstanceCull.ENTRY_BYTES + STRIDE - 1) / STRIDE * STRIDE;
					ring.begin(recordBytes + tableBytes);
					long tableAddress = MemoryUtil.memAddress(table);
					int[] firsts = new int[end - b];
					int instances = 0;
					for (int f = b; f < end; f++) {
						int[] batch = batches.get(f);
						long address = MemoryUtil.memAddress(records);
						for (int i = 0; i < batch[1]; i++) {
							int id = batch[0] + i;
							long at = address + (long) i * STRIDE;
							MemoryUtil.memSet(at, 0, STRIDE);
							poses.get(id).getToAddress(at);
							MemoryUtil.memPutInt(at + 64, bases.get(id));
							MemoryUtil.memPutInt(at + 68, id);
						}
						int first = ring.write(address, batch[1] * STRIDE);
						firsts[f - b] = first;
						long entry = tableAddress + (long) (f - b) * InstanceCull.ENTRY_BYTES;
						MemoryUtil.memPutInt(entry, first);
						MemoryUtil.memPutInt(entry + 4, batch[1]);
						MemoryUtil.memPutInt(entry + 8, firstBox);
						MemoryUtil.memPutInt(entry + 12, culled(f) ? boxCount : 0);
						MemoryUtil.memPutInt(entry + 16, 3);
						MemoryUtil.memPutInt(entry + 20, meshes[f % 2].firstIndex());
						MemoryUtil.memPutInt(entry + 24, meshes[f % 2].firstVertex());
						instances += batch[1];
					}
					long tableByte = (long) ring.write(tableAddress, tableBytes) * STRIDE;
					ring.commit();
					long[] before = GlBindings.snapshot();
					InstanceCull.dispatch(ring, (int) tableByte, entries, instances, viewProjection);
					assertThat(GlBindings.diff(before, GlBindings.snapshot())).as("bindings restored").isNull();

					glBindBuffer(GL_DRAW_INDIRECT_BUFFER, ring.mirror());
					glResumeTransformFeedback();
					if (multi) {
						MeshArena.direct()
								.bind(true, ring.mirror(), ring.generation(), 0L);
						glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, tableByte, entries,
								InstanceCull.ENTRY_BYTES);
					} else {
						for (int f = b; f < end; f++) {
							if (culled(f)) {
								meshes[f % 2].drawCulled(ring, tableByte + (long) (f - b) * InstanceCull.ENTRY_BYTES);
							} else {
								meshes[f % 2].drawMirror(ring, firsts[f - b], batches.get(f)[1]);
							}
						}
					}
					glPauseTransformFeedback();
					written += recordBytes + tableBytes;
					b = end;
				}
				glResumeTransformFeedback();
				glEndTransformFeedback();
				glEndQuery(GL_TRANSFORM_FEEDBACK_PRIMITIVES_WRITTEN);
				glDisable(GL_RASTERIZER_DISCARD);
				assertThat(glGetError()).isEqualTo(GL_NO_ERROR);
				assertThat(ring.generation()).as("the 400-instance batch grew the ring").isGreaterThan(generations);
				assertThat(written).as("the ring wrapped").isGreaterThan(ring.capacityBytes());

				int primitives = glGetQueryObjecti(query, GL_QUERY_RESULT);
				IntBuffer out = MemoryUtil.memAllocInt(captureBytes / 4);
				try {
					glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER, 0L, out);
					int vertex = 0;
					int kept = 0;
					int culled = 0;
					int checked = 0;
					int cullable = 0;
					for (int bi = 0; bi < batches.size(); bi++) {
						int[] batch = batches.get(bi);
						for (int i = 0; i < batch[1]; i++) {
							int id = batch[0] + i;
							boolean drawn = vertex < primitives * 3 && out.get(vertex * 3 + 1) == id;
							if (drawn) {
								float x0 = bi % 2 == 0 ? 0.0f : 10.0f;
								for (int corner = 0; corner < 3; corner++) {
									assertThat(out.get(vertex * 3)).isEqualTo(bases.get(id));
									assertThat(out.get(vertex * 3 + 1)).as("survivors in submit order").isEqualTo(id);
									assertThat(Float.intBitsToFloat(out.get(vertex * 3 + 2))).as("batch %d's mesh", bi)
											.isEqualTo(corner == 1 ? x0 + 1.0f : x0);
									vertex++;
								}
								kept++;
							} else {
								culled++;
							}
							if (!culled(bi)) {
								assertThat(drawn).as("instance %d of a copied batch", id).isTrue();
								continue;
							}
							cullable++;
							if (mustKeep[id]) {
								assertThat(drawn).as("instance %d has a vertex on screen", id).isTrue();
							}
							if (decided[id]) {
								assertThat(drawn).as("instance %d vs CPU box test", id).isEqualTo(expectKeep[id]);
								checked++;
							}
						}
					}
					assertThat(vertex).as("every captured vertex matched an instance").isEqualTo(primitives * 3);
					assertThat(kept).isGreaterThan(nextId / 5);
					assertThat(culled).isGreaterThan(nextId / 5);
					assertThat(checked).isGreaterThan(cullable * 9 / 10);
				} finally {
					MemoryUtil.memFree(out);
				}
			} finally {
				MemoryUtil.memFree(records);
				MemoryUtil.memFree(table);
				glUseProgram(0);
				glDeleteQueries(query);
				glDeleteBuffers(capture);
				glDeleteProgram(program);
				glDeleteTextures(boneTexture);
				glDeleteBuffers(boneBuffer);
				for (ResidentMesh mesh : meshes) {
					mesh.delete();
				}
				ring.delete();
				InstanceCull.delete();
			}
		}
	}

	@Test
	void freedBoxSpansAreReused() {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			MeshArena.forget();
			assertThat(InstanceCull.available()).isTrue();
			try {
				MeshGeometry shape = skinned(new Random(3));
				long first = InstanceCull.register(shape, null);
				long second = InstanceCull.register(shape, null);
				assertThat(second >>> 32).isEqualTo((first >>> 32) + (int) first);
				InstanceCull.free((int) (first >>> 32), (int) first);
				assertThat(InstanceCull.register(shape, null)).isEqualTo(first);
			} finally {
				InstanceCull.delete();
			}
		}
	}

	/** Else copied whole, drawn direct ({@link InstanceCull#worth} false). */
	private static boolean culled(int batch) {
		return batch % 4 != 3;
	}

	private static int[] joints(MeshGeometry g) {
		int[] out = new int[g.vertexCount() * 4];
		for (int v = 0; v < g.vertexCount(); v++) {
			for (int i = 0; i < 4; i++) {
				out[v * 4 + i] = BoneAttributeCodec.unpackJoint(g.packedJoints(v), i);
			}
		}
		return out;
	}

	private static float[] channels(MeshGeometry g) {
		float[] out = new float[g.vertexCount() * 4];
		for (int v = 0; v < g.vertexCount(); v++) {
			for (int i = 0; i < 4; i++) {
				out[v * 4 + i] = g.weightChannel(v, i);
			}
		}
		return out;
	}
}
