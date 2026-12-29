package io.github.gtnhqol.server;

import io.github.gtnhqol.bridge.Wire;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.*;

import java.math.BigInteger;
import java.util.*;

/** Read local tanks once, never enumerate six sides of the same physical tank. */
final class Tanks {
    static boolean standalone(TileEntity te, Wire.Location loc)
            throws ReflectiveOperationException {
        Class<?> cl = te.getClass();
        String type = cl.getName();
        if (type.equals("buildcraft.factory.TileTank")
                || type.equals("com.indemnity83.irontank.tile.TileIronTank")) {
            // BuildCraft exposes the whole column on each face. Count just the local segment.
            tank((IFluidTank) cl.getField("tank").get(te), loc);
        } else if (type.startsWith("mods.railcraft.common.blocks.machine.")
                && cl.getSimpleName().startsWith("TileTank")) {
            if ((Boolean) cl.getMethod("isMaster").invoke(te))
                tank((IFluidTank) cl.getMethod("getTank").invoke(te), loc);
        } else if (type.equals("crazypants.enderio.machine.tank.TileTank")
                || type.equals("tconstruct.smeltery.logic.LavaTankLogic")
                || type.equals("tconstruct.smeltery.logic.SmelteryLogic")
                || type.equals("tconstruct.smeltery.logic.TankLogic")) {
            if (te instanceof IFluidHandler)
                read(((IFluidHandler) te).getTankInfo(ForgeDirection.UNKNOWN), loc);
        } else return false;
        return true;
    }

    static void gregtech(Object machine, Wire.Location loc) throws ReflectiveOperationException {
        Class<?> cl = machine.getClass();
        String name = cl.getSimpleName();
        if (name.equals("MTETankTFFT")) {
            for (Object tank : (Object[]) cl.getField("STORE").get(machine))
                if (tank != null) {
                    FluidStack fs = (FluidStack) tank.getClass().getMethod("getFluid").invoke(tank);
                    if (fs != null)
                        add(loc, fs, (Long) tank.getClass().getMethod("amount").invoke(tank));
                }
        } else if (name.equals("MTEYottaFluidTank")) {
            FluidStack fs = (FluidStack) cl.getField("mFluid").get(machine);
            BigInteger amount = (BigInteger) cl.getField("mStorageCurrent").get(machine);
            if (fs != null && amount != null)
                add(loc, fs, amount.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue());
        } else if (!name.contains("TFFT")
                && !name.contains("Yotta")
                && !name.contains("Debug")
                && !name.contains("Reservoir")
                && !name.contains("Creative")) {
            // Read the machine or the physical hatch, never a controller's list of attached
            // hatches.
            for (Class<?> c = cl; c != null; c = c.getSuperclass()) {
                if (c.getSimpleName().contains("MultiBlockBase")) return;
            }
            read(
                    (FluidTankInfo[])
                            cl.getMethod("getTankInfo", ForgeDirection.class)
                                    .invoke(machine, ForgeDirection.UNKNOWN),
                    loc);
        }
    }

    private static void tank(IFluidTank tank, Wire.Location loc) {
        if (tank != null) add(loc, tank.getFluid(), tank.getFluidAmount());
    }

    static void read(FluidTankInfo[] info, Wire.Location loc) {
        if (info == null) return;
        Set<FluidTankInfo> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (FluidTankInfo entry : info) {
            if (entry == null || entry.fluid == null || !seen.add(entry)) continue;
            add(loc, entry.fluid, entry.fluid.amount);
        }
    }

    private static void add(Wire.Location loc, FluidStack fluid, long amount) {
        if (fluid == null || fluid.getFluid() == null || amount <= 0) return;
        loc.fluids.merge(fluid.getFluid().getName(), amount, Wire::sum);
    }

    private Tanks() {}
}
