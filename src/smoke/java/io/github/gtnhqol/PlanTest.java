package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkGrid;
import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.GuiCraftingRecipe;
import codechicken.nei.recipe.GuiRecipeTab;
import codechicken.nei.recipe.HandlerInfo;
import codechicken.nei.recipe.Recipe;
import codechicken.nei.recipe.ShapedRecipeHandler;

import cpw.mods.fml.common.*;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.*;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

@Mod(
        modid = "qoltest",
        name = "QOL integration checks",
        version = "test",
        dependencies = "after:gtnhqol")
public class PlanTest {
    private int tick;
    private int lastFrame;
    private java.nio.file.Path oldFolder;

    public static final class TestMachine {
        private final boolean steam;

        TestMachine(boolean steam) {
            this.steam = steam;
        }

        public boolean isElectric() {
            return !steam;
        }

        public boolean isSteampowered() {
            return steam;
        }
    }

    private static View.Hud previewHud(int width, int height, int count) {
        View.Hud hud =
                View.hud(
                        width,
                        height,
                        Math.min(count, Client.plan.tasks.size()),
                        Settings.Flag.LEFT.on);
        return Settings.Flag.LOAD_COUNTS.on ? HudInputs.expand(hud, width, Client.plan) : hud;
    }

    private static class Fixture extends net.minecraft.client.gui.GuiScreen {
        static int frames;
        static Storage.Box chest;
        static HudCursor cursor;
        static Plan preview;
        static ItemStack available;
        static String binding;

        public void initGui() {
            net.minecraft.client.gui.inventory.GuiContainer dimensions =
                    new net.minecraft.client.gui.inventory.GuiContainer(
                            new net.minecraft.inventory.Container() {
                                public boolean canInteractWith(
                                        net.minecraft.entity.player.EntityPlayer p) {
                                    return false;
                                }
                            }) {
                        protected void drawGuiContainerBackgroundLayer(float f, int x, int y) {}
                    };
            dimensions.width = width;
            dimensions.height = height;
            dimensions.mc = mc;
            Client.panel.open(dimensions);
        }

        public void drawScreen(int x, int y, float partial) {
            frames++;
            drawBackground(0);
            if (RecipeBoard.overlay != null) {
                RecipeBoard.overlay.drawScreen(0, 0, partial);
                return;
            }
            if (Client.panel.gui != null) Client.panel.draw(0, 0);
            if (Client.plan != null && Client.plan != preview)
                Client.overlay.draw(width, height, cursor);
            if (Client.plan != null && Client.plan == preview)
                CraftHint.render(
                        View.craftHint(width, (height - 166) / 2),
                        available,
                        Plan.label(available),
                        binding);
            if (cursor != null) {
                View.Rect hud = previewHud(width, height, Settings.limit);
                cursor.drawScreen(hud.x + 36, hud.y + 28, partial);
            }
            if (chest != null) {
                Draw.begin();
                try {
                    Overlay.pickup(chest, new View.Rect((width - 138) / 2, 80, 138, 75));
                } finally {
                    Draw.end();
                }
            }
        }
    }

    // Fixture mirrors GT metatool ore entries (bare metadata), its output NBT and wear API.
    public static final class TestTool extends Item {
        public TestTool() {
            setHasSubtypes(true);
            setMaxStackSize(1);
            setUnlocalizedName("qoltest.tool");
            setTextureName("iron_axe");
        }

        public TestTool getToolStats(ItemStack stack) {
            return this;
        }

        public int getToolDamagePerContainerCraft() {
            return 100;
        }

        @Override
        public boolean hasContainerItem(ItemStack s) {
            return true;
        }

        @Override
        public ItemStack getContainerItem(ItemStack s) {
            return null;
        }
    }

    static final TestTool tool = new TestTool();
    static final String[] types = {
        "HardHammer",
        "File",
        "Saw",
        "Screwdriver",
        "WireCutter",
        "Wrench",
        "Mortar",
        "Knife",
        "SoftMallet"
    };

    @Mod.EventHandler
    public void register(cpw.mods.fml.common.event.FMLPreInitializationEvent e) {
        cpw.mods.fml.common.registry.GameRegistry.registerItem(tool, "tool");
        for (int i = 0; i < types.length; i++)
            OreDictionary.registerOre("craftingTool" + types[i], new ItemStack(tool, 1, i));
    }

    static ItemStack toolStack(int meta, String material, long damage) {
        ItemStack s = new ItemStack(tool, 1, meta);
        NBTTagCompound stats = new NBTTagCompound(), nbt = new NBTTagCompound();
        stats.setString("PrimaryMaterial", material);
        stats.setLong("Damage", damage);
        stats.setLong("MaxDamage", 1000L);
        nbt.setTag("GT.ToolStats", stats);
        s.setTagCompound(nbt);
        return s;
    }

