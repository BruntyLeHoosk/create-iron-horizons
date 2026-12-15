package cz.brunty.railgen.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

class MapWorkTest {

	/** Planning threads run by hand: what is handed over waits here until {@link #runOne} runs it. */
	private final ArrayDeque<Runnable> planners = new ArrayDeque<>();

	private void runOne() {
		planners.poll().run();
	}

	@Test
	void onlyTheShareIsHandedOverAndTheRestFollowsAsItFinishes() {
		MapWork work = new MapWork(() -> planners::add, 2, 10);
		CompletableFuture<Integer> a = work.supply(() -> 1);
		CompletableFuture<Integer> b = work.supply(() -> 2);
		CompletableFuture<Integer> c = work.supply(() -> 3);
		assertEquals(2, planners.size(), "the third waits");
		runOne();
		assertEquals(1, a.join());
		assertEquals(2, planners.size(), "the third is handed over once the first is done");
		runOne();
		runOne();
		assertEquals(2, b.join());
		assertEquals(3, c.join());
		assertTrue(planners.isEmpty());
	}

	@Test
	void aFailingTaskFreesItsPlace() {
		MapWork work = new MapWork(() -> planners::add, 1, 10);
		CompletableFuture<Integer> failing = work.supply(() -> {
			throw new IllegalStateException("planning failed");
		});
		CompletableFuture<Integer> next = work.supply(() -> 2);
		runOne();
		assertTrue(failing.isCompletedExceptionally());
		runOne();
		assertEquals(2, next.join());
	}

	@Test
	void moreWaitingThanAllowedIsFull() {
		MapWork work = new MapWork(() -> planners::add, 1, 2);
		work.supply(() -> 1);
		work.supply(() -> 2);
		assertFalse(work.full());
		work.supply(() -> 3);
		assertTrue(work.full());
		runOne();
		assertFalse(work.full());
	}

	@Test
	void nothingIsHandedOverOnceStopped() {
		MapWork work = new MapWork(() -> planners::add, 1, 10);
		work.supply(() -> 1);
		CompletableFuture<Integer> waiting = work.supply(() -> 2);
		work.stop();
		runOne();
		assertTrue(planners.isEmpty());
		assertFalse(waiting.isDone());
	}
}
