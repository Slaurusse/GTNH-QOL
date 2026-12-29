package io.github.gtnhqol.editor.player;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.Loader;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * RC-2 integrations. Offline edits patch inventory paths and never call EntityPlayer.readFromNBT.
 */
final class PlayerInventories {

    private PlayerInventories() {}

    static List<String> tabs() {
        List<String> result = new ArrayList<>();
        result.add("main");
        result.add("armor");
        if (Loader.isModLoaded("backhand")) result.add("offhand");
        result.add("ender");
        if (Loader.isModLoaded("Baubles")) result.add("baubles");
        if (Loader.isModLoaded("GalacticraftCore")) result.add("space");
        if (Loader.isModLoaded("TConstruct")) result.add("tinkers");
        if (Loader.isModLoaded("adventurebackpack")) {
            result.add("adventure_worn");
            result.add("adventure");
        }
        if (Loader.isModLoaded("Backpack")) {
            result.add("backpack_worn");
            result.add("backpack");
        }
        if (Loader.isModLoaded("cosmeticarmorreworked")) result.add("cosmetic");
        return result;
    }

    static PlayerInventorySection load(GameProfile profile, EntityPlayerMP viewer, String tab)
            throws IOException {
        EntityPlayerMP online = PlayerProfiles.online(profile.getId());
        File playerFile = PlayerProfiles.dataFile(profile.getId());
        if (tab.equals("main")
                || tab.equals("armor")
                || tab.equals("offhand")
                || tab.equals("ender")) {
            int[] slots =
                    tab.equals("armor")
                            ? new int[] {103, 102, 101, 100}
                            : tab.equals("offhand")
                                    ? new int[] {36}
                                    : InventoryNbtPatch.range(0, tab.equals("ender") ? 27 : 36);
            String key = tab.equals("ender") ? "EnderItems" : "Inventory";
            PlayerInventorySection section;
            if (online == null) section = fileList(tab, playerFile, new String[] {key}, slots);
            else {
                IInventory inventory =
                        tab.equals("ender") ? online.getInventoryEnderChest() : online.inventory;
                int[] mapped = slots.clone();
                if (tab.equals("armor"))
                    for (int i = 0; i < 4; i++)
                        mapped[i] = online.inventory.mainInventory.length + 3 - i;
                section =
                        new PlayerInventorySection(
                                tab, new MappedInventory(inventory, mapped), (a, b) -> {});
                section.valid =
                        () ->
                                tab.equals("ender")
                                        ? online.getInventoryEnderChest() == inventory
                                        : online.inventory == inventory;
            }
            if (tab.equals("armor"))
                section.slots =
                        index ->
                                new Slot(section.inventory, index, 0, 0) {

                                    @Override
                                    public boolean isItemValid(ItemStack stack) {
                                        return stack != null
                                                && stack.getItem()
                                                        .isValidArmor(
                                                                stack,
                                                                index,
                                                                online == null ? viewer : online);
                                    }

                                    @Override
                                    public int getSlotStackLimit() {
                                        return 1;
                                    }
                                };
            return section;
        }
        if (tab.equals("baubles")) {
            PlayerInventorySection section;
            Object api = ModAccess.type("baubles.api.BaublesApi");
            if (online != null) {
                IInventory inv = (IInventory) ModAccess.call(api, "getBaubles", online);
                section =
                        new PlayerInventorySection(
                                tab,
                                inv,
                                (a, b) -> {
                                    File file =
                                            new File(
                                                    playerFile.getParentFile(),
                                                    profile.getName() + ".baub");
                                    NBTTagCompound data =
                                            file.isFile()
                                                    ? AtomicPlayerData.read(file)
                                                    : new NBTTagCompound();
                                    ModAccess.call(inv, "saveNBT", data);
                                    AtomicPlayerData.write(file, data);
                                });
                section.valid = () -> ModAccess.call(api, "getBaubles", online) == inv;
            } else {
                int size =
                        (Integer)
                                ModAccess.call(
                                        ModAccess.type("baubles.api.expanded.BaubleExpandedSlots"),
                                        "slotsCurrentlyUsed");
                File file = new File(playerFile.getParentFile(), profile.getName() + ".baub");
                section =
                        fileList(
                                tab,
                                file,
                                new String[] {"Baubles.Inventory"},
                                InventoryNbtPatch.range(0, size));
            }
            section.slots =
                    index ->
                            new Slot(section.inventory, index, 0, 0) {

                                @Override
                                public boolean isItemValid(ItemStack stack) {
                                    return baubleFits(stack, index, online);
                                }

                                @Override
                                public boolean canTakeStack(EntityPlayer player) {
                                    ItemStack stack = getStack();
                                    return online == null
                                            || stack == null
                                            || (Boolean)
                                                    ModAccess.call(
                                                            stack.getItem(),
                                                            "canUnequip",
                                                            stack,
                                                            online);
                                }

                                @Override
                                public int getSlotStackLimit() {
                                    String type =
                                            (String)
                                                    ModAccess.call(
                                                            ModAccess.type(
                                                                    "baubles.api.expanded.BaubleExpandedSlots"),
                                                            "getSlotType",
                                                            index);
                                    return (Integer)
                                            ModAccess.call(
                                                    ModAccess.type("baubles.common.BaublesConfig"),
                                                    "getStackLimitForSlotType",
                                                    type);
                                }

                                @Override
                                public void onSlotChanged() {
                                    super.onSlotChanged();
                                    ItemStack stack = getStack();
                                    if (online != null
                                            && stack != null
                                            && ModAccess.type(
                                                            "baubles.api.expanded.IBaubleExpanded")
                                                    .isInstance(stack.getItem()))
                                        ModAccess.call(
                                                stack.getItem(),
                                                "onSlotContentsChanged",
                                                stack,
                                                online);
                                }
                            };
            return section;
        }
        if (tab.equals("space") || tab.equals("tinkers")) {
            String adapterName =
                    "serverutils.invsee.inventories."
                            + (tab.equals("space") ? "GalacticraftInventory" : "TiCInventory");
            Object adapter = ModAccess.create(adapterName);
            Object universe =
                    ModAccess.call(ModAccess.type("serverutils.lib.data.Universe"), "get");
            Object player = ModAccess.call(universe, "getPlayer", profile.getId());
            // Imported/older playerdata can exist before ServerUtilities has registered that
            // account.
            // Its native readers only need a detached ForgePlayer for the UUID's existing NBT file.
            if (online == null && player == null)
                player = ModAccess.create("serverutils.lib.data.ForgePlayer", universe, profile);
            if (online == null) ModAccess.call(player, "clearCache");
            IInventory inventory =
                    (IInventory)
                            ModAccess.call(
                                    adapter,
                                    online == null ? "loadOfflineInventory" : "loadOnlineInventory",
                                    online == null ? player : online);
            PlayerInventorySection section =
                    new PlayerInventorySection(
                            tab,
                            inventory,
                            (before, after) -> {
                                if (online != null) return;
                                NBTTagCompound root = AtomicPlayerData.read(playerFile);
                                if (tab.equals("space")) {
                                    NBTTagCompound gc = root.getCompoundTag("GCPlayerStats");
                                    gc.setTag(
                                            "ExtendedInventoryGC",
                                            InventoryNbtPatch.apply(
                                                    gc.getTagList("ExtendedInventoryGC", 10),
                                                    InventoryNbtPatch.range(0, after.length),
                                                    before,
                                                    after));
                                    root.setTag("GCPlayerStats", gc);
                                } else {
                                    NBTTagCompound old = root.getCompoundTag("TConstruct");
                                    IInventory knapsack =
                                            (IInventory)
                                                    ModAccess.call(
                                                            inventory,
                                                            "getInventory",
                                                            ModAccess.type(
                                                                    "tconstruct.armor.player.KnapsackInventory"));
                                    int split = knapsack.getSizeInventory();
                                    old.setTag(
                                            "Knapsack",
                                            InventoryNbtPatch.apply(
                                                    old.getTagList("Knapsack", 10),
                                                    InventoryNbtPatch.range(0, split),
                                                    Arrays.copyOfRange(before, 0, split),
                                                    Arrays.copyOfRange(after, 0, split)));
                                    old.setTag(
                                            "Inventory",
                                            InventoryNbtPatch.apply(
                                                    old.getTagList("Inventory", 10),
                                                    InventoryNbtPatch.range(
                                                            0, after.length - split),
                                                    Arrays.copyOfRange(
                                                            before, split, before.length),
                                                    Arrays.copyOfRange(
                                                            after, split, after.length)));
                                    root.setTag("TConstruct", old);
                                }
                                AtomicPlayerData.write(playerFile, root);
                            });
            section.slots =
                    index ->
                            (Slot)
                                    ModAccess.call(
                                            adapter,
                                            "getSlot",
                                            online == null ? viewer : online,
                                            inventory,
                                            index,
                                            0,
                                            0);
            if (online == null) {
                NBTTagCompound saved = AtomicPlayerData.read(playerFile);
                if (tab.equals("space"))
                    blockUnknown(
                            section,
                            saved.getCompoundTag("GCPlayerStats")
                                    .getTagList("ExtendedInventoryGC", 10),
                            0,
                            "Slot");
                else {
                    blockUnknown(
                            section,
                            saved.getCompoundTag("TConstruct").getTagList("Knapsack", 10),
                            0,
                            "Slot");
                    blockUnknown(
                            section,
                            saved.getCompoundTag("TConstruct").getTagList("Inventory", 10),
                            27,
                            "Slot");
                }
            }
            return section;
        }
        if (tab.startsWith("adventure")) return adventure(profile, online, tab);
        if (tab.startsWith("backpack")) return backpack(profile, tab);
        if (tab.equals("cosmetic")) {
            Object manager =
                    ModAccess.field(
                            ModAccess.type("lain.mods.cos.CosmeticArmorReworked"), "invMan");
            IInventory inv =
                    (IInventory) ModAccess.call(manager, "getCosArmorInventory", profile.getId());
            PlayerInventorySection section =
                    new PlayerInventorySection(
                            tab,
                            inv,
                            (a, b) -> {
                                NBTTagCompound root = new NBTTagCompound();
                                ModAccess.call(inv, "writeToNBT", root);
                                AtomicPlayerData.write(
                                        new File(
                                                playerFile.getParentFile(),
                                                profile.getId() + ".cosarmor"),
                                        root);
                                inv.markDirty();
                            });
            section.slots =
                    index ->
                            new Slot(inv, index, 0, 0) {

                                @Override
                                public boolean isItemValid(ItemStack stack) {
                                    return stack != null
                                            && stack.getItem()
                                                    .isValidArmor(
                                                            stack,
                                                            3 - index,
                                                            online == null ? viewer : online);
                                }

                                @Override
                                public int getSlotStackLimit() {
                                    return 1;
                                }
                            };
            return section;
        }
        throw new IOException("Unknown inventory section: " + tab);
    }

