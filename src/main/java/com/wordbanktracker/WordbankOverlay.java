package com.wordbanktracker;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.world.inventory.ChestMenu;

import java.util.List;

public class WordbankOverlay {
    private static final int CHEST_GUI_WIDTH = 176;
    private static final int SINGLE_CHEST_HEIGHT = 166;
    private static final int DOUBLE_CHEST_HEIGHT = 222;
    private static final int PANEL_GAP = 4;
    private static final int PANEL_MAX_WIDTH = 180;
    private static final int PADDING = 6;
    private static final int LINE_HEIGHT = 10;

    private static final int BG_COLOR = 0xE0101010;
    private static final int BORDER_COLOR = 0xFF3A3A3A;
    private static final int HEADER_COLOR = 0xFFC47546;
    private static final int TEXT_COLOR = 0xFFE7D8B5;
    private static final int GREEN = 0xFF55FF55;
    private static final int YELLOW = 0xFFFFFF55;
    private static final int RED = 0xFFFF5555;
    private static final int GRAY = 0xFF888888;
    private static final int SEPARATOR_COLOR = 0xFF4D4D4D;
    private static final int CHECK_COLOR = 0xFF55FF55;
    private static final int CYAN = 0xFF55FFFF;

    private static WordbankChestTracker tracker;
    private static int scrollOffset = 0;

    public static void attach(Screen screen, WordbankChestTracker chestTracker) {
        tracker = chestTracker;
        scrollOffset = 0;

        ScreenEvents.afterRender(screen).register(WordbankOverlay::render);
    }

    private static void render(Screen screen, GuiGraphics gfx, int mouseX, int mouseY, float delta) {
        if (tracker == null || !tracker.isTrackingActive()) return;
        if (!(screen instanceof ContainerScreen containerScreen)) return;

        Minecraft mc = Minecraft.getInstance();
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();

        int rows = 3;
        if (containerScreen.getMenu() instanceof ChestMenu chestMenu) {
            rows = chestMenu.getRowCount();
        }
        int guiH = rows <= 3 ? SINGLE_CHEST_HEIGHT : DOUBLE_CHEST_HEIGHT;

        int guiRight = (screenW + CHEST_GUI_WIDTH) / 2;
        int guiTop = (screenH - guiH) / 2;

        int panelX = guiRight + PANEL_GAP;
        int panelW = Math.min(PANEL_MAX_WIDTH, screenW - panelX - PANEL_GAP);

        if (panelW < 80) return;

        List<WordbankChestTracker.MatchResult> matches = tracker.getCurrentMatches();

        int contentHeight = calculateContentHeight(matches, mc, panelW);
        int panelH = Math.min(contentHeight + PADDING * 2, guiH);
        int panelY = guiTop;

        gfx.fill(panelX, panelY, panelX + panelW, panelY + panelH, BG_COLOR);
        drawBorder(gfx, panelX, panelY, panelW, panelH);

        gfx.enableScissor(panelX, panelY, panelX + panelW, panelY + panelH);

        int y = panelY + PADDING - scrollOffset;
        int textX = panelX + PADDING;
        int maxTextW = panelW - PADDING * 2;

        gfx.drawString(mc.font, "Wordbank Matches", textX, y, HEADER_COLOR, true);
        y += LINE_HEIGHT + 2;

        gfx.fill(panelX + PADDING, y, panelX + panelW - PADDING, y + 1, SEPARATOR_COLOR);
        y += 4;

        if (matches.isEmpty()) {
            if (tracker.getDisqualifiedCount() > 0) {
                gfx.drawString(mc.font, "★", textX, y, CYAN, false);
                gfx.drawString(mc.font, "Potential New Recipe!", textX + 12, y, CYAN, false);
                y += LINE_HEIGHT;
                gfx.drawString(mc.font, tracker.getDisqualifiedCount() + " known disqualified",
                        textX + 2, y, GRAY, false);
            } else {
                gfx.drawString(mc.font, "✓", textX, y, CHECK_COLOR, false);
                gfx.drawString(mc.font, "No recipes found!", textX + 12, y, GRAY, false);
            }
        } else {
            for (int i = 0; i < matches.size(); i++) {
                WordbankChestTracker.MatchResult match = matches.get(i);
                y = renderMatch(gfx, mc, match, textX, y, maxTextW);

                if (i < matches.size() - 1) {
                    gfx.fill(panelX + PADDING, y, panelX + panelW - PADDING, y + 1, SEPARATOR_COLOR);
                    y += 4;
                }
            }
        }

        gfx.disableScissor();
    }

