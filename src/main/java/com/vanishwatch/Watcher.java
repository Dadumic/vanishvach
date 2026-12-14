package com.vanishwatch;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * All detection logic. Runs once per client tick on the main thread and only reads data the client
 * already has (tab list, chat, entity positions), so it adds no packets and does not touch rendering,
 * chunk loading or Sodium.
 *
 * Priority: red alerts are always sent before yellow ones, and a player who has a red alert pending
 * or recent never also produces a yellow alert.
 */
public final class Watcher {
	// Ignore changes right after joining a server (the tab list and entities are still filling up).
	private static final int TAB_WARMUP_TICKS = 100;
	private static final int ENTITY_WARMUP_TICKS = 60;
	// How long to wait for a leave message after a player disappears from the tab list.
	private static final int LEAVE_GRACE_TICKS = 20;
	// After a leave message, how long the client gets to despawn the player's entity before we call it "still here".
	private static final int ENTITY_SETTLE_TICKS = 20;
	// A leave message may arrive slightly before the tab list removal.
	private static final int LEAVE_MEMORY_TICKS = 60;
	// Positions kept per player: 5 samples = a 4 tick span, long enough to cover the client's teleport smoothing.
	private static final int HISTORY = 5;
	private static final int TELEPORT_COOLDOWN_TICKS = 100;
	private static final int APPEAR_COOLDOWN_TICKS = 200;
	private static final int RED_COOLDOWN_TICKS = 100;
	// If you teleport this far yourself, "entered render distance" alerts are muted briefly (everyone reloads).
	private static final double OWN_TELEPORT_BLOCKS = 30.0;
	private static final int OWN_QUIET_TICKS = 60;
	// Many players leaving the tab list in one tick means a server switch / tab reload, not a vanish.
	private static final int BULK_MIN = 4;
	private static final int MAX_YELLOW_PER_TICK = 5;

	private static final class Pending {
		final UUID id;
		final String name;
		final long since;
		boolean leaveSeen;
		long leaveTick;
		boolean rejoined;

		Pending(UUID id, String name, long since) {
			this.id = id;
			this.name = name;
			this.since = since;
		}
	}

	private long tick;
	private ClientPacketListener connection;
	private ClientLevel level;
	private long tabWarmupUntil;
	private long entityWarmupUntil;
	private long ownQuietUntil;

	// tab list tracking (red alerts)
	private Map<UUID, String> tabPrev = new HashMap<>();
	private final Map<UUID, Pending> pending = new HashMap<>();
	private final Map<String, Long> leaveMessages = new HashMap<>();
	private final Map<UUID, Long> redPriorityUntil = new HashMap<>();
	private final Map<UUID, Long> lastRed = new HashMap<>();

	// entity tracking (yellow alerts)
	private final Map<UUID, ArrayDeque<double[]>> history = new HashMap<>();
	private Set<UUID> seenLastTick = new HashSet<>();
	private final ArrayDeque<double[]> ownHistory = new ArrayDeque<>();
	private final Map<UUID, Long> lastTeleportAlert = new HashMap<>();
	private final Map<UUID, Long> lastAppearAlert = new HashMap<>();

	// ------------------------------------------------------------------ chat

	/** Called for every system/game chat message (leave and join messages arrive this way). */
	public void onGameMessage(Component message) {
		VanishWatchConfig cfg = VanishWatchConfig.get();
		if (!cfg.vanishAlerts || tabPrev.isEmpty() && pending.isEmpty()) return;

		String text = message.getString();
		if (text.isEmpty() || text.length() > 120) return;
		String lower = text.toLowerCase(Locale.ROOT);

		boolean leaveKey = message.getContents() instanceof TranslatableContents tc
			&& tc.getKey().equals("multiplayer.player.left");
		boolean joinKey = message.getContents() instanceof TranslatableContents tc2
			&& tc2.getKey().startsWith("multiplayer.player.joined");
		boolean leave = leaveKey || containsAny(lower, cfg.leaveKeywords);
		boolean join = joinKey || lower.contains("joined");
		if (!leave && !join) return;

		Set<String> names = new HashSet<>(tabPrev.values());
		for (Pending p : pending.values()) names.add(p.name);

		for (String name : names) {
			String lowerName = name.toLowerCase(Locale.ROOT);
			if (!mentions(lower, lowerName)) continue;
			if (leave) {
				leaveMessages.put(lowerName, tick);
				for (Pending p : pending.values()) {
					if (p.name.equalsIgnoreCase(name)) {
						p.leaveSeen = true;
						p.leaveTick = tick;
					}
				}
			} else {
				for (Pending p : pending.values()) {
					if (p.name.equalsIgnoreCase(name) && p.leaveSeen) p.rejoined = true;
				}
			}
		}
	}

	private static boolean containsAny(String lowerText, List<String> keywords) {
		for (String k : keywords) {
			if (k != null && !k.isEmpty() && lowerText.contains(k.toLowerCase(Locale.ROOT))) return true;
		}
		return false;
	}