    private static boolean baubleFits(ItemStack stack, int index, EntityPlayerMP owner) {
        if (stack == null || !ModAccess.type("baubles.api.IBauble").isInstance(stack.getItem()))
            return false;
        if (owner != null && !(Boolean) ModAccess.call(stack.getItem(), "canEquip", stack, owner))
            return false;
        Class<?> expanded = ModAccess.type("baubles.api.expanded.BaubleExpandedSlots");
        String slot = (String) ModAccess.call(expanded, "getSlotType", index);
        String[] types;
        if (ModAccess.type("baubles.api.expanded.IBaubleExpanded").isInstance(stack.getItem()))
            types = (String[]) ModAccess.call(stack.getItem(), "getBaubleTypes", stack);
        else
            types =
                    new String[] {
                        (String)
                                ModAccess.call(
                                        expanded,
                                        "getTypeFromBaubleType",
                                        ModAccess.call(stack.getItem(), "getBaubleType", stack))
                    };
        for (String type : types)
            if ((Boolean)
                    ModAccess.call(
                            ModAccess.type("baubles.common.BaublesConfig"),
                            "canTypeFitSlot",
                            type,
                            slot)) return true;
        return false;
    }

    private static PlayerInventorySection adventure(
            GameProfile profile, EntityPlayerMP online, String tab) throws IOException {
        Class<?> propertyType =
                ModAccess.type("com.darkona.adventurebackpack.playerProperties.BackpackProperty");
        Object property = online == null ? null : ModAccess.call(propertyType, "get", online);
        Supplier<ItemStack> parent =
                () -> {
                    if (property != null)
                        return (ItemStack) ModAccess.call(property, "getWearable");
                    try {
                        return ItemStack.loadItemStackFromNBT(
                                AtomicPlayerData.read(PlayerProfiles.dataFile(profile.getId()))
                                        .getCompoundTag("wearable"));
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                };
        ItemStack worn = parent.get();
        if (tab.equals("adventure_worn")) {
            InventoryBasic inventory = new InventoryBasic(tab, true, 1);
            inventory.setInventorySlotContents(0, PlayerInventorySection.copy(worn));
            PlayerInventorySection section =
                    new PlayerInventorySection(
                            tab,
                            inventory,
                            (before, after) -> {
                                NBTTagCompound root =
                                        AtomicPlayerData.read(
                                                PlayerProfiles.dataFile(profile.getId()));
                                if (after[0] == null) root.removeTag("wearable");
                                else
                                    root.setTag(
                                            "wearable", after[0].writeToNBT(new NBTTagCompound()));
                                AtomicPlayerData.write(
                                        PlayerProfiles.dataFile(profile.getId()), root);
                                if (online != null) {
                                    AtomicPlayerData.afterCommit(
                                            () -> {
                                                if (worn != null)
                                                    ModAccess.call(
                                                            property,
                                                            "executeWearableUnequipProtocol");
                                                ModAccess.call(
                                                        property,
                                                        "setWearable",
                                                        PlayerInventorySection.copy(after[0]));
                                                if (after[0] != null)
                                                    ModAccess.call(
                                                            property,
                                                            "executeWearableEquipProtocol");
                                                ModAccess.call(propertyType, "sync", online);
                                            });
                                }
                            });
            section.refreshOnClick = true;
            section.slots =
                    index ->
                            new Slot(inventory, index, 0, 0) {

                                @Override
                                public boolean isItemValid(ItemStack stack) {
                                    return stack != null
                                            && ModAccess.type(
                                                            "com.darkona.adventurebackpack.item.IBackWearableItem")
                                                    .isInstance(stack.getItem());
                                }

                                @Override
                                public int getSlotStackLimit() {
                                    return 1;
                                }
                            };
            return section;
        }
        if (worn == null
                || !ModAccess.type("com.darkona.adventurebackpack.item.ItemAdventureBackpack")
                        .isInstance(worn.getItem()))
            return new PlayerInventorySection(tab, new InventoryBasic(tab, true, 0), (a, b) -> {});
        InventoryBasic inventory =
                listInventory(
                        worn.getTagCompound()
                                .getCompoundTag("wearableData")
                                .getTagList("inventory", 10),
                        InventoryNbtPatch.range(0, 54));
        PlayerInventorySection section =
                new PlayerInventorySection(
                        tab,
                        inventory,
                        (before, after) -> {
                            ItemStack current = parent.get();
                            if (!ItemStack.areItemStacksEqual(worn, current))
                                throw new IOException("Worn backpack changed");
                            ItemStack updated = current.copy();
                            NBTTagCompound compound =
                                    updated.getTagCompound().getCompoundTag("wearableData");
                            compound.setTag(
                                    "inventory",
                                    InventoryNbtPatch.apply(
                                            compound.getTagList("inventory", 10),
                                            InventoryNbtPatch.range(0, 54),
                                            before,
                                            after));
                            NBTTagCompound root =
                                    AtomicPlayerData.read(PlayerProfiles.dataFile(profile.getId()));
                            root.setTag("wearable", updated.writeToNBT(new NBTTagCompound()));
                            AtomicPlayerData.write(PlayerProfiles.dataFile(profile.getId()), root);
                            if (online != null)
                                AtomicPlayerData.afterCommit(
                                        () -> {
                                            current.setTagCompound(
                                                    (NBTTagCompound)
                                                            updated.getTagCompound().copy());
                                            ModAccess.call(propertyType, "sync", online);
                                        });
                        });
        section.refreshOnClick = true;
        section.slots =
                index ->
                        new Slot(inventory, index, 0, 0) {

                            @Override
                            public boolean isItemValid(ItemStack stack) {
                                if (index >= 50)
                                    return false; // Tank transfer slots stay under the backpack's
                                // fluid logic.
                                return (Boolean)
                                        ModAccess.call(
                                                ModAccess.type(
                                                        "com.darkona.adventurebackpack.inventory."
                                                                + (index >= 48
                                                                        ? "SlotTool"
                                                                        : "SlotBackpack")),
                                                index >= 48 ? "isValidTool" : "isValidItem",
                                                stack);
                            }

                            @Override
                            public int getSlotStackLimit() {
                                return index >= 48 ? 1 : 64;
                            }

                            @Override
                            public boolean canTakeStack(EntityPlayer player) {
                                return index < 50;
                            }
                        };
        return section;
    }

    private static PlayerInventorySection backpack(GameProfile profile, String tab) {
        UUID id = profile.getId();
        Object handler =
                ModAccess.field(ModAccess.type("de.eydamos.backpack.Backpack"), "saveFileHandler");
        NBTTagCompound playerData =
                (NBTTagCompound) ModAccess.call(handler, "loadPlayer", id.toString());
        ItemStack worn =
                ItemStack.loadItemStackFromNBT(playerData.getCompoundTag("personalBackpack"));
        if (tab.equals("backpack_worn")) {
            InventoryBasic inv = new InventoryBasic(tab, true, 1);
            inv.setInventorySlotContents(0, PlayerInventorySection.copy(worn));
            PlayerInventorySection section =
                    new PlayerInventorySection(
                            tab,
                            inv,
                            (before, after) -> {
                                NBTTagCompound latest =
                                        (NBTTagCompound)
                                                ModAccess.call(
                                                        handler, "loadPlayer", id.toString());
                                if (after[0] == null) latest.removeTag("personalBackpack");
                                else
                                    latest.setTag(
                                            "personalBackpack",
                                            after[0].writeToNBT(new NBTTagCompound()));
                                latest.removeTag("personalBackpackOpen");
                                saveBackpack(handler, true, id.toString(), latest);
                            });
            section.prepare = () -> flushBackpacks(handler);
            section.refreshOnClick = true;
            section.slots =
                    index ->
                            new Slot(inv, index, 0, 0) {

                                @Override
                                public boolean isItemValid(ItemStack stack) {
                                    // Keep existing UUIDs; an uninitialized pack can first be
                                    // opened normally.
                                    return stack != null
                                            && ModAccess.type(
                                                            "de.eydamos.backpack.item.ItemBackpackBase")
                                                    .isInstance(stack.getItem())
                                            && stack.hasTagCompound()
                                            && stack.getTagCompound().hasKey("backpack-UID");
                                }

                                @Override
                                public int getSlotStackLimit() {
                                    return 1;
                                }
                            };
            return section;
        }
        if (worn == null || !worn.hasTagCompound() || !worn.getTagCompound().hasKey("backpack-UID"))
            return new PlayerInventorySection(tab, new InventoryBasic(tab, true, 0), (a, b) -> {});
        String uid = worn.getTagCompound().getString("backpack-UID");
        NBTTagCompound backpack = (NBTTagCompound) ModAccess.call(handler, "loadBackpack", uid);
        int size = backpack.getInteger("size");
        if (size < 0 || size > 512) throw new IllegalStateException("Invalid Backpack size");
        int[] slots = InventoryNbtPatch.range(0, size);
        InventoryBasic inv = new InventoryBasic(tab, true, size);
        ItemStack[] contents =
                InventoryNbtPatch.read(
                        backpack.getCompoundTag("backpackInventories").getTagList("backpack", 10),
                        slots,
                        "slot");
        for (int i = 0; i < size; i++) inv.setInventorySlotContents(i, contents[i]);
        PlayerInventorySection section =
                new PlayerInventorySection(
                        tab,
                        inv,
                        (before, after) -> {
                            NBTTagCompound latest =
                                    (NBTTagCompound) ModAccess.call(handler, "loadBackpack", uid);
                            NBTTagCompound inventories =
                                    latest.getCompoundTag("backpackInventories");
                            inventories.setTag(
                                    "backpack",
                                    InventoryNbtPatch.apply(
                                            inventories.getTagList("backpack", 10),
                                            slots,
                                            before,
                                            after,
                                            "slot"));
                            latest.setTag("backpackInventories", inventories);
                            saveBackpack(handler, false, uid, latest);
                        });
        section.prepare = () -> flushBackpacks(handler);
        section.refreshOnClick = true;
        section.slots =
                index ->
                        (Slot)
                                ModAccess.create(
                                        "de.eydamos.backpack.inventory.slot.SlotBackpack",
                                        inv,
                                        index,
                                        0,
                                        0);
        blockUnknown(
                section,
                backpack.getCompoundTag("backpackInventories").getTagList("backpack", 10),
                0,
                "slot");
        return section;
    }

    private static void blockUnknown(
            PlayerInventorySection section, NBTTagList list, int offset, String slotKey) {
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound record = list.getCompoundTagAt(i);
            int index = (record.getByte(slotKey) & 255) + offset;
            if (record.hasKey(slotKey)
                    && record.hasKey("id")
                    && ItemStack.loadItemStackFromNBT(record) == null
                    && index < section.inventory.getSizeInventory()) section.blocked.add(index);
        }
    }