    private static int renderMatch(GuiGraphics gfx, Minecraft mc,
                                   WordbankChestTracker.MatchResult match,
                                   int x, int y, int maxW) {
        int nameColor = match.recipe().parseColor();
        String name = match.recipe().name;
        if (name.length() > 20) name = name.substring(0, 18) + "..";
        gfx.drawString(mc.font, name, x, y, nameColor, true);

        int pctInt = Math.round(match.score() * 100);
        String pct = pctInt + "%";
        int pctW = mc.font.width(pct);
        int pctColor = pctInt >= 100 ? GREEN : pctInt >= 50 ? YELLOW : RED;
        gfx.drawString(mc.font, pct, x + maxW - pctW, y, pctColor, false);
        y += LINE_HEIGHT + 1;

        for (WordbankChestTracker.IngredientStatus is : match.ingredientStatuses()) {
            String symbol;
            int symbolColor;
            String detail;
            int detailColor;

            switch (is.status()) {
                case FULFILLED -> {
                    symbol = "✓";
                    symbolColor = GREEN;
                    detail = is.ingredient().count + "x " + is.ingredient().displayName();
                    detailColor = GREEN;
                }
                case PARTIAL -> {
                    symbol = "●";
                    symbolColor = YELLOW;
                    detail = is.presentCount() + "/" + is.ingredient().count + " " +
                             is.ingredient().displayName();
                    detailColor = YELLOW;
                }
                case MISSING -> {
                    symbol = "✗";
                    symbolColor = RED;
                    detail = is.ingredient().count + "x " + is.ingredient().displayName();
                    detailColor = RED;
                }
                default -> { continue; }
            }
            // Recipe only knows the material, so a named/lored item here may not be the right one.
            if (is.unverified()) detail += " ?";

            gfx.drawString(mc.font, symbol, x + 2, y, symbolColor, false);
            String trimmed = trimToWidth(mc, detail, maxW - 14);
            gfx.drawString(mc.font, trimmed, x + 12, y, detailColor, false);
            y += LINE_HEIGHT;
        }

        y += 3;
        return y;
    }

    private static int calculateContentHeight(List<WordbankChestTracker.MatchResult> matches,
                                              Minecraft mc, int panelW) {
        int height = LINE_HEIGHT + 6;
        if (matches.isEmpty()) {
            height += LINE_HEIGHT;
            if (tracker != null && tracker.getDisqualifiedCount() > 0) {
                height += LINE_HEIGHT;
            }
        } else {
            for (int i = 0; i < matches.size(); i++) {
                height += LINE_HEIGHT + 1;
                height += matches.get(i).ingredientStatuses().size() * LINE_HEIGHT;
                height += 3;
                if (i < matches.size() - 1) height += 4;
            }
        }
        return height;
    }

    private static String trimToWidth(Minecraft mc, String text, int maxWidth) {
        if (mc.font.width(text) <= maxWidth) return text;
        while (text.length() > 1 && mc.font.width(text + "..") > maxWidth) {
            text = text.substring(0, text.length() - 1);
        }
        return text + "..";
    }

    private static void drawBorder(GuiGraphics gfx, int x, int y, int w, int h) {
        gfx.fill(x, y, x + w, y + 1, BORDER_COLOR);
        gfx.fill(x, y + h - 1, x + w, y + h, BORDER_COLOR);
        gfx.fill(x, y, x + 1, y + h, BORDER_COLOR);
        gfx.fill(x + w - 1, y, x + w, y + h, BORDER_COLOR);
    }

    public static void handleScroll(double amount) {
        scrollOffset = Math.max(0, scrollOffset - (int) (amount * LINE_HEIGHT));
    }
}
