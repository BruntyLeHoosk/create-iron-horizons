package cz.brunty.railgen.trains;

import java.util.ArrayList;
import java.util.List;

/**
 * The carriages of a train and where they stand along the track before Create assembles it: {@code a} counts blocks
 * from the station's track block in the assembly direction, towards the train's rear. Create wants the frontmost
 * bogey at 1, so a nose reaches to 0 and beyond, back over the track the train came by.
 *
 * <p>The network sets the sizes. Its tightest curves have a radius of about ten blocks and its loading gauge is five
 * wide, so the bogeys of a three-wide carriage stand at most {@link #MAX_WHEELBASE} apart and its ends reach at most
 * {@link #MAX_OVERHANG} blocks past them. A hub's main line runs straight for {@link #SURE_STRAIGHT} blocks beyond its
 * station, and its branches leave it 30 blocks from the station: a regional train has to stand clear of those points
 * to set back over them, so its bogeys span no more than {@link #REGIONAL_BOGEY_SPAN}.
 */
public record Consist(List<Car> cars) {

	public enum Kind {
		/** A regional train's car with the driver's cab. */
		CAB,
		/** A regional train's middle car, under the pantograph. */
		MIDDLE,
		/** A power car of the Colossus. */
		POWER,
		/** A coach of the Colossus with seats. */
		COACH,
		/** The observation car of the Colossus, under a glass roof. */
		LOUNGE
	}

	/**
	 * A carriage whose blocks run from {@code from} to {@code to}, on bogeys at {@code bogeyA} and {@code bogeyB}.
	 * {@code flipped}: its nose points to the train's rear.
	 */
	public record Car(Kind kind, int from, int to, int bogeyA, int bogeyB, boolean flipped) {
		public int length() {
			return to - from + 1;
		}
	}

	public static final int MAX_WHEELBASE = 9;
	public static final int MAX_OVERHANG = 3;
	public static final int SURE_STRAIGHT = 64;
	public static final int REGIONAL_BOGEY_SPAN = 26;
	/** Create wants a train's bogeys at least this far apart. */
	public static final int MIN_BOGEY_GAP = 3;

	static final int CAB_CAR = 12;
	static final int MIDDLE_CAR = 9;
	static final int POWER_CAR = 14;
	static final int COACH = 13;
	public static final int MIN_COACHES = 3;
	public static final int MAX_COACHES = 7;

	/** A cab car at each end and a car between; the couplers reach a block beyond the noses. */
	public static Consist regional() {
		List<Car> cars = new ArrayList<>();
		cars.add(new Car(Kind.CAB, -2, CAB_CAR - 3, 1, 7, false));
		int middle = CAB_CAR - 2;
		cars.add(new Car(Kind.MIDDLE, middle, middle + MIDDLE_CAR - 1, middle + 1, middle + MIDDLE_CAR - 2, false));
		int rear = middle + MIDDLE_CAR;
		cars.add(new Car(Kind.CAB, rear, rear + CAB_CAR - 1, rear + 2, rear + 8, true));
		return new Consist(List.copyOf(cars));
	}

	/** A power car at each end and {@code coaches} coaches between, the middle one the observation car. */
	public static Consist colossus(int coaches) {
		List<Car> cars = new ArrayList<>();
		cars.add(new Car(Kind.POWER, -2, POWER_CAR - 3, 1, 9, false));
		int from = POWER_CAR - 2;
		for (int i = 0; i < coaches; i++, from += COACH)
			cars.add(new Car(i == coaches / 2 ? Kind.LOUNGE : Kind.COACH, from, from + COACH - 1, from + 2, from + 10,
				false));
		cars.add(new Car(Kind.POWER, from, from + POWER_CAR - 1, from + 2, from + 10, true));
		return new Consist(List.copyOf(cars));
	}

	/**
	 * The most coaches of a Colossus that fits on {@code straight} blocks of straight track beyond the station's own
	 * with at most {@code maxBogeys} bogeys, or 0 if not even the fewest do.
	 */
	public static int colossusCoaches(int straight, int maxBogeys) {
		for (int n = MAX_COACHES; n >= MIN_COACHES; n--) {
			Consist consist = colossus(n);
			if (consist.end() <= straight && consist.bogeys() <= maxBogeys)
				return n;
		}
		return 0;
	}

	/** The frontmost block: 0 over the station's track block, less where the nose reaches beyond it. */
	public int front() {
		return cars.getFirst().from();
	}

	/** The rearmost block, and so the blocks of straight track the train needs beyond the station's own. */
	public int end() {
		return cars.getLast().to();
	}

	/** Blocks along the track from the station's track block to the train's rear, as Create's limit counts them. */
	public int length() {
		return end() + 1;
	}

	/** Every block the train covers along the track, nose to tail. */
	public int overall() {
		return end() - front() + 1;
	}

	public int bogeys() {
		return 2 * cars.size();
	}

	/** Blocks from the frontmost bogey to the rearmost. */
	public int bogeySpan() {
		return cars.getLast().bogeyB() - cars.getFirst().bogeyA();
	}
}
