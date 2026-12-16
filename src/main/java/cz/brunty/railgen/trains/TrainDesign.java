package cz.brunty.railgen.trains;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.RodBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * The blocks of a train as it stands in front of a station before Create assembles it. Positions are relative to the
 * station's track block: {@code a} along the track in the assembly direction (away from the station, towards the
 * train's rear), {@code h} above the track (the bogeys stand at 1) and {@code s} across it, positive to the right of
 * the assembly direction. States are for a train assembled eastwards; {@link TrainAssembler} turns them.
 *
 * <p>Every train keeps to the loading gauge the generator clears: three blocks wide and five high. Only the cells
 * along its middle are free inside, so its side walls are as thin as they can be where passengers are: benches cut
 * from stairs, with their backs outwards, and windows of glass trapdoors flush with the sliding doors. Floors are
 * level with the doors, a step above the platforms. A train has a driver's cab at both ends, a lit blaze burner
 * behind the controls for a conductor, so it runs its schedule both ways. Carriages stand end to end; their last
 * blocks are black gangways, which hide how the ends cut into each other on a curve.
 */
public final class TrainDesign {

	/** The highest {@code h}: the generator keeps five blocks above the track clear. */
	public static final int HEIGHT = 5;

	public record Part(int a, int h, int s, BlockState state) {}

	/** A carriage's blocks run from {@code from} to {@code to} along the track. */
	public record Carriage(int from, int to) {}

	public static final int COLOSSUS_COLOR = 0xF2CC60;

	/** What the passenger cars of a train are built of, apart from their windows. */
	private record Style(BlockState floor, BlockState skirt, Block bench, BlockState pillar, BlockState band,
		BlockState roof, Block roofStairs, BlockState light) {}

	private final Map<Long, Part> parts = new LinkedHashMap<>();
	private final List<Carriage> carriages = new ArrayList<>();
	private final Consist consist;
	private final int mapColor;

	private TrainDesign(Consist consist, int mapColor) {
		this.consist = consist;
		this.mapColor = mapColor;
	}

	public Collection<Part> parts() {
		return parts.values();
	}

	public List<Carriage> carriages() {
		return carriages;
	}

	public Consist consist() {
		return consist;
	}

	/** Blocks along the track from the station's track block, which the train's first bogey stands just beyond. */
	public int length() {
		return consist.length();
	}

	/** RGB of the train on the railway map. */
	public int mapColor() {
		return mapColor;
	}

	public static int regionalColor(int number) {
		return Livery.of(number).mapColor();
	}

	/**
	 * The parts no chain of touching parts joins to the first bogey of their carriage: Create gathers a carriage
	 * from a bogey through the faces of its blocks, and would leave these behind or make a carriage of their own of
	 * them.
	 */
	public List<Part> loose() {
		Set<Long> joined = new HashSet<>();
		Deque<Part> frontier = new ArrayDeque<>();
		Set<Carriage> begun = new HashSet<>();
		for (Part p : parts.values())
			if (p.state().getBlock() instanceof AbstractBogeyBlock && begun.add(carriageOf(p.a()))) {
				joined.add(key(p.a(), p.h(), p.s()));
				frontier.add(p);
			}
		while (!frontier.isEmpty()) {
			Part p = frontier.poll();
			Carriage carriage = carriageOf(p.a());
			for (Direction d : Direction.values()) {
				int a = p.a() + d.getStepX();
				Part next = parts.get(key(a, p.h() + d.getStepY(), p.s() + d.getStepZ()));
				if (next != null && a >= carriage.from() && a <= carriage.to() && joined.add(key(next.a(), next.h(),
					next.s())))
					frontier.add(next);
			}
		}
		return parts.values().stream().filter(p -> !joined.contains(key(p.a(), p.h(), p.s()))).toList();
	}

	private Carriage carriageOf(int a) {
		for (Carriage c : carriages)
			if (a >= c.from() && a <= c.to())
				return c;
		throw new IllegalStateException("no carriage at " + a);
	}

	// ---- regional trains -------------------------------------------------------------------------------------------

