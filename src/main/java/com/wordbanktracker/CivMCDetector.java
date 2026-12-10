package com.wordbanktracker;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

public class CivMCDetector {
    private static final String CIVMC_ADDRESS = "civmc.net";

    private volatile boolean onCivMC = false;
    private String playerName = null;

    public void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            ServerData info = Minecraft.getInstance().getCurrentServer();
            onCivMC = info != null && info.ip != null
                    && info.ip.toLowerCase().contains(CIVMC_ADDRESS);
            if (onCivMC && client.player != null) {
                playerName = client.player.getName().getString();
                WordBankTrackerMod.LOGGER.info("[WordBankTracker] Connected to CivMC");
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onCivMC = false);
    }

    public boolean isOnCivMC() { return onCivMC; }
    public String getPlayerName() { return playerName; }
}
