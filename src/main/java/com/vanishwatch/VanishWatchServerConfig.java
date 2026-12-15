package com.vanishwatch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Settings stored in config/vanishwatch-server.json (only used on a server that has Vanish). */
public final class VanishWatchServerConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static VanishWatchServerConfig instance = new VanishWatchServerConfig();

	/** Usernames that receive alerts. Empty = nobody, so vanishing stays private until you opt in. */
	public List<String> recipients = new ArrayList<>();
	/** Usernames of vanishers that never trigger alerts. */
	public List<String> ignoredVanishers = new ArrayList<>();
	/** Alert when someone turns vanish on or off. */
	public boolean announceVanish = true;
	/** Alert when a vanished player is within nearbyDistance blocks of a recipient. */
	public boolean announceNearby = true;
	/** Blocks. Same dimension only. */
	public double nearbyDistance = 64.0;
	/** How often the proximity check runs, in ticks. */
	public int checkIntervalTicks = 10;
	/** Minimum seconds between two "near you" alerts about the same vanished player. */
	public int nearbyCooldownSeconds = 10;
	/** Recipients who already have the vanish.feature.view permission can see vanished players. Alert them anyway? */
	public boolean alertRecipientsWhoCanSeeVanished = true;

	public static VanishWatchServerConfig get() {
		return instance;
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("vanishwatch-server.json");
	}

	public static void load() {
		Path file = path();
		if (Files.exists(file)) {
			try (Reader reader = Files.newBufferedReader(file)) {
				VanishWatchServerConfig loaded = GSON.fromJson(reader, VanishWatchServerConfig.class);
				if (loaded != null) instance = loaded.sanitized();
			} catch (Exception e) {
				VanishWatchServer.LOGGER.warn("Could not read {}, using defaults", file, e);
			}
		}
		try (Writer writer = Files.newBufferedWriter(file)) {
			GSON.toJson(instance, writer);
		} catch (Exception e) {
			VanishWatchServer.LOGGER.warn("Could not save {}", file, e);
		}
	}

	private VanishWatchServerConfig sanitized() {
		VanishWatchServerConfig d = new VanishWatchServerConfig();
		if (nearbyDistance <= 0) nearbyDistance = d.nearbyDistance;
		if (checkIntervalTicks < 1) checkIntervalTicks = d.checkIntervalTicks;
		if (nearbyCooldownSeconds < 0) nearbyCooldownSeconds = d.nearbyCooldownSeconds;
		recipients = lower(recipients);
		ignoredVanishers = lower(ignoredVanishers);
		return this;
	}

	private static List<String> lower(List<String> in) {
		List<String> out = new ArrayList<>();
		if (in != null) {
			for (String s : in) {
				if (s != null && !s.isBlank()) {
					String l = s.trim().toLowerCase(Locale.ROOT);
					if (!out.contains(l)) out.add(l);
				}
			}
		}
		return out;
	}
}
