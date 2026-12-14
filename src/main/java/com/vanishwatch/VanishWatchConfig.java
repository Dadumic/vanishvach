package com.vanishwatch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Settings stored in config/vanishwatch.json. Everything is on by default. */
public final class VanishWatchConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("VanishWatch");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static VanishWatchConfig instance = new VanishWatchConfig();

	/** Red alerts: player vanished from the tab list while still connected. */
	public boolean vanishAlerts = true;
	/** Yellow alerts: teleports near you and players entering your render distance. */
	public boolean teleportAlerts = true;
	/** Yellow alerts only fire for players within this many blocks of you. */
	public double teleportDistance = 150.0;
	/** A player moving at least this many blocks within 4 ticks counts as a teleport. */
	public double jumpThreshold = 10.0;
	/** How long after a leave message / tab removal the mod keeps checking if the player is still connected. */
	public double confirmationSeconds = 5.0;
	/** A short chat line containing a player's name and one of these words counts as that player's leave message. */
	public List<String> leaveKeywords = new ArrayList<>(
		List.of("left", "quit", "disconnect", "logged out", "logout", "[-]", "←", "«"));
	/** Lowercase usernames that are ignored completely. */
	public List<String> whitelist = new ArrayList<>();

	public static VanishWatchConfig get() {
		return instance;
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("vanishwatch.json");
	}

	public static void load() {
		Path file = path();
		if (Files.exists(file)) {
			try (Reader reader = Files.newBufferedReader(file)) {
				VanishWatchConfig loaded = GSON.fromJson(reader, VanishWatchConfig.class);
				if (loaded != null) {
					instance = loaded.sanitized();
				}
			} catch (Exception e) {
				LOGGER.warn("Could not read {}, using defaults", file, e);
			}
		}
		save(); // writes defaults, or fills in fields added by newer versions
	}

	public static void save() {
		try (Writer writer = Files.newBufferedWriter(path())) {
			GSON.toJson(instance, writer);
		} catch (Exception e) {
			LOGGER.warn("Could not save {}", path(), e);
		}
	}

	private VanishWatchConfig sanitized() {
		VanishWatchConfig defaults = new VanishWatchConfig();
		if (teleportDistance <= 0) teleportDistance = defaults.teleportDistance;
		if (jumpThreshold <= 0) jumpThreshold = defaults.jumpThreshold;
		if (confirmationSeconds < 1) confirmationSeconds = defaults.confirmationSeconds;
		if (leaveKeywords == null) leaveKeywords = defaults.leaveKeywords;
		if (whitelist == null) whitelist = new ArrayList<>();
		List<String> cleaned = new ArrayList<>();
		for (String name : whitelist) {
			if (name != null && !name.isBlank()) {
				String lower = name.trim().toLowerCase(Locale.ROOT);
				if (!cleaned.contains(lower)) cleaned.add(lower);
			}
		}
		whitelist = cleaned;
		return this;
	}

	public boolean isWhitelisted(String name) {
		return name != null && whitelist.contains(name.toLowerCase(Locale.ROOT));
	}

	/** Adds the name if missing, removes it if present. Returns true if it was added. */
	public boolean toggleWhitelist(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		boolean added = !whitelist.remove(lower);
		if (added) whitelist.add(lower);
		save();
		return added;
	}
}
