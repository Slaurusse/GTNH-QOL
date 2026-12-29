package io.github.gtnhqol.editor.player;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.HashMap;
import java.util.Map;

/**
 * Patch changed slots only; retain unknown slots, unregistered items and unrelated NBT verbatim.
 */
final class InventoryNbtPatch {

    private InventoryNbtPatch() {}

    static ItemStack[] read(NBTTagList list, int[] slots) {
        return read(list, slots, "Slot");
    }

    static ItemStack[] read(NBTTagList list, int[] slots, String slotKey) {
        ItemStack[] result = new ItemStack[slots.length];
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            if (!tag.hasKey(slotKey, 99)) continue;
            int index = tag.getByte(slotKey) & 255;
            for (int j = 0; j < slots.length; j++)
                if (slots[j] == index) result[j] = ItemStack.loadItemStackFromNBT(tag);
        }
        return result;
    }

    static NBTTagList apply(NBTTagList list, int[] slots, ItemStack[] before, ItemStack[] after) {
        return apply(list, slots, before, after, "Slot");
    }

    static NBTTagList apply(
            NBTTagList list, int[] slots, ItemStack[] before, ItemStack[] after, String slotKey) {
        Map<Integer, ItemStack> changed = new HashMap<>();
        for (int i = 0; i < slots.length; i++)
            if (!ItemStack.areItemStacksEqual(before[i], after[i])) changed.put(slots[i], after[i]);
        NBTTagList result = new NBTTagList();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            if (!tag.hasKey(slotKey, 99)) {
                result.appendTag(tag.copy());
                continue;
            }
            int slot = tag.getByte(slotKey) & 255;
            if (!changed.containsKey(slot)) result.appendTag(tag.copy());
        }
        for (Map.Entry<Integer, ItemStack> entry : changed.entrySet())
            if (entry.getValue() != null) {
                NBTTagCompound tag = entry.getValue().writeToNBT(new NBTTagCompound());
                tag.setByte(slotKey, entry.getKey().byteValue());
                result.appendTag(tag);
            }
        return result;
    }

    static int[] range(int start, int size) {
        int[] slots = new int[size];
        for (int i = 0; i < size; i++) slots[i] = start + i;
        return slots;
    }
}
