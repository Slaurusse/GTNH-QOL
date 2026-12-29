package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;

import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.screen.GuiScreenWrapper;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;

import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

import org.lwjgl.input.Keyboard;

import java.util.function.Supplier;

/** ModularUI client screen only. No synchronized slots, packets or GUI IDs. */
public final class Options extends GuiScreenWrapper {
    static void back(GuiScreen parent) {
        if (parent instanceof Options) Settings.remember("display");
        Client.mc.displayGuiScreen(parent);
    }

    static GuiScreen reopen() {
        Options settings = new Options(null);
        if ("resources".equals(Settings.menu)) return new BaseScreen(settings);
        if ("team".equals(Settings.menu) && BaseLink.INSTANCE.teamAvailable())
            return new TeamScreen(settings);
        return settings;
    }

    public Options(GuiScreen parent) {
        super(new Menu(new Frame(), parent));
    }

    static final class Frame extends ModularPanel {
        Frame() {
            super("qol_settings");
        }

        @Override
        public boolean isDraggable() {
            return false;
        }

        @Override
        public boolean shouldAnimate() {
            return false;
        }

        @Override
        public void drawBackground(ModularGuiContext ctx, WidgetThemeEntry<?> theme) {
            int w = getArea().width, h = getArea().height;
            card(0, 0, w, h, CANVAS);
            Surface.round(1, 1, w - 2, 29, 8, BG);
            Surface.label("GTNH QOL", 14, 9, 15, TEXT, true);
            Surface.round(
                    w - 24 - Draw.width((Lang.t("options.mode") + " ") + BaseLink.INSTANCE.mode()),
                    12,
                    6,
                    6,
                    3,
                    BaseLink.INSTANCE.full ? GOOD : GOLD);
            Draw.right(
                    (Lang.t("options.mode") + " ") + BaseLink.INSTANCE.mode(),
                    w - 12,
                    11,
                    BaseLink.INSTANCE.full ? GOOD : DIM);
        }
    }

    static final class Button extends Widget<Button> implements Interactable {
        final String label;
        final Supplier<String> value;
        final Runnable action;

        Button(String label, Supplier<String> value, Runnable action) {
            this.label = label;
            this.value = value;
            this.action = action;
        }

        @Override
        public boolean canHover() {
            return true;
        }

        @Override
        public void draw(ModularGuiContext c, WidgetThemeEntry<?> theme) {
            int w = getArea().width, h = getArea().height, y = (h - 8) / 2;
            String s = value.get();
            boolean over = isHovering();
            if (label.equals(Lang.t("options.display"))
                    || label.equals(Lang.t("options.keybinds"))
                    || label.equals(Lang.t("base_screen.base_resources"))
                    || label.equals(Lang.t("options.team"))) {
                if (s.equals("locked")) {
                    Surface.middle(
                            over ? Lang.t("base_screen.full_mode_only") : label,
                            0,
                            y,
                            w,
                            over ? 9.3f : 11.5f,
                            over ? GOLD : 0xff89929b,
                            false);
                    if (!over) {
                        int a = (w - Surface.width(label, 11.5f, false)) / 2 - 14;
                        Surface.box(a + 1, y + 1, 6, 6, 3, CANVAS, 0xff89929b);
                        Surface.round(a, y + 5, 8, 6, 1.5f, 0xff89929b);
                    }
                    Surface.round(0, h - 1, w, 1, .5f, EDGE);
                    return;
                }
                boolean on = s.equals("active");
                if (over) Surface.round(0, 0, w, h, 4, UP);
                Surface.middle(label, 0, y, w, 11.5f, on ? TEXT : over ? GOOD : DIM, on);
                Surface.round(0, h - 1, w, 1, .5f, EDGE);
                if (on) Surface.round(w * .22f, h - 2, w * .56f, 2, 1, GOOD);
            } else if (s.isEmpty()) {
                boolean primary = label.equals(Lang.t("options.done"));
                Surface.box(
                        0,
                        0,
                        w,
                        h,
                        5,
                        primary ? (over ? 0xff83efd2 : GOOD) : over ? 0xff30373c : UP,
                        primary ? GOOD : EDGE);
                Surface.middle(label, 0, y, w, 10.7f, primary ? 0xff0d1b19 : TEXT, true);
            } else {
                Surface.round(0, 0, w, h, 4, over ? UP : BG);
                boolean toggle = s.equals(Lang.t("options.on")) || s.equals(Lang.t("options.off"));
                int len = toggle ? 29 : Math.min(w / 2, Draw.width(s));
                Draw.fit(label, 9, y, w - len - 22, TEXT);
                if (toggle) Surface.toggle(w - 31, (h - 11) / 2, Lang.t("options.on").equals(s));
                else Draw.right(clip(s, len), w - 9, y, GOOD);
            }
        }

        @Override
        public Result onMousePressed(int b) {
            if (b != 0 || "locked".equals(value.get())) return Result.IGNORE;
            Interactable.playButtonClickSound();
            action.run();
            return Result.SUCCESS;
        }
    }

    static final class Menu extends ModularScreen {
        final Frame frame;
        final GuiScreen parent;
        Client.Action listening;
        boolean binds, rebuild;
        int w, h;

        Menu(Frame p, GuiScreen parent) {
            super("gtnhqol", p);
            frame = p;
            binds = "keys".equals(Settings.menu);
            this.parent = parent;
            getContext().setSettings(new com.cleanroommc.modularui.screen.UISettings());
            pausesGame(false);
        }

        void add(
                int x,
                int y,
                int width,
                int height,
                String title,
                Supplier<String> sub,
                Runnable action) {
            frame.child(new Button(title, sub, action).pos(x, y).size(width, height));
        }

        void finish() {
            Minecraft.getMinecraft().displayGuiScreen(parent);
        }

