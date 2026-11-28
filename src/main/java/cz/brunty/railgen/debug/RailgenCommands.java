package cz.brunty.railgen.debug;

import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.world.Plans;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** {@code /railgen nearest} finds the closest station; {@code /railgen selftest} checks generation end to end. */
public final class RailgenCommands {

	private RailgenCommands() {}

	public static void register(RegisterCommandsEvent event) {
		CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
		dispatcher.register(Commands.literal("railgen")
			.then(Commands.literal("nearest").executes(RailgenCommands::nearest))
			.then(Commands.literal("selftest").requires(s -> s.hasPermission(2)).executes(ctx -> {
				SelfTest.start(ctx.getSource().getServer().overworld(), ctx.getSource(), false);
				return 1;
			}).then(Commands.literal("repair").executes(ctx -> {
				SelfTest.start(ctx.getSource().getServer().overworld(), ctx.getSource(), true);
				return 1;
			}))));
	}

	public static void onServerStopping(ServerStoppingEvent event) {
		SelfTest.onServerStopping(event);
	}

	public static void onServerStarted(ServerStartedEvent event) {
		String mode = System.getProperty("railgen.selftest");
		if (mode != null)
			SelfTest.start(event.getServer().overworld(), null, "repair".equals(mode));
	}

	public static void onServerTick(ServerTickEvent.Post event) {
		SelfTest.tickActive();
	}

	private static int nearest(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		if (level.dimension() != Level.OVERWORLD) {
			source.sendFailure(Component.literal("The railway network only exists in the overworld."));
			return 0;
		}
		NetworkPlan plan = Plans.get(level);
		Vec3 at = source.getPosition();
		// planning samples the terrain generator; keep it off the server thread
		CompletableFuture.supplyAsync(() -> nearestHub(plan, at), Util.backgroundExecutor())
			.whenComplete((hub, error) -> level.getServer().execute(() -> reply(source, at, hub, error)));
		return 1;
	}

	private static Hub nearestHub(NetworkPlan plan, Vec3 at) {
		int cx = NetworkPlan.cellOf((int) Math.floor(at.x));
		int cz = NetworkPlan.cellOf((int) Math.floor(at.z));
		Hub best = null;
		double bestDistance = Double.MAX_VALUE;
		for (int dx = -1; dx <= 1; dx++)
			for (int dz = -1; dz <= 1; dz++) {
				Hub hub = plan.hub(cx + dx, cz + dz);
				if (hub == null)
					continue;
				double d = Math.hypot(hub.x() - at.x, hub.z() - at.z);
				if (d < bestDistance) {
					bestDistance = d;
					best = hub;
				}
			}
		return best;
	}

	private static void reply(CommandSourceStack source, Vec3 at, Hub hub, Throwable error) {
		if (error != null) {
			source.sendFailure(Component.literal("Finding the nearest station failed: " + error.getMessage()));
			return;
		}
		if (hub == null) {
			source.sendFailure(Component.literal("No station planned nearby."));
			return;
		}
		String tp = "/tp @s " + hub.x() + " " + (hub.y() + 1) + " " + (hub.z() + 3);
		Component coords = Component.literal("[" + hub.x() + ", " + hub.y() + ", " + hub.z() + "]")
			.withStyle(Style.EMPTY.withColor(ChatFormatting.GREEN)
				.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, tp))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(tp))));
		long distance = Math.round(Math.hypot(hub.x() - at.x, hub.z() - at.z));
		source.sendSuccess(() -> Component.literal(hub.name() + " (" + hub.kind().name().toLowerCase() + ") ")
			.append(coords).append(Component.literal(" " + distance + " blocks away")), false);
	}
}
