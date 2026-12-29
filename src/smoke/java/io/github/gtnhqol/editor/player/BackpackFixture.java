package io.github.gtnhqol.editor.player;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.*;

public final class BackpackFixture {
    private static NBTTagList slots(String key, int index, int amount) {
        NBTTagList items = new NBTTagList();
        NBTTagCompound slot =
                new ItemStack(Items.iron_ingot, amount).writeToNBT(new NBTTagCompound());
        slot.setByte(key, (byte) index);
        items.appendTag(slot);
        return items;
    }

    public static List<ItemStack> contents() {
        List<ItemStack> found = new ArrayList<>();
        ItemStack worn = new ItemStack(Items.leather);
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("inventory", slots("Slot", 53, 2));
        worn.setTagInfo("wearableData", data);
        ItemStack original = worn.copy();
        BackpackContents.adventure(found, worn);
        if (found.size() != 1 || !ItemStack.areItemStacksEqual(original, worn))
            throw new AssertionError();
        NBTTagCompound root = new NBTTagCompound(), inventories = new NBTTagCompound();
        inventories.setTag("backpack", slots("slot", 4, 3));
        inventories.setTag("pickup", slots("slot", 0, 60));
        root.setTag("backpackInventories", inventories);
        root.setInteger("size", 27);
        Set<UUID> seen = new HashSet<>();
        String id = UUID.randomUUID().toString();
        BackpackContents.linked(found, id, seen, s -> root);
        for (String invalid : Arrays.asList(id, "invalid", ""))
            BackpackContents.linked(
                    found,
                    invalid,
                    seen,
                    s -> {
                        throw new AssertionError();
                    });
        if (found.size() != 2 || found.get(1).stackSize != 3) throw new AssertionError();
        NBTTagCompound forestry = new NBTTagCompound(), slotKeys = new NBTTagCompound();
        forestry.setTag("Items", slots("Slot", 4, 1));
        BackpackContents.forestry(found, forestry, 15);
        slotKeys.setTag("10", new ItemStack(Items.iron_ingot, 4).writeToNBT(new NBTTagCompound()));
        forestry.setTag("Slots", slotKeys);
        BackpackContents.forestry(found, forestry, 45);
        if (found.size() != 4 || found.get(3).stackSize != 4) throw new AssertionError();
        System.out.println("QOL_BACKPACK_FORMATS_DUPLICATE_ID_AND_FILTERS_PASSED");
        return found;
    }
}
