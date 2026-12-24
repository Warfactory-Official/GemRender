package com.wf.gemrender.texture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Random;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.ktx.ktxTexture2;
import org.lwjgl.util.ktx.ktxTextureCreateInfo;

class BlockCompressorTest {
	private static final int SIZE = 256;
	private static final int VK_FORMAT_R8G8B8A8_UNORM = 37;
	private static final int[][] COLOURS = {
			{37, 37, 37}, {51, 51, 51}, {20, 20, 22}, {60, 64, 52}, {90, 97, 56}, {200, 40, 30}, {160, 160, 165}
	};

	@Test
	@DisplayName("1-3 px flat-colour islands on transparent keep their colour: no tinted neutrals")
	void hardEdgeIslandsStayClean() throws IOException {
		byte[] source = islands(new Random(4310));
		byte[] decoded = roundTrip(source);

		int covered = 0;
		int off = 0;
		for (int p = 0; p < SIZE * SIZE; p++) {
			if ((source[p * 4 + 3] & 0xFF) == 0) {
				continue;
			}
			covered++;
			int worst = 0;
			for (int c = 0; c < 3; c++) {
				worst = Math.max(worst, Math.abs((source[p * 4 + c] & 0xFF) - (decoded[p * 4 + c] & 0xFF)));
			}
			if (worst > 16) {
				off++;
			}
		}

		assertThat(covered).isGreaterThan(SIZE * SIZE / 8);
		assertThat(off / (double) covered)
				.as("covered texels with a channel off by more than 16")
				.isLessThan(0.05);
	}

	@Test
	@DisplayName("paint coverage keeps its class (none / solid / pattern) through the encode")
	void coverageKeepsItsClass() throws IOException {
		byte[] source = coverage(new Random(120));
		byte[] decoded = roundTrip(source);

		int flips = 0;
		int worst = 0;
		for (int p = 0; p < SIZE * SIZE; p++) {
			int was = source[p * 4 + 3] & 0xFF;
			int is = decoded[p * 4 + 3] & 0xFF;
			worst = Math.max(worst, Math.abs(was - is));
			if (was >= 128 != is >= 128) {
				flips++;
			}
		}

		assertThat(flips / (double) (SIZE * SIZE)).isLessThan(0.001);
		assertThat(worst).isLessThan(24);
	}

	private static byte[] coverage(Random random) {
		int[] levels = {0, 120, 255};
		byte[] rgba = new byte[SIZE * SIZE * 4];
		for (int i = 0; i < 300; i++) {
			int x0 = random.nextInt(SIZE);
			int y0 = random.nextInt(SIZE);
			int w = 3 + random.nextInt(40);
			int h = 3 + random.nextInt(40);
			byte level = (byte) levels[random.nextInt(levels.length)];
			for (int y = y0; y < Math.min(SIZE, y0 + h); y++) {
				for (int x = x0; x < Math.min(SIZE, x0 + w); x++) {
					rgba[(y * SIZE + x) * 4 + 3] = level;
				}
			}
		}
		return rgba;
	}

	private static byte[] islands(Random random) {
		byte[] rgba = new byte[SIZE * SIZE * 4];
		for (int i = 0; i < 900; i++) {
			int w = random.nextBoolean() ? 1 + random.nextInt(3) : 4 + random.nextInt(40);
			int h = w > 3 ? 1 + random.nextInt(3) : 4 + random.nextInt(40);
			int x0 = random.nextInt(SIZE - w);
			int y0 = random.nextInt(SIZE - h);
			int[] colour = COLOURS[random.nextInt(COLOURS.length)];
			for (int y = y0; y < y0 + h; y++) {
				for (int x = x0; x < x0 + w; x++) {
					int at = (y * SIZE + x) * 4;
					rgba[at] = (byte) colour[0];
					rgba[at + 1] = (byte) colour[1];
					rgba[at + 2] = (byte) colour[2];
					rgba[at + 3] = (byte) 255;
				}
			}
		}
		return rgba;
	}

	private static byte[] roundTrip(byte[] rgba) throws IOException {
		ByteBuffer pixels = MemoryUtil.memAlloc(rgba.length);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			pixels.put(rgba)
					.flip();
			ktxTextureCreateInfo info = ktxTextureCreateInfo.calloc(stack)
					.vkFormat(VK_FORMAT_R8G8B8A8_UNORM)
					.baseWidth(SIZE)
					.baseHeight(SIZE)
					.baseDepth(1)
					.numDimensions(2)
					.numLevels(1)
					.numLayers(1)
					.numFaces(1)
					.isArray(false)
					.generateMipmaps(false);
			PointerBuffer handle = stack.mallocPointer(1);
			assertThat(Libktx.create(info, Libktx.TEXTURE_CREATE_ALLOC_STORAGE, handle)).isEqualTo(Libktx.SUCCESS);
			long address = handle.get(0);
			ktxTexture2 texture = ktxTexture2.create(address);
			try {
				assertThat(Libktx.setImageFromMemory(address, pixels)).isEqualTo(Libktx.SUCCESS);
				BlockCompressor.compressUastc(texture, stack);
				assertThat(Libktx.transcodeBasis(texture, Libktx.TTF_RGBA32, 0)).isEqualTo(Libktx.SUCCESS);
				PointerBuffer offset = stack.mallocPointer(1);
				assertThat(Libktx.imageOffset(address, offset)).isEqualTo(Libktx.SUCCESS);
				byte[] out = new byte[rgba.length];
				Libktx.data(texture)
						.position((int) offset.get(0))
						.get(out);
				return out;
			} finally {
				Libktx.destroy(address);
			}
		} finally {
			MemoryUtil.memFree(pixels);
		}
	}
}
