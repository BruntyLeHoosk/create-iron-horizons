package cz.brunty.railgen.plan.v1;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.plan.Cursor;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.FrozenPlanner;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.Move;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.NetworkPlan.Missing;
import cz.brunty.railgen.plan.Region;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.StationNames;
import cz.brunty.railgen.plan.Terrain;
import cz.brunty.railgen.plan.TerrainCache;

/** Where version 1 puts a cell's hub, how it runs a route between two hubs and what it stands beside the route. */
public final class PlannerV1 implements FrozenPlanner {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	static final int CELL = 1024;
	static final int HUB_MIN = 384;
	static final int HUB_RANGE = 257;
	static final int HUB_CANDIDATES = 12;
	static final double HUB_MAX_ROUGHNESS = 24;
	static final int HUB_MAX_WATER_SAMPLES = 1;
	static final int SECTOR_RADIUS = 480;
	static final int SECTOR_MARGIN = 12;
	static final int BAND_MARGIN = 160;
	static final int APPROACH = 64;
	static final int FOOTPRINT_MARGIN = 6;
	static final int MAX_WATER_BLOCKS = 400;
	static final int HUT_SPACING = 384;
	static final int HUT_OFFSET = 7;
	static final int HUT_HUB_DISTANCE = 200;
	static final int HUT_STRAIGHT = 8;
	static final int RUIN_SPACING = 700;
	static final int SPUR_SPACING = 900;
	static final int SPUR_LENGTH = 24;
	static final int SPUR_OFFSET = 6;
	/** Arc length kept free between two trackside structures. */
	static final int TRACKSIDE_GAP = 48;

	private static Hub.Kind pickKind(Random random) {
		int roll = random.nextInt(100);
		return roll < 40 ? Hub.Kind.HALT : roll < 54 ? Hub.Kind.GRAND : roll < 76 ? Hub.Kind.FREIGHT
			: roll < 96 ? Hub.Kind.ABANDONED : Hub.Kind.MEGA;
	}

	@Override
	public Hub hub(long seed, int cx, int cz, TerrainCache cache) {
		Terrain terrain = cache.terrain();
		Random random = new Random(mix(seed, cx, cz, 0x48554221L));
		Hub.Kind kind = pickKind(random);
		int bestX = 0;
		int bestZ = 0;
		int bestY = 0;
		double bestScore = Double.MAX_VALUE;
		int reach = kind == Hub.Kind.MEGA ? 96 : 64;
		int[] offsets = { -reach, 0, reach };
		int[] heights = new int[offsets.length * offsets.length];
		for (int k = 0; k < HUB_CANDIDATES; k++) {
			int x = cx * CELL + HUB_MIN + random.nextInt(HUB_RANGE);
			int z = cz * CELL + HUB_MIN + random.nextInt(HUB_RANGE);
			int water = 0;
			double sum = 0;
			for (int i = 0; i < heights.length && water <= HUB_MAX_WATER_SAMPLES; i++) {
				int[] col = cache.column(x + offsets[i / offsets.length], z + offsets[i % offsets.length]);
				heights[i] = col[0];
				sum += col[0];
				if (col[0] > col[1])
					water++;
			}
			if (water > HUB_MAX_WATER_SAMPLES)
				continue;
			double mean = sum / heights.length;
			double var = 0;
			for (int h : heights)
				var += (h - mean) * (h - mean);
			double roughness = Math.sqrt(var / heights.length);
			int[] sorted = heights.clone();
			Arrays.sort(sorted);
			int median = sorted[sorted.length / 2];
			if (median <= terrain.seaLevel() || roughness > HUB_MAX_ROUGHNESS)
				continue;
			if (roughness < bestScore) {
				bestScore = roughness;
				bestX = x;
				bestZ = z;
				bestY = median;
			}
		}
		if (bestScore == Double.MAX_VALUE)
			return null;
		int y = Math.max(terrain.seaLevel() + 1, Math.min(terrain.maxY() - 48, bestY));
		return new Hub(cx, cz, bestX, y, bestZ, StationNames.name(seed, cx, cz, kind), kind);
	}

