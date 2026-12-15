package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class MemoTest {

	@Test
	void computesAKeyOnceHoweverManyThreadsAsk() throws Exception {
		Memo<Integer, Integer> memo = new Memo<>(16);
		AtomicInteger computations = new AtomicInteger();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(8);
		try {
			List<Future<Integer>> answers = new ArrayList<>();
			for (int i = 0; i < 8; i++)
				answers.add(pool.submit(() -> memo.get(1, key -> {
					computations.incrementAndGet();
					started.countDown();
					await(release);
					return 42;
				})));
			started.await(10, TimeUnit.SECONDS);
			release.countDown();
			for (Future<Integer> answer : answers)
				assertEquals(42, answer.get(10, TimeUnit.SECONDS));
		} finally {
			pool.shutdownNow();
		}
		assertEquals(1, computations.get());
	}

	@Test
	void computesAgainAfterAFailure() {
		Memo<Integer, Integer> memo = new Memo<>(16);
		assertThrows(IllegalStateException.class, () -> memo.get(1, key -> {
			throw new IllegalStateException("no luck");
		}));
		assertEquals(7, memo.get(1, key -> 7));
		assertEquals(7, memo.get(1, key -> 8));
	}

	@Test
	void dropsFinishedEntriesOnlyAndTheLeastRecentlyUsedFirst() throws Exception {
		Memo<Integer, Integer> memo = new Memo<>(2);
		AtomicInteger computations = new AtomicInteger();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<Integer> unfinished = pool.submit(() -> memo.get(0, key -> {
				started.countDown();
				await(release);
				return computations.incrementAndGet();
			}));
			started.await(10, TimeUnit.SECONDS);
			for (int key = 1; key <= 5; key++)
				memo.get(key, k -> k);
			release.countDown();
			assertEquals(1, unfinished.get(10, TimeUnit.SECONDS));
		} finally {
			pool.shutdownNow();
		}
		assertEquals(1, memo.get(0, key -> computations.incrementAndGet()), "kept while it was being computed");
		assertEquals(5, memo.get(5, key -> -1), "the newest is kept");
		assertEquals(-1, memo.get(1, key -> -1), "the oldest finished entry was dropped");
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(10, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}
}
