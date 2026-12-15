package cz.brunty.railgen.plan;

/**
 * A station on flat ground near the middle of a network cell. Its main line runs east-west through (x, y, z); the
 * routes to the neighbouring cells start at the four ports just outside the hub's footprint.
 */
public record Hub(int cellX, int cellZ, int x, int y, int z, String name, Kind kind) {

	public enum Kind {
		/** One track, a platform and a small station building. */
		HALT,
		/** Three platform tracks with island platforms under a hall, and a concourse. */
		GRAND,
		/** A passing loop with sidings, warehouses and crates. */
		FREIGHT,
		/** A halt fallen into ruin with a derelict yard of broken sidings beside it. */
		ABANDONED,
		/** Five platform tracks under a great train shed, a terminal building with towers, and a goods depot. */
		MEGA;

		static Kind pick(java.util.Random random) {
			int roll = random.nextInt(100);
			return roll < 40 ? HALT : roll < 54 ? GRAND : roll < 76 ? FREIGHT : roll < 96 ? ABANDONED : MEGA;
		}

		/** Platform tracks with a station of their own, as {@link HubPlan} lays them out. */
		public int tracks() {
			return switch (this) {
			case GRAND -> 3;
			case MEGA -> 5;
			default -> 1;
			};
		}

		/** Main-line blocks where the north and south branches leave it, relative to the centre. */
		public int branchOffset() {
			return this == MEGA ? 66 : 30;
		}

		/** Half the footprint along the main line. */
		public int halfX() {
			return this == MEGA ? MAX_HALF_X : 64;
		}

		/** Half the footprint across the main line. */
		public int halfZ() {
			return this == MEGA ? MAX_HALF_Z : 72;
		}

		/** Rough length of track from the middle of the hub to its port on {@code side}, as {@link Hub#port} places it. */
		public int portDistance(Dir side) {
			return switch (side) {
			case E, W -> halfX() + 1;
			case N, S -> branchOffset() + BRANCH_SHIFT + halfZ() + 1;
			default -> throw new IllegalArgumentException("no port on side " + side);
			};
		}
	}

	/** Largest half-width of any hub, for code that must cover every hub of a cell. */
	public static final int MAX_HALF_X = 100;
	public static final int MAX_HALF_Z = 110;
	/** The branches turn off with two large 45° curves; their straight runs end this far beside the turnout. */
	public static final int BRANCH_SHIFT = 27;

	/** Half the footprint along the main line. */
	public int halfX() {
		return kind.halfX();
	}

	/** Half the footprint across the main line. */
	public int halfZ() {
		return kind.halfZ();
	}

	/** Main-line blocks where the north and south branches leave it, relative to the centre. */
	public int branchOffset() {
		return kind.branchOffset();
	}

	public Cursor port(Dir side) {
		int branchX = branchOffset() + BRANCH_SHIFT;
		return switch (side) {
		case W -> new Cursor(x - halfX() - 1, z, Dir.W);
		case E -> new Cursor(x + halfX() + 1, z, Dir.E);
		case N -> new Cursor(x - branchX, z - halfZ() - 1, Dir.N);
		case S -> new Cursor(x + branchX, z + halfZ() + 1, Dir.S);
		default -> throw new IllegalArgumentException("no port on side " + side);
		};
	}

	/** Rough length of track from the middle of the hub to its port on {@code side}. */
	public int portDistance(Dir side) {
		return kind.portDistance(side);
	}

	public boolean inFootprint(double px, double pz, double margin) {
		return Math.abs(px - (x + 0.5)) <= halfX() + margin && Math.abs(pz - (z + 0.5)) <= halfZ() + margin;
	}
}
