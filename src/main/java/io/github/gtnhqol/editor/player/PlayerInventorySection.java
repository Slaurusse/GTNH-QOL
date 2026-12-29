package io.github.gtnhqol.editor.player;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/** One native inventory, its validation rules and its narrowly scoped persistence operation. */
final class PlayerInventorySection {

    interface Commit {

        void save(ItemStack[] before, ItemStack[] after) throws IOException;
    }

    interface Slots {

        Slot create(int index);
    }

    interface Prepare {

        void run() throws IOException;
    }

    final String id;
    final IInventory inventory;
    final Commit commit;
    Slots slots;
    BooleanSupplier valid = () -> true;
    boolean refreshOnClick;
    Prepare prepare = () -> {};
    final java.util.Set<Integer> blocked = new java.util.HashSet<>();

    PlayerInventorySection(String id, IInventory inventory, Commit commit) {
        this.id = id;
        this.inventory = inventory;
        this.commit = commit;
        slots = index -> new Slot(inventory, index, 0, 0);
    }

    ItemStack[] snapshot() {
        ItemStack[] stacks = new ItemStack[inventory.getSizeInventory()];
        for (int i = 0; i < stacks.length; i++) stacks[i] = copy(inventory.getStackInSlot(i));
        return stacks;
    }

    void restore(ItemStack[] stacks) {
        for (int i = 0; i < stacks.length; i++)
            inventory.setInventorySlotContents(i, copy(stacks[i]));
    }

    static ItemStack copy(ItemStack stack) {
        return stack == null ? null : stack.copy();
    }

    static boolean same(ItemStack[] first, ItemStack[] second) {
        if (first.length != second.length) return false;
        for (int i = 0; i < first.length; i++)
            if (!ItemStack.areItemStacksEqual(first[i], second[i])) return false;
        return true;
    }

    Slot slot(int index, EntityPlayer owner) {
        return blocked.contains(index) ? null : slots.create(index);
    }
}
