package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.List;

/**
 * A hub with the track it needs: the main line, the branches to the routes that actually reach it, and the platform
 * loops and sidings of its kind.
 */
public record HubPlan(Hub hub, Layout main, Layout northBranch, Layout southBranch, List<Layout> extras,
	List<StationSpot> stations) {

	/** Lateral distance between parallel tracks; leaves room for a three-wide island platform. */
	public static final int TRACK_SPACING = 6;
	static final int LOOP_TURNOUT = 28;
	static final int LOOP_STRAIGHT = 28;
	static final int MEGA_TURNOUT = 64;

	/**
	 * A Create station block at (x, y, z) targeting the track block {@code targetDz} blocks north or south. A Create
	 * station only stops trains bound one way: this one westbound trains, which stand east of it. Its {@link #reverse()
	 * reverse}, of the same name, stops the eastbound ones; the network has no loops to turn a train round, so a train
	 * running back along its line needs both.
	 */
	public record StationSpot(int x, int y, int z, int targetDz, String name, boolean reversed) {

		/** How far west of its station the reverse one stands, so the trains standing at the two do not overlap. */
		public static final int REVERSE_OFFSET = 2;

		public StationSpot(int x, int y, int z, int targetDz, String name) {
			this(x, y, z, targetDz, name, false);
		}

		public StationSpot reverse() {
			return new StationSpot(x - REVERSE_OFFSET, y, z, targetDz, name, true);
		}

		/** This station and its reverse. */
		public List<StationSpot> bothWays() {
			return List.of(this, reverse());
		}
	}

	/** The same plan with the planned terrain attached to every track layout. */
	HubPlan withGround(TerrainCache terrain) {
		return new HubPlan(hub, main.withGround(terrain), northBranch == null ? null : northBranch.withGround(terrain),
			southBranch == null ? null : southBranch.withGround(terrain),
			extras.stream().map(l -> l.withGround(terrain)).toList(), stations);
	}

	public List<Layout> paths() {
		List<Layout> paths = new ArrayList<>(3 + extras.size());
		paths.add(main);
		if (northBranch != null)
			paths.add(northBranch);
		if (southBranch != null)
			paths.add(southBranch);
		paths.addAll(extras);
		return paths;
	}

	static HubPlan of(Hub hub, boolean north, boolean south) {
		int x = hub.x();
		int y = hub.y();
		int z = hub.z();
		Layout main = Layout.flat(new Cursor(x - hub.halfX(), z, Dir.E), List.of(new Move.Straight(2 * hub.halfX())), y);
		Layout northBranch = north ? branch(new Cursor(x - hub.branchOffset(), z, Dir.W), hub) : null;
		Layout southBranch = south ? branch(new Cursor(x + hub.branchOffset(), z, Dir.E), hub) : null;
		List<Layout> extras = new ArrayList<>();
		List<StationSpot> stations = new ArrayList<>();
		int t = TRACK_SPACING;
		switch (hub.kind()) {
		case GRAND -> {
			extras.add(loop(new Cursor(x - LOOP_TURNOUT, z, Dir.E), -1, LOOP_STRAIGHT, y));
			extras.add(loop(new Cursor(x - LOOP_TURNOUT, z, Dir.E), 1, LOOP_STRAIGHT, y));
			stations.add(new StationSpot(x, y, z - t - 2, 2, hub.name() + " 1"));
			stations.add(new StationSpot(x, y, z + 2, -2, hub.name() + " 2"));
			stations.add(new StationSpot(x, y, z + t + 2, -2, hub.name() + " 3"));
		}
		case MEGA -> {
			extras.add(loop(new Cursor(x - MEGA_TURNOUT, z, Dir.E), -1, 2 * MEGA_TURNOUT - 28, y));
			extras.add(loop(new Cursor(x - MEGA_TURNOUT, z, Dir.E), 1, 2 * MEGA_TURNOUT - 28, y));
			int inner = MEGA_TURNOUT - 16;
			extras.add(loop(new Cursor(x - inner, z - t, Dir.E), -1, 2 * inner - 28, y));
			extras.add(loop(new Cursor(x - inner, z + t, Dir.E), 1, 2 * inner - 28, y));
			int number = 1;
			for (int track = -2; track <= 2; track++)
				stations.add(new StationSpot(x, y, z + track * t - 2, 2, hub.name() + " " + number++));
		}
		case FREIGHT -> {
			extras.add(loop(new Cursor(x - LOOP_TURNOUT, z, Dir.E), 1, LOOP_STRAIGHT, y));
			extras.add(siding(new Cursor(x + 12, z + t, Dir.W), 24, y));
			extras.add(siding(new Cursor(x - 4, z + 2 * t, Dir.W), 10, y));
			stations.add(new StationSpot(x, y, z - 2, 2, hub.name()));
		}
		default -> stations.add(new StationSpot(x, y, z + 2, -2, hub.name()));
		}
		return new HubPlan(hub, main, northBranch, southBranch, List.copyOf(extras), List.copyOf(stations));
	}

	/** Leaves the main line with two clockwise 45° curves and runs straight to the edge of the footprint. */
	private static Layout branch(Cursor turnout, Hub hub) {
		List<Move> curves = List.of(new Move.Turn(1, Move.Radius.LARGE), new Move.Turn(1, Move.Radius.LARGE));
		Cursor c = turnout;
		for (Move m : curves)
			c = c.advance(m);
		int edgeZ = c.dir() == Dir.N ? hub.z() - hub.halfZ() : hub.z() + hub.halfZ();
		int straight = Math.abs(edgeZ - c.z());
		List<Move> moves = new ArrayList<>(curves);
		moves.add(new Move.Straight(straight));
		Layout layout = Layout.flat(turnout, moves, hub.y());
		Layout.Block last = layout.blocks().getLast();
		Cursor port = hub.port(c.dir() == Dir.N ? Dir.N : Dir.S);
		if (last.x() + c.dir().dx != port.x() || last.z() + c.dir().dz != port.z())
			throw new IllegalStateException("hub branch does not end next to its port: " + last + " vs " + port);
		return layout;
	}

	/**
	 * A platform track parallel to the track it leaves at {@code turnout}, {@link #TRACK_SPACING} blocks north
	 * (side -1) or south (+1), rejoining it through two pairs of 45° curves after {@code straight} blocks.
	 */
	private static Layout loop(Cursor turnout, int side, int straight, int y) {
		Move.Radius r = Move.Radius.SMALL;
		List<Move> moves = List.of(new Move.Turn(side, r), new Move.Turn(-side, r), new Move.Straight(straight),
			new Move.Turn(-side, r), new Move.Turn(side, r));
		Layout layout = Layout.flat(turnout, moves, y);
		Layout.Block last = layout.blocks().getLast();
		Layout.Block parallel = layout.blocks().get(2);
		if (last.z() != turnout.z() || parallel.z() != turnout.z() + side * TRACK_SPACING)
			throw new IllegalStateException("platform loop does not rejoin its track: " + last);
		return layout;
	}

	/** A dead-end siding leaving a westbound track southwards by {@link #TRACK_SPACING}. */
	private static Layout siding(Cursor turnout, int length, int y) {
		Move.Radius r = Move.Radius.SMALL;
		return Layout.flat(turnout, List.of(new Move.Turn(-1, r), new Move.Turn(1, r), new Move.Straight(length)), y);
	}
}
