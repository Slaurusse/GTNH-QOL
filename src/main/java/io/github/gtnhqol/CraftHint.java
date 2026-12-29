package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.ItemStackAmount;
import codechicken.nei.LayoutManager;
import codechicken.nei.NEIClientConfig;
import codechicken.nei.NEIClientUtils;
import codechicken.nei.recipe.AutoCraftingManager;
import codechicken.nei.recipe.GuiOverlayButton;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.Recipe.RecipeId;
import codechicken.nei.recipe.RecipeHandlerRef;
import codechicken.nei.recipe.ShapedRecipeHandler;
import codechicken.nei.recipe.chain.RecipeChainIterator;

import cpw.mods.fml.relauncher.ReflectionHelper;

import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.Slot;
import net.minecraft.inventory.SlotCrafting;
import net.minecraft.item.ItemStack;

import java.util.*;

/** Read-only preview of the next NEI craft. Never calls craft, fill or runProcessing. */
final class CraftHint {
    private GuiContainer screen;
    private Probe probe;
    private String binding;
    private boolean failed;
    private java.lang.reflect.Field topField;

    static String shortcut(KeyBinding key) {
        return key.getKeyCode() == 0 ? null : compact(Keys.display(key));
    }

    static String compact(String display) {
        return display.replace("KEYPAD ", "Num").replace("NUMPAD", "Num");
    }

    boolean retrying(GuiContainer gui) {
        return !failed && gui == screen && probe != null && probe.pending != null;
    }

    boolean ready(GuiContainer gui) {
        return !failed && gui == screen && probe != null && probe.ready != null;
    }

    static boolean supports(GuiContainer gui) {
        Container c = gui.inventorySlots;
        return !(gui instanceof GuiRecipe)
                && (c instanceof ContainerPlayer
                        || c instanceof ContainerWorkbench
                        || Station.supports(c));
    }

    void reset() {
        screen = null;
        probe = null;
        failed = false;
    }

    void tick() {
        Plan p = Client.plan;
        if (Client.hold == null && (!VISIBLE.on || !CRAFT_HINT.on)
                || p == null
                || p.complete
                || !(mc.currentScreen instanceof GuiContainer)) {
            reset();
            return;
        }
        GuiContainer gui = (GuiContainer) mc.currentScreen;
        if ((!supports(gui) && (Client.hold == null || gui instanceof GuiRecipe))
                || gui.inventorySlots != mc.thePlayer.openContainer) {
            reset();
            return;
        }
        if (screen != gui) {
            reset();
            screen = gui;
        }
        if (failed) return;
        try {
            binding = shortcut(Client.Action.CRAFT.key);
            if (Client.ownedCraft || AutoCraftingManager.processing()) {
                probe = null;
                return;
            }
            if (p.checking
                    || !NEIClientConfig.autocraftingEnabled()
                    || p.requiredTool() != null
                    || (p.toolNotice != null && p.toolNotice.pickup())
                    || mc.thePlayer.inventory.getItemStack() != null) {
                probe = null;
                return;
            }
            if (probe == null) probe = new Probe(p, gui);
            probe.advance(gui);
        } catch (RuntimeException | LinkageError error) {
            // An optional overlay must not cancel the user's plan or an NEI operation.
            failed = true;
            Client.LOG.warn("Unable to preview NEI craft", error);
        }
    }

    static final class Probe {
        final RecipeChainIterator queue;
        private Iterator<RecipeId> level = Collections.emptyIterator();
        RecipeId ready;
        boolean done, needsTable;
        private RecipeId pending;
        private int retries, retryAt;
        boolean unresolved;
        String missingTool, missingItem;

        Probe(Plan p, GuiContainer gui) {
            Plan.Trace copy = p.craftTrace();
            copy.createMasterRoot();
            queue = new RecipeChainIterator(copy, Collections.emptyList());
            // Mirror AutoCraftingManager, including the open Tinkers station. Never
            // advertise a craft on the basis of cached chests or FindIt positions.
            queue.updateInventory(ItemStackAmount.of(gui));
        }

        void advance(GuiContainer gui) {
            advance(gui, Client.tick, RecipeHandlerRef::of);
        }

