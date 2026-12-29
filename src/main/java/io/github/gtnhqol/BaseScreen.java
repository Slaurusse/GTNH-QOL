package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.StackInfo;

import io.github.gtnhqol.bridge.Wire;
import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.gui.*;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.fluids.*;
import net.minecraftforge.oredict.OreDictionary;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.*;
import java.util.List;

/** Counts on the base are separate from carried items and presence-only hints. */
final class BaseScreen extends GuiScreen {
    private final GuiScreen parent;
    private final BaseLink link = BaseLink.INSTANCE;
    private final List<Panel.Hit> hits = new ArrayList<>();
    private final Map<String, Row> index = new LinkedHashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<Storage.Box> containers = new ArrayList<>();
    private GuiTextField field;
    private int x, y, w, h, split, top, bottom, scroll, detailScroll, mx, my, update;
    final ScrollHandle mainBar = new ScrollHandle(), detailBar = new ScrollHandle();
    private boolean mainDrawn, detailDrawn;
    private String selected, tip;
    private boolean exclusions, machineList, lootList, needed, alphabet;
    private Storage.Box machineTarget;
    int layout = Settings.baseLayout;
    boolean fluids;
    private static final String[] MODES = {
        "base_screen.compact", "base_screen.large", "base_screen.list"
    };
    private Storage.Box target;
    private long known;
    private int exact;
    private int generation, calculation;
    private Plan displayedPlan;

    static final class Row {
        final ItemStack stack;
        final String key, name;
        final Map<Storage.Box, Long> places = new LinkedHashMap<>();
        final Map<Storage.Box, String> labels = new HashMap<>();
        long available, missing, counted;

        Row(String id, FluidStack fluid) {
            key = "fluid/" + id;
            name = BaseFluid.label(fluid);
            stack = BaseFluid.icon(fluid);
        }

        boolean matches(String q) {
            if (q.isEmpty()) return true;
            if (q.startsWith("#")) {
                for (int ore : OreDictionary.getOreIDs(stack))
                    if (OreDictionary.getOreName(ore)
                            .toLowerCase(Locale.ROOT)
                            .contains(q.substring(1))) return true;
                return false;
            }
            if (q.startsWith("@"))
                return String.valueOf(
                                net.minecraft.item.Item.itemRegistry.getNameForObject(
                                        stack.getItem()))
                        .toLowerCase(Locale.ROOT)
                        .startsWith(q.substring(1));
            return name.toLowerCase(Locale.ROOT).contains(q)
                    || key.startsWith("fluid/") && key.toLowerCase(Locale.ROOT).contains(q);
        }

        Row(ItemStack s) {
            stack = s;
            key = Plan.key(s);
            name = Plan.label(s);
        }

        long shortage() {
            return Math.max(0, missing - (available - counted));
        }
    }

    BaseScreen(GuiScreen parent) {
        this.parent = parent;
        exclusions = Settings.basePage >= 4;
        machineList = Settings.basePage == 5;
        lootList = Settings.basePage == 6;
        needed = (Settings.basePage == 1 || Settings.basePage == 3) && Client.plan != null;
        fluids = Settings.basePage == 2 || Settings.basePage == 3;
    }

    public boolean doesGuiPauseGame() {
        return false;
    }

    public void initGui() {
        mainBar.hide();
        detailBar.hide();
        w = Math.min(784, width - 20);
        h = Math.min(430, height - 16);
        x = (width - w) / 2;
        y = (height - h) / 2;
        split = x + (int) (w * .58);
        top = y + 142;
        bottom = y + h - 35;
        String old = field == null ? "" : field.getText();
        field =
                new GuiTextField(
                        mc.fontRenderer,
                        x + 39,
                        y + 91,
                        Math.max(
                                12, split - x - 23 - 83 - Math.min(112, (split - x - 23) / 3) - 45),
                        12);
        field.setEnableBackgroundDrawing(false);
        field.setMaxStringLength(70);
        field.setText(old);
        field.setTextColor(TEXT);
        MovingObjectPosition hit = mc.objectMouseOver;
        if (mc.theWorld != null
                && mc.thePlayer != null
                && hit != null
                && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            target = Client.store.locate(hit.blockX, hit.blockY, hit.blockZ);
            machineTarget = WorkRoute.machineAt(hit.blockX, hit.blockY, hit.blockZ);
        }
        Keyboard.enableRepeatEvents(true);
        if (ENABLED.on && !link.full && Client.store.refreshBarrels()) Client.dirty = true;
        rebuild();
    }

    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    private Row row(ItemStack item) {
        return index.computeIfAbsent(Plan.key(item), k -> new Row(item));
    }

    long volumeOf(String id) {
        Row r = index.get("fluid/" + id);
        return r == null ? 0 : r.available;
    }

    private Row liquid(String id) {
        Fluid fluid = FluidRegistry.getFluid(id);
        return fluid == null
                ? null
                : index.computeIfAbsent(
                        "fluid/" + id, k -> new Row(id, new FluidStack(fluid, 1000)));
    }

    private void volume(Storage.Box box, String id, long amount, String label) {
        Row r = liquid(id);
        if (r == null || amount <= 0) return;
        known = Wire.sum(known, amount);
        r.available = Wire.sum(r.available, amount);
        r.places.merge(box, amount, Wire::sum);
        r.labels.merge(
                box, label, (a, b) -> a.equals(b) ? a : Lang.t("base_screen.multiple_sources"));
    }

    private Row demand(ItemStack stack) {
        if (!StackInfo.isFluidDisplayItem(stack)) return fluids ? null : row(stack);
        if (!fluids) return null;
        FluidStack fluid = StackInfo.getFluid(stack);
        return fluid == null ? null : liquid(fluid.getFluid().getName());
    }

