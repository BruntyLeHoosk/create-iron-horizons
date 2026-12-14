package cz.brunty.railgen.debug;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.server.MinecraftServer;

/**
 * Times the server's ticks while a test runs and logs where the server thread is whenever one takes too long. A tick
 * is timed from the end of the one before it, so it includes the tasks the server runs between ticks; an idle server
 * shows the 50 ms of its tick rate.
 */
final class TickWatchdog {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** A tick running this long has the server thread's stack logged, and again each time it has run twice as long. */
	private static final long DUMP_NANOS = 1_000_000_000L;
	private static final long POLL_MILLIS = 100;
	/** The longest tick a test may see and still pass. */
	static final long LIMIT_MILLIS = 60_000;

	private final Thread serverThread;
	private final Thread watcher;
	private volatile long tickStarted = System.nanoTime();
	private volatile boolean stopped;
	private long longestNanos;

	TickWatchdog(MinecraftServer server) {
		serverThread = server.getRunningThread();
		watcher = new Thread(this::watch, "railgen-tick-watchdog");
		watcher.setDaemon(true);
		watcher.start();
	}

	/** Called on the server thread at the end of every tick. */
	void tickEnded() {
		long now = System.nanoTime();
		longestNanos = Math.max(longestNanos, now - tickStarted);
		tickStarted = now;
	}

	/** Stops watching, counting the tick that is running; returns the longest tick in milliseconds. */
	long stop() {
		if (!stopped) {
			tickEnded();
			stopped = true;
			watcher.interrupt();
		}
		return longestNanos / 1_000_000;
	}

	private void watch() {
		long watched = tickStarted;
		long dumpAfter = DUMP_NANOS;
		while (!stopped) {
			try {
				Thread.sleep(POLL_MILLIS);
			} catch (InterruptedException e) {
				return;
			}
			long started = tickStarted;
			if (started != watched) {
				watched = started;
				dumpAfter = DUMP_NANOS;
			}
			long running = System.nanoTime() - started;
			if (running < dumpAfter)
				continue;
			dumpAfter *= 2;
			StringBuilder stack = new StringBuilder();
			for (StackTraceElement frame : serverThread.getStackTrace())
				stack.append("\n\tat ").append(frame);
			LOGGER.warn("A server tick has been running for {} ms; the server thread is at:{}", running / 1_000_000,
				stack);
		}
	}
}
