package io.github.gtnhqol;

import net.minecraftforge.common.config.Configuration;

import java.io.File;

final class Settings {
    private static Configuration config;
    static final String STEEL = "Steel", STAINLESS = "StainlessSteel";
    private static final java.util.List<String> TOOL_METALS =
            java.util.Arrays.asList(STEEL, STAINLESS, "Manasteel", "VanadiumSteel", "Iron");
    private static final String[] METAL_NAMES = {
        "settings.steel",
        "settings.stainless_steel",
        "settings.manasteel",
        "settings.vanadium_steel",
        "settings.iron"
    };
    static String material = STEEL;

    enum Flag {
        ENABLED("settings.enable_gtnh_qol", false),
        VISIBLE("settings.show_hints", true),
        HUD("settings.stack_steps_bottom_to_top", true),
        LOAD_COUNTS("settings.show_insert_column", true),
        LEFT("settings.show_tasks_on_the_left", false),
        TRACK("settings.remember_storage", true),
        SEARCH("settings.search_storage", true),
        AUTOSEARCH("settings.auto_search_with_findit", true),
        STEP_SEARCH("settings.search_scope", false),
        STEP_CHESTS("settings.storage_highlights", false),
        MOST_STOCK("settings.storage_priority", false),
        ROUTE("settings.route_to_item", true),
        BENCH_ROUTE("settings.route_to_crafting_table", true),
        MACHINE_ROUTE("settings.route_to_machine", true),
        HIGH_TIER("settings.machine_priority", true),
        STEAM_ROUTE("settings.include_steam_machines", true),
        OUTLINE("settings.storage_outlines", true),
        CARDS("settings.cards_above_blocks", true),
        ARROWS("settings.card_connector_lines", true),
        SLOT_FRAMES("settings.slot_outlines_in_storage", true),
        TOOLS("settings.craft_missing_tools", true),
        HIDE_TOOLS("settings.hide_tools", false),
        AUTO("settings.find_missing_recipes", true),
        SMART("settings.smart_component_list", true),
        FAVORITE_RECIPES("settings.reuse_favorite_recipes", true),
        CRAFT_HINT("settings.auto_crafting_hint", true),
        BRIDGE("settings.search_mode", true);
        final String label;
        boolean on;

        Flag(String label, boolean value) {
            this.label = label;
            this.on = value;
        }

        String display() {
            if (this == BRIDGE)
                return on ? Lang.t("recipe_board.auto") : Lang.t("base_link.compatibility");
            if (this == HIGH_TIER)
                return on ? Lang.t("settings.highest_tier") : Lang.t("settings.nearest");
            if (this == MOST_STOCK)
                return on ? Lang.t("settings.most_stock") : Lang.t("settings.any");
            if (this == STEP_SEARCH || this == STEP_CHESTS)
                return on
                        ? Lang.t("recipe_board.current_step_label")
                        : Lang.t("settings.whole_plan");
            if (!on) return Lang.t("options.off");
            if (this == TOOLS)
                return Lang.t(METAL_NAMES[Math.max(0, TOOL_METALS.indexOf(material))]);
            return Lang.t("options.on");
        }

        void toggle() {
            if (this == TOOLS) {
                int next = on ? TOOL_METALS.indexOf(material) + 1 : 0;
                on = next < TOOL_METALS.size();
                if (on) material = TOOL_METALS.get(next);
                config.get("client", "toolMaterial", STEEL).set(material);
            } else on = !on;
            config.get("client", name(), on).set(on);
            config.save();
            Client.changed(this);
        }
    }

    static final int DEFAULT_STEPS = 5, MAX_STEPS = 15;
    static int limit = DEFAULT_STEPS;
    // Keep reports within bridge 0.3.5's 400-tick team confirmation window.
    private static final int[] INTERVALS = {0, 3, 5, 10, 15};
    private static int interval;

    static int pollSeconds(boolean busy) {
        return interval == 0 ? (busy ? 5 : 10) : interval;
    }

    static String intervalLabel() {
        return interval == 0
                ? Lang.t("settings.auto_5_10_s")
                : interval + (" " + Lang.t("settings.s"));
    }

    static void cycleInterval() {
        for (int i = 0; i < INTERVALS.length; i++) {
            if (interval != INTERVALS[i]) continue;
            interval = INTERVALS[(i + 1) % INTERVALS.length];
            break;
        }
        config.get("client", "baseRefreshSeconds", 0).set(interval);
        config.save();
        if (BaseLink.INSTANCE.full) BaseLink.INSTANCE.refresh();
    }

    static final java.util.Set<String> exclusions = new java.util.LinkedHashSet<>();
    static final java.util.Set<String> machineExclusions = new java.util.LinkedHashSet<>();
    static final java.util.Set<String> loot = new java.util.LinkedHashSet<>();

    static boolean isLoot(Storage.Box box) {
        return !loot.isEmpty() && loot.contains(key(box)) && !ignored(box);
    }

    static java.util.List<Storage.Box> storedPositions(java.util.Set<String> rules) {
        java.util.List<Storage.Box> marked = new java.util.ArrayList<>();
        String scope = BaseLink.INSTANCE.scope() + "/";
        for (String id : rules) {
            if (!id.startsWith(scope)) continue;
            String[] parts = id.substring(scope.length()).split(":");
            if (parts.length != 4) continue;
            try {
                Storage.Box b = new Storage.Box();
                b.dim = Integer.parseInt(parts[0]);
                b.x = b.x2 = Integer.parseInt(parts[1]);
                b.y = Integer.parseInt(parts[2]);
                b.z = b.z2 = Integer.parseInt(parts[3]);
                marked.add(b);
            } catch (NumberFormatException ignored) {
            }
        }
        return marked;
    }