	@Override
	public NetworkPlan.Attempt route(long seed, int cx, int cz, Dir dir, Hub a, Hub b, TerrainCache cache) {
		long started = System.nanoTime();
		Cursor start = a.port(dir);
		Cursor goalPort = b.port(dir.opposite());
		Dir arrive = goalPort.dir().opposite();
		Cursor searchStart = start.advance(new Move.Straight(APPROACH));
		Cursor target = new Cursor(goalPort.x() - arrive.dx * APPROACH, goalPort.z() - arrive.dz * APPROACH, arrive);
		Region region = region(cx, cz, dir, a, b);
		String name = "route " + a.name() + " -> " + b.name() + " (cell " + cx + "," + cz + " " + dir + ")";
		if (!region.allows(searchStart.x() + 0.5, searchStart.z() + 0.5) || !region.allows(target.x() + 0.5,
			target.z() + 0.5))
			return skipped(name, Missing.NO_ROOM, "its ends lie outside the allowed area");

		RouteSearch.Result search = RouteSearch.find(searchStart, target, region, cache);
		if (search.moves() == null)
			return skipped(name, Missing.NO_WAY, "no route found (" + search.describe() + ")");
		List<Move> found = search.moves();
		List<Move> moves = new ArrayList<>();
		moves.add(new Move.Straight(APPROACH));
		moves.addAll(found);
		moves.add(new Move.Straight(APPROACH));
		moves = RouteSearch.mergeStraights(moves);

		ProfileBuilder.Result profile = ProfileBuilder.build(start, moves, a.y(), b.y(), cache);
		if (profile.layout() == null)
			return skipped(name, Missing.NO_PROFILE, profile.failure());
		Layout layout = profile.layout();
		if (profile.waterBlocks() > MAX_WATER_BLOCKS) {
			String failure = profile.waterBlocks() + " blocks of it would cross open water";
			LOGGER.info("Skipping {}: {}", name, failure);
			return NetworkPlan.Attempt.failed(Missing.OPEN_WATER, failure);
		}
		Route route = trackside(layout, a, b, region, cache, mix(seed, cx, cz, dir.ordinal() + 0x485554L));
		LOGGER.debug("Planned {}: {} blocks, {} huts, {} ruins, {} spurs, {} search expansions, {} ms", name,
			layout.blocks().size(), route.huts().size(), route.ruins().size(), route.spurs().size(),
			search.expansions(), (System.nanoTime() - started) / 1_000_000);
		return NetworkPlan.Attempt.of(route);
	}

	private static NetworkPlan.Attempt skipped(String name, Missing reason, String failure) {
		LOGGER.warn("Skipping {}: {}", name, failure);
		return NetworkPlan.Attempt.failed(reason, failure);
	}

	private static Region region(int cx, int cz, Dir dir, Hub a, Hub b) {
		return (x, z) -> {
			if (dir == Dir.E) {
				if (z < cz * CELL + BAND_MARGIN || z > (cz + 1) * CELL - BAND_MARGIN || x < a.x() || x > b.x())
					return false;
			} else if (x < cx * CELL + BAND_MARGIN || x > (cx + 1) * CELL - BAND_MARGIN || z < a.z() || z > b.z())
				return false;
			if (a.inFootprint(x, z, FOOTPRINT_MARGIN) || b.inFootprint(x, z, FOOTPRINT_MARGIN))
				return false;
			return inSector(a, dir, x, z) && inSector(b, dir.opposite(), x, z);
		};
	}

	private static boolean inSector(Hub hub, Dir side, double x, double z) {
		double dx = x - (hub.x() + 0.5);
		double dz = z - (hub.z() + 0.5);
		if (Math.max(Math.abs(dx), Math.abs(dz)) > SECTOR_RADIUS)
			return true;
		double lead = switch (side) {
		case E -> dx - Math.abs(dz);
		case W -> -dx - Math.abs(dz);
		case S -> dz - Math.abs(dx);
		case N -> -dz - Math.abs(dx);
		default -> throw new IllegalArgumentException("no sector for " + side);
		};
		return lead >= SECTOR_MARGIN;
	}

