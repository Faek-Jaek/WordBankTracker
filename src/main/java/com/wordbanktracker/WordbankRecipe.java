package com.wordbanktracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.List;

public class WordbankRecipe {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final Type RECIPE_LIST_TYPE = new TypeToken<List<WordbankRecipe>>() {}.getType();

    public String name;
    public String colorHex;
    public List<Ingredient> ingredients;
    public String discoveredBy;
    public long timestamp;

    public WordbankRecipe() {}

    public WordbankRecipe(String name, String colorHex, List<Ingredient> ingredients,
                          String discoveredBy, long timestamp) {
        this.name = name;
        this.colorHex = colorHex;
        this.ingredients = ingredients;
        this.discoveredBy = discoveredBy;
        this.timestamp = timestamp;
    }

    public int parseColor() {
        if (colorHex == null || colorHex.isEmpty()) return 0xFFFFFFFF;
        try {
            String hex = colorHex.startsWith("#") ? colorHex.substring(1) : colorHex;
            return 0xFF000000 | Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return 0xFFFFFFFF;
        }
    }

    public static class Ingredient {
        public String itemId;
        public int count;
        public String customName;
        public List<String> lore;
        // True when name/lore were captured from the actual items consumed by this recipe.
        public boolean exact;

        public Ingredient() {}

        public Ingredient(String itemId, int count, String customName, List<String> lore) {
            this.itemId = itemId;
            this.count = count;
            this.customName = customName;
            this.lore = lore;
        }

        public static String exactKey(String itemId, String customName, List<String> lore) {
            String loreJoined = lore == null ? "" : String.join("\n", lore);
            return itemId + "|" + (customName == null ? "" : customName) + "|"
                    + Integer.toHexString(loreJoined.hashCode());
        }

        public String exactKey() {
            return exactKey(itemId, customName, lore);
        }

        public String baseName() {
            String id = itemId;
            if (id.contains(":")) id = id.substring(id.indexOf(':') + 1);
            StringBuilder sb = new StringBuilder();
            for (String word : id.split("_")) {
                if (word.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            return sb.toString();
        }

        public String firstLoreLine() {
            if (lore == null) return null;
            for (String line : lore) {
                if (line != null && !line.isBlank()) return line.trim();
            }
            return null;
        }

        public String displayName() {
            String base = baseName();
            if (customName != null && !customName.isEmpty()) return base + " (" + customName + ")";
            String loreLine = firstLoreLine();
            if (loreLine != null) return base + " (lore: " + loreLine + ")";
            return base;
        }
    }
}
