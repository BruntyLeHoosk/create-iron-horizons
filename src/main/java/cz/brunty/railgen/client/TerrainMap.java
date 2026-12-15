package cz.brunty.railgen.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;

/**
 * A rough sketch of the overworld under the railway map, coloured like a vanilla map: every chunk the player has had
 * loaded is drawn, a pixel for two by two blocks, and a pixel a chunk for the zoomed-out map. The sketch is kept on
 * disk per world, so it is there the next time too, and read back in the background.
 */
final class TerrainMap {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** Pixels along a region's side. */
	private static final int SIZE = 256;
	/** A fine region covers 512 blocks, two a pixel; a coarse one 4096 blocks, a chunk a pixel. */
	private static final int FINE_SHIFT = 9;
	private static final int COARSE_SHIFT = 12;
	/** Below this many screen pixels per block the coarse sketch is drawn: fine pixels would shimmer. */
	private static final double COARSE_BELOW = 0.3;
	/** Samples along a chunk's side in the fine sketch. */
	private static final int SAMPLES = 8;
	private static final int STEP = 16 / SAMPLES;

	private static final int CHUNKS_PER_TICK = 16;
	private static final long TICK_BUDGET_NANOS = 1_500_000;
	/** Chunks near the player are looked at again this often, to show what was built there. */
	private static final long RESCAN_MS = 15_000;
	private static final int RESCAN_RADIUS = 4;
	private static final long SAVE_EVERY_MS = 120_000;
	/** Regions the map starts reading, or takes in once read, in one frame. */
	private static final int LOADS_PER_FRAME = 4;
	/**
	 * Regions kept in memory beyond these counts are let go once unused for {@link #EVICT_AFTER_MS}; each holds 256
	 * KiB of pixels and as much of the graphics card. Regions on screen stay, however many.
	 */
	private static final int KEEP_FINE = 96;
	private static final int KEEP_COARSE = 16;
	private static final long EVICT_AFTER_MS = 10_000;
	/** Failed saves of a region before its changes are given up, so an unwritable disk does not keep it in memory. */
	private static final int WRITE_TRIES = 3;

	/** The map's background, which the sketch is mixed with so the track stays readable on top of it. */
	private static final int BG_R = 0x0D;
	private static final int BG_G = 0x11;
	private static final int BG_B = 0x17;
	private static final float TERRAIN_SHARE = 0.62f;

	private static final class Region {
		final ResourceLocation id;
		final DynamicTexture texture;
		boolean upload;
		/** Set again from the background when a write fails. */
		volatile boolean unsaved;
		/** A copy of its pixels is being written to disk; until then it is not let go, so it is not read half written. */
		volatile boolean writing;
		/** Only the one write of the region under way touches it. */
		int failedWrites;
		long usedAt = Util.getMillis();

		Region(ResourceLocation id, DynamicTexture texture) {
			this.id = id;
			this.texture = texture;
		}

		NativeImage pixels() {
			return texture.getPixels();
		}
	}

	/** When a chunk was last sketched, and the heights of its southernmost samples for its neighbour's shading. */
	private record Scan(long at, int[] southRow) {}

	private static final Map<Long, Region> fine = new HashMap<>();
	private static final Map<Long, Region> coarse = new HashMap<>();
	/** Regions with no file on disk and nothing sketched yet. */
	private static final Set<Long> absentFine = new HashSet<>();
	private static final Set<Long> absentCoarse = new HashSet<>();
	/** Regions being read from disk; the image is null where there is no sketch. */
	private static final Map<Long, CompletableFuture<NativeImage>> readingFine = new HashMap<>();
	private static final Map<Long, CompletableFuture<NativeImage>> readingCoarse = new HashMap<>();
	/** Sketches on disk that could not be read: left alone rather than drawn over from scratch. */
	private static final Set<Path> unreadable = new HashSet<>();
	private static final Map<Long, Scan> scans = new HashMap<>();
	private static final List<CompletableFuture<Void>> writes = new ArrayList<>();
	private static Path dir;
	private static long savedAt;

	private TerrainMap() {}

	// ---- sketching -------------------------------------------------------------------------------------------------

