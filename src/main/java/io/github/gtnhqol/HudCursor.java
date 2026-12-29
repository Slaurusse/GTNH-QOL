package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;

import org.lwjgl.input.Keyboard;

import java.util.*;

/** A transparent, non-pausing screen. Minecraft manages the mouse grab and blocks world clicks. */
final class HudCursor extends GuiScreen {
    static final class Target {
        final View.Rect rect;
        final ItemStack stack;
        final Plan.Step step;

        Target(View.Rect rect, ItemStack stack, Plan.Step step) {
            this.rect = rect;
            this.stack = stack;
            this.step = step;
        }

        HudSearch selection(boolean components) {
            String name = Plan.label(stack);
            if (!components) return new HudSearch(name, Collections.singletonList(stack));
            List<ItemStack> inputs = new ArrayList<>();
            if (step != null) for (BookmarkItem in : step.visibleInputs) inputs.add(step.icon(in));
            return new HudSearch((Lang.t("hud_cursor.ingredients") + " ") + name, inputs);
        }
    }

    final List<Target> targets = new ArrayList<>();
    private Plan.Step previewStep;
    private HudSearch preview;
    private String notice;
    private int noticeUntil;

    void add(int x, int y, int w, int h, ItemStack stack, Plan.Step step) {
        targets.add(new Target(new View.Rect(x, y, w, h), stack, step));
    }

    Target at(int x, int y) {
        for (int i = targets.size() - 1; i >= 0; i--)
            if (targets.get(i).rect.has(x, y)) return targets.get(i);
        return null;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void updateScreen() {
        if (mc.currentScreen == this && (!Client.visible() || !HUD.on || mc.thePlayer.isDead))
            mc.displayGuiScreen(null);
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (!Keyboard.isRepeatEvent() && Client.stepKey(key)) return;
        if (!Keyboard.isRepeatEvent()
                && (key == Keyboard.KEY_ESCAPE || Keys.matches(Client.Action.CURSOR.key, key)))
            mc.displayGuiScreen(null);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (Keys.matches(Client.Action.CURSOR.key, button - 100)) {
            mc.displayGuiScreen(null);
            return;
        }
        Target t = at(x, y);
        if (t == null || button < 0 || button > 1 || !Client.visible()) return;
        noticeUntil = Client.tick + 55;
        if (!Nearby.allowed()) {
            notice = Lang.t("hud_cursor.enable_storage_search_and_highlights_in");
            return;
        }
        HudSearch selected = t.selection(button == 1);
        if (selected.items.isEmpty()) {
            notice = Lang.t("hud_cursor.no_visible_ingredients_in_this_plan");
            return;
        }
        notice = null;
        BaseLink.INSTANCE.pin = null;
        if (Client.store.refreshBarrels()) Client.dirty = true;
        Client.store.nearby.select(Client.plan, selected);
        if (BaseLink.INSTANCE.full || !FindItBridge.supported()) {
            selected.localOnly = true;
            selected.until = Client.tick + 160;
        }
        Client.store.refreshSearch();
        Client.overlay.points.clear();
        if (mc.currentScreen == this) mc.displayGuiScreen(null);
    }

    @Override
    public void drawScreen(int x, int y, float partial) {
        Target t = at(x, y);
        if (t == null) return;
        begin();
        try {
            View.Rect r = t.rect;
            rect(r.x, r.y, r.w, r.h, 0x224ce2b3);
            rect(r.x, r.y, 2, r.h, GOOD);
            if (preview == null || previewStep != t.step) {
                previewStep = t.step;
                preview = t.selection(true);
            }
            HudSearch ingredients = preview;
            String first = Plan.label(t.stack);
            String second =
                    notice != null && Client.tick < noticeUntil
                            ? notice
                            : Lang.t("hud_cursor.left_click_find_item")
                                    + (ingredients.items.isEmpty()
                                            ? ""
                                            : ("    "
                                                    + Lang.t(
                                                            "hud_cursor.right_click_ingredients")));
            if (t.step != null && !t.step.parts().isEmpty()) {
                HudInputs.show(t.step, r, width, height, second);
                return;
            }
            int count = Math.min(10, ingredients.items.size());
            int tw =
                    Math.min(
                            width - 8,
                            Math.max(Math.max(Draw.width(first), Draw.width(second)), count * 18)
                                    + 14);
            int th = count == 0 ? 32 : 52;
            int tx = r.x > tw + 8 ? r.x - tw - 6 : r.x + r.w + 6;
            int ty = View.clamp(y - 14, 4, height - th - 4);
            if (tx + tw > width - 4) {
                tx = View.clamp(x - tw / 2, 4, width - tw - 4);
                ty = y + th + 18 < height ? y + 12 : y - th - 12;
            }
            card(tx, ty, tw, th, CANVAS);
            fit(first, tx + 7, ty + 6, tw - 14, TEXT);
            fit(second, tx + 7, ty + 18, tw - 14, GOLD);
            int i = 0;
            for (ItemStack item : ingredients.items.values()) {
                if (i == count || 18 * i + 18 > tw - 10) break;
                Draw.item(item, tx + 7 + 18 * i++, ty + 30);
            }
        } finally {
            end();
        }
    }
}
