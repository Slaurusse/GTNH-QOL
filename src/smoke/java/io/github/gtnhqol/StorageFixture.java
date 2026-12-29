package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.*;
import static io.github.gtnhqol.Settings.Flag.*;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.cleanroommc.modularui.utils.item.PlayerMainInvWrapper;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiFurnace;
import net.minecraft.entity.player.*;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.world.ChunkPosition;

import java.util.*;

final class StorageFixture {
    // Match the two public, client-side JABBA display methods. No server inventory.
    public static final class SampleBarrel extends TileEntityFurnace {
        ItemStack stored;
        boolean linked;

        public ItemStack getStoredItemType() {
            return stored == null ? null : stored.copy();
        }

        public boolean getLinked() {
            return linked;
        }
    }

    static void check(Minecraft mc, ItemStack iron) {
        Storage store = new Storage();
        boolean enabled = ENABLED.on,
                frames = SLOT_FRAMES.on,
                visible = VISIBLE.on,
                search = SEARCH.on,
                track = TRACK.on;
        Container original = mc.thePlayer.openContainer;
        net.minecraft.client.gui.GuiScreen screen = mc.currentScreen;
        try {
            ENABLED.on = VISIBLE.on = SLOT_FRAMES.on = SEARCH.on = TRACK.on = true;
            mc.theWorld.setBlock(8, 64, 5, Blocks.furnace, 3, 2);
            Storage.Box marker = store.locate(8, 64, 5);
            assertTrue(
                    marker != null
                            && marker.inventory
                            && !marker.chest
                            && !marker.name.equals("Сундук"));
            String key = Plan.key(iron);
            Client.plan.update(Collections.emptyList());
            store.assign(Client.plan);
            store.nearby.wanted.clear();
            FindItBridge.Search reply = new FindItBridge.Search(iron, Client.tick - 1);
            reply.result = Collections.singletonList(new ChunkPosition(8, 64, 5));
            store.nearby.wanted.put(key, iron);
            store.nearby.checked.put(key, reply);
            store.refreshSearch();
            assertTrue(
                    store.active.size() == 1
                            && store.active.get(0).x == 8
                            && store.active.get(0).take.get(0).count == 0);
            assertTrue(store.available().isEmpty());
            assertTrue(store.demand.nearest(Storage.Box::distance).x == 8);
            assertTrue(store.nearby.nextKey(reply.sent + 159, 0, 0, 0) == null);
            assertTrue(key.equals(store.nearby.nextKey(reply.sent + 160, 0, 0, 0)));
            HudSearch focus = new HudSearch("Железо", Collections.singletonList(iron));
            focus.accept(key, reply, Client.tick);
            store.nearby.focus = focus;
            store.refreshSearch();
            assertTrue(focus.boxes.size() == 1 && focus.boxes.get(0).name.equals(marker.name));
            TileEntityFurnace furnace = (TileEntityFurnace) mc.theWorld.getTileEntity(8, 64, 5);
            InventoryPlayer inv = mc.thePlayer.inventory;
            inv.setInventorySlotContents(0, iron.copy());
            furnace.setInventorySlotContents(2, iron.copy());
            GuiFurnace gui = new GuiFurnace(inv, furnace);
            Container c = gui.inventorySlots;
            mc.thePlayer.openContainer = c;
            mc.currentScreen = gui;
            store.watch(c, marker);
            assertTrue(store.readSlots(c, marker, inv) && store.available().size() == 1);
            assertEquals(iron.stackSize, store.available().get(0).getStackSize());
            SlotHighlights highlights = new SlotHighlights();
            Client.store.clear();
            Client.store.nearby.focus = focus;
            highlights.onPreDraw(gui);
            assertTrue(highlights.color(c, c.getSlot(2)) == SlotHighlights.CURRENT);
            assertTrue(highlights.color(c, c.getSlot(c.inventorySlots.size() - 9)) == 0);
            assertTrue(store.closing(c, inv) && store.available().isEmpty());
            store.refreshSearch();
            assertTrue(store.active.size() == 1 && store.active.get(0).take.get(0).count == 0);
            Storage.Box reopened = store.locate(8, 64, 5);
            FindItBridge.Search emptyReply = new FindItBridge.Search(iron, Client.tick + 1);
            emptyReply.result = Collections.emptyList();
            store.nearby.checked.put(key, emptyReply);
            store.refreshSearch();
            assertTrue(store.active.isEmpty());
            store.nearby.checked.put(key, reply);
            store.watch(c, reopened);
            furnace.setInventorySlotContents(2, null);
            assertTrue(store.closing(c, inv));
            store.refreshSearch();
            assertTrue(
                    store.active.isEmpty() && focus.boxes.isEmpty() && store.available().isEmpty());
            System.out.println("QOL_MACHINE_FINDIT_CLICK_SLOT_AND_WITHDRAW_PASSED");

            ModularSlot user = new ModularSlot(new PlayerMainInvWrapper(inv), 0);
            ModularSlot real =
                    new ModularSlot(new ItemStackHandler(new ItemStack[] {iron.copy()}), 0);
            ModularSlot phantom =
                    new ModularSlot(new ItemStackHandler(new ItemStack[] {iron.copy()}), 0) {
                        @Override
                        public boolean isPhantom() {
                            return true;
                        }
                    };
            assertTrue(!StorageSlots.real(user, inv));
            assertTrue(StorageSlots.real(real, inv));
            assertTrue(!StorageSlots.real(phantom, inv));
            assertTrue(StorageSlots.read(real) != null);
            assertTrue(
                    StorageSlots.read(
                                    new Slot(furnace, 1, 1, 1) {
                                        public ItemStack getStack() {
                                            throw new IndexOutOfBoundsException();
                                        }
                                    })
                            == null);
            assertTrue(
                    StorageSlots.read(
                                    new Slot(furnace, 1, 1, 1) {
                                        public ItemStack getStack() {
                                            return iron;
                                        }

                                        public boolean canTakeStack(EntityPlayer player) {
                                            return false;
                                        }
                                    })
                            == null);
            System.out.println("QOL_MACHINE_MODULARUI_PHANTOM_AND_PLAYER_FILTER_PASSED");

            SampleBarrel barrel = new SampleBarrel();
            barrel.stored = iron.copy();
            barrel.stored.stackSize = 4096;
            mc.theWorld.setBlock(10, 64, 5, Blocks.furnace, 3, 2);
            mc.theWorld.setTileEntity(10, 64, 5, barrel);
            if (!mc.theWorld.loadedTileEntityList.contains(barrel))
                mc.theWorld.loadedTileEntityList.add(barrel);
            BarrelStock index = store.barrels;
            String type = barrel.getClass().getName();
            assertTrue(index.scan(store, type));
            Map<String, Storage.Box> entries = new HashMap<>();
            index.append(entries);
            assertEquals(1, entries.size());
            Storage.Box box = entries.values().iterator().next();
            assertTrue(box.barrel && box.name.contains("JABBA") && !box.hintOnly);
            HudSearch barrelFocus = new HudSearch("Железо", Collections.singletonList(iron));
            barrelFocus.localOnly = true;
            barrelFocus.collect(entries, pos -> null);
            assertTrue(barrelFocus.boxes.size() == 1 && barrelFocus.boxes.get(0).x == 10);
            assertEquals(4096, box.contents.get(0).getStackSize());
            assertTrue(!index.scan(store, type));
            Plan plan = Client.plan;
            plan.update(Collections.emptyList(), store.available());
            store.assign(plan);
            store.assign(plan);
            assertTrue(store.demand.boxes.size() == 1 && store.demand.boxes.get(0).x == 10);
            assertEquals(iron.stackSize, store.demand.boxes.get(0).take.get(0).count);
            barrel.stored.stackSize = 2;
            assertTrue(index.scan(store, type));
            assertEquals(2, store.available().get(0).getStackSize());
            plan.update(Collections.emptyList(), store.available());
            store.assign(plan);
            assertEquals(2, store.demand.boxes.get(0).take.get(0).count);
            barrel.linked = true;
            assertTrue(index.scan(store, type) && store.available().isEmpty());
            plan.update(Collections.emptyList(), store.available());
            store.assign(plan);
            assertTrue(store.active.size() == 1 && store.active.get(0).take.get(0).count == 0);
            barrel.stored.stackSize = 0;
            assertTrue(index.scan(store, type) && box.contents.isEmpty());
            barrelFocus.collect(entries, pos -> null);
            assertTrue(barrelFocus.boxes.isEmpty());
            store.refreshSearch();
            assertTrue(store.active.isEmpty());
            System.out.println("QOL_JABBA_DISPLAY_COUNT_LINKED_AND_EMPTY_PASSED");
        } finally {
            Client.store.clear();
            mc.thePlayer.openContainer = original;
            mc.currentScreen = screen;
            ENABLED.on = enabled;
            VISIBLE.on = visible;
            SLOT_FRAMES.on = frames;
            TRACK.on = track;
            SEARCH.on = search;
        }
    }
}
