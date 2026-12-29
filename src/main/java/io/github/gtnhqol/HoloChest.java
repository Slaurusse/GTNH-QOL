package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;

import java.lang.reflect.*;
import java.util.*;

/** Optional read-only access to the snapshot HoloInventory already displays at the crosshair. */
final class HoloChest {
    private Constructor<?> coord;
    private Method invalid;
    private Field data, type;
    private Map<?, ?> tiles;
    private boolean unavailable;
    // Each received snapshot gets a new NamedData. Never replay it after opening the chest.
    private final Set<Object> consumed =
            Collections.newSetFromMap(new WeakHashMap<Object, Boolean>());

    private void connect() throws ReflectiveOperationException {
        String base = "net.dries007.holoInventory.";
        Class<?> info = Class.forName(base + "util.NamedData");
        coord =
                Class.forName(base + "util.Coord")
                        .getConstructor(int.class, MovingObjectPosition.class);
        invalid = info.getMethod("isInvalid");
        data = info.getField("data");
        type = info.getField("clazz");
        tiles =
                (Map<?, ?>)
                        Class.forName(base + "client.Renderer")
                                .getField("tileInventoryMap")
                                .get(null);
    }

    boolean observe(Storage store) {
        if (unavailable
                || mc.objectMouseOver == null
                || mc.objectMouseOver.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK)
            return false;
        MovingObjectPosition hit = mc.objectMouseOver;
        try {
            if (tiles == null) connect();
            Object value = tiles.get(coord.newInstance(mc.thePlayer.dimension, hit));
            if (value == null || consumed.contains(value) || (Boolean) invalid.invoke(value))
                return false;
            TileEntity te = mc.theWorld.getTileEntity(hit.blockX, hit.blockY, hit.blockZ);
            if (te == null
                    || (type.get(value) != null
                            && !type.get(value).equals(te.getClass().getCanonicalName())))
                return false;
            Storage.Box box = store.locate(hit.blockX, hit.blockY, hit.blockZ);
            if (box == null || box.distance() > 100) return false;
            Object stacks = data.get(value);
            if (!(stacks instanceof ItemStack[])) return false;
            consumed.add(value);
            if (mc.currentScreen != null && !(mc.currentScreen instanceof HudCursor)) return false;
            return store.hologram(box, (ItemStack[]) stacks);
        } catch (ClassNotFoundException missing) {
            unavailable = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            Client.LOG.warn("HoloInventory snapshots unavailable", error);
            unavailable = true;
        }
        return false;
    }
}
