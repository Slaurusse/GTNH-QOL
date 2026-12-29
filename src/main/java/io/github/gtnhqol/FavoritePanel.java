package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.FavoriteLibrary.*;
import static io.github.gtnhqol.Settings.Flag.FAVORITE_RECIPES;

import codechicken.nei.LayoutManager;

import io.github.gtnhqol.Favorites.Entry;

import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;

import java.util.*;

/** In-container controls for the local recipe book. All dimensions use scaled GUI pixels. */
final class FavoritePanel {
    enum Page {
        LIST,
        ENTRY,
        CATEGORY,
        CREATE,
        RENAME,
        DELETE,
        SAVE,
        NAME,
        ARCHIVE,
        REPLACE
    }

    private final Panel ui;
    private final Map<View.Rect, Entry> rows = new LinkedHashMap<>();
    private View.Rect selector;
    CategoryPicker picker;
    FavoriteLibrary library;
    List<Entry> shown = Collections.emptyList();
    String category = ALL;
    Page page = Page.LIST;
    int firstRowTop;
    private int listScroll;
    private Entry selected, dragging, edited;
    private String query = "", error;
    private GuiTextField input;
    private View.Rect box;

    FavoritePanel(Panel ui) {
        this.ui = ui;
    }

    void leave() {
        input = null;
        selected = null;
        library = null;
        query = "";
        shown = Collections.emptyList();
        reset();
    }

    private void reset() {
        box = null;
        dragging = null;
        error = null;
        rows.clear();
        selector = null;
        picker = null;
        ui.hits.clear();
        ui.targets.clear();
    }

    void open() {
        library = new FavoriteLibrary();
        if (!NONE.equals(category) && !library.categories.contains(category)) category = ALL;
        listScroll = 0;
        page = Page.LIST;
        change(Page.LIST);
    }

    private void change(Page next) {
        if (page == Page.LIST) listScroll = ui.scroll;
        reset();
        page = next;
        ui.scroll = next == Page.LIST ? listScroll : 0;
        input = null;
        switch (next) {
            case LIST:
                field(query, 64, false);
                filter();
                break;
            case CREATE:
                field("", 32, true);
                break;
            case RENAME:
                field(category, 32, true);
                break;
            case NAME:
                field(selected.name, 52, true);
                break;
            case SAVE:
                Plan.Step goal = Client.plan.goal();
                field(Plan.label(goal.output.itemStack) + " ×" + goal.want, 52, true);
                break;
            default:
                break;
        }
    }

    private void field(String initial, int max, boolean focused) {
        input = new GuiTextField(Client.mc.fontRenderer, 0, 0, Math.max(100, ui.w - 50), 10);
        input.setEnableBackgroundDrawing(false);
        input.setMaxStringLength(max);
        input.setTextColor(TEXT);
        input.setText(initial);
        if (focused) {
            focus();
            input.setSelectionPos(0);
        }
    }

    private void focus() {
        LayoutManager.setInputFocused(null);
        input.setFocused(true);
    }

    void blur() {
        if (input != null) input.setFocused(false);
        if (picker != null) dismissPicker();
    }

    boolean typing() {
        return picker != null || input != null && input.isFocused();
    }

    boolean back() {
        if (dragging != null) dragging = null;
        else if (page != Page.LIST) change(Page.LIST);
        else if (typing()) blur();
        else return false;
        return true;
    }

