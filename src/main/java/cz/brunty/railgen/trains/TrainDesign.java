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
import com.simibubi.create.content.decoration.copycat.CopycatPanelBlock;
import com.simibubi.create.content.decoration.copycat.CopycatStepBlock;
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
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;

/**
 * The blocks of a train as it stands in front of a station before Create assembles it. Positions are relative to the
 * station's track block: {@code a} along the track in the assembly direction (away from the station, towards the
 * train's rear), {@code h} above the track (the bogeys stand at 1) and {@code s} across it, positive to the right of
 * the assembly direction. States are for a train assembled eastwards; {@link TrainAssembler} turns them.
 *
 * <p>Every train keeps to the loading gauge the generator clears: three blocks wide and five high. So that it is
 * nearly as wide inside, its side walls are thin where passengers are: copycat panels of Create's, which take the
 * look of any block and so carry the train's colours, with windows of glass trapdoors flush with them and with the
 * sliding doors. Floors are level with the doors, a step above the platforms. A train has a driver's cab at both
 * ends, a lit blaze burner behind the controls for a conductor, so it runs its schedule both ways. Carriages stand
 * end to end; their last blocks are black gangways, which hide how the ends cut into each other on a curve.
 */
public final class TrainDesign {

	/** The highest {@code h}: the generator keeps five blocks above the track clear. */
	public static final int HEIGHT = 5;

	/** {@code material}: what a copycat block of Create's looks like, else null. */
	public record Part(int a, int h, int s, BlockState state, BlockState material) {}

	/** A carriage's blocks run from {@code from} to {@code to} along the track. */
	public record Carriage(int from, int to) {}

	public static final int COLOSSUS_COLOR = 0xF2CC60;

	/** What the cars of the Colossus are built of: {@code body} is its walls, thin where passengers are. */
	private record Style(BlockState floor, BlockState body, BlockState roof, Block roofStairs, BlockState light) {}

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

	/** The blocks of the carriage that has the most: Create limits what one contraption may move. */
	public int largestCarriage() {
		return largestCarriage(parts.values(), carriages);
	}

