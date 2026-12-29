package io.github.gtnhqol;

import codechicken.nei.recipe.StackInfo;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.*;

import java.lang.reflect.Method;

/** Keep physical containers as items. Count their content only in the fluid view. */
final class BaseFluid {
    private static Method container, display;

    static {
        try {
            Class<?> gt = Class.forName("gregtech.api.util.GTUtility");
            container = gt.getMethod("getFluidForFilledItem", ItemStack.class, boolean.class);
            display = gt.getMethod("getFluidDisplayStack", FluidStack.class, boolean.class);
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
    }

    static FluidStack inside(ItemStack item) {
        if (item == null || item.getItem() == null) return null;
        try {
            if (StackInfo.isFluidDisplayItem(item)) return null;
            ItemStack one = item.copy();
            one.stackSize = 1;
            FluidStack fs = FluidContainerRegistry.getFluidForFilledItem(one);
            if (fs == null && one.getItem() instanceof IFluidContainerItem)
                fs = ((IFluidContainerItem) one.getItem()).getFluid(one);
            if (fs == null && container != null)
                fs = (FluidStack) container.invoke(null, one, true);
            if (fs != null && fs.getFluid() != null && fs.amount > 0) return fs;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
        }
        return null;
    }

    static ItemStack icon(FluidStack fs) {
        try {
            if (display != null) {
                ItemStack icon = (ItemStack) display.invoke(null, fs, false);
                if (icon != null) return icon;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return new ItemStack(
                fs.getFluid() == FluidRegistry.WATER
                        ? Items.water_bucket
                        : fs.getFluid() == FluidRegistry.LAVA ? Items.lava_bucket : Items.bucket);
    }

    static String label(FluidStack fs) {
        String name = fs.getLocalizedName();
        if (name == null || name.startsWith("fluid.")) name = fs.getFluid().getName();
        if ("water".equalsIgnoreCase(name)) return Lang.t("base_fluid.water");
        if ("lava".equalsIgnoreCase(name)) return Lang.t("base_fluid.lava");
        return net.minecraft.util.EnumChatFormatting.getTextWithoutFormattingCodes(name);
    }

    private BaseFluid() {}
}
