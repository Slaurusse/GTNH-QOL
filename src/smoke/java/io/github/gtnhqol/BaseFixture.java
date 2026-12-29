package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;
import static io.github.gtnhqol.Settings.Flag.*;

import io.github.gtnhqol.bridge.*;
import io.github.gtnhqol.server.InventoryReader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.init.*;
import net.minecraft.item.*;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.ScreenShotHelper;

import org.lwjgl.opengl.GL11;

import java.util.*;

final class BaseFixture {
    static Wire.Location place(int x, int z, ItemStack... items) {
        Wire.Location l = new Wire.Location();
        l.x = x;
        l.y = 64;
        l.z = z;
        l.block = "minecraft:chest";
        Collections.addAll(l.contents, items);
        return l;
    }

    static void check(Minecraft mc, ScaledResolution size, ItemStack iron, ItemStack red) {
        BaseLink link = BaseLink.INSTANCE;
        GuiScreen old = mc.currentScreen;
        boolean enabled = ENABLED.on, track = TRACK.on, search = SEARCH.on;
        Set<String> saved = new LinkedHashSet<>(Settings.exclusions);
        try {
            Settings.exclusions.clear();
            ENABLED.on = TRACK.on = SEARCH.on = true;
            TeamChatFixture.check(link);
            Client.store.clear();
            mc.theWorld.setBlock(4, 64, 8, Blocks.chest, 3, 2);
            TileEntityChest chest = (TileEntityChest) mc.theWorld.getTileEntity(4, 64, 8);
            chest.setInventorySlotContents(0, iron.copy());
            UUID uuid = mc.thePlayer.getUniqueID();
            assertTrue(
                    InventoryReader.read(chest, uuid, 0, Collections.emptySet()).contents.size()
                            == 1);
            assertTrue(
                    InventoryReader.read(chest, uuid, 0, Collections.singleton("0:4:64:8"))
                            == null);
            assertTrue(
                    InventoryReader.read(chest, uuid, 0, Collections.singleton("minecraft:chest"))
                            == null);
            assertTrue(Wire.request(Wire.request(7, 3).payload())[0] == 7);
            TeamQuery q = TeamQuery.read(TeamQuery.make(Collections.singletonList(iron)).payload());
            assertTrue(
                    q.matches(iron)
                            && !q.matches(red)
                            && !q.matches(new ItemStack(Items.iron_ingot)));
            assertTrue(!io.github.gtnhqol.editor.TeamEditor.allowed(null, uuid));
            io.github.gtnhqol.server.StructureFixture.check(mc.theWorld);
            boolean previousFull = link.full;
            try {
                mc.theWorld.setBlock(10, 64, 8, Blocks.mob_spawner, 0, 2);
                Storage store = new Storage();
                Storage.Box nearby = store.locate(4, 64, 8);
                link.full = false;
                assertTrue(store.nearSpawner(nearby));
                link.full = true;
                assertTrue(!store.nearSpawner(nearby));
                link.full = false;
                mc.theWorld.setBlockToAir(10, 64, 8);
                store.clear();
                assertTrue(!store.nearSpawner(nearby));
                System.out.println("QOL_SPAWNER_CLIENT_AND_SERVER_PRIORITY_PASSED");
            } finally {
                link.full = previousFull;
                mc.theWorld.setBlockToAir(10, 64, 8);
            }
            Wire.Writer big = new Wire.Writer();
            for (int i = 0; i < 980; i++) big.append(place(i, 4, iron));
            byte[] bytes = big.finish();
            assertTrue(bytes.length > Wire.PAGE);
            Wire.Receiver r = new Wire.Receiver(42, 0);
            assertTrue(!r.accept(Wire.page(41, 0, Wire.OK, 9, 12, bytes, 0).payload()));
            assertTrue(!r.accept(Wire.page(42, 1, Wire.OK, 9, 12, bytes, 0).payload()));
            for (int i = 0; i < bytes.length; i += Wire.PAGE)
                assertTrue(
                        r.accept(Wire.page(42, 0, Wire.OK, 9, 12, bytes, i).payload())
                                == (i + Wire.PAGE >= bytes.length));
            assertTrue(Wire.read(r.data).size() == 980);
            reportPerformance(link, r, iron, red);
            System.out.println("QOL_BRIDGE_PAGING_BLACKLIST_AND_TEAM_FILTER_PASSED");
            Wire.Writer w = new Wire.Writer();
            Item[] types = {
                Items.iron_ingot,
                Items.redstone,
                Items.coal,
                Items.gold_ingot,
                Items.quartz,
                Items.brick,
                Items.stick,
                Items.flint,
                Items.diamond,
                Items.emerald,
                Items.glowstone_dust,
                Items.gold_nugget,
                Items.clay_ball,
                Items.leather,
                Items.paper,
                Items.string,
                Items.feather,
                Items.wheat,
                Items.sugar,
                Items.gunpowder,
                Items.blaze_rod,
                Items.ender_pearl,
                Items.netherbrick,
                Items.slime_ball,
                Items.blaze_powder,
                Items.repeater,
                Items.comparator,
                Items.clock,
                Items.compass,
                Items.bucket,
                Items.iron_pickaxe,
                Items.iron_axe
            };
            String[] names =
                    "Железный слиток|Красная пыль|Уголь|Золотой слиток|Кварц|Кирпич|Палка|Кремень|Алмаз|Изумруд|Светопыль|Самородок золота|Глина|Кожа|Бумага|Нить|Перо|Пшеница|Сахар|Порох|Огненный стержень|Жемчуг Края|Адский кирпич|Слизь|Огненный порошок|Повторитель|Компаратор|Часы|Компас|Ведро|Железная кирка|Железный топор"
                            .split("[|]");
            int[] count = {
                768, 840, 654, 516, 432, 405, 371, 284, 251, 210, 198, 181, 163, 151, 134, 120, 112,
                96, 80, 74, 63, 52, 48, 36, 32, 28, 21, 11, 8, 4, 2, 1
            };
            Wire.Location[] boxes = {
                place(4, 8), place(12, 2), place(17, 9), place(24, -6), place(30, 18), place(18, 42)
            };
            for (int i = 0; i < types.length; i++)
                boxes[i % 6].contents.add(
                        new ItemStack(types[i], count[i]).setStackDisplayName(names[i]));
            for (int i = 1; i <= 3; i++)
                boxes[i].contents.add(
                        new ItemStack(Items.iron_ingot, 512 / i).setStackDisplayName(names[0]));
            boxes[0].contents.add(
                    new ItemStack(Items.water_bucket, 3).setStackDisplayName("Ведро воды"));
            Wire.Location tankA = place(19, 3), tankB = place(21, -5);
            tankA.fluids.put("water", 32000L);
            tankA.fluids.put("lava", 8000L);
            // A real multi-variant block tests the world-to-wire-to-pin path without Railcraft in
            // dev.
            mc.theWorld.setBlock(3, 64, 7, Blocks.stained_hardened_clay, 14, 2);
            TileEntityChest sample = new TileEntityChest();
            sample.setWorldObj(mc.theWorld);
            sample.xCoord = 3;
            sample.yCoord = 64;
            sample.zCoord = 7;
            tankA.meta = BlockVariant.of(sample);
            assertTrue(tankA.meta == 14);
            tankA.block = "minecraft:stained_hardened_clay";
            mc.theWorld.setBlockToAir(3, 64, 7);
            tankB.fluids.put("water", 12000L);
            tankB.block = "minecraft:hopper";
            w.append(tankA);
            w.append(tankB);
            for (Wire.Location loc : boxes) w.append(loc);
            r = new Wire.Receiver(43, 0);
            assertTrue(r.accept(Wire.page(43, 0, Wire.OK, 12, 12, w.finish(), 0).payload()));
            link.acceptReport(r);
            assertTrue(link.advanceReport(Long.MAX_VALUE, 1000));
            assertTrue(link.full && Client.store.known().size() == 8);
            for (Storage.Box box : link.records.values()) {
                if (box.x == 19) {
                    assertTrue(
                            box.meta == 14
                                    && box.location().meta == 14
                                    && box.name.equals(
                                            Plan.label(
                                                    new ItemStack(
                                                            Blocks.stained_hardened_clay, 1, 14)))
                                    && box.fluids.get("water") == 32000L);
                    box.meta = 0;
                    System.out.println("QOL_TANK_VARIANT_14_NAME_ICON_AND_PIN_PASSED");
                    box.name = "Стальной резервуар";
                    box.block = Blocks.cauldron;
                }
                if (box.x == 21) {
                    box.name = "Входной люк";
                    box.block = Blocks.hopper;
                }
            }
            Settings.exclusions.add(link.scope() + "/0:4:64:8");
            assertTrue(Client.store.known().size() == 7);
            Settings.exclusions.clear();
            int previousPage = Settings.basePage;
            Settings.basePage = 0;
            BaseScreen screen = new BaseScreen(null);
            Settings.basePage = previousPage;
            mc.currentScreen = screen;
            screen.setWorldAndResolution(mc, size.getScaledWidth(), size.getScaledHeight());
            Plan active = Client.plan;
            Map<ItemStack, String> original = new IdentityHashMap<>();
            for (int frame = 0; frame < 8; frame++) {
                int i = frame % 4;
                Lang.select(frame < 4 ? "en_US" : "ru_RU");
                if (i == 0) {
                    Client.plan = Lang.russian() ? active : null;
                    for (Storage.Box box : link.records.values()) {
                        box.name =
                                box.x == 19
                                        ? (Lang.russian() ? "Стальной резервуар" : "Steel tank")
                                        : box.x == 21
                                                ? (Lang.russian() ? "Входной люк" : "Input hatch")
                                                : Lang.t("storage.chest");
                        for (codechicken.nei.bookmark.BookmarkItem entry : box.contents) {
                            ItemStack item = entry.itemStack;
                            if (!Lang.russian()) {
                                original.putIfAbsent(item, item.getDisplayName());
                                item.setStackDisplayName(
                                        new ItemStack(item.getItem(), 1, item.getItemDamage())
                                                .getDisplayName());
                            } else item.setStackDisplayName(original.get(item));
                        }
                    }
                }
                GL11.glClearColor(.09f, .1f, .12f, 1);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
                mc.entityRenderer.setupOverlayRendering();
                screen.layout = i == 0 ? 2 : i == 1 ? 1 : 0;
                screen.fluids = i == 3;
                screen.rebuild();
                screen.drawScreen(0, 0, 1);
                ScreenShotHelper.saveScreenshot(
                        mc.mcDataDir,
                        new String[] {
                                    "qol-base.png",
                                    "qol-grid.png",
                                    "qol-compact.png",
                                    "qol-fluids.png"
                                }
                                [i].replace(".png", Lang.russian() ? ".png" : "-en.png"),
                        mc.displayWidth,
                        mc.displayHeight,
                        mc.getFramebuffer());
            }
            assertTrue(screen.volumeOf("water") == 47000L);
            ScrollHandle h = screen.mainBar;
            h.layout(561, 172, 231, 0, 7, 54);
            screen.mouseClicked(562, 182, 0);
            assertTrue(h.active() && h.move(182) == 0 && h.move(650) == 47);
            screen.mouseClickMove(623, 261, 0, 0);
            assertTrue(h.move(261) == 18);
            screen.mouseMovedOrUp(565, 540, 0);
            assertTrue(!h.active());
            h.layout(561, 172, 231, 47, 7, 54);
            screen.mouseClicked(560, 389, 0);
            assertTrue(h.active() && h.move(389) == 47 && h.move(0) == 0);
            screen.mouseMovedOrUp(561, 0, 0);
            h.layout(561, 172, 231, 0, 7, 6);
            assertTrue(!h.active() && !h.press(561, 178));
            screen.detailBar.layout(863, 215, 148, 0, 4, 19);
            screen.mouseClicked(862, 355, 0);
            assertTrue(screen.detailBar.active() && screen.detailBar.move(355) == 15);
            screen.mouseMovedOrUp(854, 215, 0);
            assertTrue(!screen.detailBar.active());
            System.out.println("QOL_DRAG_BOTH_SCROLLBARS_PASSED");
            String page = Settings.menu;
            Settings.remember("resources");
            assertTrue(Options.reopen() instanceof BaseScreen);
            Settings.remember("team");
            assertTrue(Options.reopen() instanceof Options);
            Options parent = new Options(null);
            TeamScreen returnMenu = new TeamScreen(parent);
            mc.currentScreen = returnMenu;
            returnMenu.setWorldAndResolution(mc, size.getScaledWidth(), size.getScaledHeight());
            returnMenu.keyTyped((char) 0, org.lwjgl.input.Keyboard.KEY_ESCAPE);
            assertTrue(
                    mc.currentScreen == parent
                            && "display".equals(Settings.menu)
                            && Options.reopen() instanceof Options);
            mc.currentScreen = screen;
            assertTrue(Overlay.hideDistance(false, true, false, 128));
            assertTrue(!Overlay.hideDistance(false, true, false, 128.01));
            assertTrue(!Overlay.hideDistance(true, true, false, 200));
            System.out.println("QOL_ESCAPE_HOME_AND_DISTANCE_OVER_128_PASSED");
            Settings.remember("keys");
            assertTrue(((Options.Menu) ((Options) Options.reopen()).getScreen()).binds);
            Settings.remember(page);
            System.out.println("QOL_MENU_RESTORE_AND_TEAM_FALLBACK_PASSED");
            screen.onGuiClosed();
            Map<String, Boolean> people = new LinkedHashMap<>();
            people.put("Carbon", false);
            people.put("Atlas", true);
            people.put("Volt_42", true);
            people.put("CopperFox", false);
            people.put("Engineer", false);
            people.put("SteelGear", true);
            people.put("Miner_8", false);
            io.netty.buffer.ByteBuf packet = Roster.reply(27, Roster.OK, people).payload();
            // Going through the actual Forge converter matters. Reading payload() directly
            // hides the unused backing array bytes sent by 1.7.10.
            byte[] frame =
                    ((net.minecraft.network.play.server.S3FPacketCustomPayload)
                                    Roster.reply(27, Roster.OK, people).toS3FPacket())
                            .func_149168_d();
            assertTrue(frame.length == packet.readableBytes());
            assertTrue(
                    Roster.read(io.netty.buffer.Unpooled.wrappedBuffer(frame), 27)
                            .people
                            .equals(people));
            io.netty.buffer.ByteBuf oldBuffer = io.netty.buffer.Unpooled.buffer().writeBytes(frame);
            byte[] padded =
                    ((net.minecraft.network.play.server.S3FPacketCustomPayload)
                                    new cpw.mods.fml.common.network.internal.FMLProxyPacket(
                                                    oldBuffer, Wire.CHANNEL)
                                            .toS3FPacket())
                            .func_149168_d();
            assertTrue(
                    Roster.read(io.netty.buffer.Unpooled.wrappedBuffer(padded), 27)
                            .people
                            .equals(people));
            byte[] malformed = Arrays.copyOf(frame, 256);
            malformed[255] = 1;
            assertTrue(Roster.read(io.netty.buffer.Unpooled.wrappedBuffer(malformed), 27) == null);
            System.out.println(
                    "QOL_REAL_S3F_ROSTER_PASSED active=" + frame.length + " old=" + padded.length);
            assertTrue(
                    Roster.read(packet.duplicate(), 26) == null
                            && !Roster.valid("test\n/op")
                            && !Roster.valid("aa bb"));
            assertTrue(Roster.read(packet.slice(0, packet.readableBytes() - 1), 27) == null);
            Roster list = Roster.read(packet.duplicate(), 27);
            assertTrue(list.people.equals(people));
            assertTrue(
                    Roster.read(
                                            Roster.reply(
                                                            28,
                                                            Roster.DISABLED,
                                                            Collections.emptyMap())
                                                    .payload(),
                                            28)
                                    .state
                            == Roster.DISABLED);
            TeamScreen team = new TeamScreen(null);
            mc.currentScreen = team;
            team.setWorldAndResolution(mc, size.getScaledWidth(), size.getScaledHeight());
            assertTrue(team.filtered(list).get(2).equals("Volt_42"));
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            team.render(1170 / 2, 375 / 2, list);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-team.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            team.keyTyped('c', org.lwjgl.input.Keyboard.KEY_C);
            assertTrue(team.filtered(list).size() == 2);
            team.keyTyped('o', org.lwjgl.input.Keyboard.KEY_O);
            assertTrue(team.filtered(list).equals(Collections.singletonList("CopperFox")));
            assertTrue(!link.teamAvailable());
            link.roster = list;
            team.keyTyped('\r', org.lwjgl.input.Keyboard.KEY_RETURN);
            assertTrue(mc.currentScreen == team);
            System.out.println("QOL_TEAM_2X_FILTER_AND_COMPAT_LOCK_PASSED");
            Wire.Receiver revoke = new Wire.Receiver(44, 0);
            assertTrue(
                    revoke.accept(Wire.page(44, 0, Wire.NO_TEAM, 0, 0, new byte[0], 0).payload()));
            link.acceptReport(revoke);
            assertTrue(link.roster == null);
            team.onGuiClosed();
            assertTrue(Client.store.known().isEmpty());
            link.reset();
            assertTrue(!link.full);
            System.out.println("QOL_BASE_REFRESH_REVOKE_FALLBACK_2X_PASSED");
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            mc.currentScreen = old;
            link.reset();
            Settings.exclusions.clear();
            Settings.exclusions.addAll(saved);
            ENABLED.on = enabled;
            TRACK.on = track;
            SEARCH.on = search;
        }
    }

