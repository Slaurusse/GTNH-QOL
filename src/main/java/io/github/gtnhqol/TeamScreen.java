package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;

import io.github.gtnhqol.bridge.Roster;
import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.*;

final class TeamScreen extends GuiScreen {
    private static final int ROW = 38;
    private final GuiScreen parent;
    private final BaseLink link = BaseLink.INSTANCE;
    private final List<Panel.Hit> hits = new ArrayList<>();
    private int x, y, w, h, visible, scroll, age;
    private String filter = "";
    private Roster last;
    private boolean focused;
    private int online;
    private final ScrollHandle scrollBar = new ScrollHandle();

    TeamScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        w = Math.min(524, width - 18);
        scrollBar.hide();
        visible = View.clamp((height - 153) / ROW, 1, 7);
        h = 137 + visible * ROW;
        x = (width - w) / 2;
        y = (height - h) / 2;
        Keyboard.enableRepeatEvents(true);
        refresh();
    }

    private void refresh() {
        age = 0;
        last = null;
        link.forgetRoster();
        link.requestRoster();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        hits.clear();
        last = null;
        link.forgetRoster();
    }

    @Override
    public void updateScreen() {
        if (!link.teamAvailable()) {
            link.forgetRoster();
            Options.back(parent);
            return;
        }
        if (!link.hasTeam()) {
            last = null;
            age = 0;
            return;
        }
        if (last != link.roster) {
            last = link.roster;
            age = 0;
        }
        if (++age == 100) link.requestRoster();
        if (link.roster == null && (age == 40 || age == 140)) link.retryRoster();
        if (age >= 220) {
            age = 0;
            link.requestRoster();
        }
    }

    List<String> filtered(Roster data) {
        List<String> names = new ArrayList<>();
        online = 0;
        if (data != null)
            for (Map.Entry<String, Boolean> e : data.people.entrySet()) {
                if (e.getValue()) online++;
                if (e.getKey().toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)))
                    names.add(e.getKey());
            }
        // Packet rows are alphabetic. Stable sorting preserves that order within each group.
        if (data != null) names.sort(Comparator.comparing(n -> !data.people.get(n)));
        return names;
    }

    private void open(Roster data, String nick) {
        if (!link.teamAvailable()
                || !link.hasTeam()
                || data != link.roster
                || data == null
                || data.state != Roster.OK
                || !data.people.containsKey(nick)
                || !Roster.valid(nick)) return;
        mc.displayGuiScreen(null);
        mc.thePlayer.sendChatMessage("/afinv " + nick);
    }

    @Override
    public void drawScreen(int mx, int my, float partial) {
        if (!link.teamAvailable()) {
            hits.clear();
            return;
        }
        render(mx, my, link.roster);
    }

    void render(int mx, int my, Roster data) {
        hits.clear();
        List<String> names = filtered(data);
        scroll = View.clamp(scroll, 0, Math.max(0, names.size() - visible));
        begin();
        try {
            rect(0, 0, width, height, 0xc80a0e12);
            card(x, y, w, h, CANVAS);
            Surface.round(x + 1, y + 1, w - 2, 39, 8, BG);
            int right = x + w - 14;
            Surface.label(Lang.t("options.team"), x + 16, y + 12, 16, TEXT, true);
            if (w > 360 && data != null && data.state == Roster.OK) {
                Surface.round(x + 113, y + 18, 6, 6, 3, GOOD);
                Draw.text(
                        (Lang.t("team_screen.online") + "  ") + online + " / " + data.people.size(),
                        x + 127,
                        y + 16,
                        DIM);
            }
            View.Rect back = new View.Rect(right - 65, y + 8, 65, 24);
            Surface.box(
                    back.x,
                    back.y,
                    65,
                    24,
                    5,
                    back.has(mx, my) ? ACTIVE : UP,
                    back.has(mx, my) ? GOOD : EDGE);
            Surface.middle(Lang.t("team_screen.back"), back.x, y + 15, 65, 11, TEXT, true);
            hits.add(new Panel.Hit(back, () -> Options.back(parent)));
            View.Rect input = new View.Rect(x + 14, y + 50, w - 116, 26);
            Surface.box(input.x, input.y, input.w, 26, 6, BG, focused ? GOOD : EDGE);
            Surface.box(input.x + 10, input.y + 7, 10, 10, 5, BG, focused ? GOOD : DIM);
            Surface.path(
                    focused ? GOOD : DIM,
                    1.8f,
                    input.x + 18,
                    input.y + 15,
                    input.x + 22,
                    input.y + 19);
            String query =
                    filter.isEmpty() && !focused
                            ? Lang.t("team_screen.search_players")
                            : filter
                                    + (focused && System.currentTimeMillis() / 500 % 2 == 0
                                            ? "|"
                                            : "");
            fit(query, input.x + 30, input.y + 8, input.w - 38, filter.isEmpty() ? DIM : TEXT);
            View.Rect update = new View.Rect(right - 82, y + 50, 82, 26);
            Surface.box(
                    update.x,
                    update.y,
                    82,
                    26,
                    6,
                    update.has(mx, my) ? ACTIVE : BG,
                    update.has(mx, my) ? GOOD : EDGE);
            Surface.middle(Lang.t("base_screen.refresh"), update.x, y + 58, 82, 11, TEXT, true);
            hits.add(new Panel.Hit(update, this::refresh));
            int stateX = x + w * 48 / 100;
            text(Lang.t("team_screen.teammate"), x + 20, y + 89, DIM);
            if (w > 350) text(Lang.t("team_screen.status"), stateX, y + 89, DIM);
            rect(x + 14, y + 104, w - 28, 1, EDGE);
            for (int i = 0; i < visible && scroll + i < names.size(); i++) {
                String name = names.get(scroll + i);
                boolean live = data.people.get(name);
                int a = x + 14, b = y + 107 + i * ROW;
                View.Rect r = new View.Rect(a, b, w - 28, ROW - 2);
                boolean hot = r.has(mx, my);
                if (hot) Surface.box(a, b, r.w, r.h, 6, ACTIVE, 0xff37665a);
                else if (i != visible - 1) rect(a + 6, b + ROW - 1, r.w - 12, 1, 0xff282e34);
                Surface.round(a + 6, b + 6, 24, 24, 7, live ? 0xff23483e : 0xff2b3137);
                Surface.middle(
                        name.substring(0, 1).toUpperCase(Locale.ROOT),
                        a + 6,
                        b + 12,
                        24,
                        13,
                        live ? GOOD : DIM,
                        true);
                Surface.label(
                        Surface.trim(name, (w > 350 ? stateX : right - 100) - a - 45, 12, true),
                        a + 39,
                        b + 12,
                        12,
                        TEXT,
                        true);
                int dot = w > 350 ? stateX : a + 26;
                Surface.round(dot, b + (w > 350 ? 15 : 23), 6, 6, 3, live ? GOOD : 0xff828b95);
                if (w > 350)
                    text(
                            live
                                    ? Lang.t("team_screen.online_label")
                                    : Lang.t("team_screen.offline"),
                            stateX + 13,
                            b + 13,
                            live ? GOOD : DIM);
                Surface.box(right - 98, b + 6, 91, 24, 5, hot ? GOOD : UP, hot ? GOOD : EDGE);
                Surface.middle(
                        Lang.t("team_screen.inventory"),
                        right - 98,
                        b + 13,
                        91,
                        10.7f,
                        hot ? 0xff102822 : TEXT,
                        true);
                hits.add(new Panel.Hit(r, () -> open(data, name)));
            }
            scrollBar.layout(right + 5, y + 107, visible * ROW - 4, scroll, visible, names.size());
            scrollBar.draw(mx, my);
            if (names.isEmpty()) {
                String message =
                        !link.hasTeam()
                                ? Lang.t("team_screen.no_serverutilities_team_available")
                                : data == null
                                        ? (age < 80
                                                ? Lang.t("team_screen.loading_team")
                                                : Lang.t(
                                                        "team_screen.waiting_for_the_bridge_retrying"))
                                        : data.state == Roster.DISABLED
                                                ? Lang.t(
                                                        "team_screen.inventory_editing_disabled_on_this_server")
                                                : data.state != Roster.OK
                                                        ? Lang.t("team_screen.team_access_denied")
                                                        : data.people.isEmpty()
                                                                ? Lang.t(
                                                                        "team_screen.no_teammates_yet")
                                                                : Lang.t(
                                                                        "team_screen.player_not_found");
                center(message, x + 10, y + 102 + visible * ROW / 2, w - 20, DIM);
            }
            rect(x + 14, y + h - 30, w - 28, 1, EDGE);
            fit(
                    Lang.t("team_screen.changes_are_saved_to_your_teammate"),
                    x + 18,
                    y + h - 20,
                    w - 36,
                    DIM);
        } finally {
            end();
        }
    }

    @Override
    protected void mouseClicked(int a, int b, int key) {
        if (key == 0 && scrollBar.press(a, b)) {
            scroll = scrollBar.move(b);
            return;
        }
        focused = new View.Rect(x + 14, y + 50, w - 116, 26).has(a, b);
        if (focused && key == 1) {
            filter = "";
            scroll = 0;
            hits.clear();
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
        if (button == 0 && scrollBar.active()) scroll = scrollBar.move(y);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (button == 0 && scrollBar.active()) {
            scroll = scrollBar.move(y);
            scrollBar.release();
        }
        super.mouseMovedOrUp(x, y, button);
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            Options.back(parent);
            return;
        }
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            List<String> matches = filtered(link.roster);
            if (matches.size() == 1) open(link.roster, matches.get(0));
            return;
        }
        if (key == Keyboard.KEY_BACK && !filter.isEmpty())
            filter = filter.substring(0, filter.length() - 1);
        else if (Roster.valid(filter + c)) filter += c;
        else return;
        focused = true;
        scroll = 0;
        hits.clear();
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int step = Integer.signum(Mouse.getEventDWheel());
        if (step != 0) {
            scroll -= step;
            hits.clear();
        }
    }
}
