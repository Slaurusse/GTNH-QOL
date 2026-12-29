package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;

import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import org.lwjgl.opengl.GL11;

import java.util.*;

/**
 * Draw on the existing container. Replacing it with a new GuiScreen would close its crafting grid.
 */
final class Panel {
    enum Tab {
        MACHINES,
        MATERIALS,
        CHESTS,
        ROUTES,
        SETTINGS,
        FAVORITES
    }

    final FavoritePanel book = new FavoritePanel(this);
    Plan pendingRestore;

    static final class Hit {
        final View.Rect rect;
        final Runnable action;

        Hit(View.Rect rect, Runnable action) {
            this.rect = rect;
            this.action = action;
        }
    }

    static final class Line {
        final int h;
        final java.util.function.IntConsumer draw;

        Line(int h, java.util.function.IntConsumer draw) {
            this.h = h;
            this.draw = draw;
        }
    }

    GuiContainer gui;
    Tab tab = Tab.MACHINES;
    private boolean stageOrder = true;
    final List<Hit> hits = new ArrayList<>();
    final List<Line> lines = new ArrayList<>();
    List<Recipes.Option> variants = Collections.emptyList();
    int x, y, w, h, mx, my, scroll, maxScroll;
    String hint;
    final Map<View.Rect, ItemStack> targets = new LinkedHashMap<>();

    void target(ItemStack stack, int x, int y, int w, int h) {
        targets.put(new View.Rect(x, y, w, h), stack);
    }

    ItemStack stackAt(int px, int py) {
        ItemStack found = null;
        for (Map.Entry<View.Rect, ItemStack> t : targets.entrySet())
            if (t.getKey().has(px, py)) found = t.getValue();
        if (found == null) return null;
        ItemStack copy = found.copy();
        if (copy.stackSize <= 0) copy.stackSize = 1;
        return copy;
    }

    BookmarkItem selected;
    RecipeId changing;
    long asked;

    View.Rect bounds() {
        return View.panel(gui.width, gui.height);
    }

    void close() {
        targets.clear();
        pendingRestore = null;
        gui = null;
        hits.clear();
        lines.clear();
        variants = Collections.emptyList();
        changing = null;
        selected = null;
        book.leave();
    }

    void open(GuiContainer target) {
        close();
        gui = target;
        Tab page = Tab.MACHINES;
        try {
            page = Tab.valueOf(Settings.planPage);
        } catch (IllegalArgumentException ignored) {
        }
        if (page == Tab.ROUTES) page = Tab.MACHINES;
        show(Client.plan == null && page != Tab.SETTINGS ? Tab.FAVORITES : page);
    }

    void options(GuiContainer target) {
        open(target);
        show(Tab.SETTINGS);
    }

    boolean openFor(GuiContainer g) {
        return g == gui && g != null;
    }

    void show(Tab page) {
        if (page != Tab.ROUTES && gui != null && Client.plan != null)
            Settings.rememberPanel(page.name());
        targets.clear();
        pendingRestore = null;
        tab = page;
        scroll = 0;
        hits.clear();
        book.leave();
        if (tab == Tab.FAVORITES) book.open();
    }

    void scroll(int move) {
        if (book.picker != null) {
            book.picker.scroll(move);
            return;
        }
        scroll = View.clamp(scroll - Integer.signum(move), 0, maxScroll);
    }

