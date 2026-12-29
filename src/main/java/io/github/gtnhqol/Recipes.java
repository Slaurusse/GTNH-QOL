package io.github.gtnhqol;

import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.*;
import codechicken.nei.bookmark.*;
import codechicken.nei.recipe.*;
import codechicken.nei.recipe.Recipe.RecipeId;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import org.lwjgl.input.Mouse;

import java.util.*;

final class Recipes {
    private Recipes() {}

    static Plan read(GuiContainer gui) {
        BookmarkPanel panel = ItemPanels.bookmarkPanel;
        if (panel != null
                && panel.isVisible()
                && panel.getGrid() != null
                && !panel.inEditingState()) {
            int group = panel.getHoveredGroupId(true);
            if (group < 0) {
                int x = Mouse.getX() * gui.width / gui.mc.displayWidth;
                int y = gui.height - 1 - Mouse.getY() * gui.height / gui.mc.displayHeight;
                BookmarksGridSlot slot = panel.getSlotMouseOver(x, y);
                if (slot != null && slot.getGroupId() > 0) group = slot.getGroupId();
                if (slot != null && slot.getGroupId() == 0 && slot.getRecipeId() != null) {
                    List<BookmarkItem> rows = new ArrayList<>();
                    for (BookmarkItem item :
                            new TreeMap<>(panel.getGrid().createChainItems(0)).values())
                        if (slot.getRecipeId().equals(item.recipeId)) rows.add(item);
                    return new Plan(Lang.t("recipes.nei_recipe"), rows, Collections.emptySet());
                }
            }
            if (group >= 0) {
                return fromGrid(panel.getGrid(), group);
            }
        }
        if (gui instanceof GuiRecipe) {
            GuiRecipe<?> g = (GuiRecipe<?>) gui;
            Recipe r = g.getFocusedRecipe();
            if (r == null && g.getRecipeIndices().size() == 1)
                r = Recipe.of(g.getHandler(), g.getRecipeIndices().get(0));
            if (r != null && r.getResult() != null) return single(r, Lang.t("recipes.nei_recipe"));
        } else {
            for (Object o : gui.inventorySlots.inventorySlots) {
                if (!(o instanceof SlotCrafting) || !((Slot) o).getHasStack()) continue;
                ItemStack output = ((Slot) o).getStack();
                List<ItemStack> grid = new ArrayList<>();
                for (Object v : gui.inventorySlots.inventorySlots) {
                    Slot slot = (Slot) v;
                    if (slot.inventory instanceof InventoryCrafting && slot.getHasStack())
                        grid.add(slot.getStack());
                }
                if (grid.isEmpty()) continue;
                for (Option op : find(output, 1, Client.stock, false)) {
                    if (matches(op.recipe, grid))
                        return single(op.recipe, Lang.t("plan.crafting_table"));
                }
            }
        }
        throw new IllegalArgumentException(Lang.t("recipes.hover_over_an_nei_group_bracket"));
    }

    static Plan fromGrid(BookmarkGrid grid, int group) {
        BookmarkGroup data = grid.getGroup(group);
        if (data == null) throw new IllegalArgumentException(Lang.t("recipes.nei_group_not_found"));
        List<BookmarkItem> rows =
                new ArrayList<>(new TreeMap<>(grid.createChainItems(group)).values());
        Plan p = new Plan((Lang.t("panel.nei_group") + " ") + group, rows, data.collapsedRecipes);
        p.mode = data.viewMode;
        p.groupCollapsed = data.collapsed;
        return p;
    }

    static Plan single(Recipe recipe, String src) {
        return new Plan(src, Plan.make(recipe, 1), Collections.emptySet());
    }

    static boolean matches(Recipe r, List<ItemStack> grid) {
        if (!table(r) || r.getIngredients().size() != grid.size()) return false;
        List<ItemStack> left = new ArrayList<>(grid);
        for (Recipe.RecipeIngredient i : r.getIngredients()) {
            int idx = 0;
            while (idx < left.size() && !i.contains(left.get(idx))) idx++;
            if (idx == left.size()) return false;
            left.remove(idx);
        }
        return true;
    }

    static boolean table(Recipe r) {
        String type = r.getHandlerName().toLowerCase(Locale.ROOT);
        return type.contains("shaped")
                || type.contains("shapeless")
                || type.contains("craftingtable");
    }

    // Only the two NEI workbench handlers. A machine or mod-specific "shaped" recipe
    // may require a completely different container.
    static boolean grid(RecipeId id) {
        String key = id == null ? null : id.getHandlerName();
        return "codechicken.nei.recipe.ShapedRecipeHandler".equals(key)
                || "codechicken.nei.recipe.ShapelessRecipeHandler".equals(key)
                || "Верстак".equals(key)
                || "Crafting table".equals(key);
    }

