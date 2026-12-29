package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;

import cpw.mods.fml.common.network.ByteBufUtils;

import io.github.gtnhqol.bridge.Wire;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/**
 * Incremental client reader for the existing GQOLBase1 format. Nothing is published until the last
 * row has been validated. All item and world calls stay on the client thread.
 */
final class BaseReport {
    private static final class Row {
        final Storage.Box box;
        final String exact;
        final BookmarkItem stack;

        Row(Storage.Box box, BookmarkItem stack) {
            this.box = box;
            this.stack = stack;
            exact = Plan.key(stack.itemStack);
        }

        @Override
        public int hashCode() {
            return ((box.dim * 31 + box.x) * 31 + box.y) * 31 + box.z + exact.hashCode();
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof Row)) return false;
            Row other = (Row) obj;
            return this == other
                    || (box.x == other.box.x
                            && box.y == other.box.y
                            && box.z == other.box.z
                            && box.dim == other.box.dim
                            && exact.equals(other.exact)
                            && stack.getStackSize() == other.stack.getStackSize());
        }
    }

    private static final class Slice {
        int start, length, count;
        Storage.Box box;
        List<Row> rows;
    }

    static final class Snapshot {
        final Map<String, Storage.Box> boxes = new LinkedHashMap<>();
        private final Map<String, List<Row>> index = new HashMap<>();
        private final Map<String, Slice> slices = new HashMap<>();
        private final byte[] bytes;

        Snapshot(byte[] bytes) {
            this.bytes = bytes;
        }

        void select(Collection<String> keys, Set<Storage.Box> matches) {
            for (String key : keys) {
                List<Row> hits = index.get(key);
                if (hits != null) for (Row row : hits) matches.add(row.box);
            }
        }

        boolean changed(Snapshot old, Plan plan) {
            Set<String> keys = new HashSet<>();
            for (BookmarkItem item : plan.entries) keys.addAll(item.permutations.keySet());
            for (Plan.Need need : plan.needs) keys.addAll(need.item.permutations.keySet());
            for (String key : keys) {
                List<Row> a = index.get(key), b = old.index.get(key);
                if (a == b) continue;
                if (a == null || b == null || a.size() != b.size()) return true;
                if (a.equals(b)) continue;
                // Chunk traversal order may change. Compare as multisets, retaining
                // location and quantity so moving an ingredient still updates its route.
                Map<Row, Integer> counts = new HashMap<>();
                for (Row row : a) counts.merge(row, 1, Integer::sum);
                for (Row row : b) {
                    Integer n = counts.get(row);
                    if (n == null) return true;
                    if (n == 1) counts.remove(row);
                    else counts.put(row, n - 1);
                }
            }
            return false;
        }

        private void add(Row row) {
            for (String key : row.stack.permutations.keySet())
                index.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            if (!row.stack.permutations.containsKey(row.exact))
                index.computeIfAbsent(row.exact, k -> new ArrayList<>()).add(row);
        }
    }

    final Wire.Receiver packet;
    final Snapshot result;
    private final Snapshot previous;
    private final ByteBuf in;
    private int total, remaining, cursor;
    private Slice slice;
    private String position;
    int reused;

    BaseReport(Wire.Receiver packet, Snapshot previous) {
        if (packet.data.length > Wire.MAX) throw new IllegalArgumentException();
        this.packet = packet;
        this.previous = previous;
        result = new Snapshot(packet.data);
        in = Unpooled.wrappedBuffer(packet.data);
    }

    private boolean matches(Slice old) {
        if (old == null || result.bytes.length - slice.start < old.length) return false;
        for (int i = 0; i < old.length; i++)
            if (previous.bytes[old.start + i] != result.bytes[slice.start + i]) return false;
        return true;
    }

    private void begin() {
        slice = new Slice();
        slice.start = in.readerIndex();
        Wire.Location loc = new Wire.Location();
        loc.dimension = in.readInt();
        loc.x = in.readInt();
        loc.y = in.readInt();
        loc.z = in.readInt();
        position = loc.dimension + " " + loc.x + " " + loc.y + " " + loc.z;
        if (result.slices.put(position, slice) != null) throw new IllegalArgumentException();
        Slice old = previous == null ? null : previous.slices.get(position);
        if (matches(old)) {
            // Only reuse decoded objects, never retain a chain of previous byte buffers.
            in.readerIndex(slice.start + old.length);
            slice.box = old.box;
            slice.rows = old.rows;
            slice.count = old.count;
            cursor = 0;
            reused++;
        } else {
            loc.block = ByteBufUtils.readUTF8String(in);
            loc.meta = in.readInt();
            int tanks = in.readInt();
            if (tanks < 0 || tanks > 256 || loc.block.length() > 256 || loc.y < 0 || loc.y > 255)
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
            remaining = in.readInt();
            if (remaining < 0 || remaining > 4096 || remaining + tanks == 0)
                throw new IllegalArgumentException();
            slice.count = remaining + tanks;
            slice.box = BaseLink.location(loc);
            slice.rows = new ArrayList<>();
            cursor = -1;
        }
        if ((total += slice.count) > 48000) throw new IllegalArgumentException();
    }

    private void item() {
        Item type = Item.getItemById(in.readInt());
        int meta = in.readInt(), count = in.readInt();
        if (type == null || count <= 0) throw new IllegalArgumentException();
        ItemStack item = new ItemStack(type, count, meta);
        item.setTagCompound(ByteBufUtils.readTag(in));
        if (slice.box != null && SteelTools.usable(item)) {
            BookmarkItem stack = BookmarkItem.of(-60, item);
            slice.box.contents.add(stack);
            Row row = new Row(slice.box, stack);
            slice.rows.add(row);
            result.add(row);
        }
        remaining--;
    }

    // Both time and row budgets matter. A single inventory may have 4,096 slots.
    boolean advance(long until, int budget) {
        while (slice != null || in.isReadable()) {
            if (slice == null) begin();
            else if (remaining > 0) item();
            else if (cursor >= 0 && cursor < slice.rows.size())
                result.add(slice.rows.get(cursor++));
            else {
                Storage.Box b = slice.box;
                if (b != null && (!b.contents.isEmpty() || !b.fluids.isEmpty()))
                    result.boxes.put(position, b);
                slice.length = in.readerIndex() - slice.start;
                slice = null;
            }
            if (--budget <= 0 || System.nanoTime() >= until) return false;
        }
        return true;
    }
}