    private static void flushBackpacks(Object handler) throws IOException {
        ModAccess.call(handler, "queueDirtyFiles");
        try {
            net.minecraft.world.storage.ThreadedFileIOBase.threadedIOInstance.waitForFinish();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Backpack save interrupted", e);
        }
    }

    private static void saveBackpack(Object handler, boolean player, String id, NBTTagCompound data)
            throws IOException {
        UUID.fromString(id);
        File directory =
                new File(
                        PlayerProfiles.worldDirectory(),
                        player ? "backpacks/player" : "backpacks/backpacks");
        AtomicPlayerData.write(new File(directory, id + ".dat"), data);
        AtomicPlayerData.afterCommit(
                () -> {
                    ModAccess.call(handler, player ? "savePlayer" : "saveBackpack", data, id);
                    ModAccess.call(handler, "queueDirtyFiles");
                });
    }

    private static PlayerInventorySection fileList(String id, File file, String[] path, int[] slots)
            throws IOException {
        NBTTagCompound root = readFile(file);
        NBTTagList original = compound(root, path).getTagList(path[path.length - 1], 10);
        InventoryBasic inventory = listInventory(original, slots);
        PlayerInventorySection section =
                new PlayerInventorySection(
                        id,
                        inventory,
                        (before, after) -> {
                            NBTTagCompound latest = readFile(file);
                            NBTTagCompound node = compound(latest, path);
                            NBTTagList present = node.getTagList(path[path.length - 1], 10);
                            if (!PlayerInventorySection.same(
                                    before, InventoryNbtPatch.read(present, slots)))
                                throw new IOException("Inventory changed on disk");
                            node.setTag(
                                    path[path.length - 1],
                                    InventoryNbtPatch.apply(present, slots, before, after));
                            AtomicPlayerData.write(file, latest);
                        });
        for (int i = 0; i < original.tagCount(); i++) {
            NBTTagCompound record = original.getCompoundTagAt(i);
            if (record.hasKey("id") && ItemStack.loadItemStackFromNBT(record) == null)
                for (int j = 0; j < slots.length; j++)
                    if (slots[j] == (record.getByte("Slot") & 255)) section.blocked.add(j);
        }
        return section;
    }

