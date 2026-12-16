package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.world.StationStyle.Lay;
import cz.brunty.railgen.world.StationStyle.Roof;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

class TracksideTest {

	@Test
	void stairsLaidForSnowHoldNoLantern() {
		Roof snowed = StationStyles.style("brick").snowed().roof();
		assertEquals(Lay.SNOWED, snowed.lay());
		assertFalse(Builder.holdsLantern(Builder.tile(snowed, Direction.NORTH)));
	}

	@Test
	void theLanternOfEveryStylesToolShedHangsFromARoofThatHoldsIt() {
		for (String name : StationStyles.names())
			for (StationStyle st : List.of(StationStyles.style(name), StationStyles.style(name).snowed()))
				for (Direction ascent : Direction.Plane.HORIZONTAL) {
					BlockState over = Trackside.overLantern(st.roof(), ascent);
					String where = name + ", " + st.roof().lay() + ", climbing " + ascent + ": " + over;
					assertTrue(Builder.holdsLantern(over), where);
					if (st.roof().lay() != Lay.SNOWED)
						assertEquals(Builder.tile(st.roof(), ascent), over, "a roof that holds it keeps its tile, " + where);
				}
	}
}
