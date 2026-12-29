package io.github.gtnhqol.server;

import io.github.gtnhqol.bridge.BlockVariant;
import io.github.gtnhqol.bridge.Wire;

import net.minecraft.block.Block;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import java.util.*;

/**
 * Only physically local inventories. Don't walk network terminals, backpacks, covers, linked stores
 * or unknown proxies.
 */
public final class InventoryReader {
    private static final Set<String> VANILLA =
            new HashSet<>(
                    Arrays.asList(
                            "minecraft:chest",
                            "minecraft:trapped_chest",
                            "minecraft:furnace",
                            "minecraft:lit_furnace",
                            "minecraft:hopper",
                            "minecraft:dispenser",
                            "minecraft:dropper",
                            "minecraft:brewing_stand"));
    private static final Set<String> SAFE_TAGS =
            new HashSet<>(
                    Arrays.asList(
                            "GT.ToolStats",
                            "GT.ToolStats2",
                            "ench",
                            "display",
                            "RepairCost",
                            "GT.ItemCharge",
                            "Fluid",
                            "FluidName",
                            "Amount",
                            "material",
                            "color",
                            "charge",
                            "damage",
                            "GT.ItemDamage"));

    private static void add(Wire.Location loc, ItemStack stack, int count) {
        if (stack == null || stack.getItem() == null || count <= 0) return;
        // Don't transmit arbitrary container data, book pages, access keys or nested inventories.
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && !SAFE_TAGS.containsAll(tag.func_150296_c())) return;
        ItemStack copy = stack.copy();
        copy.stackSize = count;
        loc.contents.add(copy);
    }

    static String id(TileEntity te) {
        return Block.blockRegistry.getNameForObject(te.getBlockType());
    }

    public static Wire.Location read(TileEntity te, UUID player, int dim, Set<String> blocked)
            throws ReflectiveOperationException {
        String type = te.getClass().getName(), id = id(te);
        if (id == null
                || blocked.contains(type)
                || Wire.blocked(blocked, dim, te.xCoord, te.yCoord, te.zCoord, id)) return null;
        Wire.Location loc = new Wire.Location();
        loc.dimension = dim;
        loc.x = te.xCoord;
        loc.y = te.yCoord;
        loc.z = te.zCoord;
        loc.block = id;
        Class<?> cl = te.getClass();
        if (!type.startsWith("gregtech.")) {
            loc.meta = BlockVariant.of(te);
            if (blocked.contains(id + "@" + loc.meta)) return null;
        }
        if (type.equals("mcp.mobius.betterbarrels.common.blocks.TileEntityBarrel")) {
            if ((Boolean) cl.getMethod("getLinked").invoke(te)) return null;
            ItemStack stack = (ItemStack) cl.getMethod("getStoredItemType").invoke(te);
            if (stack != null) add(loc, stack, stack.stackSize);
            return loc;
        }
        if (type.startsWith("com.jaquadro.minecraft.storagedrawers.block.tile.TileEntityDrawers")) {
            Object owner = cl.getMethod("getOwner").invoke(te);
            if (owner != null && !player.equals(owner)) return null;
            int size = (Integer) cl.getMethod("getDrawerCount").invoke(te);
            // Compacting drawers expose multiple conversions of one physical stock.
            if (type.contains("DrawersComp")) size = Math.min(1, size);
            Class<?> api =
                    Class.forName("com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer");
            for (int i = 0; i < Math.min(16, size); i++) {
                Object drawer = cl.getMethod("getDrawer", int.class).invoke(te, i);
                if (drawer != null)
                    add(
                            loc,
                            (ItemStack) api.getMethod("getStoredItemPrototype").invoke(drawer),
                            (Integer) api.getMethod("getStoredItemCount").invoke(drawer));
            }
            return loc;
        }
        if (Tanks.standalone(te, loc)) return loc;
        if (!(te instanceof IInventory)) return null;
        boolean gt = type.equals("gregtech.api.metatileentity.BaseMetaTileEntity");
        if (gt) {
            if ((Boolean) cl.getMethod("privateAccess").invoke(te)
                    && !player.equals(cl.getMethod("getOwnerUuid").invoke(te))) return null;
            Object machine = cl.getMethod("getMetaTileEntity").invoke(te);
            if (machine == null) return null;
            String name = machine.getClass().getSimpleName();
            if (blocked.contains(machine.getClass().getName())
                    || name.contains("BusME")
                    || name.contains("HatchME")
                    || name.contains("Network")
                    || name.contains("Proxy")
                    || name.contains("Remote")
                    || (name.contains("Quantum") && !name.equals("MTEQuantumTank"))
                    || name.contains("OutputME")
                    || name.contains("InputME")
                    || name.contains("CraftingInput")
                    || name.contains("Ender")) return null;
            loc.meta = (Integer) cl.getMethod("getMetaTileID").invoke(te);
            if (blocked.contains(id + "@" + loc.meta)) return null;
            try {
                Tanks.gregtech(machine, loc);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                loc.fluids.clear();
            }
        } else if (!(VANILLA.contains(id) && type.startsWith("net.minecraft.tileentity."))
                && !type.startsWith("cpw.mods.ironchest.")) return null;
        IInventory inv = (IInventory) te;
        int n = inv.getSizeInventory();
        if (n < 0 || n > 512) return null;
        java.lang.reflect.Method valid = gt ? cl.getMethod("isValidSlot", int.class) : null;
        for (int i = 0; i < n; i++) {
            if (gt && !(Boolean) valid.invoke(te, i)) continue;
            ItemStack stack = inv.getStackInSlot(i);
            if (stack != null) add(loc, stack, stack.stackSize);
        }
        return loc;
    }
}
