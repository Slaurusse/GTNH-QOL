package io.github.gtnhqol.editor.player;

import io.github.gtnhqol.editor.TeamEditor;
import io.github.gtnhqol.mixin.WorldInfoPlayerAccessor;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.storage.WorldInfo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/**
 * Durable redo journal for both participants and external mod files. Recovery completes before
 * player logins.
 */
public final class InventoryTransactions {

    private static final String CURSOR = "GQOLInventoryCursor";
    private static final String ESCROW = "GQOLInventoryEscrow";

    private InventoryTransactions() {}

    static void commit(InventoryEditors.Session session, ItemStack[] before, ItemStack[] after)
            throws IOException {
        if (!InventoryEditors.INSTANCE.valid(session))
            throw new IOException("Team or inventory changed");
        session.section.prepare.run();
        AtomicPlayerData.Capture capture = AtomicPlayerData.beginCapture();
        try {
            if (session.online != null && session.online != session.viewer)
                savePlayer(session.online);
            if (!PlayerInventorySection.same(before, after))
                session.section.commit.save(before, after);
            savePlayer(session.viewer);
        } finally {
            AtomicPlayerData.endCapture();
        }
        commitFiles(PlayerProfiles.worldDirectory(), capture);
        session.revision++;
    }

    public static void savePlayer(EntityPlayerMP player) throws IOException {
        NBTTagCompound root = new NBTTagCompound();
        player.writeToNBT(root);
        if (AtomicPlayerData.isCapturing()) {
            writePlayerFiles(player, root);
            return;
        }
        AtomicPlayerData.Capture capture = AtomicPlayerData.beginCapture();
        try {
            writePlayerFiles(player, root);
        } finally {
            AtomicPlayerData.endCapture();
        }
        commitFiles(PlayerProfiles.worldDirectory(), capture);
    }

    private static boolean isOwner(EntityPlayerMP player) {
        MinecraftServer server = MinecraftServer.getServer();
        return server.isSinglePlayer()
                && player.getCommandSenderName().equalsIgnoreCase(server.getServerOwner());
    }

    private static WorldInfo worldInfo() {
        return MinecraftServer.getServer().worldServerForDimension(0).getWorldInfo();
    }

    private static void writePlayerFiles(EntityPlayerMP player, NBTTagCompound root)
            throws IOException {
        AtomicPlayerData.write(PlayerProfiles.dataFile(player.getUniqueID()), root);
        if (!isOwner(player)) return;
        // The singleplayer owner loads from level.dat, bypassing playerdata and its Forge load
        // event.
        File level = new File(PlayerProfiles.worldDirectory(), "level.dat");
        NBTTagCompound saved = level.isFile() ? AtomicPlayerData.read(level) : new NBTTagCompound();
        if (!saved.hasKey("Data", 10)) saved.setTag("Data", worldInfo().getNBTTagCompound());
        saved.getCompoundTag("Data").setTag("Player", root.copy());
        AtomicPlayerData.write(level, saved);
        AtomicPlayerData.afterCommit(
                () ->
                        ((WorldInfoPlayerAccessor) worldInfo())
                                .gqol$setPlayerTag((NBTTagCompound) root.copy()));
    }

    static void commitFiles(File world, AtomicPlayerData.Capture capture) throws IOException {
        File directory = new File(world, "gqol-inventory-journal");
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Cannot create inventory journal");
        File journal = new File(directory, UUID.randomUUID() + ".dat");
        Path root = world.getCanonicalFile().toPath();
        NBTTagList files = new NBTTagList();
        for (Map.Entry<File, NBTTagCompound> entry : capture.files.entrySet()) {
            Path destination = entry.getKey().getCanonicalFile().toPath();
            if (!destination.startsWith(root))
                throw new IOException("Inventory file outside world directory");
            NBTTagCompound item = new NBTTagCompound();
            item.setString("Path", root.relativize(destination).toString());
            item.setTag("Data", entry.getValue());
            files.appendTag(item);
        }
        NBTTagCompound intent = new NBTTagCompound();
        intent.setTag("Files", files);
        AtomicPlayerData.writeDirect(journal, intent);
        try {
            replay(world, intent);
            for (Runnable callback : capture.callbacks) callback.run();
            Files.delete(journal.toPath());
            Files.deleteIfExists(new File(journal.getPath() + ".gqol.bak").toPath());
        } catch (IOException | RuntimeException e) {
            // Once the intent is durable, neither participant may keep interacting with a partial
            // commit.
            throw new PendingTransactionException(e);
        }
    }

    static void replay(File world, NBTTagCompound intent) throws IOException {
        Path root = world.getCanonicalFile().toPath();
        NBTTagList files = intent.getTagList("Files", 10);
        for (int i = 0; i < files.tagCount(); i++) {
            NBTTagCompound entry = files.getCompoundTagAt(i);
            File file = new File(world, entry.getString("Path")).getCanonicalFile();
            if (!file.toPath().startsWith(root) || !entry.hasKey("Data", 10))
                throw new IOException("Invalid inventory journal entry");
            AtomicPlayerData.writeDirect(file, entry.getCompoundTag("Data"));
        }
    }

