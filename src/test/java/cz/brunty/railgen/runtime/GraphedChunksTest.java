package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;

class GraphedChunksTest {

	@Test
	void thePlanVersionIsKeptAcrossASave() {
		CompoundTag tag = new CompoundTag();
		tag.putInt(GraphedChunks.PLAN_VERSION, 2);
		CompoundTag saved = GraphedChunks.load(tag, RegistryAccess.EMPTY).save(new CompoundTag(), RegistryAccess.EMPTY);
		assertEquals(2, saved.getInt(GraphedChunks.PLAN_VERSION));
	}

	@Test
	void aRecordOfVersion010StaysWithoutAPlanVersion() {
		CompoundTag saved = GraphedChunks.load(new CompoundTag(), RegistryAccess.EMPTY).save(new CompoundTag(),
			RegistryAccess.EMPTY);
		assertFalse(saved.contains(GraphedChunks.PLAN_VERSION));
	}
}
