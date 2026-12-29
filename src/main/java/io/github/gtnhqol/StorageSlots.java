package io.github.gtnhqol;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;

import java.lang.reflect.Method;
import java.util.Locale;

/** The same rules apply to live counts and slot frames, including both ModularUI versions. */
final class StorageSlots {
    private static final ClassValue<StorageSlots> TYPES =
            new ClassValue<StorageSlots>() {
                protected StorageSlots computeValue(Class<?> type) {
                    return new StorageSlots(type);
                }
            };
    private final Method phantom, handler, source;
    private final boolean virtual;

    private StorageSlots(Class<?> type) {
        String name = type.getName().toLowerCase(Locale.ROOT);
        virtual =
                name.contains("phantom")
                        || name.contains("ghost")
                        || name.contains("fake")
                        || name.contains("holo")
                        || name.contains("slotconfig")
                        || name.contains("slotfilter")
                        || name.contains("slotcircuit")
                        || name.endsWith(".slotme")
                        || name.contains("playerinvwrapper")
                        || name.contains("playermaininvwrapper")
                        || name.contains("playerarmorinvwrapper");
        phantom = method(type, "isPhantom");
        handler = method(type, "getItemHandler");
        source = method(type, "getSourceInventory");
    }

    private static Method method(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    static boolean supported(Container c) {
        if (c == null
                || c instanceof ContainerPlayer
                || c instanceof ContainerWorkbench
                || c instanceof ContainerRepair
                || c instanceof ContainerEnchantment
                || c instanceof ContainerMerchant
                || Station.supports(c)) return false;
        String name = c.getClass().getName();
        return !name.startsWith("appeng.")
                && !name.startsWith("net.minecraft.client.")
                && !name.startsWith("codechicken.nei.");
    }

    static boolean real(Slot slot, IInventory player) {
        if (slot.inventory == null
                || slot.inventory == player
                || slot.inventory instanceof InventoryPlayer
                || slot.inventory instanceof InventoryCrafting
                || slot.inventory instanceof InventoryCraftResult
                || slot instanceof SlotCrafting) return false;
        try {
            StorageSlots type = TYPES.get(slot.getClass());
            if (type.virtual
                    || !slot.func_111238_b()
                    || (type.phantom != null && Boolean.TRUE.equals(type.phantom.invoke(slot))))
                return false;
            if (type.handler != null) {
                Object wrapped = type.handler.invoke(slot);
                if (wrapped == null) return false;
                StorageSlots wrapper = TYPES.get(wrapped.getClass());
                if (wrapper.virtual) return false;
                if (wrapper.source != null) {
                    Object inventory = wrapper.source.invoke(wrapped);
                    if (inventory == player || inventory instanceof InventoryPlayer) return false;
                }
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    // A modded widget may temporarily point at an unmapped slot while switching tabs.
    // Skip just that slot instead of aborting the whole active plan.
    static ItemStack read(Slot slot) {
        try {
            ItemStack stack = slot.getStack();
            return stack != null
                            && stack.getItem() != null
                            && stack.stackSize > 0
                            && slot.canTakeStack(Client.mc.thePlayer)
                    ? stack
                    : null;
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }
}
