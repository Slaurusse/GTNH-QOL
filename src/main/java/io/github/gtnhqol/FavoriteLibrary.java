package io.github.gtnhqol;

import com.google.gson.*;

import io.github.gtnhqol.Favorites.Entry;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Display order and categories are independent of the global NEI recipe index. */
final class FavoriteLibrary {
    static final String ALL = "Все", NONE = "Без категории";
    private static Path catalogFolder;
    private static final Map<String, String> byItem = new HashMap<>();
    private static final Map<String, Integer> ranks = new HashMap<>();

    static void invalidateCategories() {
        catalogFolder = null;
    }

    private void publish() {
        catalogFolder = Favorites.folder;
        byItem.clear();
        ranks.clear();
        for (String category : categories) ranks.put(category, ranks.size());
        for (Entry entry : entries) {
            String category = group(entry);
            if (NONE.equals(category)) continue;
            String key = Plan.key(entry.icon);
            if (entry.preferred) byItem.put(key, category);
            else byItem.putIfAbsent(key, category);
        }
    }

    static String category(net.minecraft.item.ItemStack stack) {
        if (Favorites.folder == null) return NONE;
        if (!Favorites.folder.equals(catalogFolder)) new FavoriteLibrary();
        return byItem.isEmpty() ? NONE : byItem.getOrDefault(Plan.key(stack), NONE);
    }

    static int rank(String name) {
        return ranks.getOrDefault(name, Integer.MAX_VALUE);
    }

    final List<String> categories = new ArrayList<>();
    final List<Entry> entries;
    private final Map<String, String> groups = new HashMap<>();
    private final Path file = Favorites.folder.resolve("library.gz");
    private boolean readOnly;

    FavoriteLibrary() {
        // Index the complete, newest-first set before creating the UI's own ordering.
        entries = new ArrayList<>(Favorites.list());
        if (!Files.isRegularFile(file)) {
            publish();
            return;
        }
        try {
            JsonObject data = Favorites.read(file);
            if (data.get("format").getAsInt() != 1) throw new IOException("Unknown library format");
            Set<String> names = new HashSet<>();
            Set<String> unique = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (JsonElement label : data.getAsJsonArray("categories")) {
                String name = validate(label.getAsString());
                if (!unique.add(name)) throw new IOException("Duplicate category");
                categories.add(name);
                names.add(name);
            }
            Map<String, Integer> rank = new HashMap<>();
            for (JsonElement row : data.getAsJsonArray("entries")) {
                JsonObject item = row.getAsJsonObject();
                String id = item.get("id").getAsString();
                rank.put(id, rank.size());
                if (item.has("category")) {
                    String category = item.get("category").getAsString();
                    if (names.contains(category)) groups.put(id, category);
                }
            }
            entries.sort(Comparator.comparingInt(e -> rank.getOrDefault(e.id, -1)));
        } catch (IOException | RuntimeException ex) {
            categories.clear();
            groups.clear();
            readOnly = true;
            Client.LOG.warn("Cannot read QOL categories, preserving the original file", ex);
            Client.message(Lang.t("favorite_library.could_not_read_library_gz_categories"));
        }
        publish();
    }

    static String normalize(String s) {
        return s.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    String group(Entry e) {
        return groups.getOrDefault(e.id, NONE);
    }

    List<Entry> filter(String category, String query) {
        List<Entry> result = new ArrayList<>();
        String[] parts = normalize(query).split("\\s+");
        outer:
        for (Entry entry : entries) {
            if (!ALL.equals(category) && !group(entry).equals(category)) continue;
            for (String part : parts) if (!entry.searchable.contains(part)) continue outer;
            result.add(entry);
        }
        return result;
    }

    private String validate(String name) {
        name = name.trim();
        if (name.isEmpty() || name.length() > 32)
            throw new IllegalArgumentException(Lang.t("favorite_library.enter_1_to_32_characters"));
        if (ALL.equalsIgnoreCase(name)
                || "Все категории".equalsIgnoreCase(name)
                || "All categories".equalsIgnoreCase(name)
                || "Uncategorized".equalsIgnoreCase(name)
                || NONE.equalsIgnoreCase(name))
            throw new IllegalArgumentException(Lang.t("favorite_library.this_name_is_taken"));
        return name;
    }

    private int index(String name) {
        int i = categories.indexOf(name);
        if (i < 0)
            throw new IllegalArgumentException(Lang.t("favorite_library.select_a_custom_category"));
        return i;
    }

    String name(String previous, String requested) {
        String name = validate(requested);
        for (String category : categories)
            if (!category.equals(previous) && category.equalsIgnoreCase(name))
                throw new IllegalArgumentException(
                        Lang.t("favorite_library.this_category_already_exists"));
        if (previous == null) categories.add(name);
        else {
            categories.set(index(previous), name);
            groups.replaceAll((id, c) -> c.equals(previous) ? name : c);
        }
        save();
        return name;
    }

    void remove(String name) {
        categories.remove(index(name));
        groups.values().removeIf(name::equals);
        save();
    }

    void assign(Entry e, String category) {
        if (ALL.equals(category)) return;
        if (NONE.equals(category)) groups.remove(e.id);
        else {
            index(category);
            groups.put(e.id, category);
        }
        if (!entries.contains(e)) entries.add(0, e);
        save();
    }

    void move(Entry source, Entry target, boolean after) {
        if (source == target || !entries.contains(target) || !entries.remove(source)) return;
        entries.add(entries.indexOf(target) + (after ? 1 : 0), source);
        save();
    }

    private void save() {
        JsonObject doc = new JsonObject();
        doc.addProperty("format", 1);
        JsonArray tabs = new JsonArray(), rows = new JsonArray();
        for (String category : categories) tabs.add(new JsonPrimitive(category));
        for (Entry e : entries) {
            JsonObject row = new JsonObject();
            row.addProperty("id", e.id);
            if (groups.containsKey(e.id)) row.addProperty("category", groups.get(e.id));
            rows.add(row);
        }
        doc.add("categories", tabs);
        doc.add("entries", rows);
        try {
            if (readOnly) throw new IOException("Library is read only");
            Favorites.writeFile(file, doc);
            publish();
            if (Client.plan != null) Client.dirty = true;
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    Lang.t("favorite_library.could_not_save_categories_and_order"), e);
        }
    }
}
