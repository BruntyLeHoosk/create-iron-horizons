package cz.brunty.railgen.debug;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.world.PathModel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Camera stops of a screenshot tour over what the self test generated, for {@code ./gradlew runTour}: two overviews,
 * a platform and the main building's entrance of every hub, and of every route its longest bridge, a tunnel portal,
 * the highest embankment, the deepest cutting, a long straight, a curve and its first hut, ruin and spur. Each line
 * is {@code name x y z yaw pitch}: the camera's eye and Minecraft's angles in degrees. Cameras away from the track
 * keep above the surface and rise until nothing stands in their view, generating the chunks they look over.
 */
final class Tour {

	/** Blocks kept between a camera and the surface around it. */
	private static final int CLEARANCE = 3;
	/** How far a camera may rise over trees and hills in its view. */
	private static final int MAX_RISE = 24;
	/** Share of the way to its target a camera's view must be open; the rest may be the subject itself. */
	private static final double OPEN = 0.75;
	/** Tangents of half the view across and up a 16:9 picture at a vertical field of view of 70°. */
	private static final double HALF_HEIGHT = Math.tan(Math.toRadians(35));
	private static final double HALF_WIDTH = HALF_HEIGHT * 16 / 9;
	/** How far the camera stands back along the track from a tunnel portal. */
	private static final double APPROACH = 20;
	/** Eye height of a player standing on a platform, whose top is level with the track block. */
	private static final double PLATFORM_EYE = 2.62;

	/** The most bridges, tunnels and stretches of open line of a route that get stops of their own. */
	private static final int MOST = 4;
	/** Where the camera stands to see the end of a bridge: this far beside the track and this far beyond the end. */
	private static final double END_BESIDE = 9;
	private static final double END_BACK = 12;
	/** How far inside a tunnel the camera stands. */
	private static final double INSIDE = 10;
	/** Lamp posts stand this far apart; the camera stands a little before one and looks this far along the line. */
	private static final double FURNITURE_SPACING = 48;
	private static final double FURNITURE_BEFORE = 8;
	private static final double FURNITURE_VIEW = 40;
	private static final int GROUND = Earthworks.Works.GROUND.ordinal();
	private static final int BRIDGE = Earthworks.Works.BRIDGE.ordinal();
	private static final int TUNNEL = Earthworks.Works.TUNNEL.ordinal();

	/**
	 * Where a kind of hub builds around its centre, as {@code Structures} lays it out: the box holding its buildings
	 * and platforms with the height of the tallest, a camera on the platform's row at the edge of the main line's
	 * loading gauge, {@code platformX} west of the centre, and a camera with its target before the main building's
	 * entrance.
	 */
	private record Scene(int x0, int x1, int z0, int z1, int height, int platformZ, int platformX, Vec3 front,
		Vec3 frontTarget) {

		static Scene of(Hub.Kind kind) {
			return switch (kind) {
			// the house south of the platform with its door towards the track, a water tower north of the line
			case HALT -> new Scene(-21, 21, -12, 16, 14, 2, 23, new Vec3(0, 8, -16), new Vec3(0, 3, 8));
			// the halt with a broken yard, a ruined warehouse and a water tower north of the line
			case ABANDONED -> new Scene(-24, 32, -38, 16, 14, 2, 23, new Vec3(0, 6, -7), new Vec3(0, 3, 8));
			// the hall over three tracks, the concourse south of it with its tower, a signal box north
			case GRAND -> new Scene(-23, 23, -18, 22, 16, 2, 17, new Vec3(0, 10, 50), new Vec3(0, 6, 17));
			// the goods shed north of the platform, sidings, stacked freight and the yard office south; the platform
			// has no furniture, and the ground beyond its end stands higher
			case FREIGHT -> new Scene(-27, 26, -17, 28, 14, -2, 13, new Vec3(0, 8, 18), new Vec3(0, 4, -11));
			// the train shed, the terminal south of it facing a square, the goods depot north
			case MEGA -> new Scene(-41, 36, -48, 58, 28, 2, 35, new Vec3(0, 18, 88), new Vec3(0, 11, 31));
			};
		}
	}