    public static void recover() {
        File world = PlayerProfiles.worldDirectory();
        File[] journals =
                new File(world, "gqol-inventory-journal")
                        .listFiles((dir, name) -> name.endsWith(".dat"));
        if (journals != null)
            for (File journal : journals)
                try {
                    replay(world, AtomicPlayerData.read(journal));
                    Files.delete(journal.toPath());
                    TeamEditor.LOG.warn(
                            "Recovered committed inventory transaction {}", journal.getName());
                } catch (IOException e) {
                    throw new IllegalStateException(
                            "Cannot recover inventory transaction " + journal, e);
                }
        if (MinecraftServer.getServer().isSinglePlayer())
            try {
                File level = new File(world, "level.dat");
                if (level.isFile()) {
                    NBTTagCompound data = AtomicPlayerData.read(level).getCompoundTag("Data");
                    if (data.hasKey("Player", 10))
                        ((WorldInfoPlayerAccessor) worldInfo())
                                .gqol$setPlayerTag(data.getCompoundTag("Player"));
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot recover singleplayer owner inventory", e);
            }
    }

    /** Included in every native autosave while an editor cursor holds a real stack. */
    public static void writeCursor(EntityPlayer player, NBTTagCompound root) {
        if (player.worldObj.isRemote) return;
        ItemStack cursor = player.inventory.getItemStack();
        if (PlayerInventoryUI.isEditor(player) && cursor != null)
            root.setTag(CURSOR, cursor.writeToNBT(new NBTTagCompound()));
        else root.removeTag(CURSOR);
    }

    static void restoreCursor(EntityPlayerMP player) throws IOException {
        File file = PlayerProfiles.dataFile(player.getUniqueID());
        if (isOwner(player)) file = new File(PlayerProfiles.worldDirectory(), "level.dat");
        if (!file.isFile()) return;
        NBTTagCompound root = AtomicPlayerData.read(file);
        if (isOwner(player)) root = root.getCompoundTag("Data").getCompoundTag("Player");
        if (!root.hasKey(CURSOR, 10)) return;
        ItemStack cursor = ItemStack.loadItemStackFromNBT(root.getCompoundTag(CURSOR));
        if (cursor == null) throw new IOException("Unregistered item in recovered editor cursor");
        insertMainInventory(player, cursor);
        if (cursor.stackSize > 0) {
            // A full inventory keeps the remainder in persistent escrow until there is space.
            NBTTagList escrow = player.getEntityData().getTagList(ESCROW, 10);
            escrow.appendTag(cursor.writeToNBT(new NBTTagCompound()));
            player.getEntityData().setTag(ESCROW, escrow);
        }
        root.removeTag(CURSOR);
        root.setTag("Inventory", player.inventory.writeToNBT(new NBTTagList()));
        root.setTag("ForgeData", player.getEntityData().copy());
        AtomicPlayerData.Capture capture = AtomicPlayerData.beginCapture();
        try {
            writePlayerFiles(player, root);
        } finally {
            AtomicPlayerData.endCapture();
        }
        commitFiles(PlayerProfiles.worldDirectory(), capture);
    }

    static void deliverEscrow(EntityPlayerMP player) {
        NBTTagCompound data = player.getEntityData();
        if (!data.hasKey(ESCROW, 9)) return;
        NBTTagList pending = data.getTagList(ESCROW, 10), remaining = new NBTTagList();
        for (int i = 0; i < pending.tagCount(); i++) {
            NBTTagCompound record = pending.getCompoundTagAt(i);
            ItemStack stack = ItemStack.loadItemStackFromNBT(record);
            if (stack == null) remaining.appendTag(record.copy());
            else {
                insertMainInventory(player, stack);
                if (stack.stackSize > 0)
                    remaining.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
        }
        if (remaining.tagCount() == 0) data.removeTag(ESCROW);
        else data.setTag(ESCROW, remaining);
    }

    public static void returnCursor(EntityPlayerMP player) {
        ItemStack cursor = player.inventory.getItemStack();
        if (cursor == null) return;
        insertMainInventory(player, cursor);
        if (cursor.stackSize > 0) {
            NBTTagList escrow = player.getEntityData().getTagList(ESCROW, 10);
            escrow.appendTag(cursor.writeToNBT(new NBTTagCompound()));
            player.getEntityData().setTag(ESCROW, escrow);
        }
        player.inventory.setItemStack(null);
    }

    /**
     * Vanilla insertion may discard the remainder in creative mode. Escrow must retain every real
     * item.
     */
    public static int insertMainInventory(EntityPlayer player, ItemStack source) {
        int original = source.stackSize;
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < 36 && source.stackSize > 0; i++) {
                ItemStack current = player.inventory.getStackInSlot(i);
                if (pass == 0 && current == null || pass == 1 && current != null) continue;
                if (current != null
                        && (!current.isItemEqual(source)
                                || !ItemStack.areItemStackTagsEqual(current, source))) continue;
                int room =
                        Math.min(
                                        player.inventory.getInventoryStackLimit(),
                                        source.getMaxStackSize())
                                - (current == null ? 0 : current.stackSize);
                int amount = Math.min(source.stackSize, Math.max(0, room));
                if (amount == 0) continue;
                ItemStack output = source.copy();
                output.stackSize = (current == null ? 0 : current.stackSize) + amount;
                source.stackSize -= amount;
                player.inventory.setInventorySlotContents(i, output);
            }
        if (source.stackSize != original) player.inventory.markDirty();
        return original - source.stackSize;
    }

    static final class PendingTransactionException extends IOException {

        PendingTransactionException(Throwable cause) {
            super("Pending durable inventory transaction", cause);
        }
    }
}
