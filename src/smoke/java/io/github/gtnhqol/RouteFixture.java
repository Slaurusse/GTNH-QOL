package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;
import static io.github.gtnhqol.Settings.Flag.*;

import static org.lwjgl.opengl.GL11.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.*;

import org.lwjgl.util.glu.GLU;

import java.util.*;

/** One in-memory client chunk. No server, connection, world saves or player ticks. */
final class RouteFixture {
    public static class TestMachine {
        public byte mTier = 1;
        public final Object map = new Object();

        public Object getRecipeMap() {
            return map;
        }

        public boolean isElectric() {
            return true;
        }

        public boolean isSteampowered() {
            return false;
        }

        public long maxEUInput() {
            return 32;
        }
    }

    public static class TestRecipe {
        public boolean mEnabled = true, mFakeRecipe;
        public int mEUt = 4;
        public ItemStack[] mInputs = {
            new ItemStack(Items.iron_ingot), new ItemStack(Items.comparator, 0, 1)
        };
        public ItemStack[] mOutputs = {new ItemStack(Items.string, 2)};
        public Object[] mFluidInputs, mFluidOutputs;
    }

    static void machineCheck() throws ReflectiveOperationException {
        TestRecipe recipe = new TestRecipe();
        ItemStack result = new ItemStack(Items.string, 0);
        ItemStack circuit = new ItemStack(Items.comparator, 0, 1);
        List<ItemStack> inputs = Arrays.asList(circuit, new ItemStack(Items.iron_ingot));
        List<TestRecipe> recipes = new ArrayList<>(Collections.singletonList(recipe));
        int eut = MachineRecipe.match(TestRecipe.class, recipes, result, 2, inputs);
        assertTrue(eut == 4);
        circuit.setItemDamage(2);
        assertTrue(MachineRecipe.match(TestRecipe.class, recipes, result, 2, inputs) == 0);
        circuit.setItemDamage(1);
        circuit.stackSize = 1;
        assertTrue(MachineRecipe.match(TestRecipe.class, recipes, result, 2, inputs) == 0);
        circuit.stackSize = 0;
        assertTrue(MachineRecipe.match(TestRecipe.class, recipes, result, 1, inputs) == 0);
        TestRecipe other = new TestRecipe();
        other.mEUt = 48;
        recipes.add(other);
        assertTrue(MachineRecipe.match(TestRecipe.class, recipes, result, 2, inputs) == 0);
        other.mFakeRecipe = true;
        assertTrue(MachineRecipe.match(TestRecipe.class, recipes, result, 2, inputs) == 4);
        TestMachine mill = new TestMachine() {};
        assertTrue(WorkRoute.machineTier(TestMachine.class, mill, mill.map, eut) == 1);
        assertTrue(
                WorkRoute.machineTier(TestMachine.class, mill, mill.map, 33) == WorkRoute.INVALID);
        assertTrue(
                WorkRoute.machineTier(TestMachine.class, mill, new Object(), eut)
                        == WorkRoute.INVALID);
        mill.mTier = 0;
        assertTrue(WorkRoute.machineTier(TestMachine.class, mill, mill.map, 8) == 0);
        assertTrue(WorkRoute.prefer(true, 3, 2000, 1, 16));
        assertTrue(!WorkRoute.prefer(true, 1, 4, 3, 400));
        assertTrue(WorkRoute.prefer(true, 3, 9, 3, 25));
        assertTrue(!WorkRoute.prefer(true, 3, 25, 3, 9));
        assertTrue(WorkRoute.prefer(false, 1, 4, 3, 400));
        assertTrue(!WorkRoute.prefer(false, 3, 400, 1, 4));
        assertTrue(WorkRoute.prefer(false, 3, 4, 1, 4));
        assertTrue(!WorkRoute.prefer(true, WorkRoute.INVALID, 1, 0, 9));
        System.out.println("QOL_HIGH_TIER_NEAREST_AND_ULV_PASSED");
        int slots = MachineRecipe.steamInputs(recipe, result);
        assertTrue(slots == 2);
        assertTrue(
                WorkRoute.steamTier(mill.map, mill.map, 32, slots, 2, false, true)
                        == WorkRoute.BRONZE);
        assertTrue(
                WorkRoute.steamTier(mill.map, mill.map, 32, slots, 2, true, true)
                        == WorkRoute.STEEL);
        assertTrue(
                WorkRoute.steamTier(mill.map, mill.map, 33, slots, 2, true, true)
                        == WorkRoute.INVALID);
        assertTrue(
                WorkRoute.steamTier(mill.map, mill.map, 4, slots, 1, true, true)
                        == WorkRoute.INVALID);
        assertTrue(
                WorkRoute.steamTier(mill.map, new Object(), 4, slots, 2, true, true)
                        == WorkRoute.INVALID);
        assertTrue(
                WorkRoute.steamTier(mill.map, mill.map, 4, slots, 2, true, false)
                        == WorkRoute.INVALID);
        assertTrue(WorkRoute.prefer(true, WorkRoute.STEEL, 16, WorkRoute.BRONZE, 4));
        assertTrue(WorkRoute.prefer(false, WorkRoute.BRONZE, 4, 1, 16));
        assertTrue(WorkRoute.prefer(true, 0, 25, WorkRoute.STEEL, 1));
        recipe.mFluidInputs = new Object[] {new Object()};
        assertTrue(MachineRecipe.steamInputs(recipe, result) == 0);
        recipe.mFluidInputs = null;
        assertTrue(MachineRecipe.steamInputs(recipe, new ItemStack(Items.apple)) == 0);
        System.out.println("QOL_STEAM_SLOTS_VOLTAGE_AND_OUTPUT_PASSED");
        System.out.println("QOL_SAVED_WIREMILL_CIRCUIT_1_AND_VOLTAGE_PASSED");
    }

