package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.DimensionDataStorage;

class PlanVersionTest {

	@TempDir
	Path data;

	@Test
	void theRecordIsOnDiskAsTheDataStorageReadsItOnceWritten() throws IOException {
		PlanVersion record = new PlanVersion(2);
		record.setDirty();
		record.write(data.resolve(PlanVersion.ID + ".dat"), RegistryAccess.EMPTY);
		assertFalse(record.isDirty(), "the data storage must not write it again");

		CompoundTag saved = new DimensionDataStorage(data.toFile(), null, RegistryAccess.EMPTY).readTagFromDisk(
			PlanVersion.ID, null, 0);
		assertEquals(2, saved.getCompound("data").getInt("version"));
		assertTrue(saved.contains("DataVersion"));
	}

	@Test
	void aRecordThatCannotBeWrittenStopsTheServer() {
		PlanVersion record = new PlanVersion(2);
		record.setDirty();
		Path missing = data.resolve("missing").resolve(PlanVersion.ID + ".dat");
		IllegalStateException e = assertThrows(IllegalStateException.class, () -> record.write(missing,
			RegistryAccess.EMPTY));
		assertTrue(e.getMessage().contains(missing.toString()), e.getMessage());
		assertTrue(record.isDirty());
	}
}
