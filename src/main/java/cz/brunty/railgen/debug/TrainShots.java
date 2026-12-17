package cz.brunty.railgen.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;

import cz.brunty.railgen.trains.Consist;
import cz.brunty.railgen.trains.Livery;
import cz.brunty.railgen.trains.TrainAssembler;
import cz.brunty.railgen.trains.TrainDesign;
import cz.brunty.railgen.trains.TrainRecords;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Camera stops at the network's trains for the screenshot tour, written by the train test: a line
 * {@code name @<number> a h s ta th ts} puts the eye at a position of the train's design and looks at another, once
 * the train stands at a station, where it is held until the tour moves on to another train; with {@code moving} at
 * the end the camera rides beside the train while it runs. {@code !parade x y z} builds every train's blocks in rows
 * on a floor there, for the stops that follow to look at.
 */
public final class TrainShots {

	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	/** Blocks between the rows of the parade, and between its two columns of regional trains. */
	private static final int ROW = 8;
	private static final int COLUMN = 40;
	/** Blocks a tick: a train this fast is on its way between two stations. */
	private static final double RUNNING = 0.4;

	private static UUID held;

	private TrainShots() {}

	/** What became of a stop at a train. */
	public enum Shot {
		/** The train is not where the stop wants it yet. */
		WAITING,
		FRAMED,
		/** The train is there, but the world hides it from the stop's camera and from every variation of it. */
		HIDDEN
	}

	/** Aims the player's camera at the mod's train {@code number} as {@code view} says. */
	public static Shot frame(ServerLevel level, ServerPlayer player, int number, double[] view, boolean moving) {
		TrainRecords.Entry entry = TrainRecords.of(level).entries().stream().filter(e -> e.number() == number)
			.findFirst().orElse(null);
		if (held != null && (moving || entry == null || !held.equals(entry.train())))
			release();
		Train train = entry == null ? null : Create.RAILWAYS.trains.get(entry.train());
		if (train == null || train.graph == null || train.derailed)
			return Shot.WAITING;
		if (moving ? Math.abs(train.speed) < RUNNING : train.getCurrentStation() == null || train.speed != 0)
			return Shot.WAITING;
		if (!moving) {
			train.runtime.paused = true;
			held = train.id;
		}
		Consist consist = consist(entry, train);
		boolean fromRear = moving ? train.speed < 0 : rearAtStation(train);
		double[] clear = clearView(level, train, consist, fromRear, view);
		if (clear == null)
			return Shot.HIDDEN;
		Vec3 eye = at(train, consist, fromRear, clear[0], clear[1], clear[2]);
		Vec3 look = at(train, consist, fromRear, clear[3], clear[4], clear[5]).subtract(eye);
		float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
		float pitch = (float) Math.toDegrees(-Math.atan2(look.y, Math.hypot(look.x, look.z)));
		player.teleportTo(level, eye.x, eye.y - player.getEyeHeight(), eye.z, yaw, pitch);
		return Shot.FRAMED;
	}

	/**
	 * The view itself if nothing of the world stands between its camera and the train, else the first of its
	 * variations that sees the train: from the other side, from higher up, from nearer; null if none does. A camera
	 * inside the train stays where it is.
	 */
	private static double[] clearView(ServerLevel level, Train train, Consist consist, boolean fromRear, double[] view) {
		if (Math.abs(view[2]) < 1.5)
			return view;
		for (double lift : new double[] { 0, 3, 6, 10 })
			for (double near : new double[] { 1, 0.7, 0.5 })
				for (int side = 1; side >= -1; side -= 2) {
					double[] v = { view[0], view[1] + lift, Math.max(3.5, Math.abs(view[2]) * near) * Math.signum(view[2])
						* side, view[3], view[4], view[5] * side };
					if (sees(level, train, consist, fromRear, v))
						return v;
				}
		return null;
	}