    void type(char c, int code) {
        if (picker != null) {
            picker.type(c, code);
            return;
        }
        if (code == Keyboard.KEY_ESCAPE) {
            back();
            return;
        }
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            if (page == Page.LIST) blur();
            else submit();
            return;
        }
        error = null;
        if (input.textboxKeyTyped(c, code) && page == Page.LIST && !input.getText().equals(query)) {
            query = input.getText();
            ui.scroll = 0;
            filter();
        }
    }

    private void filter() {
        shown = library.filter(category, query);
        rows.clear();
        ui.hits.clear();
        ui.targets.clear();
    }

    String title() {
        return page == Page.LIST
                ? (Lang.t("favorite_panel.plans") + "  ")
                        + shown.size()
                        + " / "
                        + library.entries.size()
                : Lang.t("client.favorites");
    }

    private void select(String tab) {
        category = tab;
        ui.scroll = 0;
        filter();
    }

    private void submit() {
        String name = input.getText().trim();
        if (name.isEmpty()) {
            error = Lang.t("favorite_panel.enter_a_name");
            focus();
            return;
        }
        try {
            switch (page) {
                case CREATE:
                case RENAME:
                    category = library.name(page == Page.RENAME ? category : null, name);
                    query = "";
                    break;
                case NAME:
                    Favorites.rename(selected, name);
                    library = new FavoriteLibrary();
                    query = "";
                    break;
                case SAVE:
                    Entry saved = Favorites.save(Client.plan, name);
                    // The plan is already safe on disk if writing the category fails.
                    try {
                        if (!ALL.equals(category) && !NONE.equals(category))
                            library.assign(saved, category);
                    } finally {
                        ui.show(Panel.Tab.FAVORITES);
                    }
                    Client.message(Lang.t("favorite_panel.plan_saved"));
                    return;
                default:
                    return;
            }
            listScroll = 0;
            change(Page.LIST);
        } catch (IllegalArgumentException ex) {
            if (page == Page.LIST) throw ex;
            error = ex.getMessage();
            if (page == Page.CREATE || page == Page.RENAME) {
                library = new FavoriteLibrary();
            }
            focus();
        }
    }

    boolean click(int x, int y, int button) {
        if (picker != null) {
            picker.click(x, y, button);
            return true;
        }
        if (dragging != null) {
            if (button == 1) dragging = null;
            return true;
        }
        if (input != null && box != null && box.has(x, y)) {
            focus();
            if (button == 1 && page == Page.LIST) clearQuery();
            else if (button == 0)
                input.mouseClicked(
                        View.clamp(x, input.xPosition, input.xPosition + input.width - 1),
                        input.yPosition,
                        0);
            return true;
        }
        blur();
        if (button != 1) return false;
        if (page != Page.LIST) return back();
        if (selector != null && selector.has(x, y)) {
            manage();
            return true;
        }
        for (Map.Entry<View.Rect, Entry> row : rows.entrySet())
            if (row.getKey().has(x, y)) {
                menu(row.getValue());
                return true;
            }
        return false;
    }

    private void menu(Entry entry) {
        selected = entry;
        change(Page.ENTRY);
    }

    private void clearQuery() {
        input.setText("");
        query = "";
        ui.scroll = 0;
        filter();
        focus();
    }

    private void textBox(int x, int y, int w, String placeholder) {
        box = new View.Rect(x, y, w, 19);
        rect(x, y, w, 19, CANVAS);
        rect(x, y + 18, w, 1, typing() ? GOOD : EDGE);
        input.xPosition = x + 5;
        input.yPosition = y + 5;
        input.width = w - 10;
        if (!input.isFocused() && input.getText().isEmpty())
            fit(placeholder, x + 5, y + 5, w - 10, DIM);
        else input.drawTextBox();
    }

    int draw(Plan plan, int top) {
        rows.clear();

        int x = ui.x + 5, w = ui.w - 12;
        if (page != Page.LIST) {
            actions(plan, x, top, w);
            return top + 23;
        }
        if (plan != null && plan.goal() != null) {
            if (edited != null) top = editButtons(plan, top);
            else {
                ui.button(
                        x,
                        top,
                        w,
                        19,
                        Lang.t("favorite_panel.save_current_plan"),
                        true,
                        () -> change(Page.SAVE));
                top += 23;
            }
        }
        drawSelector(x, top, w);
        top += 22;
        textBox(
                x,
                top,
                w - 22,
                ALL.equals(category)
                        ? Lang.t("favorite_panel.search_all_plans")
                        : (Lang.t("favorite_panel.search") + " ") + CategoryPicker.label(category));
        ui.button(x + w - 20, top, 20, 19, "×", false, this::clearQuery);
        top += 22;
        fit(Lang.t("favorite_panel.left_click_open_right_click_edit"), x + 3, top + 2, w - 5, DIM);
        firstRowTop = top + 15;
        if (shown.isEmpty()) {
            if (!query.isEmpty()) {
                ui.note(Lang.t("favorite_panel.no_matches"), DIM);
                if (!ALL.equals(category))
                    action(Lang.t("favorite_panel.search_all_categories"), () -> select(ALL));
            } else if (library.entries.isEmpty()) {
                ui.note(Lang.t("favorite_panel.import_a_group_from_the_left"), DIM);
                ui.note(Lang.t("favorite_panel.then_save_the_plan_here"), DIM);
            } else {
                ui.note(Lang.t("favorite_panel.no_plans_in_this_category_yet"), DIM);
                ui.note(Lang.t("favorite_panel.right_click_a_plan_under_all"), DIM);
                action(Lang.t("favorite_panel.open_all_plans"), () -> select(ALL));
            }
        }
        for (Entry entry : shown) ui.row(33, t -> row(entry, t));
        return firstRowTop;
    }

    private void showPicker(Entry moving, boolean manage) {
        blur();
        picker = new CategoryPicker(this, moving, manage);
    }

    void dismissPicker() {
        picker = null;
        ui.hits.clear();
        ui.targets.clear();
    }

    void chooseCategory(String label, Entry moving, boolean manage) {
        dismissPicker();
        if (moving != null) {
            try {
                library.assign(moving, label);
            } catch (IllegalArgumentException ex) {
                open();
                throw ex;
            }
        }
        select(label);
        if (manage) change(Page.CATEGORY);
    }

    private void manage() {
        if (library.categories.isEmpty()) change(Page.CREATE);
        else if (library.categories.contains(category)) change(Page.CATEGORY);
        else showPicker(null, true);
    }

    private void drawSelector(int x, int y, int w) {
        selector = new View.Rect(x, y, w - 44, 19);
        boolean hover = ui.hit(x, y, w - 44, 19, () -> showPicker(null, false));
        boolean highlight = picker != null || hover && dragging != null;
        rect(x, y, w - 44, 19, highlight ? ACTIVE : hover ? 0xff454b55 : UP);
        String label = picker != null ? picker.title() : CategoryPicker.label(category);
        fit(label, x + 6, y + 5, w - 72, highlight ? GOOD : TEXT);
        for (int i = 0; i < 4; i++)
            rect(
                    x + w - 59 + i,
                    y + (picker == null ? 8 + i : 11 - i),
                    7 - i * 2,
                    1,
                    highlight ? GOOD : DIM);
        if (hover && width(label) > w - 72) ui.hint = label;
        ui.button(x + w - 42, y, 20, 19, "+", false, () -> change(Page.CREATE));
        if (ui.hit(x + w - 42, y, 20, 19, null)) ui.hint = Lang.t("favorite_panel.create_category");
        ui.button(x + w - 20, y, 20, 19, "...", false, this::manage);
        if (ui.hit(x + w - 20, y, 20, 19, null))
            ui.hint = Lang.t("category_picker.manage_categories");
    }

    private void row(Entry entry, int top) {
        int x = ui.x + 5, w = ui.w - 12;
        View.Rect area = new View.Rect(x, top, w, 31);
        rows.put(area, entry);
        boolean over = area.has(ui.mx, ui.my);
        rect(x, top, w - 78, 31, entry == dragging ? CANVAS : over ? ACTIVE : UP);
        boolean grip = ui.hit(x, top, 14, 31, () -> dragging = entry);
        for (int i = 0; i < 3; i++) rect(x + 4, top + 11 + i * 3, 7, 1, grip ? GOOD : DIM);
        if (grip) ui.hint = Lang.t("favorite_panel.drag_to_a_row_or_the");
        ui.hit(x + 14, top, w - 92, 31, () -> ui.restore(entry, false));
        ui.stack(entry.icon, x + 16, top + 7, entry.count);
        int nameWidth = w - 121;
        fit(entry.name, x + 38, top + 5, nameWidth, TEXT);
        String group = library.group(entry);
        String details = (Lang.t("favorite_panel.recipes") + " ") + entry.recipes;
        if (ALL.equals(category) && !NONE.equals(group)) {
            int space = Math.min(nameWidth / 2, width(group));
            fit(group, x + 38, top + 18, space, BLUE);
            fit(details, x + 46 + space, top + 18, nameWidth - space - 8, DIM);
        } else fit(details, x + 38, top + 18, nameWidth, DIM);
        if (ui.hit(x + 38, top, nameWidth, 31, null) && width(entry.name) > nameWidth)
            ui.hint = entry.name;
        ui.button(
                x + w - 76,
                top,
                23,
                31,
                "×1",
                entry.preferred && FAVORITE_RECIPES.on,
                () -> {
                    FavoriteRecipes.prefer(entry);
                    if (!FAVORITE_RECIPES.on) FAVORITE_RECIPES.toggle();
                    else Client.changed(FAVORITE_RECIPES);
                    Client.message((Lang.t("favorite_panel.use_as_1_recipe") + " ") + entry.name);
                });
        if (ui.hit(x + w - 76, top, 23, 31, null))
            ui.hint = Lang.t("favorite_panel.reuse_in_other_plans_across_all");
        ui.button(x + w - 51, top, 28, 31, "NEI", false, () -> ui.restore(entry, true));
        ui.button(x + w - 21, top, 21, 31, "...", false, () -> menu(entry));
        if (ui.hit(x + w - 21, top, 21, 31, null))
            ui.hint = Lang.t("favorite_panel.edit_move_or_archive");
        if (dragging != null && dragging != entry && over)
            rect(x, top + (ui.my < top + 16 ? 0 : 30), w, 1, GOOD);
    }

    void drawOverlay() {
        if (picker != null && selector != null) picker.draw(ui, selector);
        else if (dragging != null)
            ui.hint =
                    selector != null && selector.has(ui.mx, ui.my)
                            ? Lang.t("favorite_panel.release_to_select_a_category")
                            : dragging.name + (" " + Lang.t("favorite_panel.row_or_category"));
    }

    void drop(int x, int y) {
        if (dragging == null) return;
        Entry source = dragging;
        dragging = null;
        if (selector != null && selector.has(x, y)) {
            showPicker(source, false);
            return;
        }
        try {
            for (Map.Entry<View.Rect, Entry> row : rows.entrySet())
                if (row.getKey().has(x, y)) {
                    library.move(source, row.getValue(), y >= row.getKey().y + 16);
                    filter();
                    return;
                }
        } catch (IllegalArgumentException ex) {
            open();
            throw ex;
        }
    }

    private void action(String name, Runnable run) {
        ui.row(24, y -> ui.button(ui.x + 6, y, ui.w - 13, 21, name, false, run));
    }

    private void actions(Plan plan, int x, int top, int w) {
        ui.button(x, top, 54, 19, Lang.t("favorite_panel.back"), false, () -> change(Page.LIST));
        String title;
        switch (page) {
            case CREATE:
                title = Lang.t("favorite_panel.new_category");
                break;
            case RENAME:
                title = Lang.t("favorite_panel.category_name");
                break;
            case CATEGORY:
                title = Lang.t("favorite_panel.categories");
                break;
            case DELETE:
                title = Lang.t("favorite_panel.delete_category");
                break;
            case NAME:
                title = Lang.t("favorite_panel.plan_name");
                break;
            case SAVE:
                title = Lang.t("favorite_panel.save_new_plan");
                break;
            case ARCHIVE:
                title = Lang.t("favorite_panel.archive_plan");
                break;
            case REPLACE:
                title = Lang.t("favorite_panel.replace_recipe");
                break;
            default:
                title = Lang.t("favorite_panel.plan_actions");
        }
        fit(title, x + 61, top + 5, w - 64, BLUE);
        if (input != null) {
            ui.row(25, y -> textBox(x, y, w, Lang.t("favorite_panel.enter_a_name")));
            ui.row(
                    24,
                    y -> {
                        int half = (w - 2) / 2;
                        ui.button(
                                x,
                                y,
                                half,
                                21,
                                page == Page.CREATE
                                        ? Lang.t("favorite_panel.create")
                                        : Lang.t("favorite_panel.save"),
                                true,
                                this::submit);
                        ui.button(
                                x + half + 2,
                                y,
                                half,
                                21,
                                Lang.t("favorite_panel.cancel"),
                                false,
                                () -> change(Page.LIST));
                    });
            ui.note(
                    error == null ? Lang.t("favorite_panel.enter_save_esc_cancel") : error,
                    error == null ? DIM : BAD);
            return;
        }
        if (page == Page.CATEGORY) {
            if (library.categories.contains(category)) {
                ui.heading(category);
                action(Lang.t("favorite_panel.rename"), () -> change(Page.RENAME));
                action(Lang.t("favorite_panel.delete_category_label"), () -> change(Page.DELETE));
            }
            action(Lang.t("favorite_panel.create_category_label"), () -> change(Page.CREATE));
            action(
                    Lang.t("favorite_panel.manage_another_category"),
                    () -> {
                        change(Page.LIST);
                        showPicker(null, true);
                    });
            return;
        }
        if (page == Page.DELETE) {
            ui.heading(category);
            ui.note(
                    (Lang.t("favorite_panel.plans_in_category") + " ")
                            + library.filter(category, "").size(),
                    DIM);
            ui.note(Lang.t("favorite_panel.all_will_move_to_uncategorized"), TEXT);
            ui.row(12, t -> {});
            confirm(
                    Lang.t("favorite_panel.delete"),
                    () -> {
                        String old = category;
                        category = ALL;
                        try {
                            library.remove(old);
                        } finally {
                            open();
                        }
                    });
            return;
        }
        ui.row(
                31,
                y -> {
                    rect(x, y, w, 28, UP);
                    ui.stack(selected.icon, x + 5, y + 5, selected.count);
                    fit(selected.name, x + 30, y + 4, w - 35, TEXT);
                    fit(
                            CategoryPicker.label(library.group(selected)),
                            x + 30,
                            y + 16,
                            w - 35,
                            BLUE);
                    if (ui.hit(x + 30, y, w - 30, 28, null)) ui.hint = selected.name;
                });
        switch (page) {
            case ENTRY:
                action(
                        Lang.t("favorite_panel.edit_recipe"),
                        () -> {
                            Entry original = selected;
                            ui.restore(original, false);
                            edited = original;
                        });
                action(Lang.t("favorite_panel.rename"), () -> change(Page.NAME));
                action(
                        Lang.t("favorite_panel.move_to_category"),
                        () -> {
                            Entry moving = selected;
                            change(Page.LIST);
                            showPicker(moving, false);
                        });
                if (plan != null
                        && plan.goal() != null
                        && Plan.same(selected.icon, plan.goal().output.itemStack))
                    action(
                            Lang.t("favorite_panel.replace_with_current_plan"),
                            () -> change(Page.REPLACE));
                action(Lang.t("favorite_panel.archive"), () -> change(Page.ARCHIVE));
                break;
            case ARCHIVE:
                ui.note(Lang.t("favorite_panel.the_plan_file_will_get_a"), DIM);
                confirm(
                        Lang.t("favorite_panel.archive_label"),
                        () -> {
                            boolean preferred = selected.preferred;
                            Favorites.archive(selected);
                            if (edited != null && edited.id.equals(selected.id)) stopEdit();
                            ui.show(Panel.Tab.FAVORITES);
                            if (preferred && FAVORITE_RECIPES.on) Client.changed(FAVORITE_RECIPES);
                        });
                break;
            case REPLACE:
                ui.note(Lang.t("favorite_panel.save_the_current_chain_here"), TEXT);
                ui.note(Lang.t("favorite_panel.the_previous_version_stays_in_previous"), DIM);
                confirm(Lang.t("favorite_panel.replace"), () -> saveEdit(selected, Client.plan));
                break;
            default:
                break;
        }
    }

    private void confirm(String label, Runnable yes) {
        ui.row(
                25,
                y -> {
                    int half = (ui.w - 15) / 2;
                    ui.button(
                            ui.x + 6,
                            y,
                            half,
                            21,
                            Lang.t("favorite_panel.cancel"),
                            true,
                            () -> change(Page.LIST));
                    ui.button(ui.x + 8 + half, y, half, 21, label, false, yes);
                });
    }

    void stopEdit() {
        edited = null;
    }

    private void saveEdit(Entry entry, Plan plan) {
        if (plan == null || plan != Client.plan) return;
        Favorites.update(entry, plan);
        stopEdit();
        ui.show(Panel.Tab.FAVORITES);
        Client.message(Lang.t("favorite_panel.recipe_updated"));
    }

    int editButtons(Plan plan, int top) {
        if (edited == null || plan == null) return top;
        ui.button(
                ui.x + 5,
                top,
                ui.w - 78,
                19,
                Lang.t("favorite_panel.save_changes"),
                true,
                () -> saveEdit(edited, plan));
        ui.button(
                ui.x + ui.w - 70,
                top,
                63,
                19,
                Lang.t("favorite_panel.cancel"),
                false,
                () -> {
                    ui.restore(edited, false);
                    ui.show(Panel.Tab.FAVORITES);
                });
        return top + 23;
    }
}
