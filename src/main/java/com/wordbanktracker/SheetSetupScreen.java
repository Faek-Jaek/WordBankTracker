package com.wordbanktracker;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class SheetSetupScreen extends Screen {
    private static final String SCRIPT_RESOURCE = "/assets/wordbanktracker/Code.gs";
    private static final String TOKEN_LINE = "const TOKEN = 'PASTE_YOUR_TOKEN_HERE';";
    private static final String NEW_SHEET_URL = "https://sheets.new";

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GOLD = 0xFFFFAA00;
    private static final int GREEN = 0xFF55FF55;
    private static final int RED = 0xFFFF5555;
    private static final int YELLOW = 0xFFFFFF55;

    private static final String[] STEPS = {
            "1. Click \"Open Google Sheets\" to make a new blank sheet (you must be signed in to Google).",
            "2. In the sheet, open Extensions > Apps Script and delete the sample code.",
            "3. Click \"Copy Script\", paste it into the editor, and press Save. It contains your private key; don't share it.",
            "4. Click Deploy > New deployment > gear icon > Web app. Set \"Execute as: Me\" and \"Who has access: Anyone\", then Deploy.",
            "5. Approve the permissions. Google warns because the script is yours and unverified: Advanced > Go to project (unsafe).",
            "6. Copy the Web app URL (ends in /exec), paste it below, and click Test & Save."
    };

    private final Screen parent;
    private final boolean chestJustSelected;
    private EditBox urlBox;
    private Button testButton;
    private List<FormattedCharSequence> stepLines = List.of();
    private String status = "";
    private int statusColor = GRAY;
    private int contentLeft;
    private int contentWidth;
    private int stepsTop;
    private int statusTop;

    public SheetSetupScreen(Screen parent, boolean chestJustSelected) {
        super(Component.literal("WordBankTracker: Google Sheet Setup"));
        this.parent = parent;
        this.chestJustSelected = chestJustSelected;
    }

    @Override
    protected void init() {
        contentWidth = Math.min(380, width - 20);
        contentLeft = (width - contentWidth) / 2;
        int half = (contentWidth - 4) / 2;

        int y = chestJustSelected ? 34 : 24;
        stepsTop = y;
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (String step : STEPS) {
            lines.addAll(font.split(Component.literal(step), contentWidth));
        }
        stepLines = lines;
        y += stepLines.size() * 10 + 6;

        addRenderableWidget(Button.builder(Component.literal("Open Google Sheets"),
                        b -> ConfirmLinkScreen.confirmLinkNow(this, NEW_SHEET_URL))
                .bounds(contentLeft, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Copy Script"), b -> copyScript())
                .bounds(contentLeft + half + 4, y, half, 20).build());
        y += 26;

        String previous = urlBox != null ? urlBox.getValue() : config().googleSheetUrl;
        urlBox = new EditBox(font, contentLeft, y, contentWidth, 20, Component.literal("Web app URL"));
        urlBox.setMaxLength(300);
        urlBox.setHint(Component.literal("https://script.google.com/macros/s/.../exec"));
        if (previous != null) urlBox.setValue(previous);
        addRenderableWidget(urlBox);
        y += 26;

        testButton = addRenderableWidget(Button.builder(Component.literal("Test & Save"), b -> testAndSave())
                .bounds(contentLeft, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Skip (save locally only)"), b -> onClose())
                .bounds(contentLeft + half + 4, y, half, 20).build());
        y += 26;
        statusTop = y;
    }

    private ModConfig config() {
        return WordBankTrackerMod.getInstance().getConfig();
    }

    private void copyScript() {
        try (InputStream in = SheetSetupScreen.class.getResourceAsStream(SCRIPT_RESOURCE)) {
            if (in == null) throw new IOException("script missing from jar");
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String token = config().getOrCreateSheetToken();
            minecraft.keyboardHandler.setClipboard(
                    script.replace(TOKEN_LINE, "const TOKEN = '" + token + "';"));
            setStatus("Script copied. Paste it into Apps Script, replacing everything there.", GREEN);
        } catch (IOException e) {
            setStatus("Couldn't load the script: " + e.getMessage(), RED);
        }
    }

    private void testAndSave() {
        String url = urlBox.getValue().trim();
        if (!SheetSync.isValidUrl(url)) {
            setStatus("That isn't a web app URL. It should look like https://script.google.com/macros/s/.../exec", RED);
            return;
        }
        testButton.active = false;
        setStatus("Testing connection...", YELLOW);

        SheetSync sync = WordBankTrackerMod.getInstance().getSheetSync();
        sync.testConnection(url).thenAccept(result -> minecraft.execute(() -> {
            testButton.active = true;
            if (!result.ok()) {
                setStatus(result.message(), RED);
                return;
            }
            config().googleSheetUrl = url;
            config().save();
            RecipeStore store = WordBankTrackerMod.getInstance().getRecipeStore();
            setStatus("Connected! Uploading " + store.size() + " recipes...", GREEN);
            sync.pushNow(store.getAll()).thenAccept(push -> minecraft.execute(() -> setStatus(
                    push.ok() ? "All set. Your sheet updates every time you discover a recipe." : push.message(),
                    push.ok() ? GREEN : RED)));
        }));
    }

    private void setStatus(String text, int color) {
        status = text;
        statusColor = color;
    }

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        super.render(gfx, mouseX, mouseY, partialTick);

        gfx.drawCenteredString(font, title, width / 2, 8, GOLD);
        if (chestJustSelected) {
            gfx.drawCenteredString(font,
                    Component.literal("Wordbank chest saved. Link a Google Sheet to back up your recipes:"),
                    width / 2, 20, GRAY);
        }

        int y = stepsTop;
        for (FormattedCharSequence line : stepLines) {
            gfx.drawString(font, line, contentLeft, y, WHITE, false);
            y += 10;
        }

        if (!status.isEmpty()) {
            int sy = statusTop;
            for (FormattedCharSequence line : font.split(Component.literal(status), contentWidth)) {
                gfx.drawCenteredString(font, line, width / 2, sy, statusColor);
                sy += 10;
            }
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
