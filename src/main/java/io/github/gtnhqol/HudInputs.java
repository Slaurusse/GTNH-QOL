package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;

import codechicken.nei.bookmark.BookmarkItem;

import net.minecraft.item.ItemStack;

import java.util.*;

/** One NEI batch, not the global shortage or the number of copies in the icon stack. */
final class HudInputs {
    static boolean reused(BookmarkItem input, ItemStack stack) {
        return input.emptyFactor()
                || SteelTools.stats(stack) != null
                || SteelTools.tool(input)
                || stack.getItem().hasContainerItem(stack) && stack.isItemStackDamageable();
    }

    static final class Part {
        final ItemStack stack;
        final boolean reusable;
        final long once, total;

        Part(Plan.Step step, BookmarkItem input) {
            stack = step.icon(input);
            reusable = reused(input, stack);
            once = reusable ? 1 : input.getStackSize(input.getAmount(1, stack));
            total =
                    reusable
                            ? 1
                            : Math.max(
                                    0,
                                    input.getStackSize(input.getAmount(step.runs, stack))
                                            - step.loaded.getOrDefault(input, 0L));
        }
    }

    static List<Part> parts(Plan.Step step) {
        if (step.runs <= 0 || step.material != null || step.visibleInputs.isEmpty())
            return Collections.emptyList();
        List<Part> result = new ArrayList<>(step.visibleInputs.size());
        for (BookmarkItem in : step.visibleInputs) result.add(new Part(step, in));
        return result;
    }

    private static int first(View.Hud hud, Plan plan) {
        return Math.max(0, Math.min(plan.currentIndex, plan.tasks.size() - hud.rows));
    }

    static View.Hud expand(View.Hud hud, int screen, Plan plan) {
        int max = 0;
        int from = first(hud, plan);
        for (int i = 0; i < hud.rows; i++) {
            int length = 10;
            for (Part part : plan.tasks.get(from + i).parts()) {
                length += 23 + width("×" + part.total);
                max = Math.max(max, length);
                if (max >= 136) break;
            }
        }
        return max == 0
                ? hud
                : hud.withInputs(screen, Math.min(136, Math.max(76, max)), Settings.Flag.LEFT.on);
    }

    static void row(Plan.Step s, int x, int y, int w, int h) {
        rect(x, y + 5, 1, h - 10, EDGE);
        List<Part> parts = s.parts();
        if (parts.isEmpty()) {
            center("—", x, y + (h - 9) / 2, w, EDGE);
            return;
        }
        int shown = 0, space = 0;
        for (Part part : parts) {
            int size = 23 + width("×" + part.total);
            int extra = shown + 1 < parts.size() ? width("+" + (parts.size() - shown - 1)) + 3 : 0;
            if (space + size + extra > w - 5) break;
            space += size;
            shown++;
        }
        String more = shown == parts.size() ? "" : "+" + (parts.size() - shown);
        int start = x + (w - space - width(more)) / 2;
        for (int i = 0; i < shown; i++) {
            Part p = parts.get(i);
            String qty = "×" + p.total;
            item(p.stack, start + 1, y + (h - 16) / 2);
            text(qty, start + 19, y + (h - 9) / 2, p.reusable ? GOLD : BLUE);
            start += 23 + width(qty);
        }
        if (!more.isEmpty()) text(more, start, y + (h - 9) / 2, DIM);
    }

    // Holding left Shift previews the first actual recipe, even if a pickup is next.
    static void next(View.Hud hud, int width, int height, Plan plan) {
        if (plan.complete) return;
        int from = first(hud, plan);
        for (int i = plan.currentIndex; i < from + hud.rows; i++) {
            Plan.Step s = plan.tasks.get(i);
            if (!s.parts().isEmpty()) {
                show(
                        s,
                        new View.Rect(hud.x, hud.top(i - from), hud.w, hud.rowHeight),
                        width,
                        height,
                        null);
                return;
            }
        }
        Plan.Step goal = plan.goal();
        if (goal != null && !goal.parts().isEmpty()) show(goal, hud, width, height, null);
    }

    static void show(Plan.Step s, View.Rect row, int width, int height, String controls) {
        List<Part> rows = s.parts();
        int cap = Math.max(1, (height - 89) / 21);
        int count = Math.min(cap, rows.size());
        int footer = (count < rows.size() ? 14 : 0) + (controls == null ? 0 : 20);
        int w =
                Math.min(
                        width - 8, Math.max(270, controls == null ? 0 : Draw.width(controls) + 20));
        int h = 56 + count * 21 + footer;
        int x = row.x > w + 8 ? row.x - w - 6 : row.x + row.w + 6;
        int y = View.clamp(row.y, 4, height - h - 4);
        if (x + w > width - 4) {
            x = width - w - 4;
            y =
                    View.clamp(
                            row.y + h + row.h + 8 < height ? row.y + row.h + 4 : row.y - h - 4,
                            4,
                            height - h - 4);
        }
        card(x, y, w, h, CANVAS);
        int edge = x + w - 9;
        item(s.output.itemStack, x + 8, y + 7);
        String out = "×" + s.output.getStackSize(s.output.getAmount(s.runs));
        fit(Plan.label(s.output.itemStack), x + 29, y + 5, w - 44 - Draw.width(out), TEXT);
        right(out, edge, y + 5, GOOD);
        fit(
                Lang.t("hud_inputs.output_per_run")
                        + s.output.getStackSize(s.output.getAmount(1))
                        + ("    " + Lang.t("hud_inputs.runs") + "  ")
                        + s.runs,
                x + 29,
                y + 18,
                w - 36,
                DIM);
        rect(x + 8, y + 33, w - 16, 1, EDGE);
        text(Lang.t("hud_inputs.ingredient"), x + 9, y + 38, DIM);
        right(Lang.t("hud_inputs.per_run"), edge - 76, y + 38, DIM);
        right(Lang.t("hud_inputs.insert"), edge, y + 38, BLUE);
        int top = y + 51;
        for (int i = 0; i < count; i++) {
            Part p = rows.get(i);
            item(p.stack, x + 8, top + 1);
            String one = p.reusable ? Lang.t("hud_inputs.keep") : String.valueOf(p.once);
            fit(Plan.label(p.stack), x + 29, top + 4, w - 120 - Draw.width(one), TEXT);
            right(one, edge - 76, top + 4, p.reusable ? GOLD : DIM);
            right("×" + p.total, edge, top + 4, p.reusable ? GOLD : BLUE);
            top += 21;
        }
        if (count < rows.size()) {
            text(
                    (Lang.t("hud_inputs.more") + " ")
                            + (rows.size() - count)
                            + (" " + Lang.t("hud_inputs.open_diagram")),
                    x + 9,
                    top,
                    DIM);
            top += 14;
        }
        if (controls != null) {
            rect(x + 8, top, w - 16, 1, EDGE);
            fit(controls, x + 9, top + 7, w - 18, GOLD);
        }
    }
}
