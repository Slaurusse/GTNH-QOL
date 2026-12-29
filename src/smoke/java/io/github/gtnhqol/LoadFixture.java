package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.ContainerFurnace;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityFurnace;

import java.util.*;

final class LoadFixture {
    private static ItemStack ore(int n) {
        return new ItemStack(Blocks.iron_ore, n);
    }

    private static ItemStack metal(int n) {
        return new ItemStack(Items.iron_ingot, n);
    }

    private static List<BookmarkItem> stock(ItemStack... items) {
        List<BookmarkItem> out = new ArrayList<>();
        for (ItemStack item : items) out.add(BookmarkItem.of(-50, item));
        return out;
    }

    private static Plan smelt() {
        Recipe r =
                Recipe.of(
                        Collections.singletonList(metal(1)),
                        "Furnace",
                        Collections.singletonList(ore(1)));
        return new Plan("test", Plan.make(r, 8), Collections.emptySet());
    }

    private static void recalc(Plan p, ItemStack... items) {
        for (int i = 0; i < 4; i++) {
            p.update(PlanStock.combined(stock(items), Collections.emptyList(), p.machines));
            if (!p.machines.reconcile(p)) return;
        }
        throw new AssertionError("Reservation did not settle");
    }

    private static Plan.Step find(Plan plan, Recipe recipe) {
        return plan.steps.stream().filter(s -> s.id.equals(recipe.getRecipeId())).findFirst().get();
    }

    private static void recalcStored(Plan p, Storage storage, ItemStack... items) {
        for (int i = 0; i < 5; i++) {
            p.update(
                    PlanStock.combined(stock(items), Collections.emptyList(), p.machines),
                    storage.available(p));
            if (!p.machines.reconcile(p)) {
                storage.assign(p);
                return;
            }
        }
        throw new AssertionError("Bender reservations did not settle");
    }

    private static ItemStack plate(int n) {
        return new ItemStack(Items.gold_ingot, n);
    }

    // 16 gears, 4 rods and 4 plates each. Six rods already held.
    private static void twoStacks() {
        Recipe gear =
                Recipe.of(
                        Collections.singletonList(new ItemStack(Items.compass)),
                        "Верстак",
                        Arrays.asList(plate(4), new ItemStack(Items.stick, 4)));
        Recipe plates =
                Recipe.of(
                        Collections.singletonList(plate(1)),
                        "gt.recipe.metalbender",
                        Collections.singletonList(metal(1)));
        Recipe rods =
                Recipe.of(
                        Collections.singletonList(new ItemStack(Items.stick)),
                        "Верстак",
                        Collections.singletonList(metal(1)));
        Recipe ingots =
                Recipe.of(
                        Collections.singletonList(metal(1)),
                        "Furnace",
                        Collections.singletonList(ore(1)));
        List<BookmarkItem> entries = Plan.make(gear, 16);
        for (Recipe r : Arrays.asList(rods, plates, ingots)) entries.addAll(Plan.make(r, 0));
        Plan p = new Plan("test", entries, Collections.emptySet());
        Storage storage = new Storage();
        Storage.Box box = new Storage.Box();
        box.chest = false;
        box.x = box.x2 = 30;
        ItemStack sticks = new ItemStack(Items.stick, 6);
        recalcStored(p, storage, sticks, metal(128));
        assertTrue(find(p, plates).runs == 64 && find(p, rods).runs == 58);
        p.machines.begin(box, find(p, plates), new ItemStack[] {sticks, metal(64), metal(64)});
        p.machines.observe(
                new ItemStack[] {sticks, null, metal(64)}, Collections.singletonList(metal(63)));
        p.machines.observe(
                new ItemStack[] {sticks, null, null}, Arrays.asList(metal(63), metal(64)));
        box.contents.addAll(stock(metal(64), metal(63), plate(1)));
        storage.remember(box);
        recalcStored(p, storage, sticks);
        Plan.Step step = find(p, plates);
        assertTrue(step.runs == 63 && step.loadedRuns == 63 && step.pickup == 1);
        assertTrue(
                step.waitingForOutput()
                        && step.displayedHave() == 1
                        && StepDemand.parts(step).isEmpty());
        assertTrue(find(p, ingots).runs == 0 && find(p, ingots).pickup == 58);
        assertTrue(
                storage.active.stream()
                        .anyMatch(
                                b ->
                                        b.take.stream()
                                                .anyMatch(
                                                        t ->
                                                                Plan.same(t.stack, metal(1))
                                                                        && t.count == 58)));
        assertTrue(
                box.contents.get(0).getStackSize() == 64
                        && box.contents.get(1).getStackSize() == 63);
        p.machines.close();
        p.machines.begin(box, step, new ItemStack[] {sticks, null});
        box.contents.clear();
        box.contents.addAll(stock(metal(63), plate(1)));
        p.machines.observe(new ItemStack[] {sticks, metal(64)}, Arrays.asList(metal(63), plate(1)));
        recalcStored(p, storage, sticks, metal(64));
        assertTrue(find(p, plates).loadedRuns == 63 && find(p, ingots).runs == 0);
        assertTrue(find(p, ingots).pickup == 0 && find(p, rods).runs == 58);
        box.contents.clear();
        box.contents.addAll(stock(plate(64)));
        recalcStored(p, storage, sticks, metal(64));
        step = find(p, plates);
        assertTrue(!step.waitingForOutput() && step.runs == 0 && step.toCollect() == 64);
        assertTrue(!p.machines.reserved(box, metal(1)));
        System.out.println("QOL_BENDER_TWO_STACKS_SHARED_INGOTS_AND_WITHDRAWAL_PASSED");
    }