	/** Whether the camera stands in the open and sees the train's side at its target and six blocks either way. */
	private static boolean sees(ServerLevel level, Train train, Consist consist, boolean fromRear, double[] v) {
		Vec3 eye = at(train, consist, fromRear, v[0], v[1], v[2]);
		if (!level.getBlockState(BlockPos.containing(eye)).isAir())
			return false;
		double side = Math.signum(v[2]) * 1.6;
		for (int along = -6; along <= 6; along += 6) {
			double a = Math.clamp(v[3] + along, consist.front(), consist.end());
			Vec3 target = at(train, consist, fromRear, a, 3.5, side);
			if (level.clip(new ClipContext(eye, target, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE,
				CollisionContext.empty())).getType() != HitResult.Type.MISS)
				return false;
		}
		return true;
	}

	private static Consist consist(TrainRecords.Entry entry, Train train) {
		return entry.colossus() ? Consist.colossus(train.carriages.size() - 2) : Consist.regional();
	}

	/** Whether the train stands with its rear end at its station, having come in backwards. */
	private static boolean rearAtStation(Train train) {
		Vec3 station = Vec3.atCenterOf(train.getCurrentStation().getBlockEntityPos());
		Vec3 front = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
		Vec3 rear = train.carriages.getLast().getTrailingPoint().getPosition(train.graph);
		return rear.distanceToSqr(station) < front.distanceToSqr(station);
	}

	/**
	 * Where the middle of the design's block {@code a}, {@code h} above the bottom of the track and {@code s} to the
	 * right, is in the world: along the carriage it belongs to, which stands as its own wheels do. {@code fromRear}:
	 * counted from the rear end of the train instead, which is the mirror image of its front.
	 */
	private static Vec3 at(Train train, Consist consist, boolean fromRear, double a, double h, double s) {
		if (fromRear) {
			a = consist.front() + consist.end() - a;
			s = -s;
		}
		int car = 0;
		while (car < consist.cars().size() - 1 && a > consist.cars().get(car).to() + 0.5)
			car++;
		Vec3 leading = train.carriages.get(car).getLeadingPoint().getPosition(train.graph);
		Vec3 trailing = train.carriages.get(car).getTrailingPoint().getPosition(train.graph);
		Vec3 along = trailing.subtract(leading).normalize();
		// the leading wheels turn a block ahead of the middle of their bogey, a block above the bottom of the track
		return leading.add(along.scale(a - consist.cars().get(car).bogeyA() + 1)).add(0, h - 1, 0).add(-along.z * s, 0,
			along.x * s);
	}

	/** Lets the train a stop held at its station go on. */
	public static void release() {
		Train train = held == null ? null : Create.RAILWAYS.trains.get(held);
		if (train != null)
			train.runtime.paused = false;
		held = null;
	}