    void rebuild() {
        generation = link.generation;
        displayedPlan = Client.plan;
        calculation = displayedPlan == null ? 0 : displayedPlan.calculation;
        index.clear();
        containers.clear();
        known = 0;
        exact = 0;
        if (exclusions && machineList) {
            machineRows();
            return;
        }
        Map<String, Storage.Box> sources = Client.store.sources();
        if (ENABLED.on && TRACK.on && SEARCH.on) {
            for (Storage.Box box : sources.values()) {
                if (box.hintOnly || Settings.ignored(box)) continue;
                long before = known;
                boolean held = Settings.isLoot(box) || Storage.attached(box);
                if (fluids)
                    for (Map.Entry<String, Long> tank : box.fluids.entrySet())
                        volume(box, tank.getKey(), tank.getValue(), box.name);
                for (BookmarkItem stack : box.contents) {
                    if (fluids) {
                        FluidStack fs = BaseFluid.inside(stack.itemStack);
                        if (fs != null)
                            volume(
                                    box,
                                    fs.getFluid().getName(),
                                    (long) fs.amount * stack.getStackSize(),
                                    Plan.label(stack.itemStack) + " ×" + stack.getStackSize());
                        continue;
                    }
                    Row entry = row(stack.itemStack);
                    long amount = stack.getStackSize();
                    known += amount;
                    entry.available += amount;
                    if (held) entry.counted += amount;
                    entry.places.merge(box, amount, Long::sum);
                }
                if (known != before) exact++;
            }
            if (Client.plan != null) {
                for (Plan.Need need : Client.plan.needs)
                    if (!need.hidden && need.missing > 0) {
                        Row r = demand(need.item.itemStack);
                        if (r != null) r.missing += need.missing;
                    }
                for (Plan.Step step : Client.plan.visibleSteps)
                    if (step.remaining() > 0) {
                        Row r = demand(step.output.itemStack);
                        if (r == null) continue;
                        r.missing = Math.max(r.missing, step.remaining());
                    }
            }
        }
        if (!link.full)
            for (Storage.Box box : Client.store.active) sources.putIfAbsent(box.key(), box);
        if (target != null) sources.putIfAbsent(target.key(), target);
        for (Storage.Box b :
                Settings.storedPositions(lootList ? Settings.loot : Settings.exclusions)) {
            b.name = lootList ? Lang.t("loot.unknown") : Lang.t("base_screen.excluded_block");
            sources.putIfAbsent(b.key(), b);
        }
        containers.addAll(sources.values());
        containers.sort(
                Comparator.comparingInt(
                                (Storage.Box b) ->
                                        target != null && target.key().equals(b.key())
                                                ? 0
                                                : (lootList
                                                                ? Settings.isLoot(b)
                                                                : Settings.ignored(b))
                                                        ? 1
                                                        : 2)
                        .thenComparingDouble(b -> Client.mc.thePlayer == null ? 0 : b.distance()));
        filter();
    }

    private void filter() {
        rows.clear();
        String q = field.getText().trim().toLowerCase(Locale.ROOT);
        for (Row row : index.values())
            if ((needed ? row.missing > 0 : row.available > 0) && row.matches(q)) rows.add(row);
        Comparator<Row> byName = Comparator.comparing(r -> r.name, String.CASE_INSENSITIVE_ORDER);
        if (alphabet) rows.sort(byName);
        else
            rows.sort(
                    Comparator.comparingLong((Row r) -> needed ? r.shortage() : r.available)
                            .reversed()
                            .thenComparing(byName));
        if (rows.stream().noneMatch(r -> r.key.equals(selected))) {
            selected = rows.isEmpty() ? null : rows.get(0).key;
            detailScroll = 0;
        }
    }

    public void updateScreen() {
        field.updateCursorCounter();
        if (generation != link.generation
                || displayedPlan != Client.plan
                || displayedPlan != null && displayedPlan.calculation != calculation
                || !link.full && ++update % 10 == 0) rebuild();
    }

    private boolean hot(int a, int b, int c, int d, Runnable action) {
        View.Rect r = new View.Rect(a, b, c, d);
        hits.add(new Panel.Hit(r, action));
        return r.has(mx, my);
    }

    private static String num(long n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', ' ');
    }

    private boolean byCount;

    private static void title(String s, int a, int b, int max, float px, int color, boolean bold) {
        Surface.label(Surface.trim(s, max, px, bold), a, b, px, color, bold);
    }

    private static void value(String s, int a, int b, int max, int color, boolean bold) {
        s = Surface.trim(s, max, 11, bold);
        Surface.label(s, a - Surface.width(s, 11, bold), b, 11, color, bold);
    }

    private void chevron(int a, int b, boolean down, int ink) {
        if (down) Surface.path(ink, 2, a - 4, b - 2, a, b + 2, a + 4, b - 2);
        else Surface.path(ink, 2, a - 2, b - 4, a + 2, b, a - 2, b + 4);
    }

    private void tab(int a, int b, int span, String name, boolean active, Runnable click) {
        if (name.equals(Lang.t("base_screen.teammates"))
                && (!link.teamAvailable() || !link.hasTeam())) {
            Surface.middle(name, a, b + 9, span, 11, 0xff828b95, false);
            return;
        }
        boolean over = hot(a, b, span, 29, click);
        Surface.middle(name, a, b + 9, span, 11, active ? TEXT : over ? GOOD : 0xffced1d6, active);
        if (active) Surface.round(a + 2, b + 27, span - 4, 2, 1, GOOD);
    }

    private void choose(boolean plan, boolean liquid, boolean black) {
        Settings.rememberBase(
                black ? (machineList ? 5 : lootList ? 6 : 4) : (liquid ? 2 : 0) + (plan ? 1 : 0));
        exclusions = black;
        needed = plan;
        fluids = liquid;
        field.setFocused(false);
        field.setText("");
        selected = null;
        scroll = detailScroll = 0;
        rebuild();
    }

