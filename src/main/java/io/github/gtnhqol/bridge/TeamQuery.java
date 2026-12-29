package io.github.gtnhqol.bridge;

import cpw.mods.fml.common.network.internal.FMLProxyPacket;

import io.netty.buffer.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/** Fixed-size fingerprints only. No NBT from clients, names, profiles or arbitrary target IDs. */
public final class TeamQuery {
    private static final int MAGIC = 0x47515401;
    public static final int LIMIT = 512;
    private final Map<Long, Set<Integer>> items = new HashMap<>();

    private static int tag(ItemStack stack) {
        return stack.hasTagCompound() ? stack.getTagCompound().hashCode() : 0;
    }

    private static long key(ItemStack stack) {
        return ((long) Item.getIdFromItem(stack.getItem()) << 32)
                | (stack.getItemDamage() & 0xffffffffL);
    }

    public static FMLProxyPacket make(List<ItemStack> wanted) {
        int n = Math.min(LIMIT, wanted.size());
        ByteBuf out = Unpooled.buffer(8 + 12 * n).writeInt(MAGIC).writeInt(n);
        for (int i = 0; i < n; i++) out.writeLong(key(wanted.get(i))).writeInt(tag(wanted.get(i)));
        return new FMLProxyPacket(out, Wire.CHANNEL);
    }

    public static TeamQuery read(ByteBuf in) {
        if (in.readableBytes() < 8 || in.readInt() != MAGIC) return null;
        int n = in.readInt();
        if (n < 1 || n > LIMIT || in.readableBytes() != n * 12) return null;
        TeamQuery q = new TeamQuery();
        for (int i = 0; i < n; i++)
            q.items.computeIfAbsent(in.readLong(), k -> new HashSet<>()).add(in.readInt());
        return q;
    }

    public boolean matches(ItemStack stack) {
        if (stack == null || stack.stackSize < 1 || stack.getItem() == null) return false;
        Set<Integer> tags = items.get(key(stack));
        return tags != null && tags.contains(tag(stack));
    }
}