    static final class Option {
        final Recipe recipe;
        final List<BookmarkItem> parts;
        final long runs;
        final int score;
        final int missing;
        private List<BookmarkItem> filtered;

        private final Map<BookmarkItem, Long> totals = new IdentityHashMap<>();

        long displayAmount(BookmarkItem item) {
            return totals.computeIfAbsent(
                    item,
                    in ->
                            HudInputs.reused(in, in.itemStack)
                                    ? 1L
                                    : in.getStackSize(in.getAmount(runs)));
        }

        List<BookmarkItem> displayInputs() {
            if (!HIDE_TOOLS.on) return parts.subList(1, parts.size());
            if (filtered == null) {
                filtered = new ArrayList<>(parts.subList(1, parts.size()));
                filtered.removeIf(SteelTools::hidden);
            }
            return filtered;
        }

        Option(Recipe r, long target, List<BookmarkItem> stock) {
            recipe = r;
            parts = Plan.make(r, 1);
            runs = Math.max(1, parts.get(0).getMultiplierFromAmount(target));
            int score = 0, need = 0;
            for (int j = 1; j < parts.size(); j++) {
                BookmarkItem input = parts.get(j);
                if (input.emptyFactor()) continue;
                long want = input.getStackSize(input.getAmount(runs)), have = 0;
                for (BookmarkItem b : stock) if (b.containsItems(input)) have += b.getStackSize();
                if (input.itemStack.getItem().hasContainerItem(input.itemStack)) want = 1;
                if (have >= want) score += 12;
                else {
                    score -= 16;
                    need++;
                }
            }
            String name = r.getHandlerName().toLowerCase(Locale.ROOT);
            if (name.contains("wiremill") || name.contains("bender") || name.contains("lathe"))
                score += 6;
            if (table(r)) score += 2;
            if (name.contains("recycl")
                    || name.contains("unpack")
                    || name.contains("disassembl")
                    || name.contains("centrifuge")) score -= 50;
            this.score = score;
            missing = need;
        }
    }

    static List<Option> find(
            ItemStack stack, long amount, List<BookmarkItem> stock, boolean onlyTable) {
        return find(stack, amount, stock, onlyTable, false);
    }

    private static List<Option> find(
            ItemStack stack,
            long amount,
            List<BookmarkItem> stock,
            boolean onlyTable,
            boolean steelOnly) {
        List<Option> all = new ArrayList<>();
        Set<RecipeId> known = new HashSet<>();
        for (ICraftingHandler h :
                GuiCraftingRecipe.getCraftingHandlers(
                        "item", StackInfo.normalizeRecipeQueryStack(stack.copy()))) {
            // A GT metatool may have hundreds of recipes with the same metadata.
            // Apply the material filter before the ordinary recipe limit.
            int limit = steelOnly ? h.numRecipes() : Math.min(64, h.numRecipes());
            for (int i = 0; i < limit && all.size() < 48; i++) {
                try {
                    if (steelOnly) {
                        PositionedStack result = h.getResultStack(i);
                        if (result == null || !SteelTools.steel(result.item)) continue;
                    }
                    Recipe recipe = Recipe.of(h, i);
                    if (onlyTable && !table(recipe)) continue;
                    if (recipe.getResults().size() != 1 || recipe.getIngredients().isEmpty())
                        continue;
                    ItemStack output = recipe.getResult();
                    if (output == null
                            || (steelOnly && !SteelTools.steel(output))
                            || !NEIClientUtils.areStacksSameTypeCraftingWithNBT(output, stack))
                        continue;
                    if (!known.add(recipe.getRecipeId())) continue;
                    Option option = new Option(recipe, amount, stock);
                    if (option.parts.get(0).emptyFactor() || option.parts.get(0).chance != 10000)
                        continue;
                    all.add(option);
                } catch (RuntimeException ignored) {
                    /* broken optional handler; keep the other alternatives */
                }
            }
        }
        all.sort(Comparator.comparingInt((Option op) -> op.score).reversed());
        return all;
    }

    static boolean part(ItemStack s) {
        for (int id : OreDictionary.getOreIDs(s)) {
            String name = OreDictionary.getOreName(id);
            if (name.matches(
                    "(plate|foil|screw|bolt|stick|wireGt|wireFine|cableGt|ring|rotor|gearGt|spring|toolHead|plankWood|circuit|pipe).*"))
                return true;
        }
        return false;
    }

