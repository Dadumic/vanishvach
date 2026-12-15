package com.vanishwatch;

import me.drex.vanish.api.VanishAPI;
import me.drex.vanish.api.VanishEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Talks to the Vanish mod. Only ever loaded when Vanish is installed (see VanishWatchServer).
 *
 * The alert texts deliberately avoid words like "left", "quit" or "joined" so the client-side
 * Watcher never mistakes them for a leave/join message.
 */
final class VanishBridge {
	private static long tick;
	/** "vanisherUuid|watcherUuid" pairs that were near each other at the last check. */
	private static Set<String> near = new HashSet<>();
	private static final Map<String, Long> lastNearAlert = new HashMap<>();

	private VanishBridge() {
	}

	static void register() {
		VanishEvents.VANISH_STATUS_CHANGE_EVENT.register(VanishBridge::onStatusChange);
		ServerTickEvents.END_SERVER_TICK.register(VanishBridge::onTick);
	}

	// ---------------------------------------------------------------- vanish on / off

	private static void onStatusChange(UUID id, MinecraftServer server, boolean vanished) {
		VanishWatchServerConfig cfg = VanishWatchServerConfig.get();
		if (!cfg.announceVanish) return;
		ServerPlayer player = server.getPlayerList().getPlayer(id);
		if (player == null) return; // not online (vanish toggled for an offline player)
		String name = nameOf(player);
		if (cfg.ignoredVanishers.contains(name.toLowerCase(Locale.ROOT))) return;

		Component msg = vanished
			? Component.literal("[VanishWatch] " + name + " used /vanish and is now hidden.").withStyle(ChatFormatting.RED)
			: Component.literal("[VanishWatch] " + name + " turned vanish off and is visible again.").withStyle(ChatFormatting.GREEN);
		for (ServerPlayer watcher : new ArrayList<>(server.getPlayerList().getPlayers())) {
			if (watcher.getUUID().equals(id) || !isRecipient(watcher, cfg)) continue;
			watcher.sendSystemMessage(msg);
		}
	}

	// ---------------------------------------------------------------- proximity

	private static void onTick(MinecraftServer server) {
		VanishWatchServerConfig cfg = VanishWatchServerConfig.get();
		tick++;
		if (!cfg.announceNearby || tick % cfg.checkIntervalTicks != 0) return;

		List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
		double maxSq = cfg.nearbyDistance * cfg.nearbyDistance;
		long cooldownTicks = cfg.nearbyCooldownSeconds * 20L;
		Set<String> nearNow = new HashSet<>();

		for (ServerPlayer vanisher : players) {
			if (!VanishAPI.isVanished(vanisher)) continue;
			String vName = nameOf(vanisher);
			if (cfg.ignoredVanishers.contains(vName.toLowerCase(Locale.ROOT))) continue;

			for (ServerPlayer watcher : players) {
				if (watcher == vanisher || watcher.level() != vanisher.level()) continue;
				if (!isRecipient(watcher, cfg)) continue;
				double distSq = vanisher.distanceToSqr(watcher);
				if (distSq > maxSq) continue;

				String key = vanisher.getUUID() + "|" + watcher.getUUID();
				nearNow.add(key);
				if (near.contains(key)) continue; // already near at the last check: alert only on entering
				Long last = lastNearAlert.get(key);
				if (last != null && tick - last < cooldownTicks) continue;
				lastNearAlert.put(key, tick);
				watcher.sendSystemMessage(Component
					.literal("[VanishWatch] Vanished player " + vName + " is "
						+ String.format(Locale.ROOT, "%.0f", Math.sqrt(distSq)) + " blocks from you.")
					.withStyle(ChatFormatting.YELLOW));
			}
		}
		near = nearNow;
		if (tick % 6000 == 0) lastNearAlert.values().removeIf(t -> tick - t > cooldownTicks);
	}

	// ---------------------------------------------------------------- helpers

	private static boolean isRecipient(ServerPlayer p, VanishWatchServerConfig cfg) {
		if (!cfg.recipients.contains(nameOf(p).toLowerCase(Locale.ROOT))) return false;
		return cfg.alertRecipientsWhoCanSeeVanished || !VanishAPI.canViewVanished(p);
	}

	private static String nameOf(ServerPlayer p) {
		return p.getName().getString();
	}
}
