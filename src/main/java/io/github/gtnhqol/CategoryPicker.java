package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.FavoriteLibrary.*;

import codechicken.nei.LayoutManager;

import io.github.gtnhqol.Favorites.Entry;

import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;

import java.util.*;

/** Search inside the drop-down without replacing the recipe query or scrolling the background. */
final class CategoryPicker {
    private static final int ROW = 19, HEADER = 26;
    private final FavoritePanel book;
    private final Entry moving;
    private final boolean manage;
    private final String current;
    private final List<String> options = new ArrayList<>(), matches = new ArrayList<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private final GuiTextField search;
    private int x, y, w, capacity = 1, first, caret;

    CategoryPicker(FavoritePanel book, Entry moving, boolean manage) {
        this.book = book;
        this.moving = moving;
        this.manage = manage;
        FavoriteLibrary data = book.library;
        current = moving == null ? book.category : data.group(moving);
        if (!manage) {
            if (moving == null) options.add(ALL);
            options.add(NONE);
        }
        options.addAll(data.categories);
        for (Entry entry : data.entries) counts.merge(data.group(entry), 1, Integer::sum);
        counts.put(ALL, data.entries.size());
        LayoutManager.setInputFocused(null);
        search = new GuiTextField(Client.mc.fontRenderer, 0, 0, 180, 10);
        search.setEnableBackgroundDrawing(false);
        search.setTextColor(TEXT);
        search.setMaxStringLength(32);
        search.setFocused(true);
        filter();
        caret = Math.max(0, matches.indexOf(current));
    }

    static String label(String name) {
        if (NONE.equals(name)) return Lang.t("favorite_library.uncategorized");
        return ALL.equals(name) ? Lang.t("category_picker.all_categories") : name;
    }

    String title() {
        if (moving != null) return (Lang.t("category_picker.move") + " ") + moving.name;
        if (manage) return Lang.t("category_picker.manage_categories");
        return label(book.category);
    }

    private void filter() {
        matches.clear();
        String[] parts = normalize(search.getText()).split("\\s+");
        outer:
        for (String name : options) {
            String text = normalize(label(name));
            for (String part : parts) if (!text.contains(part)) continue outer;
            matches.add(name);
        }
        first = caret = 0;
    }

    private void reveal() {
        first = View.clamp(first, Math.max(0, caret - capacity + 1), caret);
        first = View.clamp(first, 0, Math.max(0, matches.size() - capacity));
    }

    void scroll(int delta) {
        int next =
                View.clamp(
                        first - Integer.signum(delta) * 3,
                        0,
                        Math.max(0, matches.size() - capacity));
        caret = View.clamp(caret + next - first, 0, Math.max(0, matches.size() - 1));
        first = next;
    }

    void type(char c, int code) {
        switch (code) {
            case Keyboard.KEY_ESCAPE:
                book.dismissPicker();
                return;
            case Keyboard.KEY_RETURN:
            case Keyboard.KEY_NUMPADENTER:
                choose(caret, false);
                return;
            case Keyboard.KEY_UP:
                caret--;
                break;
            case Keyboard.KEY_DOWN:
                caret++;
                break;
            case Keyboard.KEY_PRIOR:
                caret -= capacity;
                break;
            case Keyboard.KEY_NEXT:
                caret += capacity;
                break;
            default:
                String before = search.getText();
                search.textboxKeyTyped(c, code);
                if (!before.equals(search.getText())) filter();
                return;
        }
        caret = View.clamp(caret, 0, Math.max(0, matches.size() - 1));
        reveal();
    }

    private boolean editable(String s) {
        return moving == null && !ALL.equals(s) && !NONE.equals(s);
    }

    private void choose(int index, boolean edit) {
        if (index < 0 || index >= matches.size()) return;
        String name = matches.get(index);
        book.chooseCategory(name, moving, manage || edit && editable(name));
    }

    void click(int a, int b, int button) {
        if (a < x || a >= x + w || b < y || b >= y + HEADER + capacity * ROW + 2) {
            book.dismissPicker();
            return;
        }
        if (b < y + HEADER) {
            if (button == 1 || a >= x + w - 24) {
                search.setText("");
                filter();
            } else if (button == 0)
                search.mouseClicked(
                        View.clamp(a, search.xPosition, search.xPosition + search.width - 1),
                        search.yPosition,
                        0);
            return;
        }
        int index = first + (b - y - HEADER) / ROW;
        if (index >= matches.size() || index >= first + capacity) return;
        if (button == 1 && !editable(matches.get(index))) {
            book.dismissPicker();
            return;
        }
        if (button == 0 || button == 1) choose(index, button == 1 || a >= x + w - 29);
    }

    void draw(Panel ui, View.Rect anchor) {
        ui.hint = null;
        ui.hits.clear();
        ui.targets.clear();
        x = anchor.x;
        y = anchor.y + anchor.h + 1;
        w = ui.w - 12;
        int max = Math.max(1, (ui.y + ui.h - 51 - y - HEADER) / ROW);
        capacity = Math.max(1, Math.min(matches.size(), Math.min(9, max)));
        reveal();
        int h = HEADER + ROW * capacity + 2;
        rect(ui.x + 1, y, ui.w - 2, ui.y + ui.h - y - 1, 0x990c1014);
        card(x, y, w, h, BG);
        rect(x + 3, y + 3, w - 27, 19, CANVAS);
        rect(x + 3, y + 21, w - 27, 1, GOOD);
        search.xPosition = x + 8;
        search.yPosition = y + 8;
        search.width = w - 38;
        search.drawTextBox();
        if (search.getText().isEmpty())
            fit(Lang.t("category_picker.search_categories"), x + 12, y + 8, w - 44, DIM);
        rect(x + w - 22, y + 3, 19, 19, UP);
        center("×", x + w - 22, y + 8, 19, TEXT);
        if (matches.isEmpty()) {
            fit(Lang.t("category_picker.no_categories_found"), x + 9, y + HEADER + 5, w - 16, DIM);
            return;
        }
        for (int i = 0; i < capacity; i++) {
            int top = y + HEADER + i * ROW;
            String name = matches.get(first + i);
            boolean over = ui.mx >= x + 3 && ui.mx < x + w - 4 && ui.my >= top && ui.my < top + ROW;
            boolean active = current.equals(name);
            boolean cursor = first + i == caret;
            rect(
                    x + 3,
                    top,
                    w - 9,
                    ROW - 1,
                    over ? 0xff454b55 : cursor ? 0xff334452 : active ? ACTIVE : UP);
            if (cursor) rect(x + 3, top, 2, ROW - 1, BLUE);
            String title = label(name), count = Integer.toString(counts.getOrDefault(name, 0));
            int space = w - 50 - width(count);
            fit(title, x + 10, top + 5, space, active ? GOOD : TEXT);
            right(count, x + w - 35, top + 5, DIM);
            if (editable(name) && !manage) center("...", x + w - 29, top + 4, 22, TEXT);
            if (over && width(title) > space) ui.hint = title;
            if (over && ui.mx >= x + w - 29 && editable(name) && !manage)
                ui.hint = Lang.t("category_picker.rename_or_delete");
        }
        if (matches.size() > capacity) {
            int track = capacity * ROW - 1, thumb = Math.max(8, track * capacity / matches.size());
            rect(x + w - 4, y + HEADER, 2, track, CANVAS);
            rect(
                    x + w - 4,
                    y + HEADER + (track - thumb) * first / (matches.size() - capacity),
                    2,
                    thumb,
                    GOOD);
        }
    }
}