    static Plan demand(int meta, int runs) {
        Recipe r =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.apple)),
                        "test.tools",
                        Arrays.asList(new ItemStack(tool, 1, meta)));
        return new Plan("Test", Plan.make(r, runs), Collections.emptySet());
    }

    void toolsAndStation() throws Exception {
        ShapedRecipeHandler handler = new ShapedRecipeHandler();
        String id = handler.getHandlerId();
        HandlerInfo old =
                GuiRecipeTab.handlerMap.put(
                        id, new HandlerInfo(id, "Minecraft", "minecraft", false, null));
        GuiCraftingRecipe.serialCraftingHandlers.add(handler);
        List<IRecipe> recipes = CraftingManager.getInstance().getRecipeList();
        List<IRecipe> temporary = new ArrayList<>();
        boolean auto = Settings.Flag.AUTO.on, enabled = Settings.Flag.TOOLS.on;
        String oldMaterial = Settings.material;
        Settings.material = Settings.STEEL;
        Settings.Flag.TOOLS.on = true;
        Settings.Flag.AUTO.on = false;
        try {
            for (int i = 0; i < types.length; i++) {
                for (int n = 0; n < (i == 0 ? 70 : 1); n++) {
                    temporary.add(
                            new ShapedRecipes(
                                    1,
                                    1,
                                    new ItemStack[] {new ItemStack(Items.gold_ingot)},
                                    toolStack(i, "StainlessSteel", 0)));
                }
                for (String m : new String[] {"Manasteel", "VanadiumSteel", "Iron"})
                    temporary.add(
                            new ShapedRecipes(
                                    1,
                                    1,
                                    new ItemStack[] {new ItemStack(Items.iron_ingot)},
                                    toolStack(i, m, 0)));
                if (i < types.length - 1)
                    temporary.add(
                            new ShapedRecipes(
                                    1,
                                    1,
                                    new ItemStack[] {new ItemStack(Items.iron_ingot)},
                                    toolStack(i, "Steel", 0)));
            }
            recipes.addAll(temporary);
            for (int i = 0; i < types.length; i++) {
                Plan p = demand(i, 4);
                p.update(Collections.emptyList());
                assertTrue(SteelTools.tool(p.needs.get(0).item));
                if (i == types.length - 1) {
                    assertTrue(!Recipes.expand(p, Collections.emptyList()));
                    assertTrue(p.needs.get(0).noSteel);
                    continue;
                }
                if (!Recipes.expand(p, Collections.emptyList()))
                    throw new AssertionError("not found: " + types[i]);
                p.update(Collections.emptyList());
                assertEquals(2, p.steps.size());
                Plan.Step step = p.steps.get(0);
                assertTrue(SteelTools.steel(step.output.itemStack));
                assertEquals(i, step.output.itemStack.getItemDamage());
                assertEquals(1, step.runs);
                checkHiddenTools(p, i);
                List<BookmarkItem> ready =
                        Collections.singletonList(
                                BookmarkItem.of(-50, toolStack(i, "Bronze", 100)));
                p.update(ready);
                assertTrue(
                        p.steps.stream()
                                .noneMatch(
                                        a -> SteelTools.steel(a.output.itemStack) && a.runs > 0));
                Plan f = demand(i, 4);
                f.update(ready);
                assertTrue(!Recipes.expand(f, ready));
            }
            System.out.println("QOL_STEEL_TOOLS_PASSED " + Arrays.toString(types));
            Plan wear = demand(0, 12);
            List<BookmarkItem> worn =
                    Collections.singletonList(BookmarkItem.of(-50, toolStack(0, "Bronze", 900)));
            wear.update(worn);
            assertTrue(Recipes.expand(wear, worn));
            wear.update(worn);
            assertEquals(2, wear.steps.get(0).runs);
            assertTrue(!SteelTools.usable(toolStack(0, "Steel", 1000)));
            Settings.Flag.TOOLS.on = false;
            Plan disabled = demand(2, 1);
            disabled.update(Collections.emptyList());
            assertTrue(!Recipes.expand(disabled, Collections.emptyList()));
            Settings.Flag.TOOLS.on = true;
            System.out.println("QOL_TOOL_WEAR_PASSED");
            stationChecks();
            switchMaterial();
        } finally {
            recipes.removeAll(temporary);
            Settings.Flag.AUTO.on = auto;
            Settings.Flag.TOOLS.on = enabled;
            Settings.material = oldMaterial;
            GuiCraftingRecipe.serialCraftingHandlers.remove(handler);
            if (old == null) GuiRecipeTab.handlerMap.remove(id);
            else GuiRecipeTab.handlerMap.put(id, old);
        }
    }

    void checkHiddenTools(Plan p, int meta) {
        boolean hide = Settings.Flag.HIDE_TOOLS.on;
        try {
            Settings.Flag.HIDE_TOOLS.on = true;
            int count = p.entries.size();
            p.update(Collections.emptyList());
            assertEquals(2, p.steps.size());
            assertEquals(1, p.visibleSteps.size());
            assertTrue(p.current() == p.goal() && p.current().visibleInputs.isEmpty());
            assertTrue(!p.complete && !p.current().inputs.isEmpty() && !p.needs.isEmpty());
            assertTrue(p.needs.stream().allMatch(n -> n.hidden));
            Nearby nearby = new Nearby();
            nearby.collect(p);
            assertEquals(1, nearby.wanted.size());
            assertTrue(nearby.wanted.values().iterator().next().getItem() == Items.apple);
            Plan direct = demand(meta, 1);
            direct.update(Collections.emptyList());
            assertTrue(direct.needs.get(0).hidden && direct.current().visibleInputs.isEmpty());
            assertTrue(Recipes.expand(direct, Collections.emptyList()));
            direct.update(Collections.emptyList());
            assertEquals(2, direct.steps.size());
            Recipe goal =
                    Recipe.of(
                            Arrays.asList(toolStack(meta, "Steel", 0)),
                            "test.explicit",
                            Arrays.asList(new ItemStack(Items.iron_ingot)));
            Plan explicit = new Plan("target", Plan.make(goal, 1), Collections.emptySet());
            explicit.update(Collections.emptyList());
            assertTrue(
                    explicit.current() == explicit.goal()
                            && explicit.current() != null
                            && !explicit.needs.get(0).hidden);
            Settings.Flag.HIDE_TOOLS.on = false;
            p.update(Collections.emptyList());
            assertEquals(count, p.entries.size());
            assertEquals(2, p.visibleSteps.size());
            assertTrue(p.current() == p.steps.get(0) && !p.needs.get(0).hidden);
            if (meta == 2) System.out.println("QOL_HIDE_TOOLS_PASSED");
        } finally {
            Settings.Flag.HIDE_TOOLS.on = hide;
        }
    }

    void switchMaterial() {
        Plan p = demand(0, 3);
        p.update(Collections.emptyList());
        assertTrue(Recipes.expand(p, Collections.emptyList()));
        p.update(Collections.emptyList());
        assertTrue(
                "Steel"
                        .equals(
                                SteelTools.stats(p.steps.get(0).output.itemStack)
                                        .getString("PrimaryMaterial")));
        Favorites.Entry saved = Favorites.save(p, "Сталь");
        Client.plan = p;
        try {
            Settings.Flag.TOOLS.toggle();
            assertTrue(Settings.Flag.TOOLS.on && "StainlessSteel".equals(Settings.material));
            assertEquals(2, p.entries.size());
            Plan stainless = Favorites.load(saved);
            assertEquals(2, stainless.entries.size());
            stainless.update(Collections.emptyList());
            assertTrue(Recipes.expand(stainless, Collections.emptyList()));
            stainless.update(Collections.emptyList());
            assertTrue(
                    "StainlessSteel"
                            .equals(
                                    SteelTools.stats(stainless.steps.get(0).output.itemStack)
                                            .getString("PrimaryMaterial")));
            Client.plan = stainless;
            for (String m : new String[] {"Manasteel", "VanadiumSteel", "Iron"}) {
                Settings.Flag.TOOLS.toggle();
                assertTrue(Settings.Flag.TOOLS.on && m.equals(Settings.material));
                Plan metal = Favorites.load(saved);
                metal.update(Collections.emptyList());
                assertTrue(Recipes.expand(metal, Collections.emptyList()));
                metal.update(Collections.emptyList());
                assertTrue(
                        m.equals(
                                SteelTools.stats(metal.steps.get(0).output.itemStack)
                                        .getString("PrimaryMaterial")));
                Client.plan = metal;
            }
            System.out.println("QOL_MANASTEEL_VANADIUM_STEEL_IRON_PASSED");
            Settings.Flag.TOOLS.toggle();
            assertTrue(!Settings.Flag.TOOLS.on && stainless.toolSteps.isEmpty());
            Settings.Flag.AUTO.on = true;
            Plan off = Favorites.load(saved);
            off.frozen = false;
            off.update(Collections.emptyList());
            assertTrue(!Recipes.expand(off, Collections.emptyList()));
            assertEquals(2, off.entries.size());
            Settings.Flag.TOOLS.toggle();
            assertTrue(Settings.Flag.TOOLS.on && Settings.STEEL.equals(Settings.material));
            System.out.println(
                    "QOL_MATERIAL_SWITCH_PASSED Steel / StainlessSteel / Manasteel / VanadiumSteel"
                            + " / Iron / Off");
        } finally {
            Client.clearPlan();
        }
    }

    void stationChecks() throws Exception {
        java.net.URL jar = new java.io.File(System.getProperty("qol.test.tinkers")).toURI().toURL();
        try (java.net.URLClassLoader loader =
                new java.net.URLClassLoader(
                        new java.net.URL[] {jar}, getClass().getClassLoader())) {
            Class<?> actual = loader.loadClass("tconstruct.tools.gui.ChestSlot");
            java.lang.reflect.Constructor<?> side =
                    actual.getConstructor(
                            IInventory.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class);
            Container c =
                    new Container() {
                        public boolean canInteractWith(EntityPlayer p) {
                            return true;
                        }
                    };
            Station s = new Station(c);
            InventoryBasic player = new InventoryBasic("Player", true, 1);
            player.setInventorySlotContents(0, new ItemStack(Items.stick, 3));
            InventoryCrafting matrix = new InventoryCrafting(c, 3, 3);
            matrix.setInventorySlotContents(0, new ItemStack(Items.stick, 2));
            InventoryCraftResult output = new InventoryCraftResult();
            output.setInventorySlotContents(0, new ItemStack(Items.apple, 10));
            InventoryBasic left = new InventoryBasic("Left", true, 27),
                    right = new InventoryBasic("Right", true, 27);
            left.setInventorySlotContents(0, new ItemStack(Items.stick, 5));
            Plan p = demand(1, 2);
            Station before = new Station(c);
            for (IInventory inv : Arrays.asList(left, right))
                before.accept((Slot) side.newInstance(inv, 0, 0, 0, 0, 0), player, null);
            List<BookmarkItem> previousStock = new ArrayList<>();
            for (ItemStack item : before.combine(new ItemStack[] {player.getStackInSlot(0)}))
                if (item != null) previousStock.add(BookmarkItem.of(-50, item));
            p.update(previousStock);
            assertTrue(p.toolNotice != null && p.toolNotice.name.equals("Напильник"));
            right.setInventorySlotContents(0, toolStack(1, "Bronze", 100));
            s.accept(new Slot(player, 0, 0, 0), player, null);
            s.accept(new Slot(output, 0, 0, 0), player, null);
            s.accept(new Slot(matrix, 0, 0, 0), player, null);
            for (IInventory inv : Arrays.asList(left, right, left))
                s.accept((Slot) side.newInstance(inv, 0, 0, 0, 0, 0), player, null);
            ItemStack[] captured = s.combine(new ItemStack[] {player.getStackInSlot(0)});
            assertEquals(4, captured.length);
            int sticks = 0;
            List<BookmarkItem> live = new ArrayList<>();
            for (ItemStack item : captured) {
                assertTrue(item.getItem() != Items.apple);
                if (item.getItem() == Items.stick) sticks += item.stackSize;
                live.add(BookmarkItem.of(-50, item));
            }
            assertEquals(10, sticks);
            p.update(live);
            assertTrue(p.toolNotice == null);
            System.out.println("QOL_TINKERS_FILE_WARNING_REFRESH_PASSED");
            assertTrue(!Recipes.expand(p, live));
            assertTrue(p.needs.stream().allMatch(n -> n.free() == 0));
            p.update(Collections.emptyList());
            assertTrue(Recipes.expand(p, Collections.emptyList()));
            // NEI's actual execution iterator must also see the chest and skip tool production.
            c.inventorySlots.add(new SlotCrafting(null, matrix, output, 0, 0, 0));
            c.inventorySlots.add(new Slot(player, 0, 0, 0));
            c.inventorySlots.add(new Slot(matrix, 0, 0, 0));
            c.inventorySlots.add((Slot) side.newInstance(left, 0, 0, 0, 0, 0));
            c.inventorySlots.add((Slot) side.newInstance(right, 0, 0, 0, 0, 0));
            net.minecraft.client.gui.inventory.GuiContainer gui =
                    new net.minecraft.client.gui.inventory.GuiContainer(c) {
                        protected void drawGuiContainerBackgroundLayer(float f, int a, int b) {}
                    };
            gui.mc = Minecraft.getMinecraft();
            codechicken.nei.ItemStackAmount amount = codechicken.nei.ItemStackAmount.of(gui);
            assertEquals(10, amount.getOrDefault(new ItemStack(Items.stick), 0L));
            assertEquals(0, amount.getOrDefault(new ItemStack(Items.apple), 0L));
            assertEquals(1, amount.getOrDefault(right.getStackInSlot(0), 0L));
            Plan.Trace trace = p.fresh();
            trace.createMasterRoot();
            codechicken.nei.recipe.chain.RecipeChainIterator it =
                    new codechicken.nei.recipe.chain.RecipeChainIterator(
                            trace, Collections.emptyList());
            it.updateInventory(amount);
            boolean main = false;
            while (it.hasNext()) {
                for (Recipe.RecipeId id : it.next().keySet()) {
                    if (p.targets.containsKey(id)) main = true;
                    assertTrue(!p.toolSteps.contains(id));
                }
            }
            assertTrue(main);
            System.out.println("QOL_NEI_STATION_ITERATOR_PASSED");
            System.out.println("QOL_TINKERS_CHEST_PASSED " + actual.getName());
        }
    }

    void chain() {
        List<BookmarkItem> rows = new ArrayList<>();
        rows.addAll(
                Plan.make(
                        Recipe.of(
                                Arrays.asList(new ItemStack(Items.repeater)),
                                "Верстак",
                                Arrays.asList(
                                        new ItemStack(Blocks.redstone_torch, 2),
                                        new ItemStack(Items.redstone),
                                        new ItemStack(Blocks.stone, 3))),
                        8));
        rows.addAll(
                Plan.make(
                        Recipe.of(
                                Arrays.asList(new ItemStack(Blocks.redstone_torch)),
                                "Верстак",
                                Arrays.asList(
                                        new ItemStack(Items.stick), new ItemStack(Items.redstone))),
                        1));
        rows.addAll(
                Plan.make(
                        Recipe.of(
                                Arrays.asList(new ItemStack(Items.stick, 4)),
                                "Верстак",
                                Arrays.asList(new ItemStack(Blocks.planks, 2))),
                        1));
        rows.addAll(
                Plan.make(
                        Recipe.of(
                                Arrays.asList(new ItemStack(Blocks.planks, 4)),
                                "Верстак",
                                Arrays.asList(new ItemStack(Blocks.log))),
                        1));
        rows.addAll(
                Plan.make(
                        Recipe.of(
                                Arrays.asList(new ItemStack(Blocks.stone)),
                                "Печь",
                                Arrays.asList(new ItemStack(Blocks.cobblestone))),
                        1));
        Plan p = new Plan("NEI", rows, Collections.emptySet());
        p.update(Collections.emptyList());
        assertEquals(5, p.steps.size());
        Favorites.save(p, "Повторители для автоматики");
    }

    void sample(String name, ItemStack product, int batch, ItemStack... inputs) {
        Recipe r = Recipe.of(Arrays.asList(product), "Верстак", Arrays.asList(inputs));
        Plan p = Recipes.single(r, "Тест");
        p.batch = batch;
        p.update(Collections.emptyList());
        Favorites.save(p, name);
    }

    static void assertEquals(long x, long y) {
        if (x != y) throw new AssertionError(x + " != " + y);
    }

    static void assertTrue(boolean b) {
        if (!b) throw new AssertionError();
    }

    @Mod.EventHandler
    public void start(FMLInitializationEvent e) {
        FMLCommonHandler.instance().bus().register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (tick == 0 && !(mc.currentScreen instanceof GuiMainMenu)) return;
        // A slow first frame may cause ten client ticks to run without rendering a menu.
        if (tick > 0 && tick < 43 && mc.currentScreen instanceof Fixture) {
            if (lastFrame == Fixture.frames) return;
            lastFrame = Fixture.frames;
        }
        try {
            if (++tick == 1) {
                Lang.select("ru_RU");
                mc.gameSettings.guiScale = 2;
                oldFolder = Favorites.folder;
                Favorites.folder = java.nio.file.Files.createTempDirectory("qol-fixture");
                Settings.Flag.SMART.on = false;
                inventoryAndBatchRounding();
                activeStep();
                stepNavigation();
                RouteFixture.check(mc);
                findItReplies();
                System.out.println("QOL_CALCULATIONS_PASSED");
                toolsAndStation();
                LoadFixture.check();
                smartTests();
                WorkbenchFixture.check();
                PlateFixture.check();
                favoriteComponents();
                Favorites.folder = java.nio.file.Files.createTempDirectory("qol-favorites");
                sample(
                        "Освещение шахты",
                        new ItemStack(net.minecraft.init.Blocks.torch, 4),
                        16,
                        new ItemStack(Items.stick),
                        new ItemStack(Items.coal));
                sample(
                        "Вагоны для руды",
                        new ItemStack(Items.minecart),
                        3,
                        new ItemStack(Items.iron_ingot, 5));
                sample(
                        "Рельсы для ветки на север",
                        new ItemStack(net.minecraft.init.Blocks.rail, 16),
                        8,
                        new ItemStack(Items.iron_ingot, 6),
                        new ItemStack(Items.stick));
                chain();
                FavoriteLibrary demo = new FavoriteLibrary();
                assertEquals(4, demo.filter(FavoriteLibrary.NONE, "").size());
                demo.name(null, "LV");
                demo.name(null, "MV");
                for (Favorites.Entry entry : demo.entries) {
                    if (entry.recipes == 5 || entry.name.startsWith("Освещение"))
                        demo.assign(entry, "LV");
                    else if (entry.name.startsWith("Вагоны")) demo.assign(entry, "MV");
                }
                mc.displayGuiScreen(new Fixture());
            } else if (tick == 7) {
                Panel panel = Client.panel;
                panel.book.library.categories.addAll(
                        Arrays.asList(
                                "HV",
                                "EV",
                                "IV",
                                "LV · Двигатели",
                                "LV · Схемы",
                                "MV · Схемы",
                                "Инструменты",
                                "Провода",
                                "Сплавы"));
                panel.click(panel.x + 23, panel.y + 39, 0);
                assertTrue(panel.book.picker != null);
            } else if (tick == 11) {
                assertTrue(Client.panel.book.picker != null);
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-picker.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                for (char c : "lv".toCharArray()) Client.panel.book.type(c, 0);
            } else if (tick == 14) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-picker-search.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Client.panel.book.type((char) 0, org.lwjgl.input.Keyboard.KEY_ESCAPE);
                Client.panel.show(Panel.Tab.FAVORITES);
            } else if (tick == 18) {
                Panel panel = Client.panel;
                assertEquals(4, panel.book.shown.size());
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-favorites.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                libraryControls(panel);
                Favorites.Entry expected = panel.book.shown.get(0);
                panel.click(panel.x + panel.w - 70, panel.book.firstRowTop + 10, 0);
                assertTrue(
                        Client.plan == null
                                && panel.tab == Panel.Tab.FAVORITES
                                && expected.preferred);
                assertTrue(java.nio.file.Files.exists(Favorites.folder.resolve("defaults.gz")));
                System.out.println("QOL_FAVORITE_X1_BUTTON_PASSED");
                panel.click(panel.x + 25, panel.book.firstRowTop + 10, 0);
                assertTrue(Client.plan != null && Client.plan.source.equals(expected.name));
                assertEquals(expected.count, Client.plan.goal().want);
                assertTrue(panel.tab == Panel.Tab.MACHINES && !Client.ownedCraft);
                assertEquals(5, Client.plan.steps.size());
                assertTrue(!Recipes.expand(Client.plan, Client.stock));
                MachineIcon.prepare(Client.plan);
                assertEquals(5, Client.plan.icons.size());
                assertTrue(
                        Client.plan.icons.get(Client.plan.current().id).stack.getItem()
                                == Item.getItemFromBlock(Blocks.crafting_table));
                assertTrue(
                        Client.plan.icons.values().stream()
                                .anyMatch(
                                        i ->
                                                i.stack != null
                                                        && i.stack.getItem()
                                                                == Item.getItemFromBlock(
                                                                        Blocks.furnace)));
                MachineIcon best =
                        MachineIcon.pick(MachineIcon.NONE, new ItemStack(Blocks.cobblestone), 0, 1);
                assertTrue(best.stack == null);
                best = MachineIcon.pick(best, new ItemStack(Blocks.iron_block), 2, 1);
                best = MachineIcon.pick(best, new ItemStack(Blocks.gold_block), 1, 1);
                assertEquals(1, best.tier);
                assertTrue(
                        MachineIcon.pick(MachineIcon.NONE, new ItemStack(Blocks.iron_block), 1, 2)
                                        .stack
                                == null);
                assertTrue(!MachineIcon.electric(new TestMachine(true)));
                assertTrue(MachineIcon.electric(new TestMachine(false)));
                System.out.println("QOL_MACHINE_TIERS_PASSED");
                System.out.println("QOL_CLICK_PASSED " + expected.name);
            } else if (tick == 21) {
                Panel panel = Client.panel;
                HudFixture.routes(mc, panel);
                Lang.select("en_US");
                panel.click(panel.x + panel.w / 2, panel.y + panel.h - 17, 0);
                RecipeBoard b = RecipeBoard.overlay;
                assertTrue(b != null && b.host == panel.gui);
                // This fixture checks the free layout. StageFixture exercises the grouped layout.
                if (b.graph.grouped) b.toggleGrouping();
                assertEquals(5, b.graph.nodes.size());
                assertEquals(4, b.graph.wires.size());
                assertEquals(8, b.graph.goal.recipe.want);
                assertEquals(16, b.graph.goal.inputs.get(0).amount);
                assertTrue(b.graph.goal.inputs.get(0).links.size() == 1);
                for (RecipeGraph.Link wire : b.graph.wires) {
                    assertTrue(wire.to.x > wire.from.x);
                    assertTrue(!wire.path.shortcut);
                    assertTrue(
                            Plan.same(
                                    wire.from.outputs.get(wire.output).stack,
                                    wire.to.inputs.get(wire.input).stack));
                }
                for (RecipeGraph.Node n : b.graph.nodes) {
                    assertTrue(
                            b.screenX(n.x) >= b.left
                                    && b.screenX(n.x + RecipeGraph.WIDTH) <= b.width);
                    assertTrue(
                            b.screenY(n.y) >= RecipeBoard.BAR
                                    && b.screenY(n.y + n.height) <= b.height - RecipeBoard.FOOT);
                    for (RecipeGraph.Node m : b.graph.nodes)
                        if (m != n)
                            assertTrue(
                                    !new View.Rect(n.x, n.y, RecipeGraph.WIDTH, n.height)
                                            .overlaps(
                                                    new View.Rect(
                                                            m.x,
                                                            m.y,
                                                            RecipeGraph.WIDTH,
                                                            m.height)));
                }
                System.out.println("QOL_DIAGRAM_AUTO_LAYOUT_2X_PASSED");
            } else if (tick == 24) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-diagram-en.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                RecipeBoard b = RecipeBoard.overlay;
                Lang.select("ru_RU");
                FlowCapture.check(b, mc);
                int x = b.cx() + 58, y = b.cy() - 72;
                double sx = b.worldX(x), sy = b.worldY(y), z = b.zoom;
                b.wheel(x, y, 120);
                b.animate(System.nanoTime() + 150000000L);
                assertTrue(
                        b.zoom > z
                                && Math.abs(sx - b.worldX(x)) < 0.001
                                && Math.abs(sy - b.worldY(y)) < 0.001);
                b.wheel(x, y, -120);
                b.animate(System.nanoTime() + 150000000L);
                assertTrue(Math.abs(z - b.zoom) < 0.001);
                for (int notch = 0; notch < 5; notch++) b.wheel(x, y, 120);
                b.animate(System.nanoTime() + 160000000L);
                assertTrue(Math.abs(b.zoom - 2 * z) < 0.001 && Math.abs(b.worldX(x) - sx) < .001);
                b.fitAll();
                double startPan = b.panY;
                b.mouseClicked(b.cx(), RecipeBoard.BAR + 12, 0);
                b.mouseMovedOrUp(b.cx(), RecipeBoard.BAR + 32, 0);
                assertTrue(Math.abs(b.panY - startPan - 20) < .001);
                b.fitAll();
                RecipeGraph.Node target = b.graph.goal;
                x = b.screenX(target.x + 26);
                y = b.screenY(target.portY(0));
                b.mouseClicked(x, y, 0);
                b.mouseMovedOrUp(x, y, 0);
                assertTrue(b.selected == target.inputs.get(0).links.get(0));
                assertTrue(b.zoom > z);
                System.out.println("QOL_DIAGRAM_ZOOM_AND_INPUT_PASSED");
            } else if (tick == 27) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-diagram-zoom.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                RecipeBoard b = RecipeBoard.overlay;
                int x = b.screenX(b.selected.x + RecipeGraph.WIDTH - 20),
                        y = b.screenY(b.selected.portY(0));
                b.mouseClicked(x, y, 0);
                b.mouseMovedOrUp(x, y, 0);
                assertTrue(b.selected == b.graph.goal);
                b.mouseClicked(x, y, 1);
                assertTrue(b.selected != b.graph.goal);
                x = b.cx();
                y = b.cy();
                double before = b.panX;
                b.mouseClicked(x, y, 2);
                b.mouseClickMove(x + 55, y, 2, 100);
                b.mouseMovedOrUp(x + 55, y, 2);
                assertTrue(Math.abs(b.panX - before - 55) < .001);
                b.focus(b.selected, false);
                int origin = b.selected.x;
                b.mouseClicked(x, y, 0);
                b.mouseMovedOrUp(x + 70, y, 0);
                assertTrue(b.selected.x > origin);
                b.graph.arrange();
                assertEquals(origin, b.selected.x);
                boolean enabled = Settings.Flag.ENABLED.on;
                Settings.Flag.ENABLED.on = true;
                int key = Client.Action.DIAGRAM.key.getKeyCode();
                Client.Action.DIAGRAM.key.setKeyCode(org.lwjgl.input.Keyboard.KEY_J);
                assertTrue(new Client().keyTyped(b.host, 'j', org.lwjgl.input.Keyboard.KEY_J));
                Client.Action.DIAGRAM.key.setKeyCode(key);
                Settings.Flag.ENABLED.on = enabled;
                assertTrue(
                        RecipeBoard.overlay == null
                                && Client.panel.gui == b.host
                                && b.graph.plan == Client.plan);
                Plan existing = Favorites.load(Favorites.list().get(0));
                existing.update(
                        Collections.singletonList(
                                BookmarkItem.of(-50, new ItemStack(Blocks.redstone_torch, 16))));
                RecipeGraph all = new RecipeGraph(existing);
                assertEquals(5, all.nodes.size());
                assertEquals(4, all.wires.size());
                assertTrue(all.goal.inputs.get(0).links.get(0).ready());
                assertTrue(!all.goal.ready());
                System.out.println("QOL_DIAGRAM_PAN_OUTPUT_AND_RETURN_PASSED");
            } else if (tick == 30) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-restored.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                ItemStack target =
                        Client.panel.stackAt(
                                Client.panel.x + 11, Client.panel.y + Client.panel.h - 42);
                assertTrue(
                        target != null
                                && Plan.same(target, Client.plan.current().output.itemStack));
                Fixture.chest = new Storage.Box();
                Fixture.chest.name = "FindIt";
                Fixture.chest.x = 32;
                Fixture.chest.y = 64;
                Fixture.chest.z = -8;
                Fixture.chest.add(target, 0);
                System.out.println("QOL_NEI_PANEL_STACK_PASSED");
            } else if (tick == 34) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-search.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Fixture.chest = null;
                Fixture.cursor = new HudCursor();
                Fixture.cursor.setWorldAndResolution(
                        mc, mc.currentScreen.width, mc.currentScreen.height);
                assertTrue(!Fixture.cursor.doesGuiPauseGame() && !Fixture.cursor.allowUserInput);
            } else if (tick == 37) {
                HudCursor cursor = Fixture.cursor;
                View.Rect hud = previewHud(cursor.width, cursor.height, 5);
                HudCursor.Target bottom = cursor.at(hud.x + 40, hud.y + hud.h - 26);
                assertTrue(bottom != null && bottom.step == Client.plan.current());
                assertTrue(cursor.at(hud.x - 1, hud.y + 30) == null);
                HudCursor.Target row = cursor.at(hud.x + 36, hud.y + 28);
                assertTrue(row != null && row.step == Client.plan.goal());
                HudSearch left = row.selection(false), right = row.selection(true);
                assertEquals(1, left.items.size());
                assertTrue(left.items.values().iterator().next().getItem() == Items.repeater);
                assertEquals(3, right.items.size());
                assertTrue(
                        right.items.values().stream()
                                .noneMatch(i -> i.getItem() == Items.repeater));
                assertTrue(
                        right.items.values().stream().anyMatch(i -> i.getItem() == Items.redstone));
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-cursor.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Fixture.cursor = null;
                System.out.println("QOL_CURSOR_HIT_TARGETS_PASSED");
                Settings.Flag.SMART.on = true;
                Client.plan.update(
                        Collections.singletonList(
                                BookmarkItem.of(-50, new ItemStack(Items.redstone, 8))));
                MachineIcon.prepare(Client.plan);
            } else if (tick == 40) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-smart.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Client.panel.show(Panel.Tab.FAVORITES);
            } else if (tick == 42) {
                Panel panel = Client.panel;
                BookmarkGrid grid = codechicken.nei.ItemPanels.bookmarkPanel.getGrid();
                int start = grid.size();
                int expected = Client.plan.entries.size();
                Plan previous = Client.plan;
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-categories.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                panel.click(panel.x + panel.w - 42, panel.book.firstRowTop + 10, 0);
                assertTrue(panel.gui == null && Client.plan != previous);
                assertTrue(!Client.ownedCraft);
                assertEquals(5, Client.plan.steps.size());
                assertEquals(start + expected, grid.size());
                Favorites.restore(grid, Client.plan);
                assertEquals(start + expected, grid.size());
                System.out.println("QOL_NEI_CLICK_PASSED");
                Favorites.folder = oldFolder;
                HudCursor screen = new HudCursor();
                mc.displayGuiScreen(screen);
                screen.keyTyped('x', org.lwjgl.input.Keyboard.KEY_X);
                assertTrue(mc.currentScreen == screen);
                assertEquals(
                        org.lwjgl.input.Keyboard.KEY_RSHIFT, Client.Action.CURSOR.key.getKeyCode());
                screen.keyTyped((char) 0, org.lwjgl.input.Keyboard.KEY_RSHIFT);
                assertTrue(mc.currentScreen != screen);
                mc.displayGuiScreen(screen);
                screen.keyTyped((char) 0, org.lwjgl.input.Keyboard.KEY_ESCAPE);
                assertTrue(mc.currentScreen != screen);
                System.out.println("QOL_CURSOR_TOGGLE_PASSED");
                checkStepSetting();
                mc.displayGuiScreen(new GuiMainMenu());
            } else if (tick == 43) {
                mc.displayGuiScreen(new Options(null));
            } else if (tick == 59) {
                if (!(mc.currentScreen instanceof Options)) throw new AssertionError("no menu");
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-menu.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                System.out.println(
                        "QOL_MUI_PASSED " + mc.currentScreen.width + "x" + mc.currentScreen.height);
                assertTrue(!Lang.russian());
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-menu-en.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Options.Menu settings = (Options.Menu) ((Options) mc.currentScreen).getScreen();
                Settings.toggleLanguage();
                settings.rebuild = true;
            } else if (tick == 64) {
                assertTrue(Lang.russian());
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-menu-ru.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Settings.material = Settings.STAINLESS;
            } else if (tick == 68) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-stainless.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Settings.material = Settings.STEEL;
                Options.Menu menu = (Options.Menu) ((Options) mc.currentScreen).getScreen();
                menu.binds = true;
                menu.rebuild = true;
            } else if (tick == 79) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-bindings.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                assertTrue(Client.Action.REFRESH.key != Client.Action.FIND.key);
                System.out.println("QOL_RESCAN_BIND_PASSED");
                boolean original = Settings.Flag.ENABLED.on;
                if (!original) Settings.Flag.ENABLED.toggle();
                Settings.Flag.ENABLED.toggle();
                assertTrue(
                        !Settings.Flag.ENABLED.on
                                && Client.plan == null
                                && Client.panel.gui == null);
                if (original) Settings.Flag.ENABLED.toggle();
                System.out.println("QOL_DISABLED_PASSED");
                Client.plan = longPlan();
                MachineIcon.prepare(Client.plan);
                mc.displayGuiScreen(new Fixture());
                Fixture.cursor = new HudCursor();
                Fixture.cursor.setWorldAndResolution(
                        mc, mc.currentScreen.width, mc.currentScreen.height);
            } else if (tick == 85) {
                HudCursor cursor = Fixture.cursor;
                View.Hud h = previewHud(cursor.width, cursor.height, Settings.limit);
                assertEquals(15, h.rows);
                assertEquals(29, h.rowHeight);
                assertEquals(17, cursor.targets.size());
                for (int i = 0; i < h.rows; i++) {
                    Plan.Step step = Client.plan.tasks.get(i);
                    assertTrue(cursor.at(h.x + 24, h.top(i)).step == step);
                    assertTrue(cursor.at(h.x + 24, h.top(i) + h.rowHeight - 1).step == step);
                }
                assertTrue(cursor.at(h.x + 20, h.y + h.h - 7).step == Client.plan.current());
                assertTrue(cursor.at(h.x + 20, h.y + h.h + 1) == null);
                System.out.println("QOL_HUD_15_HIT_TARGETS_PASSED");
                Fixture.cursor = null;
            } else if (tick == 88) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-15.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                Client.plan = Fixture.preview;
                Client.panel.show(Panel.Tab.MACHINES);
            } else if (tick == 93) {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        "qol-autocraft.png",
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
                SlotFixture.checkWarning(mc, WorkbenchFixture.warning, Fixture.binding);
                checkMachineTranslations();
                mc.shutdown();
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.out.println("QOL_SMOKE_FAILED");
            mc.shutdown();
        }
    }

    // Load only language resources in this isolated client. No GT handler is registered:
    // NEI returns the raw IDs, reproducing the broken labels from a restored plan.
    void checkMachineTranslations() throws Exception {
        String path = System.getProperty("qol.test.gregtech");
        if (path == null) return;
        Recipe mill =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.stick, 2)),
                        "gt.recipe.wiremill",
                        Arrays.asList(new ItemStack(Items.iron_ingot)));
        Recipe press =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.brick)),
                        "gt.recipe.metalbender",
                        Arrays.asList(new ItemStack(Items.gold_ingot)));
        Recipe top =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.apple)),
                        "Верстак",
                        Arrays.asList(
                                new ItemStack(Items.stick, 2), new ItemStack(Items.brick, 9)));
        List<BookmarkItem> rows = Plan.make(top, 1);
        rows.addAll(Plan.make(press, 1));
        rows.addAll(Plan.make(mill, 1));
        Plan original = new Plan("NEI", rows, Collections.emptySet());
        original.update(Collections.emptyList());
        Plan restored = Favorites.decode(Favorites.encode(original, "Язык"));
        restored.update(Collections.emptyList());
        RecipeGraph graph = new RecipeGraph(restored);
        assertTrue("gt.recipe.wiremill".equals(GuiRecipeTab.getHandlerTitle("gt.recipe.wiremill")));
        assertTrue(restored.steps.stream().noneMatch(s -> s.machine().startsWith("gt.recipe.")));
        try (java.util.zip.ZipFile jar = new java.util.zip.ZipFile(path)) {
            for (String language : Arrays.asList("ru_RU", "en_US", "ru_RU")) {
                try (java.io.InputStream stream =
                        jar.getInputStream(
                                jar.getEntry("assets/gregtech/lang/" + language + ".lang"))) {
                    net.minecraft.util.StringTranslate.inject(stream);
                }
                boolean ru = language.equals("ru_RU");
                String wire = ru ? "Проволочный стан" : "Wiremill";
                String bender = ru ? "Гибочный станок" : "Bending Machine";
                assertTrue(Plan.title(mill.getRecipeId()).equals(wire));
                assertTrue(Plan.title(press.getRecipeId()).equals(bender));
                for (Plan p : Arrays.asList(original, restored)) {
                    assertTrue(
                            p.steps.stream()
                                    .anyMatch(s -> s.machine().equals(wire) && s.runs == 1));
                    assertTrue(
                            p.steps.stream()
                                    .anyMatch(s -> s.machine().equals(bender) && s.runs == 9));
                    assertTrue(p.goal().machine().equals("Верстак"));
                }
                assertTrue(graph.byId.get(mill.getRecipeId()).recipe.machine().equals(wire));
                assertTrue(graph.byId.get(press.getRecipeId()).recipe.machine().equals(bender));
            }
        }
        System.out.println("QOL_GT_MACHINE_TRANSLATIONS_RESTORE_RELOAD_PASSED");
    }

    void libraryControls(Panel panel) throws Exception {
        FavoritePanel book = panel.book;
        int x = panel.x, y = panel.y + 30, right = x + panel.w - 7;
        int row = book.firstRowTop;
        net.minecraft.client.gui.inventory.GuiContainer container = panel.gui;
        boolean enabled = Settings.Flag.ENABLED.on;
        Settings.Flag.ENABLED.on = true;
        Client listener = new Client();
        panel.click(x + 47, y + 24, 0);
        assertTrue(book.typing());
        for (char c : "ПОВТОР автомат".toCharArray())
            assertTrue(listener.keyTyped(container, c, 0));
        assertEquals(1, book.shown.size());
        assertEquals(5, book.shown.get(0).recipes);
        panel.draw(0, 0);
        panel.click(x + 50, y + 6, 0);
        assertTrue(book.picker != null);
        for (char c : "mv".toCharArray()) assertTrue(listener.keyTyped(container, c, 0));
        book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
        assertTrue(book.category.equals("MV") && book.shown.isEmpty());
        panel.draw(0, 0);
        panel.click(x + 50, y + 6, 0);
        panel.draw(0, 0);
        panel.click(x + 50, y + 52, 0);
        assertTrue(book.category.equals(FavoriteLibrary.ALL) && book.shown.size() == 1);
        panel.draw(0, 0);
        panel.click(right - 10, y + 25, 0);
        assertEquals(4, book.shown.size());
        panel.draw(0, 0);
        panel.click(right - 32, y + 8, 0);
        assertTrue(book.page == FavoritePanel.Page.CREATE);
        for (char c : "lv".toCharArray()) book.type(c, 0);
        book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
        assertTrue(book.page == FavoritePanel.Page.CREATE);
        book.type((char) 1, org.lwjgl.input.Keyboard.KEY_A);
        for (char c : "HV".toCharArray()) book.type(c, 0);
        book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
        assertTrue(book.category.equals("HV") && book.shown.isEmpty());
        panel.draw(0, 0);
        panel.click(right - 10, y + 7, 0);
        panel.draw(0, 0);
        panel.click(x + 40, y + 45, 0);
        assertTrue(book.page == FavoritePanel.Page.RENAME);
        for (char c : "Сборка".toCharArray()) book.type(c, 0);
        book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
        assertTrue(new FavoriteLibrary().categories.equals(Arrays.asList("LV", "MV", "Сборка")));
        panel.draw(0, 0);
        panel.click(x + 15, y + 6, 0);
        panel.draw(0, 0);
        panel.click(x + 40, y + 53, 0);
        assertTrue(book.picker == null && book.shown.size() == 4);
        panel.draw(0, 0);
        Favorites.Entry moving = book.shown.get(1);
        panel.click(x + 10, row + 40, 0);
        listener.onMouseUp(container, x + 115, y + 8, 0);
        assertTrue(book.picker != null);
        for (char c : "бор".toCharArray()) book.type(c, 0);
        panel.draw(0, 0);
        book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
        assertTrue(new FavoriteLibrary().group(moving).equals("Сборка"));
        panel.draw(0, 0);
        panel.click(x + 115, y + 8, 1);
        panel.draw(0, 0);
        panel.click(x + 40, y + 69, 0);
        assertTrue(book.page == FavoritePanel.Page.DELETE);
        panel.draw(0, 0);
        panel.click(x + 30, y + 92, 0);
        assertTrue(new FavoriteLibrary().categories.contains("Сборка"));
        panel.draw(0, 0);
        panel.click(right - 10, y + 7, 0);
        panel.draw(0, 0);
        panel.click(x + 40, y + 69, 0);
        panel.draw(0, 0);
        panel.click(right - 28, y + 92, 0);
        FavoriteLibrary reopened = new FavoriteLibrary();
        assertTrue(reopened.categories.equals(Arrays.asList("LV", "MV")));
        assertTrue(reopened.group(moving).equals(FavoriteLibrary.NONE));
        assertEquals(4, reopened.entries.size());
        assertTrue(java.nio.file.Files.exists(moving.path));
        System.out.println("QOL_CATEGORY_CREATE_RENAME_CONFIRM_DELETE_PASSED");
        panel.draw(0, 0);
        panel.click(x + 10, row + 40, 0);
        listener.onMouseUp(container, x + 60, row + 90, 0);
        assertTrue(new FavoriteLibrary().entries.get(2).id.equals(moving.id));
        assertTrue(book.shown.get(2).id.equals(moving.id));
        System.out.println("QOL_SEARCH_AND_DRAG_PASSED");
        panel.draw(0, 0);
        panel.click(x + 30, row + 76, 1);
        panel.draw(0, 0);
        panel.click(x + 35, y + 60, 0);
        assertTrue(panel.tab == Panel.Tab.MACHINES && Client.plan != null);
        panel.draw(0, 0);
        int old = Client.plan.batch;
        panel.click(right - 8, panel.y + 90, 0);
        assertEquals(old + 1, Client.plan.batch);
        assertEquals(old, Favorites.load(moving).batch);
        panel.draw(0, 0);
        panel.click(x + 30, panel.y + 62, 0);
        assertTrue(panel.tab == Panel.Tab.FAVORITES);
        assertEquals(old + 1, Favorites.load(moving).batch);
        assertTrue(java.nio.file.Files.exists(moving.path.resolveSibling(moving.id + ".previous")));
        assertEquals(4, new FavoriteLibrary().entries.size());
        Client.releasePlan();
        manyCategories(panel, container);
        panel.open(container);
        panel.draw(0, 0);
        Settings.Flag.ENABLED.on = enabled;
        System.out.println("QOL_EDIT_IN_PLACE_PASSED");
    }

    void manyCategories(Panel panel, net.minecraft.client.gui.inventory.GuiContainer container)
            throws Exception {
        java.nio.file.Path old = Favorites.folder;
        Favorites.folder = java.nio.file.Files.createTempDirectory("qol-picker");
        try {
            sample(
                    "Большая библиотека",
                    new ItemStack(Items.stick),
                    2,
                    new ItemStack(Blocks.planks));
            FavoriteLibrary data = new FavoriteLibrary();
            for (int i = 1; i <= 500; i++) data.categories.add("Линия " + i);
            Favorites.Entry e = data.entries.get(0);
            data.assign(e, "Линия 1");
            panel.open(container);
            panel.draw(0, 0);
            int x = panel.x + 32, y = panel.y + 30;
            panel.click(x, y + 6, 0);
            panel.draw(0, 0);
            panel.scroll(-120);
            assertEquals(0, panel.scroll);
            panel.book.type((char) 0, org.lwjgl.input.Keyboard.KEY_DOWN);
            panel.book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
            assertTrue(panel.book.category.equals("Линия 3"));
            panel.draw(0, 0);
            panel.click(x, y + 6, 0);
            panel.draw(0, 0);
            panel.click(x, y + 54, 0);
            panel.draw(0, 0);
            panel.click(x, panel.book.firstRowTop + 8, 1);
            panel.draw(0, 0);
            panel.click(x, y + 110, 0);
            assertTrue(panel.book.picker != null);
            for (char c : "500 лин".toCharArray()) panel.book.type(c, 0);
            panel.book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
            assertTrue(new FavoriteLibrary().group(e).equals("Линия 500"));
            assertTrue(panel.book.shown.size() == 1);
            panel.draw(0, 0);
            panel.click(x, y + 6, 0);
            panel.draw(0, 0);
            for (char c : "нет такой".toCharArray()) panel.book.type(c, 0);
            panel.book.type('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
            assertTrue(panel.book.picker != null && panel.book.category.equals("Линия 500"));
            panel.book.type((char) 0, org.lwjgl.input.Keyboard.KEY_ESCAPE);
            assertTrue(panel.book.picker == null && panel.book.category.equals("Линия 500"));
            System.out.println("QOL_SEARCHABLE_PICKER_500_CATEGORIES_PASSED");
        } finally {
            panel.close();
            Favorites.folder = old;
        }
    }

    void favoriteComponents() throws Exception {
        boolean enabled = Settings.Flag.FAVORITE_RECIPES.on;
        Settings.Flag.FAVORITE_RECIPES.on = true;
        Favorites.folder = java.nio.file.Files.createTempDirectory("qol-template");
        Client.stock.clear();
        try {
            Recipe top =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.apple)),
                            "Верстак",
                            Arrays.asList(new ItemStack(Items.stick, 5)));
            Recipe stick =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.stick, 4)),
                            "Верстак",
                            Arrays.asList(new ItemStack(Blocks.planks, 2)));
            Recipe boards =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Blocks.planks, 4)),
                            "Верстак",
                            Arrays.asList(new ItemStack(Blocks.log)));
            Recipe other =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.stick, 2)),
                            "Верстак",
                            Arrays.asList(new ItemStack(Items.iron_ingot)));
            List<BookmarkItem> rows = Plan.make(stick, 8);
            rows.addAll(Plan.make(boards, 1));
            rows.add(BookmarkItem.of(-1, new ItemStack(Items.diamond, 64)));
            Plan template = new Plan("NEI", rows, Collections.emptySet());
            template.batch = 7;
            template.update(Collections.emptyList());
            Favorites.Entry favorite = Favorites.save(template, "Дерево");
            FavoriteLibrary categories = new FavoriteLibrary();
            categories.assign(categories.entries.get(0), categories.name(null, "LV"));
            categories.name(null, "MV");
            assertTrue(categories.filter("MV", "").isEmpty());
            assertEquals(1, categories.filter("LV", "ДЕРЕВО").size());
            assertEquals(224, favorite.count);
            Plan p = Recipes.single(top, "NEI");
            Client.calculate(p);
            assertEquals(3, p.steps.size());
            assertEquals(2, p.favoriteSteps.size());
            System.out.println("QOL_GLOBAL_FAVORITE_CATEGORIES_PASSED");
            RecipeGraph staged = new RecipeGraph(p);
            assertTrue(
                    staged.summary.groups.stream()
                            .anyMatch(g -> "LV".equals(g.title) && g.items.size() == 1));
            for (RecipeGraph.Link wire : staged.wires)
                assertTrue(wire.from.recipe.stage < wire.to.recipe.stage);
            System.out.println("QOL_STAGES_PREFERRED_CATEGORY_AND_ORDER_PASSED");
            assertEquals(1, p.targets.size());
            assertEquals(1, p.goal().want);
            assertEquals(2, p.steps.get(1).runs);
            assertEquals(1, p.steps.get(0).runs);
            assertEquals(1, p.needs.size());
            assertEquals(1, p.needs.get(0).missing);
            assertTrue(
                    p.needs.get(0).item.itemStack.getItem() == Item.getItemFromBlock(Blocks.log));
            assertTrue(p.entries.stream().noneMatch(b -> b.itemStack.getItem() == Items.diamond));
            Client.stock.add(BookmarkItem.of(-50, new ItemStack(Items.stick)));
            Client.calculate(p);
            assertEquals(1, p.steps.get(1).runs);
            p.batch = 4;
            Client.calculate(p);
            assertEquals(5, p.steps.get(1).runs);
            assertEquals(3, p.needs.get(0).missing);
            assertEquals(4, p.goal().want);
            assertEquals(7, Favorites.load(favorite).batch);
            Plan.Trace trace = p.fresh();
            trace.createMasterRoot();
            codechicken.nei.recipe.chain.RecipeChainIterator it =
                    new codechicken.nei.recipe.chain.RecipeChainIterator(
                            trace, Collections.emptyList());
            it.updateInventory(
                    new ItemStack[] {new ItemStack(Items.stick), new ItemStack(Blocks.log, 3)});
            Map<Recipe.RecipeId, Long> submitted = new HashMap<>();
            while (it.hasNext()) submitted.putAll(it.next());
            assertEquals(5, submitted.get(stick.getRecipeId()));
            assertEquals(3, submitted.get(boards.getRecipeId()));
            assertEquals(4, submitted.get(top.getRecipeId()));
            System.out.println("QOL_FAVORITE_MINIMUM_BATCH_PASSED");

            Client.stock.clear();
            Plan resolved = Recipes.single(top, "NEI");
            resolved.choose(null, other, false);
            Client.calculate(resolved);
            assertTrue(
                    resolved.favoriteSteps.isEmpty()
                            && resolved.steps.get(0).id.equals(other.getRecipeId()));
            Plan pinned = Recipes.single(top, "NEI");
            pinned.pinnedRaw.add(Plan.key(new ItemStack(Items.stick)));
            Client.calculate(pinned);
            assertTrue(pinned.favoriteSteps.isEmpty());
            Plan supplied = Recipes.single(top, "NEI");
            Client.stock.add(BookmarkItem.of(-50, new ItemStack(Items.stick, 5)));
            Client.calculate(supplied);
            assertTrue(supplied.favoriteSteps.isEmpty());
            Client.stock.clear();
            Client.calculate(supplied);
            assertEquals(2, supplied.favoriteSteps.size());
            Plan specific =
                    Recipes.single(
                            Recipe.of(
                                    Arrays.asList(new ItemStack(Items.apple)),
                                    "Верстак",
                                    Arrays.asList(
                                            new ItemStack(Items.stick)
                                                    .setStackDisplayName("Другая метка"))),
                            "NEI");
            Client.calculate(specific);
            assertTrue(specific.favoriteSteps.isEmpty());
            Settings.Flag.FAVORITE_RECIPES.on = false;
            Plan off = Recipes.single(top, "NEI");
            Client.calculate(off);
            assertTrue(off.favoriteSteps.isEmpty());
            Settings.Flag.FAVORITE_RECIPES.on = true;
            System.out.println("QOL_FAVORITE_NEI_PRIORITY_PASSED");

            Plan alt = Recipes.single(other, "NEI");
            alt.update(Collections.emptyList());
            Favorites.Entry alternative = Favorites.save(alt, "Железо");
            FavoriteRecipes.prefer(alternative);
            FavoriteRecipes.invalidate();
            Plan chosen = Recipes.single(top, "NEI");
            Client.calculate(chosen);
            assertTrue(chosen.steps.get(0).id.equals(other.getRecipeId()));
            assertEquals(3, chosen.steps.get(0).runs);
            assertEquals(2, Favorites.list().size());
            assertTrue(
                    Favorites.list().stream()
                            .anyMatch(e -> e.preferred && e.path.equals(alternative.path)));
            Favorites.archive(alternative);
            Plan restored = Recipes.single(top, "NEI");
            restored.frozen = true;
            Client.calculate(restored);
            assertEquals(2, restored.favoriteSteps.size());
            ActivePlan session = new ActivePlan(Favorites.folder.resolve("active"), "user", "host");
            session.save(restored);
            Plan loaded = session.load();
            assertEquals(2, loaded.favoriteSteps.size());
            loaded.resetFavorites();
            assertEquals(2, loaded.entries.size());
            System.out.println("QOL_FAVORITE_PRIORITY_RESUME_PASSED");

            // Two saved parents and a nested use of an automatically linked stick recipe.
            Favorites.Entry parent = Favorites.save(restored, "Изделие с палками");
            Recipe top2 =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.arrow)),
                            "Верстак",
                            Arrays.asList(new ItemStack(Items.stick, 7)));
            Plan second = Recipes.single(top2, "NEI");
            Client.calculate(second);
            Favorites.Entry sibling = Favorites.save(second, "Ещё один план");
            Recipe nested =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.golden_apple)),
                            "Верстак",
                            Arrays.asList(new ItemStack(Items.apple)));
            Plan outer = Recipes.single(nested, "NEI");
            Client.calculate(outer);
            assertTrue(outer.favoriteSteps.contains(stick.getRecipeId()));
            Favorites.Entry grandparent = Favorites.save(outer, "Вложенная цепочка");
            Favorites.update(favorite, alt);
            Plan resumed = session.load();
            for (Plan shared :
                    Arrays.asList(
                            restored,
                            resumed,
                            Favorites.load(parent),
                            Favorites.load(sibling),
                            Favorites.load(grandparent))) {
                Client.calculate(shared);
                assertTrue(shared.favoriteSteps.contains(other.getRecipeId()));
                assertTrue(!shared.favoriteSteps.contains(stick.getRecipeId()));
                assertTrue(
                        shared.entries.stream()
                                .noneMatch(i -> boards.getRecipeId().equals(i.recipeId)));
                assertEquals(1, shared.needs.size());
                assertTrue(shared.needs.get(0).item.itemStack.getItem() == Items.iron_ingot);
                RecipeGraph g = new RecipeGraph(shared);
                assertTrue(g.byId.get(other.getRecipeId()).fromFavorite);
                assertEquals(
                        shared.source.equals("Ещё один план") ? 4 : 3,
                        g.byId.get(other.getRecipeId()).recipe.runs);
            }
            Favorites.update(favorite, template);
            Client.calculate(outer);
            assertTrue(
                    outer.favoriteSteps.contains(stick.getRecipeId())
                            && !outer.favoriteSteps.contains(other.getRecipeId()));
            Client.calculate(resolved);
            assertTrue(
                    resolved.favoriteSteps.isEmpty()
                            && resolved.steps.get(0).id.equals(other.getRecipeId()));
            Client.calculate(pinned);
            assertTrue(pinned.favoriteSteps.isEmpty());
            System.out.println("QOL_SHARED_COMPONENT_UPDATE_NESTED_RESUME_PASSED");

            Favorites.folder = java.nio.file.Files.createTempDirectory("qol-separate");
            Plan sticksOnly = Recipes.single(stick, "NEI");
            sticksOnly.update(Collections.emptyList());
            Favorites.save(sticksOnly, "Палки");
            Plan boardsOnly = Recipes.single(boards, "NEI");
            boardsOnly.update(Collections.emptyList());
            Favorites.save(boardsOnly, "Доски");
            Plan chained = Recipes.single(top, "NEI");
            Client.calculate(chained);
            assertEquals(2, chained.favoriteSteps.size());
            assertEquals(1, chained.needs.get(0).missing);
            Plan cycle =
                    Recipes.single(
                            Recipe.of(
                                    Arrays.asList(new ItemStack(Blocks.log)),
                                    "Верстак",
                                    Arrays.asList(new ItemStack(Items.apple))),
                            "NEI");
            cycle.update(Collections.emptyList());
            Favorites.save(cycle, "Цикл");
            Client.calculate(chained);
            assertEquals(2, chained.favoriteSteps.size());
            assertTrue(
                    chained.needs.get(0).item.itemStack.getItem()
                            == Item.getItemFromBlock(Blocks.log));
            System.out.println("QOL_FAVORITE_BRANCH_LOOP_PASSED");
            Favorites.folder = java.nio.file.Files.createTempDirectory("qol-nonconsumed");
            Recipe rock =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Blocks.cobblestone, 2)),
                            "gt.recipe.multiblockrockbreaker",
                            Arrays.asList(new ItemStack(Items.comparator)));
            List<BookmarkItem> rockRows = Plan.make(rock, 32);
            rockRows.set(1, BookmarkItem.builder(rockRows.get(1)).factor(0).build());
            Plan breaker = new Plan("NEI", rockRows, Collections.emptySet());
            breaker.update(Collections.emptyList());
            Favorites.save(breaker, "Булыжник");
            Plan smelt =
                    Recipes.single(
                            Recipe.of(
                                    Arrays.asList(new ItemStack(Blocks.stone)),
                                    "Печь",
                                    Arrays.asList(new ItemStack(Blocks.cobblestone))),
                            "NEI");
            smelt.batch = 5;
            Client.calculate(smelt);
            assertEquals(1, smelt.favoriteSteps.size());
            assertEquals(3, smelt.steps.get(0).runs);
            assertTrue(smelt.needs.isEmpty() && smelt.steps.get(0).inputs.get(0).emptyFactor());
            assertEquals(1, smelt.steps.get(0).parts().get(0).total);
            System.out.println("QOL_FAVORITE_ZERO_COST_INPUT_PASSED");
        } finally {
            Client.stock.clear();
            Settings.Flag.FAVORITE_RECIPES.on = enabled;
            FavoriteRecipes.invalidate();
        }
    }

    void checkStepSetting() throws Exception {
        java.io.File file =
                java.nio.file.Files.createTempDirectory("qol-limit")
                        .resolve("gtnhqol.cfg")
                        .toFile();
        Settings.load(file);
        assertEquals(5, Settings.limit);
        assertTrue(!Lang.russian() && "Display".equals(Lang.t("options.display")));
        assertTrue("Steel".equals(Settings.Flag.TOOLS.display()) || !Settings.Flag.TOOLS.on);
        assertTrue("Uncategorized".equals(CategoryPicker.label(FavoriteLibrary.NONE)));
        assertTrue("Inventory".equals(Lang.format("editor.tab.main")));
        assertTrue(
                "§b[QOL] §rNo teammates are online."
                        .equals(
                                Lang.chat(
                                                new net.minecraft.util.ChatComponentText(
                                                        "§b[QOL] §rСейчас напарников онлайн нет."))
                                        .getUnformattedTextForChat()));
        Settings.toggleLanguage();
        Settings.load(file);
        assertTrue(Lang.russian() && "Отображение".equals(Lang.t("options.display")));
        assertTrue("Без категории".equals(CategoryPicker.label(FavoriteLibrary.NONE)));
        assertTrue("Инвентарь".equals(Lang.format("editor.tab.main")));
        Settings.toggleLanguage();
        Settings.load(file);
        assertTrue(!Lang.russian() && "Display".equals(Lang.t("options.display")));
        System.out.println("QOL_LANGUAGE_EN_RU_PERSISTENCE_PASSED");
        for (int i = 6; i <= 15; i++) {
            Settings.cycleSteps();
            assertEquals(i, Settings.limit);
        }
        Settings.steps(1);
        assertEquals(15, Settings.limit);
        Settings.limit = 5;
        Settings.load(file);
        assertEquals(15, Settings.limit);
        Settings.cycleSteps();
        assertEquals(5, Settings.limit);
        Settings.steps(-1);
        assertEquals(4, Settings.limit);
        Settings.steps(11);
        assertEquals(15, Settings.limit);
        System.out.println("QOL_15_STEP_SETTING_PASSED");
    }

    Plan longPlan() {
        ItemStack goal = new ItemStack(Items.compass).setStackDisplayName("Пример · 15 задач");
        Recipe top =
                Recipe.of(
                        Arrays.asList(goal),
                        "Верстак",
                        Arrays.asList(
                                new ItemStack(Items.clock),
                                new ItemStack(Blocks.glass, 2),
                                new ItemStack(Items.quartz, 3),
                                new ItemStack(Items.diamond),
                                new ItemStack(Items.emerald),
                                new ItemStack(Items.gold_ingot, 2),
                                new ItemStack(Items.glowstone_dust, 2),
                                new ItemStack(Items.slime_ball)));
        Recipe sub =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.clock)),
                        "Верстак",
                        Arrays.asList(
                                new ItemStack(Items.iron_ingot, 3),
                                new ItemStack(Items.redstone, 2),
                                new ItemStack(Items.coal, 2),
                                new ItemStack(Items.stick),
                                new ItemStack(Items.paper),
                                new ItemStack(Items.string),
                                new ItemStack(Items.leather)));
        Recipe glass =
                Recipe.of(
                        Arrays.asList(new ItemStack(Blocks.glass)),
                        "Печь",
                        Arrays.asList(new ItemStack(Blocks.sand)));
        List<BookmarkItem> rows = Plan.make(top, 8);
        rows.addAll(Plan.make(sub, 1));
        rows.addAll(Plan.make(glass, 1));
        Plan p = new Plan("Пример · 15 задач", rows, Collections.emptySet());
        p.update(
                Arrays.asList(
                        BookmarkItem.of(-50, new ItemStack(Items.iron_ingot, 12)),
                        BookmarkItem.of(-50, new ItemStack(Items.redstone, 4)),
                        BookmarkItem.of(-50, new ItemStack(Blocks.sand, 12)),
                        BookmarkItem.of(-50, new ItemStack(Items.diamond, 5)),
                        BookmarkItem.of(-50, new ItemStack(Items.quartz, 6))));
        assertEquals(15, p.tasks.size());
        p.checking = false;
        return p;
    }

    public static final class ComboKey extends net.minecraft.client.settings.KeyBinding {
        ComboKey() {
            super("qol-test", org.lwjgl.input.Keyboard.KEY_NUMPAD8, "qol-test");
        }

        public String controlling$getKeyModifier() {
            return "CONTROL";
        }
    }

    void smartTests() throws Exception {
        Settings.Flag.SMART.on = true;
        try {
            String shaped = "codechicken.nei.recipe.ShapedRecipeHandler";
            String shapeless = "codechicken.nei.recipe.ShapelessRecipeHandler";
            Recipe top =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.repeater)),
                            shaped,
                            Arrays.asList(
                                    new ItemStack(Items.stick, 4), new ItemStack(Items.redstone)));
            Recipe sticks =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.stick, 2)),
                            shapeless,
                            Arrays.asList(
                                    new ItemStack(Items.brick), new ItemStack(Items.redstone)));
            List<BookmarkItem> rows = Plan.make(top, 8);
            rows.addAll(Plan.make(sticks, 1));
            Plan p = new Plan("NEI", rows, Collections.emptySet());
            List<BookmarkItem> stock =
                    Arrays.asList(
                            BookmarkItem.of(-50, new ItemStack(Items.stick, 9)),
                            BookmarkItem.of(-50, new ItemStack(Items.brick, 8)),
                            BookmarkItem.of(-50, new ItemStack(Items.redstone, 20)));
            p.update(stock);
            assertEquals(2, p.steps.size());
            assertEquals(2, p.visibleSteps.size());
            assertEquals(1, p.tasks.size());
            assertTrue(
                    p.current().material != null
                            && p.current().output.itemStack.getItem() == Items.brick);
            assertEquals(4, p.current().remaining());
            Nearby n = new Nearby();
            n.collect(p);
            assertEquals(1, n.wanted.size());
            assertTrue(n.wanted.values().iterator().next().getItem() == Items.brick);
            List<BookmarkItem> chest =
                    Collections.singletonList(BookmarkItem.of(-60, new ItemStack(Items.stick, 24)));
            p.update(stock, chest);
            assertEquals(23, p.current().pickup);
            assertTrue(p.current().output.itemStack.getItem() == Items.stick);
            stock =
                    Arrays.asList(
                            stock.get(0),
                            BookmarkItem.of(-50, new ItemStack(Items.brick, 12)),
                            stock.get(2));
            p.update(stock, chest);
            n.collect(p);
            assertTrue(
                    !p.complete && p.current() == null && p.tasks.isEmpty() && n.wanted.isEmpty());
            assertTrue(p.currentHint().contains("Крафт NEI"));
            assertEquals(12, p.steps.get(0).runs);
            assertEquals(0, p.steps.get(0).pickup);
            System.out.println("QOL_SMART_GRID_AND_CHEST_PASSED");
            Plan.Trace dry = p.fresh();
            dry.createMasterRoot();
            codechicken.nei.recipe.chain.RecipeChainIterator it =
                    new codechicken.nei.recipe.chain.RecipeChainIterator(
                            dry, Collections.emptyList());
            it.updateInventory(
                    new ItemStack[] {
                        new ItemStack(Items.stick, 9),
                        new ItemStack(Items.brick, 12),
                        new ItemStack(Items.redstone, 20)
                    });
            Map<Recipe.RecipeId, Long> submitted = new HashMap<>();
            while (it.hasNext()) submitted.putAll(it.next());
            assertEquals(12, submitted.get(sticks.getRecipeId()));
            assertEquals(8, submitted.get(top.getRecipeId()));
            ShapedRecipeHandler small = new ShapedRecipeHandler();
            small.loadCraftingRecipes(new ItemStack(Items.stick));
            assertTrue(small.numRecipes() > 0 && small.isRecipe2x2(0));
            ShapedRecipeHandler large = new ShapedRecipeHandler();
            large.loadCraftingRecipes(new ItemStack(Items.repeater));
            assertTrue(large.numRecipes() > 0 && !large.isRecipe2x2(0));
            checkGridOverlay(small, large);
            System.out.println("QOL_NEI_2X2_AND_TABLE_PASSED");
            deferredRecipe();

            Recipe mill =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.brick, 2)),
                            "test.mill",
                            Arrays.asList(new ItemStack(Items.iron_ingot)));
            p.choose(null, mill, true);
            p.titles.put(mill.getRecipeId(), "Проволочный стан");
            p.update(Arrays.asList(BookmarkItem.of(-50, new ItemStack(Items.iron_ingot, 8))));
            assertEquals(2, p.tasks.size());
            assertTrue(p.current().id.equals(mill.getRecipeId()));
            assertEquals(8, p.current().runs);
            assertTrue(p.tasks.get(1).output.itemStack.getItem() == Items.redstone);
            assertEquals(24, p.tasks.get(1).remaining());
            n.collect(p);
            assertEquals(2, n.wanted.size());
            assertTrue(!n.wanted.containsKey(Plan.key(new ItemStack(Items.stick))));
            System.out.println("QOL_SMART_MACHINE_SHARED_INPUT_PASSED");
            assertTrue(p.select(1) && p.current().material != null);
            p.update(
                    Arrays.asList(
                            BookmarkItem.of(-50, new ItemStack(Items.iron_ingot, 8)),
                            BookmarkItem.of(-50, new ItemStack(Items.redstone, 24))));
            p.update(Collections.emptyList());
            assertTrue(p.current().output.itemStack.getItem() == Items.redstone);
            System.out.println("QOL_MANUAL_STEP_TRANSIENT_DISAPPEARANCE_PASSED");
            p.update(Arrays.asList(BookmarkItem.of(-50, new ItemStack(Items.iron_ingot, 8))));
            assertTrue(
                    p.current().output.itemStack.getItem() == Items.redstone
                            && p.current().remaining() == 24);
            assertTrue(
                    p.select(-1)
                            && p.current().id.equals(mill.getRecipeId())
                            && p.current().runs == 8);
            assertTrue("CONTROL".equals(Keys.modifier(Client.Action.NEXT.key)));
            assertTrue("CONTROL".equals(Keys.modifier(Client.Action.PREVIOUS.key)));
            System.out.println("QOL_STEP_SWITCH_RECALCULATE_AND_RETURN_PASSED");

            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("qol-resume");
            ActivePlan session = new ActivePlan(dir, "player", "server/a");
            p.batch = 3;
            p.update(Collections.emptyList());
            session.save(p);
            assertTrue(new ActivePlan(dir, "player", "server/b").load() == null);
            assertTrue(new ActivePlan(dir, "other", "server/a").load() == null);
            Client.session = session;
            Client.plan = p;
            Client.reset();
            ActivePlan rejoin = new ActivePlan(dir, "player", "server/a");
            Plan loaded = rejoin.load();
            assertTrue(
                    loaded != null && !loaded.frozen && loaded.extra.contains(mill.getRecipeId()));
            assertEquals(3, loaded.batch);
            loaded.update(
                    Collections.singletonList(
                            BookmarkItem.of(-50, new ItemStack(Items.repeater, 24))));
            assertTrue(loaded.complete);
            loaded.batch = 4;
            loaded.update(Collections.emptyList());
            rejoin.save(loaded);
            assertEquals(4, rejoin.load().batch);
            int favorites = Favorites.list().size();
            Client.session = rejoin;
            Client.plan = loaded;
            new Client.LocalCommand().processCommand(null, new String[] {"clear"});
            assertTrue(Client.plan == null && rejoin.load() == null);
            assertEquals(favorites, Favorites.list().size());
            rejoin.save(loaded);
            Client.plan = loaded;
            boolean enabled = Settings.Flag.ENABLED.on;
            Settings.Flag.ENABLED.on = false;
            Client.changed(Settings.Flag.ENABLED);
            Settings.Flag.ENABLED.on = enabled;
            assertTrue(Client.plan == null && rejoin.load() == null);
            System.out.println("QOL_RESUME_SCOPE_CLEAR_OFF_PASSED");

            ComboKey key = new ComboKey();
            String mod = Keys.modifier(key);
            int code = key.getKeyCode();
            assertTrue("CONTROL".equals(mod) && Keys.display(key).startsWith("Ctrl"));
            assertTrue(!Keys.accepts(mod, code, false, false, false));
            assertTrue(!Keys.accepts(mod, code, false, true, false));
            assertTrue(Keys.accepts(mod, code, true, false, false));
            assertTrue(
                    Keys.accepts("NONE", org.lwjgl.input.Keyboard.KEY_RSHIFT, false, true, false));
            assertTrue(Keys.accepts("ALT", code, false, false, true));
            HudSearch focus = new HudSearch("x", Arrays.asList(new ItemStack(Items.apple)));
            focus.until = 160;
            for (int i = 0; i < 200; i++) focus.pause();
            assertEquals(360, focus.until);
            System.out.println("QOL_CTRL_KEYS_AND_SEARCH_PAUSE_PASSED");
        } finally {
            Settings.Flag.SMART.on = false;
        }
    }

    void checkGridOverlay(ShapedRecipeHandler small, ShapedRecipeHandler large) {
        Container container =
                new Container() {
                    public boolean canInteractWith(EntityPlayer player) {
                        return true;
                    }
                };
        InventoryBasic inputs = new InventoryBasic("test", false, 4);
        for (int i = 0; i < 4; i++) container.inventorySlots.add(new Slot(inputs, i, 0, 0));
        net.minecraft.client.gui.inventory.GuiContainer gui =
                new net.minecraft.client.gui.inventory.GuiContainer(container) {
                    protected void drawGuiContainerBackgroundLayer(float f, int a, int b) {}
                };
        gui.mc = Minecraft.getMinecraft();
        codechicken.nei.api.API.registerGuiOverlay(gui.getClass(), "crafting2x2", 63, 20);
        codechicken.nei.api.API.registerGuiOverlayHandler(
                gui.getClass(),
                new codechicken.nei.recipe.DefaultOverlayHandler(63, 20),
                "crafting2x2");
        codechicken.nei.recipe.RecipeHandlerRef ref =
                codechicken.nei.recipe.RecipeHandlerRef.of(small, 0);
        assertTrue(!ref.canCraft(gui));
        inputs.setInventorySlotContents(0, new ItemStack(Blocks.planks, 2));
        assertTrue(ref.canCraft(gui));
        assertTrue(!codechicken.nei.recipe.RecipeHandlerRef.of(large, 0).canFillCraftingGrid(gui));
        checkCraftHint(gui, inputs, small);
    }

    CraftHint.Probe preview(Plan p, net.minecraft.client.gui.inventory.GuiContainer gui) {
        CraftHint.Probe probe = new CraftHint.Probe(p, gui);
        for (int i = 0; i < 20 && !probe.done; i++) probe.advance(gui);
        assertTrue(probe.done);
        return probe;
    }

    void checkCraftHint(
            net.minecraft.client.gui.inventory.GuiContainer gui,
            InventoryBasic inputs,
            ShapedRecipeHandler small) {
        ShapedRecipeHandler handler = new ShapedRecipeHandler();
        String id = handler.getHandlerId();
        HandlerInfo old =
                GuiRecipeTab.handlerMap.put(
                        id, new HandlerInfo(id, "Minecraft", "minecraft", false, null));
        GuiCraftingRecipe.serialCraftingHandlers.add(handler);
        try {
            ShapedRecipeHandler pickaxe = new ShapedRecipeHandler();
            pickaxe.loadCraftingRecipes(new ItemStack(Items.wooden_pickaxe));
            Recipe top = Recipe.of(pickaxe, 0), sticks = Recipe.of(small, 0);
            List<BookmarkItem> rows = Plan.make(top, 1);
            rows.addAll(Plan.make(sticks, 1));
            Plan p = new Plan("Пример автокрафта", rows, Collections.emptySet());
            inputs.setInventorySlotContents(0, new ItemStack(Blocks.planks, 5));
            p.update(Arrays.asList(BookmarkItem.of(-50, new ItemStack(Blocks.planks, 5))));
            p.checking = false;
            assertTrue(p.tasks.isEmpty() && !p.complete);
            CraftHint.Probe probe = preview(p, gui);
            assertTrue(sticks.getRecipeId().equals(probe.ready));
            assertEquals(5, inputs.getStackInSlot(0).stackSize);
            assertTrue(!codechicken.nei.recipe.AutoCraftingManager.processing());
            Fixture.preview = p;
            Fixture.available = probe.ready.getResult().copy();
            Fixture.available.stackSize = 1;
            ComboKey key = new ComboKey();
            key.setKeyCode(org.lwjgl.input.Keyboard.KEY_NUMPAD2);
            Fixture.binding = CraftHint.shortcut(key);
            assertTrue(Fixture.binding.startsWith("Ctrl + ") && Fixture.binding.endsWith("2"));
            key.setKeyCode(org.lwjgl.input.Keyboard.KEY_K);
            assertTrue(CraftHint.shortcut(key).equals("Ctrl + K"));
            key.setKeyCode(0);
            assertTrue(CraftHint.shortcut(key) == null);
            System.out.println("QOL_HINT_LIVE_BINDING_PASSED");
            inputs.setInventorySlotContents(0, null);
            probe = preview(p, gui);
            assertTrue(probe.ready == null && !probe.needsTable);
            inputs.setInventorySlotContents(0, new ItemStack(Blocks.planks, 3));
            inputs.setInventorySlotContents(1, new ItemStack(Items.stick, 4));
            probe = preview(p, gui);
            assertTrue(probe.ready == null && probe.needsTable);
            Recipe machine =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.apple)),
                            "test.machine",
                            Arrays.asList(new ItemStack(Items.wooden_pickaxe)));
            List<BookmarkItem> order = Plan.make(machine, 1);
            order.addAll(Plan.make(top, 1));
            Plan beforeMachine = new Plan("NEI", order, Collections.emptySet());
            beforeMachine.update(
                    Arrays.asList(
                            BookmarkItem.of(-50, inputs.getStackInSlot(0).copy()),
                            BookmarkItem.of(-50, inputs.getStackInSlot(1).copy())));
            assertTrue(beforeMachine.current().workbench && preview(beforeMachine, gui).needsTable);
            assertEquals(3, inputs.getStackInSlot(0).stackSize);
            assertEquals(4, inputs.getStackInSlot(1).stackSize);
            System.out.println("QOL_HINT_2X2_LIVE_INPUTS_PASSED");
            codechicken.nei.api.API.registerGuiOverlay(gui.getClass(), "crafting");
            codechicken.nei.api.API.registerGuiOverlayHandler(
                    gui.getClass(), new codechicken.nei.recipe.DefaultOverlayHandler(), "crafting");
            probe = preview(p, gui);
            assertTrue(top.getRecipeId().equals(probe.ready));
            assertTrue(top.getRecipeId().equals(preview(beforeMachine, gui).ready));
            int num = org.lwjgl.input.Keyboard.KEY_NUMPAD2;
            CraftHold hold = new CraftHold(gui, p, num, 10);
            assertTrue(hold.active(gui, p, Keys.accepts("CONTROL", num, true, false, false)));
            assertTrue(!hold.active(gui, p, Keys.accepts("CONTROL", num, false, false, false)));
            assertTrue(!hold.active(null, p, true) && !hold.active(gui, beforeMachine, true));
            ItemStack[] first = {new ItemStack(Blocks.planks, 5)};
            ItemStack[] afterSticks = {
                inputs.getStackInSlot(0).copy(), inputs.getStackInSlot(1).copy()
            };
            hold.started(first);
            assertTrue(!hold.next(20, afterSticks, true)); // NEI still busy
            hold.finished(11);
            assertTrue(!hold.next(14, afterSticks, true)); // tap
            assertTrue(!hold.next(15, first, true)); // no server update
            assertTrue(
                    !hold.next(
                            16,
                            new ItemStack[] {
                                new ItemStack(Blocks.planks, 2),
                                null,
                                new ItemStack(Blocks.planks, 3)
                            },
                            true)); // moved into grid only
            assertTrue(!hold.next(17, afterSticks, false));
            assertTrue(hold.next(18, afterSticks, top.getRecipeId().equals(preview(p, gui).ready)));
            hold.started(afterSticks);
            ItemStack[] afterPick = {
                new ItemStack(Items.wooden_pickaxe), new ItemStack(Items.stick, 2)
            };
            assertTrue(!hold.next(19, afterPick, true));
            hold.finished(20);
            assertTrue(!hold.next(21, afterPick, true));
            assertTrue(!hold.next(22, afterSticks, true));
            assertTrue(hold.next(23, afterPick, true));
            p.complete = true;
            assertTrue(!hold.active(gui, p, true) && !hold.next(24, afterPick, true));
            p.complete = false;
            System.out.println("QOL_HOLD_CRAFT_PASSED");
            assertTrue(CraftHint.compact("Ctrl + KEYPAD 2").equals("Ctrl + Num2"));
            CraftHint.Probe retry = new CraftHint.Probe(beforeMachine, gui);
            List<Recipe.RecipeId> attempts = new ArrayList<>();
            for (int tick = 0; tick < 30 && !retry.done; tick++)
                retry.advance(
                        gui,
                        tick,
                        idToProbe -> {
                            attempts.add(idToProbe);
                            if (attempts.size() < 3) throw new ConcurrentModificationException();
                            return codechicken.nei.recipe.RecipeHandlerRef.of(idToProbe);
                        });
            assertTrue(
                    attempts.size() == 3
                            && new HashSet<>(attempts).size() == 1
                            && top.getRecipeId().equals(retry.ready));
            CraftHint.Probe stalled = new CraftHint.Probe(beforeMachine, gui);
            for (int tick = 0; tick < 120 && !stalled.done; tick++)
                stalled.advance(
                        gui,
                        tick,
                        idToProbe -> {
                            throw new ConcurrentModificationException();
                        });
            assertTrue(
                    stalled.done
                            && stalled.unresolved
                            && stalled.reason(beforeMachine).contains("NEI"));
            System.out.println("QOL_NEI_RETRY_SAME_RECIPE_PASSED");
            System.out.println("QOL_WORKBENCH_INPUT_PREVIEW_PASSED");
            inputs.setInventorySlotContents(2, new ItemStack(Items.wooden_pickaxe));
            assertTrue(preview(p, gui).ready == null);
            System.out.println("QOL_HINT_WORKBENCH_COMPLETE_PASSED");
        } finally {
            GuiCraftingRecipe.serialCraftingHandlers.remove(handler);
            if (old == null) GuiRecipeTab.handlerMap.remove(id);
            else GuiRecipeTab.handlerMap.put(id, old);
        }
    }

    void deferredRecipe() {
        ShapedRecipeHandler handler = new ShapedRecipeHandler();
        String id = handler.getHandlerId();
        HandlerInfo old =
                GuiRecipeTab.handlerMap.put(
                        id, new HandlerInfo(id, "Minecraft", "minecraft", false, null));
        GuiCraftingRecipe.serialCraftingHandlers.add(handler);
        boolean auto = Settings.Flag.AUTO.on;
        Settings.Flag.AUTO.on = true;
        try {
            Recipe book =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.book)),
                            id,
                            Arrays.asList(new ItemStack(Items.paper, 3)));
            Plan p = Recipes.single(book, "NEI");
            p.update(Collections.emptyList());
            assertTrue(!Recipes.expand(p, Collections.emptyList()));
            assertTrue(!p.deferredGrid.isEmpty());
            int calls = p.autoLookups;
            List<BookmarkItem> stock =
                    Collections.singletonList(BookmarkItem.of(-50, new ItemStack(Items.reeds, 3)));
            p.update(stock);
            assertTrue(Recipes.expand(p, stock));
            p.update(stock);
            assertEquals(calls, p.autoLookups);
            assertEquals(2, p.steps.size());
            assertEquals(1, p.steps.get(0).runs);
            assertTrue(p.current() == null && !p.complete);
            System.out.println("QOL_SMART_RECIPE_AFTER_PICKUP_PASSED");
        } finally {
            Settings.Flag.AUTO.on = auto;
            GuiCraftingRecipe.serialCraftingHandlers.remove(handler);
            if (old == null) GuiRecipeTab.handlerMap.remove(id);
            else GuiRecipeTab.handlerMap.put(id, old);
        }
    }

    void activeStep() {
        ItemStack wire = new ItemStack(Items.stick, 2).setStackDisplayName("1x Медный провод");
        ItemStack input = wire.copy();
        input.stackSize = 18;
        Recipe mill =
                Recipe.of(
                        Arrays.asList(wire),
                        "test.mill",
                        Arrays.asList(new ItemStack(Items.iron_ingot)));
        Recipe circuit =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.apple)),
                        "test.circuit",
                        Arrays.asList(new ItemStack(Items.brick), input));
        List<BookmarkItem> rows = Plan.make(circuit, 1);
        rows.addAll(Plan.make(mill, 1));
        Plan p = new Plan("NEI", rows, Collections.emptySet());
        p.titles.put(mill.getRecipeId(), "Проволочный стан");
        p.titles.put(circuit.getRecipeId(), "Верстак");
        p.update(Collections.emptyList());
        assertEquals(9, p.current().runs);
        assertTrue(p.needs.stream().anyMatch(n -> n.item.itemStack.getItem() == Items.brick));
        assertTrue(p.currentHint().equals("Нужно 18 · 1x Медный провод"));
        Nearby nearby = new Nearby();
        nearby.collect(p);
        Iterator<ItemStack> queue = nearby.wanted.values().iterator();
        assertTrue(Plan.same(queue.next(), wire));
        assertTrue(queue.next().getItem() == Items.iron_ingot);
        assertTrue(queue.next().getItem() == Items.brick);
        assertTrue(!queue.hasNext());
        ItemStack held = wire.copy();
        held.stackSize = 8;
        p.update(Arrays.asList(BookmarkItem.of(-50, held)));
        assertTrue(p.currentHint().equals("Нужно 10 · 1x Медный провод"));
        Storage store = new Storage();
        Storage.Box box = new Storage.Box();
        box.add(wire, 0);
        assertTrue(store.available().isEmpty());
        ItemStack five = wire.copy();
        five.stackSize = 5;
        assertTrue(store.hologram(box, new ItemStack[] {five, null, five}));
        five.stackSize = 1;
        assertEquals(1, store.available().size());
        assertEquals(10, store.available().get(0).getStackSize());
        p.update(Arrays.asList(BookmarkItem.of(-50, held)), store.available());
        assertTrue(p.currentHint().equals("Взять 10 · 1x Медный провод"));
        assertEquals(0, p.current().runs);
        for (int slots : new int[] {27, 54}) chestTransfers(p, wire, slots);
        p.update(Arrays.asList(BookmarkItem.of(-50, input)));
        assertTrue(p.current().id.equals(circuit.getRecipeId()));
        assertTrue(!p.currentHint().contains("провод"));
        p.update(Arrays.asList(BookmarkItem.of(-50, new ItemStack(Items.apple))));
        assertTrue(p.complete && p.current() == null && p.currentHint().equals("Готово"));
        nearby.collect(p);
        assertTrue(nearby.wanted.isEmpty());
        System.out.println("QOL_CURRENT_STEP_AND_SEARCH_ORDER_PASSED");
    }

    void chestTransfers(Plan p, ItemStack wire, int slots) {
        Storage store = new Storage();
        Storage.Box box = new Storage.Box();
        InventoryBasic player = new InventoryBasic("Player", true, 36);
        InventoryBasic chest = new InventoryBasic("Chest", false, slots);
        ContainerChest live = new ContainerChest(player, chest);
        ItemStack held = wire.copy(), stored = wire.copy();
        held.stackSize = 8;
        stored.stackSize = 10;
        player.setInventorySlotContents(0, held);
        chest.setInventorySlotContents(slots - 1, stored);
        store.watch(live, box);
        assertTrue(store.readSlots(live, box, player));
        assertTrue(!store.readSlots(live, box, player));
        updateFromChest(p, store, player);
        assertEquals(10, p.current().pickup);
        assertEquals(10, store.active.get(0).take.get(0).count);
        assertEquals(10, store.demand.boxes.get(0).take.get(0).count);
        ItemStack partial = chest.decrStackSize(slots - 1, 4);
        player.setInventorySlotContents(1, partial);
        assertTrue(store.readSlots(live, box, player));
        updateFromChest(p, store, player);
        assertEquals(12, p.current().have);
        assertEquals(6, p.current().pickup);
        assertEquals(6, store.active.get(0).take.get(0).count);
        assertEquals(6, store.demand.boxes.get(0).take.get(0).count);
        // Actual vanilla Shift-click followed by close before the next tick.
        assertTrue(live.transferStackInSlot(null, slots - 1) != null);
        assertTrue(store.closing(live, player));
        updateFromChest(p, store, player);
        assertTrue(store.available().isEmpty() && store.active.isEmpty() && box.take.isEmpty());
        assertTrue(store.demand.nearest(b -> 1) == null);
        assertTrue(p.current() == p.goal() && !p.currentHint().contains("провод"));
        assertTrue(!store.hologram(new Storage.Box(), new ItemStack[] {wire}));
        // Put some back and close before the initial two-tick sampling period.
        store.watch(live, new Storage.Box());
        chest.setInventorySlotContents(0, player.decrStackSize(0, 3));
        assertTrue(store.closing(live, player));
        updateFromChest(p, store, player);
        assertEquals(15, p.current().have);
        assertEquals(3, p.current().pickup);
        assertEquals(3, store.active.get(0).take.get(0).count);
        assertEquals(3, store.demand.boxes.get(0).take.get(0).count);
        System.out.println("QOL_CHEST_TRANSFER_" + slots + "_PASSED");
    }

    void updateFromChest(Plan plan, Storage store, InventoryBasic player) {
        List<BookmarkItem> stock = new ArrayList<>();
        ItemStack stack = null;
        for (int i = 0; i < player.getSizeInventory(); i++) {
            ItemStack item = player.getStackInSlot(i);
            if (item == null) continue;
            if (stack == null) stack = item.copy();
            else stack.stackSize += item.stackSize;
        }
        if (stack != null) stock.add(BookmarkItem.of(-50, stack));
        plan.update(stock, store.available());
        store.assign(plan);
    }

    void stepNavigation() {
        boolean smart = Settings.Flag.SMART.on,
                simple = Settings.Flag.STEP_SEARCH.on,
                only = Settings.Flag.STEP_CHESTS.on,
                enabled = Settings.Flag.ENABLED.on;
        try {
            Settings.Flag.ENABLED.on = true;
            Settings.Flag.SMART.on = true;
            Settings.Flag.STEP_SEARCH.on = true;
            Settings.Flag.STEP_CHESTS.on = true;
            Recipe top =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.repeater)),
                            "test.assembly",
                            Arrays.asList(
                                    new ItemStack(Items.stick, 2),
                                    new ItemStack(Items.brick),
                                    new ItemStack(Items.iron_ingot, 5)));
            Recipe wire =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.stick)),
                            "test.mill",
                            Arrays.asList(new ItemStack(Items.iron_ingot, 3)));
            List<BookmarkItem> rows = Plan.make(top, 1);
            rows.addAll(Plan.make(wire, 1));
            Plan p = new Plan("route", rows, Collections.emptySet());
            p.update(Collections.emptyList());
            Storage store = new Storage();
            Nearby n = store.nearby;
            n.plan(p);
            assertTrue(
                    p.current().material != null
                            && p.current().output.itemStack.getItem() == Items.iron_ingot);
            assertEquals(1, n.wanted.size());
            assertTrue(n.wanted.values().iterator().next().getItem() == Items.iron_ingot);
            assertEquals(1, n.repeat());
            Storage.Box mixed = new Storage.Box();
            mixed.x = mixed.x2 = 8;
            mixed.z = mixed.z2 = 4;
            mixed.y = 64;
            mixed.add(new ItemStack(Items.brick), 0);
            mixed.add(new ItemStack(Items.iron_ingot), 0);
            Storage.Box future = new Storage.Box();
            future.x = future.x2 = 1;
            future.add(new ItemStack(Items.brick), 0);
            store.active.add(future);
            store.active.add(mixed);
            store.demand.update(p.current(), store.active);
            assertEquals(1, store.displayed().size());
            assertEquals(1, store.displayed().get(0).take.size());
            assertEquals(0, store.displayed().get(0).take.get(0).count);
            assertEquals(0, p.current().toCollect());
            assertEquals(8, store.demand.nearest(b -> b.x).x);
            Settings.Flag.STEP_CHESTS.on = false;
            assertEquals(2, store.displayed().size());
            assertEquals(2, mixed.take.size());
            assertEquals(8, store.demand.nearest(b -> b.x).x);
            assertEquals(1, n.wanted.size());
            HudSearch focus = new HudSearch("brick", Arrays.asList(new ItemStack(Items.brick)));
            focus.boxes.add(future);
            n.select(p, focus);
            assertTrue(store.highlighted().get(0) == future);
            assertEquals(8, store.demand.nearest(b -> b.x).x);
            n.focus = null;
            Settings.Flag.STEP_SEARCH.on = false;
            Settings.Flag.STEP_CHESTS.on = true;
            n.plan(p);
            assertTrue(n.wanted.size() > 1);
            n.repeat();
            Settings.Flag.STEP_SEARCH.on = true;
            n.plan(p);
            assertEquals(1, n.wanted.size());
            assertTrue(n.nextKey(5, 0, 0, 0).equals(Plan.key(new ItemStack(Items.iron_ingot))));

            mixed.take.clear();
            mixed.add(new ItemStack(Items.brick), 1);
            mixed.add(new ItemStack(Items.iron_ingot), 4);
            Storage.Box other = new Storage.Box();
            other.x = 2;
            other.x2 = 3;
            other.z = other.z2 = -1;
            other.y = 64;
            other.add(new ItemStack(Items.iron_ingot), 7);
            store.active.add(other);
            p.current().material.located = 11;
            n.plan(p);
            assertTrue(n.wanted.isEmpty() && n.repeat() == 0);
            store.demand.update(p.current(), store.active);
            assertEquals(2, store.displayed().size());
            assertEquals(2, store.demand.nearest(b -> b.x).x);
            assertEquals(8, store.demand.nearest(b -> b.x == 2 ? Double.POSITIVE_INFINITY : b.x).x);
            assertTrue(store.demand.nearest(b -> Double.POSITIVE_INFINITY) == null);
            assertEquals(1, store.displayed().get(0).take.size());
            assertEquals(4, store.displayed().get(0).take.get(0).count);
            assertEquals(7, store.displayed().get(1).take.get(0).count);
            Settings.Flag.SMART.on = false;
            p.update(Collections.emptyList());
            for (Plan.Need need : p.needs)
                if (need.item.itemStack.getItem() == Items.iron_ingot) need.located = 11;
            n.plan(p);
            assertEquals(1, n.wanted.size());
            assertTrue(n.wanted.values().iterator().next().getItem() == Items.stick);
            store.demand.update(p.current(), store.active);
            assertEquals(2, store.displayed().get(1).take.get(0).count);
            assertEquals(7, other.take.get(0).count);
            Settings.Flag.SMART.on = true;
            p.update(
                    Collections.singletonList(BookmarkItem.of(-50, new ItemStack(Items.stick, 2))),
                    Collections.emptyList());
            n.plan(p);
            assertTrue(p.current().output.itemStack.getItem() == Items.brick);
            assertTrue(
                    n.wanted.size() == 1
                            && n.wanted.values().iterator().next().getItem() == Items.brick);
            store.demand.update(p.current(), store.active);
            assertEquals(1, store.demand.nearest(b -> b.x).x);
            p.update(
                    Collections.singletonList(BookmarkItem.of(-50, new ItemStack(Items.repeater))));
            n.plan(p);
            store.demand.update(p.current(), store.active);
            assertTrue(p.complete && n.wanted.isEmpty() && store.demand.boxes.isEmpty());
            System.out.println("QOL_STEP_CHESTS_AND_SEARCH_PASSED");

            ChestTrail trail = new ChestTrail();
            trail.sample(0, 63, -.5, other, false, (x, y, z) -> x < 1 ? 63 : 64);
            assertTrue(
                    !trail.spatial
                            && trail.destination().xCoord == 3
                            && trail.destination().zCoord == -.5);
            assertTrue(Math.abs(trail.destination().yCoord - 64.025) < .0001);
            trail.sample(0, 64, -.5, other, false, (x, y, z) -> x < 2 ? 64 : Double.NaN);
            assertTrue(trail.spatial && trail.destination().yCoord == 64.5);
            trail.sample(
                    3,
                    82,
                    -.5,
                    other,
                    true,
                    (x, y, z) -> {
                        throw new AssertionError();
                    });
            assertTrue(
                    trail.spatial
                            && trail.destination().xCoord == 3
                            && trail.destination().yCoord == 64.5);
            trail.sample(3, 62, -.5, other, false, (x, y, z) -> 62);
            assertTrue(trail.spatial);
            trail.sample(
                    0,
                    65,
                    0,
                    other,
                    true,
                    (x, y, z) -> {
                        throw new AssertionError();
                    });
            assertTrue(trail.spatial);
            trail.sample(0, 64, 0, other, false, (x, y, z) -> 64);
            assertTrue(!trail.spatial);
            System.out.println("QOL_CHEST_ROUTE_GROUND_AIR_PASSED");
            java.nio.FloatBuffer model =
                    java.nio.FloatBuffer.wrap(
                            new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
            java.nio.FloatBuffer perspective =
                    java.nio.FloatBuffer.wrap(
                            new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, -1, -1, 0, 0, -1, 0});
            net.minecraft.util.Vec3 start =
                    net.minecraft.util.Vec3.createVectorHelper(3, 63.025, 8.5);
            net.minecraft.util.Vec3 goal = net.minecraft.util.Vec3.createVectorHelper(3, 64.5, -.5);
            trail.sample(
                    3,
                    63,
                    8.5,
                    other,
                    false,
                    (x, y, z) -> z > 7 ? 63 : z > 6 ? 63.5625 : z > 4 ? 64 : 63);
            assertTrue(
                    !trail.spatial && trail.folds(start, goal, model, perspective, 3, 64.62, 8.5));
            trail.sample(3, 63, 8.5, other, false, (x, y, z) -> z > 7 ? 63 : z > 6 ? 63.5625 : 64);
            assertTrue(!trail.folds(start, goal, model, perspective, 3, 64.62, 8.5));
            trail.sample(3, 63, 8.5, other, false, (x, y, z) -> 63);
            assertTrue(!trail.folds(start, goal, model, perspective, 3, 64.62, 8.5));
            assertTrue(model.position() == 0 && perspective.position() == 0);
            System.out.println("QOL_TRAIL_DIRECTION_PASSED");
        } finally {
            Settings.Flag.SMART.on = smart;
            Settings.Flag.STEP_SEARCH.on = simple;
            Settings.Flag.STEP_CHESTS.on = only;
            Settings.Flag.ENABLED.on = enabled;
        }
    }

    void findItReplies() throws Exception {
        String jar = System.getProperty("qol.test.findit");
        if (jar == null) return;
        try (java.net.URLClassLoader loader =
                new java.net.URLClassLoader(
                        new java.net.URL[] {new java.io.File(jar).toURI().toURL()},
                        PlanTest.class.getClassLoader())) {
            String pkg = "com.gtnh.findit.service.";
            java.lang.reflect.Constructor<?> blocks =
                    loader.loadClass(pkg + "blockfinder.BlockFoundResponse")
                            .getConstructor(List.class);
            java.lang.reflect.Constructor<?> item =
                    loader.loadClass(pkg + "itemfinder.ItemFoundResponse")
                            .getConstructor(ItemStack.class);
            io.netty.channel.embedded.EmbeddedChannel ch =
                    new io.netty.channel.embedded.EmbeddedChannel(
                            new io.netty.channel.ChannelInboundHandlerAdapter());
            FindItBridge hook = new FindItBridge(loader, msg -> ch.writeOutbound(msg));
            ch.pipeline().addFirst("gtnhqol-nearby", hook);
            ItemStack expected = new ItemStack(Items.dye, 8, 2);
            Object positions =
                    blocks.newInstance(
                            Arrays.asList(new net.minecraft.world.ChunkPosition(32, 64, -8)));
            Object found = item.newInstance(expected);
            Nearby auto = new Nearby();
            auto.wanted.put(Plan.key(expected), expected);
            auto.wanted.put(
                    Plan.key(new ItemStack(Items.iron_ingot)), new ItemStack(Items.iron_ingot));
            auto.dispatch(hook, 100);
            Object first = ch.readOutbound();
            assertTrue(
                    first != null
                            && first.getClass()
                                    .getName()
                                    .equals(pkg + "itemfinder.FindItemRequest"));
            ItemStack sent = (ItemStack) first.getClass().getMethod("getStackToFind").invoke(first);
            assertTrue(Plan.same(sent, expected) && sent.stackSize == 1);
            ch.writeInbound(positions, found);
            assertTrue(auto.receive(101) && ch.readInbound() == null && auto.checked.size() == 1);
            assertEquals(11, hook.delay);
            assertEquals(26, FindItBridge.interval(25));
            assertTrue(
                    auto.nextKey(110, 9, 0, 0).equals(Plan.key(new ItemStack(Items.iron_ingot))));
            auto.dispatch(hook, 110);
            assertTrue(ch.readOutbound() == null);
            List<Storage.Box> cards = new ArrayList<>();
            java.util.function.Function<net.minecraft.world.ChunkPosition, Storage.Box> lookup =
                    pos -> {
                        Storage.Box b = new Storage.Box();
                        b.x = b.x2 = pos.chunkPosX;
                        b.y = pos.chunkPosY;
                        b.z = b.z2 = pos.chunkPosZ;
                        return b;
                    };
            auto.append(cards, Collections.emptyMap(), lookup);
            assertTrue(cards.size() == 1 && cards.get(0).take.size() == 1 && cards.get(0).x == 32);
            Storage.Box chest = cards.get(0);
            assertTrue(
                    chest.contents.isEmpty()
                            && chest.take.get(0).count == 0
                            && Plan.same(chest.take.get(0).stack, expected));
            chest.stamp = 102;
            cards.clear();
            auto.append(cards, Collections.singletonMap(chest.key(), chest), lookup);
            assertTrue(cards.isEmpty());
            auto.dispatch(hook, 111);
            Object second = ch.readOutbound();
            assertTrue(
                    ((ItemStack) second.getClass().getMethod("getStackToFind").invoke(second))
                                    .getItem()
                            == Items.iron_ingot);
            ch.writeInbound(
                    blocks.newInstance(Collections.emptyList()),
                    item.newInstance(new ItemStack(Items.iron_ingot)));
            assertTrue(auto.receive(112) && ch.readInbound() == null);
            auto.dispatch(hook, 122);
            assertTrue(ch.readOutbound() == null);
            assertTrue(auto.nextKey(122, 9, 0, 0).equals(Plan.key(expected)));
            assertEquals(2, auto.repeat());
            assertTrue(auto.running() && auto.checked.size() == 2);
            auto.dispatch(hook, 122);
            Object again = ch.readOutbound();
            assertTrue(
                    Plan.same(
                            (ItemStack) again.getClass().getMethod("getStackToFind").invoke(again),
                            expected));
            assertTrue(!auto.checked.get(Plan.key(expected)).result.isEmpty());
            ch.writeInbound(blocks.newInstance(Collections.emptyList()), found);
            assertTrue(auto.receive(123) && auto.checked.get(Plan.key(expected)).result.isEmpty());
            auto.dispatch(hook, 132);
            assertTrue(ch.readOutbound() == null);
            auto.dispatch(hook, 133);
            assertTrue(ch.readOutbound() != null);
            ch.writeInbound(
                    blocks.newInstance(Collections.emptyList()),
                    item.newInstance(new ItemStack(Items.iron_ingot)));
            assertTrue(auto.receive(134) && !auto.running());
            System.out.println("QOL_FAST_SEARCH_AND_RESCAN_PASSED");
            System.out.println("QOL_FINDIT_AUTO_CARDS_PASSED");
            loader.loadClass("com.gtnh.findit.util.ClientFinderHelperUtils")
                    .getMethod(
                            "rotateViewHelper",
                            net.minecraft.client.entity.EntityClientPlayerMP.class,
                            List.class);
            ItemStack carrot = new ItemStack(Items.carrot);
            HudSearch focus = new HudSearch("components", Arrays.asList(carrot, expected, carrot));
            assertEquals(2, focus.items.size());
            auto.focus = focus;
            auto.wanted.put(Plan.key(new ItemStack(Items.apple)), new ItemStack(Items.apple));
            auto.dispatch(hook, 144);
            Object priority = ch.readOutbound();
            assertTrue(
                    ((ItemStack) priority.getClass().getMethod("getStackToFind").invoke(priority))
                                    .getItem()
                            == Items.carrot);
            ch.writeInbound(positions, item.newInstance(carrot));
            assertTrue(auto.receive(145));
            focus.collect(Collections.emptyMap(), lookup);
            assertEquals(1, focus.boxes.size());
            assertEquals(1, focus.boxes.get(0).take.size());
            auto.dispatch(hook, 155);
            assertTrue(ch.readOutbound() != null);
            ch.writeInbound(positions, found);
            assertTrue(auto.receive(156));
            focus.collect(Collections.emptyMap(), lookup);
            assertEquals(1, focus.boxes.size());
            assertEquals(2, focus.boxes.get(0).take.size());
            assertTrue(focus.next() == null && focus.until == 316);
            System.out.println("QOL_CURSOR_FINDIT_PASSED");
            FindItBridge.Search q = new FindItBridge.Search(expected, 1);
            assertTrue(hook.begin(q));
            assertTrue(!hook.begin(new FindItBridge.Search(expected, 2)));
            ch.writeInbound(positions);
            assertTrue(q.result == null && ch.readInbound() == null);
            ch.writeInbound(found);
            assertTrue(
                    ch.readInbound() == null
                            && q.result.size() == 1
                            && q.result.get(0).chunkPosZ == -8);
            assertEquals(1, q.stack.stackSize);
            assertEquals(8, expected.stackSize);
            // Manual T and Y, an unrelated reply and a user request while pending.
            ch.writeInbound(positions, found);
            assertTrue(ch.readInbound() == positions && ch.readInbound() == found);
            FindItBridge.Search wrong = new FindItBridge.Search(new ItemStack(Items.dye, 1, 4), 2);
            assertTrue(hook.begin(wrong));
            ch.writeInbound(positions, found);
            assertTrue(
                    ch.readInbound() == positions
                            && ch.readInbound() == found
                            && wrong.result == null);
            assertTrue(hook.begin(q));
            Object manual =
                    loader.loadClass(pkg + "itemfinder.FindItemRequest")
                            .getConstructor(ItemStack.class)
                            .newInstance(expected);
            ch.writeOutbound(manual);
            assertTrue(ch.readOutbound() == manual);
            ch.writeInbound(positions);
            assertTrue(ch.readInbound() == positions && !hook.begin(q));
            ch.finish();
            System.out.println("QOL_FINDIT_REAL_MESSAGES_PASSED");
        }
    }

    void inventoryAndBatchRounding() {
        Recipe a =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.stick, 2)),
                        "test.a",
                        Arrays.asList(new ItemStack(Items.brick)));
        Recipe b =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.apple)),
                        "test.b",
                        Arrays.asList(new ItemStack(Items.stick, 4)));
        List<BookmarkItem> rows = Plan.make(b, 8);
        rows.addAll(Plan.make(a, 1));
        Plan p = new Plan("NEI", rows, Collections.emptySet());
        p.titles.put(a.getRecipeId(), "A");
        p.titles.put(b.getRecipeId(), "B");
        p.update(
                Arrays.asList(
                        BookmarkItem.of(-8, new ItemStack(Items.stick, 9)),
                        BookmarkItem.of(-8, new ItemStack(Items.brick, 8))));
        assertEquals(2, p.steps.size());
        assertEquals(12, p.steps.get(0).runs);
        assertEquals(8, p.steps.get(1).runs);
        assertEquals(4, p.needs.get(0).missing);
        p.update(
                Collections.singletonList(BookmarkItem.of(-50, new ItemStack(Items.stick, 8))),
                Arrays.asList(
                        BookmarkItem.of(-60, new ItemStack(Items.stick, 10)),
                        BookmarkItem.of(-60, new ItemStack(Items.apple, 8))));
        assertEquals(7, p.steps.get(0).runs);
        assertEquals(10, p.steps.get(0).pickup);
        assertEquals(8, p.steps.get(0).have);
        assertEquals(32, p.steps.get(0).want);
        assertEquals(8, p.steps.get(1).runs);
        System.out.println("QOL_STORED_PARTS_PASSED");
        assertEquals(8, rows.get(0).getMultiplier());
        Plan loaded = Favorites.load(Favorites.save(p, "Тестовая партия"));
        assertEquals(8, loaded.targets.get(b.getRecipeId()));
        BookmarkGrid grid = new BookmarkGrid();
        int group = Favorites.restore(grid, loaded);
        assertEquals(4, grid.size());
        assertEquals(group, Favorites.restore(grid, loaded));
        assertEquals(4, grid.size());
        Plan read = Recipes.fromGrid(grid, group);
        read.titles.put(a.getRecipeId(), "A");
        read.titles.put(b.getRecipeId(), "B");
        read.update(Collections.emptyList());
        assertEquals(2, read.steps.size());
        assertEquals(16, read.steps.get(0).runs);
        assertEquals(8, read.steps.get(1).runs);
        read.batch = 3;
        read.update(Collections.emptyList());
        assertEquals(48, read.steps.get(0).runs);
        assertEquals(8, grid.getBookmarkItem(0).multiplier);
        read.entries.add(BookmarkItem.of(-1, new ItemStack(Items.brick, 64)));
        read.groupCollapsed = true;
        read.pinnedRaw.add("fixed");
        Plan next = Favorites.load(Favorites.save(read, "С заметками"));
        assertTrue(next.pinnedRaw.contains("fixed"));
        assertTrue(next.fresh().initialItems.isEmpty());
        int group2 = Favorites.restore(grid, next);
        assertTrue(group2 != group && grid.getGroup(group2).collapsed);
        assertEquals(9, grid.size());
        assertEquals(group2, Favorites.restore(grid, next));
        assertEquals(24, Recipes.fromGrid(grid, group2).targets.get(b.getRecipeId()));
        System.out.println("QOL_FAVORITES_GRID_PASSED");
        p.update(Arrays.asList(BookmarkItem.of(-8, new ItemStack(Items.apple, 8))));
        assertTrue(p.complete);
    }
}
