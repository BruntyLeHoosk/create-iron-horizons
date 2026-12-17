package cz.brunty.railgen.trains;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Hands out the tickets of a line a few at a time, the next as the chunks of those before arrive. Minecraft runs part
 * of every chunk's generation on one thread, in the order of the tickets' levels and not of who waits, and gives a
 * player's own chunks out four at a time: with a whole line asked for at once, thousands of chunks, the chunks around
 * the players waited most of a minute for theirs. A ticket can ask for many chunks, a station's for the 5 by 5 around
 * it: it counts for as many as are not there yet.
 *
 * @param <T> a ticket
 */
final class TicketFeed<T> {

	private final ArrayDeque<T> waiting;
	private final Set<T> onTheWay = new HashSet<>();
	private final List<T> given = new ArrayList<>();

	/** Hands out {@code tickets} in their order. */
	TicketFeed(Collection<T> tickets) {
		waiting = new ArrayDeque<>(tickets);
	}

	/**
	 * The tickets to give now, so that at most {@code most} chunks are on their way, where {@code missing} tells how
	 * many of a ticket's chunks are not there yet. A ticket that asks for more than {@code most} by itself is given
	 * once nothing else is on its way. A ticket with chunks to generate waits, and those behind it, until it is
	 * {@code ready}. A ticket whose chunks are all there holds none of the others up: a line that is generated gets all
	 * its tickets at once.
	 */
	List<T> next(int most, ToIntFunction<T> missing, Predicate<T> ready) {
		int coming = 0;
		for (Iterator<T> it = onTheWay.iterator(); it.hasNext();) {
			int chunks = missing.applyAsInt(it.next());
			if (chunks == 0)
				it.remove();
			coming += chunks;
		}
		List<T> next = new ArrayList<>();
		while (!waiting.isEmpty()) {
			T ticket = waiting.peek();
			int chunks = missing.applyAsInt(ticket);
			if (coming > 0 && coming + chunks > most || chunks > 0 && !ready.test(ticket))
				break;
			waiting.poll();
			next.add(ticket);
			if (chunks > 0)
				onTheWay.add(ticket);
			coming += chunks;
		}
		given.addAll(next);
		return next;
	}

	/** Whether every ticket has been given. */
	boolean done() {
		return waiting.isEmpty();
	}

	/** The tickets given so far, in the order they were given. */
	List<T> given() {
		return given;
	}
}