	private static boolean mentions(String lowerText, String lowerName) {
		if (!lowerText.contains(lowerName)) return false;
		return Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(lowerName) + "(?![a-z0-9_])")
			.matcher(lowerText).find();
	}

	// ------------------------------------------------------------------ tick

	public void tick(Minecraft mc) {
		tick++;
		ClientPacketListener conn = mc.getConnection();
		ClientLevel lvl = mc.level;
		if (mc.player == null || lvl == null || conn == null) {
			resetAll();
			return;
		}

		if (conn != connection) {
			resetAll();
			connection = conn;
			level = lvl;
			tabWarmupUntil = tick + TAB_WARMUP_TICKS;
			entityWarmupUntil = tick + ENTITY_WARMUP_TICKS;
		} else if (lvl != level) {
			// Dimension change: every entity is re-sent, the tab list is not.
			level = lvl;
			resetEntityState();
			entityWarmupUntil = tick + ENTITY_WARMUP_TICKS;
		}

		VanishWatchConfig cfg = VanishWatchConfig.get();
		UUID self = mc.player.getUUID();
		List<Component> reds = new ArrayList<>();
		List<Component> yellows = new ArrayList<>();

		// ---- tab list (red) ----
		Map<UUID, String> tabNow = new HashMap<>();
		for (PlayerInfo info : conn.getOnlinePlayers()) {
			UUID id = info.getProfile().id();
			if (!id.equals(self)) tabNow.put(id, info.getProfile().name());
		}
		if (cfg.vanishAlerts && tick >= tabWarmupUntil) {
			detectRemovals(tabNow, cfg);
			resolvePending(tabNow, cfg, lvl, reds);
		} else {
			pending.clear();
		}
		tabPrev = tabNow;
		leaveMessages.values().removeIf(t -> tick - t > LEAVE_MEMORY_TICKS * 3L);

		// ---- entities (yellow) ----
		trackEntities(mc, lvl, self, cfg, yellows);

		// ---- output: red first, then yellow ----
		for (Component c : reds) mc.player.displayClientMessage(c, false);
		int shown = 0;
		for (Component c : yellows) {
			if (shown++ >= MAX_YELLOW_PER_TICK) break;
			mc.player.displayClientMessage(c, false);
		}
		if (yellows.size() > MAX_YELLOW_PER_TICK) {
			mc.player.displayClientMessage(Component
				.literal("[VanishWatch] ...and " + (yellows.size() - MAX_YELLOW_PER_TICK) + " more")
				.withStyle(ChatFormatting.YELLOW), false);
		}
	}

	// ------------------------------------------------------------------ red alerts

	private void detectRemovals(Map<UUID, String> tabNow, VanishWatchConfig cfg) {
		List<UUID> removed = new ArrayList<>();
		for (UUID id : tabPrev.keySet()) {
			if (!tabNow.containsKey(id)) removed.add(id);
		}
		if (removed.isEmpty()) return;
		if (removed.size() >= BULK_MIN && removed.size() * 2 >= tabPrev.size()) return; // bulk change, ignore

		for (UUID id : removed) {
			String name = tabPrev.get(id);
			if (cfg.isWhitelisted(name) || pending.containsKey(id)) continue;
			Pending p = new Pending(id, name, tick);
			Long lm = leaveMessages.get(name.toLowerCase(Locale.ROOT));
			if (lm != null && tick - lm <= LEAVE_MEMORY_TICKS) {
				p.leaveSeen = true;
				p.leaveTick = lm;
			}
			pending.put(id, p);
			redPriorityUntil.put(id, tick + windowTicks(cfg)); // red outranks yellow for this player
		}
	}

	private void resolvePending(Map<UUID, String> tabNow, VanishWatchConfig cfg, ClientLevel lvl, List<Component> reds) {
		int window = windowTicks(cfg);
		Iterator<Pending> it = pending.values().iterator();
		while (it.hasNext()) {
			Pending p = it.next();
			long age = tick - p.since;

			if (cfg.isWhitelisted(p.name)) {
				it.remove();
				continue;
			}

			if (tabNow.containsKey(p.id)) {
				// Back in the tab list. Only suspicious if they had "left" a moment ago.
				if (p.leaveSeen && !p.rejoined && age <= window) {
					red(reds, p.id, p.name, "sent a leave message but is still connected (reappeared in the tab list).");
				}
				it.remove();
				continue;
			}

			if (!p.leaveSeen) {
				// Gone from the tab list and no leave message arrived: vanished.
				if (age >= LEAVE_GRACE_TICKS) {
					red(reds, p.id, p.name, "vanished from the tab list without leaving the server (no leave message).");
					it.remove();
				}
				continue;
			}

			// Leave message seen: a real disconnect removes the entity right away.
			long ref = Math.max(p.since, p.leaveTick);
			if (!p.rejoined && tick - ref >= ENTITY_SETTLE_TICKS && lvl.getPlayerByUUID(p.id) != null) {
				red(reds, p.id, p.name, "sent a leave message but is still connected (still present in your world).");
				it.remove();
				continue;
			}
			if (age >= window) it.remove(); // looks like a normal disconnect
		}
	}

	private void red(List<Component> out, UUID id, String name, String text) {
		Long last = lastRed.get(id);
		if (last != null && tick - last < RED_COOLDOWN_TICKS) return;
		lastRed.put(id, tick);
		redPriorityUntil.put(id, tick + windowTicks(VanishWatchConfig.get()));
		out.add(Component.literal("[VanishWatch] " + name + " " + text).withStyle(ChatFormatting.RED));
	}

	private static int windowTicks(VanishWatchConfig cfg) {
		return Math.max(20, (int) Math.round(cfg.confirmationSeconds * 20.0));
	}

	// ------------------------------------------------------------------ yellow alerts

	private void trackEntities(Minecraft mc, ClientLevel lvl, UUID self, VanishWatchConfig cfg, List<Component> yellows) {
		double mx = mc.player.getX();
		double my = mc.player.getY();
		double mz = mc.player.getZ();
		trackOwn(mx, my, mz);

		Set<UUID> present = new HashSet<>();
		for (AbstractClientPlayer other : lvl.players()) {
			UUID id = other.getUUID();
			if (id.equals(self)) continue;
			present.add(id);

			double x = other.getX();
			double y = other.getY();
			double z = other.getZ();
			boolean isNew = !seenLastTick.contains(id);

			ArrayDeque<double[]> hist = history.computeIfAbsent(id, k -> new ArrayDeque<>());
			if (isNew) hist.clear();
			hist.addLast(new double[] {x, y, z});
			while (hist.size() > HISTORY) hist.removeFirst();

			if (!cfg.teleportAlerts) continue;
			String name = other.getName().getString();
			if (cfg.isWhitelisted(name)) continue;
			// Red has priority: no yellow for a player with a pending or recent red alert.
			if (pending.containsKey(id) || redPriorityUntil.getOrDefault(id, 0L) > tick) continue;

			double dist = distance(mx, my, mz, x, y, z);

			if (isNew) {
				if (tick >= entityWarmupUntil && tick >= ownQuietUntil && dist <= cfg.teleportDistance
					&& cooledDown(lastAppearAlert, id, APPEAR_COOLDOWN_TICKS)) {
					yellows.add(yellow(name + " entered your render distance (" + blocks(dist) + " blocks away)."));
				}
			} else if (hist.size() >= 2) {
				double[] old = hist.peekFirst();
				double jump = distance(old[0], old[1], old[2], x, y, z);
				if (jump >= cfg.jumpThreshold) {
					hist.clear();
					hist.addLast(new double[] {x, y, z});
					if (dist <= cfg.teleportDistance && cooledDown(lastTeleportAlert, id, TELEPORT_COOLDOWN_TICKS)) {
						yellows.add(yellow(name + " teleported " + blocks(jump) + " blocks and is now "
							+ blocks(dist) + " blocks from you."));
					}
				}
			}
		}
		history.keySet().retainAll(present);
		seenLastTick = present;
	}

	private void trackOwn(double x, double y, double z) {
		ownHistory.addLast(new double[] {x, y, z});
		while (ownHistory.size() > HISTORY) ownHistory.removeFirst();
		if (ownHistory.size() >= 2) {
			double[] old = ownHistory.peekFirst();
			if (distance(old[0], old[1], old[2], x, y, z) >= OWN_TELEPORT_BLOCKS) {
				ownQuietUntil = tick + OWN_QUIET_TICKS;
				ownHistory.clear();
				ownHistory.addLast(new double[] {x, y, z});
			}
		}
	}

	private boolean cooledDown(Map<UUID, Long> map, UUID id, int cooldown) {
		Long last = map.get(id);
		if (last != null && tick - last < cooldown) return false;
		map.put(id, tick);
		return true;
	}

	private static Component yellow(String text) {
		return Component.literal("[VanishWatch] " + text).withStyle(ChatFormatting.YELLOW);
	}

	private static double distance(double x1, double y1, double z1, double x2, double y2, double z2) {
		double dx = x1 - x2;
		double dy = y1 - y2;
		double dz = z1 - z2;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static String blocks(double d) {
		return String.format(Locale.ROOT, "%.0f", d);
	}

	// ------------------------------------------------------------------ state

	private void resetEntityState() {
		history.clear();
		seenLastTick = new HashSet<>();
		ownHistory.clear();
		lastTeleportAlert.clear();
		lastAppearAlert.clear();
	}

	private void resetAll() {
		connection = null;
		level = null;
		tabPrev = new HashMap<>();
		pending.clear();
		leaveMessages.clear();
		redPriorityUntil.clear();
		lastRed.clear();
		resetEntityState();
	}
}
