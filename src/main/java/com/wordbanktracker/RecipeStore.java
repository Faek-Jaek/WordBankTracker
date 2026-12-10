package com.wordbanktracker;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class RecipeStore {
    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final Path jsonPath;
    private final Path xlsxPath;
    private final List<WordbankRecipe> recipes = new ArrayList<>();

    public RecipeStore(Path jsonPath, Path xlsxPath) {
        this.jsonPath = jsonPath;
        this.xlsxPath = xlsxPath;
    }

    public static RecipeStore load() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        Path json = configDir.resolve("wordbanktracker_recipes.json");
        Path xlsx = configDir.resolve("wordbanktracker_recipes.xlsx");
        RecipeStore store = new RecipeStore(json, xlsx);
        store.loadJson();
        return store;
    }

    private void loadJson() {
        if (!Files.exists(jsonPath)) return;
        try {
            String content = Files.readString(jsonPath);
            List<WordbankRecipe> loaded = WordbankRecipe.GSON.fromJson(
                    content, WordbankRecipe.RECIPE_LIST_TYPE);
            if (loaded != null) {
                recipes.clear();
                recipes.addAll(loaded);
                WordBankTrackerMod.LOGGER.info("[WordBankTracker] Loaded {} wordbank recipes", recipes.size());
            }
        } catch (IOException e) {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Failed to read recipe JSON", e);
        }
    }

    public synchronized boolean addRecipe(WordbankRecipe recipe) {
        for (WordbankRecipe existing : recipes) {
            if (existing.name.equalsIgnoreCase(recipe.name)) {
                if ("#FFFFFF".equals(recipe.colorHex)
                        && existing.colorHex != null
                        && !"#FFFFFF".equals(existing.colorHex)) {
                    recipe.colorHex = existing.colorHex;
                }
                // A generic re-capture (e.g. log reparse) must not wipe exact item details.
                if (hasExact(existing) && !hasExact(recipe)) {
                    recipe.ingredients = existing.ingredients;
                }
                break;
            }
        }
        recipes.removeIf(r -> r.name.equalsIgnoreCase(recipe.name));
        recipes.add(recipe);
        save();
        WordBankTrackerMod.LOGGER.info("[WordBankTracker] Added recipe: {} ({} ingredients)",
                recipe.name, recipe.ingredients != null ? recipe.ingredients.size() : 0);
        return true;
    }

    public synchronized boolean removeRecipe(String name) {
        boolean removed = recipes.removeIf(r -> r.name.equalsIgnoreCase(name));
        if (removed) save();
        return removed;
    }

    public synchronized List<WordbankRecipe> getAll() {
        return List.copyOf(recipes);
    }

    public synchronized Optional<WordbankRecipe> findByName(String name) {
        return recipes.stream()
                .filter(r -> r.name.equalsIgnoreCase(name))
                .findFirst();
    }

    public synchronized int size() {
        return recipes.size();
    }

    public synchronized void save() {
        saveJson();
        saveXlsx();
        syncToGoogleSheet();
    }

    public synchronized void exportXlsx() {
        saveXlsx();
    }

    private void syncToGoogleSheet() {
        WordBankTrackerMod.getInstance().getSheetSync().pushAsync(recipes);
    }

    private void saveJson() {
        try {
            Files.writeString(jsonPath, WordbankRecipe.GSON.toJson(recipes));
        } catch (IOException e) {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Failed to save recipe JSON", e);
        }
    }

    private void saveXlsx() {
        try (OutputStream fos = Files.newOutputStream(xlsxPath);
             ZipOutputStream zip = new ZipOutputStream(fos)) {

            int maxIngredients = recipes.stream()
                    .mapToInt(r -> r.ingredients != null ? r.ingredients.size() : 0)
                    .max().orElse(3);
            maxIngredients = Math.max(maxIngredients, 3);

            Map<String, Integer> colorStyleMap = new LinkedHashMap<>();
            int nextStyle = 2;
            for (WordbankRecipe recipe : recipes) {
                String color = normalizeHex(recipe.colorHex);
                if (!colorStyleMap.containsKey(color)) {
                    colorStyleMap.put(color, nextStyle++);
                }
            }

            writeEntry(zip, "[Content_Types].xml", contentTypesXml());
            writeEntry(zip, "_rels/.rels", relsXml());
            writeEntry(zip, "xl/workbook.xml", workbookXml());
            writeEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml());
            writeEntry(zip, "xl/styles.xml", buildStylesXml(colorStyleMap));

            List<String> sharedStrings = new ArrayList<>();
            String sheetXml = buildSheetXml(maxIngredients, sharedStrings, colorStyleMap);
            writeEntry(zip, "xl/sharedStrings.xml", sharedStringsXml(sharedStrings));
            writeEntry(zip, "xl/worksheets/sheet1.xml", sheetXml);

        } catch (IOException e) {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Failed to save recipe XLSX", e);
        }
    }

    private static boolean hasExact(WordbankRecipe recipe) {
        if (recipe.ingredients == null) return false;
        for (WordbankRecipe.Ingredient ing : recipe.ingredients) {
            if (ing.exact) return true;
        }
        return false;
    }

    static String loreSummary(WordbankRecipe recipe) {
        if (recipe.ingredients == null) return "";
        StringBuilder sb = new StringBuilder();
        for (WordbankRecipe.Ingredient ing : recipe.ingredients) {
            if (ing.lore == null || ing.lore.isEmpty()) continue;
            List<String> lines = new ArrayList<>();
            for (String line : ing.lore) {
                if (line != null && !line.isBlank()) lines.add(line.trim());
            }
            if (lines.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" | ");
            sb.append(ing.baseName()).append(": ").append(String.join(" / ", lines));
        }
        return sb.toString();
    }

    private static String normalizeHex(String hex) {
        if (hex == null || hex.isEmpty()) return "#FFFFFF";
        if (!hex.startsWith("#")) hex = "#" + hex;
        return hex.toUpperCase();
    }

    private String buildSheetXml(int maxIngredients, List<String> strings,
                                    Map<String, Integer> colorStyleMap) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">\n");

        sb.append("<cols>");
        sb.append("<col min=\"1\" max=\"1\" width=\"25\" bestFit=\"1\" customWidth=\"1\"/>");
        sb.append("<col min=\"2\" max=\"2\" width=\"12\" bestFit=\"1\" customWidth=\"1\"/>");
        for (int i = 0; i < maxIngredients; i++) {
            sb.append("<col min=\"").append(3 + i).append("\" max=\"").append(3 + i)
              .append("\" width=\"22\" bestFit=\"1\" customWidth=\"1\"/>");
        }
        sb.append("<col min=\"").append(3 + maxIngredients).append("\" max=\"")
          .append(3 + maxIngredients).append("\" width=\"18\" bestFit=\"1\" customWidth=\"1\"/>");
        sb.append("<col min=\"").append(4 + maxIngredients).append("\" max=\"")
          .append(4 + maxIngredients).append("\" width=\"20\" bestFit=\"1\" customWidth=\"1\"/>");
        sb.append("<col min=\"").append(5 + maxIngredients).append("\" max=\"")
          .append(5 + maxIngredients).append("\" width=\"60\" customWidth=\"1\"/>");
        sb.append("</cols>");

        sb.append("<sheetData>\n");

        // Header row
        sb.append("<row r=\"1\">");
        int col = 0;
        col = appendStringCell(sb, 1, col, "Recipe Name", 1, strings);
        col = appendStringCell(sb, 1, col, "Color", 1, strings);
        for (int i = 0; i < maxIngredients; i++) {
            col = appendStringCell(sb, 1, col, "Ingredient " + (char) ('A' + i), 1, strings);
        }
        col = appendStringCell(sb, 1, col, "Discovered By", 1, strings);
        col = appendStringCell(sb, 1, col, "Timestamp", 1, strings);
        appendStringCell(sb, 1, col, "Lore", 1, strings);
        sb.append("</row>\n");

        // Data rows
        for (int r = 0; r < recipes.size(); r++) {
            WordbankRecipe recipe = recipes.get(r);
            int row = r + 2;
            sb.append("<row r=\"").append(row).append("\">");
            col = 0;
            String nameColor = normalizeHex(recipe.colorHex);
            int nameStyleIdx = colorStyleMap.getOrDefault(nameColor, 0);
            col = appendStringCell(sb, row, col, recipe.name != null ? recipe.name : "", nameStyleIdx, strings);
            col = appendStringCell(sb, row, col, recipe.colorHex != null ? recipe.colorHex : "", 0, strings);

            int ingCount = recipe.ingredients != null ? recipe.ingredients.size() : 0;
            for (int i = 0; i < maxIngredients; i++) {
                if (i < ingCount) {
                    WordbankRecipe.Ingredient ing = recipe.ingredients.get(i);
                    String cell = ing.count + "x " + ing.displayName();
                    col = appendStringCell(sb, row, col, cell, 0, strings);
                } else {
                    col = appendStringCell(sb, row, col, "", 0, strings);
                }
            }
            col = appendStringCell(sb, row, col,
                    recipe.discoveredBy != null ? recipe.discoveredBy : "", 0, strings);
            String ts = recipe.timestamp > 0
                    ? TS_FMT.format(Instant.ofEpochMilli(recipe.timestamp)) : "";
            col = appendStringCell(sb, row, col, ts, 0, strings);
            appendStringCell(sb, row, col, loreSummary(recipe), 0, strings);
            sb.append("</row>\n");
        }

        sb.append("</sheetData>\n");
        sb.append("</worksheet>");
        return sb.toString();
    }

    private int appendStringCell(StringBuilder sb, int row, int col, String value,
                                 int styleIdx, List<String> strings) {
        String ref = colRef(col) + row;
        int idx = strings.indexOf(value);
        if (idx < 0) { idx = strings.size(); strings.add(value); }
        sb.append("<c r=\"").append(ref).append("\" t=\"s\"");
        if (styleIdx > 0) sb.append(" s=\"").append(styleIdx).append("\"");
        sb.append("><v>").append(idx).append("</v></c>");
        return col + 1;
    }

    private static String colRef(int col) {
        StringBuilder sb = new StringBuilder();
        col++;
        while (col > 0) {
            col--;
            sb.insert(0, (char) ('A' + col % 26));
            col /= 26;
        }
        return sb.toString();
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String sharedStringsXml(List<String> strings) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"")
          .append(strings.size()).append("\" uniqueCount=\"").append(strings.size()).append("\">\n");
        for (String s : strings) {
            sb.append("<si><t>").append(escapeXml(s)).append("</t></si>\n");
        }
        sb.append("</sst>");
        return sb.toString();
    }

    private static String contentTypesXml() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                  <Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
                </Types>""";
    }

    private static String relsXml() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>""";
    }

    private static String workbookXml() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="Wordbank Recipes" sheetId="1" r:id="rId1"/>
                  </sheets>
                </workbook>""";
    }

    private static String workbookRelsXml() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
                </Relationships>""";
    }

    private static String buildStylesXml(Map<String, Integer> colorStyleMap) {
        int fillCount = 3 + colorStyleMap.size();
        int xfCount = 2 + colorStyleMap.size();

        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">\n");
        sb.append("<fonts count=\"3\">");
        sb.append("<font><sz val=\"11\"/><name val=\"Calibri\"/></font>");
        sb.append("<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>");
        sb.append("<font><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>");
        sb.append("</fonts>\n");
        sb.append("<fills count=\"").append(fillCount).append("\">");
        sb.append("<fill><patternFill patternType=\"none\"/></fill>");
        sb.append("<fill><patternFill patternType=\"gray125\"/></fill>");
        sb.append("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFC47546\"/></patternFill></fill>");
        for (String color : colorStyleMap.keySet()) {
            String argb = "FF" + color.substring(1);
            sb.append("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"")
              .append(argb).append("\"/></patternFill></fill>");
        }
        sb.append("</fills>\n");
        sb.append("<borders count=\"1\">");
        sb.append("<border><left/><right/><top/><bottom/><diagonal/></border>");
        sb.append("</borders>\n");
        sb.append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>\n");
        sb.append("<cellXfs count=\"").append(xfCount).append("\">");
        sb.append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>");
        sb.append("<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/>");
        int fillIdx = 3;
        for (String color : colorStyleMap.keySet()) {
            int fontId = isDarkColor(color) ? 2 : 0;
            sb.append("<xf numFmtId=\"0\" fontId=\"").append(fontId)
              .append("\" fillId=\"").append(fillIdx++)
              .append("\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/>");
        }
        sb.append("</cellXfs>\n");
        sb.append("</styleSheet>");
        return sb.toString();
    }

    private static boolean isDarkColor(String hex) {
        try {
            String h = hex.startsWith("#") ? hex.substring(1) : hex;
            int r = Integer.parseInt(h.substring(0, 2), 16);
            int g = Integer.parseInt(h.substring(2, 4), 16);
            int b = Integer.parseInt(h.substring(4, 6), 16);
            double lum = 0.299 * r + 0.587 * g + 0.114 * b;
            return lum < 128;
        } catch (Exception e) {
            return false;
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, String content)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
