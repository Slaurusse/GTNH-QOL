package io.github.gtnhqol;

import codechicken.nei.BookmarkPanel.BookmarkViewMode;
import codechicken.nei.bookmark.*;
import codechicken.nei.bookmark.BookmarkItem.BookmarkItemType;
import codechicken.nei.recipe.Recipe.RecipeId;
import codechicken.nei.recipe.StackInfo;
import codechicken.nei.util.NBTJson;

import com.google.gson.*;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The recipe book is local to this instance. Never save a world, a chest, or a player's inventory.
 */
final class Favorites {
    static Path folder;

    static final class Entry {
        final Path path;
        final String name;
        final ItemStack icon;
        final long count;
        final int recipes;
        final long created;
        final String id;
        final String searchable;
        boolean preferred;

        Entry(Path path, JsonObject data) {
            this.path = path;
            this.name = data.get("name").getAsString();
            this.icon = stack(data.get("icon"));
            this.count = data.get("count").getAsLong();
            this.recipes = data.getAsJsonArray("ids").size();
            this.created =
                    data.has("created")
                            ? data.get("created").getAsLong()
                            : path.toFile().lastModified();
            this.id = path.getFileName().toString();
            this.searchable = FavoriteLibrary.normalize(name + " " + Plan.label(icon));
        }
    }

    private static JsonElement write(ItemStack stack) {
        NBTTagCompound nbt = StackInfo.itemStackToNBT(stack);
        if (nbt == null)
            throw new IllegalArgumentException(Lang.t("favorites.nei_could_not_save_the_item"));
        return NBTJson.toJsonObject(nbt);
    }

    private static ItemStack stack(JsonElement data) {
        ItemStack s = StackInfo.loadFromNBT((NBTTagCompound) NBTJson.toNbt(data));
        if (s == null || s.getItem() == null)
            throw new IllegalArgumentException(
                    Lang.t("favorites.this_item_is_no_longer_available"));
        return s;
    }

    static JsonObject encode(Plan plan, String name) {
        if (name.trim().isEmpty())
            throw new IllegalArgumentException(Lang.t("favorites.enter_a_plan_name"));
        Plan.Step goal = plan.goal();
        if (goal == null) throw new IllegalArgumentException(Lang.t("favorites.empty_plan"));
        JsonObject doc = new JsonObject();
        doc.addProperty("format", 1);
        doc.addProperty("toolMaterial", Settings.material);
        doc.addProperty("name", name.trim());
        doc.addProperty("batch", plan.batch);
        doc.addProperty("mode", plan.mode.name());
        doc.addProperty("collapsed", plan.groupCollapsed);
        JsonArray raw = new JsonArray();
        for (String key : plan.pinnedRaw) raw.add(new JsonPrimitive(key));
        doc.add("raw", raw);
        JsonArray inherited = new JsonArray();
        for (String key : plan.favoriteRaw) inherited.add(new JsonPrimitive(key));
        doc.add("favoriteRaw", inherited);
        doc.add("icon", write(goal.output.itemStack));
        doc.addProperty("count", goal.want);
        List<RecipeId> known = new ArrayList<>();
        JsonArray ids = new JsonArray(), lines = new JsonArray();
        for (BookmarkItem b : plan.entries) {
            int id = known.indexOf(b.recipeId);
            if (id < 0 && b.recipeId != null) {
                id = known.size();
                known.add(b.recipeId);
                JsonObject r = new JsonObject();
                r.add("recipe", b.recipeId.toJsonObject());
                if (plan.targets.containsKey(b.recipeId))
                    r.addProperty("goal", plan.targets.get(b.recipeId));
                r.addProperty("folded", plan.collapsed.contains(b.recipeId));
                if (plan.toolSteps.contains(b.recipeId)) r.addProperty("autoTool", true);
                if (plan.extra.contains(b.recipeId)) r.addProperty("auto", true);
                if (plan.favoriteSteps.contains(b.recipeId)) r.addProperty("fromFavorite", true);
                ids.add(r);
            }
            JsonObject row = new JsonObject();
            row.addProperty("id", id);
            row.add("item", write(b.itemStack));
            row.addProperty("type", b.type.name());
            row.addProperty("multiplier", b.multiplier);
            row.addProperty("factor", b.factor);
            row.addProperty("chance", b.chance);
            JsonArray choices = new JsonArray();
            for (ItemStack perm : b.permutations.values()) choices.add(write(perm));
            row.add("choices", choices);
            lines.add(row);
        }
        doc.add("ids", ids);
        doc.add("entries", lines);
        return doc;
    }

    static Plan decode(JsonObject doc) {
        return decode(doc, false);
    }