	/**
	 * Three cars in the livery of its number: a cab car at each end, with a dark windscreen under the brow of the
	 * roof and over head and tail lights, and a car between under the pantograph. Each has sliding doors over a step on both sides, benches along
	 * the windows, a seat or two and light rods under the roof.
	 */
	public static TrainDesign regional(int number) {
		Livery livery = Livery.of(number);
		TrainDesign d = new TrainDesign(Consist.regional(), livery.mapColor());
		BlockState body = block(livery.main().getName() + "_concrete").defaultBlockState();
		Style style = new Style(topSlab(Blocks.POLISHED_DEEPSLATE_SLAB), body, block(livery.band() + "_stairs"), body,
			body, roofBlock(livery.roof()), block(livery.roof() + "_stairs"), Blocks.END_ROD.defaultBlockState()
				.setValue(RodBlock.FACING, Direction.DOWN));
		BlockState seat = AllBlocks.SEATS.get(livery.seats()).getDefaultState();
		for (Consist.Car car : d.consist.cars())
			if (car.kind() == Consist.Kind.CAB)
				d.cabCar(car, style, seat);
			else
				d.middleCar(car, style, seat, block(livery.roof() + "_slab"));
		return d;
	}

	/** The family's own block where its stairs are cut from one, as with deepslate tiles. */
	private static BlockState roofBlock(String family) {
		ResourceLocation id = ResourceLocation.withDefaultNamespace(family);
		return (BuiltInRegistries.BLOCK.containsKey(id) ? block(family) : block(family + "s")).defaultBlockState();
	}

	private void cabCar(Consist.Car at, Style st, BlockState seat) {
		Car c = new Car(at);
		BlockState casing = AllBlocks.RAILWAY_CASING.getDefaultState();
		BlockState brow = stairs(st.roofStairs(), c.inwards());
		// the face: the coupler before the buffer beam, a tail light on each side of it, the headlights above them,
		// and a dark windscreen under the roof, which sweeps down over it
		c.put(0, 1, 0, coupler());
		c.put(1, 1, 0, casing);
		c.sides(1, 1, st.pillar());
		c.sides(0, 1, tailLight(c));
		c.put(1, 2, 0, st.pillar());
		c.sides(1, 2, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
		c.row(1, 3, Blocks.TINTED_GLASS.defaultBlockState());
		c.row(1, 4, brow);
		// the cab: the driver behind the controls, between side windows, and a seat behind the driver
		c.put(2, 1, 0, casing);
		c.row(2, 5, brow);
		cab(c.a(2), 2, at.flipped());
		roof(c, 3, st, st.roof());
		for (int o = 2; o <= 3; o++) {
			c.sides(o, 2, st.pillar());
			c.sides(o, 3, s -> window(s));
			c.sides(o, 4, st.pillar());
		}
		c.put(4, 1, 0, st.floor());
		c.put(4, 2, 0, seat);
		for (int h = 2; h <= 4; h++)
			c.sides(4, h, st.pillar());
		roof(c, 4, st, st.roof());
		for (int o = 5; o <= 10; o++) {
			if (o == 7)
				doorway(c, o, st);
			else
				saloon(c, o, st, o < 7, s -> window(s), s -> st.band());
			roof(c, o, st, o == 8 ? AllBlocks.INDUSTRIAL_IRON_BLOCK.getDefaultState() : st.roof());
		}
		gangway(c, 11, st);
		c.put(5, 4, 0, st.light());
		c.put(9, 4, 0, st.light());
		bogey(c.a(3), false);
		bogey(c.a(9), false);
	}

	private void middleCar(Consist.Car at, Style st, BlockState seat, Block roofSlab) {
		Car c = new Car(at);
		gangway(c, 0, st);
		gangway(c, 8, st);
		for (int o = 1; o <= 7; o++) {
			if (o == 4)
				doorway(c, o, st);
			else
				saloon(c, o, st, o == 3 || o == 5, s -> window(s), s -> st.band());
			// the pantograph stands in a well of the roof over the doors
			if (o < 3 || o > 5)
				roof(c, o, st, st.roof());
			else
				c.put(o, 4, 0, topSlab(roofSlab));
		}
		c.put(3, 5, 0, Blocks.IRON_BARS.defaultBlockState());
		c.put(4, 5, 0, Blocks.LIGHTNING_ROD.defaultBlockState().setValue(LightningRodBlock.FACING, Direction.NORTH));
		c.put(5, 5, 0, Blocks.IRON_BARS.defaultBlockState());
		for (int o : new int[] { 2, 6 }) {
			c.put(o, 2, 0, seat);
			c.put(o, 4, 0, st.light());
		}
		bogey(c.a(1), false);
		bogey(c.a(7), false);
	}

	// ---- the Colossus ----------------------------------------------------------------------------------------------

	/**
	 * The Colossus: an express of blackstone and brass on large bogeys under a roof of copper shingles. A power car
	 * at each end: a tall nose with the headlight over brass buffers, rounded off in copper below the windscreen, a
	 * cab high over the first bogey, and behind it an engine room with grilles and roof fans that a gangway leads through from
	 * the doors at its end. Between them coaches with doors in the middle, benches, seats, a carpet and lanterns; the
	 * middle one is the observation car, glazed to the roof and under a roof of glass.
	 */
	public static TrainDesign colossus(int coaches) {
		TrainDesign d = new TrainDesign(Consist.colossus(coaches), COLOSSUS_COLOR);
		BlockState blackstone = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
		Style style = new Style(topSlab(Blocks.DARK_OAK_SLAB), blackstone, Blocks.POLISHED_BLACKSTONE_STAIRS,
			blackstone, AllBlocks.BRASS_CASING.getDefaultState(), create("waxed_copper_shingles").defaultBlockState(),
			create("waxed_copper_shingle_stairs"), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING,
				true));
		int coach = 0;
		for (Consist.Car car : d.consist.cars())
			switch (car.kind()) {
			case POWER -> d.powerCar(car, style);
			case LOUNGE -> d.coach(car, style, null);
			default -> d.coach(car, style, coach++ % 2 == 0 ? DyeColor.RED : DyeColor.BLACK);
			}
		return d;
	}