    private void head() {
        int end = x + w - 12;
        Surface.round(x, y + 5, w, h, 11, 0x77030406);
        Surface.box(x, y, w, h, 11, CANVAS, 0xff3a4249);
        Surface.gradient(x + 1, y + 1, w - 2, 40, 10, 0xff1b2025, 0xff191d21);
        rect(x + 1, y + 34, w - 2, 7, 0xff191d21);
        rect(x + 1, y + 41, w - 2, 1, EDGE);
        drawLarge(new ItemStack(Blocks.chest), x + 11, y + 10, 23);
        title(
                Lang.t("base_screen.base_resources"),
                x + 44,
                y + 13,
                Math.min(w - 272, 152),
                17.8f,
                TEXT,
                true);
        int start = x + 195, bound = end - 238;
        if (bound - start > 24) {
            Surface.round(start, y + 17, 7, 7, 4, link.full ? 0xff38bc97 : GOLD);
            title(link.detail(), start + 14, y + 16, bound - start - 14, 10.5f, DIM, false);
            if (mx >= start && mx < bound && my >= y && my < y + 41) tip = link.detail();
        }
        int mode = end - 234;
        boolean hover =
                hot(
                        mode,
                        y + 9,
                        109,
                        24,
                        () -> {
                            BRIDGE.toggle();
                            rebuild();
                        });
        Surface.box(mode, y + 9, 109, 24, 6, hover ? 0xff30393e : UP, 0xff42494f);
        title(link.mode(), mode + 9, y + 16, 83, 10.5f, TEXT, true);
        chevron(mode + 96, y + 21, true, TEXT);
        if (hover)
            tip =
                    BRIDGE.on
                            ? Lang.t("base_screen.auto_mode_on_click_for_compatibility")
                            : Lang.t("base_screen.detect_the_bridge_automatically");
        int refresh = end - 115;
        hover =
                hot(
                        refresh,
                        y + 9,
                        88,
                        24,
                        () -> {
                            link.refresh();
                            rebuild();
                        });
        Surface.box(refresh, y + 9, 88, 24, 6, hover ? UP : BG, 0xff484f56);
        int cx = refresh + 14, cy = y + 21;
        float[] pts = new float[40];
        for (int i = 0; i < 20; i++) {
            double a = i * .267 - 1;
            pts[2 * i] = cx + 5 * (float) Math.cos(a);
            pts[2 * i + 1] = cy + 5 * (float) Math.sin(a);
        }
        Surface.path(TEXT, 1.9f, pts);
        Surface.path(TEXT, 1.8f, cx - 3, cy - 1, cx - 4, cy - 5, cx, cy - 5);
        title(Lang.t("base_screen.refresh"), refresh + 25, y + 16, 61, 10.8f, TEXT, true);
        int close = end - 8;
        int ink = hot(close - 9, y + 9, 20, 24, this::back) ? BAD : TEXT;
        Surface.path(ink, 2.4f, close - 4, y + 17, close + 4, y + 25);
        Surface.path(ink, 2.4f, close - 4, y + 25, close + 4, y + 17);
        int a = x + 11, b = split - 12, tw = b - a;
        rect(a, y + 70, tw, 1, EDGE);
        int v = y + 42;
        tab(
                a,
                v,
                tw * 12 / 100,
                Lang.t("base_screen.all"),
                !exclusions && !needed && !fluids,
                () -> choose(false, false, false));
        tab(
                a + tw * 13 / 100,
                v,
                tw * 13 / 100,
                Lang.t("base_screen.plan"),
                !exclusions && needed,
                () -> choose(true, fluids, false));
        tab(
                a + tw * 27 / 100,
                v,
                tw * 19 / 100,
                Lang.t("base_screen.fluids"),
                !exclusions && fluids && !needed,
                () -> choose(false, true, false));
        tab(
                a + tw * 47 / 100,
                v,
                tw * 23 / 100,
                Lang.t("base_screen.teammates"),
                false,
                () -> {
                    if (exclusions || fluids) choose(false, false, false);
                    teamSearch();
                });
        tab(
                a + tw * 71 / 100,
                v,
                tw * 29 / 100,
                Lang.t("base_screen.storage_label"),
                exclusions,
                () -> choose(false, false, true));
        if (mx >= a + tw * 47 / 100 && mx < a + tw * 70 / 100 && my >= v && my < v + 28)
            tip =
                    link.teamAvailable()
                            ? !link.hasTeam()
                                    ? Lang.t("base_screen.no_team_available")
                                    : Lang.t("base_screen.find_missing_items_held_by_online")
                            : Lang.t("base_screen.full_mode_only");
    }

    public void drawScreen(int mouseX, int mouseY, float partial) {
        mainDrawn = detailDrawn = false;
        mx = mouseX;
        my = mouseY;
        hits.clear();
        tip = null;
        begin();
        try {
            rect(0, 0, width, height, 0xc80a0e12);
            head();
            if (exclusions) drawExclusions();
            else drawItems();
            if (!mainDrawn) mainBar.hide();
            if (!detailDrawn) detailBar.hide();
            if (mainBar.active()
                    || detailBar.active()
                    || mainBar.over(mx, my)
                    || detailBar.over(mx, my)) tip = null;
            if (tip != null) {
                int tw = Math.min(width - 10, Draw.width(tip) + 16);
                int tx = View.clamp(mx + 10, 4, width - tw - 4),
                        ty = my > height - 34 ? my - 24 : my + 12;
                card(tx, ty, tw, 20, CANVAS);
                fit(tip, tx + 8, ty + 6, tw - 14, TEXT);
            }
        } finally {
            end();
        }
    }