    static Plan decode(JsonObject doc, boolean resume) {
        if (doc.get("format").getAsInt() != 1)
            throw new IllegalArgumentException(Lang.t("favorites.unknown_plan_format"));
        List<RecipeId> ids = new ArrayList<>();
        Set<RecipeId> folded = new HashSet<>();
        Set<RecipeId> autoTools = new LinkedHashSet<>();
        Set<RecipeId> automatic = new LinkedHashSet<>();
        Set<RecipeId> fromFavorites = new LinkedHashSet<>();
        Map<RecipeId, Long> targets = new LinkedHashMap<>();
        for (JsonElement elem : doc.getAsJsonArray("ids")) {
            JsonObject saved = elem.getAsJsonObject();
            RecipeId id = RecipeId.of(saved.getAsJsonObject("recipe"));
            ids.add(id);
            if (saved.has("goal")) targets.put(id, saved.get("goal").getAsLong());
            if (saved.get("folded").getAsBoolean()) folded.add(id);
            if (saved.has("autoTool") && saved.get("autoTool").getAsBoolean()) autoTools.add(id);
            if (saved.has("auto") && saved.get("auto").getAsBoolean()) automatic.add(id);
            if (saved.has("fromFavorite") && saved.get("fromFavorite").getAsBoolean())
                fromFavorites.add(id);
        }
        List<BookmarkItem> rows = new ArrayList<>();
        for (JsonElement elem : doc.getAsJsonArray("entries")) {
            JsonObject row = elem.getAsJsonObject();
            ItemStack item = stack(row.get("item"));
            Map<String, ItemStack> perms = new LinkedHashMap<>();
            for (JsonElement s : row.getAsJsonArray("choices"))
                perms.putAll(BookmarkItem.Builder.generatePermutations(stack(s)));
            int id = row.get("id").getAsInt();
            BookmarkItem b =
                    BookmarkItem.builder(-1, item)
                            .recipeId(id < 0 ? null : ids.get(id))
                            .type(BookmarkItemType.valueOf(row.get("type").getAsString()))
                            .permutations(perms)
                            .factor(row.get("factor").getAsLong())
                            .multiplier(row.get("multiplier").getAsLong())
                            .chance(row.get("chance").getAsLong())
                            .build();
            rows.add(b);
        }
        if (targets.isEmpty())
            throw new IllegalArgumentException(Lang.t("favorites.saved_plan_has_no_goal"));
        Plan p = new Plan(doc.get("name").getAsString(), rows, folded);
        p.targets.clear();
        p.targets.putAll(targets);
        p.batch = View.clamp(doc.get("batch").getAsInt(), 1, 999);
        p.mode = BookmarkViewMode.valueOf(doc.get("mode").getAsString());
        p.groupCollapsed = doc.has("collapsed") && doc.get("collapsed").getAsBoolean();
        if (doc.has("raw"))
            for (JsonElement name : doc.getAsJsonArray("raw")) p.pinnedRaw.add(name.getAsString());
        p.frozen = !resume || !doc.has("frozen") || doc.get("frozen").getAsBoolean();
        p.extra.addAll(automatic);
        p.favoriteSteps.addAll(fromFavorites);
        if (doc.has("favoriteRaw"))
            for (JsonElement name : doc.getAsJsonArray("favoriteRaw"))
                p.favoriteRaw.add(name.getAsString());
        if (!Settings.Flag.FAVORITE_RECIPES.on) p.resetFavorites();
        p.toolSteps.addAll(autoTools);
        p.extra.addAll(autoTools);
        p.repairAuto();
        if (!Settings.Flag.TOOLS.on
                || doc.has("toolMaterial")
                        && !Settings.material.equals(doc.get("toolMaterial").getAsString()))
            p.resetAuto(true);
        return p;
    }

    static JsonObject read(Path file) throws IOException {
        try (Reader in =
                new InputStreamReader(
                        new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8)) {
            return new JsonParser().parse(in).getAsJsonObject();
        }
    }