	private void powerCar(Consist.Car at, Style st) {
		Car c = new Car(at);
		BlockState black = st.pillar();
		BlockState iron = AllBlocks.INDUSTRIAL_IRON_BLOCK.getDefaultState();
		BlockState brow = stairs(st.roofStairs(), c.inwards());
		// the nose: the coupler before a brass buffer beam, a tail light on each buffer, the headlight in the tall
		// front, and copper rounding it off below a dark windscreen, as the roof does above
		c.put(0, 1, 0, coupler());
		c.put(1, 1, 0, AllBlocks.RAILWAY_CASING.getDefaultState());
		c.sides(1, 1, AllBlocks.BRASS_BLOCK.getDefaultState());
		c.sides(0, 1, tailLight(c));
		c.sides(1, 2, black);
		c.put(1, 2, 0, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
		c.row(1, 3, brow);
		c.put(2, 1, 0, iron);
		c.row(2, 2, black);
		c.row(2, 3, black);
		c.row(2, 4, Blocks.TINTED_GLASS.defaultBlockState());
		c.row(3, 5, brow);
		// the cab, a block above the gangway: the driver behind the controls, side windows and a seat behind
		cab(c.a(3), 3, at.flipped());
		for (int o = 3; o <= 5; o++) {
			c.sides(o, 2, black);
			c.put(o, 2, 0, iron);
			c.sides(o, 3, black);
			c.sides(o, 4, s -> window(s));
			if (o > 3)
				roof(c, o, st, st.roof());
		}
		c.put(5, 1, 0, iron);
		c.put(5, 3, 0, AllBlocks.SEATS.get(DyeColor.RED).getDefaultState());
		// the engine room, with steps up to the cab
		c.put(6, 2, 0, stairs(st.bench(), c.inwards().getOpposite()));
		for (int o = 6; o <= 12; o++) {
			c.put(o, 1, 0, st.floor());
			c.sides(o, 2, black);
			boolean grille = o != 6 && o != 9 && o != 12;
			c.sides(o, 3, s -> grille ? grille(s) : AllBlocks.RAILWAY_CASING.getDefaultState());
			c.sides(o, 4, st.band());
			roof(c, o, st, o == 8 || o == 10 ? AllBlocks.ENCASED_FAN.getDefaultState().setValue(EncasedFanBlock.FACING,
				Direction.UP) : st.roof());
			if (o <= 9)
				c.sides(o, 1, st.skirt());
		}
		c.put(9, 4, 0, st.light());
		doorway(c, 13, st);
		roof(c, 13, st, st.roof());
		bogey(c.a(3), true);
		bogey(c.a(11), true);
	}

	/** A coach with seats of the given colour, or the observation car. */
	private void coach(Consist.Car at, Style st, DyeColor seats) {
		Car c = new Car(at);
		boolean lounge = seats == null;
		BlockState roof = lounge ? create("framed_glass").defaultBlockState() : st.roof();
		gangway(c, 0, st);
		gangway(c, 12, st);
		for (int o = 1; o <= 11; o++) {
			if (o == 6)
				doorway(c, o, st);
			else {
				boolean post = o == 1 || o == 5 || o == 7 || o == 11;
				saloon(c, o, st, o == 4 || o == 5 || o == 7 || o == 8, s -> post ? lounge ? st.band() : st.pillar()
					: window(s), s -> lounge && !post ? window(s) : st.band());
			}
			roof(c, o, st, o == 6 ? st.roof() : roof);
			c.put(o, 2, 0, Blocks.RED_CARPET.defaultBlockState());
		}
		for (int o : new int[] { 3, 9 }) {
			if (!lounge)
				c.put(o, 2, 0, AllBlocks.SEATS.get(seats).getDefaultState());
			c.put(o, 4, 0, st.light());
		}
		bogey(c.a(2), true);
		bogey(c.a(10), true);
	}

	// ---- parts -----------------------------------------------------------------------------------------------------

	/** A carriage being built: {@code o} counts its blocks from its nose, or from its front if it has none. */
	private final class Car {
		private final Consist.Car at;

		Car(Consist.Car at) {
			this.at = at;
			carriages.add(new Carriage(at.from(), at.to()));
		}

		int a(int o) {
			return at.flipped() ? at.to() - o : at.from() + o;
		}

		/** The way along the track from the car's nose into the car. */
		Direction inwards() {
			return at.flipped() ? Direction.WEST : Direction.EAST;
		}

		void put(int o, int h, int s, BlockState state) {
			TrainDesign.this.put(a(o), h, s, state);
		}

		void row(int o, int h, BlockState state) {
			for (int s = -1; s <= 1; s++)
				put(o, h, s, state);
		}

		void sides(int o, int h, BlockState state) {
			sides(o, h, s -> state);
		}

		void sides(int o, int h, IntFunction<BlockState> state) {
			for (int s = -1; s <= 1; s += 2)
				put(o, h, s, state.apply(s));
		}
	}

	/**
	 * A block of a passenger car: the floor, benches along both walls, and {@code lower} and {@code upper} above
	 * them, given the side. {@code skirt}: the body reaches down beside the floor, where no wheels turn.
	 */
	private void saloon(Car c, int o, Style st, boolean skirt, IntFunction<BlockState> lower,
		IntFunction<BlockState> upper) {
		c.put(o, 1, 0, st.floor());
		if (skirt)
			c.sides(o, 1, st.skirt());
		c.sides(o, 2, s -> stairs(st.bench(), outwards(s)));
		c.sides(o, 3, lower);
		c.sides(o, 4, upper);
	}

	/** Sliding train doors in both side walls, which Create opens at stations, each over a step up from the platform. */
	private void doorway(Car c, int o, Style st) {
		c.put(o, 1, 0, st.floor());
		c.sides(o, 1, s -> stairs(st.bench(), outwards(s).getOpposite()));
		c.sides(o, 2, s -> door(s, DoubleBlockHalf.LOWER));
		c.sides(o, 3, s -> door(s, DoubleBlockHalf.UPPER));
		c.sides(o, 4, st.band());
	}

	/** The last block of a carriage that another follows: a gangway of black cloth under a low roof. */
	private void gangway(Car c, int o, Style st) {
		c.put(o, 1, 0, st.floor());
		for (int h = 2; h <= 4; h++)
			c.sides(o, h, Blocks.BLACK_WOOL.defaultBlockState());
		c.row(o, 5, Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState());
	}

	/** The roof over a block of a car: rounded shoulders, and {@code ridge} along the middle. */
	private void roof(Car c, int o, Style st, BlockState ridge) {
		c.sides(o, 5, s -> stairs(st.roofStairs(), outwards(s).getOpposite()));
		c.put(o, 5, 0, ridge);
	}

	/**
	 * Train controls at {@code a} and a lit blaze burner behind them, as Create wants a conductor: at the front the
	 * controls face the assembly direction and the burner stands behind them; at the rear the other way round.
	 */
	private void cab(int a, int h, boolean rear) {
		Direction back = rear ? Direction.WEST : Direction.EAST;
		put(a, h, 0, AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(ControlsBlock.FACING, back));
		put(a + back.getStepX(), h, 0, AllBlocks.BLAZE_BURNER.getDefaultState()
			.setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING)
			.setValue(BlazeBurnerBlock.FACING, back.getOpposite()));
	}

