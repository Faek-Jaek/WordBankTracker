package com.wordbanktracker;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class WordBankTrackerMod implements ClientModInitializer {
    public static final String MOD_ID = "wordbanktracker";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static WordBankTrackerMod instance;
    private CivMCDetector serverDetector;
    private ModConfig config;
    private RecipeStore recipeStore;
    private WordbankChestTracker chestTracker;
    private SheetSync sheetSync;
    private volatile Screen pendingScreen;

    @Override
    public void onInitializeClient() {
        instance = this;

        config = ModConfig.load();
        sheetSync = new SheetSync(config);
        serverDetector = new CivMCDetector();
        serverDetector.register();

        recipeStore = RecipeStore.load();
        new WordbankChatParser(recipeStore).register();
        chestTracker = new WordbankChestTracker(recipeStore);
        chestTracker.register();
        new RecipeCommands(recipeStore).register();

        // Commands run from the chat screen, which closes after them; open screens a tick later.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Screen screen = pendingScreen;
            if (screen != null) {
                pendingScreen = null;
                client.setScreen(screen);
            }
        });

        LOGGER.info("[WordBankTracker] Ready, {} recipes loaded", recipeStore.size());
    }

    public void openScreenNextTick(Screen screen) {
        pendingScreen = screen;
    }

    public static WordBankTrackerMod getInstance() { return instance; }
    public CivMCDetector getServerDetector() { return serverDetector; }
    public ModConfig getConfig() { return config; }
    public RecipeStore getRecipeStore() { return recipeStore; }
    public WordbankChestTracker getChestTracker() { return chestTracker; }
    public SheetSync getSheetSync() { return sheetSync; }
}
