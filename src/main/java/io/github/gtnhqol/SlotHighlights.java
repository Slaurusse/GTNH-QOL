package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Settings.Flag.*;

import static org.lwjgl.opengl.GL11.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.guihook.IContainerDrawHandler;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.*;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/** Draw on the NEI slot pass, before hover text and the dragged stack. No changes to NEI search. */
final class SlotHighlights implements IContainerDrawHandler {
    static final int CURRENT = 0xff27ffbd, LATER = 0xffffc336;
    private final Map<Item, List<ItemStack>> now = new IdentityHashMap<>();
    private final Map<Item, List<ItemStack>> later = new IdentityHashMap<>();
    private boolean station;
    private ItemStack selected;

    private static void add(Map<Item, List<ItemStack>> index, ItemStack stack) {
        index.computeIfAbsent(stack.getItem(), k -> new ArrayList<>()).add(stack);
    }

    private static void add(Map<Item, List<ItemStack>> index, BookmarkItem item) {
        for (ItemStack variant : item.permutations.values()) add(index, variant);
    }

    private static boolean contains(Map<Item, List<ItemStack>> index, ItemStack stack) {
        List<ItemStack> choices = index.get(stack.getItem());
        if (choices != null)
            for (ItemStack choice : choices) if (Plan.same(choice, stack)) return true;
        return false;
    }

    @Override
    public void onPreDraw(GuiContainer gui) {
        now.clear();
        later.clear();
        selected = null;
        Storage.Box pin = BaseLink.INSTANCE.pin;
        if (!ENABLED.on
                || !VISIBLE.on
                || !SEARCH.on
                || !SLOT_FRAMES.on
                || (pin == null && Client.plan == null)
                || mc.thePlayer == null
                || mc.currentScreen != gui
                || RecipeBoard.covers(gui)
                || gui.inventorySlots != mc.thePlayer.openContainer) return;
        Container c = gui.inventorySlots;
        Storage.Box opened = Client.store.opened(c);
        if (opened != null && Settings.ignored(opened)) return;
        station = Station.supports(c);
        if (!station && !StorageSlots.supported(c)) return;
        // The base browser can navigate without a plan. Its live target takes precedence
        // over both HUD selection and plan reservations, just like the world arrow.
        if (pin != null) {
            if (pin.fluidLabel == null && !pin.take.isEmpty()) selected = pin.take.get(0).stack;
            return;
        }
        collect(Client.plan, Client.store, c);
    }

    private void collect(Plan plan, Storage store, Container c) {
        HudSearch focus = store.nearby.focus;
        if (focus != null) {
            for (ItemStack item : focus.items.values()) add(now, item);
            return;
        }
        if (plan.complete) return;
        Storage.Box box = store.opened(c);
        if (box != null && box.chest && !BaseLink.INSTANCE.full) {
            // Use this chest's actual reservations, including the precise NEI variant.
            for (Storage.Box current : store.demand.boxes)
                if (current.key().equals(box.key())) {
                    for (Storage.Pickup pickup : current.take) add(now, pickup.stack);
                    break;
                }
            if (!STEP_CHESTS.on) for (Storage.Pickup pickup : box.take) add(later, pickup.stack);
            return;
        }
        // Some storage GUIs open without a preceding block click. Match live slots
        // locally, without adding unidentified containers to world storage memory.
        for (StepDemand.Part part : StepDemand.parts(plan.current())) add(now, part.item);
        if (plan.lootPickup != null && (box == null || station || Settings.isLoot(box)))
            add(now, plan.lootPickup.output);
        if (!STEP_CHESTS.on) {
            for (Plan.Need need : plan.needs)
                if (!need.hidden && need.missing > 0) add(later, need.item);
            for (Plan.Step step : plan.visibleSteps)
                if (step.remaining() > 0
                        && (step.pickup > 0 || !SMART.on || !Recipes.grid(step.id)))
                    add(later, step.output);
        }
    }

    int color(Container c, Slot slot) {
        if (selected == null && now.isEmpty() && later.isEmpty()) return 0;
        if (!StorageSlots.real(slot, mc.thePlayer.inventory)) return 0;
        if (c instanceof ContainerChest
                && slot.inventory != ((ContainerChest) c).getLowerChestInventory()) return 0;
        if (station && !slot.getClass().getName().equals("tconstruct.tools.gui.ChestSlot"))
            return 0;
        ItemStack stack = StorageSlots.read(slot);
        if (stack == null) return 0;
        if (selected != null)
            return stack.getItem() == selected.getItem() && Plan.same(selected, stack)
                    ? CURRENT
                    : 0;
        if (!SteelTools.usable(stack)) return 0;
        if (contains(now, stack)) return CURRENT;
        return contains(later, stack) ? LATER : 0;
    }

    @Override
    public void renderSlotOverlay(GuiContainer gui, Slot slot) {
        if (mc.currentScreen != gui) return;
        int color = color(gui.inventorySlots, slot);
        if (color == 0) return;
        int x = slot.xDisplayPosition, y = slot.yDisplayPosition;
        Draw.begin();
        try {
            glDisable(GL_TEXTURE_2D);
            glDisable(GL_CULL_FACE);
            glDepthMask(false);
            glColor4ub((byte) (color >> 16), (byte) (color >> 8), (byte) color, (byte) 255);
            glBegin(GL_QUADS);
            try {
                // Use the slot gutter. Leave the entire icon, stack size and durability visible.
                strip(x - 1, y - 1, 18, 1);
                strip(x - 1, y + 16, 18, 1);
                strip(x - 1, y, 1, 16);
                strip(x + 16, y, 1, 16);
            } finally {
                glEnd();
            }
        } finally {
            Draw.end();
        }
    }

    private static void strip(int x, int y, int w, int h) {
        glVertex2i(x, y);
        glVertex2i(x + w, y);
        glVertex2i(x + w, y + h);
        glVertex2i(x, y + h);
    }

    @Override
    public void renderSlotUnderlay(GuiContainer gui, Slot slot) {}

    @Override
    public void renderObjects(GuiContainer gui, int mouseX, int mouseY) {}

    @Override
    public void postRenderObjects(GuiContainer gui, int mouseX, int mouseY) {}
}
