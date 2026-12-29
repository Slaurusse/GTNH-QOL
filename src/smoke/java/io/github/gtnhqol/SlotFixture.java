package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;
import static io.github.gtnhqol.Settings.Flag.*;

import static org.lwjgl.opengl.GL11.*;

import codechicken.nei.bookmark.BookmarkItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.init.Items;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ScreenShotHelper;

import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.util.*;

final class SlotFixture {
    static void check(
            Minecraft mc, ScaledResolution size, Storage.Box box, ItemStack iron, ItemStack red) {
        boolean enabled = ENABLED.on, only = STEP_CHESTS.on, frames = SLOT_FRAMES.on;
        GuiScreen old = mc.currentScreen;
        Container previous = mc.thePlayer.openContainer;
        Storage store = Client.store;
        try {
            ENABLED.on = true;
            STEP_CHESTS.on = false;
            InventoryBasic chest = new InventoryBasic("Большой сундук", true, 54);
            int i = 0;
            for (net.minecraft.item.Item item :
                    Arrays.asList(
                            Items.coal,
                            Items.apple,
                            Items.wheat,
                            Items.emerald,
                            Items.stick,
                            Items.gold_ingot,
                            Items.leather,
                            Items.wooden_pickaxe,
                            Items.flint,
                            Items.book,
                            Items.paper,
                            Items.diamond,
                            Items.brick,
                            Items.glowstone_dust,
                            Items.carrot,
                            Items.bowl,
                            Items.bread,
                            Items.bone,
                            Items.clay_ball,
                            Items.quartz,
                            Items.sugar,
                            Items.string,
                            Items.feather,
                            Items.snowball,
                            Items.reeds,
                            Items.dye,
                            Items.arrow,
                            Items.egg,
                            Items.potato,
                            Items.iron_axe,
                            Items.baked_potato,
                            Items.writable_book)) {
                ItemStack sample = new ItemStack(item);
                sample.stackSize = Math.min((i * 7) % 41 + 1, sample.getMaxStackSize());
                chest.setInventorySlotContents(i++, sample);
            }
            int first = 13, second = 29;
            chest.setInventorySlotContents(first, iron.copy());
            chest.setInventorySlotContents(second, red.copy());
            // Same base item, different NBT. Neither this nor the matching player stack may light
            // up.
            chest.setInventorySlotContents(34, iron.copy().setStackDisplayName("Другая деталь"));
            mc.thePlayer.inventory.setInventorySlotContents(0, red.copy());
            GuiChest gui = new GuiChest(mc.thePlayer.inventory, chest);
            mc.currentScreen = gui;
            gui.setWorldAndResolution(mc, size.getScaledWidth(), size.getScaledHeight());
            Container c = gui.inventorySlots;
            store.clear();
            SlotHighlights highlights = new SlotHighlights();
            SLOT_FRAMES.on = true;
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == SlotHighlights.CURRENT);
            assertTrue(highlights.color(c, c.getSlot(second)) == SlotHighlights.LATER);
            store.watch(c, box);
            assertTrue(store.readSlots(c, box, mc.thePlayer.inventory));
            Plan plan = Client.plan;
            plan.update(Collections.emptyList(), store.available());
            store.assign(plan);
            assertTrue(box.take.size() == 2);
            SLOT_FRAMES.on = false;
            draw(mc, gui);
            ByteBuffer off = draw(mc, gui);
            SLOT_FRAMES.on = true;
            ByteBuffer all = draw(mc, gui);
            capture(mc, "slots");
            STEP_CHESTS.on = true;
            ByteBuffer current = draw(mc, gui);
            capture(mc, "slots-current");
            int left = (gui.width - 176) / 2, top = (gui.height - 222) / 2;
            int k = size.getScaleFactor(), active = 0, later = 0;
            ByteBuffer manual =
                    checkManual(mc, gui, chest, highlights, box, first, second, left, top, k);
            captureArea(mc, all, "slots-detail", (left - 6) * k, (top - 6) * k, 188 * k, 234 * k);
            for (int y = top; y < top + 222; y++)
                for (int x = left; x < left + 176; x++) {
                    int color = 0;
                    for (int id : new int[] {first, second}) {
                        Slot slot = c.getSlot(id);
                        int dx = x - left - slot.xDisplayPosition,
                                dy = y - top - slot.yDisplayPosition;
                        if (dx >= -1
                                && dx <= 16
                                && dy >= -1
                                && dy <= 16
                                && (dx == -1 || dx == 16 || dy == -1 || dy == 16))
                            color = id == first ? SlotHighlights.CURRENT : SlotHighlights.LATER;
                    }
                    for (int sy = 0; sy < k; sy++)
                        for (int sx = 0; sx < k; sx++) {
                            int p =
                                    4
                                            * ((mc.displayHeight - 1 - y * k - sy) * mc.displayWidth
                                                    + x * k
                                                    + sx);
                            int baseline = off.getInt(p) >>> 8,
                                    actual = all.getInt(p) >>> 8,
                                    single = current.getInt(p) >>> 8;
                            assertTrue((manual.getInt(p) >>> 8) == single);
                            if (color == 0) {
                                if (baseline != actual || baseline != single)
                                    throw new AssertionError(
                                            "unrelated pixels " + (x - left) + "," + (y - top));
                            } else {
                                if (actual != (color & 0xffffff))
                                    throw new AssertionError(
                                            "expect "
                                                    + Integer.toHexString(color)
                                                    + " got "
                                                    + Integer.toHexString(actual)
                                                    + " at "
                                                    + (x - left)
                                                    + ","
                                                    + (y - top));
                                if (color == SlotHighlights.CURRENT) {
                                    active++;
                                    assertTrue(single == actual);
                                } else {
                                    later++;
                                    assertTrue(single == baseline);
                                }
                            }
                        }
                }
            assertTrue(active == 68 * k * k && later == active);
            System.out.println("QOL_MANUAL_SEARCH_NO_PLAN_2X_NO_DIM_PASSED");
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == SlotHighlights.CURRENT);
            assertTrue(highlights.color(c, c.getSlot(second)) == 0);
            store.nearby.select(plan, new HudSearch("red", Collections.singletonList(red)));
            highlights.onPreDraw(gui);
            assertTrue(
                    highlights.color(c, c.getSlot(first)) == 0
                            && highlights.color(c, c.getSlot(second)) == SlotHighlights.CURRENT);
            assertTrue(highlights.color(c, c.getSlot(81)) == 0);
            store.nearby.focus = null;
            chest.setInventorySlotContents(first, null);
            assertTrue(store.readSlots(c, box, mc.thePlayer.inventory));
            plan.update(
                    Collections.singletonList(BookmarkItem.of(-50, iron.copy())),
                    store.available());
            store.assign(plan);
            highlights.onPreDraw(gui);
            assertTrue(
                    highlights.color(c, c.getSlot(first)) == 0
                            && highlights.color(c, c.getSlot(second)) == SlotHighlights.CURRENT);
            SLOT_FRAMES.on = false;
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(second)) == 0);
            System.out.println("QOL_SLOT_FRAMES_2X_NO_DIM_PASSED");
        } finally {
            mc.currentScreen = old;
            mc.thePlayer.openContainer = previous;
            ENABLED.on = enabled;
            STEP_CHESTS.on = only;
            SLOT_FRAMES.on = frames;
            store.clear();
        }
    }

    private static ByteBuffer checkManual(
            Minecraft mc,
            GuiChest gui,
            InventoryBasic chest,
            SlotHighlights highlights,
            Storage.Box box,
            int first,
            int second,
            int left,
            int top,
            int k) {
        Plan plan = Client.plan;
        BaseLink link = BaseLink.INSTANCE;
        Container c = gui.inventorySlots;
        ItemStack iron = chest.getStackInSlot(first), red = chest.getStackInSlot(second);
        assertTrue(link.pin == null && chest.getStackInSlot(47) == null);
        try {
            // Manual navigation must override the active step, even in current-only mode.
            link.navigate(box, red, 1);
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == 0);
            assertTrue(highlights.color(c, c.getSlot(second)) == SlotHighlights.CURRENT);
            assertTrue(highlights.color(c, c.getSlot(81)) == 0);
            Client.plan = null;
            link.navigate(box, iron, 4);
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == SlotHighlights.CURRENT);
            assertTrue(highlights.color(c, c.getSlot(second)) == 0);
            assertTrue(highlights.color(c, c.getSlot(34)) == 0); // different NBT
            ByteBuffer single = draw(mc, gui);
            ItemStack extra = iron.copy();
            extra.stackSize = 31;
            chest.setInventorySlotContents(47, extra);
            assertTrue(highlights.color(c, c.getSlot(47)) == SlotHighlights.CURRENT);
            captureArea(
                    mc,
                    draw(mc, gui),
                    "manual-search",
                    (left - 6) * k,
                    (top - 6) * k,
                    188 * k,
                    234 * k);
            chest.setInventorySlotContents(47, null);
            assertTrue(highlights.color(c, c.getSlot(47)) == 0);
            SLOT_FRAMES.on = false;
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == 0);
            SLOT_FRAMES.on = true;
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == SlotHighlights.CURRENT);
            link.pin = null;
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(first)) == 0);
            return single;
        } finally {
            SLOT_FRAMES.on = true;
            link.pin = null;
            Client.plan = plan;
            chest.setInventorySlotContents(47, null);
        }
    }

    private static ByteBuffer draw(Minecraft mc, GuiChest gui) {
        glClearColor(.15f, .19f, .24f, 1);
        glDepthMask(true);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        mc.entityRenderer.setupOverlayRendering();
        gui.drawScreen(0, 0, 1);
        ByteBuffer pixels = BufferUtils.createByteBuffer(mc.displayWidth * mc.displayHeight * 4);
        glReadPixels(0, 0, mc.displayWidth, mc.displayHeight, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        assertTrue(glGetError() == GL_NO_ERROR);
        // Keep byte order consistent on all hosts for RGB comparisons.
        return pixels.order(java.nio.ByteOrder.BIG_ENDIAN);
    }

    private static void capture(Minecraft mc, String name) {
        ScreenShotHelper.saveScreenshot(
                mc.mcDataDir,
                "qol-" + name + ".png",
                mc.displayWidth,
                mc.displayHeight,
                mc.getFramebuffer());
    }

    static void checkWarning(Minecraft mc, ToolNotice warning, String binding) {
        ScaledResolution size = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        int k = size.getScaleFactor();
        View.Rect r = View.craftHint(size.getScaledWidth(), (size.getScaledHeight() - 166) / 2);
        assertTrue(k == 2 && r != null && r.h == 34);
        assertTrue(Draw.width(warning.title()) <= r.w - 14 && Draw.width(binding) + 10 <= r.w / 2);
        mc.entityRenderer.setupOverlayRendering();
        CraftHint.renderNotice(r, warning, binding);
        ByteBuffer pixels = BufferUtils.createByteBuffer(mc.displayWidth * mc.displayHeight * 4);
        glReadPixels(0, 0, mc.displayWidth, mc.displayHeight, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        assertTrue(glGetError() == GL_NO_ERROR);
        captureArea(
                mc,
                pixels.order(java.nio.ByteOrder.BIG_ENDIAN),
                "file-warning",
                r.x * k,
                r.y * k,
                r.w * k,
                r.h * k);
        System.out.println("QOL_FILE_WARNING_2X_PASSED");
    }

    private static void captureArea(
            Minecraft mc, ByteBuffer rgba, String name, int x, int y, int w, int h) {
        java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int row = 0; row < h; row++) {
            int offset = ((mc.displayHeight - 1 - y - row) * mc.displayWidth + x) * 4;
            for (int col = 0; col < w; col++)
                image.setRGB(col, row, rgba.getInt(offset + 4 * col) >>> 8);
        }
        try {
            javax.imageio.ImageIO.write(
                    image,
                    "png",
                    new java.io.File(mc.mcDataDir, "screenshots/qol-" + name + ".png"));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }
}