    void click(int a, int b, int button) {
        if (tab == Tab.FAVORITES && book.click(a, b, button)) return;
        if (button == 1) {
            if (tab == Tab.ROUTES) show(Tab.MACHINES);
            else close();
            return;
        }
        if (button != 0) return;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit target = hits.get(i);
            if (target.rect.has(a, b)) {
                target.action.run();
                return;
            }
        }
    }

    boolean hit(int a, int b, int ww, int hh, Runnable r) {
        View.Rect region = new View.Rect(a, b, ww, hh);
        if (r != null) hits.add(new Hit(region, r));
        return region.has(mx, my);
    }

    void button(int a, int b, int ww, int hh, String name, boolean active, Runnable action) {
        boolean over = hit(a, b, ww, hh, action);
        boolean accent =
                active && (name.equals(Lang.t("craft_hint.nei_craft")) || name.startsWith("+ "));
        Surface.box(
                a,
                b,
                ww,
                hh,
                5,
                accent ? GOOD : over ? 0xff30403f : active ? ACTIVE : UP,
                active ? 0xff398d79 : over ? 0xff527269 : EDGE);
        Surface.middle(
                name,
                a,
                b + (hh - 8) / 2,
                ww,
                10.5f,
                accent ? 0xff0f211d : active ? GOOD : TEXT,
                active);
    }

    void row(int height, java.util.function.IntConsumer f) {
        lines.add(new Line(height, f));
    }

    void heading(String name) {
        row(
                17,
                top -> {
                    rect(x + 3, top, w - 6, 16, UP);
                    fit(name, x + 8, top + 4, w - 16, BLUE);
                });
    }

    void note(String name, int color) {
        row(16, top -> fit(name, x + 9, top + 4, w - 18, color));
    }

    void stack(ItemStack s, int px, int py, long q) {
        target(s, px, py, 18, 18);
        item(s, px, py);
        if (q > 1) {
            String str = number(q);
            Client.mc.fontRenderer.drawStringWithShadow(
                    str, px + 18 - width(str), py + 9, 0xffffffff);
        }
        if (mx >= px && mx < px + 18 && my >= py && my < py + 18)
            hint = Plan.label(s) + (q > 0 ? " ×" + q : (" " + Lang.t("panel.quantity_unknown")));
    }

    void draw(int mouseX, int mouseY) {
        targets.clear();
        View.Rect r = bounds();
        x = r.x;
        y = r.y;
        w = r.w;
        h = r.h;
        mx = mouseX;
        my = mouseY;
        hits.clear();
        lines.clear();
        hint = null;
        Plan p = Client.plan;
        begin();
        try {
            GL11.glTranslatef(0, 0, 350);
            card(x, y, w, h, CANVAS);
            Surface.round(x + 1, y + 1, w - 2, 24, 7, BG);
            fit(
                    tab == Tab.ROUTES
                            ? Lang.t("panel.choose_recipe")
                            : tab == Tab.FAVORITES
                                    ? book.title()
                                    : p == null ? "GTNH QOL" : p.source,
                    x + 9,
                    y + 9,
                    w - 134,
                    TEXT);
            button(
                    x + w - 120,
                    y + 4,
                    67,
                    17,
                    Lang.t("client.favorites"),
                    tab == Tab.FAVORITES,
                    () -> show(Tab.FAVORITES));
            button(x + w - 49, y + 4, 20, 17, "...", tab == Tab.SETTINGS, () -> show(Tab.SETTINGS));
            button(x + w - 25, y + 4, 20, 17, "X", false, this::close);
            int top = y + 30;
            if (p != null) {
                int tw = (w - 14) / 3;
                button(
                        x + 5,
                        top,
                        tw,
                        19,
                        Lang.t("base_screen.machines"),
                        tab == Tab.MACHINES,
                        () -> show(Tab.MACHINES));
                button(
                        x + 7 + tw,
                        top,
                        tw,
                        19,
                        Lang.t("panel.materials"),
                        tab == Tab.MATERIALS,
                        () -> show(Tab.MATERIALS));
                button(
                        x + 9 + tw * 2,
                        top,
                        tw,
                        19,
                        Lang.t("base_screen.storage_label"),
                        tab == Tab.CHESTS,
                        () -> show(Tab.CHESTS));
                top += 24;
            }
            if (p == null && tab != Tab.FAVORITES) tab = Tab.SETTINGS;
            if (tab == Tab.MACHINES || tab == Tab.MATERIALS) top = book.editButtons(p, top);
            switch (tab) {
                case MACHINES:
                    machines(p);
                    break;
                case MATERIALS:
                    materials(p);
                    break;
                case CHESTS:
                    chests();
                    break;
                case SETTINGS:
                    settings();
                    break;
                case ROUTES:
                    routes(p);
                    break;
                case FAVORITES:
                    top = book.draw(p, top);
                    break;
            }
            int listStart = top;
            int bottom = y + h - 48;
            int last = lines.size(), available = bottom - top;
            while (last > 0 && available >= lines.get(last - 1).h) available -= lines.get(--last).h;
            maxScroll = last;
            scroll = Math.min(scroll, last);
            for (int i = scroll; i < lines.size(); i++) {
                Line line = lines.get(i);
                if (top + line.h > bottom) break;
                line.draw.accept(top);
                top += line.h;
            }
            if (last > 0) {
                int y0 = listStart;
                rect(x + w - 4, y0, 2, bottom - y0, CANVAS);
                rect(x + w - 4, y0 + (bottom - y0 - 15) * scroll / last, 2, 15, GOOD);
            }
            rect(x + 1, bottom + 1, w - 2, 1, EDGE);
            if (p == null) {
                fit(Lang.t("panel.keybinds_gqol"), x + 8, bottom + 6, w - 16, DIM);
                button(x + 6, bottom + 21, w - 12, 21, Lang.t("panel.close"), false, this::close);
            } else {
                String status = p.checking ? Lang.t("panel.finding_recipes") : p.currentHint();
                if (!p.checking && p.current() != null)
                    target(p.current().output.itemStack, x + 6, bottom, w - 12, 19);
                fit(status, x + 7, bottom + 6, w - 12, p.complete ? GOOD : GOLD);
                int bw = (w - 18) / 3;
                button(
                        x + 5,
                        bottom + 21,
                        bw,
                        21,
                        Lang.t("craft_hint.nei_craft"),
                        true,
                        () -> Client.craft(gui));
                button(
                        x + 9 + bw,
                        bottom + 21,
                        bw,
                        21,
                        Lang.t("panel.diagram"),
                        false,
                        () -> RecipeBoard.open(gui));
                if (hit(x + 9 + bw, bottom + 21, bw, 21, null))
                    hint =
                            (Lang.t("panel.current_plan_diagram") + " ")
                                    + Keys.display(Client.Action.DIAGRAM.key);
                button(
                        x + 13 + bw * 2,
                        bottom + 21,
                        bw,
                        21,
                        VISIBLE.on ? Lang.t("panel.hide_hud") : Lang.t("panel.show_hud"),
                        false,
                        VISIBLE::toggle);
            }
            if (tab == Tab.FAVORITES) book.drawOverlay();
            if (hint != null) {
                String s = clip(hint, gui.width - 24);
                int tw = width(s) + 10;
                int tx = View.clamp(mx + 10, 2, gui.width - tw - 2),
                        ty = View.clamp(my - 20, 2, gui.height - 19);
                card(tx, ty, tw, 17, CANVAS);
                text(s, tx + 5, ty + 4, TEXT);
            }
        } finally {
            end();
        }
    }

    void machines(Plan p) {
        Plan.Step goal = p.goal();
        if (goal == null) {
            note(Lang.t("panel.no_active_recipes"), DIM);
            return;
        }
        row(
                32,
                top -> {
                    stack(goal.output.itemStack, x + 8, top + 5, goal.want);
                    fit(Plan.label(goal.output.itemStack), x + 32, top + 4, w - 114, TEXT);
                    fit((Lang.t("panel.batches") + " ") + p.batch, x + 32, top + 17, w - 104, DIM);
                    button(
                            x + w - 64,
                            top + 5,
                            26,
                            19,
                            "-",
                            false,
                            () -> {
                                p.batch = Math.max(1, p.batch - 1);
                                Client.recalc();
                            });
                    button(
                            x + w - 34,
                            top + 5,
                            26,
                            19,
                            "+",
                            false,
                            () -> {
                                p.batch = Math.min(999, p.batch + 1);
                                Client.recalc();
                            });
                });
        row(
                23,
                top -> {
                    int half = (w - 14) / 2;
                    button(
                            x + 5,
                            top,
                            half,
                            19,
                            Lang.t("panel.by_stage"),
                            stageOrder,
                            () -> {
                                stageOrder = true;
                                scroll = 0;
                            });
                    button(
                            x + 8 + half,
                            top,
                            half,
                            19,
                            Lang.t("panel.by_machine"),
                            !stageOrder,
                            () -> {
                                stageOrder = false;
                                scroll = 0;
                            });
                });
        Map<String, List<Plan.Step>> groups = new LinkedHashMap<>();
        List<Plan.Step> ordered = stageOrder ? p.sequence : p.visibleSteps;
        for (Plan.Step s : ordered) {
            String name = stageOrder ? p.categoryTitle(s) : s.stationName();
            if (stageOrder && !p.categorized)
                name = (Lang.t("panel.stage") + " ") + s.stage + "  ·  " + name;
            groups.computeIfAbsent(name, k -> new ArrayList<>()).add(s);
        }
        int row = 0;
        for (Map.Entry<String, List<Plan.Step>> group : groups.entrySet()) {
            String prefix =
                    stageOrder && p.categorized
                            ? (Lang.t("panel.stage") + " ") + (++row) + "  ·  "
                            : "";
            heading(prefix + group.getKey() + "   ·   " + group.getValue().size());
            for (Plan.Step step : group.getValue()) {
                int per = Math.max(4, (w - 24) / 22);
                int rows = (step.visibleInputs.size() + per - 1) / per;
                row(
                        30 + 21 * rows,
                        top -> {
                            if (hit(
                                    x + 4,
                                    top,
                                    w - 8,
                                    28 + 21 * rows,
                                    () -> choose(step.output, step.id, step.want)))
                                rect(x + 4, top, w - 8, 28 + 21 * rows, UP);
                            target(step.output.itemStack, x + 5, top, w - 10, 26);
                            stack(
                                    step.output.itemStack,
                                    x + 8,
                                    top + 4,
                                    step.output.getStackSize());
                            String qty = number(step.displayedHave()) + "/" + number(step.want);
                            fit(
                                    Plan.label(step.output.itemStack),
                                    x + 31,
                                    top + 3,
                                    w - 42 - width(qty),
                                    TEXT);
                            right(qty, x + w - 9, top + 3, step.runs == 0 ? GOOD : GOLD);
                            String details =
                                    step.runs == 0
                                            ? Lang.t("options.done")
                                            : (Lang.t("panel.operations") + " ")
                                                    + step.runs
                                                    + (p.favoriteSteps.contains(step.id)
                                                            ? ("  " + Lang.t("panel.favorite"))
                                                            : p.extra.contains(step.id)
                                                                    ? ("  " + Lang.t("panel.auto"))
                                                                    : "");
                            if (step.waitingForOutput()) details = step.loadStatus();
                            else if (step.pickup > 0)
                                details =
                                        (Lang.t("overlay.take") + " ")
                                                + step.pickup
                                                + (" " + Lang.t("panel.operations_label") + " ")
                                                + step.runs;
                            if (stageOrder) details = step.stationName() + "  ·  " + details;
                            fit(details, x + 31, top + 15, w - 42, DIM);
                            int i = 0;
                            for (BookmarkItem in : step.visibleInputs) {
                                long amount = in.emptyFactor() ? 1 : in.getStackSize();
                                if (in.itemStack.getItem().hasContainerItem(in.itemStack))
                                    amount = 1;
                                stack(
                                        step.icon(in),
                                        x + 10 + (i % per) * 22,
                                        top + 27 + (i / per) * 21,
                                        amount);
                                i++;
                            }
                        });
            }
        }
    }

    void materials(Plan p) {
        Station station = Client.station;
        heading(
                station == null
                        ? Lang.t("panel.inventory_required")
                        : Lang.t("panel.at_crafting_table_required"));
        if (station != null)
            note(
                    station.sides.isEmpty()
                            ? Lang.t("panel.tinkers_inventory_and_grid")
                            : Lang.t("panel.tinkers_inventory_grid_and_chest"),
                    BLUE);
        note(Lang.t("panel.click_a_material_to_add_a"), DIM);
        if (p.needs.isEmpty()) note(Lang.t("panel.all_ready"), GOOD);
        else if (p.needs.stream().allMatch(n -> n.hidden)) note(Lang.t("panel.tools_hidden"), DIM);
        for (Plan.Need n : p.needs) {
            if (n.hidden) continue;
            row(
                    30,
                    top -> {
                        if (hit(x + 5, top, w - 10, 29, () -> choose(n.item, null, n.total())))
                            rect(x + 5, top, w - 10, 29, UP);
                        target(n.item.itemStack, x + 5, top, w - 10, 29);
                        stack(n.item.itemStack, x + 8, top + 5, n.total());
                        String count = number(n.have) + "/" + number(n.total());
                        fit(
                                Plan.label(n.item.itemStack),
                                x + 32,
                                top + 4,
                                w - width(count) - 47,
                                TEXT);
                        right(count, x + w - 10, top + 4, n.missing == 0 ? GOOD : GOLD);
                        String sub =
                                n.missing == 0
                                        ? Lang.t("panel.in_stock")
                                        : (n.located > 0
                                                        ? (Lang.t("overlay.take") + " ")
                                                                + n.located
                                                                + "   "
                                                        : "")
                                                + (n.free() > 0
                                                        ? (Lang.t("base_screen.missing") + " ")
                                                                + n.free()
                                                        : "");
                        if (n.noSteel && n.free() > 0)
                            sub =
                                    TOOLS.display()
                                            + (" " + Lang.t("panel.choose_a_recipe_manually"));
                        else if (station != null) {
                            long quantity = n.inStation;
                            if (quantity > 0)
                                sub =
                                        (Lang.t("panel.in_chest") + " ")
                                                + number(quantity)
                                                + (n.missing == 0 ? "" : " · " + sub);
                        }
                        fit(
                                sub,
                                x + 32,
                                top + 16,
                                w - 41,
                                n.free() > 0 ? BAD : n.missing > 0 ? BLUE : GOOD);
                    });
        }
    }

    void chests() {
        if (Client.station != null && !Client.station.sides.isEmpty()) {
            heading(Lang.t("panel.tinkers_crafting_station"));
            note(Lang.t("panel.adjacent_chest_already_counted"), GOOD);
        }
        row(
                23,
                top ->
                        button(
                                x + 6,
                                top,
                                w - 12,
                                20,
                                SEARCH.on
                                        ? Lang.t("panel.disable_highlights")
                                        : Lang.t("panel.highlight_storage"),
                                SEARCH.on,
                                SEARCH::toggle));
        if (!TRACK.on) {
            note(Lang.t("panel.storage_memory_disabled"), GOLD);
            return;
        }
        row(
                23,
                top ->
                        button(
                                x + 6,
                                top,
                                w - 12,
                                20,
                                Lang.t("client.repeat_search"),
                                false,
                                Client::repeatSearch));
        note(Client.store.nearby.status(), BLUE);
        if (Client.store.displayed().isEmpty()
                && (Client.station == null || Client.station.sides.isEmpty())) {
            if (Nearby.allowed() && FindItBridge.supported() && Client.store.nearby.running())
                note(Lang.t("panel.close_inventory_to_auto_search"), DIM);
            note(Lang.t("panel.aim_at_a_block_to_count"), DIM);
        }
        for (Storage.Box b : Client.store.displayed()) {
            heading(b.name + "   " + b.x + ", " + b.y + ", " + b.z);
            note(
                    (Lang.t("panel.checked") + " ")
                            + (Client.tick - BaseLink.INSTANCE.checkedAt(b)) / 20
                            + (" " + Lang.t("base_link.s_ago")),
                    DIM);
            for (Storage.Pickup a : b.take)
                row(
                        23,
                        top -> {
                            stack(a.stack, x + 8, top + 2, a.count);
                            fit(Plan.label(a.stack), x + 32, top + 6, w - 95, TEXT);
                            right(
                                    a.count == 0 ? Lang.t("panel.in_stock") : "×" + a.count,
                                    x + w - 9,
                                    top + 6,
                                    Overlay.color(b));
                        });
        }
    }

    void settings() {
        heading("GTNH QOL · /gqol");
        for (Settings.Flag f : Settings.Flag.values())
            row(
                    22,
                    top ->
                            button(
                                    x + 6,
                                    top,
                                    w - 12,
                                    20,
                                    Lang.t(f.label) + "   " + f.display(),
                                    f.on,
                                    f::toggle));
        row(
                22,
                top -> {
                    button(
                            x + 6,
                            top,
                            w - 62,
                            20,
                            (Lang.t("panel.visible_steps") + " ") + Settings.limit,
                            false,
                            Settings::cycleSteps);
                    button(x + w - 53, top, 22, 20, "-", false, () -> Settings.steps(-1));
                    button(x + w - 28, top, 22, 20, "+", false, () -> Settings.steps(1));
                });
        row(
                22,
                top ->
                        button(
                                x + 6,
                                top,
                                w - 12,
                                20,
                                Lang.t("client.clear_plan"),
                                false,
                                Client::clearPlan));
    }

    void restore(Favorites.Entry entry, boolean toNEI) {
        Plan p = Favorites.load(entry);
        Client.activate(p);
        show(Tab.MACHINES);
        if (toNEI) {
            // A saved plan may need a different material now. Publish only the final group.
            if (p.checking && Recipes.expand(p, Client.stock)) Client.recalc();
            pendingRestore = p;
            finishRestore();
        }
    }

    void finishRestore() {
        Plan p = pendingRestore;
        if (p == null || p != Client.plan || p.checking || gui == null) return;
        pendingRestore = null;
        codechicken.nei.BookmarkPanel b = codechicken.nei.ItemPanels.bookmarkPanel;
        codechicken.nei.bookmark.BookmarkGrid grid = b.getGrid();
        int group = Favorites.restore(grid, p);
        if (grid.getPerPage() > 0) {
            grid.getMask();
            for (int index : grid.getSortedItems()) {
                if (grid.getBookmarkItem(index).groupId == group) {
                    int page = grid.getAbsoluteSlotIndex(index) / grid.getPerPage();
                    grid.setPage(page);
                    break;
                }
            }
        }
        b.save();
        Client.message((Lang.t("panel.nei_group") + " ") + group + " · " + p.source);
        close();
    }

    void choose(BookmarkItem item, RecipeId old, long target) {
        selected = item;
        changing = old == null ? Client.plan.pausedPlates.get(Plan.key(item.itemStack)) : old;
        asked = target;
        variants =
                Recipes.find(
                        item.itemStack,
                        Math.max(1, target) * item.fluidCellAmount,
                        Client.stock,
                        false);
        show(Tab.ROUTES);
    }

    // Keep numbers outside the texture. The complete quantity and item remain available to NEI.
    private void routePart(
            ItemStack stack, long count, int left, int top, int span, boolean result) {
        Surface.box(
                left,
                top,
                span,
                21,
                4,
                result ? 0xff273731 : 0xff171b20,
                result ? 0xff42655a : EDGE);
        item(stack, left + 3, top + 2);
        target(stack, left, top, span, 21);
        String qty = "×" + count;
        if (width(qty) > span - 24) qty = "×" + number(count);
        fit(qty, left + 21, top + 6, span - 23, result ? GOOD : BLUE);
        if (mx >= left && mx < left + span && my >= top && my < top + 21)
            hint = Plan.label(stack) + " ×" + count;
    }

    void routes(Plan p) {
        row(
                27,
                top -> {
                    Surface.box(x + 5, top, w - 10, 24, 5, UP, EDGE);
                    stack(selected.itemStack, x + 10, top + 4, 1);
                    String qty = "×" + asked;
                    right(qty, x + w - 12, top + 8, BLUE);
                    fit(Plan.label(selected.itemStack), x + 32, top + 8, w - 51 - width(qty), TEXT);
                    target(selected.itemStack, x + 6, top, w - 12, 24);
                });
        if (changing != null && !p.targets.containsKey(changing)) {
            row(
                    24,
                    top ->
                            button(
                                    x + 6,
                                    top,
                                    w - 12,
                                    20,
                                    Lang.t("panel.use_existing_stock"),
                                    false,
                                    () -> {
                                        p.pinnedRaw.add(Plan.key(selected.itemStack));
                                        p.remove(changing);
                                        Client.recalc();
                                        show(Tab.MATERIALS);
                                    }));
        }
        if (variants.isEmpty()) note(Lang.t("panel.no_compatible_nei_recipes"), GOLD);
        for (Recipes.Option o : variants) {
            boolean current = o.recipe.getRecipeId().equals(changing);
            List<BookmarkItem> inputs = o.displayInputs();
            int per = Math.max(1, (w - 101) / 60);
            int span = (w - 101) / per;
            int height = 40 + 24 * Math.max(1, (inputs.size() + per - 1) / per);
            row(
                    height,
                    top -> {
                        boolean over =
                                hit(
                                        x + 5,
                                        top,
                                        w - 10,
                                        height - 3,
                                        () -> {
                                            if (!current && p.wouldLoop(o.recipe)) {
                                                Client.message(
                                                        Lang.t("panel.skipped_a_circular_recipe"));
                                                return;
                                            }
                                            p.choose(changing, o.recipe, false);
                                            Client.recalc();
                                            show(Tab.MACHINES);
                                        });
                        RecipeId id = o.recipe.getRecipeId();
                        if (!p.icons.containsKey(id)) MachineIcon.cache(p, id);
                        MachineIcon machine = p.icons.getOrDefault(id, MachineIcon.NONE);
                        Surface.box(
                                x + 5,
                                top,
                                w - 10,
                                height - 4,
                                5,
                                current ? ACTIVE : over ? UP : BG,
                                current ? GOOD : EDGE);
                        int left = x + 12;
                        Surface.round(left - 1, top + 5, 22, 22, 3, CANVAS);
                        stack(
                                machine.stack != null ? machine.stack : o.parts.get(0).itemStack,
                                left + 2,
                                top + 8,
                                1);
                        left += 26;
                        String run = "×" + o.runs;
                        String title = machine.prefix() + Plan.title(id);
                        fit(title, left, top + 5, x + w - 18 - left - width(run), TEXT);
                        if (mx >= left && mx < x + w - 12 && my >= top + 3 && my < top + 17)
                            hint = title;
                        right(run, x + w - 12, top + 5, GOLD);
                        fit(
                                current && p.pausedPlates.containsValue(changing)
                                        ? Lang.t("panel.choose_manually")
                                        : current
                                                ? Lang.t("panel.selected")
                                                : o.missing == 0
                                                        ? Lang.t("panel.materials_available")
                                                        : (Lang.t("panel.missing_types") + " ")
                                                                + o.missing,
                                left,
                                top + 18,
                                x + w - 16 - left,
                                current || o.missing == 0 ? GOOD : DIM);
                        for (int i = 0; i < inputs.size(); i++) {
                            BookmarkItem a = inputs.get(i);
                            routePart(
                                    a.itemStack,
                                    o.displayAmount(a),
                                    x + 11 + (i % per) * span,
                                    top + 32 + (i / per) * 24,
                                    span - 3,
                                    false);
                        }
                        int arrow = x + w - 88;
                        rect(arrow, top + 42, 10, 1, GOOD);
                        for (int d = 1; d <= 3; d++) {
                            rect(arrow + 9 - d, top + 42 - d, 2, 1, GOOD);
                            rect(arrow + 9 - d, top + 42 + d, 2, 1, GOOD);
                        }
                        BookmarkItem product = o.parts.get(0);
                        routePart(
                                product.itemStack,
                                product.getStackSize(product.getAmount(o.runs)),
                                x + w - 73,
                                top + 32,
                                62,
                                true);
                    });
        }
    }
}
