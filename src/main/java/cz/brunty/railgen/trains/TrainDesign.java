package cz.brunty.railgen.trains;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * The blocks of a train as it stands in front of a station before Create assembles it. Positions are relative to the
 * station's track block: {@code a} along the track in the assembly direction (away from the station, towards the
 * train's rear), {@code h} above the track (the bogeys stand at 1) and {@code s} across it, positive to the right of
 * the assembly direction. States are for a train assembled eastwards; {@link TrainAssembler} turns them.
 *
 * <p>Every train keeps to the loading gauge the generator clears: three blocks wide and five high. It has a driver's
 * cab at both ends, a lit blaze burner behind the controls for a conductor, so it runs its schedule both ways.
 */
public final class TrainDesign {

	/** The highest {@code h}: the generator keeps five blocks above the track clear. */
	public static final int HEIGHT = 5;

	public record Part(int a, int h, int s, BlockState state) {}

	/** A carriage's blocks run from {@code from} to {@code to} along the track. */
	public record Carriage(int from, int to) {}

	/** The colours of the regional trains, in the order they are numbered: the blocks' dye and the map's colour. */
	private static final DyeColor[] DYES = { DyeColor.RED, DyeColor.BLUE, DyeColor.GREEN, DyeColor.ORANGE,
		DyeColor.PURPLE, DyeColor.CYAN, DyeColor.YELLOW, DyeColor.MAGENTA, DyeColor.LIME, DyeColor.LIGHT_BLUE,
		DyeColor.PINK, DyeColor.BROWN };
	private static final int[] MAP_COLORS = { 0xFF5A4F, 0x5B8CFF, 0x4ED168, 0xFF9F43, 0xB07CFF, 0x3FD4E0, 0xFFE14D,
		0xFF6BD5, 0xA3E635, 0x7CC8FF, 0xFF9EC8, 0xC08A5B };
	public static final int COLOSSUS_COLOR = 0xF2CC60;

	static final int REGIONAL_CAR = 9;
	static final int POWER_CAR = 13;
	static final int COACH = 12;
	public static final int MIN_COACHES = 3;
	public static final int MAX_COACHES = 6;

	private final Map<Long, Part> parts = new LinkedHashMap<>();
	private final List<Carriage> carriages = new ArrayList<>();
	private final int mapColor;
	private int length;

	private TrainDesign(int mapColor) {
		this.mapColor = mapColor;
	}

	public Collection<Part> parts() {
		return parts.values();
	}

	public List<Carriage> carriages() {
		return carriages;
	}

	/** Blocks along the track from the station's track block, which the train's front stands over. */
	public int length() {
		return length;
	}

	/** RGB of the train on the railway map. */
	public int mapColor() {
		return mapColor;
	}

	public static int regionalColor(int number) {
		return MAP_COLORS[Math.floorMod(number - 1, MAP_COLORS.length)];
	}

	public static DyeColor regionalDye(int number) {
		return DYES[Math.floorMod(number - 1, DYES.length)];
	}

	// ---- regional trains -------------------------------------------------------------------------------------------

	/** Three cars in the colour of its number: a cab car at each end and a coach between, sliding doors on both sides. */
	public static TrainDesign regional(int number) {
		DyeColor dye = regionalDye(number);
		TrainDesign d = new TrainDesign(regionalColor(number));
		BlockState body = concrete(dye);
		d.regionalCar(0, body, dye, -1);
		d.regionalCar(REGIONAL_CAR + 1, body, dye, 0);
		d.regionalCar(2 * (REGIONAL_CAR + 1), body, dye, 1);
		return d;
	}