	static int largestCarriage(Collection<Part> parts, List<Carriage> carriages) {
		int largest = 0;
		for (Carriage c : carriages)
			largest = Math.max(largest, (int) parts.stream().filter(p -> p.a() >= c.from() && p.a() <= c.to()).count());
		return largest;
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
	 * Three cars in the livery of its number: a cab car at each end and a car between under the pantograph. Their
	 * sides are thin panels in the livery's colours, the windows in a band of their own that runs on beside the
	 * doors. The nose slopes up from the headlights over the coupler to a dark windscreen, which leans back under
	 * the front of the roof. Each car has sliding doors over a step on both sides, seats in the train's colour along
	 * its middle and light rods under the roof; its machinery hangs below the floor between the bogeys, behind
	 * skirts.
	 */
	public static TrainDesign regional(int number) {
		Livery livery = Livery.of(number);
		TrainDesign d = new TrainDesign(Consist.regional(), livery.mapColor());
		Coat coat = new Coat(topSlab(create("polished_cut_deepslate_slab")), block(livery.main().getName() + "_concrete")
			.defaultBlockState(), block(livery.pillar()).defaultBlockState(), block(livery.upper()).defaultBlockState(),
			block(livery.face()), block(livery.roof()), AllBlocks.SEATS.get(livery.main()).getDefaultState());
		for (Consist.Car car : d.consist.cars())
			if (car.kind() == Consist.Kind.CAB)
				d.cabCar(car, coat);
			else
				d.middleCar(car, coat);
		return d;
	}

	/**
	 * The colours of a regional train: the walls below the windows, between them and above them, the nose and the
	 * roof, which both have stairs and slabs of their own.
	 */
	private record Coat(BlockState floor, BlockState lower, BlockState pillar, BlockState upper, Block face, Block roof,
		BlockState seat) {

		BlockState eaves() {
			return shaped(roof, "_slab").defaultBlockState();
		}

		BlockState ridge() {
			return roof.defaultBlockState();
		}

		BlockState skirt() {
			return create("polished_cut_deepslate").defaultBlockState();
		}
	}

	private void cabCar(Consist.Car at, Coat coat) {
		Car c = new Car(at);
		BlockState iron = AllBlocks.INDUSTRIAL_IRON_BLOCK.getDefaultState();
		BlockState glass = Blocks.BLACK_STAINED_GLASS.defaultBlockState();
		// the nose: the coupler between headlights over the red ends of a beam, a bonnet that slopes up to a dark
		// windscreen which leans back in two steps, and the front of the roof above it
		c.put(1, 1, 0, iron);
		c.sides(1, 1, Blocks.RED_CONCRETE.defaultBlockState());
		c.put(0, 1, 0, coupler());
		for (int s = -1; s <= 1; s += 2)
			c.copy(0, 1, s, step(c.inwards(), Half.TOP), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
		c.row(0, 2, stairs(shaped(coat.face(), "_stairs"), c.inwards()));
		c.row(1, 2, coat.face().defaultBlockState());
		c.row(1, 3, glass);
		c.row(2, 1, coat.floor());
		c.clad(2, 2, coat.lower());
		c.sides(2, 3, glass);
		c.row(2, 4, glass);
		c.sides(2, 5, coat.eaves());
		c.put(2, 5, 0, stairs(shaped(coat.roof(), "_stairs"), c.inwards()));
		// the cab: the driver behind the controls, between side windows
		for (int o = 3; o <= 4; o++) {
			bay(c, o, coat, o < 4);
			lid(c, o, coat, coat.ridge());
		}
		cab(c.a(2), 2, at.flipped());
		for (int o = 5; o <= 10; o++) {
			if (o == 7)
				doorway(c, o, coat);
			else
				bay(c, o, coat, o != 6 && o != 8);
			lid(c, o, coat, o == 6 ? fan() : coat.ridge());
		}
		gangway(c, 11, coat.floor());
		lid(c, 11, coat, coat.ridge());
		for (int o : new int[] { 5, 6, 9, 10 })
			c.put(o, 2, 0, coat.seat());
		for (int o = 5; o <= 8; o++)
			c.put(o, 1, 0, iron);
		skirt(c, 5, coat);
		skirt(c, 6, coat);
		c.put(5, 4, 0, light());
		c.put(9, 4, 0, light());
		bogey(c.a(3), false);
		bogey(c.a(9), false);
	}

	private void middleCar(Consist.Car at, Coat coat) {
		Car c = new Car(at);
		gangway(c, 0, coat.floor());
		gangway(c, 8, coat.floor());
		for (int o = 0; o <= 8; o++) {
			if (o == 4)
				doorway(c, o, coat);
			else if (o > 0 && o < 8)
				bay(c, o, coat, o != 3 && o != 5);
			// the pantograph stands over the doors in a well in the roof
			if (o < 3 || o > 5) {
				lid(c, o, coat, coat.ridge());
				continue;
			}
			lid(c, o, coat, o == 4 ? Blocks.LIGHTNING_ROD.defaultBlockState().setValue(LightningRodBlock.FACING,
				Direction.NORTH) : AllBlocks.ANDESITE_BARS.getDefaultState());
			c.put(o, 4, 0, topSlab(shaped(coat.roof(), "_slab")));
		}
		for (int o : new int[] { 1, 2, 6, 7 })
			c.put(o, 2, 0, coat.seat());
		for (int o = 3; o <= 5; o++)
			c.put(o, 1, 0, AllBlocks.INDUSTRIAL_IRON_BLOCK.getDefaultState());
		skirt(c, 3, coat);
		skirt(c, 5, coat);
		c.put(2, 4, 0, light());
		c.put(6, 4, 0, light());
		bogey(c.a(1), false);
		bogey(c.a(7), false);
	}

	/** The roof over a block of a regional car: thin at its edges, and {@code ridge} along the middle. */
	private void lid(Car c, int o, Coat coat, BlockState ridge) {
		c.sides(o, 5, coat.eaves());
		c.put(o, 5, 0, ridge);
	}

	/**
	 * A block of a regional car: the floor from wall to wall and thin walls, with windows or, where it is not
	 * {@code glazed}, a pillar between them.
	 */
	private void bay(Car c, int o, Coat coat, boolean glazed) {
		c.row(o, 1, coat.floor());
		c.clad(o, 2, coat.lower());
		if (glazed)
			c.sides(o, 3, s -> window(s));
		else
			c.clad(o, 3, coat.pillar());
		c.clad(o, 4, coat.upper());
	}

	/** The floor at both walls as deep as the machinery that hangs under it. */
	private void skirt(Car c, int o, Coat coat) {
		c.sides(o, 1, coat.skirt());
	}

	private void doorway(Car c, int o, Coat coat) {
		doors(c, o, coat.floor());
		c.clad(o, 4, coat.upper());
	}

	// ---- the Colossus ----------------------------------------------------------------------------------------------

	/**
	 * The Colossus: an express of black riveted plate, which Create outlines in brass, on large bogeys under a roof
	 * of copper shingles. A power car at each end: a copper hood that slopes up from the headlight between brass
	 * buffers to a dark windscreen, a cab high over it, and behind it an engine room with brass grilles and roof
	 * fans that a gangway leads through from the doors at its end. Between them coaches with doors in the middle,
	 * seats, a carpet and lanterns; the middle one is the observation car, glazed to the roof and under a roof of
	 * glass.
	 */
	public static TrainDesign colossus(int coaches) {
		TrainDesign d = new TrainDesign(Consist.colossus(coaches), COLOSSUS_COLOR);
		Style style = new Style(topSlab(Blocks.DARK_OAK_SLAB), AllBlocks.RAILWAY_CASING.getDefaultState(), create(
			"waxed_copper_shingles").defaultBlockState(), create("waxed_copper_shingle_stairs"), Blocks.LANTERN
				.defaultBlockState().setValue(LanternBlock.HANGING, true));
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
		BlockState body = st.body();
		BlockState iron = AllBlocks.INDUSTRIAL_IRON_BLOCK.getDefaultState();
		BlockState rise = stairs(Blocks.WAXED_CUT_COPPER_STAIRS, c.inwards());
		Direction ahead = c.inwards().getOpposite();
		// the nose: the coupler before a beam between brass buffers with a tail light each, the headlight behind
		// glass between fairings, and a hood that slopes up to the windscreen
		c.put(1, 1, 0, body);
		c.sides(1, 1, AllBlocks.BRASS_BLOCK.getDefaultState());
		c.put(0, 1, 0, coupler());
		c.sides(0, 1, tailLight(ahead));
		c.sides(1, 2, s -> rounded(rise, s, at.flipped()));
		c.put(1, 2, 0, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
		c.put(0, 2, 0, lens(ahead));
		c.put(2, 1, 0, iron);
		c.row(2, 2, body);
		c.row(2, 3, rise);
		c.row(3, 2, body);
		c.row(3, 3, body);
		c.row(3, 4, Blocks.BLACK_STAINED_GLASS.defaultBlockState());
		c.row(4, 2, body);
		c.sides(4, 3, body);
		c.sides(4, 4, s -> window(s));
		c.row(4, 5, stairs(st.roofStairs(), c.inwards()));
		// the cab, a block above the gangway: the driver behind the controls, side windows and a seat behind
		cab(c.a(5), 3, at.flipped());
		c.put(7, 3, 0, AllBlocks.SEATS.get(DyeColor.RED).getDefaultState());
		for (int o = 5; o <= 7; o++) {
			boolean glazed = o < 7;
			c.put(o, 2, 0, iron);
			c.sides(o, 2, body);
			c.sides(o, 3, body);
			c.sides(o, 4, s -> glazed ? window(s) : body);
			roof(c, o, st.roofStairs(), st.roof());
		}
		// the engine room, with steps up to the cab: brass grilles in its walls
		c.put(8, 2, 0, stairs(Blocks.DARK_OAK_STAIRS, ahead));
		for (int o = 8; o <= 12; o++) {
			c.put(o, 1, 0, st.floor());
			c.sides(o, 2, body);
			if (o == 8 || o == 12)
				c.sides(o, 3, body);
			else
				c.clad(o, 3, AllBlocks.BRASS_BARS.getDefaultState());
			c.sides(o, 4, body);
			roof(c, o, st.roofStairs(), o == 9 || o == 11 ? fan() : st.roof());
		}
		for (int o = 6; o <= 9; o++)
			c.sides(o, 1, body);
		c.put(10, 4, 0, st.light());
		doors(c, 13, st.floor());
		c.sides(13, 4, body);
		roof(c, 13, st.roofStairs(), st.roof());
		bogey(c.a(3), true);
		bogey(c.a(11), true);
	}

	/** A coach with seats of the given colour, or the observation car. */
	private void coach(Consist.Car at, Style st, DyeColor seats) {
		Car c = new Car(at);
		boolean lounge = seats == null;
		BlockState roof = lounge ? create("framed_glass").defaultBlockState() : st.roof();
		for (int o : new int[] { 0, 12 }) {
			gangway(c, o, st.floor());
			roof(c, o, st.roofStairs(), st.roof());
		}
		for (int o = 1; o <= 11; o++) {
			boolean post = o == 1 || o == 5 || o == 7 || o == 11;
			boolean glazed = lounge && !post;
			roof(c, o, st.roofStairs(), o == 6 ? st.roof() : roof);
			c.put(o, 2, 0, Blocks.RED_CARPET.defaultBlockState());
			if (o == 6) {
				doors(c, o, st.floor());
				c.clad(o, 4, st.body());
				continue;
			}
			c.row(o, 1, st.floor());
			c.clad(o, 2, st.body());
			if (post)
				c.clad(o, 3, st.body());
			else
				c.sides(o, 3, s -> window(s));
			if (glazed)
				c.sides(o, 4, s -> window(s));
			else
				c.clad(o, 4, st.body());
		}
		for (int o = 4; o <= 8; o++)
			c.put(o, 1, 0, st.body());
		for (int o : new int[] { 3, 9 }) {
			if (!lounge) {
				c.put(o, 2, 0, AllBlocks.SEATS.get(seats).getDefaultState());
				c.put(o + (o < 6 ? 1 : -1), 2, 0, AllBlocks.SEATS.get(seats).getDefaultState());
			}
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

		/** A copycat block of Create's that looks like {@code material}. */
		void copy(int o, int h, int s, BlockState copycat, BlockState material) {
			TrainDesign.this.put(a(o), h, s, copycat, material);
		}

		/** Thin walls of {@code material} at the outer edges of the blocks on both sides. */
		void clad(int o, int h, BlockState material) {
			for (int s = -1; s <= 1; s += 2)
				copy(o, h, s, panel(outwards(s)), material);
		}
	}

	/** Sliding train doors in both side walls, which Create opens at stations, each over a step up from the platform. */
	private void doors(Car c, int o, BlockState floor) {
		c.put(o, 1, 0, floor);
		c.sides(o, 1, s -> stairs(create("polished_cut_deepslate_stairs"), outwards(s).getOpposite()));
		c.sides(o, 2, s -> door(s, DoubleBlockHalf.LOWER));
		c.sides(o, 3, s -> door(s, DoubleBlockHalf.UPPER));
	}

	/** The last block of a carriage that another follows: a gangway of black cloth. */
	private void gangway(Car c, int o, BlockState floor) {
		c.put(o, 1, 0, floor);
		for (int h = 2; h <= 4; h++)
			c.sides(o, h, Blocks.BLACK_WOOL.defaultBlockState());
	}

	/** The roof over a block of a car: rounded shoulders, and {@code ridge} along the middle. */
	private void roof(Car c, int o, Block roofStairs, BlockState ridge) {
		c.sides(o, 5, s -> stairs(roofStairs, outwards(s).getOpposite()));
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

	/** A door or a window stands at the outer edge of its block when it faces into the train. */
	private static BlockState door(int s, DoubleBlockHalf half) {
		return AllBlocks.TRAIN_DOOR.getDefaultState().setValue(DoorBlock.FACING, outwards(s).getOpposite())
			.setValue(DoorBlock.HALF, half);
	}

	private static BlockState window(int s) {
		return AllBlocks.FRAMED_GLASS_TRAPDOOR.getDefaultState().setValue(TrapDoorBlock.OPEN, true).setValue(
			TrapDoorBlock.FACING, outwards(s).getOpposite());
	}

	/** Stairs that rise towards {@code high}. */
	private static BlockState stairs(Block stairs, Direction high) {
		return stairs.defaultBlockState().setValue(StairBlock.FACING, high);
	}

	/** A copycat panel of Create's at the {@code side} of its block. */
	private static BlockState panel(Direction side) {
		return AllBlocks.COPYCAT_PANEL.getDefaultState().setValue(CopycatPanelBlock.FACING, side.getOpposite());
	}

	/** A copycat step of Create's, half a block high and deep, along the {@code side} of its block. */
	private static BlockState step(Direction side, Half half) {
		return AllBlocks.COPYCAT_STEP.getDefaultState().setValue(CopycatStepBlock.FACING, side).setValue(
			CopycatStepBlock.HALF, half);
	}

	/** A rod of light that hangs from the ceiling. */
	private static BlockState light() {
		return Blocks.END_ROD.defaultBlockState().setValue(RodBlock.FACING, Direction.DOWN);
	}

	/**
	 * Stairs at the front corner of a car on the side that {@code s} lies on, cut back to a quarter so that the corner
	 * is round; those in the middle stay as they are. {@code flipped}: the car's nose points to the train's rear.
	 */
	private static BlockState rounded(BlockState stairs, int s, boolean flipped) {
		return s == 0 ? stairs : stairs.setValue(StairBlock.SHAPE, s < 0 == flipped ? StairsShape.OUTER_LEFT
			: StairsShape.OUTER_RIGHT);
	}

	private static BlockState topSlab(Block slab) {
		return slab.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
	}

	/** A small red lamp on the front of the block behind it. */
	private static BlockState tailLight(Direction ahead) {
		return Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, ahead);
	}

	/** A pane of glass on the front of the lamp behind it: an open trapdoor stands at the far side from its facing. */
	private static BlockState lens(Direction ahead) {
		return AllBlocks.FRAMED_GLASS_TRAPDOOR.getDefaultState().setValue(TrapDoorBlock.OPEN, true).setValue(
			TrapDoorBlock.FACING, ahead);
	}

	/** A fan in the roof, blowing up. */
	private static BlockState fan() {
		return AllBlocks.ENCASED_FAN.getDefaultState().setValue(EncasedFanBlock.FACING, Direction.UP);
	}

	private static BlockState coupler() {
		return Blocks.CHAIN.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
	}

	/** The block called {@code name}, one of Minecraft's unless the name says whose it is. */
	private static Block block(String name) {
		return block(ResourceLocation.parse(name));
	}

	/** The block that {@code block} is called with {@code suffix}: its stairs or its slab. */
	private static Block shaped(Block block, String suffix) {
		ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
		return block(id.withSuffix(suffix));
	}

	private static Block create(String name) {
		return block(ResourceLocation.fromNamespaceAndPath("create", name));
	}

	private static Block block(ResourceLocation id) {
		return BuiltInRegistries.BLOCK.getOptional(id).orElseThrow(() -> new IllegalStateException("no block " + id));
	}

	private void put(int a, int h, int s, BlockState state) {
		put(a, h, s, state, null);
	}

	private void put(int a, int h, int s, BlockState state, BlockState material) {
		if (h < 1 || h > HEIGHT || Math.abs(s) > 1)
			throw new IllegalArgumentException("outside the loading gauge: " + a + ", " + h + ", " + s);
		long key = key(a, h, s);
		parts.remove(key);
		parts.put(key, new Part(a, h, s, state, material));
	}

	private static long key(int a, int h, int s) {
		return ((long) a << 16) | ((long) h << 8) | (s + 1);
	}
}
