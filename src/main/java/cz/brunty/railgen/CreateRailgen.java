package cz.brunty.railgen;

import java.util.function.Supplier;

import cz.brunty.railgen.command.RailgenCommands;
import cz.brunty.railgen.debug.SelfTest;
import cz.brunty.railgen.debug.TrainTest;
import cz.brunty.railgen.network.MapService;
import cz.brunty.railgen.network.RailgenNetwork;
import cz.brunty.railgen.runtime.PlanAhead;
import cz.brunty.railgen.runtime.RailChunkData;
import cz.brunty.railgen.runtime.RailRuntime;
import cz.brunty.railgen.trains.TrainService;
import cz.brunty.railgen.world.Plans;
import cz.brunty.railgen.world.RailNetworkFeature;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@Mod(CreateRailgen.MOD_ID)
public class CreateRailgen {

	public static final String MOD_ID = "create_railgen";
	/** Block entity data key marking a display board built with a station, which runs without rotation. */
	public static final String STATION_POWERED_BOARD = MOD_ID + ":station_powered";

	private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
	private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
		DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, MOD_ID);

	public static final Supplier<Feature<NoneFeatureConfiguration>> RAIL_NETWORK = FEATURES.register("rail_network",
		() -> new RailNetworkFeature(NoneFeatureConfiguration.CODEC));

	public static final ResourceLocation RAIL_CHUNK_ID = id("rail_chunk");
	public static final Supplier<AttachmentType<RailChunkData>> RAIL_CHUNK = ATTACHMENTS.register(RAIL_CHUNK_ID.getPath(),
		() -> AttachmentType.builder(() -> RailChunkData.EMPTY).serialize(RailChunkData.CODEC).build());

	public CreateRailgen(IEventBus modBus, ModContainer container) {
		container.registerConfig(ModConfig.Type.COMMON, RailgenConfig.SPEC);
		FEATURES.register(modBus);
		ATTACHMENTS.register(modBus);
		NeoForge.EVENT_BUS.addListener(RailRuntime::onLevelLoad);
		NeoForge.EVENT_BUS.addListener(RailRuntime::onChunkLoad);
		NeoForge.EVENT_BUS.addListener(RailRuntime::onLevelTick);
		NeoForge.EVENT_BUS.addListener(RailRuntime::onServerStarted);
		NeoForge.EVENT_BUS.addListener(RailRuntime::onServerStopped);
		NeoForge.EVENT_BUS.addListener(Plans::onLevelLoad);
		NeoForge.EVENT_BUS.addListener(PlanAhead::onLevelLoad);
		NeoForge.EVENT_BUS.addListener(PlanAhead::onLevelTick);
		NeoForge.EVENT_BUS.addListener(PlanAhead::onServerStopped);
		NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> {
			Plans.clear();
			// the world is saved by now; System.exit would wait on the server's own shutdown hook and hang
			if (System.getProperty("railgen.selftest.exit") != null) {
				Thread exit = new Thread(() -> {
					try {
						Thread.sleep(3000);
					} catch (InterruptedException ignored) {
					}
					Runtime.getRuntime().halt(SelfTest.exitCode());
				}, "railgen-selftest-exit");
				exit.start();
			}
		});
		NeoForge.EVENT_BUS.addListener(RailgenCommands::register);
		NeoForge.EVENT_BUS.addListener(SelfTest::onServerTick);
		NeoForge.EVENT_BUS.addListener(SelfTest::onServerStarted);
		NeoForge.EVENT_BUS.addListener(SelfTest::onServerStopping);
		NeoForge.EVENT_BUS.addListener(TrainTest::onServerTick);
		NeoForge.EVENT_BUS.addListener(TrainTest::onServerStarted);
		NeoForge.EVENT_BUS.addListener(TrainTest::onServerStopping);
		modBus.addListener(RailgenNetwork::register);
		NeoForge.EVENT_BUS.addListener(MapService::onLoggedOut);
		NeoForge.EVENT_BUS.addListener(MapService::onServerStopped);
		NeoForge.EVENT_BUS.addListener(TrainService::onLevelTick);
		NeoForge.EVENT_BUS.addListener(TrainService::onServerStopped);
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}
}