    // Automatic material supply must not dismantle finished parts or invent a
    // source of molten metal. Explicit NEI routes and templates remain available.
    static boolean reverseMaterial(List<BookmarkItem> row) {
        boolean ingot = false, plate = false;
        for (BookmarkItem b : row)
            if (b.type == BookmarkItem.BookmarkItemType.RESULT) {
                ingot |= Plan.ore(b.itemStack, "ingot");
                plate |= Plan.ore(b.itemStack, "plate");
            }
        if (!ingot && !plate) return false;
        for (BookmarkItem b : row) {
            if (b.type != BookmarkItem.BookmarkItemType.INGREDIENT || b.emptyFactor()) continue;
            if (ingot && part(b.itemStack)) return true;
            if (plate
                    && (StackInfo.isFluidDisplayItem(b.itemStack)
                            || "gt.recipe.fluidsolidifier".equals(b.recipeId.getHandlerName())))
                return true;
        }
        return false;
    }

    // Tools come first, even if the group has many ordinary missing ingredients.
    static boolean expand(Plan plan, List<BookmarkItem> stock) {
        plan.checking = false;
        if (plan.entries.size() > 1100 || (!TOOLS.on && !AUTO.on)) return false;
        for (int pass = 0; pass < 2; pass++) {
            boolean toolPass = pass == 0;
            if (toolPass ? !TOOLS.on : (!AUTO.on || plan.frozen)) continue;
            for (Plan.Need need : plan.needs) {
                if (need.free() == 0) continue;
                BookmarkItem b = need.item;
                if (b.recipeId == null) continue; // a pickup reservation, not an ingredient
                boolean tool = SteelTools.tool(b);
                boolean head = !tool && SteelTools.head(plan, b);
                if (toolPass != (tool || head)) continue;
                String key = Plan.key(b.itemStack);
                if (plan.raw(key) || (!tool && FavoriteRecipes.supplied(plan.entries, b))) continue;
                // free() is already an item count. getAmount(free()) would apply
                // the parent's ingredient factor a second time.
                long amount = need.free() * b.fluidCellAmount;
                if (plan.attempted.contains(key)) {
                    // A previous lookup may have run before the last chest pickup. Retry
                    // the cached workbench candidates against live stock without querying NEI.
                    if (SMART.on && !toolPass && plan.deferredGrid.containsKey(key)) {
                        for (Recipe r : plan.deferredGrid.get(key)) {
                            Option cached = new Option(r, amount, stock);
                            if (cached.missing != 0
                                    || reverseMaterial(cached.parts)
                                    || plan.entries.stream()
                                            .anyMatch(a -> r.getRecipeId().equals(a.recipeId))
                                    || plan.wouldLoop(r)) continue;
                            plan.choose(null, r, true);
                            plan.deferredGrid.remove(key);
                            return true;
                        }
                    }
                    continue;
                }
                if (plan.autoLookups >= 32) continue;
                if (!tool
                        && (b.itemStack.getItem().hasContainerItem(b.itemStack)
                                || StackInfo.isFluidDisplayItem(b.itemStack))) continue;
                plan.attempted.add(key);
                plan.checking = true;
                plan.autoLookups++;
                ItemStack query = tool ? SteelTools.query(b) : b.itemStack;
                boolean part = toolPass || part(query);
                if (query != null) {
                    List<Option> options = find(query, amount, stock, toolPass, tool);
                    if (SMART.on && !toolPass)
                        options.sort(
                                Comparator.comparingInt(
                                        o ->
                                                o.missing == 0 && grid(o.recipe.getRecipeId())
                                                        ? 0
                                                        : 1));
                    for (Option o : options) {
                        if (!toolPass && o.score < -80) continue;
                        if (!o.parts.get(0).containsItems(b)) continue;
                        if (reverseMaterial(o.parts)) continue;
                        if (plan.entries.stream()
                                .anyMatch(a -> o.recipe.getRecipeId().equals(a.recipeId))) continue;
                        if (!part && o.missing > 0) {
                            if (SMART.on && grid(o.recipe.getRecipeId()))
                                plan.deferredGrid
                                        .computeIfAbsent(key, k -> new ArrayList<>())
                                        .add(o.recipe);
                            continue;
                        }
                        if (plan.wouldLoop(o.recipe)) continue;
                        plan.choose(null, o.recipe, true);
                        plan.deferredGrid.remove(key);
                        if (toolPass || plan.toolSteps.contains(b.recipeId))
                            plan.toolSteps.add(o.recipe.getRecipeId());
                        return true;
                    }
                }
                if (tool) {
                    plan.unavailableTools.add(key);
                    need.noSteel = true;
                }
                return false;
            }
        }
        return false;
    }
}