	private void bogey(int a, boolean large) {
		put(a, 1, 0, (large ? AllBlocks.LARGE_BOGEY : AllBlocks.SMALL_BOGEY).getDefaultState()
			.setValue(AbstractBogeyBlock.AXIS, Direction.Axis.X));
	}

	/** The side of the train that {@code s} lies on, seen from its middle. */
	private static Direction outwards(int s) {
		return s > 0 ? Direction.SOUTH : Direction.NORTH;
	}

	/** A door, a window or a grille stands at the outer edge of its block when it faces into the train. */
	private static BlockState door(int s, DoubleBlockHalf half) {
		return AllBlocks.TRAIN_DOOR.getDefaultState().setValue(DoorBlock.FACING, outwards(s).getOpposite())
			.setValue(DoorBlock.HALF, half);
	}

	private static BlockState window(int s) {
		return shutter(AllBlocks.FRAMED_GLASS_TRAPDOOR.get(), s);
	}

	private static BlockState grille(int s) {
		return shutter(Blocks.IRON_TRAPDOOR, s);
	}

	private static BlockState shutter(Block trapdoor, int s) {
		return trapdoor.defaultBlockState().setValue(TrapDoorBlock.OPEN, true).setValue(TrapDoorBlock.FACING,
			outwards(s).getOpposite());
	}

