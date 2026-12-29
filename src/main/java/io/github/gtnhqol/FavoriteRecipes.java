package io.github.gtnhqol;

import static codechicken.nei.bookmark.BookmarkItem.BookmarkItemType.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;
import codechicken.nei.recipe.StackInfo;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Match only the displayed result of a saved plan, never all its incidental products. */
final class FavoriteRecipes {
    private FavoriteRecipes() {}

    private static Path folder;
    private static long generation;
    private static JsonObject choices;
    private static final Map<String, Favorites.Entry> byOutput = new HashMap<>();

    static void invalidate() {
        folder = null;
        byOutput.clear();
        changed();
    }

    private static void changed() {
        generation++;
        FavoriteLibrary.invalidateCategories();
        if (Client.plan != null && Settings.Flag.FAVORITE_RECIPES.on) Client.dirty = true;
    }

    // Keep preference data separate from favorites and out of the *.json.gz listing.
    static void index(List<Favorites.Entry> entries) {
        folder = Favorites.folder;
        byOutput.clear();
        choices = new JsonObject();
        Path file = folder.resolve("defaults.gz");
        try {
            if (Files.isRegularFile(file)) choices = Favorites.read(file);
        } catch (IOException | RuntimeException e) {
            Client.LOG.warn("Cannot read QOL favorite preferences", e);
        }
        for (Favorites.Entry entry : entries) {
            entry.preferred = false;
            String key = Plan.key(entry.icon);
            // Entries are newest first. An explicit selection wins over that default.
            if (!byOutput.containsKey(key)
                    || (choices.has(key)
                            && choices.get(key).isJsonPrimitive()
                            && entry.path
                                    .getFileName()
                                    .toString()
                                    .equals(choices.get(key).getAsString())))
                byOutput.put(key, entry);
        }
        for (Favorites.Entry entry : byOutput.values()) entry.preferred = true;
    }

    static void prefer(Favorites.Entry entry) {
        if (!Favorites.folder.equals(folder)) Favorites.list();
        String key = Plan.key(entry.icon);
        choices.addProperty(key, entry.path.getFileName().toString());
        try {
            Favorites.writeFile(folder.resolve("defaults.gz"), choices);
        } catch (IOException ex) {
            invalidate();
            throw new IllegalArgumentException(
                    Lang.t("favorite_recipes.could_not_select_a_favorite_recipe"), ex);
        }
        Favorites.Entry old = byOutput.put(key, entry);
        if (old != null) old.preferred = false;
        entry.preferred = true;
        changed();
    }

    // Saved automatic branches are a cache. Resolve their outputs again against the current
    // global index on load or after a library edit, including nested component templates.
    static void rebind(Plan plan) {
        if (plan.favoriteGeneration == generation) return;
        plan.favoriteGeneration = generation;
        if (!plan.favoriteSteps.isEmpty() || !plan.favoriteRaw.isEmpty()) plan.resetFavorites();
        if (!Settings.Flag.FAVORITE_RECIPES.on || Favorites.folder == null || plan.extra.isEmpty())
            return;
        if (!Favorites.folder.equals(folder)) Favorites.list();
        Set<RecipeId> replace = new HashSet<>();
        for (BookmarkItem item : plan.entries) {
            RecipeId id = item.recipeId;
            if (item.type != RESULT
                    || !plan.extra.contains(id)
                    || plan.targets.containsKey(id)
                    || (plan.toolSteps.contains(id) && !Plan.ore(item.itemStack, "plate"))
                    || SteelTools.tool(item)
                    || StackInfo.isFluidDisplayItem(item.itemStack)) continue;
            Favorites.Entry replacement = byOutput.get(Plan.key(item.itemStack));
            if (replacement != null && Plan.same(item.itemStack, replacement.icon)) replace.add(id);
        }
        for (RecipeId id : replace) plan.remove(id);
        if (!replace.isEmpty()) {
            plan.attempted.clear();
            plan.deferredGrid.clear();
        }
    }

    static boolean expand(Plan plan) {
        if (!Settings.Flag.FAVORITE_RECIPES.on || plan.complete || Favorites.folder == null)
            return false;
        if (!Favorites.folder.equals(folder)) Favorites.list();
        if (byOutput.isEmpty()) return false;
        boolean changed = false;
        for (Plan.Need need : plan.needs) {
            BookmarkItem in = need.item;
            if (need.free() == 0 || in.recipeId == null || in.emptyFactor()) continue;
            String key = Plan.key(in.itemStack);
            Favorites.Entry entry = byOutput.get(key);
            if (entry == null
                    || plan.raw(key)
                    || !Plan.same(in.itemStack, entry.icon)
                    || SteelTools.tool(in)
                    || SteelTools.head(plan, in)
                    || StackInfo.isFluidDisplayItem(in.itemStack)
                    || supplied(plan.entries, in)) continue;
            try {
                changed |= attach(plan, in, Favorites.load(entry));
            } catch (RuntimeException | LinkageError bad) {
                byOutput.remove(key);
                Client.LOG.warn("Skipping incompatible component favorite {}", entry.path, bad);
            }
        }
        return changed;
    }