    private void modeButton(int u, int v, int index) {
        boolean over =
                hot(
                        u,
                        v,
                        24,
                        24,
                        () -> {
                            layout = index;
                            scroll = 0;
                        });
        int ink = layout == index ? GOOD : over ? TEXT : DIM;
        if (layout == index || over) Surface.box(u, v, 24, 24, 5, 0xff202a2a, ink);
        if (index == 2)
            for (int j = 0; j < 3; j++) Surface.round(u + 6, v + 7 + 4 * j, 12, 1, 0.5f, ink);
        else {
            int n = index == 1 ? 2 : 3;
            float step = 14f / n;
            for (int i = 0; i < n; i++)
                for (int j = 0; j < n; j++)
                    Surface.box(
                            u + 6 + i * step,
                            v + 6 + j * step,
                            step - 1.6f,
                            step - 1.6f,
                            1,
                            0xff192026,
                            ink);
        }
        if (over)
            tip =
                    Lang.t(MODES[index])
                            + ("  " + Lang.t("base_screen.left_click_to_select_right_click"));
    }

    private void searchBar(int a, int b) {
        int v = y + 83,
                sz = Math.max(52, Math.min(112, (b - a) / 3)),
                sort = b - 83 - sz,
                len = sort - a - 10;
        Surface.box(a, v, len, 25, 6, BG, field.isFocused() ? GOOD : 0xff444b52);
        int lx = a + 14, ly = v + 12;
        float[] pts = new float[38];
        for (int i = 0; i <= 18; i++) {
            double angle = i * Math.PI / 9;
            pts[2 * i] = lx + 4.4f * (float) Math.cos(angle);
            pts[i * 2 + 1] = ly + 4.4f * (float) Math.sin(angle);
        }
        Surface.path(DIM, 1.9f, pts);
        Surface.path(DIM, 2, lx + 3, ly + 3, lx + 7, ly + 7);
        if (field.getText().isEmpty() && !field.isFocused())
            fit(
                    fluids
                            ? Lang.t("base_screen.search_fluids")
                            : Lang.t("base_screen.search_by_name"),
                    a + 28,
                    v + 8,
                    len - 32,
                    DIM);
        else if (field.isFocused()) field.drawTextBox();
        else fit(field.getText(), a + 28, v + 8, len - 32, TEXT);
        if (mx >= a && mx < sort - 10 && my >= v && my < v + 25)
            tip = Lang.t("base_screen.name_mod_or_type_enter_to");
        boolean over =
                hot(
                        sort,
                        v,
                        sz,
                        25,
                        () -> {
                            alphabet = !alphabet;
                            scroll = 0;
                            filter();
                        });
        Surface.box(sort, v, sz, 25, 6, over ? UP : BG, 0xff444b52);
        fit(
                alphabet ? Lang.t("base_screen.by_name") : Lang.t("base_screen.by_quantity"),
                sort + 9,
                v + 8,
                sz - 29,
                TEXT);
        chevron(sort + sz - 13, v + 13, true, TEXT);
        Surface.box(b - 74, v, 74, 25, 6, BG, EDGE);
        for (int i = 0; i < 3; i++) modeButton(b - 73 + i * 24, v + 1, 2 - i);
    }

    private void drawItems() {
        int a = x + 11, b = split - 12;
        searchBar(a, b);
        int cols = (b - a) / 6;
        int base = b - 2 * cols - 6, need = b - cols - 6, end = b - 6;
        if (layout == 2) {
            text(
                    fluids ? Lang.t("base_screen.fluid") : Lang.t("base_screen.item"),
                    a + 10,
                    y + 122,
                    DIM);
            right(Lang.t("base_screen.in_stock"), base, y + 122, DIM);
            right(Lang.t("base_screen.needed"), need, y + 122, DIM);
            right(Lang.t("base_screen.short"), end, y + 122, DIM);
            int n = Math.max(1, (bottom - top) / 25);
            scroll = View.clamp(scroll, 0, Math.max(0, rows.size() - n));
            for (int i = scroll; i < Math.min(rows.size(), scroll + n); i++) {
                Row r = rows.get(i);
                int v = top + (i - scroll) * 25;
                boolean pick = r.key.equals(selected);
                boolean over =
                        hot(
                                a,
                                v,
                                b - a,
                                25,
                                () -> {
                                    selected = r.key;
                                    detailScroll = 0;
                                });
                if (pick) Surface.box(a - 2, v, b - a + 6, 25, 6, 0xff1c3531, 0xff355e55);
                else if (over) Surface.round(a - 2, v, b - a + 6, 25, 5, UP);
                else Surface.round(a, v + 24, b - a, .55f, .26f, 0xff32373d);
                item(r.stack, a + 9, v + 4);
                title(r.name, a + 36, v + 8, base - cols - a - 37, 11, TEXT, pick);
                value(num(r.available), base, v + 8, cols - 4, pick ? GOOD : TEXT, true);
                value(
                        r.missing > 0 ? num(r.missing) : "–",
                        need,
                        v + 8,
                        cols - 4,
                        r.missing > 0 ? TEXT : DIM,
                        r.missing > 0);
                value(
                        r.shortage() > 0 ? num(r.shortage()) : "–",
                        end,
                        v + 8,
                        cols - 4,
                        r.shortage() > 0 ? GOLD : DIM,
                        r.shortage() > 0);
                if (over) tip = r.name + "   ·   " + num(r.available) + unit();
            }
            bar(b + 8, top, n * 25, scroll, n, rows.size());
        } else drawGrid(a, b);
        if (rows.isEmpty()) {
            fit(
                    !ENABLED.on
                            ? Lang.t("base_screen.enable_gtnh_qol_in_settings")
                            : needed && Client.plan == null
                                    ? Lang.t("base_screen.open_a_plan_first")
                                    : Lang.t("base_screen.no_matching_resources"),
                    a + 8,
                    top + 14,
                    b - a - 16,
                    DIM);
            if (!link.full)
                fit(
                        Lang.t("base_screen.compatibility_mode_shows_known_storage_and"),
                        a + 8,
                        top + 31,
                        b - a - 16,
                        DIM);
        }
        Surface.round(a, bottom + 1, b - a, .6f, .3f, EDGE);
        String summary =
                (Lang.t("base_screen.types") + "  ")
                        + index.values().stream().filter(r -> r.available > 0).count()
                        + "    ·    "
                        + num(known)
                        + (fluids
                                ? (" " + Lang.t("base_screen.l"))
                                : (" " + Lang.t("base_screen.items")))
                        + ("    " + Lang.t("base_screen.storage") + "  ")
                        + exact;
        fit(summary, a + 4, bottom + 12, b - a - 123, DIM);
        boolean saved = Settings.baseLayout == layout;
        boolean over = hot(b - 112, bottom + 5, 112, 22, () -> Settings.defaultLayout(layout));
        if (over) Surface.round(b - 112, bottom + 5, 112, 22, 5, ACTIVE);
        String layoutLabel =
                saved ? Lang.t("base_screen.default") : Lang.t("base_screen.set_as_default");
        if (saved) {
            int check = b - 17 - Draw.width(layoutLabel);
            Surface.path(
                    GOOD, 2, check, bottom + 16, check + 3, bottom + 19, check + 9, bottom + 12);
        }
        right(layoutLabel, b - 4, bottom + 12, saved ? GOOD : DIM);
        if (over)
            tip =
                    Lang.t("base_screen.use")
                            + Lang.t(MODES[layout])
                            + Lang.t("base_screen.as_the_default_view");
        detail();
    }

