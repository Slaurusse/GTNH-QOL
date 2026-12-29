package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;

import java.util.*;

/** One actionable tool warning for the current operation, even when tool rows are hidden. */
final class ToolNotice {
    final String name;
    final Plan.Step recipe;
    private final Plan.Need raw;
    final String cost;

    private ToolNotice(BookmarkItem input, Plan.Step recipe, Plan.Need raw, String cost) {
        this.name = SteelTools.role(input);
        this.recipe = recipe;
        this.raw = raw;
        this.cost = cost;
    }

    boolean pickup() {
        return recipe != null ? recipe.pickup > 0 : raw != null && raw.located > 0;
    }

    String title() {
        if (pickup()) return (Lang.t("tool_notice.take_from_storage") + " ") + name;
        if (recipe != null && cost == null)
            return (Lang.t("craft_hint.craft_missing") + " ") + name;
        return (Lang.t("craft_hint.missing") + " ") + name;
    }

    String summary() {
        return cost != null && !pickup()
                ? name + (" " + Lang.t("tool_notice.need") + " ") + cost
                : title();
    }

    static ToolNotice find(Plan plan, Map<RecipeId, Plan.Step> jobs, Plan.Trace trace) {
        if (plan.complete) return null;
        Plan.Step current = plan.current();
        Set<RecipeId> visited = new HashSet<>();
        if (current != null) return visit(current, jobs, trace, visited);
        // A pure workbench chain can have no visible tasks at all.
        if (Settings.Flag.SMART.on)
            for (RecipeId id : plan.targets.keySet()) {
                Plan.Step goal = jobs.get(id);
                if (!Recipes.grid(id)) continue;
                ToolNotice notice = visit(goal, jobs, trace, visited);
                if (notice != null) return notice;
            }
        return null;
    }

    private static ToolNotice visit(
            Plan.Step step,
            Map<RecipeId, Plan.Step> jobs,
            Plan.Trace trace,
            Set<RecipeId> visited) {
        if (step == null || step.runs <= 0 || step.pickup > 0 || !visited.add(step.id)) return null;
        for (BookmarkItem input : step.inputs) {
            if (input.emptyFactor()) continue;
            BookmarkItem source = step.producers.get(input);
            Plan.Step child = source == null ? null : jobs.get(source.recipeId);
            long[] usage = trace.usage.get(input);
            // Trace records only this edge's demand. A shared file needed solely
            // by another branch must not block a craft that already has its tools.
            if (usage == null || (usage[1] <= 0 && usage[2] <= 0)) continue;
            if (child != null && Recipes.grid(child.id)) {
                ToolNotice nested = visit(child, jobs, trace, visited);
                if (nested != null) return nested;
            }
            if (SteelTools.stats(input.itemStack) == null
                    && !SteelTools.tool(input)
                    && (child == null || SteelTools.stats(child.output.itemStack) == null))
                continue;
            if (child == null) {
                for (Plan.Need need : step.shortages.keySet())
                    if (need.item.containsItems(input))
                        return new ToolNotice(input, null, need, null);
                continue;
            }
            if (child.pickup > 0) return new ToolNotice(input, child, null, null);
            if (child.runs > 0)
                return new ToolNotice(
                        input, child, null, firstCost(child, jobs, trace, new HashSet<>()));
        }
        return null;
    }

    private static String firstCost(
            Plan.Step step, Map<RecipeId, Plan.Step> jobs, Plan.Trace trace, Set<RecipeId> seen) {
        if (!seen.add(step.id)) return null;
        for (Map.Entry<Plan.Need, Long> row : step.shortages.entrySet()) {
            if (row.getValue() > 0)
                return row.getValue() + " × " + Plan.label(row.getKey().item.itemStack);
        }
        for (BookmarkItem in : step.inputs) {
            BookmarkItem producer = step.producers.get(in);
            long[] usage = trace.usage.get(in);
            if (producer == null || usage == null || (usage[1] <= 0 && usage[2] <= 0)) continue;
            Plan.Step child = jobs.get(producer.recipeId);
            if (child == null) continue;
            if (child.pickup > 0 || !Recipes.grid(child.id))
                return child.remaining() + " × " + Plan.label(child.output.itemStack);
            String missing = firstCost(child, jobs, trace, seen);
            if (missing != null) return missing;
        }
        return null;
    }
}