	private record Stop(double arc, String line) {}

	private final ServerLevel level;
	private final List<String> lines = new ArrayList<>();
	private final Map<Hub.Kind, Integer> hubsOfKind = new EnumMap<>(Hub.Kind.class);

	Tour(ServerLevel level) {
		this.level = level;
	}

	void write(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Files.write(file, lines);
	}

	int size() {
		return lines.size();
	}

	void hub(HubPlan plan) {
		Hub.Kind kind = plan.hub().kind();
		hub(plan, "hub-" + kind.name().toLowerCase(Locale.ROOT) + "-" + hubsOfKind.merge(kind, 1, Integer::sum) + "-");
	}

	/** The four stops of a hub, their names beginning with {@code name}. */
	void hub(HubPlan plan, String name) {
		Hub hub = plan.hub();
		Scene scene = Scene.of(hub.kind());
		double x = hub.x() + 0.5;
		double y = hub.y();
		double z = hub.z() + 0.5;
		double cx = x + (scene.x0() + scene.x1()) / 2.0;
		double cz = z + (scene.z0() + scene.z1()) / 2.0;
		double radius = Math.hypot(scene.x1() - scene.x0(), scene.z1() - scene.z0()) / 2;
		double distance = radius / HALF_WIDTH * 1.4 + 8;
		double targetY = y + scene.height() / 3.0;
		double rise = distance * Math.tan(Math.toRadians(30));
		double d = distance / Math.sqrt(2);
		lines.add(lifted(name + "overview-sw", cx - d, targetY + rise, cz + d, cx, targetY, cz));
		lines.add(lifted(name + "overview-ne", cx + d, targetY + rise, cz - d, cx, targetY, cz));
		// along the platform's edge, from beyond its end where pillars and seats would stand in the way
		double pz = z + scene.platformZ();
		lines.add(look(name + "platform", x - scene.platformX(), y + PLATFORM_EYE, pz, x + scene.platformX(), y + 2,
			pz));
		Vec3 front = scene.front();
		Vec3 target = scene.frontTarget();
		lines.add(lifted(name + "entrance", x + front.x, y + front.y, z + front.z, x + target.x, y + target.y,
			z + target.z));
	}

	void route(Route route, int index) {
		String name = "route-" + index + "-";
		PathModel path = PathModel.of(route.layout());
		int n = path.sampleCount();
		int[] works = new int[n];
		for (int k = 0; k < n; k++)
			works[k] = path.works(path.sample(k)).ordinal();
		List<Stop> stops = new ArrayList<>();
		bridge(path, works, name, stops);
		tunnel(path, works, name, stops);
		bridgeEnds(path, works, name, stops);
		tunnelInsides(path, works, name, stops);
		furniture(path, works, name, stops);
		embankment(path, works, name, stops);
		cutting(path, works, name, stops);
		straight(path, works, name, stops);
		curve(route.layout(), path, works, name, stops);
		if (!route.huts().isEmpty()) {
			Route.Hut hut = route.huts().getFirst();
			stops.add(beside(path, name + "hut", hut.x(), hut.y(), hut.z(), hut.facing().dx, hut.facing().dz, 18));
		}
		if (!route.ruins().isEmpty()) {
			Route.Ruin ruin = route.ruins().getFirst();
			stops.add(beside(path, name + "ruin", ruin.x(), ruin.y(), ruin.z(), ruin.facing().dx, ruin.facing().dz,
				ruin.halfAcross() + 16));
		}
		if (!route.spurs().isEmpty())
			stops.add(spur(path, name, route.spurs().getFirst()));
		stops.sort(Comparator.comparingDouble(Stop::arc));
		stops.forEach(stop -> lines.add(stop.line()));
	}