	/** The stops at the level's trains, and the parade above {@code spawn}. */
	static List<String> tour(ServerLevel level, BlockPos spawn) {
		List<String> lines = new ArrayList<>();
		for (TrainRecords.Entry e : TrainRecords.of(level).entries()) {
			Train train = Create.RAILWAYS.trains.get(e.train());
			if (train == null)
				continue;
			Consist consist = consist(e, train);
			String name = e.colossus() ? "colossus" : "regional-" + e.number();
			int end = consist.end();
			// the side of the first cars: from far enough to see a whole Colossus, something stands in the way
			double middle = consist.front() + Math.min(consist.overall(), 44) / 2.0;
			double away = 24;
			for (int side = -1; side <= 1; side += 2) {
				String which = side < 0 ? "-left" : "-right";
				stop(lines, name + "-front" + which, e, -8, 4.2, side * 6, 4, 2.8, 0);
				stop(lines, name + "-side" + which, e, middle, 7, side * away, middle, 2.5, 0);
				stop(lines, name + "-doors" + which, e, -3, 3.2, side * 4.5, 14, 2.5, side * 1.5);
			}
			stop(lines, name + "-rear", e, end + 8, 4.2, 6, end - 4, 2.8, 0);
			stop(lines, name + "-roof", e, -6, 11, 5, 8, 4, 0);
			if (e.colossus()) {
				stop(lines, name + "-cab", e, 5.4, 4.62, 0, -6, 4.2, 0);
				stop(lines, name + "-engine", e, 10.5, 3.62, 0, 4, 3.8, 0);
				stop(lines, name + "-coach", e, 23.5, 3.62, 0, 13, 3.3, 0);
				Consist.Car lounge = consist.cars().stream().filter(c -> c.kind() == Consist.Kind.LOUNGE).findFirst()
					.orElseThrow();
				stop(lines, name + "-lounge", e, lounge.to() - 0.5, 3.62, 0, lounge.from(), 3.3, 0);
				stop(lines, name + "-lounge-up", e, lounge.to() - 2.5, 3.62, 0, lounge.from() + 4, 5.5, 0);
			} else {
				stop(lines, name + "-cab", e, 2.6, 3.62, 0, -6, 3.2, 0);
				stop(lines, name + "-inside", e, 13.5, 3.62, 0, 2, 3.2, 0);
				stop(lines, name + "-inside-back", e, 4.5, 3.62, 0, 18, 3.2, 0);
			}
			lines.add(line(name + "-moving", e, -16, 6, 9, 4, 2.5, 0) + " moving");
		}
		int y = level.getMaxBuildHeight() - 40;
		lines.add(String.format(Locale.ROOT, "!parade %d %d %d", spawn.getX(), y, spawn.getZ()));
		double x = spawn.getX();
		double z = spawn.getZ();
		int rows = (Livery.COUNT + 1) / 2;
		for (int column = 0; column < 2; column++) {
			double cx = x + column * COLUMN + 15;
			lines.add(Tour.look("parade-regional-" + (column + 1), cx, y + 26, z - 20, cx, y + 2, z + (rows - 1) * ROW
				/ 2.0));
			lines.add(Tour.look("parade-regional-" + (column + 1) + "-low", x + column * COLUMN - 12, y + 7, z - 9, cx,
				y + 2, z + (rows - 1) * ROW / 2.0));
		}
		for (int coaches : new int[] { Consist.MIN_COACHES, Consist.MAX_COACHES }) {
			double rz = z + (rows + (coaches == Consist.MIN_COACHES ? 0 : 1)) * ROW;
			lines.add(Tour.look("parade-colossus-" + coaches, x + 30, y + 14, rz + 34, x + 30, y + 2, rz));
			lines.add(Tour.look("parade-colossus-" + coaches + "-nose", x - 10, y + 4.5, rz + 7, x + 5, y + 2.5, rz));
		}
		return lines;
	}

	private static void stop(List<String> lines, String name, TrainRecords.Entry e, double a, double h, double s,
		double ta, double th, double ts) {
		lines.add(line(name, e, a, h, s, ta, th, ts));
	}

	private static String line(String name, TrainRecords.Entry e, double a, double h, double s, double ta, double th,
		double ts) {
		return String.format(Locale.ROOT, "%s @%d %.1f %.2f %.1f %.1f %.2f %.1f", name, e.number(), a, h, s, ta, th, ts);
	}

	/**
	 * Every regional livery in two columns of rows and, beyond them, the shortest and the longest Colossus, on a
	 * floor at {@code base}; the designs face east, as {@link #tour} looks at them.
	 */
	public static void parade(ServerLevel level, BlockPos base) {
		int rows = (Livery.COUNT + 1) / 2;
		for (int x = -12; x <= 2 * COLUMN + 44; x++)
			for (int z = -6; z <= (rows + 2) * ROW; z++)
				level.setBlock(base.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), FLAGS);
		for (int n = 1; n <= Livery.COUNT; n++)
			build(level, base.offset((n - 1) / rows * COLUMN, -1, (n - 1) % rows * ROW), TrainDesign.regional(n));
		build(level, base.offset(0, -1, rows * ROW), TrainDesign.colossus(Consist.MIN_COACHES));
		build(level, base.offset(0, -1, (rows + 1) * ROW), TrainDesign.colossus(Consist.MAX_COACHES));
	}

	private static void build(ServerLevel level, BlockPos track, TrainDesign design) {
		for (TrainDesign.Part p : design.parts())
			TrainAssembler.place(level, TrainAssembler.at(track, Direction.EAST, p.a(), p.h(), p.s()), p, Rotation.NONE);
	}
}