    private void teamSearch() {
        if (!link.full) {
            Client.message(Lang.t("base_screen.full_mode_requires_the_server_bridge"));
            return;
        }
        rebuild();
        List<ItemStack> wanted = new ArrayList<>();
        for (Row r : index.values()) if (r.shortage() > 0) wanted.add(r.stack);
        if (wanted.isEmpty()) {
            Client.message(Lang.t("base_screen.the_active_plan_has_no_missing"));
            return;
        }
        link.searchTeam(wanted);
        mc.displayGuiScreen(null);
    }

    private String unit() {
        return fluids ? (" " + Lang.t("base_screen.l")) : (" " + Lang.t("base_screen.items"));
    }

    private void go(Row row, Storage.Box box) {
        if (mc.thePlayer == null || mc.thePlayer.dimension != box.dim) {
            Client.message(
                    (Lang.t("base_screen.other_dimension") + " ")
                            + box.dim
                            + "  ·  "
                            + box.x
                            + ", "
                            + box.y
                            + ", "
                            + box.z);
            mc.displayGuiScreen(null);
            return;
        }
        link.navigate(box, row.stack, row.places.get(box));
        link.pin.fluidLabel = fluids ? row.name : null;
        mc.displayGuiScreen(null);
    }

    private void nearest() {
        Row choice = null;
        Storage.Box at = null;
        for (Row r : rows)
            for (Storage.Box b : r.places.keySet()) {
                if (at == null || b.distance() < at.distance()) {
                    at = b;
                    choice = r;
                }
            }
        if (at != null) go(choice, at);
    }

