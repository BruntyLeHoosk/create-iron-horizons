package cz.brunty.railgen.trains;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Hands out the tickets of a line a few at a time, the next as the chunks of those before arrive. Minecraft runs part
 * of every chunk's generation on one thread, in the order of the tickets' levels and not of who waits, and gives a
 * player's own chunks out four at a time: with a whole line asked for at once, thousands of chunks, the chunks around
 * the players waited most of a minute for theirs.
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
	 * The tickets to give now, so that at most {@code most} chunks are on their way, where {@code arrived} tells
	 * whether a ticket's chunk is there. A ticket whose chunk is there already holds none of the others up: a line
	 * that is generated gets all its tickets at once.
	 */
	List<T> next(int most, Predicate<T> arrived) {
		onTheWay.removeIf(arrived);
		List<T> next = new ArrayList<>();
		while (onTheWay.size() < most && !waiting.isEmpty()) {
			T ticket = waiting.poll();
			next.add(ticket);
			if (!arrived.test(ticket))
				onTheWay.add(ticket);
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
