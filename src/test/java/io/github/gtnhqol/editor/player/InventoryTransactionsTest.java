package io.github.gtnhqol.editor.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;

public class InventoryTransactionsTest {
    @org.junit.jupiter.api.io.TempDir File temp;

    @Test
    public void writesBothSidesBeforePublishingNativeCacheCallbacks() throws Exception {
        File world = temp;
        File first = new File(world, "first.dat"), second = new File(world, "second.dat");
        NBTTagCompound given = value(0), received = value(32);
        AtomicPlayerData.Capture capture = AtomicPlayerData.beginCapture();
        try {
            AtomicPlayerData.write(first, given);
            AtomicPlayerData.write(second, received);
            assertFalse(first.exists());
            AtomicPlayerData.afterCommit(
                    () -> {
                        try {
                            assertEquals(given, AtomicPlayerData.read(first));
                            assertEquals(received, AtomicPlayerData.read(second));
                        } catch (IOException e) {
                            throw new AssertionError(e);
                        }
                    });
        } finally {
            AtomicPlayerData.endCapture();
        }
        InventoryTransactions.commitFiles(world, capture);
        assertEquals(given, AtomicPlayerData.read(first));
        assertEquals(received, AtomicPlayerData.read(second));
        assertEquals(0, new File(world, "gqol-inventory-journal").list().length);
    }

    @Test
    public void redoCompletesAPartialCommitAndIsIdempotent() throws Exception {
        File world = temp;
        File source = new File(world, "source.dat"),
                destination = new File(world, "destination.dat");
        AtomicPlayerData.write(
                source,
                value(0)); // Source committed, destination not yet written before the crash.
        AtomicPlayerData.write(destination, value(0));
        NBTTagList files = new NBTTagList();
        files.appendTag(entry("source.dat", value(0)));
        files.appendTag(entry("destination.dat", value(64)));
        NBTTagCompound intent = new NBTTagCompound();
        intent.setTag("Files", files);
        InventoryTransactions.replay(world, intent);
        InventoryTransactions.replay(world, intent);
        assertEquals(0, AtomicPlayerData.read(source).getInteger("Items"));
        assertEquals(64, AtomicPlayerData.read(destination).getInteger("Items"));
    }

    @Test
    public void journalCannotWriteOutsideTheWorld() throws Exception {
        File world = temp;
        NBTTagCompound intent = new NBTTagCompound();
        NBTTagList files = new NBTTagList();
        files.appendTag(entry("../outside.dat", value(64)));
        intent.setTag("Files", files);
        boolean refused = false;
        try {
            InventoryTransactions.replay(world, intent);
        } catch (IOException expected) {
            refused = true;
        }
        assertTrue(refused);
    }

    private static NBTTagCompound value(int count) {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("Items", count);
        return data;
    }

    private static NBTTagCompound entry(String path, NBTTagCompound data) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Path", path);
        tag.setTag("Data", data);
        return tag;
    }
}
