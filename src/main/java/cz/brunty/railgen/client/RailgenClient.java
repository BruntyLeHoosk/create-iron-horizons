package cz.brunty.railgen.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The client side of the mod: the railway map and the key that opens it. */
@Mod(value = CreateRailgen.MOD_ID, dist = Dist.CLIENT)
public final class RailgenClient {

	/** Opens the railway map; N by default, which vanilla leaves free. */
	public static final KeyMapping OPEN_MAP = new KeyMapping("key.create_railgen.map", InputConstants.Type.KEYSYM,
		GLFW.GLFW_KEY_N, "key.categories.create_railgen");

	public RailgenClient(IEventBus modBus, ModContainer container) {
		container.registerConfig(ModConfig.Type.CLIENT, MapConfig.SPEC);
		container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
		modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(OPEN_MAP));
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> tick());
		NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> {
			ClientMapData.clear();
			ClientTrainData.clear();
			RailwayMapScreen.forget();
			TerrainMap.unload();
		});
	}

	private static void tick() {
		Minecraft minecraft = Minecraft.getInstance();
		if (DevShots.enabled())
			DevShots.tick(minecraft);
		if (DevTour.enabled())
			DevTour.tick(minecraft);
		// on a server without the mod there is no map to sketch the land for
		boolean map = ClientMapData.serverHasMap();
		TerrainMap.tick(minecraft, map && MapConfig.RECORD_LAND.get());
		while (OPEN_MAP.consumeClick())
			if (minecraft.screen == null && minecraft.player != null) {
				if (map)
					minecraft.setScreen(RailwayMapScreen.atPlayer());
				else
					minecraft.player.displayClientMessage(Component.translatable("railgen.map.no_server_mod"), true);
			}
	}
}