	/**
	 * A side view of the longest bridge from about level with its deck, and a closer one from below it, from the first
	 * of a few spots where the ground allows.
	 */
	private void bridge(PathModel path, int[] works, String name, List<Stop> stops) {
		int[] run = null;
		for (int[] r : runs(works, BRIDGE))
			if (run == null || length(path, r) > length(path, run))
				run = r;
		if (run == null)
			return;
		double[] mid = path.sample(at(path, path.sample(run[0])[3] + length(path, run) / 2));
		double deck = mid[1];
		double low = deck;
		for (int k = run[0]; k <= run[1]; k++)
			low = Math.min(low, path.sample(k)[6]);
		double depth = Math.min(deck - low, 40);
		double span = Math.min(length(path, run), 64);
		double distance = Math.max(span / 2 / HALF_WIDTH, (depth + 8) / 2 / HALF_HEIGHT) + 8;
		double[] side = lowerSide(mid, distance);
		double targetY = deck - depth / 2;
		stops.add(new Stop(mid[3], lifted(name + "bridge-side", mid[0] + side[0] * distance, deck + 2,
			mid[2] + side[1] * distance, mid[0], targetY, mid[2])));
		for (double share : new double[] { 0.5, 0.3, 0.7 }) {
			double[] at = path.sample(at(path, path.sample(run[0])[3] + length(path, run) * share));
			for (int sign = 1; sign >= -1; sign -= 2) {
				double bx = at[0] + sign * side[0] * distance / 2;
				double bz = at[2] + sign * side[1] * distance / 2;
				double by = clearView(bx, lift(bx, low, bz), bz, at[0], at[1] - 1, at[2]);
				if (by <= at[1] - 6) {
					stops.add(new Stop(at[3], look(name + "bridge-below", bx, by, bz, at[0], at[1] - 1, at[2])));
					return;
				}
			}
		}
	}

	/** Along the track into a tunnel portal, from where the track still runs in the open. */
	private void tunnel(PathModel path, int[] works, String name, List<Stop> stops) {
		double total = path.sample(path.sampleCount() - 1)[3];
		for (int[] run : runs(works, TUNNEL)) {
			double start = path.sample(run[0])[3];
			double end = path.sample(run[1])[3];
			if (start >= APPROACH) {
				stops.add(alongTrack(path, name + "tunnel", start - APPROACH, run[0]));
				return;
			}
			if (end + APPROACH <= total) {
				stops.add(alongTrack(path, name + "tunnel", end + APPROACH, run[1]));
				return;
			}
		}
	}

	/**
	 * Each end of the longest bridges, where they meet the line beyond: from beside the track on the lower side,
	 * looking along the bridge across its abutment, and for all but the longest a side view too.
	 */
	private void bridgeEnds(PathModel path, int[] works, String name, List<Stop> stops) {
		List<int[]> bridges = new ArrayList<>(runs(works, BRIDGE));
		bridges.sort(Comparator.comparingDouble((int[] r) -> -length(path, r)));
		for (int n = 0; n < Math.min(MOST, bridges.size()); n++) {
			int[] run = bridges.get(n);
			for (int end = 0; end < 2; end++) {
				double[] at = path.sample(run[end]);
				double away = end == 0 ? -1 : 1;
				double[] side = lowerSide(at, END_BESIDE);
				stops.add(new Stop(at[3], lifted(name + "bridge-" + n + "-end-" + end,
					at[0] + side[0] * END_BESIDE + away * at[4] * END_BACK, at[1] + 4,
					at[2] + side[1] * END_BESIDE + away * at[5] * END_BACK, at[0] - away * at[4] * 4, at[1] - 1,
					at[2] - away * at[5] * 4)));
			}
			if (n == 0)
				continue;
			double[] mid = path.sample((run[0] + run[1]) / 2);
			double distance = Math.min(length(path, run), 64) / 2 / HALF_WIDTH + 8;
			double[] side = lowerSide(mid, distance);
			stops.add(new Stop(mid[3], lifted(name + "bridge-" + n + "-side", mid[0] + side[0] * distance, mid[1] + 2,
				mid[2] + side[1] * distance, mid[0], mid[1] - 4, mid[2])));
		}
	}

