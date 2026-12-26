package com.wf.gemrender.texture;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SheetSourcesTest {
	private static byte[] head(int... at) {
		byte[] head = new byte[32];
		for (int i = 0; i < at.length; i += 2) {
			head[at[i]] = (byte) at[i + 1];
		}
		return head;
	}

	@Test
	@DisplayName("image size from the first bytes")
	void sizes() {
		assertThat(SheetSources.texels(head(1, 'P', 2, 'N', 3, 'G', 18, 8, 22, 4))).isEqualTo(2048L * 1024);
		assertThat(SheetSources.texels(head(0, 'R', 8, 'W', 12, 'V', 13, 'P', 14, '8', 15, 'X', 24, 0xFF, 25, 7, 27, 0xFF,
				28, 3))).isEqualTo(2048L * 1024);
		// VP8L: 14 bits width - 1, 14 bits height - 1.
		int bits = 2047 | 1023 << 14;
		assertThat(SheetSources.texels(head(0, 'R', 8, 'W', 12, 'V', 13, 'P', 14, '8', 15, 'L', 21, bits, 22, bits >> 8,
				23, bits >> 16, 24, bits >> 24))).isEqualTo(2048L * 1024);
	}

	@Test
	@DisplayName("the index gives back what was remembered, and nothing for other files")
	void index(@TempDir Path root) {
		BlockCache cache = new BlockCache(root, 1 << 20);
		cache.remember("abc", new BlockCache.Painted(new int[]{16, 8}, new int[]{4, 2}, "blocks"));

		BlockCache.Painted found = cache.find("abc");
		assertThat(found.widths()).containsExactly(16, 8);
		assertThat(found.heights()).containsExactly(4, 2);
		assertThat(found.blocks()).isEqualTo("blocks");
		assertThat(cache.find("other")).isNull();
	}

	@Test
	@DisplayName("a sheet over the whole budget still runs, alone; the next waits for it")
	void budget() throws InterruptedException {
		PixelBudget budget = new PixelBudget(100);
		PixelBudget.Lease big = budget.take(500);
		Thread next = new Thread(() -> budget.take(10).close());
		next.start();
		next.join(100);
		assertThat(next.isAlive()).isTrue();

		big.close();
		next.join(10_000);
		assertThat(next.isAlive()).isFalse();
	}
}