    static void check(Minecraft mc) {
        assertTrue(mc.theWorld == null && mc.thePlayer == null && Client.plan == null);
        boolean smart = SMART.on, only = STEP_CHESTS.on;
        TileEntityRendererDispatcher tiles = TileEntityRendererDispatcher.instance;
        net.minecraft.client.renderer.texture.TextureManager previous = tiles.field_147553_e;
        net.minecraft.entity.EntityLivingBase camera = mc.renderViewEntity;
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        try {
            SMART.on = true;
            STEP_CHESTS.on = false;
            WorldSettings settings =
                    new WorldSettings(
                            1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.FLAT);
            NetHandlerPlayClient local = new NetHandlerPlayClient(mc, null, null);
            WorldClient world =
                    new WorldClient(local, settings, 0, EnumDifficulty.PEACEFUL, mc.mcProfiler) {
                        // Single test chunk without neighbouring light sources. The scene
                        // uses fixed brightness, so avoid propagating simulated skylight.
                        @Override
                        public boolean updateLightByType(EnumSkyBlock kind, int x, int y, int z) {
                            return false;
                        }
                    };
            world.doPreChunk(0, 0, true);
            EntityClientPlayerMP player =
                    new EntityClientPlayerMP(
                            mc, world, mc.getSession(), local, new StatFileWriter());
            mc.theWorld = world;
            mc.thePlayer = player;
            mc.renderViewEntity = player;
            tiles.field_147553_e = mc.getTextureManager();
            Block floor = Blocks.stonebrick;
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++) world.setBlock(x, 63, z, floor, 0, 2);
            for (int x : new int[] {5, 6, 11}) world.setBlock(x, 64, 5, Blocks.chest, 3, 2);
            ItemStack iron =
                    new ItemStack(Items.iron_ingot, 4).setStackDisplayName("Железный слиток");
            ItemStack red = new ItemStack(Items.redstone).setStackDisplayName("Красная пыль");
            ItemStack target = new ItemStack(Items.compass).setStackDisplayName("Компас");
            Client.plan =
                    Recipes.single(
                            Recipe.of(Arrays.asList(target), "Верстак", Arrays.asList(iron, red)),
                            "Тест");
            place(player, 64);
            Storage store = Client.store;
            Storage.Box a = store.locate(6, 64, 5), b = store.locate(11, 64, 5);
            assertTrue(a != null && a.x == 5 && a.x2 == 6 && b != null);
            store.hologram(a, new ItemStack[] {iron});
            store.hologram(b, new ItemStack[] {red});
            Client.plan.update(Collections.emptyList(), store.available());
            store.assign(Client.plan);
            assertTrue(store.active.size() == 2 && store.demand.boxes.size() == 1);
            assertTrue(Plan.same(Client.plan.current().output.itemStack, iron));
            mc.getFramebuffer().bindFramebuffer(true);
            ScaledResolution size = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
            Overlay overlay = new Overlay();
            render(mc, world, player, overlay, tiles, size, false);
            assertTrue(overlay.points.size() == 2);
            capture(mc, "route");
            STEP_CHESTS.on = true;
            place(player, 68);
            render(mc, world, player, overlay, tiles, size, true);
            assertTrue(
                    overlay.points.size() == 1 && overlay.points.keySet().iterator().next().x == 5);
            capture(mc, "route-air");
            world.setBlockToAir(6, 64, 5);
            overlay.world(1);
            assertTrue(overlay.points.isEmpty());
            SlotFixture.check(mc, size, a, iron, red);
            StorageFixture.check(mc, iron);
            BaseFixture.check(mc, size, iron, red);
            DenseFixture.check(mc, size);
            StageFixture.check(mc, size);
            ProductionFixture.check();
            HudFixture.check(mc, size);
            WorkRoute route = overlay.work;
            try {
                machineCheck();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            Object bender = new Object();
            assertTrue(WorkRoute.required(65, 2) == 33);
            assertTrue(!WorkRoute.compatible(bender, bender, 33, 32, 1, true));
            assertTrue(WorkRoute.compatible(bender, bender, 33, 128, 2, true));
            assertTrue(!WorkRoute.compatible(bender, new Object(), 12, 128, 2, true));
            assertTrue(!WorkRoute.compatible(bender, bender, 12, 32, 1, false));
            assertTrue(!WorkRoute.compatible(bender, bender, 0, 32, 1, true));
            assertTrue(
                    WorkRoute.benchName("forestry.factory.tiles.TileWorktable") != null
                            && WorkRoute.benchName("tconstruct.tools.logic.CraftingStationLogic")
                                    != null
                            && WorkRoute.benchName("tconstruct.tools.logic.ToolStationLogic")
                                    == null);
            boolean vis = VISIBLE.on, work = BENCH_ROUTE.on;
            VISIBLE.on = BENCH_ROUTE.on = true;
            place(player, 64);
            Client.plan =
                    Recipes.single(
                            Recipe.of(Arrays.asList(target), "Верстак", Arrays.asList(iron, red)),
                            "Тест");
            Client.plan.update(Collections.emptyList());
            assertTrue(WorkRoute.action(Client.plan) == null);
            Client.plan.update(
                    Arrays.asList(
                            codechicken.nei.bookmark.BookmarkItem.of(-50, iron),
                            codechicken.nei.bookmark.BookmarkItem.of(-50, red)));
            assertTrue(WorkRoute.action(Client.plan) != null);
            world.doPreChunk(6, 0, true);
            world.setBlock(97, 64, 5, Blocks.crafting_table, 0, 2);
            for (int i = 0; i < 60 && route.target() == null; i++) route.tick(Client.plan);
            assertTrue(
                    route.target() != null
                            && route.target().x == 97
                            && Double.isFinite(Overlay.distance(route.target())));
            lootAndBench(overlay, world, iron, red);
            BENCH_ROUTE.on = false;
            assertTrue(route.target() == null);
            BENCH_ROUTE.on = true;
            world.setBlockToAir(97, 64, 5);
            route.tick(Client.plan);
            assertTrue(route.target() == null);
            VISIBLE.on = vis;
            BENCH_ROUTE.on = work;
            System.out.println("QOL_WORKBENCH_128_AND_TIER_GUARD_PASSED");
            assertTrue(glGetError() == GL_NO_ERROR);
        } finally {
            tiles.field_147553_e = previous;
            Client.store.clear();
            Client.plan = null;
            mc.thePlayer = null;
            mc.renderViewEntity = camera;
            mc.theWorld = null;
            SMART.on = smart;
            STEP_CHESTS.on = only;
            glMatrixMode(GL_MODELVIEW);
            glPopMatrix();
            glMatrixMode(GL_PROJECTION);
            glPopMatrix();
            mc.getFramebuffer().unbindFramebuffer();
            glPopAttrib();
        }
        assertTrue(glGetError() == GL_NO_ERROR);
        System.out.println("QOL_ROUTE_RENDER_2X_PASSED");
    }

