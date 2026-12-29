package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ScreenShotHelper;

import org.lwjgl.opengl.GL11;

import java.util.*;

final class HudFixture {
    static void check(Minecraft mc, ScaledResolution size) {
        Plan old = Client.plan;
        boolean enabled = ENABLED.on;
        net.minecraft.world.World oldWorld = Client.world;
        net.minecraft.client.gui.GuiScreen previous = mc.currentScreen;
        boolean most = MOST_STOCK.on, left = LEFT.on, load = LOAD_COUNTS.on, smart = SMART.on;
        try {
            ENABLED.on = true;
            MOST_STOCK.on = true;
            LEFT.on = true;
            LOAD_COUNTS.on = true;
            SMART.on = true;
            Storage.Box a = new Storage.Box(), b = new Storage.Box();
            a.x = a.x2 = 1;
            b.x = b.x2 = 8;
            a.contents.add(BookmarkItem.of(-60, new ItemStack(Items.iron_ingot, 2)));
            a.contents.add(BookmarkItem.of(-60, new ItemStack(Items.redstone, 62)));
            b.contents.add(BookmarkItem.of(-60, new ItemStack(Items.iron_ingot, 22)));
            b.contents.add(BookmarkItem.of(-60, new ItemStack(Items.redstone, 1)));
            Plan.Need iron = new Plan.Need(BookmarkItem.of(-62, new ItemStack(Items.iron_ingot)));
            Plan.Need red = new Plan.Need(BookmarkItem.of(-62, new ItemStack(Items.redstone)));
            iron.missing = 23;
            red.missing = 9;
            Storage.reserveLargest(Arrays.asList(a, b), Arrays.asList(iron, red));
            assertTrue(a.take.size() == 2 && b.take.size() == 1 && b.take.get(0).count == 22);
            assertTrue(iron.located == 23 && red.located == 9);
            StepDemand demand = new StepDemand();
            demand.update(Plan.Step.component(iron), Arrays.asList(a, b));
            assertTrue(demand.nearest(v -> v.x).x == 8);
            HudSearch lookup =
                    new HudSearch("iron", Collections.singletonList(iron.item.itemStack));
            lookup.localOnly = true;
            Map<String, Storage.Box> found = new LinkedHashMap<>();
            found.put(a.key(), a);
            found.put(b.key(), b);
            lookup.collect(found, pos -> null);
            assertTrue(lookup.preferred(v -> v.x).x == 8);
            MOST_STOCK.on = false;
            assertTrue(demand.nearest(v -> v.x).x == 1 && lookup.preferred(v -> v.x).x == 1);
            System.out.println("QOL_PREFER_LARGEST_MATCHING_STOCK_PASSED");
            ItemStack wire = new ItemStack(Items.redstone, 2).setStackDisplayName("Провод");
            ItemStack bar = new ItemStack(Items.iron_ingot).setStackDisplayName("Железный слиток");
            ItemStack circuit = new ItemStack(Items.comparator).setStackDisplayName("Схема");
            List<BookmarkItem> entries =
                    Plan.make(
                            Recipe.of(
                                    Collections.singletonList(wire),
                                    "gt.recipe.wiremill",
                                    Arrays.asList(bar, circuit)),
                            13);
            entries.set(2, BookmarkItem.builder(entries.get(2)).factor(0).build());
            Client.plan = new Plan("Демонстрация", entries, Collections.emptySet());
            Client.plan.update(Collections.emptyList());
            Plan.Step step = Client.plan.goal();
            assertTrue(step.runs == 13 && step.want == 26 && step.parts().size() == 2);
            assertTrue(step.parts().stream().anyMatch(p -> p.once == 1 && p.total == 13));
            assertTrue(step.parts().stream().anyMatch(p -> p.reusable && p.total == 1));
            int w = size.getScaledWidth(), h = size.getScaledHeight();
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            Client.overlay.draw(w, h, null, true);
            FlowCapture.save(mc, "inputs-detail", 1200, 266);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-inputs.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            Client.world = mc.theWorld;
            for (int button = 0; button <= 1; button++) {
                HudCursor screen = new HudCursor();
                mc.displayGuiScreen(screen);
                assertTrue(Client.visible() && Nearby.allowed());
                screen.add(8, 8, 90, 25, wire, step);
                screen.mouseClicked(22, 16, button);
                assertTrue(mc.currentScreen != screen && Client.store.nearby.focus != null);
                assertTrue(Client.store.nearby.focus.items.size() == button + 1);
            }
            System.out.println("QOL_SHIFT_INPUTS_AND_CURSOR_RELEASE_PASSED");
            testPicker(mc, w, h);
        } finally {
            ENABLED.on = enabled;
            Client.store.nearby.clear();
            Client.plan = old;
            Client.world = oldWorld;
            LEFT.on = left;
            LOAD_COUNTS.on = load;
            MOST_STOCK.on = most;
            SMART.on = smart;
            if (mc.currentScreen != previous) mc.displayGuiScreen(previous);
        }
    }

