package io.github.gtnhqol.bridge;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/** Item damage of the placed block, as used for both its icon and its translation. */
public final class BlockVariant {
    private BlockVariant() {}

    public static int of(TileEntity tile) {
        try {
            if (tile == null || tile.isInvalid()) return 0;
            World world = tile.getWorldObj();
            int x = tile.xCoord, y = tile.yCoord, z = tile.zCoord;
            if (world == null || !world.blockExists(x, y, z)) return 0;
            Block block = tile.getBlockType();
            if (block == null || world.getBlock(x, y, z) != block) return 0;
            // Common-side pick value. GT overrides this to return the full meta-tile ID.
            int damage = block.getDamageValue(world, x, y, z);
            if (damage >= 0 && damage < Short.MAX_VALUE) return damage;
        } catch (RuntimeException | LinkageError unsupported) {
            // Some optional blocks only implement picking on the client.
        }
        return 0;
    }
}