	/** Stairs that rise towards {@code high}. */
	private static BlockState stairs(Block stairs, Direction high) {
		return stairs.defaultBlockState().setValue(StairBlock.FACING, high);
	}

	private static BlockState topSlab(Block slab) {
		return slab.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
	}

	/** A small red lamp on the front of the block behind it. */
	private static BlockState tailLight(Car c) {
		return Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, c.inwards()
			.getOpposite());
	}

	private static BlockState coupler() {
		return Blocks.CHAIN.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
	}

	private static Block block(String name) {
		return block(ResourceLocation.withDefaultNamespace(name));
	}

	private static Block create(String name) {
		return block(ResourceLocation.fromNamespaceAndPath("create", name));
	}

	private static Block block(ResourceLocation id) {
		return BuiltInRegistries.BLOCK.getOptional(id).orElseThrow(() -> new IllegalStateException("no block " + id));
	}

	private void put(int a, int h, int s, BlockState state) {
		if (h < 1 || h > HEIGHT || Math.abs(s) > 1)
			throw new IllegalArgumentException("outside the loading gauge: " + a + ", " + h + ", " + s);
		long key = key(a, h, s);
		parts.remove(key);
		parts.put(key, new Part(a, h, s, state));
	}

	private static long key(int a, int h, int s) {
		return ((long) a << 16) | ((long) h << 8) | (s + 1);
	}
}
