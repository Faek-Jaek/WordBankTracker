package com.wordbanktracker;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import java.util.*;

public class WordbankChestTracker {
    private static KeyMapping chestSelectKey;

    private final RecipeStore store;
    private volatile BlockPos lastInteractedPos;
    private boolean trackingActive = false;
    private int scanCooldown = 0;
    private Map<String, Integer> lastInventoryHash = Collections.emptyMap();
    private List<MatchResult> currentMatches = Collections.emptyList();
    private int disqualifiedCount = 0;
    private volatile List<ChestItem> lastSnapshot;

    public WordbankChestTracker(RecipeStore store) {
        this.store = store;
    }

    public void register() {
        chestSelectKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.wordbanktracker.select_chest",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_SEMICOLON,
                KeyMapping.Category.MISC
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (chestSelectKey.consumeClick()) {
                onSelectChest(client);
            }
        });

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (hitResult instanceof BlockHitResult blockHit) {
                lastInteractedPos = blockHit.getBlockPos();
            }
            return InteractionResult.PASS;
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!WordBankTrackerMod.getInstance().getServerDetector().isOnCivMC()) return;
            if (!(screen instanceof ContainerScreen containerScreen)) return;

            ModConfig config = WordBankTrackerMod.getInstance().getConfig();
            if (!config.hasWordbankChest()) return;
            if (lastInteractedPos == null) return;

            if (!config.isWordbankChestPos(
                    lastInteractedPos.getX(),
                    lastInteractedPos.getY(),
                    lastInteractedPos.getZ())) {
                return;
            }

            trackingActive = true;
            scanCooldown = 0;
            currentMatches = Collections.emptyList();
            disqualifiedCount = 0;
            lastInventoryHash = Collections.emptyMap();

            WordBankTrackerMod.LOGGER.info("[WordBankTracker] Wordbank chest opened — tracking active");

            ScreenEvents.afterTick(screen).register(tickedScreen -> {
                if (!trackingActive) return;
                scanCooldown--;
                if (scanCooldown > 0) return;
                scanCooldown = 5;
                scanInventory(containerScreen);
            });

            ScreenEvents.remove(screen).register(closedScreen -> {
                trackingActive = false;
                currentMatches = Collections.emptyList();
                disqualifiedCount = 0;
                lastInventoryHash = Collections.emptyMap();
                WordBankTrackerMod.LOGGER.debug("[WordBankTracker] Wordbank chest closed — tracking stopped");
            });

            WordbankOverlay.attach(screen, this);
        });
    }

    private void onSelectChest(Minecraft client) {
        if (!WordBankTrackerMod.getInstance().getServerDetector().isOnCivMC()) {
            if (client.player != null) {
                client.player.displayClientMessage(
                        Component.literal("§7[WordBankTracker] Not on CivMC"), false);
            }
            return;
        }
        if (client.player == null || client.level == null) return;

        HitResult hit = client.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) ||
                hit.getType() != HitResult.Type.BLOCK) {
            client.player.displayClientMessage(
                    Component.literal("§c[WordBankTracker] §7Look at a chest to select it"), false);
            return;
        }

        BlockPos pos = blockHit.getBlockPos();
        BlockState state = client.level.getBlockState(pos);

        if (!(state.getBlock() instanceof ChestBlock)) {
            client.player.displayClientMessage(
                    Component.literal("§c[WordBankTracker] §7That's not a chest"), false);
            return;
        }

        ChestType chestType = state.getValue(ChestBlock.TYPE);
        ModConfig config = WordBankTrackerMod.getInstance().getConfig();

        if (chestType == ChestType.SINGLE) {
            config.setWordbankChest(pos.getX(), pos.getY(), pos.getZ(),
                    Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, false);
            client.player.displayClientMessage(Component.literal(
                    "§a[WordBankTracker] §7Wordbank chest set at " +
                    pos.getX() + ", " + pos.getY() + ", " + pos.getZ() +
                    " (single chest)"), false);
        } else {
            Direction facing = state.getValue(ChestBlock.FACING);
            BlockPos partnerPos;
            if (chestType == ChestType.LEFT) {
                partnerPos = pos.relative(facing.getClockWise());
            } else {
                partnerPos = pos.relative(facing.getCounterClockWise());
            }
            config.setWordbankChest(pos.getX(), pos.getY(), pos.getZ(),
                    partnerPos.getX(), partnerPos.getY(), partnerPos.getZ(), true);
            client.player.displayClientMessage(Component.literal(
                    "§a[WordBankTracker] §7Wordbank chest set at " +
                    pos.getX() + ", " + pos.getY() + ", " + pos.getZ() +
                    " (double chest)"), false);
        }

        if (!WordBankTrackerMod.getInstance().getSheetSync().isConfigured()) {
            client.setScreen(new SheetSetupScreen(null, true));
        }
    }

    private void scanInventory(ContainerScreen screen) {
        ChestMenu menu = screen.getMenu();
        int slotCount = menu.getRowCount() * 9;

        Map<String, ChestItem> byKey = new LinkedHashMap<>();

        for (int i = 0; i < slotCount; i++) {
            if (i == 0) continue;

            ItemStack stack = menu.getSlot(i).getItem();
            if (stack.isEmpty()) continue;

            ChestItem item = describe(stack);
            byKey.merge(item.exactKey(), item, (a, b) ->
                    new ChestItem(a.itemId(), a.customName(), a.lore(), a.count() + b.count()));
        }

        Map<String, Integer> fingerprint = new LinkedHashMap<>();
        byKey.forEach((k, v) -> fingerprint.put(k, v.count()));
        if (fingerprint.equals(lastInventoryHash)) return;
        lastInventoryHash = fingerprint;

        List<ChestItem> items = List.copyOf(byKey.values());
        if (items.isEmpty()) {
            currentMatches = Collections.emptyList();
            disqualifiedCount = 0;
            return;
        }

        lastSnapshot = items;
        currentMatches = findMatches(items);
    }

    static ChestItem describe(ItemStack stack) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        List<String> lore = extractLore(stack);

        // Paper is always stored as plain "Paper"; secure notes and plates are told apart by lore.
        String name = null;
        if (!"minecraft:paper".equals(itemId)) {
            Component customName = stack.get(DataComponents.CUSTOM_NAME);
            if (customName != null) {
                name = customName.getString().trim();
            } else {
                // Covers player heads ("X's Head") and server-defined item names.
                String hover = stack.getHoverName().getString().trim();
                String plain = Component.translatable(stack.getItem().getDescriptionId()).getString().trim();
                if (!hover.equals(plain)) name = hover;
            }
            if (name != null && name.isEmpty()) name = null;
        }

        return new ChestItem(itemId, name, lore, stack.getCount());
    }

    static List<String> extractLore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null || lore.lines().isEmpty()) return null;
        List<String> lines = new ArrayList<>();
        for (Component line : lore.lines()) {
            lines.add(line.getString());
        }
        return lines;
    }

    private List<MatchResult> findMatches(List<ChestItem> chestItems) {
        List<MatchResult> matches = new ArrayList<>();
        int disqualified = 0;

        for (WordbankRecipe recipe : store.getAll()) {
            if (recipe.ingredients == null || recipe.ingredients.isEmpty()) continue;

            List<IngredientStatus> statuses = new ArrayList<>();
            int fulfilled = 0;
            int hasAny = 0;
            boolean excess = false;

            for (WordbankRecipe.Ingredient ing : recipe.ingredients) {
                int present = 0;
                boolean unverified = false;
                for (ChestItem item : chestItems) {
                    if (!item.satisfies(ing)) continue;
                    present += item.count();
                    if (!ing.exact && item.hasDetails()) unverified = true;
                }

                if (present > ing.count) {
                    statuses.add(new IngredientStatus(ing, present, MatchStatus.EXCESS, unverified));
                    excess = true;
                    hasAny++;
                } else if (present == ing.count) {
                    statuses.add(new IngredientStatus(ing, present, MatchStatus.FULFILLED, unverified));
                    fulfilled++;
                    hasAny++;
                } else if (present > 0) {
                    statuses.add(new IngredientStatus(ing, present, MatchStatus.PARTIAL, unverified));
                    hasAny++;
                } else {
                    statuses.add(new IngredientStatus(ing, 0, MatchStatus.MISSING, false));
                }
            }

            if (excess) {
                disqualified++;
                continue;
            }

            if (hasAny > 0) {
                float score = (float) fulfilled / recipe.ingredients.size();
                matches.add(new MatchResult(recipe, statuses, score));
            }
        }

        this.disqualifiedCount = disqualified;
        matches.sort((a, b) -> Float.compare(b.score, a.score));
        return matches;
    }

    public boolean isTrackingActive() {
        return trackingActive;
    }

    public List<MatchResult> getCurrentMatches() {
        return currentMatches;
    }

    public int getDisqualifiedCount() {
        return disqualifiedCount;
    }

    // Only trusts the snapshot when it lines up with the completion message; otherwise stays generic.
    public List<WordbankRecipe.Ingredient> enrichFromSnapshot(List<WordbankRecipe.Ingredient> parsed) {
        List<ChestItem> snapshot = lastSnapshot;
        if (snapshot == null || snapshot.isEmpty() || parsed.isEmpty()) return parsed;

        List<WordbankRecipe.Ingredient> result = matchByVariant(parsed, snapshot);
        if (result == null) result = matchByItemId(parsed, snapshot);
        if (result == null) {
            WordBankTrackerMod.LOGGER.info("[WordBankTracker] Chest snapshot didn't line up with recipe; keeping generic ingredients");
            return parsed;
        }

        lastSnapshot = null;
        return result;
    }

    // The server usually lists each distinct item (name/lore included) as its own entry.
    private static List<WordbankRecipe.Ingredient> matchByVariant(List<WordbankRecipe.Ingredient> parsed,
                                                                  List<ChestItem> snapshot) {
        if (parsed.size() != snapshot.size()) return null;

        ChestItem[] assigned = new ChestItem[parsed.size()];
        Set<ChestItem> used = Collections.newSetFromMap(new IdentityHashMap<>());

        for (int i = 0; i < parsed.size(); i++) {
            WordbankRecipe.Ingredient ing = parsed.get(i);
            for (ChestItem item : snapshot) {
                if (!used.contains(item) && item.itemId().equals(ing.itemId) && item.count() == ing.count) {
                    assigned[i] = item;
                    used.add(item);
                    break;
                }
            }
        }
        // Chat names don't always match registry ids (e.g. "Redstone Dust"); fall back to a unique count.
        for (int i = 0; i < parsed.size(); i++) {
            if (assigned[i] != null) continue;
            ChestItem only = null;
            int candidates = 0;
            for (ChestItem item : snapshot) {
                if (!used.contains(item) && item.count() == parsed.get(i).count) {
                    only = item;
                    candidates++;
                }
            }
            if (candidates != 1) return null;
            assigned[i] = only;
            used.add(only);
        }

        List<WordbankRecipe.Ingredient> result = new ArrayList<>();
        for (ChestItem item : assigned) result.add(item.toIngredient(item.count()));
        return result;
    }

    // Fallback for when the server merges different variants of one material into a single entry.
    private static List<WordbankRecipe.Ingredient> matchByItemId(List<WordbankRecipe.Ingredient> parsed,
                                                                 List<ChestItem> snapshot) {
        Map<String, Integer> snapshotTotals = new HashMap<>();
        for (ChestItem item : snapshot) snapshotTotals.merge(item.itemId(), item.count(), Integer::sum);

        Map<String, Integer> parsedTotals = new HashMap<>();
        for (WordbankRecipe.Ingredient ing : parsed) parsedTotals.merge(ing.itemId, ing.count, Integer::sum);

        if (!snapshotTotals.equals(parsedTotals)) return null;

        List<WordbankRecipe.Ingredient> result = new ArrayList<>();
        for (ChestItem item : snapshot) result.add(item.toIngredient(item.count()));
        return result;
    }

    public enum MatchStatus { FULFILLED, PARTIAL, MISSING, EXCESS }

    public record ChestItem(String itemId, String customName, List<String> lore, int count) {
        String exactKey() {
            return WordbankRecipe.Ingredient.exactKey(itemId, customName, lore);
        }

        boolean hasDetails() {
            return customName != null || (lore != null && !lore.isEmpty());
        }

        boolean satisfies(WordbankRecipe.Ingredient ing) {
            if (!itemId.equals(ing.itemId)) return false;
            if (ing.exact) return exactKey().equals(ing.exactKey());
            if (ing.customName != null && !ing.customName.isEmpty()) {
                return ing.customName.equals(customName);
            }
            return true;
        }

        WordbankRecipe.Ingredient toIngredient(int amount) {
            WordbankRecipe.Ingredient ing = new WordbankRecipe.Ingredient(
                    itemId, amount, customName, lore == null ? null : new ArrayList<>(lore));
            ing.exact = true;
            return ing;
        }
    }

    public record IngredientStatus(WordbankRecipe.Ingredient ingredient,
                                   int presentCount, MatchStatus status, boolean unverified) {}

    public record MatchResult(WordbankRecipe recipe,
                              List<IngredientStatus> ingredientStatuses, float score) {}
}
