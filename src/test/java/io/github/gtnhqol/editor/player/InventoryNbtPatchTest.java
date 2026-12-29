package io.github.gtnhqol.editor.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.jupiter.api.Test;

import java.io.File;

public class InventoryNbtPatchTest {
    @org.junit.jupiter.api.io.TempDir File temp;

    @Test
    public void armorPatchPreservesOffhandUnknownSlotsAndOpaqueBackpackNbt() {
        Item item = new Item();
        NBTTagList original = new NBTTagList();
        original.appendTag(stack(item, 36, "Offhand", 1));
        original.appendTag(stack(item, 100, "Boots", 2));
        original.appendTag(stack(item, 103, "Helmet", 3));
        original.appendTag(stack(item, 150, "LegacyUnknown", 4));
        int[] armor = {103, 102, 101, 100};
        ItemStack[] before = InventoryNbtPatch.read(original, armor);
        // The plain JUnit JVM has no Forge registry. Supply the loaded helmet explicitly;
        // native client checks exercise real registry-backed item decoding.
        before[0] = new ItemStack(item);
        ItemStack[] after = before.clone();
        after[0] = null;
        NBTTagList result = InventoryNbtPatch.apply(original, armor, before, after);
        assertEquals(4, original.tagCount());
        assertEquals(3, result.tagCount());
        assertEquals(original.getCompoundTagAt(0), result.getCompoundTagAt(0));
        assertEquals(original.getCompoundTagAt(1), result.getCompoundTagAt(1));
        assertEquals(original.getCompoundTagAt(3), result.getCompoundTagAt(2));
        assertTrue(result.getCompoundTagAt(0).getCompoundTag("tag").hasKey("NestedBackpack"));
    }

    @Test
    public void patchDoesNotDropUnregisteredItemsOrRewriteUnchangedRecords() {
        NBTTagList original = new NBTTagList();
        NBTTagCompound unknown = new NBTTagCompound();
        unknown.setByte("Slot", (byte) 1);
        unknown.setShort("id", (short) 31999);
        unknown.setString("OpaqueExtension", "keep-exactly");
        original.appendTag(unknown);
        ItemStack[] empty = new ItemStack[36];
        assertEquals(
                original,
                InventoryNbtPatch.apply(original, InventoryNbtPatch.range(0, 36), empty, empty));
    }

    @Test
    public void atomicReplacementKeepsReadableBackupAndEveryUnrelatedTag() throws Exception {
        File directory = temp;
        File file = new File(directory, "player.dat");
        NBTTagCompound original = new NBTTagCompound();
        original.setString("UnknownMod", "intact");
        original.setInteger("Dimension", -42);
        AtomicPlayerData.write(file, original);
        NBTTagCompound edited = (NBTTagCompound) original.copy();
        edited.setInteger("Experience", 123);
        AtomicPlayerData.write(file, edited);
        assertEquals(edited, AtomicPlayerData.read(file));
        assertEquals(original, AtomicPlayerData.read(new File(directory, "player.dat.gqol.bak")));
        assertFalse(new File(directory, "player.dat.gqol.tmp").exists());
    }

    private static NBTTagCompound stack(Item item, int slot, String label, int count) {
        ItemStack stack = new ItemStack(item, count);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Label", label);
        NBTTagCompound contents = new NBTTagCompound();
        contents.setByteArray("CompressedCustomContents", new byte[] {12, 45, 76, -124});
        tag.setTag("NestedBackpack", contents);
        stack.setTagCompound(tag);
        NBTTagCompound record = stack.writeToNBT(new NBTTagCompound());
        record.setByte("Slot", (byte) slot);
        record.setString("RecordExtension", "keep");
        return record;
    }
}