    static boolean supplied(List<BookmarkItem> entries, BookmarkItem input) {
        for (BookmarkItem item : entries)
            if (item.type == RESULT && !item.emptyFactor() && item.containsItems(input))
                return true;
        return false;
    }

    private static boolean attach(Plan plan, BookmarkItem wanted, Plan saved) {
        rebind(saved);
        RecipeId root = null;
        for (BookmarkItem out : saved.entries)
            if (out.type == RESULT
                    && saved.targets.getOrDefault(out.recipeId, 0L) > 0
                    && !out.emptyFactor()
                    && out.chance == 10000
                    && Plan.same(out.itemStack, wanted.itemStack)
                    && out.containsItems(wanted)) {
                root = out.recipeId;
                break;
            }
        if (root == null) return false;
        // Ask NEI for the exact edges of ONE run of the chosen goal. Never import
        // another goal, the saved batch, loose bookmarks or inventory reservations.
        Plan.Trace trace = new Plan.Trace(saved.entries, saved.collapsed);
        trace.initialItems.clear();
        trace.outputRecipes.clear();
        trace.outputRecipes.put(root, 1L);
        trace.refresh();
        Set<RecipeId> selected = new LinkedHashSet<>();
        Deque<RecipeId> queue = new ArrayDeque<>();
        Set<String> raw = new HashSet<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            RecipeId id = queue.removeFirst();
            if (!selected.add(id)) continue;
            boolean hasInputs = false;
            for (BookmarkItem input : trace.recipeIngredients) {
                if (!id.equals(input.recipeId)) continue;
                hasInputs = true;
                // GT machines such as the rock breaker can have only zero-cost inputs.
                // Retain these slots for the handler without ordering the catalysts.
                if (input.emptyFactor() || supplied(plan.entries, input)) continue;
                String key = Plan.key(input.itemStack);
                if (plan.raw(key) || SteelTools.tool(input)) continue;
                if (saved.raw(key)) {
                    raw.add(key);
                    continue;
                }
                BookmarkItem producer = trace.preferredItems.get(input);
                if (producer != null
                        && producer.chance == 10000
                        && !saved.toolSteps.contains(producer.recipeId))
                    queue.addLast(producer.recipeId);
            }
            if (!hasInputs) return false;
        }
        List<BookmarkItem> pending = new ArrayList<>();
        for (BookmarkItem b : saved.entries) {
            if (!selected.contains(b.recipeId) || b.type == ITEM) continue;
            if (b.type == RESULT && (supplied(plan.entries, b) || plan.raw(Plan.key(b.itemStack))))
                return false;
            // A zero multiplier means a dependency, not an independent production order.
            // Keep NEI's per-operation factor, chance, NBT and ingredient permutations.
            pending.add(b.copyWithMultiplier(0));
        }
        if (pending.size() + plan.entries.size() > 1200 || cyclic(plan.entries, pending, selected))
            return false;
        plan.entries.addAll(pending);
        plan.favoriteSteps.addAll(selected);
        plan.favoriteRaw.addAll(raw);
        plan.revision++;
        return true;
    }

    // Check the combined graph before mutating the plan. Two individually valid
    // favorites can still turn A -> B and B -> A into a loop.
    static boolean cyclic(
            List<BookmarkItem> original, List<BookmarkItem> pending, Set<RecipeId> added) {
        List<BookmarkItem> all = new ArrayList<>(original);
        all.addAll(pending);
        Map<String, Set<RecipeId>> providers = new HashMap<>();
        for (BookmarkItem b : all)
            if (b.type == RESULT && b.recipeId != null && !b.emptyFactor())
                for (String key : b.permutations.keySet())
                    providers.computeIfAbsent(key, k -> new HashSet<>()).add(b.recipeId);
        Map<RecipeId, Set<RecipeId>> edges = new HashMap<>();
        for (BookmarkItem b : all)
            if (b.type == INGREDIENT && b.recipeId != null && !b.emptyFactor())
                for (String key : b.permutations.keySet())
                    if (providers.containsKey(key))
                        edges.computeIfAbsent(b.recipeId, k -> new HashSet<>())
                                .addAll(providers.get(key));
        for (RecipeId start : added) {
            Set<RecipeId> seen = new HashSet<>();
            Deque<RecipeId> todo = new ArrayDeque<>();
            todo.add(start);
            while (!todo.isEmpty()) {
                RecipeId id = todo.pop();
                if (!seen.add(id)) continue;
                for (RecipeId next : edges.getOrDefault(id, Collections.emptySet())) {
                    if (start.equals(next)) return true;
                    todo.push(next);
                }
            }
        }
        return false;
    }
}
