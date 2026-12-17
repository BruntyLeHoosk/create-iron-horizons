package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;
import cz.brunty.railgen.plan.Terrain;
import cz.brunty.railgen.runtime.PlanAhead.Want;
import cz.brunty.railgen.trains.Lines;
import net.minecraft.world.level.ChunkPos;

class PlanAheadTest {

	@Test
	void twoCoresAreLeftToTheServerAndSmallMachinesStillPlan() {
		assertEquals(1, PlanAhead.threads(1));
		assertEquals(1, PlanAhead.threads(2));
		assertEquals(1, PlanAhead.threads(3));
		assertEquals(2, PlanAhead.threads(4));
		assertEquals(6, PlanAhead.threads(8));
		assertEquals(8, PlanAhead.threads(16));
		assertEquals(8, PlanAhead.threads(64));
	}

	@Test
	void aChunkWantsTheHubOfItsCellAndTheFourRoutesThatMeetThere() {
		assertEquals(Set.of(new Want(0, 0, Want.HUB), new Want(-1, 0, Want.EAST), new Want(0, 0, Want.EAST),
			new Want(0, -1, Want.SOUTH), new Want(0, 0, Want.SOUTH)), PlanAhead.wants(List.of(ChunkPos.asLong(10, 20))));
	}

	@Test
	void chunksByTheEdgeOfACellWantItsNeighbourToo() {
		Set<Want> wanted = PlanAhead.wants(List.of(ChunkPos.asLong(61, 10), ChunkPos.asLong(10, -3)));
		assertEquals(13, wanted.size());
		for (int[] cell : new int[][] { { 0, 0 }, { 1, 0 }, { 0, -1 } })
			assertTrue(wanted.contains(new Want(cell[0], cell[1], Want.HUB)), cell[0] + "," + cell[1]);
		assertEquals(5, PlanAhead.wants(List.of(ChunkPos.asLong(60, 10), ChunkPos.asLong(10, 3))).size());
	}

	/** Generation asks the plan as {@code RailNetworkFeature} does, for a line's chunks and three chunks around them. */
	@Test
	void generatingALineFindsEverythingPlannedOnceItsWantsAre() {
		AtomicInteger sampled = new AtomicInteger();
		NetworkPlan plan = new NetworkPlan(12345L, counting(new SyntheticTerrain(24), sampled, new CountDownLatch(0)),
			PlanRules.NEWEST);
		Lines.Line line = Lines.find(plan, 0, 0, false, Set.of(), Set.of());
		assertNotNull(line);
		List<Long> chunks = new ArrayList<>(line.trackChunks());
		chunks.addAll(line.stationChunks());

		for (Want want : PlanAhead.wants(chunks))
			want.plan(plan);
		int planned = sampled.get();
		for (long chunk : chunks)
			for (int dx = -3; dx <= 3; dx++)
				for (int dz = -3; dz <= 3; dz++) {
					ChunkPos pos = new ChunkPos(ChunkPos.getX(chunk) + dx, ChunkPos.getZ(chunk) + dz);
					plan.nearby(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ());
				}
		assertEquals(planned, sampled.get(), "terrain columns sampled while generating");
	}

	/**
	 * While the planning threads are still at work on what a chunk needs, the chunk is not planned, so the line's
	 * feed does not ask for it; once it is, generating it and the chunks around it plans nothing.
	 */
	@Test
	void aChunkIsPlannedOnlyOnceGeneratingItHasNothingLeftToPlan() throws InterruptedException {
		AtomicInteger sampled = new AtomicInteger();
		CountDownLatch open = new CountDownLatch(1);
		NetworkPlan plan = new NetworkPlan(12345L, counting(new SyntheticTerrain(24), sampled, open), PlanRules.NEWEST);
		Set<Want> wants = PlanAhead.wants(List.of(ChunkPos.asLong(10, 20)));
		try {
			assertFalse(PlanAhead.planned(plan, wants));
			Thread.sleep(200);
			assertFalse(PlanAhead.planned(plan, wants), "planned while the planning threads wait for the terrain");
			open.countDown();
			long deadline = System.nanoTime() + 60_000_000_000L;
			while (!PlanAhead.planned(plan, wants)) {
				assertTrue(System.nanoTime() < deadline, "planned within a minute");
				Thread.sleep(10);
			}
			int planned = sampled.get();
			assertTrue(planned > 0);
			for (int dx = -3; dx <= 3; dx++)
				for (int dz = -3; dz <= 3; dz++) {
					ChunkPos pos = new ChunkPos(10 + dx, 20 + dz);
					plan.nearby(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ());
				}
			assertEquals(planned, sampled.get(), "terrain columns sampled while generating");
		} finally {
			open.countDown();
			PlanAhead.onServerStopped(null);
		}
	}

	/** Counts the columns sampled; nothing of the terrain is told before {@code open} is. */
	private static Terrain counting(Terrain terrain, AtomicInteger sampled, CountDownLatch open) {
		return new Terrain() {
			private void sample() {
				try {
					open.await();
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
				sampled.incrementAndGet();
			}

			@Override
			public int surface(int x, int z) {
				sample();
				return terrain.surface(x, z);
			}

			@Override
			public int floor(int x, int z) {
				sample();
				return terrain.floor(x, z);
			}

			@Override
			public List<int[]> villages(int minX, int minZ, int maxX, int maxZ) {
				sample();
				return terrain.villages(minX, minZ, maxX, maxZ);
			}

			@Override
			public int seaLevel() {
				return terrain.seaLevel();
			}

			@Override
			public int minY() {
				return terrain.minY();
			}

			@Override
			public int maxY() {
				return terrain.maxY();
			}
		};
	}
}