    private static void lootAndBench(
            Overlay overlay, WorldClient world, ItemStack iron, ItemStack red) {
        Storage store = Client.store;
        Plan p = Client.plan;
        boolean track = TRACK.on, search = SEARCH.on, route = ROUTE.on, only = STEP_CHESTS.on;
        String id = BaseLink.INSTANCE.scope() + "/0:11:64:5";
        boolean added = Settings.loot.add(id);
        try {
            TRACK.on = SEARCH.on = ROUTE.on = true;
            store.clear();
            world.setBlock(11, 64, 5, Blocks.chest, 3, 2);
            Storage.Box box = store.locate(11, 64, 5);
            box.contents.add(BookmarkItem.of(-60, iron));
            store.remember(box);
            List<BookmarkItem> carried = Collections.singletonList(BookmarkItem.of(-50, red));
            List<Storage.Box> loot = store.lootBoxes();
            assertTrue(loot.size() == 1);
            String benchHint = p.currentHint();
            for (boolean currentOnly : new boolean[] {true, false}) {
                STEP_CHESTS.on = currentOnly;
                p.update(PlanStock.combined(carried, loot, p.machines), store.available(p));
                PlanStock.pickup(p, carried, loot);
                store.assign(p);
                overlay.work.tick(p);
                assertTrue(p.lootPickup != null && p.currentHint().equals(benchHint));
                assertTrue(store.highlighted().size() == 1);
                Storage.Box marked = store.highlighted().get(0);
                assertTrue(marked.x == 11 && marked.take.get(0).count == 4);
                assertTrue(overlay.routeTarget() != null && overlay.routeTarget().x == 97);
                BENCH_ROUTE.on = false;
                assertTrue(overlay.routeTarget() == null);
                BENCH_ROUTE.on = true;
                store.nearby.focus = new HudSearch("iron", Collections.singletonList(iron));
                store.nearby.focus.boxes.add(marked);
                assertTrue(overlay.routeTarget() == marked);
                store.nearby.focus = null;
                assertTrue(overlay.routeTarget() == overlay.work.target());
            }
            System.out.println("QOL_LOOT_HIGHLIGHT_BENCH_ROUTE_AND_MANUAL_OVERRIDE_PASSED");
        } finally {
            if (added) Settings.loot.remove(id);
            store.clear();
            BENCH_ROUTE.on = true;
            TRACK.on = track;
            SEARCH.on = search;
            ROUTE.on = route;
            STEP_CHESTS.on = only;
        }
    }

