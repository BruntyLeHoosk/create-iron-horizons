package cz.brunty.railgen.plan;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * A fingerprint of what a plan puts into a rectangle of cells. Two plans with equal fingerprints have the same hubs
 * there, the same track and the same trackside structures. The terrain recorded under the track is left out: it only
 * shapes the earthworks.
 */
public final class PlanDigest {

	private final MessageDigest hash;

	private PlanDigest() {
		try {
			hash = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The fingerprint of the cells (minCx, minCz) to (maxCx, maxCz), in three parts so that a difference can be placed. */
	public static String of(NetworkPlan plan, int minCx, int minCz, int maxCx, int maxCz) {
		PlanDigest hubs = new PlanDigest();
		PlanDigest track = new PlanDigest();
		PlanDigest trackside = new PlanDigest();
		for (int cx = minCx; cx <= maxCx; cx++)
			for (int cz = minCz; cz <= maxCz; cz++) {
				Hub hub = plan.hub(cx, cz);
				hubs.add(hub != null);
				if (hub != null) {
					hubs.add(hub.cellX(), hub.cellZ(), hub.x(), hub.y(), hub.z(), hub.kind().ordinal());
					hubs.add(hub.name());
					HubPlan hubPlan = plan.hubPlan(cx, cz);
					track.add(hubPlan.northBranch() != null, hubPlan.southBranch() != null);
					for (Layout layout : hubPlan.paths())
						track.add(layout);
					for (HubPlan.StationSpot spot : hubPlan.stations()) {
						track.add(spot.x(), spot.y(), spot.z(), spot.targetDz());
						track.add(spot.name());
					}
				}
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					track.add(route != null);
					if (route == null)
						continue;
					track.add(route.layout());
					trackside.add(route.huts().size(), route.ruins().size(), route.spurs().size());
					for (Route.Hut hut : route.huts())
						trackside.add(hut.x(), hut.y(), hut.z(), hut.facing().ordinal());
					for (Route.Ruin ruin : route.ruins())
						trackside.add(ruin.x(), ruin.y(), ruin.z(), ruin.facing().ordinal(), ruin.large() ? 1 : 0);
					for (Route.Spur spur : route.spurs())
						trackside.add(spur.x(), spur.y(), spur.z(), spur.dir().ordinal(), spur.length());
				}
			}
		return "hubs " + hubs.hex() + ", track " + track.hex() + ", trackside " + trackside.hex();
	}

	private void add(Layout layout) {
		List<Layout.Block> blocks = layout.blocks();
		add(blocks.size());
		for (Layout.Block b : blocks)
			add(b.x(), b.y(), b.z(), b.dir().ordinal());
		for (Layout.Link link : layout.links())
			add(link.ordinal());
	}

	private void add(int... values) {
		byte[] bytes = new byte[values.length * 4];
		for (int i = 0; i < values.length; i++)
			for (int k = 0; k < 4; k++)
				bytes[i * 4 + k] = (byte) (values[i] >>> (24 - 8 * k));
		hash.update(bytes);
	}

	private void add(boolean... flags) {
		for (boolean flag : flags)
			hash.update((byte) (flag ? 1 : 0));
	}

	private void add(String text) {
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		add(bytes.length);
		hash.update(bytes);
	}

	private String hex() {
		return HexFormat.of().formatHex(hash.digest(), 0, 8);
	}
}
