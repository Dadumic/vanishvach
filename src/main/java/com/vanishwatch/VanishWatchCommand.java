package com.vanishwatch;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /vanishwatch status
 * /vanishwatch alerts toggle
 * /vanishwatch teleport toggle
 * /vanishwatch set teleport_distance &lt;blocks&gt;
 * /vanishwatch set jump_threshold &lt;blocks&gt;
 * /vanishwatch whitelist [player]
 */
public final class VanishWatchCommand {
	private VanishWatchCommand() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(ClientCommands.literal("vanishwatch")
			.executes(ctx -> status(ctx.getSource()))
			.then(ClientCommands.literal("status")
				.executes(ctx -> status(ctx.getSource())))
			.then(ClientCommands.literal("alerts")
				.then(ClientCommands.literal("toggle")
					.executes(ctx -> {
						VanishWatchConfig cfg = VanishWatchConfig.get();
						cfg.vanishAlerts = !cfg.vanishAlerts;
						VanishWatchConfig.save();
						return say(ctx.getSource(), "Vanish alerts (red) are now " + onOff(cfg.vanishAlerts) + ".");
					})))
			.then(ClientCommands.literal("teleport")
				.then(ClientCommands.literal("toggle")
					.executes(ctx -> {
						VanishWatchConfig cfg = VanishWatchConfig.get();
						cfg.teleportAlerts = !cfg.teleportAlerts;
						VanishWatchConfig.save();
						return say(ctx.getSource(), "Teleport and render distance alerts (yellow) are now "
							+ onOff(cfg.teleportAlerts) + ".");
					})))
			.then(ClientCommands.literal("set")
				.then(ClientCommands.literal("teleport_distance")
					.then(ClientCommands.argument("blocks", DoubleArgumentType.doubleArg(1.0, 100000.0))
						.executes(ctx -> {
							double v = DoubleArgumentType.getDouble(ctx, "blocks");
							VanishWatchConfig.get().teleportDistance = v;
							VanishWatchConfig.save();
							return say(ctx.getSource(), "Teleport distance set to " + trim(v) + " blocks.");
						})))
				.then(ClientCommands.literal("jump_threshold")
					.then(ClientCommands.argument("blocks", DoubleArgumentType.doubleArg(1.0, 100000.0))
						.executes(ctx -> {
							double v = DoubleArgumentType.getDouble(ctx, "blocks");
							VanishWatchConfig.get().jumpThreshold = v;
							VanishWatchConfig.save();
							return say(ctx.getSource(), "Jump threshold set to " + trim(v) + " blocks.");
						}))))
			.then(ClientCommands.literal("whitelist")
				.executes(ctx -> {
					List<String> list = VanishWatchConfig.get().whitelist;
					return say(ctx.getSource(), list.isEmpty()
						? "Whitelist is empty. Use /vanishwatch whitelist <player> to add someone."
						: "Whitelisted: " + String.join(", ", list));
				})
				.then(ClientCommands.argument("player", StringArgumentType.word())
					.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(suggestions(), builder))
					.executes(ctx -> {
						String name = StringArgumentType.getString(ctx, "player");
						boolean added = VanishWatchConfig.get().toggleWhitelist(name);
						return say(ctx.getSource(), added
							? name + " is now whitelisted and will be ignored."
							: name + " removed from the whitelist.");
					}))));
	}

	private static int status(FabricClientCommandSource source) {
		VanishWatchConfig cfg = VanishWatchConfig.get();
		say(source, "Vanish alerts (red): " + onOff(cfg.vanishAlerts));
		say(source, "Teleport / render distance alerts (yellow): " + onOff(cfg.teleportAlerts));
		say(source, "Teleport distance: " + trim(cfg.teleportDistance) + " blocks, jump threshold: "
			+ trim(cfg.jumpThreshold) + " blocks");
		say(source, "Whitelist: " + (cfg.whitelist.isEmpty() ? "(empty)" : String.join(", ", cfg.whitelist)));
		return 1;
	}

	private static List<String> suggestions() {
		List<String> names = new ArrayList<>(VanishWatchConfig.get().whitelist);
		ClientPacketListener conn = Minecraft.getInstance().getConnection();
		if (conn != null) {
			for (PlayerInfo info : conn.getOnlinePlayers()) {
				String name = info.getProfile().name();
				if (!names.contains(name.toLowerCase(Locale.ROOT))) names.add(name);
			}
		}
		return names;
	}

	private static int say(FabricClientCommandSource source, String text) {
		source.sendFeedback(Component.literal("[VanishWatch] " + text).withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static String onOff(boolean value) {
		return value ? "ON" : "OFF";
	}

	private static String trim(double v) {
		return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
	}
}