    private void detail() {
        int a = split + 2, b = x + w - 10, v = y + 55, ww = b - a;
        Surface.round(a, v, ww, bottom + 22 - v, 10, 0xff30393d);
        Surface.gradient(a + 1, v + 1, ww - 2, bottom + 20 - v, 9, 0xff1a2025, 0xff181d22);
        Surface.gradient(a + 1, v + 1, ww - 2, 99, 9, 0xff20413e, 0xff1a2025);
        Row row = index.get(selected);
        if (row == null) {
            fit(Lang.t("base_screen.select_a_resource_on_the_left"), a + 17, v + 20, ww - 34, DIM);
            return;
        }
        int hero = View.clamp(ww / 4, 42, 81), cx = b - hero / 2 - 23, cy = v + 66;
        if (ww > 199)
            for (int j = -4; j <= 4; j++) {
                float r = (5 - Math.abs(j)) * 7;
                for (int sign : new int[] {-1, 1})
                    Surface.path(
                            0x5241a58f,
                            1,
                            cx + 7 * j - r,
                            cy + sign * (7 * j + r) * .44f,
                            cx + 7 * j + r,
                            cy + sign * (7 * j - r) * .44f);
            }
        drawLarge(row.stack, cx - hero / 2, cy - hero + 17, hero);
        int room = ww - hero - 36;
        title(row.name, a + 15, v + 14, room, 16.5f, TEXT, true);
        String amount = num(row.available);
        String suffix = unit();
        int suffixWidth = Surface.width(suffix, 11, true);
        float px =
                Math.max(
                        11,
                        Math.min(
                                27,
                                (room - suffixWidth - 3)
                                        * 27f
                                        / Math.max(1, Surface.width(amount, 27, true))));
        title(amount, a + 14, v + 40, room, px, GOOD, true);
        int amountWidth = Surface.width(amount, px, true);
        if (amountWidth + suffixWidth + 2 <= room)
            title(suffix, a + 16 + amountWidth, v + 49, suffixWidth, 11, TEXT, true);
        int y1 = v + 78;
        if (row.missing > 0) {
            int ink = row.shortage() > 0 ? GOLD : GOOD;
            if (row.shortage() == 0)
                Surface.path(ink, 3, a + 16, y1, a + 19, y1 + 3, a + 25, y1 - 4);
            else Surface.round(a + 17, y1 - 3, 6, 6, 3, ink);
            fit(
                    (row.shortage() > 0
                                    ? (Lang.t("base_screen.missing") + " ") + num(row.shortage())
                                    : (Lang.t("base_screen.need") + " ") + num(row.missing))
                            + unit(),
                    a + 32,
                    y1 - 4,
                    room - 14,
                    TEXT);
        } else
            fit(
                    fluids
                            ? Lang.t("base_screen.fluid_in_stock")
                            : Lang.t("base_screen.in_stock_label"),
                    a + 15,
                    y1 - 4,
                    room,
                    DIM);
        if (mx >= a && mx < b && my >= v && my < v + 98)
            tip = row.name + "  ·  " + num(row.available) + unit();
        int start = v + 100;
        Surface.round(a + 11, start, ww - 22, .6f, .3f, 0xff495155);
        String locationCount = Integer.toString(row.places.size());
        int countWidth = Surface.width(locationCount, 12.5f, true);
        int space = ww - (ww > 190 ? 124 : 24) - countWidth - 8;
        String heading = Surface.trim(Lang.t("base_screen.where_to_find_it"), space, 13.2f, true);
        Surface.label(heading, a + 12, start + 12, 13.2f, TEXT, true);
        Surface.label(
                locationCount,
                a + 20 + Surface.width(heading, 13.2f, true),
                start + 13,
                12.5f,
                DIM,
                true);
        boolean over =
                hot(
                        b - 123,
                        start + 3,
                        111,
                        28,
                        () -> {
                            byCount = !byCount;
                            detailScroll = 0;
                        });
        if (ww > 190) {
            right(
                    byCount ? Lang.t("base_screen.by_quantity") : Lang.t("base_screen.by_distance"),
                    b - 27,
                    start + 14,
                    over ? GOOD : DIM);
            chevron(b - 17, start + 18, true, DIM);
        }
        start += 34;
        List<Storage.Box> places = new ArrayList<>(row.places.keySet());
        if (mc.thePlayer != null) places.sort(Comparator.comparingDouble(Storage.Box::distance));
        Storage.Box nearest = places.isEmpty() ? null : places.get(0);
        if (byCount)
            places.sort(
                    Comparator.comparingLong((Storage.Box box) -> row.places.get(box)).reversed());
        int footer = bottom - 26;
        int visible = Math.max(0, (footer - start - 4) / 37);
        detailScroll = View.clamp(detailScroll, 0, Math.max(0, places.size() - visible));
        for (int j = detailScroll; j < Math.min(places.size(), visible + detailScroll); j++) {
            Storage.Box box = places.get(j);
            int line = start + (j - detailScroll) * 37;
            long count = row.places.get(box);
            over = hot(a + 6, line, ww - 12, 37, () -> go(row, box));
            if (over) Surface.round(a + 6, line, ww - 12, 37, 6, 0xff253630);
            else Surface.round(a + 11, line, ww - 22, .55f, .26f, EDGE);
            if (box.meta >= 0
                    && box.block != null
                    && net.minecraft.item.Item.getItemFromBlock(box.block) != null)
                drawLarge(new ItemStack(box.block, 1, box.meta), a + 14, line + 9, 19);
            else if (fluids) drawLarge(row.stack, a + 14, line + 9, 19);
            String dist =
                    !Double.isFinite(box.distance())
                            ? (Lang.t("base_screen.dim") + " ") + box.dim
                            : mc.thePlayer == null
                                    ? ""
                                    : Math.round(Math.sqrt(box.distance()))
                                            + (" " + Lang.t("base_screen.m"));
            String quantity = num(count) + (fluids ? (" " + Lang.t("base_screen.l")) : "");
            String name =
                    Surface.trim(
                            row.labels.getOrDefault(box, box.name),
                            ww - 96 - Draw.width(dist) - Surface.width(quantity, 11, true),
                            11,
                            true);
            Surface.label(name, a + 42, line + 8, 11, TEXT, true);
            text(
                    dist,
                    a + 50 + Surface.width(name, 11, true),
                    line + 9,
                    box == nearest ? GOOD : DIM);
            fit(box.x + ",  " + box.y + ",  " + box.z, a + 42, line + 22, ww - 68, DIM);
            value(quantity, b - 34, line + 14, ww / 3, TEXT, true);
            chevron(b - 20, line + 18, false, over ? GOOD : DIM);
            if (over)
                tip =
                        box.name
                                + "  ·  "
                                + (box.name.equals(row.labels.get(box))
                                        ? row.name
                                        : row.labels.getOrDefault(box, row.name))
                                + ("   " + Lang.t("base_screen.route_for_30_seconds"));
        }
        detailDrawn = true;
        detailBar.layout(b - 5, start, visible * 37, detailScroll, visible, places.size());
        detailBar.draw(mx, my);
        if (places.isEmpty())
            fit(Lang.t("base_screen.no_stock_found"), a + 14, start + 9, ww - 26, DIM);
        boolean pinned = link.pin != null;
        over =
                hot(
                        a + 11,
                        footer,
                        ww - 22,
                        33,
                        () -> {
                            if (pinned) {
                                link.pin = null;
                                Client.overlay.clear();
                            } else if (nearest != null) go(row, nearest);
                        });
        boolean usable = nearest != null || pinned;
        Surface.gradient(
                a + 11,
                footer,
                ww - 22,
                33,
                6,
                usable ? (over ? 0xff82f8db : 0xff5eebc8) : UP,
                usable ? 0xff4bdfb8 : UP);
        String action =
                !pinned && nearest != null && !Double.isFinite(nearest.distance())
                        ? Lang.t("base_screen.show_coordinates")
                        : pinned
                                ? Lang.t("base_screen.clear_route")
                                : nearest != null && nearest.chest
                                        ? Lang.t("base_screen.show_nearest_chest")
                                        : Lang.t("base_screen.show_nearest_location");
        int ink = usable ? 0xff081b18 : DIM;
        int ix = Math.max(a + 16, a + (ww - Surface.width(action, 12.2f, true)) / 2 - 14),
                iy = footer + 16;
        if (usable) {
            Surface.path(
                    ink, 3, ix - 5, iy, ix + 6, iy - 5, ix + 2, iy + 6, ix, iy + 1, ix - 5, iy);
            Surface.path(ink, 4, ix, iy, ix + 4, iy - 3);
        }
        Surface.middle(action, a + 34, footer + 11, ww - 52, 12.2f, ink, true);
    }

