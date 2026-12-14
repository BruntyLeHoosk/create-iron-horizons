package cz.brunty.railgen.network;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The map's planning, run on the planning threads without crowding out the planning ahead that world generation
 * waits for: at most {@code share} of its tasks are handed to the threads at a time, each one queued behind whatever
 * generation asked for before it, and the rest wait here. Beyond {@code maxWaiting} waiting tasks the map is refused
 * more.
 */
final class MapWork {

	private final Supplier<Executor> planners;
	private final int share;
	private final int maxWaiting;
	private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
	private int handedOver;
	private boolean stopped;

	MapWork(Supplier<Executor> planners, int share, int maxWaiting) {
		this.planners = planners;
		this.share = share;
		this.maxWaiting = maxWaiting;
	}

	/** Whether more work would be refused now. */
	synchronized boolean full() {
		return waiting.size() >= maxWaiting;
	}

	<T> CompletableFuture<T> supply(Supplier<T> task) {
		return CompletableFuture.supplyAsync(task, this::execute);
	}

	/** Drops what is waiting and hands nothing more over, as the server it planned for has stopped. */
	synchronized void stop() {
		stopped = true;
		waiting.clear();
	}

	private synchronized void execute(Runnable task) {
		waiting.add(task);
		handOver();
	}

	private synchronized void handOver() {
		while (!stopped && handedOver < share && !waiting.isEmpty()) {
			Runnable task = waiting.poll();
			handedOver++;
			planners.get().execute(() -> {
				try {
					task.run();
				} finally {
					finished();
				}
			});
		}
	}

	private synchronized void finished() {
		handedOver--;
		handOver();
	}
}
