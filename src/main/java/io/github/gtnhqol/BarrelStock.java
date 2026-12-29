package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;

import codechicken.nei.bookmark.BookmarkItem;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import java.lang.reflect.Method;
import java.util.*;

/** Read JABBA's synchronized barrel display, never its virtual input/output slots. */
final class BarrelStock {
    static final String TILE = "mcp.mobius.betterbarrels.common.blocks.TileEntityBarrel";
    private final Map<TileEntity, Storage.Box> live = new IdentityHashMap<>();
    private Method stored, linked;
    private boolean unavailable;

    void clear() {
        live.clear();
    }

    void append(Map<String, Storage.Box> result) {
        for (Storage.Box box : live.values()) result.put(box.key(), box);
    }

    boolean scan(Storage store) {
        return scan(store, TILE);
    }

    boolean scan(Storage store, String tileClass) {
        if (unavailable) return false;
        int now = Client.tick;
        boolean changed = false;
        try {
            for (Object entry : mc.theWorld.loadedTileEntityList) {
                if (!tileClass.equals(entry.getClass().getName())) continue;
                TileEntity tile = (TileEntity) entry;
                if (tile.isInvalid()
                        || tile.getDistanceFrom(
                                        mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ)
                                > 64 * 64) continue;
                if (stored == null) {
                    stored = tile.getClass().getMethod("getStoredItemType");
                    linked = tile.getClass().getMethod("getLinked");
                }
                ItemStack contents;
                boolean shared;
                try {
                    contents = (ItemStack) stored.invoke(tile);
                    shared = (Boolean) linked.invoke(tile);
                } catch (java.lang.reflect.InvocationTargetException transientFailure) {
                    // This tile is being initialized or unloaded. Other barrels stay valid.
                    continue;
                }
                Storage.Box box = live.get(tile);
                if (box == null) {
                    // A barrel not yet synchronized to this client must not mask
                    // a real FindIt hit. Keep empty entries only after a withdrawal.
                    if (contents == null || contents.stackSize <= 0) continue;
                    box = store.locate(tile.xCoord, tile.yCoord, tile.zCoord);
                    if (box == null) continue;
                    box.barrel = true;
                    box.chest = false;
                    box.name = Lang.t("barrel_stock.jabba_barrel");
                    live.put(tile, box);
                }
                changed |= update(box, contents, shared, now);
            }
            changed |= live.values().removeIf(b -> b.stamp != now);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            unavailable = true;
            changed |= !live.isEmpty();
            clear();
            Client.LOG.warn("JABBA display unavailable, continuing with FindIt", error);
        }
        return changed;
    }

    static boolean update(Storage.Box box, ItemStack stack, boolean shared, int now) {
        // A locked, empty barrel can retain its prototype. Ender-linked barrels
        // supply locations only: two faces may refer to a single actual stock.
        if (stack != null && (stack.stackSize <= 0 || !SteelTools.usable(stack))) stack = null;
        box.stamp = now;
        if (box.prev != null
                && box.hintOnly == shared
                && ItemStack.areItemStacksEqual(stack, box.prev[0])) return false;
        box.prev = new ItemStack[] {stack == null ? null : stack.copy()};
        box.hintOnly = shared;
        box.contents.clear();
        if (stack != null) box.contents.add(BookmarkItem.of(-60, stack.copy()));
        return true;
    }
}