    static Wire.Receiver report(int serial, byte[] bytes) {
        Wire.Receiver packet = new Wire.Receiver(serial, 0);
        for (int i = 0; i < bytes.length; i += Wire.PAGE)
            packet.accept(Wire.page(serial, 0, Wire.OK, 12, 12, bytes, i).payload());
        return packet;
    }

    static void reportPerformance(BaseLink link, Wire.Receiver big, ItemStack iron, ItemStack red) {
        Plan saved = Client.plan;
        boolean dirty = Client.dirty;
        try {
            Client.plan = null;
            Client.dirty = false;
            link.acceptReport(big);
            int calls = 1;
            while (!link.advanceReport(Long.MAX_VALUE, 64)) {
                assertTrue(!link.full && link.records.isEmpty() && ++calls < 100);
            }
            assertTrue(calls > 20 && link.records.size() == 980 && !Client.dirty);
            System.out.println("QOL_IDLE_ATOMIC_REPORT_PASSED ticks=" + calls);
            BaseReport.Snapshot initial = link.snapshot;
            Wire.Receiver same = new Wire.Receiver(43, 0);
            same.accept(Wire.page(43, 0, Wire.SAME, 12, 12, new byte[0], 0).payload());
            link.acceptReport(same);
            assertTrue(initial == link.snapshot && !Client.dirty);
            assertTrue(Settings.pollSeconds(false) == 10 && Settings.pollSeconds(true) == 5);
            // A running tank changes the whole wire payload while the chests stay unchanged.
            Wire.Writer warm = new Wire.Writer();
            for (int i = 0; i < 980; i++) warm.append(place(i, 4, iron));
            Wire.Location tank = place(-1, 4);
            tank.fluids.put("water", 1000L);
            warm.append(tank);
            BaseReport previous = new BaseReport(report(47, warm.finish()), initial);
            while (!previous.advance(Long.MAX_VALUE, 2048)) {}
            Wire.Writer refill = new Wire.Writer();
            for (int i = 0; i < 980; i++) refill.append(place(i, 4, iron));
            tank.fluids.put("water", 1010L);
            refill.append(tank);
            BaseReport refreshed = new BaseReport(report(48, refill.finish()), previous.result);
            int slices = 0;
            long peak = 0;
            boolean done;
            do {
                long begin = System.nanoTime();
                done = refreshed.advance(begin + 450000, 2048);
                peak = Math.max(peak, System.nanoTime() - begin);
                assertTrue(++slices < 4000);
            } while (!done);
            assertTrue(
                    refreshed.reused == 980
                            && refreshed.result.boxes.get("0 -1 64 4").fluids.get("water")
                                    == 1010L);
            assertTrue(refreshed.result.boxes.get("0 10 64 4") == initial.boxes.get("0 10 64 4"));
            System.out.println(
                    "QOL_IDLE_TANK_UPDATE_PASSED reused="
                            + refreshed.reused
                            + " slices="
                            + slices
                            + " peak_us="
                            + (peak / 1000));
            Plan watch =
                    Recipes.single(
                            codechicken.nei.recipe.Recipe.of(
                                    Arrays.asList(new ItemStack(Items.compass)),
                                    "Верстак",
                                    Arrays.asList(iron)),
                            "Тест");
            Wire.Writer changed = new Wire.Writer();
            changed.append(place(-1, 4, red));
            for (int i = 979; i >= 0; i--) changed.append(place(i, 4, iron));
            Wire.Receiver packet = report(44, changed.finish());
            BaseReport cache = new BaseReport(packet, initial);
            while (!cache.advance(Long.MAX_VALUE, 500)) {}
            assertTrue(cache.reused == 980 && cache.result.boxes.size() == 981);
            assertTrue(!cache.result.changed(initial, watch));
            assertTrue(!refreshed.result.changed(previous.result, watch));
            Client.plan = watch;
            link.acceptReport(packet);
            assertTrue(!link.advanceReport(Long.MAX_VALUE, 1) && initial == link.snapshot);
            assertTrue(link.advanceReport(Long.MAX_VALUE, 10000));
            assertTrue(!Client.dirty && Client.store.available(watch).size() == 980);
            System.out.println("QOL_REUSE_MOVED_OFFSETS_AND_INDEX_PASSED reused=" + cache.reused);
            Wire.Writer one = new Wire.Writer();
            ItemStack extra = iron.copy();
            extra.stackSize++;
            for (int i = 0; i < 980; i++) one.append(place(i, 4, i == 350 ? extra : iron));
            link.acceptReport(report(45, one.finish()));
            assertTrue(link.advanceReport(Long.MAX_VALUE, 10000) && Client.dirty);
            assertTrue(
                    link.records.get("0 350 64 4").contents.get(0).getStackSize()
                            == extra.stackSize);
            assertTrue(!link.records.containsKey("0 -1 64 4"));
            System.out.println("QOL_REPORT_COUNT_AND_REMOVAL_PASSED");
            Wire.Writer huge = new Wire.Writer();
            Wire.Location box = place(2, 1);
            for (int i = 0; i < 2048; i++) box.contents.add(new ItemStack(Items.apple));
            huge.append(box);
            link.acceptReport(report(46, huge.finish()));
            assertTrue(!link.advanceReport(Long.MAX_VALUE, 64) && link.records.size() == 980);
            assertTrue(link.advanceReport(Long.MAX_VALUE, 4096));
            assertTrue(
                    link.records.size() == 1
                            && link.records.values().iterator().next().contents.size() == 2048);
            link.acceptReport(big);
            assertTrue(!link.advanceReport(Long.MAX_VALUE, 10));
            link.reset();
            assertTrue(
                    link.advanceReport(Long.MAX_VALUE, 4096)
                            && !link.full
                            && link.snapshot == null);
            System.out.println("QOL_LARGE_BOX_BUDGET_AND_CANCEL_PASSED");
        } finally {
            link.reset();
            Client.plan = saved;
            Client.dirty = dirty;
        }
    }
}