    static void setLoot(Storage.Box box, boolean enabled) {
        for (String id : positions(box)) {
            if (enabled) {
                exclusions.remove(id);
                loot.add(id);
            } else loot.remove(id);
        }
        saveExclusions();
    }

    private static java.util.Set<String> positions(Storage.Box box) {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        ids.add(key(box));
        if (box.x != box.x2 || box.z != box.z2) {
            Storage.Box other = box.location();
            other.x = box.x2;
            other.z = box.z2;
            ids.add(key(other));
        }
        return ids;
    }

    private static String key(Storage.Box box) {
        return BaseLink.INSTANCE.scope()
                + "/"
                + io.github.gtnhqol.bridge.Wire.position(box.dim, box.x, box.y, box.z);
    }

    static boolean ignored(Storage.Box box) {
        return !exclusions.isEmpty() && exclusions.contains(key(box));
    }

    static boolean machineIgnored(Storage.Box box) {
        return !machineExclusions.isEmpty() && machineExclusions.contains(key(box));
    }

    static boolean excludeMachine(Storage.Box box, boolean exclude) {
        boolean changed =
                exclude ? machineExclusions.add(key(box)) : machineExclusions.remove(key(box));
        if (changed) {
            config.get("client", "excludedMachines", new String[0])
                    .set(machineExclusions.toArray(new String[0]));
            config.save();
            Client.overlay.work.clear();
        }
        return changed;
    }

    static boolean addExcluded(Storage.Box box) {
        java.util.Set<String> ids = positions(box);
        boolean added = exclusions.addAll(ids);
        added |= loot.removeAll(ids);
        if (added) saveExclusions();
        return added;
    }

    static void exclude(Storage.Box box) {
        if (!ignored(box)) {
            addExcluded(box);
            return;
        }
        exclusions.removeAll(positions(box));
        saveExclusions();
    }

    static void saveExclusions() {
        config.get("client", "lootStorage", new String[0]).set(loot.toArray(new String[0]));
        config.get("client", "excludedContainers", new String[0])
                .set(exclusions.toArray(new String[0]));
        config.save();
        BaseLink.INSTANCE.pin = null;
        Client.store.nearby.clear();
        Client.overlay.clear();
        Client.dirty = true;
    }

    static void toggleLanguage() {
        String locale = Lang.russian() ? "en_US" : "ru_RU";
        Lang.select(locale);
        config.get("client", "language", "en_US").set(locale);
        config.save();
        Client.dirty = true;
        Client.overlay.clear();
    }

    static void load(File file) {
        Favorites.folder = file.toPath().resolveSibling("gtnhqol-favorites");
        config = new Configuration(file);
        config.load();
        Lang.select(config.get("client", "language", "en_US").getString());
        menu = config.get("client", "lastMenu", "display").getString();
        basePage = View.clamp(config.get("client", "lastResources", 0).getInt(), 0, 6);
        planPage = config.get("client", "lastPlanPage", "MACHINES").getString();
        baseLayout = View.clamp(config.get("client", "baseLayout", 0).getInt(), 0, 2);
        exclusions.clear();
        machineExclusions.clear();
        loot.clear();
        java.util.Collections.addAll(
                loot, config.get("client", "lootStorage", new String[0]).getStringList());
        java.util.Collections.addAll(
                machineExclusions,
                config.get("client", "excludedMachines", new String[0]).getStringList());
        java.util.Collections.addAll(
                exclusions,
                config.get("client", "excludedContainers", new String[0]).getStringList());
        String selected = config.get("client", "toolMaterial", STEEL).getString();
        material = TOOL_METALS.contains(selected) ? selected : STEEL;
        if (!config.hasKey("client", "TOOLS") && config.hasKey("client", "SAW"))
            Flag.TOOLS.on = config.get("client", "SAW", true).getBoolean(true);
        for (Flag f : Flag.values()) f.on = config.get("client", f.name(), f.on).getBoolean(f.on);
        int saved = config.get("client", "baseRefreshSeconds", 0).getInt();
        interval = 0;
        for (int option : INTERVALS) if (option == saved) interval = option;
        limit =
                config.getInt(
                        "visibleSteps",
                        "client",
                        DEFAULT_STEPS,
                        1,
                        MAX_STEPS,
                        "Maximum number of visible steps");
        if (config.hasChanged()) config.save();
    }

    static int baseLayout;
    static String menu = "display", planPage = "MACHINES";
    static int basePage;

    static void remember(String page) {
        if (menu.equals(page)) return;
        menu = page;
        if (config != null) {
            config.get("client", "lastMenu", "display").set(page);
            config.save();
        }
    }

    static void rememberBase(int page) {
        if (basePage == page) return;
        basePage = page;
        config.get("client", "lastResources", 0).set(page);
        config.save();
    }

    static void rememberPanel(String page) {
        if (page.equals(planPage)) return;
        planPage = page;
        if (config != null) {
            config.get("client", "lastPlanPage", "MACHINES").set(page);
            config.save();
        }
    }

    static void defaultLayout(int layout) {
        baseLayout = View.clamp(layout, 0, 2);
        config.get("client", "baseLayout", 0).set(baseLayout);
        config.save();
    }

    static void steps(int dir) {
        int next = View.clamp(limit + dir, 1, MAX_STEPS);
        if (next == limit) return;
        limit = next;
        config.get("client", "visibleSteps", DEFAULT_STEPS).set(limit);
        config.save();
    }

    static void cycleSteps() {
        steps(limit == MAX_STEPS ? DEFAULT_STEPS - MAX_STEPS : 1);
    }
}
