package com.wordbanktracker;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public class SheetSync {
    // Only Apps Script web-app deployments are accepted, so recipe data can't be sent anywhere else.
    private static final Pattern APPS_SCRIPT_URL =
            Pattern.compile("^https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]{20,200}/exec$");
    private static final Gson GSON = new Gson();
    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    public record Result(boolean ok, String message) {}

    private final ModConfig config;
    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "WordBankTracker-SheetSync");
        t.setDaemon(true);
        return t;
    });
    private final AtomicReference<List<WordbankRecipe>> pending = new AtomicReference<>();

    public SheetSync(ModConfig config) {
        this.config = config;
    }

    public static boolean isValidUrl(String url) {
        return url != null && APPS_SCRIPT_URL.matcher(url.trim()).matches();
    }

    public boolean isConfigured() {
        return isValidUrl(config.googleSheetUrl) && config.sheetToken != null && !config.sheetToken.isEmpty();
    }

    public CompletableFuture<Result> testConnection(String url) {
        if (!isValidUrl(url)) {
            return CompletableFuture.completedFuture(new Result(false,
                    "That isn't an Apps Script web app URL (it should end in /exec)"));
        }
        JsonObject body = new JsonObject();
        body.addProperty("token", config.getOrCreateSheetToken());
        body.addProperty("action", "ping");
        return CompletableFuture.supplyAsync(() -> post(url.trim(), body), executor);
    }

    public void pushAsync(List<WordbankRecipe> recipes) {
        if (!isConfigured()) return;
        // Coalesce bursts of saves into one upload of the latest state.
        if (pending.getAndSet(List.copyOf(recipes)) == null) {
            executor.execute(() -> {
                List<WordbankRecipe> latest = pending.getAndSet(null);
                if (latest == null) return;
                Result result = post(config.googleSheetUrl, buildSyncBody(latest));
                if (result.ok()) {
                    WordBankTrackerMod.LOGGER.info("[WordBankTracker] Sheet synced ({} recipes)", latest.size());
                } else {
                    WordBankTrackerMod.LOGGER.warn("[WordBankTracker] Sheet sync failed: {}", result.message());
                }
            });
        }
    }

    public CompletableFuture<Result> pushNow(List<WordbankRecipe> recipes) {
        if (!isConfigured()) {
            return CompletableFuture.completedFuture(new Result(false, "No Google Sheet is set up"));
        }
        List<WordbankRecipe> snapshot = List.copyOf(recipes);
        return CompletableFuture.supplyAsync(
                () -> post(config.googleSheetUrl, buildSyncBody(snapshot)), executor);
    }

    private JsonObject buildSyncBody(List<WordbankRecipe> recipes) {
        int maxIngredients = 3;
        for (WordbankRecipe r : recipes) {
            if (r.ingredients != null) maxIngredients = Math.max(maxIngredients, r.ingredients.size());
        }

        List<String> header = new ArrayList<>(List.of("Recipe Name", "Color"));
        for (int i = 0; i < maxIngredients; i++) header.add("Ingredient " + (i + 1));
        header.addAll(List.of("Discovered By", "Timestamp", "Lore"));

        List<List<String>> rows = new ArrayList<>();
        List<String> colors = new ArrayList<>();
        for (WordbankRecipe r : recipes) {
            List<String> row = new ArrayList<>();
            row.add(r.name == null ? "" : r.name);
            row.add(r.colorHex == null ? "" : r.colorHex);
            for (int i = 0; i < maxIngredients; i++) {
                if (r.ingredients != null && i < r.ingredients.size()) {
                    WordbankRecipe.Ingredient ing = r.ingredients.get(i);
                    row.add(ing.count + "x " + ing.displayName());
                } else {
                    row.add("");
                }
            }
            row.add(config.includeUsernameInSheet && r.discoveredBy != null ? r.discoveredBy : "");
            row.add(r.timestamp > 0 ? TS_FMT.format(Instant.ofEpochMilli(r.timestamp)) : "");
            row.add(RecipeStore.loreSummary(r));
            rows.add(row);
            colors.add(r.colorHex == null ? "#FFFFFF" : r.colorHex.toUpperCase());
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("token", config.getOrCreateSheetToken());
        payload.put("action", "sync");
        payload.put("header", header);
        payload.put("rows", rows);
        payload.put("colors", colors);
        return GSON.toJsonTree(payload).getAsJsonObject();
    }

    // Never log the URL or token: anyone holding both could write to the user's sheet.
    private Result post(String url, JsonObject body) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            String text = resp.body() == null ? "" : resp.body().trim();

            if (text.startsWith("<")) {
                return new Result(false, "Google returned a web page instead of the script. "
                        + "Check the deployment: Execute as \"Me\", Who has access \"Anyone\".");
            }
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) return new Result(false, "Unexpected reply (HTTP " + resp.statusCode() + ")");
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has("ok") && obj.get("ok").getAsBoolean()) return new Result(true, "Connected");
            String error = obj.has("error") ? obj.get("error").getAsString() : "unknown error";
            if ("unauthorized".equals(error)) {
                return new Result(false, "The script rejected the token. Click \"Copy Script\" again, "
                        + "paste it over the old code, then Deploy > Manage deployments > Edit > New version.");
            }
            return new Result(false, "Script error: " + error);
        } catch (Exception e) {
            return new Result(false, "Couldn't reach Google: " + e.getClass().getSimpleName());
        }
    }
}