        void advance(
                GuiContainer gui,
                int now,
                java.util.function.Function<RecipeId, RecipeHandlerRef> lookup) {
            if (done || pending != null && now < retryAt) return;
            // Resolve at most one new NEI handler per tick, never during rendering.
            if (pending == null && !level.hasNext() && queue.hasNext())
                level = queue.next().keySet().iterator();
            while (pending != null || level.hasNext()) {
                RecipeId id = pending != null ? pending : level.next();
                pending = null;
                if (!Recipes.grid(id)) continue;
                try {
                    RecipeHandlerRef ref = lookup.apply(id);
                    if (ref == null) {
                        unresolved = true;
                    } else if (ref.canCraft(gui)) {
                        ready = id;
                        done = true;
                    } else if (ref.handler instanceof ShapedRecipeHandler
                            && !((ShapedRecipeHandler) ref.handler).isRecipe2x2(ref.recipeIndex)
                            && !ref.canFillCraftingGrid(gui)
                            && present(gui, ref)) {
                        needsTable = true;
                    } else {
                        for (GuiOverlayButton.ItemOverlayState slot : ref.getPresenceOverlay(gui)) {
                            if (slot.isPresent()) continue;
                            if (missingTool == null)
                                for (ItemStack item : slot.getSlot().items) {
                                    missingTool = SteelTools.role(item);
                                    if (missingTool != null) break;
                                }
                            if (missingItem == null && slot.getSlot().item != null)
                                missingItem = Plan.label(slot.getSlot().item);
                        }
                    }
                } catch (RuntimeException | LinkageError error) {
                    // Bookmark loading can mutate NEI's RecipeHandlerRef cache while
                    // computeIfAbsent is resolving this id. Never consume a failed id.
                    if (error instanceof ConcurrentModificationException && retries < 6) {
                        pending = id;
                        retryAt = now + (1 << retries++);
                        return;
                    }
                    unresolved = true;
                    Client.LOG.debug("Cannot check NEI recipe " + id.getHandlerName(), error);
                }
                retries = 0;
                break;
            }
            if (!level.hasNext() && !queue.hasNext()) done = true;
        }

        String reason(Plan plan) {
            if (needsTable) return Lang.t("craft_hint.requires_a_3_3_crafting_table");
            if (plan.toolNotice != null)
                return (Lang.t("craft_hint.missing") + " ") + plan.toolNotice.name;
            if (missingTool != null) return (Lang.t("craft_hint.missing") + " ") + missingTool;
            if (unresolved) return Lang.t("craft_hint.nei_did_not_recognize_the_recipe");
            if (missingItem != null) return (Lang.t("craft_hint.missing") + " ") + missingItem;
            return Lang.t("craft_hint.no_recipes_available");
        }

        private static boolean present(GuiContainer gui, RecipeHandlerRef ref) {
            // For a recipe too wide/tall for 2x2 there is no inventory overlay.
            // NEI consumes the supplied list during a presence check, so copy every stack.
            List<ItemStack> stacks = new ArrayList<>();
            for (Object value : gui.inventorySlots.inventorySlots) {
                Slot slot = (Slot) value;
                if (!(slot instanceof SlotCrafting)
                        && slot.getHasStack()
                        && slot.isItemValid(slot.getStack())
                        && slot.canTakeStack(mc.thePlayer)) stacks.add(slot.getStack().copy());
            }
            return NEIClientUtils.presenceOverlay(
                            ref.handler.getIngredientStacks(ref.recipeIndex), stacks)
                    .stream()
                    .allMatch(s -> s.isPresent());
        }
    }

    private String status(Plan plan) {
        if (AutoCraftingManager.processing() || Client.ownedCraft)
            return Lang.t("craft_hint.nei_is_crafting");
        if (!NEIClientConfig.autocraftingEnabled())
            return Lang.t("craft_hint.nei_auto_crafting_unavailable");
        if (Client.queuedCraft != null) return Lang.t("craft_hint.craft_queued");
        if (mc.thePlayer.inventory.getItemStack() != null)
            return Lang.t("craft_hint.clear_your_cursor");
        if (LayoutManager.getInputFocused() != null || Client.panel.book.typing())
            return Lang.t("craft_hint.finish_typing");
        if (plan.toolNotice != null && plan.toolNotice.pickup()) return plan.toolNotice.title();
        if (plan.requiredTool() != null)
            return (Lang.t("client.take") + " ") + SteelTools.role(plan.requiredTool().output);
        if (probe != null && probe.pending != null) return Lang.t("craft_hint.retrying_nei");
        if (plan.checking || probe == null || !probe.done)
            return Lang.t("craft_hint.checking_recipes");
        if (plan.toolNotice != null
                && (plan.toolNotice.recipe == null || plan.toolNotice.cost != null))
            return plan.toolNotice.title();
        if (probe.ready != null) return null;
        // Only explain what to bring when NEI cannot craft from the open slots.
        if (plan.lootPickup != null)
            return Lang.t("loot.take")
                    + " "
                    + plan.lootPickup.toCollect()
                    + " · "
                    + Plan.label(plan.lootPickup.output.itemStack);
        return probe.reason(plan);
    }

