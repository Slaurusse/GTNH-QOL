package io.github.gtnhqol.bridge;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/** One channel, no client classes and no handler IDs negotiated through Forge. */
public final class Wire {
    private Wire() {}

    public static final String CHANNEL = "GQOLBase1";
    public static final int MAGIC = 0x47514f01, PAGE = 24000, MAX = PAGE * 48, HEADER = 28;
    public static final int OK = 0, PARTIAL = 1, NO_TEAM = 2, OFFLINE = 3, SAME = 4;

    public static FMLProxyPacket request(int serial, int previous) {
        return new FMLProxyPacket(
                Unpooled.buffer(12).writeInt(MAGIC).writeInt(serial).writeInt(previous), CHANNEL);
    }

    public static int[] request(ByteBuf source) {
        ByteBuf in = source.duplicate();
        if (in.readableBytes() != 12 || in.readInt() != MAGIC) return null;
        int n = in.readInt(), prior = in.readInt();
        return n > 0 ? new int[] {n, prior} : null;
    }

    public static final class Location {
        public int x, y, z, meta, dimension;
        public String block;
        public final Map<String, Long> fluids = new LinkedHashMap<>();
        public final List<ItemStack> contents = new ArrayList<>();
    }

    public static long sum(long x, long y) {
        return Long.MAX_VALUE - x < y ? Long.MAX_VALUE : x + y;
    }

    public static String position(int dim, int x, int y, int z) {
        return dim + ":" + x + ":" + y + ":" + z;
    }

    public static boolean blocked(Set<String> rules, int dim, int x, int y, int z, String block) {
        return rules.contains(position(dim, x, y, z)) || rules.contains(block);
    }

    public static final class Writer {
        private final ByteBuf out = Unpooled.buffer();
        public boolean partial;
        public int rows;

        public boolean append(Location loc) {
            if (loc.contents.isEmpty() && loc.fluids.isEmpty()) return true;
            int start = out.writerIndex();
            out.writeInt(loc.dimension).writeInt(loc.x).writeInt(loc.y).writeInt(loc.z);
            ByteBufUtils.writeUTF8String(out, loc.block);
            out.writeInt(loc.meta);
            int liquidAt = out.writerIndex(), liquids = 0;
            out.writeInt(0);
            for (Map.Entry<String, Long> e : loc.fluids.entrySet()) {
                if (e.getKey().length() > 256
                        || liquids >= 256
                        || out.writerIndex() > MAX - 2048
                        || rows >= 48000) {
                    partial = true;
                    break;
                }
                ByteBufUtils.writeUTF8String(out, e.getKey());
                out.writeLong(e.getValue());
                liquids++;
                rows++;
            }
            out.setInt(liquidAt, liquids);
            int at = out.writerIndex(), count = 0;
            out.writeInt(0);
            for (ItemStack item : loc.contents) {
                if (item == null || item.stackSize <= 0 || item.getItem() == null) continue;
                int mark = out.writerIndex();
                try {
                    int id = Item.getIdFromItem(item.getItem());
                    if (id <= 0) continue;
                    out.writeInt(id).writeInt(item.getItemDamage()).writeInt(item.stackSize);
                    ByteBufUtils.writeTag(out, item.getTagCompound());
                    if (out.writerIndex() - mark > 16384) throw new IllegalArgumentException();
                } catch (RuntimeException invalid) {
                    out.writerIndex(mark);
                    partial = true;
                    continue;
                }
                if (out.writerIndex() > MAX || rows >= 48000 || count >= 4096) {
                    out.writerIndex(mark);
                    partial = true;
                    break;
                }
                count++;
                rows++;
            }
            if (count == 0 && liquids == 0) out.writerIndex(start);
            else out.setInt(at, count);
            return out.writerIndex() < MAX - 16384 && rows < 48000;
        }

        public byte[] finish() {
            byte[] data = new byte[out.writerIndex()];
            out.getBytes(0, data);
            return data;
        }
    }

    public static List<Location> read(byte[] data) {
        if (data.length > MAX) throw new IllegalArgumentException();
        ByteBuf in = Unpooled.wrappedBuffer(data);
        List<Location> boxes = new ArrayList<>();
        int total = 0;
        while (in.isReadable()) {
            Location loc = new Location();
            loc.dimension = in.readInt();
            loc.x = in.readInt();
            loc.y = in.readInt();
            loc.z = in.readInt();
            loc.block = ByteBufUtils.readUTF8String(in);
            loc.meta = in.readInt();
            int tanks = in.readInt();
            if (tanks < 0 || tanks > 256 || (total += tanks) > 48000)
                throw new IllegalArgumentException();
            for (int i = 0; i < tanks; i++) {
                String key = ByteBufUtils.readUTF8String(in);
                long amount = in.readLong();
                if (key.isEmpty()
                        || key.length() > 256
                        || amount <= 0
                        || loc.fluids.put(key, amount) != null)
                    throw new IllegalArgumentException();
            }
            int n = in.readInt();
            if (n < 0
                    || n + tanks == 0
                    || n > 4096
                    || (total += n) > 48000
                    || loc.y < 0
                    || loc.y > 255
                    || loc.block.length() > 256) throw new IllegalArgumentException();
            for (int i = 0; i < n; i++) {
                Item item = Item.getItemById(in.readInt());
                int meta = in.readInt(), count = in.readInt();
                if (count <= 0 || item == null) throw new IllegalArgumentException();
                ItemStack stack = new ItemStack(item, count, meta);
                stack.setTagCompound(ByteBufUtils.readTag(in));
                loc.contents.add(stack);
            }
            boxes.add(loc);
        }
        return boxes;
    }

    public static FMLProxyPacket page(
            int serial, int dim, int state, int loaded, int claims, byte[] data, int offset) {
        int n = Math.min(PAGE, data.length - offset);
        ByteBuf buf = Unpooled.buffer(HEADER + n);
        buf.writeInt(MAGIC).writeInt(serial).writeInt(dim).writeInt(state);
        buf.writeInt(loaded).writeInt(claims).writeInt(data.length);
        buf.writeBytes(data, offset, n);
        return new FMLProxyPacket(buf, CHANNEL);
    }

    /** Forge's channel is ordered. Never publish a partial transfer. */
    public static final class Receiver {
        public final int serial, dim;
        public int state, loaded, claims;
        public byte[] data;
        int size;

        public Receiver(int serial, int dim) {
            this.serial = serial;
            this.dim = dim;
        }

        public boolean accept(ByteBuf in) {
            if (in.readableBytes() < HEADER
                    || in.readableBytes() > PAGE + HEADER
                    || in.readInt() != MAGIC
                    || in.readInt() != serial
                    || in.readInt() != dim) return false;
            int status = in.readInt(), seen = in.readInt(), all = in.readInt(), len = in.readInt();
            if (len < 0
                    || len > MAX
                    || status < OK
                    || status > SAME
                    || seen < 0
                    || all < seen
                    || (status > PARTIAL && len != 0)
                    || in.readableBytes() != Math.min(PAGE, len - size))
                throw new IllegalArgumentException();
            if (data == null) {
                data = new byte[len];
                state = status;
                loaded = seen;
                claims = all;
            } else if (data.length != len || status != state || loaded != seen || claims != all)
                throw new IllegalArgumentException();
            int bytes = in.readableBytes();
            in.readBytes(data, size, bytes);
            size += bytes;
            return size == len;
        }
    }
}