    static void check() {
        boolean smart = SMART.on,
                track = TRACK.on,
                search = SEARCH.on,
                full = BaseLink.INSTANCE.full;
        Station old = Client.station;
        Plan oldPlan = Client.plan;
        Set<String> loot = new HashSet<>(Settings.loot);
        try {
            TRACK.on = SEARCH.on = SMART.on = true;
            BaseLink.INSTANCE.full = false;
            Client.station = null;
            twoStacks();
            Plan p = smelt();
            recalc(p, ore(8));
            Storage.Box furnace = new Storage.Box();
            furnace.block = Blocks.furnace;
            furnace.chest = false;
            assertTrue(WorkRoute.accepts(furnace, p.current()));
            p.machines.begin(furnace, p.current(), new ItemStack[] {ore(8), null});
            assertTrue(
                    !p.machines.observe(new ItemStack[] {null, ore(8)}, Collections.emptyList()));
            assertTrue(
                    p.machines.observe(
                            new ItemStack[] {null, null}, Collections.singletonList(ore(7))));
            recalc(p);
            assertTrue(
                    !p.complete
                            && p.current().loadedRuns == 8
                            && p.current().parts().get(0).total == 0);
            assertTrue(p.needs.stream().noneMatch(n -> n.missing > 0));
            recalc(p, metal(1));
            assertTrue(p.current().loadedRuns == 7 && p.current().runs == 7);
            assertTrue(
                    p.machines.observe(
                            new ItemStack[] {ore(2), metal(1)}, Collections.singletonList(ore(5))));
            recalc(p, metal(1), ore(2));
            assertTrue(p.current().loadedRuns == 5 && p.current().parts().get(0).total == 2);
            recalc(p, metal(8));
            assertTrue(p.complete && !p.machines.reserved(furnace, ore(1)));
            System.out.println("QOL_MACHINE_BATCH_RESULT_RETURN_AND_CURSOR_PASSED");
            p = smelt();
            recalc(p, ore(8));
            p.machines.begin(furnace, p.current(), new ItemStack[] {ore(8)});
            assertTrue(p.machines.observe(new ItemStack[] {ore(7)}, Collections.emptyList()));
            recalc(p, ore(7));
            assertTrue(p.current().loadedRuns == 1 && p.current().parts().get(0).total == 7);
            p.machines.clear();
            recalc(p, ore(7));
            assertTrue(p.current().material != null && p.current().remaining() == 1);
            System.out.println("QOL_INSTANT_MACHINE_CONSUMPTION_AND_RESET_PASSED");

            Storage storage = new Storage();
            // Exercise GUI binding and a real vanilla slot layout, including an out-of-order sync.
            Client.plan = p = smelt();
            recalc(p, ore(8));
            InventoryPlayer inv = new InventoryPlayer(Client.mc.thePlayer);
            inv.mainInventory[0] = ore(8);
            TileEntityFurnace tileFurnace = new TileEntityFurnace();
            ContainerFurnace gui = new ContainerFurnace(inv, tileFurnace);
            p.machines.open(p, furnace, inv);
            storage.watch(gui, furnace);
            storage.readSlots(gui, furnace, inv);
            inv.mainInventory[0] = null;
            assertTrue(storage.readSlots(gui, furnace, inv));
            recalc(p);
            assertTrue(p.goal().loadedRuns == 1);
            tileFurnace.setInventorySlotContents(0, ore(7));
            assertTrue(storage.readSlots(gui, furnace, inv));
            recalc(p);
            assertTrue(p.goal().loadedRuns == 8 && storage.available(p).isEmpty());
            assertTrue(p.machines.destination(p.goal()).key().equals(furnace.key()));
            inv.mainInventory[0] = ore(2);
            tileFurnace.setInventorySlotContents(0, ore(5));
            assertTrue(storage.closing(gui, inv));
            recalc(p, ore(2));
            assertTrue(p.goal().loadedRuns == 6 && p.goal().parts().get(0).total == 2);
            Client.plan = oldPlan;
            p = smelt();
            System.out.println("QOL_MACHINE_DELAYED_SYNC_AND_CLOSE_PASSED");

            Plan refill = smelt();
            recalc(refill, ore(8));
            refill.machines.begin(furnace, refill.current(), new ItemStack[] {ore(8)});
            refill.machines.observe(new ItemStack[] {ore(4)}, Collections.singletonList(ore(3)));
            refill.machines.observe(new ItemStack[] {ore(4)}, Collections.singletonList(ore(2)));
            refill.machines.observe(new ItemStack[] {null}, Collections.singletonList(ore(6)));
            recalc(refill);
            assertTrue(refill.goal().loadedRuns == 8);

            Recipe alloy =
                    Recipe.of(
                            Collections.singletonList(metal(2)),
                            "gt.recipe.alloysmelter",
                            Arrays.asList(ore(3), new ItemStack(Items.redstone)));
            Plan mix = new Plan("test", Plan.make(alloy, 4), Collections.emptySet());
            ItemStack red = new ItemStack(Items.redstone, 4);
            recalc(mix, ore(12), red);
            mix.machines.begin(furnace, mix.goal(), new ItemStack[] {ore(12), red});
            mix.machines.observe(
                    new ItemStack[] {null, null},
                    Arrays.asList(ore(9), new ItemStack(Items.redstone, 3)));
            recalc(mix);
            assertTrue(
                    mix.goal().loadedRuns == 4
                            && mix.goal().parts().stream().allMatch(part -> part.total == 0));
            recalc(mix, metal(2));
            assertTrue(mix.goal().loadedRuns == 3 && mix.goal().runs == 3);
            System.out.println("QOL_MULTI_INPUT_BATCH_AND_TOP_UP_PASSED");
            Storage.Box chest = new Storage.Box();
            chest.x = chest.x2 = 18;
            chest.y = 64;
            chest.z = chest.z2 = 7;
            chest.contents.addAll(stock(ore(5)));
            storage.remember(chest);
            Settings.loot.add(BaseLink.INSTANCE.scope() + "/0:18:64:7");
            List<Storage.Box> found = storage.lootBoxes();
            assertTrue(found.size() == 1 && storage.available(p).isEmpty());
            List<BookmarkItem> real = stock(ore(3));
            p.update(PlanStock.combined(real, found, p.machines));
            PlanStock.pickup(p, real, found);
            storage.assign(p);
            assertTrue(p.current().material == null && p.lootPickup.toCollect() == 5);
            assertTrue(real.get(0).getStackSize() == 3 && storage.demand.boxes.size() == 1);
            assertTrue(
                    storage.demand.nearest(b -> 1) == null && WorkRoute.action(p) == p.current());
            storage.assign(p);
            assertTrue(storage.demand.boxes.size() == 1);
            assertTrue(storage.demand.nearest(b -> 1) == null);
            Station station = new Station(null);
            TileEntityChest tile = new TileEntityChest();
            tile.xCoord = 18;
            tile.yCoord = 64;
            tile.zCoord = 7;
            station.sides.put(tile, Collections.singletonList(ore(5)));
            Client.station = station;
            assertTrue(storage.lootBoxes().isEmpty());
            PlanStock.pickup(p, stock(ore(8)), storage.lootBoxes());
            assertTrue(p.lootPickup == null);
            Client.station = null;
            chest.contents.clear();
            chest.contents.addAll(stock(metal(8)));
            p.update(PlanStock.combined(Collections.emptyList(), storage.lootBoxes(), p.machines));
            assertTrue(p.complete);
            System.out.println("QOL_LOOT_VIRTUAL_STOCK_AND_LIVE_STATION_PASSED");
            chest.contents.clear();
            chest.contents.addAll(stock(PlanTest.toolStack(1, "Bronze", 100)));
            p = PlanTest.demand(1, 2);
            p.update(PlanStock.combined(Collections.emptyList(), storage.lootBoxes(), p.machines));
            PlanStock.pickup(p, Collections.emptyList(), storage.lootBoxes());
            assertTrue(
                    p.toolNotice == null && p.lootPickup != null && p.lootPickup.toCollect() == 1);
            System.out.println("QOL_LOOT_TOOL_SINGLE_PICKUP_PASSED");
        } finally {
            Client.plan = oldPlan;
            Client.station = old;
            Settings.loot.clear();
            Settings.loot.addAll(loot);
            BaseLink.INSTANCE.full = full;
            SMART.on = smart;
            TRACK.on = track;
            SEARCH.on = search;
        }
    }
}
