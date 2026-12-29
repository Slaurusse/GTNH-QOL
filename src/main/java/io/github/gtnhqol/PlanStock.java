package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;

import net.minecraft.item.ItemStack;

import java.util.*;

/** Project stock is used only for planning. NEI receives the live open container. */
final class PlanStock {
    static List<BookmarkItem> combined(
            List<BookmarkItem> carried, List<Storage.Box> loot, MachineLoads machines) {
        List<ItemStack> extra = new ArrayList<>();
        machines.addTo(extra);
        for (Storage.Box box : loot)
            for (BookmarkItem item : box.contents) {
                if (!SteelTools.usable(item.itemStack)) continue;
                ItemStack stack = item.itemStack.copy();
                stack.stackSize = (int) Math.min(Integer.MAX_VALUE, item.getStackSize());
                extra.add(stack);
            }
        if (extra.isEmpty()) return carried;
        // NEI keys initial stacks by group and identity. Coalesce before adding to group -50.
        Map<String, ItemStack> counts = new LinkedHashMap<>();
        for (BookmarkItem item : carried) {
            ItemStack stack = item.itemStack.copy();
            stack.stackSize = (int) Math.min(Integer.MAX_VALUE, item.getStackSize());
            add(counts, stack);
        }
        for (ItemStack stack : extra) add(counts, stack);
        List<BookmarkItem> result = new ArrayList<>(counts.size());
        for (ItemStack item : counts.values()) result.add(BookmarkItem.of(-50, item));
        return result;
    }

    private static void add(Map<String, ItemStack> counts, ItemStack item) {
        ItemStack before = counts.putIfAbsent(Plan.key(item), item);
        if (before != null)
            before.stackSize =
                    (int) Math.min(Integer.MAX_VALUE, (long) before.stackSize + item.stackSize);
    }

    // A remote tool/material is owned, but still needs to reach the *current* recipe.
    // Follow folded bench dependencies without requesting stock for a later branch.
    static void pickup(Plan plan, List<BookmarkItem> carried, List<Storage.Box> loot) {
        plan.lootPlaces.clear();
        plan.lootPickup = null;
        if (loot.isEmpty() || plan.complete) return;
        Plan.Step step = plan.current() == null ? plan.goal() : plan.current();
        if (step == null || step.material != null || step.pickup > 0 || step.runs <= 0) return;
        Set<RecipeId> chain = new HashSet<>();
        chain.add(step.id);
        for (int i = plan.steps.size() - 1; i >= 0; i--) {
            Plan.Step s = plan.steps.get(i);
            if (!chain.contains(s.id) || s.runs == 0) continue;
            for (BookmarkItem source : s.producers.values())
                if (Recipes.grid(source.recipeId)) chain.add(source.recipeId);
        }
        for (Plan.Step s : plan.steps) {
            if (!chain.contains(s.id) || s.runs <= 0 || s.pickup > 0) continue;
            for (BookmarkItem input : s.inputs) {
                if (input.emptyFactor() && !SteelTools.tool(input)) continue;
                HudInputs.Part part = new HudInputs.Part(s, input);
                long missing = part.total;
                for (BookmarkItem live : carried)
                    if (live.containsItems(input)) missing -= live.getStackSize();
                if (missing <= 0) continue;
                Plan.Need pick = new Plan.Need(input);
                for (Storage.Box box : loot) {
                    if (missing <= 0) break;
                    Storage.Box shown = null;
                    for (BookmarkItem item : box.contents) {
                        if (missing <= 0 || !item.containsItems(input)) continue;
                        long count = Math.min(missing, item.getStackSize());
                        if (count <= 0) continue;
                        if (shown == null) {
                            shown = box.location();
                            shown.contents.addAll(box.contents);
                            plan.lootPlaces.add(shown);
                        }
                        shown.add(item.itemStack, count);
                        pick.located += count;
                        missing -= count;
                    }
                }
                if (pick.located > 0) {
                    pick.missing = pick.located;
                    plan.lootPickup = Plan.Step.component(pick);
                    return;
                }
            }
        }
    }
}