	/** Inside the first tunnels: along the lining from a little way in, and back out through the mouth. */
	private void tunnelInsides(PathModel path, int[] works, String name, List<Stop> stops) {
		List<int[]> tunnels = runs(works, TUNNEL);
		for (int n = 0; n < Math.min(MOST, tunnels.size()); n++) {
			int[] run = tunnels.get(n);
			if (length(path, run) < 3 * INSIDE)
				continue;
			double start = path.sample(run[0])[3];
			stops.add(alongTrack(path, name + "tunnel-" + n + "-inside", start + INSIDE, at(path, start + 3 * INSIDE)));
			stops.add(alongTrack(path, name + "tunnel-" + n + "-out", start + INSIDE, run[0]));
			if (n > 0 && start >= APPROACH)
				stops.add(alongTrack(path, name + "tunnel-" + n + "-mouth", start - APPROACH, run[0]));
		}
	}

	/**
	 * Along the open line from over the track, a little before a lamp post on straight track, where posts and
	 * fences stand.
	 */
	private void furniture(PathModel path, int[] works, String name, List<Stop> stops) {
		int found = 0;
		for (int[] run : runs(works, GROUND)) {
			double from = Math.ceil((path.sample(run[0])[8] + FURNITURE_VIEW) / FURNITURE_SPACING) * FURNITURE_SPACING;
			for (; from + FURNITURE_VIEW <= path.sample(run[1])[8]; from += FURNITURE_SPACING) {
				double[] post = path.sampleAt(from);
				double heading = Math.max(Math.abs(post[4]), Math.abs(post[5]));
				if (heading < 0.98 && heading > 0.72)
					continue;
				double[] c = path.sampleAt(from - FURNITURE_BEFORE);
				double[] t = path.sampleAt(from + FURNITURE_VIEW);
				stops.add(new Stop(c[3], look(name + "furniture-" + found, c[0], c[1] + 4, c[2], t[0], t[1] + 1, t[2])));
				if (++found == MOST)
					return;
				break;
			}
		}
	}

	private Stop alongTrack(PathModel path, String name, double from, int towards) {
		double[] c = path.sample(at(path, from));
		double[] t = path.sample(towards);
		return new Stop(from, look(name, c[0], c[1] + 3, c[2], t[0], t[1] + 3, t[2]));
	}

	/** From the side, at the highest stretch of embankment. */
	private void embankment(PathModel path, int[] works, String name, List<Stop> stops) {
		int best = -1;
		for (int k = 0; k < works.length; k++)
			if (works[k] == GROUND && !Double.isNaN(path.sample(k)[6]) && (best < 0 || height(path.sample(k)) > height(
				path.sample(best))))
				best = k;
		if (best < 0 || height(path.sample(best)) < 2)
			return;
		double[] s = path.sample(best);
		double[] side = lowerSide(s, 18);
		stops.add(new Stop(s[3], lifted(name + "embankment", s[0] + side[0] * 18, s[1] + 3, s[2] + side[1] * 18, s[0],
			s[1] - 1, s[2])));
	}

	/** From above the rim and back along the track, into the deepest open cutting. */
	private void cutting(PathModel path, int[] works, String name, List<Stop> stops) {
		int best = -1;
		for (int k = 0; k < works.length; k++)
			if (works[k] == GROUND && !Double.isNaN(path.sample(k)[6]) && (best < 0 || height(path.sample(k)) < height(
				path.sample(best))))
				best = k;
		if (best < 0 || height(path.sample(best)) > -3)
			return;
		double[] s = path.sample(best);
		double back = s[3] >= 16 ? -16 : 16;
		double[] c = path.sample(at(path, s[3] + back));
		double[] side = lowerSide(c, 6);
		stops.add(new Stop(s[3], lifted(name + "cutting", c[0] + side[0] * 6, s[6] + 6, c[2] + side[1] * 6, s[0],
			s[1] + 1, s[2])));
	}

	/** Track bottom above the planned surface: an embankment where positive, a cutting where negative. */
	private static double height(double[] sample) {
		return Math.floor(sample[1] + 1e-4) - sample[6];
	}

