package com.wordbanktracker;

import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public class ChatLogParser {
    private static final Pattern LOG_CHAT_LINE = Pattern.compile(
            "\\[\\d{2}:\\d{2}:\\d{2}]\\s+\\[.+?/INFO].*?:\\s*\\[CHAT]\\s*(.+)");

    private static final Pattern COMPLETION_PATTERN = Pattern.compile(
            "Wordbank recipe complete and turned (.+) into (.+)",
            Pattern.CASE_INSENSITIVE);

    public record ScanResult(int filesScanned, int recipesFound, int newRecipes) {}

    public static void scanAsync(RecipeStore store, Consumer<ScanResult> callback) {
        CompletableFuture.runAsync(() -> {
            ScanResult result = scan(store);
            callback.accept(result);
        }).exceptionally(err -> {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Log scan failed", err);
            callback.accept(new ScanResult(0, 0, 0));
            return null;
        });
    }

    public static ScanResult scan(RecipeStore store) {
        Path logsDir = FabricLoader.getInstance().getGameDir().resolve("logs");
        if (!Files.isDirectory(logsDir)) {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Logs directory not found: {}", logsDir);
            return new ScanResult(0, 0, 0);
        }

        int filesScanned = 0;
        int totalFound = 0;
        int existingBefore = store.size();
        List<Path> logFiles = new ArrayList<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(logsDir)) {
            for (Path path : stream) {
                String name = path.getFileName().toString();
                if (name.endsWith(".log") || name.endsWith(".log.gz")) {
                    logFiles.add(path);
                }
            }
        } catch (IOException e) {
            WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Failed to list log files", e);
            return new ScanResult(0, 0, 0);
        }

        logFiles.sort((a, b) -> {
            try {
                return Files.getLastModifiedTime(a).compareTo(Files.getLastModifiedTime(b));
            } catch (IOException e) {
                return 0;
            }
        });

        for (Path logFile : logFiles) {
            try {
                int found = processLogFile(logFile, store);
                totalFound += found;
                filesScanned++;
            } catch (IOException e) {
                WordBankTrackerMod.LOGGER.debug("[WordBankTracker] Failed to read log: {}", logFile.getFileName(), e);
            }
        }

        int newRecipes = store.size() - existingBefore;
        WordBankTrackerMod.LOGGER.info("[WordBankTracker] Log scan: {} files, {} matches, {} new recipes",
                filesScanned, totalFound, newRecipes);
        return new ScanResult(filesScanned, totalFound, newRecipes);
    }

    private static int processLogFile(Path path, RecipeStore store) throws IOException {
        int found = 0;
        BufferedReader reader;

        if (path.toString().endsWith(".gz")) {
            reader = new BufferedReader(new InputStreamReader(
                    new GZIPInputStream(Files.newInputStream(path))));
        } else {
            reader = Files.newBufferedReader(path);
        }

        try (reader) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher logMatch = LOG_CHAT_LINE.matcher(line);
                if (!logMatch.matches()) continue;

                String rawChatText = logMatch.group(1).trim();
                String chatText = WordbankChatParser.stripFormatting(rawChatText);
                Matcher compMatch = COMPLETION_PATTERN.matcher(chatText);
                if (!compMatch.matches()) continue;

                String ingredientsPart = compMatch.group(1).trim();
                String resultName = compMatch.group(2).trim();

                if (resultName.isEmpty()) continue;

                java.util.Optional<WordbankRecipe> existing = store.findByName(resultName);
                if (existing.isPresent() && !"#FFFFFF".equals(existing.get().colorHex)) continue;

                List<WordbankRecipe.Ingredient> ingredients =
                        WordbankChatParser.parseIngredients(ingredientsPart);
                if (ingredients.isEmpty()) continue;

                String colorHex = extractColorFromRawText(rawChatText);
                WordbankRecipe recipe = new WordbankRecipe(
                        resultName, colorHex, ingredients, "log_scan", System.currentTimeMillis());
                store.addRecipe(recipe);
                found++;
            }
        }
        return found;
    }

    private static String extractColorFromRawText(String rawText) {
        int intoIdx = rawText.toLowerCase().indexOf("into ");
        if (intoIdx < 0) return "#FFFFFF";

        String afterInto = rawText.substring(intoIdx + 5);
        String lastColorCode = null;
        int i = 0;
        while (i < afterInto.length() - 1) {
            if (afterInto.charAt(i) == '§') {
                char code = Character.toLowerCase(afterInto.charAt(i + 1));
                if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')) {
                    lastColorCode = String.valueOf(code);
                }
                i += 2;
            } else {
                break;
            }
        }
        if (lastColorCode != null) {
            return sectionCodeToHex(lastColorCode.charAt(0));
        }
        return "#FFFFFF";
    }

    private static String sectionCodeToHex(char code) {
        return switch (code) {
            case '0' -> "#000000";
            case '1' -> "#0000AA";
            case '2' -> "#00AA00";
            case '3' -> "#00AAAA";
            case '4' -> "#AA0000";
            case '5' -> "#AA00AA";
            case '6' -> "#FFAA00";
            case '7' -> "#AAAAAA";
            case '8' -> "#555555";
            case '9' -> "#5555FF";
            case 'a' -> "#55FF55";
            case 'b' -> "#55FFFF";
            case 'c' -> "#FF5555";
            case 'd' -> "#FF55FF";
            case 'e' -> "#FFFF55";
            case 'f' -> "#FFFFFF";
            default -> "#FFFFFF";
        };
    }
}
