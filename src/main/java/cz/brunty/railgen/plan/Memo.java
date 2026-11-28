package cz.brunty.railgen.plan;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * Thread-safe compute-once cache. Concurrent callers of the same key wait for the first one instead of repeating
 * the work; finished entries beyond {@code maxSize} are dropped least recently used first.
 */
final class Memo<K, V> {

	private final int maxSize;
	private final LinkedHashMap<K, CompletableFuture<V>> entries = new LinkedHashMap<>(64, 0.75f, true);

	Memo(int maxSize) {
		this.maxSize = maxSize;
	}

	V get(K key, Function<K, V> compute) {
		CompletableFuture<V> future;
		boolean owner = false;
		synchronized (this) {
			future = entries.get(key);
			if (future == null) {
				future = new CompletableFuture<>();
				entries.put(key, future);
				owner = true;
				trim();
			}
		}
		if (owner) {
			try {
				future.complete(compute.apply(key));
			} catch (RuntimeException | Error e) {
				future.completeExceptionally(e);
				synchronized (this) {
					entries.remove(key, future);
				}
				throw e;
			}
		}
		try {
			return future.join();
		} catch (CompletionException e) {
			if (e.getCause() instanceof RuntimeException re)
				throw re;
			throw e;
		}
	}

	private void trim() {
		Iterator<Map.Entry<K, CompletableFuture<V>>> it = entries.entrySet().iterator();
		while (entries.size() > maxSize && it.hasNext()) {
			if (it.next().getValue().isDone())
				it.remove();
		}
	}
}
