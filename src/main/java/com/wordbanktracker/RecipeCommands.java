package com.wordbanktracker;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class RecipeCommands {
    private final RecipeStore store;

    public RecipeCommands(RecipeStore store) {
        this.store = store;
    }

    public void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("wordbank")
                    .then(ClientCommandManager.literal("addrecipe")
                            .then(ClientCommandManager.argument("args", StringArgumentType.greedyString())
                                    .executes(this::addRecipe)))
                    .then(ClientCommandManager.literal("listrecipes")
                            .executes(this::listRecipes))
                    .then(ClientCommandManager.literal("removerecipe")
                            .then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
                                    .executes(this::removeRecipe)))
                    .then(ClientCommandManager.literal("parsehistory")
                            .executes(this::parseHistory))
                    .then(ClientCommandManager.literal("export")
                            .executes(this::exportXlsx))
                    .then(ClientCommandManager.literal("setup")
                            .executes(this::openSetup))
                    .then(ClientCommandManager.literal("sync")
                            .executes(this::syncNow))
                    .then(ClientCommandManager.literal("setsheet")
                            .then(ClientCommandManager.argument("url", StringArgumentType.greedyString())
                                    .executes(this::setSheet)))
                    .then(ClientCommandManager.literal("clearsheet")
                            .executes(this::clearSheet))
                    .then(ClientCommandManager.literal("setcolor")
                            .then(ClientCommandManager.argument("args", StringArgumentType.greedyString())
                                    .executes(this::setColor)))
                    .then(ClientCommandManager.literal("help")
                            .executes(this::showHelp)));
        });
    }

    private int addRecipe(CommandContext<FabricClientCommandSource> ctx) {
        String args = StringArgumentType.getString(ctx, "args");
        // Format: "RecipeName" #HEXCOLOR item1:count1 item2:count2 ...
        // Or:     RecipeName #HEXCOLOR item1:count1 item2:count2 ...
        try {
            String name;
            String remaining;
            if (args.startsWith("\"")) {
                int end = args.indexOf('"', 1);
                if (end < 0) {
                    sendError(ctx, "Missing closing quote for recipe name");
                    return 0;
                }
                name = args.substring(1, end);
                remaining = args.substring(end + 1).trim();
            } else {
                String[] parts = args.split("\\s+", 2);
                name = parts[0];
                remaining = parts.length > 1 ? parts[1] : "";
            }

            String[] tokens = remaining.split("\\s+");
            if (tokens.length < 2) {
                sendError(ctx, "Usage: /wordbank addrecipe \"Name\" #COLOR item:count ...");
                return 0;
            }

            String colorHex = tokens[0];
            if (!colorHex.startsWith("#")) colorHex = "#" + colorHex;

            List<WordbankRecipe.Ingredient> ingredients = new ArrayList<>();
            for (int i = 1; i < tokens.length; i++) {
                String token = tokens[i];
                String[] split = token.split(":");
                if (split.length < 3) {
                    // Try format: item:count (assume minecraft namespace)
                    if (split.length == 2) {
                        try {
                            int count = Integer.parseInt(split[1]);
                            ingredients.add(new WordbankRecipe.Ingredient(
                                    "minecraft:" + split[0], count, null, null));
                            continue;
                        } catch (NumberFormatException ignored) {}
                    }
                    sendError(ctx, "Invalid ingredient: " + token + " (use namespace:item:count or item:count)");
                    return 0;
                }
                String itemId = split[0] + ":" + split[1];
                int count;
                try {
                    count = Integer.parseInt(split[2]);
                } catch (NumberFormatException e) {
                    sendError(ctx, "Invalid count in: " + token);
                    return 0;
                }
                ingredients.add(new WordbankRecipe.Ingredient(itemId, count, null, null));
            }

            if (ingredients.isEmpty()) {
                sendError(ctx, "No ingredients provided");
                return 0;
            }

            String player = null;
            if (WordBankTrackerMod.getInstance().getServerDetector().getPlayerName() != null) {
                player = WordBankTrackerMod.getInstance().getServerDetector().getPlayerName();
            }

            WordbankRecipe recipe = new WordbankRecipe(
                    name, colorHex, ingredients, player, System.currentTimeMillis());
            store.addRecipe(recipe);
            sendSuccess(ctx, "Added recipe: " + name + " (" + ingredients.size() + " ingredients)");
            return 1;

        } catch (Exception e) {
            sendError(ctx, "Error: " + e.getMessage());
            return 0;
        }
    }

    private int listRecipes(CommandContext<FabricClientCommandSource> ctx) {
        List<WordbankRecipe> recipes = store.getAll();
        if (recipes.isEmpty()) {
            sendInfo(ctx, "No wordbank recipes stored.");
            return 1;
        }

        sendInfo(ctx, "Wordbank Recipes (" + recipes.size() + "):");
        for (WordbankRecipe r : recipes) {
            int ingCount = r.ingredients != null ? r.ingredients.size() : 0;
            StringBuilder line = new StringBuilder();
            line.append("  ").append(r.name);
            if (r.colorHex != null) line.append(" [").append(r.colorHex).append("]");
            line.append(" — ").append(ingCount).append(" ingredients");
            ctx.getSource().sendFeedback(Component.literal("§7" + line));
        }
        return 1;
    }

    private int removeRecipe(CommandContext<FabricClientCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        if (name.startsWith("\"") && name.endsWith("\"")) {
            name = name.substring(1, name.length() - 1);
        }
        if (store.removeRecipe(name)) {
            sendSuccess(ctx, "Removed recipe: " + name);
        } else {
            sendError(ctx, "Recipe not found: " + name);
        }
        return 1;
    }

    private int parseHistory(CommandContext<FabricClientCommandSource> ctx) {
        sendInfo(ctx, "Scanning chat logs for wordbank recipes...");
        ChatLogParser.scanAsync(store, result -> {
            ctx.getSource().sendFeedback(Component.literal(
                    "§a[WordBankTracker] §7Log scan complete: " + result.filesScanned() +
                    " files, " + result.recipesFound() + " recipes found" +
                    (result.newRecipes() > 0 ? ", " + result.newRecipes() + " new" : "")));
        });
        return 1;
    }

    private int exportXlsx(CommandContext<FabricClientCommandSource> ctx) {
        store.exportXlsx();
        sendSuccess(ctx, "Exported " + store.size() + " recipes to wordbanktracker_recipes.xlsx");
        return 1;
    }

    private int openSetup(CommandContext<FabricClientCommandSource> ctx) {
        WordBankTrackerMod.getInstance().openScreenNextTick(new SheetSetupScreen(null, false));
        return 1;
    }

    private int syncNow(CommandContext<FabricClientCommandSource> ctx) {
        SheetSync sync = WordBankTrackerMod.getInstance().getSheetSync();
        if (!sync.isConfigured()) {
            sendError(ctx, "No Google Sheet linked yet. Run /wordbank setup");
            return 0;
        }
        sendInfo(ctx, "Uploading " + store.size() + " recipes...");
        sync.pushNow(store.getAll()).thenAccept(result -> Minecraft.getInstance().execute(() -> {
            if (result.ok()) sendSuccess(ctx, "Sheet updated.");
            else sendError(ctx, result.message());
        }));
        return 1;
    }

    private int setSheet(CommandContext<FabricClientCommandSource> ctx) {
        String url = StringArgumentType.getString(ctx, "url").trim();
        if (!SheetSync.isValidUrl(url)) {
            sendError(ctx, "That isn't an Apps Script web app URL (https://script.google.com/macros/s/.../exec)");
            return 0;
        }
        sendInfo(ctx, "Testing connection...");
        SheetSync sync = WordBankTrackerMod.getInstance().getSheetSync();
        sync.testConnection(url).thenAccept(result -> Minecraft.getInstance().execute(() -> {
            if (!result.ok()) {
                sendError(ctx, result.message());
                return;
            }
            ModConfig config = WordBankTrackerMod.getInstance().getConfig();
            config.googleSheetUrl = url;
            config.save();
            sendSuccess(ctx, "Google Sheet linked. Uploading recipes...");
            sync.pushAsync(store.getAll());
        }));
        return 1;
    }

    private int setColor(CommandContext<FabricClientCommandSource> ctx) {
        String args = StringArgumentType.getString(ctx, "args");
        String name;
        String colorHex;
        if (args.startsWith("\"")) {
            int end = args.indexOf('"', 1);
            if (end < 0) {
                sendError(ctx, "Missing closing quote");
                return 0;
            }
            name = args.substring(1, end);
            colorHex = args.substring(end + 1).trim();
        } else {
            String[] parts = args.split("\\s+", 2);
            name = parts[0];
            colorHex = parts.length > 1 ? parts[1].trim() : "";
        }
        if (!colorHex.startsWith("#")) colorHex = "#" + colorHex;
        if (colorHex.length() != 7) {
            sendError(ctx, "Invalid color (use #RRGGBB)");
            return 0;
        }
        var existing = store.findByName(name);
        if (existing.isEmpty()) {
            sendError(ctx, "Recipe not found: " + name);
            return 0;
        }
        WordbankRecipe recipe = existing.get();
        recipe.colorHex = colorHex;
        store.save();
        sendSuccess(ctx, "Updated color for " + name + " to " + colorHex);
        return 1;
    }

    private int clearSheet(CommandContext<FabricClientCommandSource> ctx) {
        WordBankTrackerMod.getInstance().getConfig().googleSheetUrl = "";
        WordBankTrackerMod.getInstance().getConfig().save();
        sendSuccess(ctx, "Google Sheet sync disabled.");
        return 1;
    }

    private int showHelp(CommandContext<FabricClientCommandSource> ctx) {
        ctx.getSource().sendFeedback(Component.literal("§6[WordBankTracker] §fCommands:"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank addrecipe \"Name\" #COLOR ns:item:count ..."));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank listrecipes"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank removerecipe \"Name\""));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank parsehistory"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank export"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank setcolor \"Name\" #RRGGBB"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank setup  §8(link a Google Sheet)"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank sync"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank setsheet <apps-script-url>"));
        ctx.getSource().sendFeedback(Component.literal("§7  /wordbank clearsheet"));
        ctx.getSource().sendFeedback(Component.literal("§7  Press §f; §7while looking at a chest to select it"));
        return 1;
    }

    private void sendSuccess(CommandContext<FabricClientCommandSource> ctx, String msg) {
        ctx.getSource().sendFeedback(Component.literal("§a[WordBankTracker] §7" + msg));
    }

    private void sendError(CommandContext<FabricClientCommandSource> ctx, String msg) {
        ctx.getSource().sendFeedback(Component.literal("§c[WordBankTracker] §7" + msg));
    }

    private void sendInfo(CommandContext<FabricClientCommandSource> ctx, String msg) {
        ctx.getSource().sendFeedback(Component.literal("§a[WordBankTracker] §7" + msg));
    }
}