    private static void place(EntityClientPlayerMP p, double y) {
        p.setPosition(8.5, y + p.yOffset, 12.5);
        p.lastTickPosX = p.posX;
        p.lastTickPosY = p.posY;
        p.lastTickPosZ = p.posZ;
        p.rotationYaw = 180;
        p.onGround = y == 64;
        p.capabilities.isFlying = !p.onGround;
    }

    private static void render(
            Minecraft mc,
            WorldClient world,
            EntityClientPlayerMP player,
            Overlay overlay,
            TileEntityRendererDispatcher tiles,
            ScaledResolution size,
            boolean flight) {
        glClearColor(.15f, .19f, .24f, 1);
        glDepthMask(true);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        glMatrixMode(GL_PROJECTION);
        glLoadIdentity();
        GLU.gluPerspective(65, (float) mc.displayWidth / mc.displayHeight, .05f, 100);
        glMatrixMode(GL_MODELVIEW);
        glLoadIdentity();
        glRotatef(flight ? 42 : 16, 1, 0, 0);
        glPushMatrix();
        glTranslated(-player.posX, -player.posY, -player.posZ);
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_TEXTURE_2D);
        glDisable(GL_LIGHTING);
        glDisable(GL_CULL_FACE);
        glColor4f(1, 1, 1, 1);
        RenderBlocks blocks = new RenderBlocks();
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        for (int x = -10; x < 27; x++)
            for (int z = 1; z <= 16; z++) {
                block(blocks, Blocks.stonebrick, x, 63, z, 0);
                if (z == 1)
                    for (int y = 64; y <= 70; y++) {
                        boolean beam = x % 4 == 0 || y == 64 || y == 68;
                        block(blocks, beam ? Blocks.log : Blocks.planks, x, y, z, beam ? 1 : 5);
                    }
            }
        for (int x : new int[] {5, 6, 11})
            tiles.renderTileEntityAt(world.getTileEntity(x, 64, 5), x, 64, 5, 1);
        glPopMatrix();
        overlay.world(1);
        mc.entityRenderer.setupOverlayRendering();
        overlay.draw(size.getScaledWidth(), size.getScaledHeight());
        assertTrue(glGetError() == GL_NO_ERROR);
    }

    private static void block(RenderBlocks blocks, Block block, int x, int y, int z, int meta) {
        glPushMatrix();
        glTranslated(x + .5, y + .5, z + .5);
        blocks.renderBlockAsItem(block, meta, .8f);
        glPopMatrix();
    }

    private static void capture(Minecraft mc, String name) {
        ScreenShotHelper.saveScreenshot(
                mc.mcDataDir,
                "qol-" + name + ".png",
                mc.displayWidth,
                mc.displayHeight,
                mc.getFramebuffer());
    }
}
