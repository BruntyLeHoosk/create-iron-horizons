package cz.brunty.railgen.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.CreateRailgen;
import net.caffeinemc.mods.sodium.client.util.FlawlessFrames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Morning light for shader tours. Follow a landscape named map-centre with a second stop there for the map. */
@Mod(value = CreateRailgen.MOD_ID, dist = Dist.CLIENT)
public final class PromoTour {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private boolean framed;
	private int burst = -1;

	public PromoTour() {
		if (!DevTour.enabled())
			return;
		// A quiet build queue can still leave holes in the scenery between Sodium's deferred updates.
		FlawlessFrames.getProvider().apply(CreateRailgen.MOD_ID).accept(true);
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> {
			Minecraft mc = Minecraft.getInstance();
			if (!framed && mc.options.hideGui && mc.level != null) {
				mc.options.renderDistance().set(10);
				mc.options.fov().set(58);
				framed = true;
			}
			if (burst >= 0 && ++burst % 10 == 0)
				Screenshot.grab(mc.gameDirectory, "tour-passing-" + burst + ".png", mc.getMainRenderTarget(),
					message -> LOGGER.info("PromoTour: {}", message.getString()));
		});
		NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
			var level = event.getServer().overworld();
			if (level.getDayTime() == 6000)
				level.setDayTime(750);
		});
		NeoForge.EVENT_BUS.addListener(ScreenshotEvent.class, event -> {
			Minecraft mc = Minecraft.getInstance();
			String name = event.getScreenshotFile().getName();
			if (name.endsWith("-burst.png"))
				burst = 0;
			else if (name.endsWith("-end.png"))
				burst = -1;
			else if (name.endsWith("-map-centre.png")) {
				RailwayMapScreen map = RailwayMapScreen.atPlayer();
				mc.setScreen(map);
				map.devLegend(true);
			} else if (name.endsWith("-map.png") && mc.screen instanceof RailwayMapScreen)
				mc.setScreen(null);
		});
	}
}
