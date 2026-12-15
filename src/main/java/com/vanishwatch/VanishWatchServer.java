package com.vanishwatch;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side half of VanishWatch. It only does anything when the "Vanish" mod (by Drex) is installed
 * on the same server, because only the server knows who is vanished. Vanish removes the player from
 * everyone's tab list, sends a fake leave message and never sends their entity, so a client-only mod
 * cannot tell /vanish apart from a real disconnect.
 *
 * All references to Vanish's API live in {@link VanishBridge}, which is never loaded without Vanish.
 */
public class VanishWatchServer implements ModInitializer {
	static final Logger LOGGER = LoggerFactory.getLogger("VanishWatch");

	@Override
	public void onInitialize() {
		if (!FabricLoader.getInstance().isModLoaded("vanish")) {
			LOGGER.info("Vanish mod not found, VanishWatch server alerts are inactive.");
			return;
		}
		VanishWatchServerConfig.load();
		VanishBridge.register();
		LOGGER.info("Vanish found: VanishWatch will alert {} when players vanish or come near.",
			VanishWatchServerConfig.get().recipients.isEmpty()
				? "nobody yet (add names to \"recipients\" in config/vanishwatch-server.json)"
				: VanishWatchServerConfig.get().recipients);
	}
}
