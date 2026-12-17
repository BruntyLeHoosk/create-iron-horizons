package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class TicketFeedTest {

	private static List<Integer> tickets(int count) {
		return IntStream.range(0, count).boxed().toList();
	}

	@Test
	void ticketsComeInTheirOrderAsTheChunksOfThoseBeforeArrive() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(10));
		Set<Integer> arrived = new HashSet<>();
		assertEquals(List.of(0, 1, 2, 3), feed.next(4, arrived::contains));
		assertEquals(List.of(), feed.next(4, arrived::contains));
		arrived.add(1);
		arrived.add(3);
		assertEquals(List.of(4, 5), feed.next(4, arrived::contains));
		assertFalse(feed.done());
		arrived.addAll(List.of(0, 2, 4, 5));
		assertEquals(List.of(6, 7, 8, 9), feed.next(4, arrived::contains));
		assertTrue(feed.done());
		assertEquals(List.of(), feed.next(4, arrived::contains));
		assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), feed.given());
	}

	@Test
	void aLineThatIsGeneratedGetsAllItsTicketsAtOnce() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(500));
		assertEquals(tickets(500), feed.next(4, ticket -> true));
		assertTrue(feed.done());
	}

	@Test
	void fewerComeWhileFewerMayBeOnTheirWay() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(10));
		Set<Integer> arrived = new HashSet<>();
		assertEquals(List.of(0, 1, 2, 3), feed.next(4, arrived::contains));
		arrived.add(0);
		assertEquals(List.of(), feed.next(2, arrived::contains));
		arrived.add(1);
		arrived.add(2);
		assertEquals(List.of(4), feed.next(2, arrived::contains));
		assertEquals(List.of(5, 6), feed.next(4, arrived::contains));
	}

	@Test
	void chunksThatAreThereDoNotCountAmongThoseOnTheirWay() {
		TicketFeed<Integer> feed = new TicketFeed<>(tickets(12));
		assertEquals(List.of(0, 1, 2, 3, 4, 5), feed.next(3, ticket -> ticket % 2 == 0));
		assertEquals(List.of(), feed.next(3, ticket -> ticket % 2 == 0));
		assertEquals(List.of(6, 7), feed.next(3, ticket -> ticket % 2 == 0 || ticket == 1));
	}
}