    private void drawLarge(ItemStack stack, int a, int b, int size) {
        org.lwjgl.opengl.GL11.glPushMatrix();
        try {
            org.lwjgl.opengl.GL11.glTranslatef(a, b, 0);
            org.lwjgl.opengl.GL11.glScalef(size / 16f, size / 16f, 1);
            item(stack, 0, 0);
        } finally {
            org.lwjgl.opengl.GL11.glPopMatrix();
        }
    }

    private void drawGrid(int a, int b) {
        boolean compact = layout == 0;
        right(
                (fluids ? Lang.t("base_screen.volume_in_liters") : Lang.t("base_screen.item_types"))
                        + "  ·  "
                        + rows.size(),
                b - 8,
                y + 122,
                DIM);
        int cell = compact ? 33 : 51, icon = compact ? 19 : 28;
        int cols = Math.max(2, (b - a) / cell),
                n = Math.max(1, (bottom - top) / cell),
                count = (rows.size() + cols - 1) / cols;
        scroll = View.clamp(scroll, 0, Math.max(0, count - n));
        for (int i = scroll * cols; i < Math.min(rows.size(), (scroll + n) * cols); i++) {
            int u = a + i % cols * (b - a) / cols,
                    v = top + (i / cols - scroll) * cell,
                    ww = (b - a) / cols - 2;
            Row r = rows.get(i);
            boolean pick = r.key.equals(selected);
            boolean over =
                    hot(
                            u,
                            v,
                            ww,
                            cell - 2,
                            () -> {
                                selected = r.key;
                                detailScroll = 0;
                            });
            Surface.round(u, v, ww, cell - 2, 5, pick ? GOOD : over ? BLUE : 0xff323a40);
            Surface.round(
                    u + 1, v + 1, ww - 2, cell - 4, 4, pick ? 0xff213d39 : over ? UP : 0xff23262d);

            drawLarge(r.stack, u + (ww - icon) / 2, v + (compact ? 1 : 4), icon);
            String countText = num(r.available);
            if (Draw.width(countText) > ww - 4)
                countText =
                        r.available >= 1000000000L
                                ? r.available / 1000000000L + "G"
                                : r.available >= 1000000
                                        ? r.available / 1000000 + "M"
                                        : r.available / 1000 + "k";
            center(countText, u, v + cell - 12, ww, pick ? GOOD : TEXT);
            if (r.missing > 0) rect(u + 1, v + cell - 4, ww - 2, 2, r.shortage() > 0 ? GOLD : BLUE);
            if (over)
                tip =
                        r.name
                                + ("   " + Lang.t("base_screen.in_stock_hint") + " ")
                                + num(r.available)
                                + unit()
                                + (r.missing > 0
                                        ? ("   " + Lang.t("base_screen.needed_hint") + " ")
                                                + num(r.missing)
                                        : "");
        }
        bar(b + 6, top, n * cell, scroll, n, count);
    }

    private void bar(int a, int y, int h, int offset, int visible, int all) {
        mainDrawn = true;
        mainBar.layout(a, y, h, offset, visible, all);
        mainBar.draw(mx, my);
    }

    private String coords(Storage.Box b) {
        return b.x
                + "  "
                + b.y
                + "  "
                + b.z
                + (mc.thePlayer != null && mc.thePlayer.dimension == b.dim
                        ? "   ·   "
                                + Math.round(Math.sqrt(b.distance()))
                                + (" " + Lang.t("base_screen.m"))
                        : ("   " + Lang.t("base_screen.dim_hint") + " ") + b.dim);
    }

