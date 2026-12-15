package cz.brunty.railgen.mixin;

import java.util.OptionalInt;
import java.util.function.Predicate;

import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Opens the generator's walk down one column of terrain, which the planner needs with a test of its own: the public
 * ways in find either one height per walk or the whole column down to the bottom of the world.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public interface NoiseColumnInvoker {

	@Invoker("iterateNoiseColumn")
	OptionalInt create_railgen$iterateNoiseColumn(LevelHeightAccessor level, RandomState random, int x, int z,
		MutableObject<NoiseColumn> column, Predicate<BlockState> stoppingState);
}