    private static NBTTagCompound readFile(File file) throws IOException {
        if (!file.exists() && file.getName().endsWith(".baub")) {
            File backup = new File(file.getPath() + "back");
            return backup.exists() ? AtomicPlayerData.read(backup) : new NBTTagCompound();
        }
        return AtomicPlayerData.read(file);
    }

    private static NBTTagCompound compound(NBTTagCompound root, String[] path) {
        for (int i = 0; i < path.length - 1; i++) {
            NBTTagCompound child = root.getCompoundTag(path[i]);
            root.setTag(path[i], child);
            root = child;
        }
        return root;
    }

    private static InventoryBasic listInventory(NBTTagList list, int[] slots) {
        InventoryBasic inventory = new InventoryBasic("afinv", true, slots.length);
        ItemStack[] contents = InventoryNbtPatch.read(list, slots);
        for (int i = 0; i < contents.length; i++)
            inventory.setInventorySlotContents(i, contents[i]);
        return inventory;
    }

    private static final class MappedInventory extends InventoryBasic {

        private final IInventory original;
        private final int[] slots;

        MappedInventory(IInventory original, int[] slots) {
            super("afinv", true, slots.length);
            this.original = original;
            this.slots = slots;
        }

        @Override
        public ItemStack getStackInSlot(int index) {
            return original.getStackInSlot(slots[index]);
        }

        @Override
        public void setInventorySlotContents(int index, ItemStack stack) {
            original.setInventorySlotContents(slots[index], stack);
        }

        @Override
        public ItemStack decrStackSize(int index, int amount) {
            return original.decrStackSize(slots[index], amount);
        }

        @Override
        public boolean isItemValidForSlot(int index, ItemStack stack) {
            return original.isItemValidForSlot(slots[index], stack);
        }

        @Override
        public void markDirty() {
            original.markDirty();
        }
    }
}