	/** Along the longest straight on ordinary ground, from just above the rails at its start. */
	private void straight(PathModel path, int[] works, String name, List<Stop> stops) {
		int bestFrom = -1;
		int bestTo = -1;
		int from = 0;
		for (int k = 1; k <= works.length; k++) {
			boolean same = k < works.length && works[k] == GROUND && works[from] == GROUND && Math.abs(path.sample(k)[4]
				- path.sample(from)[4]) < 1e-3 && Math.abs(path.sample(k)[5] - path.sample(from)[5]) < 1e-3;
			if (same)
				continue;
			if (works[from] == GROUND && (bestFrom < 0 || path.sample(k - 1)[3] - path.sample(from)[3] > path.sample(
				bestTo)[3] - path.sample(bestFrom)[3])) {
				bestFrom = from;
				bestTo = k - 1;
			}
			from = k;
		}
		if (bestFrom < 0 || path.sample(bestTo)[3] - path.sample(bestFrom)[3] < 32)
			return;
		double[] s = path.sample(bestFrom);
		double[] t = path.sample(at(path, Math.min(path.sample(bestTo)[3], s[3] + 96)));
		stops.add(new Stop(s[3], look(name + "straight", s[0], s[1] + 3, s[2], t[0], t[1] + 1, t[2])));
	}

	/**
	 * Over the track and up, where the right of way is clear of trees, towards a curve on ordinary ground, away from
	 * the hubs where it can.
	 */
	private void curve(Layout layout, PathModel path, int[] works, String name, List<Stop> stops) {
		double total = path.sample(path.sampleCount() - 1)[3];
		int pick = -1;
		for (int i = 0; i < layout.links().size(); i++) {
			if (layout.links().get(i) != Layout.Link.TURN)
				continue;
			Layout.Block a = layout.blocks().get(i);
			Layout.Block b = layout.blocks().get(i + 1);
			int k = nearest(path, (a.x() + b.x()) / 2.0 + 0.5, (a.z() + b.z()) / 2.0 + 0.5);
			if (works[k] != GROUND)
				continue;
			if (pick < 0)
				pick = k;
			if (path.sample(k)[3] > 48 && path.sample(k)[3] < total - 48) {
				pick = k;
				break;
			}
		}
		if (pick < 0)
			return;
		double[] s = path.sample(pick);
		double[] c = path.sample(at(path, s[3] >= 32 ? s[3] - 32 : s[3] + 32));
		stops.add(new Stop(s[3], lifted(name + "curve", c[0], c[1] + 9, c[2], s[0], s[1] + 1, s[2])));
	}

	/** A trackside building seen from across the track; {@code (fx, fz)} points from the building to the track. */
	private Stop beside(PathModel path, String name, int x, int y, int z, int fx, int fz, double distance) {
		double length = Math.hypot(fx, fz);
		double cx = x + 0.5;
		double cz = z + 0.5;
		return new Stop(path.sample(nearest(path, cx, cz))[3], lifted(name, cx + fx / length * distance, y + 4,
			cz + fz / length * distance, cx, y + 1.5, cz));
	}

	/** A derelict siding from obliquely behind it, so the line is seen beyond it. */
	private Stop spur(PathModel path, String name, Route.Spur spur) {
		double length = Math.hypot(spur.dir().dx, spur.dir().dz);
		double ax = spur.dir().dx / length;
		double az = spur.dir().dz / length;
		double mx = spur.x() + 0.5 + ax * spur.length() / 2;
		double mz = spur.z() + 0.5 + az * spur.length() / 2;
		double[] track = path.sample(nearest(path, mx, mz));
		double away = Math.max(1e-9, Math.hypot(mx - track[0], mz - track[2]));
		double ox = (mx - track[0]) / away;
		double oz = (mz - track[2]) / away;
		return new Stop(track[3], lifted(name + "spur", mx + ox * 14 - ax * 10, spur.y() + 7, mz + oz * 14 - az * 10, mx,
			spur.y() + 1, mz));
	}

	/** The unit normal of the track at a sample pointing to the side where the ground {@code distance} away is lower. */
	private double[] lowerSide(double[] sample, double distance) {
		double nx = -sample[5];
		double nz = sample[4];
		boolean left = surface(sample[0] + nx * distance, sample[2] + nz * distance) <= surface(sample[0] - nx * distance,
			sample[2] - nz * distance);
		return left ? new double[] { nx, nz } : new double[] { -nx, -nz };
	}

