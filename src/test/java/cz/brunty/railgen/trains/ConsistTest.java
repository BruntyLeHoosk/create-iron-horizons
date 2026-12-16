package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class ConsistTest {

	/** Create's default limits, which most servers keep. */
	private static final int MAX_ASSEMBLY_LENGTH = 128;
	private static final int MAX_BOGEY_COUNT = 20;

	private static List<Consist> all() {
		List<Consist> all = new ArrayList<>(List.of(Consist.regional()));
		for (int coaches = Consist.MIN_COACHES; coaches <= Consist.MAX_COACHES; coaches++)
			all.add(Consist.colossus(coaches));
		return all;
	}

	@Test
	void createCanAssembleEveryTrain() {
		for (Consist consist : all()) {
			assertEquals(1, consist.cars().getFirst().bogeyA(), "the frontmost bogey stands beside the station's block");
			assertTrue(consist.length() <= MAX_ASSEMBLY_LENGTH, consist.length() + " blocks");
			assertTrue(consist.bogeys() <= MAX_BOGEY_COUNT, consist.bogeys() + " bogeys");
			int before = -Consist.MIN_BOGEY_GAP;
			for (Consist.Car car : consist.cars()) {
				assertTrue(car.bogeyA() - before >= Consist.MIN_BOGEY_GAP, "bogeys too close at " + car.bogeyA());
				assertTrue(car.bogeyB() - car.bogeyA() >= Consist.MIN_BOGEY_GAP, "bogeys too close in " + car);
				before = car.bogeyB();
			}
		}
	}

	@Test
	void carriagesStandEndToEndAndKeepToTheGaugeOnTheTightestCurves() {
		for (Consist consist : all()) {
			int next = consist.front();
			for (Consist.Car car : consist.cars()) {
				assertEquals(next, car.from(), "a gap or an overlap before " + car);
				next = car.to() + 1;
				assertTrue(car.bogeyB() - car.bogeyA() <= Consist.MAX_WHEELBASE, "wheelbase of " + car);
				// a nose's coupler is a chain on the centre line, which swings out no further than the nose itself
				int nose = car.kind() == Consist.Kind.CAB || car.kind() == Consist.Kind.POWER ? 1 : 0;
				int front = car.bogeyA() - car.from() - (car.flipped() ? 0 : nose);
				int rear = car.to() - car.bogeyB() - (car.flipped() ? nose : 0);
				assertTrue(front <= Consist.MAX_OVERHANG && rear <= Consist.MAX_OVERHANG, "overhang of " + car);
			}
		}
	}

	@Test
	void aRegionalTrainStandsClearOfTheBranchPointsAtBothEnds() {
		Consist regional = Consist.regional();
		assertEquals(3, regional.cars().size());
		assertTrue(regional.bogeySpan() <= Consist.REGIONAL_BOGEY_SPAN, "bogeys span " + regional.bogeySpan());
		assertEquals(33, regional.overall());
	}

	@Test
	void carriagesAndTheBogeysOfTheEndCarsMirrorEachOther() {
		for (Consist consist : all()) {
			int sum = consist.front() + consist.end();
			List<Consist.Car> cars = consist.cars();
			for (int i = 0; i < cars.size(); i++) {
				Consist.Car car = cars.get(i);
				Consist.Car mirror = cars.get(cars.size() - 1 - i);
				assertEquals(sum - car.from(), mirror.to(), "the ends of " + car + " and " + mirror);
				if (car.kind() == Consist.Kind.CAB || car.kind() == Consist.Kind.POWER) {
					assertEquals(sum - car.bogeyA(), mirror.bogeyB(), "the bogeys of " + car + " and " + mirror);
					assertEquals(i > 0, car.flipped(), "the nose of " + car);
				}
			}
		}
	}

	@Test
	void theShortestColossusFitsTheStraightEveryHubHas() {
		Consist shortest = Consist.colossus(Consist.MIN_COACHES);
		assertTrue(shortest.end() <= Consist.SURE_STRAIGHT, "needs " + shortest.end() + " blocks of straight track");
		assertEquals(1, shortest.cars().stream().filter(c -> c.kind() == Consist.Kind.LOUNGE).count());
		assertEquals(Consist.MIN_COACHES, Consist.colossusCoaches(Consist.SURE_STRAIGHT, MAX_BOGEY_COUNT));
	}

	@Test
	void theColossusTakesAsManyCoachesAsTheTrackAndTheBogeyLimitAllow() {
		assertEquals(0, Consist.colossusCoaches(Consist.colossus(Consist.MIN_COACHES).end() - 1, MAX_BOGEY_COUNT));
		assertEquals(Consist.MAX_COACHES, Consist.colossusCoaches(MAX_ASSEMBLY_LENGTH - 1, MAX_BOGEY_COUNT));
		assertEquals(4, Consist.colossusCoaches(Consist.colossus(5).end() - 1, MAX_BOGEY_COUNT));
		assertEquals(4, Consist.colossusCoaches(MAX_ASSEMBLY_LENGTH - 1, 12));
		assertEquals(0, Consist.colossusCoaches(MAX_ASSEMBLY_LENGTH - 1, 8));
	}
}
