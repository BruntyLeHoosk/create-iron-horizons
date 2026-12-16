package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import cz.brunty.railgen.runtime.GraphedChunks;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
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

	@Test
	void aWrittenRecordReadsBack() {
		Path file = data.resolve(PlanVersion.ID + ".dat");
		new PlanVersion(2).write(file, RegistryAccess.EMPTY);
		CompoundTag saved = PlanVersion.read(file).save(new CompoundTag(), RegistryAccess.EMPTY);
		assertEquals(2, saved.getInt("version"));
	}

	@Test
	void aCorruptRecordStopsTheServer() throws IOException {
		Path file = data.resolve(PlanVersion.ID + ".dat");
		Files.write(file, new byte[] { 31, -117, 8, 0, 1, 2, 3 });
		assertStops(file);
	}

	@Test
	void aRecordWithoutAVersionStopsTheServer() throws IOException {
		Path file = data.resolve(PlanVersion.ID + ".dat");
		CompoundTag root = new CompoundTag();
		root.put("data", new CompoundTag());
		NbtIo.writeCompressed(root, file);
		assertStops(file);
	}

	private static void assertStops(Path file) {
		IllegalStateException e = assertThrows(IllegalStateException.class, () -> PlanVersion.read(file));
		assertTrue(e.getMessage().contains(file.toString()), e.getMessage());
		assertTrue(e.getMessage().contains("backup"), e.getMessage());
	}

	@Test
	void aRecordWithABadChecksumStopsTheServer() throws IOException {
		Path file = data.resolve(PlanVersion.ID + ".dat");
		new PlanVersion(2).write(file, RegistryAccess.EMPTY);
		byte[] bytes = Files.readAllBytes(file);
		bytes[bytes.length - 8] ^= 1;
		Files.write(file, bytes);
		NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
		assertStops(file);
	}

	@Test
	void theGraphedChunksRecordTellsTheVersionWhenItKeepsOne() throws IOException {
		Path file = data.resolve(GraphedChunks.ID + ".dat");
		CompoundTag kept = new CompoundTag();
		kept.putInt(GraphedChunks.PLAN_VERSION, 2);
		writeData(file, kept);
		assertEquals(2, PlanVersion.versionInGraphedChunks(file));

		writeData(file, new CompoundTag());
		assertEquals(0, PlanVersion.versionInGraphedChunks(file), "a record of version 0.1.0 keeps none");
	}

	private static void writeData(Path file, CompoundTag data) throws IOException {
		CompoundTag root = new CompoundTag();
		root.put("data", data);
		NbtIo.writeCompressed(root, file);
	}
}
