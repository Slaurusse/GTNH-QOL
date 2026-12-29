package io.github.gtnhqol.editor.player;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.IExtendedEntityProperties;

import java.util.Arrays;
import java.util.Map;

/** Only detached client properties used by the installed mods' normal render hooks. */
@SideOnly(Side.CLIENT)
public final class PreviewLayers {

    private PreviewLayers() {}

    @SuppressWarnings("unchecked")
    public static void update(EntityPlayer avatar, NBTTagCompound data) {
        if (Loader.isModLoaded("backhand") && avatar.inventory.mainInventory.length > 36)
            avatar.inventory.mainInventory[36] =
                    ItemStack.loadItemStackFromNBT(data.getCompoundTag("5"));
        if (Loader.isModLoaded("adventurebackpack")) {
            IExtendedEntityProperties property =
                    (IExtendedEntityProperties)
                            ModAccess.call(
                                    ModAccess.type(
                                            "com.darkona.adventurebackpack.playerProperties.BackpackProperty"),
                                    "get",
                                    avatar);
            property.loadNBTData(data.getCompoundTag("Properties"));
        }
        if (Loader.isModLoaded("TConstruct")) {
            IExtendedEntityProperties property =
                    (IExtendedEntityProperties)
                            ModAccess.call(
                                    ModAccess.type("tconstruct.armor.player.TPlayerStats"),
                                    "get",
                                    avatar);
            Arrays.fill(
                    (ItemStack[]) ModAccess.field(ModAccess.field(property, "armor"), "inventory"),
                    null);
            property.loadNBTData(data.getCompoundTag("Properties"));
        }
        if (Loader.isModLoaded("Baubles")) {
            Object inventory =
                    ModAccess.call(ModAccess.type("baubles.api.BaublesApi"), "getBaubles", avatar);
            Arrays.fill((ItemStack[]) ModAccess.field(inventory, "stackList"), null);
            ModAccess.call(inventory, "readNBT", data.getCompoundTag("Baubles"));
        }
        if (Loader.isModLoaded("GalacticraftCore")) {
            Object gear =
                    ModAccess.create(
                            "micdoodle8.mods.galacticraft.core.wrappers.PlayerGearData", avatar);
            ItemStack[] slots =
                    InventoryNbtPatch.read(
                            data.getTagList("Space", 10), InventoryNbtPatch.range(0, 10));
            Object items = ModAccess.type("micdoodle8.mods.galacticraft.core.items.GCItems");
            ModAccess.call(gear, "setMask", is(slots[0], items, "oxMask") ? 0 : -1);
            ModAccess.call(gear, "setGear", is(slots[1], items, "oxygenGear") ? 0 : -1);
            ModAccess.call(gear, "setLeftTank", tank(slots[2], items));
            ModAccess.call(gear, "setRightTank", tank(slots[3], items));
            ModAccess.call(
                    gear,
                    "setFrequencyModule",
                    is(slots[5], items, "basicItem") && slots[5].getItemDamage() == 19 ? 0 : -1);
            for (int i = 0; i < 4; i++) {
                ItemStack thermal = slots[i + 6];
                boolean valid =
                        thermal != null
                                && ModAccess.type(
                                                "micdoodle8.mods.galacticraft.api.item.IItemThermal")
                                        .isInstance(thermal.getItem())
                                && (Boolean)
                                        ModAccess.call(
                                                thermal.getItem(), "isValidForSlot", thermal, i);
                ModAccess.call(gear, "setThermalPadding", i, valid ? 0 : -1);
            }
            ((Map<String, Object>)
                            ModAccess.field(
                                    ModAccess.type(
                                            "micdoodle8.mods.galacticraft.core.proxy.ClientProxyCore"),
                                    "playerItemData"))
                    .put(avatar.getCommandSenderName(), gear);
        }
    }

    private static boolean is(ItemStack stack, Object items, String field) {
        return stack != null && stack.getItem() == ModAccess.field(items, field);
    }

    private static int tank(ItemStack stack, Object items) {
        String[] names = {
            "oxTankLight",
            "oxTankMedium",
            "oxTankHeavy",
            "oxTankSuperHeavy",
            "oxTankUltraHeavy",
            "oxygenCanisterInfinite"
        };
        for (int i = 0; i < names.length; i++)
            if (is(stack, items, names[i])) return i == 5 ? Integer.MAX_VALUE : i;
        return -1;
    }

    public static void dispose(EntityPlayer avatar) {
        if (Loader.isModLoaded("Baubles"))
            ModAccess.call(
                    ModAccess.type("baubles.common.lib.PlayerHandler"),
                    "clearPlayerBaubles",
                    avatar);
        if (Loader.isModLoaded("GalacticraftCore"))
            ((Map<?, ?>)
                            ModAccess.field(
                                    ModAccess.type(
                                            "micdoodle8.mods.galacticraft.core.proxy.ClientProxyCore"),
                                    "playerItemData"))
                    .remove(avatar.getCommandSenderName());
    }
}
