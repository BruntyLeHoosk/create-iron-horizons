package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LineSearchesTest {

	private static final int MINUTE = 20 * 60;

	@Test
	void thoroughSearchesWaitTwiceAsLongEachTimeUpToAnHour() {
		LineSearches<String> searches = new LineSearches<>();
		for (int minutes : new int[] { 5, 10, 20, 40, 60, 60, 60 })
			assertEquals(minutes * MINUTE, searches.foundNone("two regional trains", true));
	}

	@Test
	void aSearchThatLeftLinesOutIsRepeatedSoon() {
		LineSearches<String> searches = new LineSearches<>();
		searches.foundNone("two regional trains", true);
		searches.foundNone("two regional trains", true);
		assertEquals(5 * MINUTE, searches.foundNone("two regional trains", false));
		assertEquals(5 * MINUTE, searches.foundNone("two regional trains", true));
	}

	@Test
	void theWaitEndsOnceSomethingElseIsWanted() {
		LineSearches<String> searches = new LineSearches<>();
		assertFalse(searches.changed("two regional trains"));
		searches.foundNone("two regional trains", true);
		searches.foundNone("two regional trains", true);
		assertFalse(searches.changed("two regional trains"));
		assertTrue(searches.changed("three regional trains"));
		assertFalse(searches.changed("three regional trains"));
		assertEquals(5 * MINUTE, searches.foundNone("three regional trains", true));
	}
}
