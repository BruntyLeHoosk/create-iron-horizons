package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class TicketFeedTest {

	private static List<Integer> tickets(int count) {
		return IntStream.range(0, count).boxed().toList();
	}

	/** Tickets of one chunk each, missing until it is among {@code arrived}. */
	private static ToIntFunction<Integer> single(Set<Integer> arrived) {
		return ticket -> arrived.contains(ticket) ? 0 : 1;
	}

	@Test
	void ticketsComeInTheirOrderAsTheChunksOfThoseBeforeArrive() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(10));
		Set<Integer> arrived = new HashSet<>();
		assertEquals(List.of(0, 1, 2, 3), feed.next(4, single(arrived), ticket -> true));
		assertEquals(List.of(), feed.next(4, single(arrived), ticket -> true));
		arrived.add(1);
		arrived.add(3);
		assertEquals(List.of(4, 5), feed.next(4, single(arrived), ticket -> true));
		assertFalse(feed.done());
		arrived.addAll(List.of(0, 2, 4, 5));
		assertEquals(List.of(6, 7, 8, 9), feed.next(4, single(arrived), ticket -> true));
		assertTrue(feed.done());
		assertEquals(List.of(), feed.next(4, single(arrived), ticket -> true));
		assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), feed.given());
	}

	@Test
	void aLineThatIsGeneratedGetsAllItsTicketsAtOnce() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(500));
		assertEquals(tickets(500), feed.next(4, ticket -> 0, ticket -> true));
		assertTrue(feed.done());
	}

	@Test
	void fewerComeWhileFewerMayBeOnTheirWay() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(10));
		Set<Integer> arrived = new HashSet<>();
		assertEquals(List.of(0, 1, 2, 3), feed.next(4, single(arrived), ticket -> true));
		arrived.add(0);
		assertEquals(List.of(), feed.next(2, single(arrived), ticket -> true));
		arrived.add(1);
		arrived.add(2);
		assertEquals(List.of(4), feed.next(2, single(arrived), ticket -> true));
		assertEquals(List.of(5, 6), feed.next(4, single(arrived), ticket -> true));
	}

	@Test
	void chunksThatAreThereDoNotCountAmongThoseOnTheirWay() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(12));
		assertEquals(List.of(0, 1, 2, 3, 4, 5, 6), feed.next(3, ticket -> ticket % 2 == 0 ? 0 : 1, ticket -> true));
		assertEquals(List.of(), feed.next(3, ticket -> ticket % 2 == 0 ? 0 : 1, ticket -> true));
		assertEquals(List.of(7, 8), feed.next(3, ticket -> ticket % 2 == 0 || ticket == 1 ? 0 : 1, ticket -> true));
	}

	/** Tickets 0 to 3 are track, there already; 4 to 6 are stations whose own chunk is there and 24 around it are not. */
	@Test
	void aTicketCountsForEveryChunkItAsksFor() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(7));
		Map<Integer, Integer> missing = new HashMap<>(Map.of(0, 0, 1, 0, 2, 0, 3, 0, 4, 24, 5, 24, 6, 24));
		assertEquals(List.of(0, 1, 2, 3, 4), feed.next(32, missing::get, ticket -> true));
		assertEquals(List.of(), feed.next(32, missing::get, ticket -> true));
		missing.put(4, 9);
		assertEquals(List.of(), feed.next(32, missing::get, ticket -> true));
		missing.put(4, 8);
		assertEquals(List.of(5), feed.next(32, missing::get, ticket -> true));
		missing.put(4, 0);
		missing.put(5, 0);
		assertEquals(List.of(6), feed.next(32, missing::get, ticket -> true));
		assertTrue(feed.done());
	}

	@Test
	void aTicketWithChunksToGenerateWaitsUntilItIsReadyAndOneWithNoneDoesNot() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(6));
		Set<Integer> ready = new HashSet<>(Set.of(1));
		assertEquals(List.of(0, 1), feed.next(4, ticket -> ticket == 0 ? 0 : 1, ready::contains));
		assertEquals(List.of(), feed.next(4, ticket -> ticket <= 1 ? 0 : 1, ready::contains));
		ready.add(2);
		ready.add(4);
		assertEquals(List.of(2), feed.next(4, ticket -> ticket <= 1 ? 0 : 1, ready::contains));
		ready.add(3);
		assertEquals(List.of(3, 4), feed.next(4, ticket -> ticket <= 1 ? 0 : 1, ready::contains));
		assertEquals(List.of(5), feed.next(4, ticket -> 0, ready::contains));
	}

	@Test
	void aTicketLargerThanTheLimitGoesOnceNothingElseIsOnItsWay() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(4));
		Map<Integer, Integer> missing = new HashMap<>(Map.of(0, 1, 1, 24, 2, 24, 3, 1));
		assertEquals(List.of(0), feed.next(4, missing::get, ticket -> true));
		assertEquals(List.of(), feed.next(4, missing::get, ticket -> true));
		missing.put(0, 0);
		assertEquals(List.of(1), feed.next(4, missing::get, ticket -> true));
		missing.put(1, 3);
		assertEquals(List.of(), feed.next(4, missing::get, ticket -> true));
		missing.put(1, 0);
		assertEquals(List.of(2), feed.next(4, missing::get, ticket -> true));
		missing.put(2, 3);
		assertEquals(List.of(3), feed.next(4, missing::get, ticket -> true));
	}
}