	/**
	 * A car with its floor just above the bogeys, level with the platforms, so its doors open onto them. {@code cab}:
	 * -1 at the front, where the station is; 1 at the rear; 0 none.
	 */
	private void regionalCar(int a0, BlockState body, DyeColor dye, int cab) {
		int last = REGIONAL_CAR - 1;
		carriages.add(new Carriage(a0, a0 + last));
		BlockState stripe = Blocks.WHITE_CONCRETE.defaultBlockState();
		BlockState window = Blocks.GLASS.defaultBlockState();
		for (int o = 0; o <= last; o++) {
			int a = a0 + o;
			boolean end = o == 0 || o == last;
			put(a, 1, 0, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
			put(a, 5, 0, Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
			for (int s = -1; s <= 1; s += 2) {
				put(a, 2, s, body);
				put(a, 3, s, end ? body : window);
				put(a, 4, s, end ? body : stripe);
				put(a, 5, s, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
			}
			if (end) {
				put(a, 2, 0, body);
				put(a, 3, 0, window);
				put(a, 4, 0, body);
			}
		}
		bogey(a0 + 1, false);
		bogey(a0 + last - 1, false);
		doors(a0 + 4, 2);
		BlockState seat = AllBlocks.SEATS.get(dye == DyeColor.GRAY ? DyeColor.LIGHT_GRAY : DyeColor.GRAY)
			.getDefaultState();
		if (cab == -1) {
			put(a0, 2, 0, headlight());
			cab(a0 + 1, 2, false);
			put(a0 + 6, 2, 0, seat);
			put(a0 + 6, 4, 0, lantern());
		} else if (cab == 1) {
			put(a0 + last, 2, 0, headlight());
			cab(a0 + last - 1, 2, true);
			put(a0 + 2, 2, 0, seat);
			put(a0 + 2, 4, 0, lantern());
		} else {
			put(a0 + 2, 2, 0, seat);
			put(a0 + 6, 2, 0, seat);
			put(a0 + 2, 4, 0, lantern());
			put(a0 + 6, 4, 0, lantern());
		}
	}

	// ---- the Colossus ----------------------------------------------------------------------------------------------

	/** Blocks along the track the Colossus needs with {@code coaches} coaches between its two power cars. */
	public static int colossusLength(int coaches) {
		return 2 * POWER_CAR + coaches * (COACH + 1) + 1;
	}

	/** Bogeys under the Colossus with {@code coaches} coaches: two under every carriage. */
	public static int colossusBogeys(int coaches) {
		return 2 * (coaches + 2);
	}

	/**
	 * The most coaches that fit on {@code straight} blocks of straight track with at most {@code maxBogeys} bogeys,
	 * or 0 if not even the fewest do.
	 */
	public static int colossusCoaches(int straight, int maxBogeys) {
		for (int n = MAX_COACHES; n >= MIN_COACHES; n--)
			if (colossusLength(n) <= straight && colossusBogeys(n) <= maxBogeys)
				return n;
		return 0;
	}

	/**
	 * The Colossus: an express of black and brass on large bogeys, a streamlined power car at each end with brass
	 * buffers, a copper roof and lightning rods, and tall coaches with a lower and an upper row of windows under a
	 * brass band, sliding doors and lanterns; the middle coach is an observation car with a glass roof.
	 */
	public static TrainDesign colossus(int coaches) {
		TrainDesign d = new TrainDesign(COLOSSUS_COLOR);
		d.powerCar(0, false);
		for (int i = 0; i < coaches; i++)
			d.coach(POWER_CAR + 1 + i * (COACH + 1), i == coaches / 2, i % 2 == 0 ? DyeColor.RED : DyeColor.BLACK);
		d.powerCar(POWER_CAR + 1 + coaches * (COACH + 1), true);
		return d;
	}

	private void powerCar(int a0, boolean rear) {
		int last = POWER_CAR - 1;
		carriages.add(new Carriage(a0, a0 + last));
		BlockState black = Blocks.BLACK_CONCRETE.defaultBlockState();
		BlockState brass = AllBlocks.BRASS_BLOCK.getDefaultState();
		BlockState band = AllBlocks.BRASS_CASING.getDefaultState();
		BlockState vent = AllBlocks.INDUSTRIAL_IRON_BLOCK.getDefaultState();
		BlockState glass = Blocks.GLASS.defaultBlockState();
		BlockState roof = Blocks.WAXED_CUT_COPPER.defaultBlockState();
		BlockState roofEdge = Blocks.WAXED_CUT_COPPER_SLAB.defaultBlockState();
		for (int o = 0; o <= last; o++) {
			int a = a0 + (rear ? last - o : o);
			if (o == 0) {
				// the nose: brass buffers, a headlight, the windscreen and a sloping copper top
				put(a, 1, -1, brass);
				put(a, 1, 0, black);
				put(a, 1, 1, brass);
				for (int s = -1; s <= 1; s++) {
					put(a, 2, s, s == 0 ? headlight() : black);
					put(a, 3, s, glass);
					put(a, 4, s, roofEdge);
				}
				continue;
			}
			boolean cabin = o <= 3;
			for (int s = -1; s <= 1; s += 2) {
				put(a, 2, s, black);
				put(a, 3, s, cabin ? glass : band);
				put(a, 4, s, o == 1 ? glass : cabin ? glass : o % 2 == 0 ? black : vent);
				put(a, 5, s, roofEdge);
			}
			put(a, 2, 0, vent);
			if (o == 1) {
				put(a, 4, 0, glass);
				put(a, 5, 0, roofEdge);
			} else
				put(a, 5, 0, o == 6 || o == 9 ? Blocks.LIGHTNING_ROD.defaultBlockState() : roof);
			if (!cabin) {
				put(a, 3, 0, vent);
				put(a, 4, 0, vent);
			}
			if (o == last)
				for (int s = -1; s <= 1; s++)
					put(a, 1, s, s == 0 ? black : brass);
		}
		// the cab: controls with the burner behind them, looking out of the windscreen
		cab(a0 + (rear ? last - 2 : 2), 3, rear);
		bogey(a0 + (rear ? last - 1 : 1), true);
		bogey(a0 + (rear ? last - 10 : 10), true);
	}

	private void coach(int a0, boolean observation, DyeColor seats) {
		int last = COACH - 1;
		carriages.add(new Carriage(a0, a0 + last));
		BlockState black = Blocks.BLACK_CONCRETE.defaultBlockState();
		BlockState band = AllBlocks.BRASS_CASING.getDefaultState();
		BlockState glass = Blocks.GLASS.defaultBlockState();
		BlockState roof = observation ? glass : Blocks.WAXED_CUT_COPPER.defaultBlockState();
		BlockState roofEdge = observation ? glass : Blocks.WAXED_CUT_COPPER_SLAB.defaultBlockState();
		BlockState floor = Blocks.DARK_OAK_SLAB.defaultBlockState();
		for (int o = 0; o <= last; o++) {
			int a = a0 + o;
			boolean end = o == 0 || o == last;
			put(a, 1, 0, floor);
			for (int s = -1; s <= 1; s += 2) {
				if (end)
					put(a, 1, s, black);
				put(a, 2, s, end ? black : glass);
				put(a, 3, s, band);
				put(a, 4, s, end ? black : glass);
				put(a, 5, s, roofEdge);
			}
			put(a, 5, 0, roof);
			if (end) {
				put(a, 2, 0, black);
				put(a, 3, 0, band);
				put(a, 4, 0, black);
			}
		}
		bogey(a0 + 1, true);
		bogey(a0 + last - 1, true);
		doors(a0 + 2, 2);
		doors(a0 + last - 2, 2);
		BlockState seat = AllBlocks.SEATS.get(seats).getDefaultState();
		for (int o = 4; o <= last - 4; o++)
			put(a0 + o, 2, 0, seat);
		if (!observation) {
			put(a0 + 3, 4, 0, lantern());
			put(a0 + last - 3, 4, 0, lantern());
		}
	}

	// ---- parts -----------------------------------------------------------------------------------------------------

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

	/** Sliding train doors in both side walls, two blocks high from {@code h}, which Create opens at stations. */
	private void doors(int a, int h) {
		for (int s = -1; s <= 1; s += 2) {
			Direction inwards = s > 0 ? Direction.NORTH : Direction.SOUTH;
			BlockState door = AllBlocks.TRAIN_DOOR.getDefaultState().setValue(DoorBlock.FACING, inwards);
			put(a, h, s, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
			put(a, h + 1, s, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
		}
	}

	private static BlockState headlight() {
		return Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
	}

	private static BlockState lantern() {
		return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
	}

	private static BlockState concrete(DyeColor dye) {
		return BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(dye.getName() + "_concrete"))
			.defaultBlockState();
	}

	private void put(int a, int h, int s, BlockState state) {
		if (h < 1 || h > HEIGHT || Math.abs(s) > 1)
			throw new IllegalArgumentException("outside the loading gauge: " + a + ", " + h + ", " + s);
		long key = ((long) a << 16) | ((long) h << 8) | (s + 1);
		parts.remove(key);
		parts.put(key, new Part(a, h, s, state));
		length = Math.max(length, a + 1);
	}
}