	/** Sketches the chunks around the player if {@code record}, and saves and lets go of regions in any case. */
	static void tick(Minecraft mc, boolean record) {
		ClientLevel level = mc.level;
		if (level == null || mc.player == null)
			return;
		if (dir == null)
			dir = worldDir(mc);
		long now = Util.getMillis();
		if (record && level.dimension() == Level.OVERWORLD)
			sketchAround(mc, level, now);
		if (now - savedAt > SAVE_EVERY_MS) {
			savedAt = now;
			save(false);
		}
		// in the other dimensions too: the map opened there draws the overworld's sketch
		takeInRead(readingFine, false);
		takeInRead(readingCoarse, true);
		evict(fine, KEEP_FINE, now);
		evict(coarse, KEEP_COARSE, now);
		writes.removeIf(CompletableFuture::isDone);
		if (scans.size() > 50_000)
			scans.values().removeIf(s -> now - s.at() > RESCAN_MS);
	}

	private static void sketchAround(Minecraft mc, ClientLevel level, long now) {
		long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
		ChunkPos centre = mc.player.chunkPosition();
		int radius = mc.options.getEffectiveRenderDistance() + 1;
		int done = 0;
		for (int ring = 0; ring <= radius && done < CHUNKS_PER_TICK && System.nanoTime() < deadline; ring++)
			for (int dx = -ring; dx <= ring && done < CHUNKS_PER_TICK; dx++)
				for (int dz = -ring; dz <= ring && done < CHUNKS_PER_TICK; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != ring)
						continue;
					int cx = centre.x + dx;
					int cz = centre.z + dz;
					Scan scan = scans.get(ChunkPos.asLong(cx, cz));
					if (scan != null && (ring > RESCAN_RADIUS || now - scan.at() < RESCAN_MS))
						continue;
					LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
					if (chunk != null && !chunk.isEmpty() && sketch(level, chunk, now))
						done++;
				}
	}

	/** Sketches the chunk; false if its regions are still being read, so it is sketched on a later pass instead. */
	private static boolean sketch(ClientLevel level, LevelChunk chunk, long now) {
		ChunkPos pos = chunk.getPos();
		int frx = pos.x >> (FINE_SHIFT - 4);
		int frz = pos.z >> (FINE_SHIFT - 4);
		int crx = pos.x >> (COARSE_SHIFT - 4);
		int crz = pos.z >> (COARSE_SHIFT - 4);
		// null where the sketch on disk could not be read
		Region f = region(false, frx, frz, true);
		Region c = region(true, crx, crz, true);
		if (readingFine.containsKey(key(frx, frz)) || readingCoarse.containsKey(key(crx, crz)))
			return false;
		Scan north = scans.get(ChunkPos.asLong(pos.x, pos.z - 1));
		int[] heights = new int[SAMPLES * SAMPLES];
		int[] colors = new int[SAMPLES * SAMPLES];
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		int minY = level.getMinBuildHeight();
		for (int j = 0; j < SAMPLES; j++)
			for (int i = 0; i < SAMPLES; i++) {
				int lx = i * STEP;
				int lz = j * STEP;
				int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
				p.set(pos.getMinBlockX() + lx, y, pos.getMinBlockZ() + lz);
				BlockState state = chunk.getBlockState(p);
				while (y > minY && state.getMapColor(level, p) == MapColor.NONE) {
					p.setY(--y);
					state = chunk.getBlockState(p);
				}
				MapColor color = state.getMapColor(level, p);
				int index = j * SAMPLES + i;
				heights[index] = y;
				MapColor.Brightness brightness;
				if (color == MapColor.WATER) {
					int depth = 0;
					p.setY(y - 1);
					while (depth < 10 && p.getY() > minY && !chunk.getBlockState(p).getFluidState().isEmpty()) {
						depth++;
						p.setY(p.getY() - 1);
					}
					double d = depth * 0.1 + ((i + j) & 1) * 0.2;
					brightness = d < 0.5 ? MapColor.Brightness.HIGH : d > 0.9 ? MapColor.Brightness.LOW
						: MapColor.Brightness.NORMAL;
				} else {
					int northY = j > 0 ? heights[index - SAMPLES] : north != null ? north.southRow()[i] : y;
					double d = (y - northY) * 4.0 / (STEP + 4) + (((i + j) & 1) - 0.5) * 0.4;
					brightness = d > 0.6 ? MapColor.Brightness.HIGH : d < -0.6 ? MapColor.Brightness.LOW
						: MapColor.Brightness.NORMAL;
				}
				colors[index] = color == MapColor.NONE ? 0 : muted(color.calculateRGBColor(brightness));
			}
		int[] southRow = new int[SAMPLES];
		System.arraycopy(heights, (SAMPLES - 1) * SAMPLES, southRow, 0, SAMPLES);
		scans.put(pos.toLong(), new Scan(now, southRow));

		int fx = (pos.x * SAMPLES) & (SIZE - 1);
		int fz = (pos.z * SAMPLES) & (SIZE - 1);
		long r = 0, g = 0, b = 0;
		int n = 0;
		for (int j = 0; j < SAMPLES; j++)
			for (int i = 0; i < SAMPLES; i++) {
				int pixel = colors[j * SAMPLES + i];
				if (f != null)
					f.pixels().setPixelRGBA(fx + i, fz + j, pixel);
				if (pixel != 0) {
					r += pixel & 0xFF;
					g += pixel >> 8 & 0xFF;
					b += pixel >> 16 & 0xFF;
					n++;
				}
			}
		if (f != null) {
			f.upload = f.unsaved = true;
			f.usedAt = now;
		}
		if (c == null)
			return true;
		int average = n == 0 ? 0 : 0xFF000000 | (int) (b / n) << 16 | (int) (g / n) << 8 | (int) (r / n);
		c.pixels().setPixelRGBA(pos.x & (SIZE - 1), pos.z & (SIZE - 1), average);
		c.upload = c.unsaved = true;
		c.usedAt = now;
		return true;
	}

	/** A map colour (ABGR, as {@link NativeImage} keeps pixels) mixed with the map's dark background. */
	private static int muted(int abgr) {
		float k = TERRAIN_SHARE;
		int r = (int) ((abgr & 0xFF) * k + BG_R * (1 - k));
		int g = (int) ((abgr >> 8 & 0xFF) * k + BG_G * (1 - k));
		int b = (int) ((abgr >> 16 & 0xFF) * k + BG_B * (1 - k));
		return 0xFF000000 | b << 16 | g << 8 | r;
	}

	// ---- regions ---------------------------------------------------------------------------------------------------

	private static long key(int rx, int rz) {
		return ChunkPos.asLong(rx, rz);
	}

	/**
	 * The region, read from disk in the background the first time it is wanted; null while it is being read, and if it
	 * has nothing and {@code create} is false.
	 */
	private static Region region(boolean isCoarse, int rx, int rz, boolean create) {
		Map<Long, Region> regions = isCoarse ? coarse : fine;
		Set<Long> absent = isCoarse ? absentCoarse : absentFine;
		Map<Long, CompletableFuture<NativeImage>> reading = isCoarse ? readingCoarse : readingFine;
		long key = key(rx, rz);
		Region region = regions.get(key);
		if (region != null)
			return region;
		Path file = file(isCoarse, rx, rz);
		if (file != null && unreadable.contains(file))
			return null;
		NativeImage image = null;
		if (!absent.contains(key)) {
			CompletableFuture<NativeImage> read = reading.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> {
				try {
					return read(file);
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			}, Util.ioPool()));
			if (!read.isDone())
				return null;
			reading.remove(key);
			try {
				image = read.join();
			} catch (CompletionException e) {
				LOGGER.warn("Could not read the terrain sketch {}; it is left as it is", file, e.getCause());
				unreadable.add(file);
				// the map does not try it again every frame; the check above keeps it from being drawn over
				absent.add(key);
				return null;
			}
			if (image == null)
				absent.add(key);
		}
		if (image == null) {
			if (!create)
				return null;
			image = new NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, true);
		}
		absent.remove(key);
		ResourceLocation id = CreateRailgen.id("terrain/" + (isCoarse ? "c" : "f") + "_" + rx + "_" + rz);
		region = new Region(id, new DynamicTexture(image));
		Minecraft.getInstance().getTextureManager().register(id, region.texture);
		regions.put(key, region);
		return region;
	}

	private static Path file(boolean isCoarse, int rx, int rz) {
		return dir == null ? null : dir.resolve((isCoarse ? "c" : "f") + "." + rx + "." + rz + ".png");
	}

	/** The sketch on disk; null if there is none or it is no sketch, which a new one may then replace. */
	private static NativeImage read(Path file) throws IOException {
		if (file == null || !Files.isRegularFile(file))
			return null;
		byte[] bytes = Files.readAllBytes(file);
		try {
			NativeImage image = NativeImage.read(new ByteArrayInputStream(bytes));
			if (image.getWidth() == SIZE && image.getHeight() == SIZE && image.format() == NativeImage.Format.RGBA)
				return image;
			image.close();
			LOGGER.warn("Ignoring the terrain sketch {}: it is not {} by {} RGBA", file, SIZE, SIZE);
		} catch (IOException e) {
			LOGGER.warn("Ignoring the terrain sketch {}: it is no PNG", file, e);
		}
		return null;
	}

	/** Saves what changed: in the background while playing, at once when the world is left. */
	private static void save(boolean now) {
		if (dir == null)
			return;
		save(fine, false, now);
		save(coarse, true, now);
	}

	private static void save(Map<Long, Region> regions, boolean isCoarse, boolean now) {
		for (Map.Entry<Long, Region> e : regions.entrySet()) {
			Region region = e.getValue();
			if (region.writing || !region.unsaved)
				continue;
			Path file = file(isCoarse, ChunkPos.getX(e.getKey()), ChunkPos.getZ(e.getKey()));
			region.unsaved = false;
			if (now) {
				written(region, write(region.pixels(), file), file);
				continue;
			}
			NativeImage copy = new NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, false);
			copy.copyFrom(region.pixels());
			region.writing = true;
			writes.add(CompletableFuture.runAsync(() -> {
				try {
					written(region, write(copy, file), file);
				} finally {
					copy.close();
					region.writing = false;
				}
			}, Util.ioPool()));
		}
	}

	/** After a failed write the region is saved again later, a few times at most. */
	private static void written(Region region, boolean ok, Path file) {
		if (ok)
			region.failedWrites = 0;
		else if (++region.failedWrites < WRITE_TRIES)
			region.unsaved = true;
		else
			LOGGER.warn("Gave up saving the terrain sketch {} after {} tries", file, WRITE_TRIES);
	}

	/** Writes beside the file and moves it into place, so a crash never leaves half a sketch behind. */
	private static boolean write(NativeImage pixels, Path file) {
		try {
			Files.createDirectories(file.getParent());
			Path part = file.resolveSibling(file.getFileName() + ".part");
			pixels.writeToFile(part);
			try {
				Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not save the terrain sketch {}", file, e);
			return false;
		}
	}

	/** Lets go of the regions unused for longest beyond {@code keep}; their changes were saved first. */
	private static void evict(Map<Long, Region> regions, int keep, long now) {
		if (regions.size() <= keep)
			return;
		List<Map.Entry<Long, Region>> idle = new ArrayList<>();
		for (Map.Entry<Long, Region> e : regions.entrySet())
			if (now - e.getValue().usedAt > EVICT_AFTER_MS)
				idle.add(e);
		idle.sort(Comparator.comparingLong(e -> e.getValue().usedAt));
		var textures = Minecraft.getInstance().getTextureManager();
		int over = regions.size() - keep;
		for (Map.Entry<Long, Region> e : idle) {
			if (over <= 0)
				break;
			Region region = e.getValue();
			// saved in the background first; let go of on a later tick
			if (region.writing || region.unsaved)
				continue;
			textures.release(region.id);
			regions.remove(e.getKey());
			over--;
		}
	}

	/** Saves the sketch and lets go of its textures; the next world starts from its own. */
	static void unload() {
		// a background write finishing after the last save would put older pixels back
		CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).exceptionally(e -> null).join();
		writes.clear();
		save(true);
		var textures = Minecraft.getInstance().getTextureManager();
		for (Iterator<Region> it = fine.values().iterator(); it.hasNext();) {
			textures.release(it.next().id);
			it.remove();
		}
		for (Iterator<Region> it = coarse.values().iterator(); it.hasNext();) {
			textures.release(it.next().id);
			it.remove();
		}
		for (CompletableFuture<NativeImage> read : readingFine.values())
			read.thenAccept(TerrainMap::close);
		for (CompletableFuture<NativeImage> read : readingCoarse.values())
			read.thenAccept(TerrainMap::close);
		readingFine.clear();
		readingCoarse.clear();
		absentFine.clear();
		absentCoarse.clear();
		unreadable.clear();
		scans.clear();
		dir = null;
	}

	/** Takes in regions read after the map stopped asking for them, so they are let go of as any other. */
	private static void takeInRead(Map<Long, CompletableFuture<NativeImage>> reading, boolean isCoarse) {
		List<Long> read = new ArrayList<>();
		for (Map.Entry<Long, CompletableFuture<NativeImage>> e : reading.entrySet())
			if (e.getValue().isDone())
				read.add(e.getKey());
		for (long key : read)
			region(isCoarse, ChunkPos.getX(key), ChunkPos.getZ(key), false);
	}

	/** Frees a region read after its world was left. */
	private static void close(NativeImage image) {
		if (image != null)
			image.close();
	}

	/** Where this world's sketch is kept: per single-player save folder or per server address. */
	private static Path worldDir(Minecraft mc) {
		String id;
		if (mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null)
			id = "sp_" + mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
				.getFileName();
		else if (mc.getCurrentServer() != null)
			id = "mp_" + mc.getCurrentServer().ip;
		else
			id = "unknown";
		id = id.replaceAll("[^A-Za-z0-9._-]", "_");
		if (id.length() > 80)
			id = id.substring(0, 80);
		return mc.gameDirectory.toPath().resolve(CreateRailgen.MOD_ID).resolve("terrain").resolve(id)
			.resolve("overworld");
	}

	// ---- drawing ---------------------------------------------------------------------------------------------------

	/**
	 * Draws the sketch of the world between screen pixels (left, top) and (right, bottom), with world point
	 * (viewX, viewZ) at screen point (centreX, centreY) and {@code scale} pixels a block. Draws at once rather than
	 * batched, so the caller flushes what it drew before.
	 */
	static void draw(GuiGraphics g, double viewX, double viewZ, double scale, double centreX, double centreY, int left,
		int top, int right, int bottom) {
		if (dir == null)
			return;
		boolean isCoarse = scale < COARSE_BELOW;
		int shift = isCoarse ? COARSE_SHIFT : FINE_SHIFT;
		double span = 1 << shift;
		int rx0 = (int) Math.floor((viewX + (left - centreX) / scale) / span);
		int rx1 = (int) Math.floor((viewX + (right - centreX) / scale) / span);
		int rz0 = (int) Math.floor((viewZ + (top - centreY) / scale) / span);
		int rz1 = (int) Math.floor((viewZ + (bottom - centreY) / scale) / span);
		Set<Long> absent = isCoarse ? absentCoarse : absentFine;
		Map<Long, Region> regions = isCoarse ? coarse : fine;
		int loads = 0;
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.setShader(GameRenderer::getPositionTexShader);
		Matrix4f m = g.pose().last().pose();
		for (int rx = rx0; rx <= rx1; rx++)
			for (int rz = rz0; rz <= rz1; rz++) {
				long key = key(rx, rz);
				Region region = regions.get(key);
				if (region == null) {
					if (absent.contains(key) || loads >= LOADS_PER_FRAME)
						continue;
					loads++;
					region = region(isCoarse, rx, rz, false);
					if (region == null)
						continue;
				}
				region.usedAt = Util.getMillis();
				if (region.upload) {
					region.texture.upload();
					region.upload = false;
				}
				float x0 = (float) (centreX + (rx * span - viewX) * scale);
				float x1 = (float) (centreX + ((rx + 1) * span - viewX) * scale);
				float y0 = (float) (centreY + (rz * span - viewZ) * scale);
				float y1 = (float) (centreY + ((rz + 1) * span - viewZ) * scale);
				RenderSystem.setShaderTexture(0, region.id);
				BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
				b.addVertex(m, x0, y0, 0).setUv(0, 0);
				b.addVertex(m, x0, y1, 0).setUv(0, 1);
				b.addVertex(m, x1, y1, 0).setUv(1, 1);
				b.addVertex(m, x1, y0, 0).setUv(1, 0);
				BufferUploader.drawWithShader(b.buildOrThrow());
			}
		RenderSystem.disableBlend();
	}
}