    private void machineRows() {
        if (machineTarget != null) containers.add(machineTarget);
        String scope = link.scope() + "/";
        for (String rule : Settings.machineExclusions) {
            if (!rule.startsWith(scope)) continue;
            String[] parts = rule.substring(scope.length()).split(":");
            if (parts.length != 4) continue;
            try {
                int dim = Integer.parseInt(parts[0]),
                        bx = Integer.parseInt(parts[1]),
                        by = Integer.parseInt(parts[2]),
                        bz = Integer.parseInt(parts[3]);
                Storage.Box b =
                        mc.thePlayer != null && mc.thePlayer.dimension == dim
                                ? WorkRoute.machineAt(bx, by, bz)
                                : null;
                if (b == null) {
                    b = new Storage.Box();
                    b.dim = dim;
                    b.x = b.x2 = bx;
                    b.y = by;
                    b.z = b.z2 = bz;
                    b.name = Lang.t("base_screen.excluded_machine");
                }
                if (machineTarget == null || !b.key().equals(machineTarget.key()))
                    containers.add(b);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void exclusionTab(int left, int span, String label, int page) {
        boolean over =
                hot(
                        left,
                        y + 84,
                        span,
                        22,
                        () -> {
                            machineList = page == 5;
                            lootList = page == 6;
                            choose(false, false, true);
                        });
        boolean selected = (machineList ? 5 : lootList ? 6 : 4) == page;
        Surface.box(
                left,
                y + 84,
                span,
                22,
                4,
                selected ? ACTIVE : over ? UP : BG,
                selected ? GOOD : EDGE);
        Surface.middle(label, left, y + 91, span, 10.5f, selected ? GOOD : TEXT, selected);
    }

    private void drawExclusions() {
        int bx = x + w - 141, by = y + 84;
        boolean ready = ENABLED.on && mc.theWorld != null && mc.thePlayer != null;
        boolean hover =
                ready
                        && hot(
                                bx,
                                by,
                                128,
                                22,
                                () -> BlockPicker.beginSelection(machineList, lootList));
        Surface.box(
                bx, by, 128, 22, 5, ready ? (hover ? 0xff83efd2 : GOOD) : UP, ready ? GOOD : EDGE);
        Surface.middle(
                Lang.t("base_screen.select_in_world"),
                bx,
                by + 7,
                128,
                10.5f,
                ready ? 0xff0d1b19 : DIM,
                true);
        int span = Math.min(115, (w - 168) / 3);
        exclusionTab(x + 11, span, Lang.t("base_screen.blacklist"), 4);
        exclusionTab(x + 16 + span, span, Lang.t("base_screen.machines"), 5);
        exclusionTab(x + 21 + span * 2, span, Lang.t("loot.tab"), 6);
        Storage.Box aim = machineList ? machineTarget : target;
        fit(
                machineList
                        ? Lang.t("base_screen.click_a_row_to_toggle_routing")
                                + (" " + Lang.t("base_screen.its_contents_stay_searchable"))
                        : lootList
                                ? Lang.t("loot.explain")
                                : Lang.t("base_screen.click_a_row_to_exclude_a"),
                x + 13,
                y + 114,
                w - 26,
                DIM);
        int n = (bottom - top) / 25;
        scroll = View.clamp(scroll, 0, Math.max(0, containers.size() - n));
        for (int i = scroll; i < Math.min(containers.size(), scroll + n); i++) {
            Storage.Box box = containers.get(i);
            boolean off = machineList ? Settings.machineIgnored(box) : Settings.ignored(box);
            boolean marked = lootList && Settings.isLoot(box);
            int v = top + (i - scroll) * 25;
            boolean over =
                    hot(
                            x + 10,
                            v,
                            w - 20,
                            23,
                            () -> {
                                if (machineList) Settings.excludeMachine(box, !off);
                                else if (lootList) Settings.setLoot(box, !marked);
                                else Settings.exclude(box);
                                rebuild();
                            });
            rect(x + 10, v, w - 20, 23, over ? UP : marked ? ACTIVE : BG);
            int accent = lootList ? (marked ? GOOD : off ? BAD : DIM) : off ? BAD : GOOD;
            rect(x + 10, v, 2, 23, accent);
            fit(
                    (aim != null && aim.key().equals(box.key())
                                    ? (Lang.t("base_screen.target") + " ")
                                    : "")
                            + box.name,
                    x + 19,
                    v + 8,
                    w / 2 - 22,
                    TEXT);
            fit(coords(box), x + w / 2, v + 8, w / 2 - 115, DIM);
            right(
                    marked
                            ? Lang.t("loot.marked")
                            : off
                                    ? Lang.t("base_screen.excluded")
                                    : lootList
                                            ? Lang.t("loot.ordinary")
                                            : Lang.t("base_screen.included"),
                    x + w - 20,
                    v + 8,
                    accent);
        }
        if (containers.isEmpty())
            fit(
                    machineList
                            ? Lang.t("base_screen.choose_select_in_world_and_point")
                            : Lang.t("base_screen.choose_select_in_world_and_point_label"),
                    x + 18,
                    top + 15,
                    w - 36,
                    DIM);
        bar(x + w - 10, top, n * 25, scroll, n, containers.size());
    }

    protected void mouseClicked(int a, int b, int key) {
        if (key == 0 && (mainBar.press(a, b) || detailBar.press(a, b))) {
            field.setFocused(false);
            mouseClickMove(a, b, 0, 0);
            return;
        }
        if (!exclusions) {
            field.mouseClicked(a, b, key);
            if (b >= y + 83
                    && b < y + 109
                    && a >= x + 11
                    && a < split - 104 - Math.min(112, (split - x - 23) / 3)) {
                field.setFocused(true);
                if (key == 1) {
                    field.setText("");
                    scroll = 0;
                    filter();
                }
            }
            if (key == 1 && b >= y + 83 && b < y + 108 && a >= split - 85 && a < split - 13) {
                layout = 2 - (a - split + 85) / 24;
                scroll = 0;
                Settings.defaultLayout(layout);
            }
        }
        if (key == 0)
            for (Panel.Hit hit : hits)
                if (hit.rect.has(a, b)) {
                    hit.action.run();
                    return;
                }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long time) {
        if (button != 0) return;
        if (mainBar.active()) scroll = mainBar.move(y);
        if (detailBar.active()) detailScroll = detailBar.move(y);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (button == 0) {
            mouseClickMove(x, y, button, 0);
            mainBar.release();
            detailBar.release();
        }
        super.mouseMovedOrUp(x, y, button);
    }

    public void handleMouseInput() {
        super.handleMouseInput();
        if (mainBar.active() || detailBar.active()) return;
        int d = -Integer.signum(Mouse.getEventDWheel());
        if (!exclusions && mx >= split) detailScroll += d;
        else scroll += d * 2;
    }

    private void back() {
        Options.back(parent);
    }

    protected void keyTyped(char ch, int code) {
        if (code == Keyboard.KEY_ESCAPE) {
            back();
            return;
        }
        if (!exclusions && code == Keyboard.KEY_RETURN) {
            nearest();
            return;
        }
        if (!exclusions && field.textboxKeyTyped(ch, code)) {
            scroll = detailScroll = 0;
            filter();
        }
    }
}
