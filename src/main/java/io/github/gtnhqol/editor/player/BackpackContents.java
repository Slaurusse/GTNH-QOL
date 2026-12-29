package io.github.gtnhqol.editor.player;

import cpw.mods.fml.common.Loader;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.*;
import java.util.function.Function;

/** Shared with the inventory editor. A search only reads the top-level storage slots. */
public final class BackpackContents {
    private BackpackContents() {}

    static Object handler() {
        return ModAccess.field(ModAccess.type("de.eydamos.backpack.Backpack"), "saveFileHandler");
    }

    static ItemStack personal(Object handler, UUID player) {
        NBTTagCompound data =
                (NBTTagCompound) ModAccess.call(handler, "loadPlayer", player.toString());
        return ItemStack.loadItemStackFromNBT(data.getCompoundTag("personalBackpack"));
    }

    static NBTTagList backpackList(NBTTagCompound data) {
        return data.getCompoundTag("backpackInventories").getTagList("backpack", 10);
    }

    static Class<?> adventureType() {
        return ModAccess.type("com.darkona.adventurebackpack.playerProperties.BackpackProperty");
    }

    static NBTTagList adventureList(ItemStack pack) {
        return pack.hasTagCompound()
                ? pack.getTagCompound().getCompoundTag("wearableData").getTagList("inventory", 10)
                : new NBTTagList();
    }

    private static void collect(List<ItemStack> out, NBTTagList list, int size, String slot) {
        if (size <= 0 || size > 512 || list.tagCount() > 512) return;
        for (ItemStack stack : InventoryNbtPatch.read(list, InventoryNbtPatch.range(0, size), slot))
            if (stack != null && stack.stackSize > 0) out.add(stack);
    }

    static void forestry(List<ItemStack> out, NBTTagCompound tag, int size) {
        if (size <= 0 || size > 512) return;
        // Forestry 4.11 indexes Slots in base 36. Older items have an Items list.
        if (tag.hasKey("Slots", 10)) {
            NBTTagCompound slots = tag.getCompoundTag("Slots");
            for (int i = 0; i < size; i++) {
                String key = Integer.toString(i, 36);
                if (!slots.hasKey(key, 10)) continue;
                ItemStack stack = ItemStack.loadItemStackFromNBT(slots.getCompoundTag(key));
                if (stack != null && stack.stackSize > 0) out.add(stack);
            }
        } else collect(out, tag.getTagList("Items", 10), size, "Slot");
    }

    static void linked(
            List<ItemStack> out, String id, Set<UUID> seen, Function<String, NBTTagCompound> load) {
        if (id.length() != 36) return;
        UUID uid;
        try {
            uid = UUID.fromString(id);
        } catch (IllegalArgumentException invalid) {
            return;
        }
        if (!uid.toString().equalsIgnoreCase(id) || !seen.add(uid)) return;
        NBTTagCompound data = load.apply(uid.toString());
        if (data != null) collect(out, backpackList(data), data.getInteger("size"), "slot");
    }

    static void adventure(List<ItemStack> out, ItemStack pack) {
        collect(out, adventureList(pack), 54, "Slot");
    }

    public static List<ItemStack> read(EntityPlayerMP player) {
        List<ItemStack> out = new ArrayList<>();
        Set<ItemStack> packs = Collections.newSetFromMap(new IdentityHashMap<>());
        Collections.addAll(packs, player.inventory.mainInventory);
        if (Loader.isModLoaded("adventurebackpack")) {
            try {
                Object property = ModAccess.call(adventureType(), "get", player);
                if (property != null)
                    packs.add((ItemStack) ModAccess.call(property, "getWearable"));
            } catch (RuntimeException | LinkageError unavailable) {
                // Still inspect carried items when the worn slot is unavailable.
            }
        }
        Object save = null;
        if (Loader.isModLoaded("Backpack")) {
            try {
                save = handler();
                packs.add(personal(save, player.getUniqueID()));
            } catch (RuntimeException | LinkageError unavailable) {
                // A missing personal slot must not hide the rest of the inventory.
            }
        }
        final Object files = save;
        Set<UUID> seen = new HashSet<>();
        for (ItemStack pack : packs) {
            if (pack == null
                    || pack.getItem() == null
                    || pack.stackSize <= 0
                    || !pack.hasTagCompound()) continue;
            try {
                // Never follow arbitrary NBT lists, linked chests or a pack found inside another.
                for (Class<?> type = pack.getItem().getClass();
                        type != null;
                        type = type.getSuperclass()) {
                    String name = type.getName();
                    if ("com.darkona.adventurebackpack.item.ItemAdventureBackpack".equals(name)) {
                        adventure(out, pack);
                        break;
                    }
                    if ("de.eydamos.backpack.item.ItemBackpackBase".equals(name) && files != null) {
                        linked(
                                out,
                                pack.getTagCompound().getString("backpack-UID"),
                                seen,
                                id -> (NBTTagCompound) ModAccess.call(files, "loadBackpack", id));
                        break;
                    }
                    if ("forestry.storage.items.ItemBackpack".equals(name)) {
                        forestry(
                                out,
                                pack.getTagCompound(),
                                (Integer) ModAccess.call(pack.getItem(), "getBackpackSize"));
                        break;
                    }
                }
            } catch (RuntimeException | LinkageError unavailable) {
                // Ignore a single damaged pack or an incompatible optional integration.
            }
        }
        return out;
    }
}
