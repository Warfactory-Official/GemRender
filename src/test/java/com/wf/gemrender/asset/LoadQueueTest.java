package com.wf.gemrender.asset;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wf.gemrender.Ids;

class LoadQueueTest {
	private static final long MS = 1_000_000L;

	private final List<String> ran = Collections.synchronizedList(new ArrayList<>());
	private final CountDownLatch gate = new CountDownLatch(1);

	private Runnable named(String name, CountDownLatch done) {
		return () -> {
			ran.add(name);
			done.countDown();
		};
	}

	private void hold(LoadQueue queue) {
		CountDownLatch entered = new CountDownLatch(1);
		queue.execute(() -> {
			entered.countDown();
			await(gate);
		});
		await(entered);
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	@Test
	@DisplayName("urgent before passive, promoted joins urgent, cancelled never runs")
	void lanes() {
		LoadQueue queue = new LoadQueue("test", 1, new LoadPace());
		CountDownLatch done = new CountDownLatch(4);
		hold(queue);

		queue.submit(named("passive", done), false);
		LoadQueue.Task promoted = queue.submit(named("promoted", done), false);
		LoadQueue.Task cancelled = queue.submit(named("cancelled", done), true);
		queue.submit(named("urgent", done), true);
		queue.promote(promoted);
		queue.submit(named("last urgent", done), true);
		assertThat(queue.cancel(cancelled)).isTrue();

		gate.countDown();
		await(done);
		assertThat(ran).containsExactly("urgent", "promoted", "last urgent", "passive");
	}

	@Test
	@DisplayName("background tasks run in order, each letting urgent loads pass")
	void backgroundYields() {
		LoadQueue queue = new LoadQueue("test", 1, new LoadPace());
		CountDownLatch done = new CountDownLatch(3);
		var background = queue.serial();
		hold(queue);

		background.execute(() -> {
			named("first", done).run();
			queue.execute(named("urgent", done));
		});
		background.execute(named("second", done));

		gate.countDown();
		await(done);
		assertThat(ran).containsExactly("first", "urgent", "second");
	}

	@Test
	@DisplayName("a get moves a prefetched load ahead of older prefetches")
	void getPromotesPrefetch() {
		LoadQueue queue = new LoadQueue("test", 1, new LoadPace());
		CountDownLatch done = new CountDownLatch(3);
		ModelCache<String> cache = new ModelCache<>("test", id -> {
			named(id.getPath(), done).run();
			return id.getPath();
		}, (id, value) -> {}, queue);
		hold(queue);

		for (String path : List.of("a", "b", "c")) {
			cache.handle(Ids.of("gemrender", path))
					.prefetch();
		}
		assertThat(cache.get(Ids.of("gemrender", "c"))).isNull();

		gate.countDown();
		await(done);
		assertThat(ran).containsExactly("c", "a", "b");
	}

	@Test
	@DisplayName("a reload drops queued loads instead of waiting for them, then asks again")
	void quiesceDropsQueued() {
		LoadQueue queue = new LoadQueue("test", 1, new LoadPace());
		AtomicInteger loads = new AtomicInteger();
		ModelCache<String> cache = new ModelCache<>("test", id -> "v" + loads.incrementAndGet(), (id, value) -> {},
				queue);
		hold(queue);
		cache.get(Ids.of("gemrender", "a"));

		cache.quiesce();
		assertThat(cache.loadingCount()).isZero();

		var reloaded = cache.reload();
		gate.countDown();
		reloaded.join();
		assertThat(loads).hasValue(1);
		assertThat(cache.get(Ids.of("gemrender", "a"))).isEqualTo("v1");
	}

	@Test
	@DisplayName("slow frames while loading give threads back, calm ones take them again, one always stays")
	void paceFollowsFrames() {
		LoadPace pace = new LoadPace();
		assertThat(pace.limit(12, true)).isEqualTo(12);

		long now = frames(pace, 0, 2, 8);
		assertThat(pace.limit(12, true)).isEqualTo(6);

		pace.loading(true);
		now = frames(pace, now, 1, 8);
		int calm = pace.limit(12, true);
		assertThat(calm).isGreaterThan(6);
		assertThat(pace.limit(12, false)).isLessThan(calm);

		now = frames(pace, now, 20, 30);
		assertThat(pace.limit(12, true)).isEqualTo(1);

		frames(pace, now, 10, 8);
		assertThat(pace.limit(12, true)).isEqualTo(12);
	}

	private static long frames(LoadPace pace, long now, int windows, int ms) {
		if (now == 0) {
			now = MS;
			pace.frame(now, true);
		}
		for (int i = 0; i < windows * LoadPace.WINDOW; i++) {
			now += ms * MS;
			pace.frame(now, true);
		}
		return now;
	}
}