    void draw(GuiContainer gui) {
        if (!VISIBLE.on || !CRAFT_HINT.on || !supports(gui)) return;
        Plan plan = Client.plan;
        if (failed || gui != screen || plan == null || plan.complete || mc.thePlayer == null)
            return;
        try {
            if (topField == null)
                topField =
                        ReflectionHelper.findField(GuiContainer.class, "guiTop", "field_147009_r");
            int top = topField.getInt(gui);
            View.Rect r = View.craftHint(gui.width, top);
            if (r == null) return;
            String state = status(plan);
            ItemStack icon = null;
            ToolNotice notice = plan.toolNotice;
            if (state == null) {
                if (HIDE_TOOLS.on
                        && !plan.targets.containsKey(probe.ready)
                        && plan.visibleSteps.stream().noneMatch(s -> s.id.equals(probe.ready))) {
                    state =
                            notice == null
                                    ? Lang.t("craft_hint.craft_prerequisites")
                                    : (Lang.t("craft_hint.craft_missing") + " ") + notice.name;
                } else {
                    icon = probe.ready.getResult().copy();
                    icon.stackSize = 1;
                    state = Plan.label(icon);
                }
            } else if (notice != null && state.equals(notice.title())) {
                renderNotice(r, notice, binding);
                return;
            }
            render(r, icon, state, binding);
        } catch (IllegalAccessException | RuntimeException | LinkageError error) {
            failed = true;
            Client.LOG.warn("Unable to display NEI craft preview", error);
        }
    }

    static void render(View.Rect r, ItemStack icon, String title, String key) {
        render(
                r,
                icon,
                title,
                key,
                null,
                icon == null ? title.startsWith(Lang.t("craft_hint.take")) ? GOLD : DIM : GOOD);
    }

    static void renderNotice(View.Rect r, ToolNotice notice, String key) {
        String detail =
                notice.cost != null && !notice.pickup()
                        ? (Lang.t("base_screen.need") + " ") + notice.cost
                        : null;
        render(r, null, notice.title(), key, detail, GOLD);
    }

    private static void render(
            View.Rect r, ItemStack icon, String title, String key, String detail, int accent) {
        begin();
        try {
            int x = r.x, y = r.y, w = r.w;
            card(x, y, w, r.h, BG);
            marker(x, y, r.h, accent);
            int left = x + 9;
            String shortcut = key == null ? "/gqol" : key;
            int kw = Math.min(width(shortcut) + 10, w / 2);
            if (r.h == 15) {
                if (accent == GOLD && width(title) > w - kw - 16) {
                    fit(title, left, y + 4, w - 14, TEXT);
                    return;
                }
                fit(title, left, y + 4, w - kw - 16, TEXT);
                right(clip(shortcut, kw), x + w - 6, y + 4, GOLD);
                return;
            }
            if (icon != null) {
                rect(x + 7, y + 6, 22, 22, CANVAS);
                item(icon, x + 10, y + 9);
                left = x + 34;
            }
            int titleWidth = x + w - left - 6;
            if (Surface.width(title, 10.7f, true) <= titleWidth)
                Surface.label(title, left, y + 4, 10.7f, TEXT, true);
            else fit(title, left, y + 4, titleWidth, TEXT);
            if (detail != null) {
                fit(detail, left, y + 20, w - 14, accent);
                return;
            }
            int keyX = x + w - 6 - kw;
            int space = keyX - left - 3;
            String action =
                    key == null
                            ? Lang.t("craft_hint.set_a_key")
                            : Lang.t("craft_hint.nei_auto_craft");
            if (key != null && width(action) > space)
                action =
                        width(Lang.t("craft_hint.nei_craft")) <= space
                                ? Lang.t("craft_hint.nei_craft")
                                : "NEI";
            fit(action, left, y + 18, keyX - left - 3, DIM);
            Surface.box(keyX, y + 15, kw, 15, 4, 0xff252d33, 0xff434f57);
            Surface.middle(
                    Surface.trim(shortcut, kw - 6, 10, false), keyX, y + 18, kw, 10, GOOD, false);
        } finally {
            end();
        }
    }
}
