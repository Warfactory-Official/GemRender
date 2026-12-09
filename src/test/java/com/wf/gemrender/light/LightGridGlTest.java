package com.wf.gemrender.light;

import static org.assertj.core.api.Assertions.assertThat;
import static org.lwjgl.opengl.GL46C.*;

import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.gl.GlBindings;
import com.wf.gemrender.gl.HeadlessGl;
import com.wf.gemrender.render.TextureUnits;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * {@code light_grid.comp} vs the CPU {@link LightGrid}: every cell of the 32^3 texture equal, frame after frame, the
 * GPU grid persistent (previous box cleared in place) against a fresh CPU grid. Scenes: random points + narrow / wide
 * spots (cone > 90 deg included) out past the window, camera crossing sections, light count up to {@link Lights#MAX}.
 */
@Tag("gl")
class LightGridGlTest {
	private static final int CELLS = LightGrid.GRID * LightGrid.GRID * LightGrid.GRID * 2;

	private static LightFrame.Light light(Random random, Vec3 eye) {
		LightFrame.Light light = new LightFrame.Light();
		double x = eye.x + (random.nextDouble() * 2 - 1) * 300;
		double y = eye.y + (random.nextDouble() * 2 - 1) * 120;
		double z = eye.z + (random.nextDouble() * 2 - 1) * 300;
		float range = 2.0f + random.nextFloat() * (random.nextInt(4) == 0 ? 120.0f : 30.0f);
		if (random.nextInt(3) == 0) {
			light.set(x, y, z, range, 0xFFFFFF, 10.0f, false, 0, 0, 0, 0, 0, 0, -2.0f, 1.0f, -1, false);
		} else {
			Vector3f dir = new Vector3f(random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1,
					random.nextFloat() * 2 - 1).normalize();
			Vector3f up = new Vector3f(0, 1, 0).sub(new Vector3f(dir).mul(dir.y)).normalize();
			float outer = 2.0f + random.nextFloat() * (random.nextInt(3) == 0 ? 118.0f : 60.0f);
			float cosOuter = (float) Math.cos(Math.toRadians(outer));
			float cosInner = (float) Math.cos(Math.toRadians(outer * 0.5));
			light.set(x, y, z, range, 0xFFFFFF, 10.0f, true, dir.x, dir.y, dir.z, up.x, up.y, up.z, cosOuter,
					1.0f / Math.max(cosInner - cosOuter, 1.0e-4f), -1, false);
		}
		light.relativeTo(eye);
		return light;
	}

	/** {@link LightFrame} header + lights. */
	private static ByteBuffer ubo(Vec3 eye, int[] cam, List<LightFrame.Light> lights) {
		ByteBuffer ubo = MemoryUtil.memCalloc(LightFrame.UBO_BYTES);
		ubo.putFloat((float) (eye.x - cam[0] * 16.0)).putFloat((float) (eye.y - cam[1] * 16.0))
				.putFloat((float) (eye.z - cam[2] * 16.0)).putFloat(0.0f);
		ubo.putInt(cam[0]).putInt(cam[1]).putInt(cam[2]).putInt(lights.size());
		ubo.position(LightFrame.HEADER_BYTES);
		for (LightFrame.Light light : lights) {
			light.write(ubo);
		}
		ubo.position(LightFrame.UBO_BYTES).flip();
		return ubo;
	}

	private static void build(LightGrid grid, ByteBuffer ubo, int[] cam, List<LightFrame.Light> lights) {
		grid.begin();
		for (int i = 0; i < lights.size(); i++) {
			grid.add(i, lights.get(i), cam[0], cam[1], cam[2], ubo.getFloat(0), ubo.getFloat(4), ubo.getFloat(8));
		}
		grid.upload();
	}

	private static IntBuffer read(LightGrid grid, IntBuffer into) {
		int previousUnit = TextureUnits.activate(LightGrid.UNIT);
		glBindTexture(GL_TEXTURE_3D, grid.textureId());
		glGetTexImage(GL_TEXTURE_3D, 0, GL_RG_INTEGER, GL_UNSIGNED_INT, into.clear());
		TextureUnits.restore(previousUnit);
		return into;
	}

	private static int[] section(Vec3 eye) {
		return new int[] {(int) Math.floor(eye.x / 16.0), (int) Math.floor(eye.y / 16.0), (int) Math.floor(eye.z / 16.0)};
	}

	/** @return lit cells summed over frames */
	private static long run(String source, int seed, int frames) {
		LightGridCompute.init(ComputeProgram.compile("light_grid.comp", source));
		Random random = new Random(seed);
		Vec3 eye = new Vec3(-1234.7, 70.2, -987.3);
		LightGrid gpu = new LightGrid(true);
		IntBuffer expected = MemoryUtil.memAllocInt(CELLS);
		IntBuffer actual = MemoryUtil.memAllocInt(CELLS);
		int buffer = glGenBuffers();
		long lit = 0;
		try (GlBindings seeded = GlBindings.seed()) {
			List<LightFrame.Light> lights = new ArrayList<>();
			for (int frame = 0; frame < frames; frame++) {
				// Steps up to 3 sections: window moves, previous box aliases into the new one.
				eye = eye.add((random.nextDouble() * 2 - 1) * (frame % 4 == 0 ? 48 : 3), (random.nextDouble() * 2 - 1) * 6,
						(random.nextDouble() * 2 - 1) * (frame % 4 == 0 ? 48 : 3));
				int count = frame % 7 == 3 ? 0 : 1 + random.nextInt(Lights.MAX);
				lights.clear();
				for (int i = 0; i < count; i++) {
					lights.add(light(random, eye));
				}
				int[] cam = section(eye);
				ByteBuffer ubo = ubo(eye, cam, lights);
				glBindBuffer(GL_UNIFORM_BUFFER, buffer);
				glBufferData(GL_UNIFORM_BUFFER, ubo, GL_STREAM_DRAW);
				glBindBufferBase(GL_UNIFORM_BUFFER, LightFrame.UBO_BINDING, buffer);

				LightGrid cpu = new LightGrid(false);
				build(cpu, ubo, cam, lights);
				long[] before = GlBindings.snapshot();
				build(gpu, ubo, cam, lights);
				assertThat(GlBindings.diff(before, GlBindings.snapshot())).as("bindings restored").isNull();
				read(cpu, expected);
				read(gpu, actual);
				for (int i = 0; i < CELLS; i++) {
					if (expected.get(i) != actual.get(i)) {
						int cell = i / 2;
						throw new AssertionError(String.format("frame %d cell (%d, %d, %d) word %d: cpu %08x gpu %08x",
								frame, cell % LightGrid.GRID, cell / LightGrid.GRID % LightGrid.GRID,
								cell / (LightGrid.GRID * LightGrid.GRID), i & 1, expected.get(i), actual.get(i)));
					}
					if (expected.get(i) != 0) {
						lit++;
					}
				}
				glDeleteTextures(cpu.textureId());
				MemoryUtil.memFree(ubo);
			}
		} finally {
			glDeleteBuffers(buffer);
			glDeleteTextures(gpu.textureId());
			MemoryUtil.memFree(expected);
			MemoryUtil.memFree(actual);
		}
		return lit;
	}

	@Test
	void gpuGridMatchesCpuGrid() {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			long lit = 0;
			for (int seed = 1; seed <= 4; seed++) {
				lit += run(LightShadows.source("light_grid.comp"), seed, 60);
			}
			System.out.println("[gemrender] light grid words lit: " + lit);
			assertThat(lit).as("non-zero words compared").isGreaterThan(100_000);
		}
	}

	/** Render-thread cost of one build of {@code count} spots (median of runs), CPU build + upload vs compute. */
	@Test
	void buildCost() {
		try (HeadlessGl gl = HeadlessGl.createOrSkip()) {
			LightGridCompute.init(ComputeProgram.compile("light_grid.comp", LightShadows.source("light_grid.comp")));
			int buffer = glGenBuffers();
			for (int count : new int[] {1, 16, 64}) {
				Random random = new Random(count);
				Vec3 eye = new Vec3(10.3, 70.2, -5.6);
				List<LightFrame.Light> lights = new ArrayList<>();
				for (int i = 0; i < count; i++) {
					LightFrame.Light light = light(random, eye);
					lights.add(light);
				}
				int[] cam = section(eye);
				ByteBuffer ubo = ubo(eye, cam, lights);
				glBindBuffer(GL_UNIFORM_BUFFER, buffer);
				glBufferData(GL_UNIFORM_BUFFER, ubo, GL_STREAM_DRAW);
				glBindBufferBase(GL_UNIFORM_BUFFER, LightFrame.UBO_BINDING, buffer);
				StringBuilder line = new StringBuilder("[gemrender] light grid build n=" + count);
				for (boolean compute : new boolean[] {false, true}) {
					LightGrid grid = new LightGrid(compute);
					long[] nanos = new long[400];
					for (int r = 0; r < nanos.length; r++) {
						long start = System.nanoTime();
						build(grid, ubo, cam, lights);
						nanos[r] = System.nanoTime() - start;
						glFinish();
					}
					java.util.Arrays.sort(nanos);
					line.append(compute ? " gpu " : " cpu ").append(nanos[nanos.length / 2] / 1000.0).append(" us");
					glDeleteTextures(grid.textureId());
				}
				System.out.println(line);
				MemoryUtil.memFree(ubo);
			}
			glDeleteBuffers(buffer);
		}
	}
}