    static List<Entry> list() {
        List<Entry> entries = new ArrayList<>();
        if (!Files.isDirectory(folder)) {
            FavoriteRecipes.index(entries);
            return entries;
        }
        try (DirectoryStream<Path> paths = Files.newDirectoryStream(folder, "*.json.gz")) {
            for (Path file : paths) {
                try {
                    entries.add(new Entry(file, read(file)));
                } catch (Exception e) {
                    Client.LOG.warn("Cannot read favorite {}", file, e);
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException(Lang.t("favorites.could_not_open_favorites"), e);
        }
        entries.sort(Comparator.comparingLong((Entry e) -> e.created).reversed());
        FavoriteRecipes.index(entries);
        return entries;
    }

    static void writeFile(Path file, JsonObject doc) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "draft-", ".tmp");
        try {
            try (Writer out =
                    new OutputStreamWriter(
                            new GZIPOutputStream(Files.newOutputStream(temp)),
                            StandardCharsets.UTF_8)) {
                out.write(doc.toString());
            }
            try {
                Files.move(
                        temp,
                        file,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static Entry save(Plan plan, String name) {
        JsonObject doc = encode(plan, name);
        // Verify that this pack can actually deserialize the snapshot before publishing it.
        decode(doc);
        try {
            Path file = folder.resolve(UUID.randomUUID() + ".json.gz");
            writeFile(file, doc);
            FavoriteRecipes.invalidate();
            return new Entry(file, doc);
        } catch (IOException e) {
            throw new IllegalArgumentException(Lang.t("favorites.could_not_save_favorites"), e);
        }
    }

    static void rename(Entry entry, String name) {
        if (name.trim().isEmpty())
            throw new IllegalArgumentException(Lang.t("favorites.enter_a_plan_name"));
        try {
            JsonObject doc = read(entry.path);
            doc.addProperty("name", name.trim());
            doc.addProperty("created", entry.created);
            writeFile(entry.path, doc);
            FavoriteRecipes.invalidate();
        } catch (IOException ex) {
            throw new IllegalArgumentException(Lang.t("favorites.could_not_rename_the_plan"), ex);
        }
    }

    static void update(Entry entry, Plan plan) {
        if (plan.goal() == null || !Plan.same(entry.icon, plan.goal().output.itemStack))
            throw new IllegalArgumentException(Lang.t("favorites.the_output_changed_save_it_as"));
        try {
            JsonObject old = read(entry.path);
            JsonObject doc = encode(plan, old.get("name").getAsString());
            doc.addProperty("created", entry.created);
            decode(doc);
            writeFile(entry.path.resolveSibling(entry.id + ".previous"), old);
            writeFile(entry.path, doc);
            FavoriteRecipes.invalidate();
        } catch (IOException ex) {
            throw new IllegalArgumentException(Lang.t("favorites.could_not_update_the_recipe"), ex);
        }
    }

    static void archive(Entry e) {
        try {
            Files.move(e.path, e.path.resolveSibling(e.path.getFileName() + ".bak"));
            FavoriteRecipes.invalidate();
        } catch (IOException ex) {
            throw new IllegalArgumentException(Lang.t("favorites.could_not_archive_the_plan"), ex);
        }
    }

    static Plan load(Entry item) {
        try {
            return decode(read(item.path));
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException(
                    Lang.t("favorites.could_not_load_the_plan_check"), e);
        }
    }

    // Restore only on an explicit NEI click. Never replace, move or delete an existing group.
    static int restore(BookmarkGrid grid, Plan p) {
        if (grid == null)
            throw new IllegalArgumentException(Lang.t("favorites.open_the_nei_bookmarks_panel"));
        List<BookmarkItem> desired = new ArrayList<>();
        for (BookmarkItem entry : p.entries) {
            BookmarkItem b = entry.copy();
            if (p.targets.containsKey(b.recipeId)) {
                long base = p.targets.get(b.recipeId);
                long implicit =
                        b.type == BookmarkItemType.RESULT ? Math.max(0, b.multiplier - base) : 0;
                b.multiplier =
                        Math.addExact(Math.multiplyExact(base, p.batch), Math.min(1, implicit));
            }
            desired.add(b);
        }
        Map<Integer, List<BookmarkItem>> groups = new LinkedHashMap<>();
        for (int i = 0; i < grid.size(); i++) {
            BookmarkItem b = grid.getBookmarkItem(i);
            if (b != null && b.groupId > 0)
                groups.computeIfAbsent(b.groupId, k -> new ArrayList<>()).add(b);
        }
        for (Map.Entry<Integer, List<BookmarkItem>> g : groups.entrySet()) {
            int group = g.getKey();
            if (!grid.isCraftingMode(group) || g.getValue().size() != desired.size()) continue;
            List<BookmarkItem> left = new ArrayList<>(g.getValue());
            for (BookmarkItem b : desired) {
                b.groupId = group;
                for (int i = 0; i < left.size(); i++) {
                    BookmarkItem a = left.get(i);
                    if (a.equals(b)
                            && a.multiplier == b.multiplier
                            && a.factor == b.factor
                            && a.chance == b.chance) {
                        left.remove(i);
                        break;
                    }
                }
            }
            BookmarkGroup gdata = grid.getGroup(group);
            if (left.isEmpty()
                    && gdata.viewMode == p.mode
                    && gdata.collapsed == p.groupCollapsed
                    && gdata.collapsedRecipes.equals(p.collapsed)) return group;
        }
        BookmarkGroup copy = new BookmarkGroup(p.mode, true);
        copy.collapsed = p.groupCollapsed;
        copy.collapsedRecipes.addAll(p.collapsed);
        int group = grid.addGroup(copy);
        for (BookmarkItem b : desired) {
            b.groupId = group;
            grid.addItem(b, false);
        }
        grid.onItemsChanged();
        return group;
    }

    private Favorites() {}
}
