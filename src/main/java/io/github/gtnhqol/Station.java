package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import java.util.*;

/**
 * Live, server-synchronized sources of a Tinkers' Construct Crafting Station. Never scan the world
 * for other containers. No TConstruct class is linked at mod load.
 */
final class Station {
    final Container container;
    final List<ItemStack> grid = new ArrayList<>();
    final Map<IInventory, List<ItemStack>> sides = new IdentityHashMap<>();
    final List<BookmarkItem> chestStock = new ArrayList<>();
    private final Map<IInventory, Set<Integer>> slots = new IdentityHashMap<>();

    Station(Container c) {
        container = c;
    }

    static Station read(EntityPlayer player) {
        return read(player.openContainer, player);
    }

    static boolean supports(Container c) {
        return c != null
                && c.getClass()
                        .getName()
                        .equals("tconstruct.tools.inventory.CraftingStationContainer");
    }

    static Station read(Container c, EntityPlayer player) {
        if (!supports(c)) return null;
        Station s = new Station(c);
        for (Object entry : c.inventorySlots) s.accept((Slot) entry, player.inventory, player);
        return s;
    }

    void accept(Slot slot, IInventory playerInventory, EntityPlayer player) {
        IInventory inv = slot.inventory;
        if (inv == null
                || inv == playerInventory
                || slot instanceof SlotCrafting
                || inv instanceof InventoryCraftResult) return;
        // The station contains a result, a 3x3 matrix, player slots and its attached inventory.
        boolean matrix = inv instanceof InventoryCrafting;
        if (!matrix && !slot.getClass().getName().equals("tconstruct.tools.gui.ChestSlot")) return;
        if (!slots.computeIfAbsent(inv, k -> new HashSet<>()).add(slot.getSlotIndex())) return;
        List<ItemStack> source = matrix ? grid : sides.computeIfAbsent(inv, k -> new ArrayList<>());
        source.add(slot.getHasStack() && slot.canTakeStack(player) ? slot.getStack() : null);
    }

    ItemStack[] combine(ItemStack[] player) {
        List<ItemStack> items = new ArrayList<>(Arrays.asList(player));
        items.addAll(grid);
        for (List<ItemStack> list : sides.values()) items.addAll(list);
        return items.toArray(new ItemStack[0]);
    }

    boolean attached(Storage.Box b) {
        for (IInventory inv : sides.keySet()) if (contains(inv, b)) return true;
        return false;
    }

    static boolean contains(IInventory inv, Storage.Box b) {
        if (Client.mc.thePlayer != null && Client.mc.thePlayer.dimension != b.dim) return false;
        if (inv instanceof InventoryLargeChest
                && Client.mc.theWorld != null
                && Client.mc.theWorld.blockExists(b.x, b.y, b.z)) {
            TileEntity half = Client.mc.theWorld.getTileEntity(b.x, b.y, b.z);
            if (half instanceof IInventory
                    && ((InventoryLargeChest) inv).isPartOfLargeChest((IInventory) half))
                return true;
        }
        if (inv instanceof TileEntity) {
            TileEntity te = (TileEntity) inv;
            if (te.xCoord >= b.x
                    && te.xCoord <= b.x2
                    && te.yCoord == b.y
                    && te.zCoord >= b.z
                    && te.zCoord <= b.z2) return true;
        }
        return false;
    }

    long inChest(BookmarkItem ingredient) {
        long count = 0;
        for (BookmarkItem item : chestStock)
            if (item.containsItems(ingredient)) count += item.getStackSize();
        return count;
    }
}