        @Override
        public void onResize(int sw, int sh) {
            w = sw;
            h = sh;
            int pw = Math.min(586, sw - 14), ph = Math.min(391, sh - 12), cw = (pw - 26) / 2;
            frame.removeAll();
            frame.size(pw, ph).pos((sw - pw) / 2, (sh - ph) / 2);
            int tab = (pw - 42) / 4;
            add(
                    9,
                    36,
                    tab,
                    20,
                    Lang.t("options.display"),
                    () -> binds ? "" : "active",
                    () -> {
                        binds = false;
                        Settings.remember("display");
                        rebuild = true;
                    });
            add(
                    17 + tab,
                    36,
                    tab,
                    20,
                    Lang.t("options.keybinds"),
                    () -> binds ? "active" : "",
                    () -> {
                        binds = true;
                        Settings.remember("keys");
                        rebuild = true;
                    });
            add(
                    25 + tab * 2,
                    36,
                    tab,
                    20,
                    Lang.t("base_screen.base_resources"),
                    () -> "",
                    () -> {
                        Settings.remember("resources");
                        Client.mc.displayGuiScreen(new BaseScreen(new Options(parent)));
                    });
            add(
                    33 + tab * 3,
                    36,
                    pw - 42 - tab * 3,
                    20,
                    Lang.t("options.team"),
                    () -> BaseLink.INSTANCE.teamAvailable() ? "" : "locked",
                    () -> {
                        if (BaseLink.INSTANCE.teamAvailable()) {
                            Settings.remember("team");
                            Client.mc.displayGuiScreen(new TeamScreen(new Options(parent)));
                        }
                    });
            int rows =
                    binds
                            ? (Client.Action.values().length + 1) / 2 + 1
                            : (Settings.Flag.values().length + 4) / 2;
            int gap = (ph - 99) / rows;
            if (!binds) {
                for (Settings.Flag f : Settings.Flag.values()) {
                    int i = f.ordinal();
                    add(
                            9 + i / rows * (cw + 8),
                            63 + i % rows * gap,
                            cw,
                            gap - 3,
                            Lang.t(f.label),
                            f::display,
                            f::toggle);
                }
                int x = pw - cw - 9, y = 63 + (rows - 1) * gap;
                add(
                        x,
                        y - 2 * gap,
                        cw,
                        gap - 3,
                        Lang.t("options.language"),
                        () -> Lang.russian() ? "Русский" : "English",
                        () -> {
                            Settings.toggleLanguage();
                            rebuild = true;
                        });
                add(
                        x,
                        y - gap,
                        cw,
                        gap - 3,
                        Lang.t("options.base_refresh"),
                        Settings::intervalLabel,
                        Settings::cycleInterval);
                add(
                        x,
                        y,
                        cw - 50,
                        gap - 3,
                        Lang.t("options.steps_on_screen"),
                        () -> "" + Settings.limit,
                        Settings::cycleSteps);
                add(x + cw - 47, y, 22, gap - 3, "-", () -> "", () -> Settings.steps(-1));
                add(x + cw - 22, y, 22, gap - 3, "+", () -> "", () -> Settings.steps(1));
            } else {
                for (Client.Action a : Client.Action.values()) {
                    int i = a.ordinal();
                    add(
                            9 + i / (rows - 1) * (cw + 8),
                            63 + i % (rows - 1) * gap,
                            cw,
                            gap - 3,
                            Lang.t(a.label),
                            () -> {
                                if (listening == a) return Lang.t("options.press_a_key");
                                return Keys.display(a.key);
                            },
                            () -> listening = a);
                }
                add(
                        9,
                        63 + (rows - 1) * gap,
                        cw,
                        gap - 3,
                        Lang.t("options.del_unbind_esc_cancel"),
                        () -> "",
                        () -> listening = null);
                add(
                        17 + cw,
                        63 + (rows - 1) * gap,
                        cw,
                        gap - 3,
                        Lang.t("options.all_keybinds_in_controls"),
                        () -> "",
                        () -> {
                            Minecraft mc = Minecraft.getMinecraft();
                            mc.displayGuiScreen(
                                    new net.minecraft.client.gui.GuiControls(
                                            new Options(parent), mc.gameSettings));
                        });
            }
            add(
                    9,
                    ph - 30,
                    cw,
                    21,
                    Lang.t("options.reset_plan_and_storage_memory"),
                    () -> "",
                    () -> {
                        Client.clearPlan();
                        Client.store.clear();
                    });
            add(pw - 9 - cw, ph - 30, cw, 21, Lang.t("options.done"), () -> "", this::finish);
            super.onResize(sw, sh);
        }

        @Override
        public void onUpdate() {
            super.onUpdate();
            if (rebuild) {
                listening = null;
                rebuild = false;
                onResize(w, h);
            }
        }

        @Override
        public boolean onKeyPressed(char ch, int code) {
            if (listening != null) {
                if (code != Keyboard.KEY_ESCAPE && code != 0) {
                    if (code == Keyboard.KEY_DELETE || code == Keyboard.KEY_BACK) code = 0;
                    GameSettings settings = Minecraft.getMinecraft().gameSettings;
                    for (KeyBinding k : settings.keyBindings)
                        if (code != 0 && k != listening.key && k.getKeyCode() == code) {
                            Client.message(
                                    Lang.t("options.key_already_assigned_choose_another_or")
                                            + (" " + Lang.t("options.controls")));
                            return true;
                        }
                    settings.setOptionKeyBinding(listening.key, code);
                    KeyBinding.resetKeyBindingArrayAndHash();
                }
                listening = null;
                return true;
            }
            if (code == Keyboard.KEY_ESCAPE) {
                finish();
                return true;
            }
            return super.onKeyPressed(ch, code);
        }
    }
}