	/** Index ranges {from, to} of consecutive samples on the given works. */
	private static List<int[]> runs(int[] works, int kind) {
		List<int[]> runs = new ArrayList<>();
		for (int k = 0; k < works.length; k++) {
			if (works[k] != kind)
				continue;
			int from = k;
			while (k + 1 < works.length && works[k + 1] == kind)
				k++;
			runs.add(new int[] { from, k });
		}
		return runs;
	}

	private static double length(PathModel path, int[] run) {
		return path.sample(run[1])[3] - path.sample(run[0])[3];
	}

	/** The sample nearest to an arc length along the path. */
	private static int at(PathModel path, double arc) {
		int best = 0;
		for (int k = 1; k < path.sampleCount(); k++)
			if (Math.abs(path.sample(k)[3] - arc) < Math.abs(path.sample(best)[3] - arc))
				best = k;
		return best;
	}

	private static int nearest(PathModel path, double x, double z) {
		int best = 0;
		for (int k = 1; k < path.sampleCount(); k++)
			if (Math.hypot(path.sample(k)[0] - x, path.sample(k)[2] - z) < Math.hypot(path.sample(best)[0] - x,
				path.sample(best)[2] - z))
				best = k;
		return best;
	}

	/** A camera at least {@link #CLEARANCE} blocks above the surface around it, and high enough to see its target. */
	private String lifted(String name, double x, double y, double z, double tx, double ty, double tz) {
		return look(name, x, clearView(x, lift(x, y, z), z, tx, ty, tz), z, tx, ty, tz);
	}

	/** The lowest height from {@code y} up, by up to {@link #MAX_RISE}, from which the view is open. */
	private double clearView(double x, double y, double z, double tx, double ty, double tz) {
		for (int rise = 0; rise < MAX_RISE; rise += 2)
			if (open(x, y + rise, z, tx, ty, tz))
				return y + rise;
		return y + MAX_RISE;
	}

	/**
	 * Whether nothing but air, water and plants stands on the first {@link #OPEN} of the way to the target, nor on the
	 * way to either side of it across most of the picture's width.
	 */
	private boolean open(double x, double y, double z, double tx, double ty, double tz) {
		double length = Math.sqrt((tx - x) * (tx - x) + (ty - y) * (ty - y) + (tz - z) * (tz - z));
		for (double side : new double[] { 0, -0.4, 0.4, -0.8, 0.8 }) {
			double ex = tx - (tz - z) * side;
			double ez = tz + (tx - x) * side;
			for (double d = 0; d < length * OPEN; d += 0.5) {
				double f = d / length;
				BlockPos pos = BlockPos.containing(x + (ex - x) * f, y + (ty - y) * f, z + (ez - z) * f);
				BlockState state = level.getChunk(pos.getX() >> 4, pos.getZ() >> 4).getBlockState(pos);
				if (!state.isAir() && state.getFluidState().isEmpty() && !state.canBeReplaced())
					return false;
			}
		}
		return true;
	}

	private double lift(double x, double y, double z) {
		int top = Integer.MIN_VALUE;
		for (int dx = -2; dx <= 2; dx += 2)
			for (int dz = -2; dz <= 2; dz += 2)
				top = Math.max(top, surface(x + dx, z + dz));
		return Math.max(y, top + CLEARANCE);
	}

	/** The first air above every block, trees included, generating the chunk if it is not yet. */
	private int surface(double x, double z) {
		int bx = Mth.floor(x);
		int bz = Mth.floor(z);
		return level.getChunk(bx >> 4, bz >> 4).getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) + 1;
	}

	private static String look(String name, double x, double y, double z, double tx, double ty, double tz) {
		double dx = tx - x;
		double dy = ty - y;
		double dz = tz - z;
		double yaw = Math.toDegrees(Math.atan2(-dx, dz));
		double pitch = Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
		return String.format(Locale.ROOT, "%s %.1f %.1f %.1f %.1f %.1f", name, x, y, z, yaw, pitch);
	}
}
