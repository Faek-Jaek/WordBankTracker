package com.wordbanktracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;

public class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "wordbanktracker.json";

    public int wordbankChestX = Integer.MIN_VALUE;
    public int wordbankChestY = Integer.MIN_VALUE;
    public int wordbankChestZ = Integer.MIN_VALUE;
    public int wordbankPartnerX = Integer.MIN_VALUE;
    public int wordbankPartnerY = Integer.MIN_VALUE;
    public int wordbankPartnerZ = Integer.MIN_VALUE;
    public boolean wordbankDoubleChest = false;

    public String googleSheetUrl = "";
    // Shared secret baked into the user's Apps Script; the script rejects requests without it.
    public String sheetToken = "";
    public boolean includeUsernameInSheet = true;

    public boolean hasWordbankChest() {
        return wordbankChestY != Integer.MIN_VALUE;
    }

    public void setWordbankChest(int x, int y, int z, int px, int py, int pz, boolean isDouble) {
        wordbankChestX = x;
        wordbankChestY = y;
        wordbankChestZ = z;
        wordbankPartnerX = px;
        wordbankPartnerY = py;
        wordbankPartnerZ = pz;
        wordbankDoubleChest = isDouble;
        save();
    }

    public boolean isWordbankChestPos(int x, int y, int z) {
        if (!hasWordbankChest()) return false;
        if (wordbankChestX == x && wordbankChestY == y && wordbankChestZ == z) return true;
        if (wordbankDoubleChest) {
            return wordbankPartnerX == x && wordbankPartnerY == y && wordbankPartnerZ == z;
        }
        return false;
    }

    public String getOrCreateSheetToken() {
        if (sheetToken == null || sheetToken.length() < 32) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            sheetToken = HexFormat.of().formatHex(bytes);
            save();
        }
        return sheetToken;
    }

    public static ModConfig load() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        if (Files.exists(configPath)) {
            try {
                ModConfig config = GSON.fromJson(Files.readString(configPath), ModConfig.class);
                if (config != null) return config;
            } catch (Exception e) {
                WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Failed to read config, using defaults", e);
            }
        }
        ModConfig config = new ModConfig();
        config.save();
        return config;
    }

    public void save() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        try {
            Files.writeString(configPath, GSON.toJson(this));
        } catch (IOException e) {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Failed to save config", e);
        }
    }
}
