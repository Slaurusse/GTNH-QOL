package io.github.gtnhqol;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** One physical press. Only the first job may be queued independently of the key. */
final class CraftHold {
    final GuiContainer gui;
    final int code;
    private final Plan plan;
    private final int pressedAt;
    private int finishedAt;
    private boolean finished;
    private ItemStack[] seen;
    private Map<String, Long> before;
    private boolean changed;

    CraftHold(GuiContainer gui, Plan plan, int code, int tick) {
        this.gui = gui;
        this.plan = plan;
        this.code = code;
        pressedAt = tick;
    }

    boolean active(GuiScreen screen, Plan current, boolean down) {
        return down && screen == gui && current == plan && !plan.complete;
    }

    private static Map<String, Long> counts(ItemStack[] stacks) {
        Map<String, Long> items = new HashMap<>();
        for (ItemStack s : stacks)
            if (s != null && s.stackSize > 0)
                items.merge(Plan.key(s), (long) s.stackSize, Long::sum);
        return items;
    }

    void started(ItemStack[] stacks) {
        finished = changed = false;
        seen = stacks;
        before = counts(stacks);
    }

    void finished(int tick) {
        finishedAt = tick;
        finished = true;
    }

    boolean next(int tick, ItemStack[] stacks, boolean available) {
        if (!finished
                || before == null
                || !available
                || plan.complete
                || plan.checking
                || tick - pressedAt < 5
                || tick - finishedAt < 2) return false;
        // Client.capture replaces the snapshot on any slot change. Moving a stack
        // to the grid alone isn't progress, and mustn't restart a stalled recipe.
        if (stacks != seen) {
            seen = stacks;
            changed = !before.equals(counts(stacks));
        }
        return changed;
    }
}
