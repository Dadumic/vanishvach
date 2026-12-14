package com.vanishwatch;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;

public class VanishWatchClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		VanishWatchConfig.load();

		Watcher watcher = new Watcher();
		ClientTickEvents.END_CLIENT_TICK.register(watcher::tick);
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) watcher.onGameMessage(message);
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
			VanishWatchCommand.register(dispatcher));
	}
}