	/** Huts, ruins and derelict sidings beside a route, spaced along it where the ground is flat enough. */
	private static Route trackside(Layout layout, Hub a, Hub b, Region region, TerrainCache cache, long seed) {
		Random random = new Random(seed);
		List<Route.Hut> huts = new ArrayList<>();
		List<Route.Ruin> ruins = new ArrayList<>();
		List<Route.Spur> spurs = new ArrayList<>();
		List<Layout.Block> blocks = layout.blocks();
		List<Layout.Link> links = layout.links();
		double arc = 0;
		double nextHut = 100 + random.nextInt(HUT_SPACING / 2);
		double nextRuin = 200 + random.nextInt(RUIN_SPACING / 2);
		double nextSpur = 300 + random.nextInt(SPUR_SPACING / 2);
		double lastPlaced = -TRACKSIDE_GAP;
		for (int i = 1; i < blocks.size(); i++) {
			Layout.Block prev = blocks.get(i - 1);
			Layout.Block cur = blocks.get(i);
			arc += Math.hypot(cur.x() - prev.x(), cur.z() - prev.z());
			if (cur.dir().diagonal() || arc - lastPlaced < TRACKSIDE_GAP)
				continue;
			if (Math.hypot(cur.x() - a.x(), cur.z() - a.z()) < HUT_HUB_DISTANCE
				|| Math.hypot(cur.x() - b.x(), cur.z() - b.z()) < HUT_HUB_DISTANCE)
				continue;
			int side = random.nextBoolean() ? 1 : -1;
			Dir away = cur.dir().rotate(2 * side);

			if (arc >= nextSpur && straightAround(blocks, links, i, 4, SPUR_LENGTH + 4)) {
				int sx = cur.x() + away.dx * SPUR_OFFSET;
				int sz = cur.z() + away.dz * SPUR_OFFSET;
				int ex = sx + cur.dir().dx * (SPUR_LENGTH - 1);
				int ez = sz + cur.dir().dz * (SPUR_LENGTH - 1);
				boolean flat = inside(region, sx, sz, ex, ez, 2);
				for (int k = 0; k < SPUR_LENGTH && flat; k += 4)
					flat = ground(cache, sx + cur.dir().dx * k, sz + cur.dir().dz * k, cur.y() - 1, cur.y() + 1);
				if (flat) {
					spurs.add(new Route.Spur(sx, cur.y(), sz, cur.dir(), SPUR_LENGTH));
					nextSpur = arc + SPUR_SPACING + random.nextInt(SPUR_SPACING / 2);
					lastPlaced = arc + SPUR_LENGTH;
					continue;
				}
			}
			if (arc >= nextRuin && straightAround(blocks, links, i, 12, 12)) {
				boolean large = random.nextInt(3) == 0;
				int offset = large ? 16 : 14;
				Route.Ruin ruin = new Route.Ruin(cur.x() + away.dx * offset, cur.y(), cur.z() + away.dz * offset,
					away.opposite(), large);
				int half = Math.max(ruin.halfAlong(), ruin.halfAcross());
				if (inside(region, ruin.x() - half, ruin.z() - half, ruin.x() + half, ruin.z() + half, 1)
					&& fits(cache, ruin.x(), ruin.z(), half, cur.y() - 3, cur.y() + 3)) {
					ruins.add(ruin);
					nextRuin = arc + RUIN_SPACING + random.nextInt(RUIN_SPACING / 2);
					lastPlaced = arc;
					continue;
				}
			}
			if (arc >= nextHut && straightAround(blocks, links, i, HUT_STRAIGHT, HUT_STRAIGHT)) {
				int hx = cur.x() + away.dx * HUT_OFFSET;
				int hz = cur.z() + away.dz * HUT_OFFSET;
				int half = Route.Hut.HALF;
				if (inside(region, hx - half, hz - half, hx + half, hz + half, 1)
					&& fits(cache, hx, hz, half, cur.y() - 2, cur.y() + 3)) {
					huts.add(new Route.Hut(hx, cur.y(), hz, away.opposite()));
					nextHut = arc + HUT_SPACING + random.nextInt(HUT_SPACING / 2);
					lastPlaced = arc;
				}
			}
		}
		return new Route(layout, List.copyOf(huts), List.copyOf(ruins), List.copyOf(spurs));
	}

	/**
	 * Whether a box lies within the route's own area, which no other route enters: a building there can never
	 * stand on somebody else's track.
	 */
	private static boolean inside(Region region, int x0, int z0, int x1, int z1, int margin) {
		int minX = Math.min(x0, x1) - margin;
		int maxX = Math.max(x0, x1) + margin;
		int minZ = Math.min(z0, z1) - margin;
		int maxZ = Math.max(z0, z1) + margin;
		return region.allows(minX, minZ) && region.allows(maxX, minZ) && region.allows(minX, maxZ)
			&& region.allows(maxX, maxZ);
	}

	private static boolean fits(TerrainCache cache, int x, int z, int half, int minY, int maxY) {
		for (int ox = -half; ox <= half; ox += half)
			for (int oz = -half; oz <= half; oz += half)
				if (!ground(cache, x + ox, z + oz, minY, maxY))
					return false;
		return true;
	}

	private static boolean ground(TerrainCache cache, int x, int z, int minY, int maxY) {
		int[] col = cache.column(x, z);
		return col[0] == col[1] && col[0] >= minY && col[0] <= maxY;
	}

	/** True when the blocks from {@code i - before} to {@code i + after} form one flat straight run. */
	private static boolean straightAround(List<Layout.Block> blocks, List<Layout.Link> links, int i, int before,
		int after) {
		if (i - before < 0 || i + after >= blocks.size())
			return false;
		for (int k = i - before; k < i + after; k++)
			if (links.get(k) != Layout.Link.ADJ)
				return false;
		return true;
	}

	private static long mix(long seed, int a, int b, long salt) {
		long h = seed ^ (salt * 0x9E3779B97F4A7C15L);
		h = splitMix(h + a * 0xBF58476D1CE4E5B9L);
		h = splitMix(h + b * 0x94D049BB133111EBL);
		return h;
	}

	private static long splitMix(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
