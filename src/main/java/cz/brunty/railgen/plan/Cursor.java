package cz.brunty.railgen.plan;

/** The last track block of a route under construction and the heading the route continues in. */
public record Cursor(int x, int z, Dir dir) {

	public Cursor advance(Move move) {
		if (move instanceof Move.Straight s)
			return new Cursor(x + dir.dx * s.steps(), z + dir.dz * s.steps(), dir);
		Move.Turn t = (Move.Turn) move;
		int[] off = Geometry.turnOffset(dir, t.side(), t.radius());
		return new Cursor(x + off[0], z + off[1], dir.rotate(t.side()));
	}

	public double distanceTo(int px, int pz) {
		double ddx = px - x;
		double ddz = pz - z;
		return Math.sqrt(ddx * ddx + ddz * ddz);
	}
}