    static void testPicker(Minecraft mc, int width, int height) {
        int page = Settings.basePage;
        Set<String> old = new HashSet<>(Settings.exclusions);
        net.minecraft.util.MovingObjectPosition previous = mc.objectMouseOver;
        try {
            Settings.basePage = 4;
            Storage.Box chest = Client.store.locate(11, 64, 5);
            assertTrue(chest != null && chest.chest);
            mc.objectMouseOver =
                    new net.minecraft.util.MovingObjectPosition(
                            11, 64, 5, 1, net.minecraft.util.Vec3.createVectorHelper(11, 64, 5));
            BaseScreen menu = new BaseScreen(null);
            mc.displayGuiScreen(menu);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            menu.drawScreen(0, 0, 1);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-exclude.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            menu.mouseClicked((width + 784) / 2 - 72, (height - 430) / 2 + 95, 0);
            assertTrue(BlockPicker.active() && !Settings.ignored(chest));
            assertTrue(BlockPicker.click(1) && !Settings.ignored(chest) && !BlockPicker.active());
            BlockPicker.beginSelection();
            assertTrue(BlockPicker.click(0) && Settings.ignored(chest) && !BlockPicker.active());
            BlockPicker.beginSelection();
            assertTrue(BlockPicker.click(0) && Settings.ignored(chest));
            Settings.exclude(chest);
            assertTrue(!Settings.ignored(chest));
            BlockPicker.beginSelection(false, true);
            assertTrue(BlockPicker.click(0) && Settings.isLoot(chest));
            BaseScreen loot = new BaseScreen(null);
            mc.displayGuiScreen(loot);
            int x = (width - 784) / 2, y = (height - 430) / 2;
            loot.drawScreen(0, 0, 1);
            loot.mouseClicked(x + 307, y + 94, 0);
            assertTrue(Settings.basePage == 6);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            loot.drawScreen(0, 0, 1);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-loot.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            loot.mouseClicked(x + 61, y + 153, 0);
            assertTrue(!Settings.isLoot(chest));
            Settings.basePage = 4;
            System.out.println("QOL_PICK_LOOT_AND_RESTORE_PASSED");
            machinePicker(mc, width, height, chest);
            System.out.println("QOL_PICK_BLACKLIST_CLICK_CANCEL_AND_RESTORE_PASSED");
        } finally {
            BlockPicker.cancel();
            Settings.basePage = page;
            Settings.exclusions.clear();
            Settings.exclusions.addAll(old);
            Settings.saveExclusions();
            mc.objectMouseOver = previous;
        }
    }

    private static void machinePicker(Minecraft mc, int width, int height, Storage.Box chest) {
        int x = (width - 784) / 2, y = (height - 430) / 2;
        Storage.Box sample = chest.location();
        sample.x = sample.x2 = 18;
        try {
            assertTrue(Settings.excludeMachine(sample, true));
            assertTrue(Settings.machineIgnored(sample) && !Settings.ignored(sample));
            assertTrue(!Settings.excludeMachine(sample, true));
            Storage.Box otherDim = sample.location();
            otherDim.dim++;
            assertTrue(!Settings.machineIgnored(otherDim));
            BaseScreen menu = new BaseScreen(null);
            mc.displayGuiScreen(menu);
            menu.drawScreen(0, 0, 1);
            menu.mouseClicked(x + 178, y + 94, 0);
            assertTrue(Settings.basePage == 5);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            menu.drawScreen(0, 0, 1);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-machine-blacklist.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            menu.mouseClicked(x + 61, y + 153, 0);
            assertTrue(!Settings.machineIgnored(sample));
            menu.drawScreen(0, 0, 1);
            menu.mouseClicked(x + 710, y + 94, 0);
            assertTrue(BlockPicker.active() && BlockPicker.click(0) && BlockPicker.active());
            assertTrue(!Settings.machineIgnored(chest));
            assertTrue(BlockPicker.click(1) && !BlockPicker.active());
            System.out.println("QOL_MACHINE_EXCLUSION_2X_SEPARATE_AND_CANCEL_PASSED");
        } finally {
            Settings.excludeMachine(sample, false);
            Settings.rememberBase(4);
        }
    }

    static void routes(Minecraft mc, Panel live) {
        Panel panel = new Panel();
        panel.gui = live.gui;
        panel.selected = Client.plan.goal().output;
        panel.asked = 8;
        Recipe one =
                Recipe.of(
                        Collections.singletonList(new ItemStack(Items.repeater)),
                        "Верстак",
                        Arrays.asList(
                                new ItemStack(net.minecraft.init.Blocks.redstone_torch, 2),
                                new ItemStack(Items.redstone),
                                new ItemStack(net.minecraft.init.Blocks.stone, 3)));
        Recipe two =
                Recipe.of(
                        Collections.singletonList(new ItemStack(Items.repeater, 2)),
                        "codechicken.nei.recipe.ShapelessRecipeHandler",
                        Arrays.asList(
                                new ItemStack(net.minecraft.init.Blocks.redstone_torch, 4),
                                new ItemStack(Items.redstone, 2),
                                new ItemStack(net.minecraft.init.Blocks.stone, 6)));
        panel.variants =
                Arrays.asList(
                        new Recipes.Option(one, 8, Collections.emptyList()),
                        new Recipes.Option(two, 8, Collections.emptyList()));
        panel.changing = one.getRecipeId();
        panel.show(Panel.Tab.ROUTES);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        mc.entityRenderer.setupOverlayRendering();
        panel.draw(0, 0);
        assertTrue(panel.targets.values().stream().anyMatch(i -> i.getItem() == Items.repeater));
        assertTrue(panel.targets.values().stream().anyMatch(i -> i.getItem() == Items.redstone));
        assertTrue(
                panel.targets.values().stream()
                        .anyMatch(
                                i ->
                                        i.getItem()
                                                == net.minecraft.item.Item.getItemFromBlock(
                                                        net.minecraft.init.Blocks.crafting_table)));
        FlowCapture.save(mc, "chains", mc.displayWidth, mc.displayHeight);
        FlowCapture.save(mc, "chains-detail", 592, 506);
        System.out.println("QOL_CHAINS_ICONS_AND_AMOUNTS_PASSED");
    }
}
