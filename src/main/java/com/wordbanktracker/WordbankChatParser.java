package com.wordbanktracker;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WordbankChatParser {
    private static final Pattern COMPLETION_PATTERN = Pattern.compile(
            "Wordbank recipe complete and turned (.+) into (.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern INGREDIENT_TOKEN = Pattern.compile(
            "(\\d+)\\s+(.+)");

    private final RecipeStore store;

    public WordbankChatParser(RecipeStore store) {
        this.store = store;
    }

    public void register() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!WordBankTrackerMod.getInstance().getServerDetector().isOnCivMC()) return;
            if (overlay) return;

            String text = stripFormatting(message.getString());
            if (text == null || text.isBlank()) return;

            Matcher m = COMPLETION_PATTERN.matcher(text.trim());
            if (m.matches()) {
                String ingredientsPart = m.group(1).trim();
                String resultName = m.group(2).trim();

                String colorHex = extractColorFromComponent(message);
                List<WordbankRecipe.Ingredient> ingredients = parseIngredients(ingredientsPart);
                WordbankChestTracker tracker = WordBankTrackerMod.getInstance().getChestTracker();
                if (tracker != null) ingredients = tracker.enrichFromSnapshot(ingredients);

                if (!resultName.isEmpty() && !ingredients.isEmpty()) {
                    String player = null;
                    if (WordBankTrackerMod.getInstance().getServerDetector().getPlayerName() != null) {
                        player = WordBankTrackerMod.getInstance().getServerDetector().getPlayerName();
                    }

                    WordbankRecipe recipe = new WordbankRecipe(
                            resultName, colorHex, ingredients, player, System.currentTimeMillis());
                    store.addRecipe(recipe);

                    WordBankTrackerMod.LOGGER.info("[WordBankTracker] Auto-captured recipe: {} ({} ingredients)",
                            resultName, ingredients.size());
                }
            }
        });
    }

    private String extractColorFromComponent(Component message) {
        String text = message.getString();
        Matcher m = COMPLETION_PATTERN.matcher(stripFormatting(text));
        if (!m.matches()) return "#FFFFFF";

        String resultPart = m.group(2);
        return extractColorRecursive(message, resultPart);
    }

    private String extractColorRecursive(Component component, String targetText) {
        String plain = stripFormatting(component.getString());
        if (plain.contains(targetText)) {
            for (Component sibling : component.getSiblings()) {
                String sibPlain = stripFormatting(sibling.getString());
                if (sibPlain.contains(targetText)) {
                    Style style = sibling.getStyle();
                    if (style != null && style.getColor() != null) {
                        TextColor color = style.getColor();
                        return "#" + String.format("%06X", color.getValue() & 0xFFFFFF);
                    }
                    return extractColorRecursive(sibling, targetText);
                }
            }
            Style style = component.getStyle();
            if (style != null && style.getColor() != null) {
                return "#" + String.format("%06X", style.getColor().getValue() & 0xFFFFFF);
            }
        }
        return "#FFFFFF";
    }

    static List<WordbankRecipe.Ingredient> parseIngredients(String raw) {
        List<WordbankRecipe.Ingredient> result = new ArrayList<>();
        String cleaned = stripFormatting(raw);
        String[] tokens = cleaned.split(",");
        for (String token : tokens) {
            token = token.trim();
            if (token.isEmpty()) continue;
            Matcher im = INGREDIENT_TOKEN.matcher(token);
            if (im.matches()) {
                int count = Integer.parseInt(im.group(1));
                String material = im.group(2).trim().toLowerCase().replace(' ', '_');
                if (!material.contains(":")) {
                    material = "minecraft:" + material;
                }
                result.add(new WordbankRecipe.Ingredient(material, count, null, null));
            }
        }
        return result;
    }

    static String stripFormatting(String s) {
        if (s == null) return "";
        return s.replaceAll("§[0-9a-fk-or]", "");
    }

    public Pattern getCompletionPattern() {
        return COMPLETION_PATTERN;
    }
}
