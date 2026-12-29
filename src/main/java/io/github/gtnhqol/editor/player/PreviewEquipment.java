package io.github.gtnhqol.editor.player;

import cpw.mods.fml.common.Loader;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;

import java.io.File;
import java.io.IOException;

/** Render snapshots are throttled, but a committed edit invalidates them immediately. */
final class PreviewEquipment {

    private final InventoryEditors.Session session;
    private int nextTick;
    private long revision = -1;
    private NBTTagCompound cached = new NBTTagCompound();

    PreviewEquipment(InventoryEditors.Session session) {
        this.session = session;
    }

    NBTTagCompound get() {
        int tick = MinecraftServer.getServer().getTickCounter();
        if (tick < nextTick && revision == session.revision) return cached;
        nextTick = tick + 5;
        revision = session.revision;
        try {
            NBTTagCompound saved;
            if (session.online != null) {
                saved = new NBTTagCompound();
                session.online.writeToNBT(saved);
            } else saved = AtomicPlayerData.read(PlayerProfiles.dataFile(session.profile.getId()));
            int selected = Math.max(0, Math.min(8, saved.getInteger("SelectedItemSlot")));
            ItemStack[] items =
                    InventoryNbtPatch.read(
                            saved.getTagList("Inventory", 10),
                            new int[] {selected, 100, 101, 102, 103, 36});
            NBTTagCompound result = new NBTTagCompound();
            for (int i = 0; i < items.length; i++) put(result, i, items[i]);
            result.setTag(
                    "Space",
                    saved.getCompoundTag("GCPlayerStats")
                            .getTagList("ExtendedInventoryGC", 10)
                            .copy());
            NBTTagCompound properties = new NBTTagCompound();
            if (saved.hasKey("wearable", 10))
                properties.setTag("wearable", saved.getCompoundTag("wearable").copy());
            NBTTagCompound tinkers = new NBTTagCompound();
            tinkers.setTag(
                    "Inventory",
                    saved.getCompoundTag("TConstruct").getTagList("Inventory", 10).copy());
            properties.setTag("TConstruct", tinkers);
            // A render copy needs tank/appearance data, never the backpack's item catalog.
            properties
                    .getCompoundTag("wearable")
                    .getCompoundTag("tag")
                    .getCompoundTag("wearableData")
                    .removeTag("inventory");
            result.setTag("Properties", properties);
            if (Loader.isModLoaded("Baubles")) {
                NBTTagCompound baubles = new NBTTagCompound();
                if (session.online != null)
                    ModAccess.call(
                            ModAccess.call(
                                    ModAccess.type("baubles.api.BaublesApi"),
                                    "getBaubles",
                                    session.online),
                            "saveNBT",
                            baubles);
                else {
                    File file =
                            new File(
                                    PlayerProfiles.dataFile(session.profile.getId())
                                            .getParentFile(),
                                    session.profile.getName() + ".baub");
                    if (file.isFile()) baubles = AtomicPlayerData.read(file);
                }
                result.setTag("Baubles", baubles);
            }
            if (Loader.isModLoaded("cosmeticarmorreworked")) {
                Object manager =
                        ModAccess.field(
                                ModAccess.type("lain.mods.cos.CosmeticArmorReworked"), "invMan");
                IInventory cosmetic =
                        (IInventory)
                                ModAccess.call(
                                        manager, "getCosArmorInventory", session.profile.getId());
                for (int i = 0; i < 4; i++) {
                    if ((Boolean) ModAccess.call(cosmetic, "isSkinArmor", i))
                        result.removeTag("" + (i + 1));
                    else if (cosmetic.getStackInSlot(i) != null)
                        put(result, i + 1, cosmetic.getStackInSlot(i));
                }
            }
            cached = result;
        } catch (IOException ignored) {
        }
        return cached;
    }

    private static void put(NBTTagCompound result, int index, ItemStack stack) {
        if (stack != null) result.setTag("" + index, stack.writeToNBT(new NBTTagCompound()));
    }
}
