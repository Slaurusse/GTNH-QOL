package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;

import io.github.gtnhqol.bridge.SpawnerIndex;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import java.util.*;

/** Keep exact stock separate from positions reported by FindIt or a closed machine. */
final class Storage {
    final Nearby nearby = new Nearby();
    private final HoloChest holo = new HoloChest();
    final BarrelStock barrels = new BarrelStock();
    static final int TTL = 20 * 60 * 10;
    static final int MAX = 96;

    static final class Pickup {
        final ItemStack stack;
        long count;

        Pickup(ItemStack s, long n) {
            stack = s;
            count = n;
        }
    }

    static final class Box {
        int x, y, z, x2, z2, dim, stamp, observedReport = -1;
        Block block;
        String name = Lang.t("storage.chest");
        boolean hologram, barrel, hintOnly, chest = true, inventory;
        boolean work;
        int workTier;
        ItemStack workIcon;
        long matchingStock;
        final Map<String, Long> fluids = new LinkedHashMap<>();
        int meta;
        String fluidLabel;
        final List<BookmarkItem> contents = new ArrayList<>();
        final List<Pickup> take = new ArrayList<>();
        ItemStack[] prev;

        double centerX() {
            return (x + x2 + 1) / 2d;
        }

        double centerZ() {
            return (z + z2 + 1) / 2d;
        }

        double distance() {
            if (mc.thePlayer == null || mc.thePlayer.dimension != dim)
                return Double.POSITIVE_INFINITY;
            return mc.thePlayer.getDistanceSq(centerX(), y + .5, centerZ());
        }

        Box location() {
            Box copy = new Box();
            copy.x = x;
            copy.x2 = x2;
            copy.y = y;
            copy.z = z;
            copy.z2 = z2;
            copy.block = block;
            copy.meta = meta;
            copy.stamp = stamp;
            copy.dim = dim;
            copy.name = name;
            copy.chest = chest;
            copy.barrel = barrel;
            copy.hintOnly = hintOnly;
            copy.inventory = inventory;
            return copy;
        }

        String key() {
            return dim + " " + x + " " + y + " " + z;
        }

        void add(ItemStack stack, long n) {
            for (Pickup p : take)
                if (Plan.same(p.stack, stack)) {
                    p.count += n;
                    return;
                }
            take.add(new Pickup(stack, n));
        }
    }

    private final Map<String, Box> memory = new LinkedHashMap<>();
    private final SpawnerIndex spawners =
            new SpawnerIndex(
                    (x, z) ->
                            mc.theWorld.getChunkProvider().chunkExists(x, z)
                                    ? mc.theWorld.getChunkFromChunkCoords(x, z)
                                    : null);
    private int spawnerWindow = -1;

    // In full mode only the server knows whether a player placed the chest.
    boolean nearSpawner(Box box) {
        if (box == null
                || !box.chest
                || BaseLink.INSTANCE.full
                || mc.theWorld == null
                || box.dim != mc.theWorld.provider.dimensionId) return false;
        if (spawnerWindow != Client.tick / 20) {
            spawners.clear();
            spawnerWindow = Client.tick / 20;
        }
        return spawners.near(box.x, box.y, box.z)
                || (box.x != box.x2 || box.z != box.z2) && spawners.near(box.x2, box.y, box.z2);
    }

    // Loaded barrel displays do not evict manually inspected containers from the LRU.
    Map<String, Box> sources() {
        return sources(false);
    }

    private Map<String, Box> sources(boolean lootOnly) {
        Map<String, Box> all = new LinkedHashMap<>();
        if (BaseLink.INSTANCE.full) {
            if (lootOnly) {
                // Look up just the marked positions, independent of the size of the base.
                String prefix = BaseLink.INSTANCE.scope() + "/";
                for (String id : Settings.loot) {
                    if (!id.startsWith(prefix)) continue;
                    String key = id.substring(prefix.length()).replace(':', ' ');
                    Box b = BaseLink.INSTANCE.records.get(key);
                    if (b != null) all.put(key, b);
                }
            } else all.putAll(BaseLink.INSTANCE.records);
            // Until the next bridge report, use the slots the player just changed.
            if (!Settings.loot.isEmpty())
                for (Box b : memory.values()) {
                    if (b.observedReport != BaseLink.INSTANCE.generation
                            || !Settings.isLoot(b)
                            || b.hintOnly
                            || !b.chest
                            || b != current && Client.tick - b.stamp > 100) continue;
                    if (b.x != b.x2 || b.z != b.z2) {
                        Box other = b.location();
                        other.x = b.x2;
                        other.z = b.z2;
                        all.remove(other.key());
                    }
                    all.put(b.key(), b);
                }
            if (current != null
                    && current.prev != null
                    && current.x == current.x2
                    && current.z == current.z2
                    && current.chest
                    && all.containsKey(current.key())) all.put(current.key(), current);
        } else {
            all.putAll(memory);
            all.values().removeIf(this::nearSpawner);
            barrels.append(all);
        }
        return all;
    }

    Map<String, Box> known() {
        Map<String, Box> all = sources();
        all.values().removeIf(Settings::ignored);
        return all;
    }

    List<BookmarkItem> available() {
        return available(null);
    }

    List<BookmarkItem> available(Plan plan) {
        if (!TRACK.on || !SEARCH.on) return Collections.emptyList();
        List<BookmarkItem> items = new ArrayList<>();
        Collection<Box> from;
        if (plan != null && BaseLink.INSTANCE.full) {
            Set<String> keys = new HashSet<>();
            for (BookmarkItem item : plan.entries) keys.addAll(item.permutations.keySet());
            from = matching(keys).values();
        } else from = known().values();
        for (Box b : from)
            if (!b.hintOnly && !attached(b) && !Settings.isLoot(b)) {
                for (BookmarkItem item : b.contents)
                    if (plan == null || !plan.machines.reserved(b, item.itemStack)) items.add(item);
            }
        return items;
    }

    List<Box> lootBoxes() {
        if (Settings.loot.isEmpty() || !TRACK.on || !SEARCH.on) return Collections.emptyList();
        List<Box> result = new ArrayList<>();
        for (Box box : sources(true).values()) {
            if (Settings.isLoot(box) && !box.hintOnly && !attached(box) && !box.contents.isEmpty())
                result.add(box);
        }
        result.sort(Comparator.comparingDouble(Box::distance));
        return result;
    }

    // NEI matches stacks by intersection of their permutation keys. Limit the
    // expensive allocation pass to containers that could actually contribute.
    private Map<String, Box> matching(Collection<String> keys) {
        BaseLink link = BaseLink.INSTANCE;
        if (!link.full || link.snapshot == null) return known();
        Set<Box> hits = new LinkedHashSet<>();
        link.snapshot.select(keys, hits);
        Map<String, Box> result = new LinkedHashMap<>();
        for (Box box : hits) if (!Settings.ignored(box)) result.put(box.key(), box);
        // The player can transfer a stack before the next report arrives.
        if (current != null
                && current.prev != null
                && current.chest
                && current.x == current.x2
                && current.z == current.z2
                && link.records.containsKey(current.key())
                && !Settings.ignored(current)) result.put(current.key(), current);
        return result;
    }

    final List<Box> active = new ArrayList<>();
    final StepDemand demand = new StepDemand();
    private Plan.Step step;

    List<Box> displayed() {
        return STEP_CHESTS.on ? demand.boxes : active;
    }

    List<Box> highlighted() {
        if (BaseLink.INSTANCE.pin != null) return Collections.singletonList(BaseLink.INSTANCE.pin);
        return nearby.focus == null ? displayed() : nearby.focus.boxes;
    }

    private Box candidate, current;
    private Container open;
    int firstTick;

    Box opened(Container container) {
        return container == open && current != null && current.prev != null ? current : null;
    }

    void clearAssignments() {
        step = null;
        demand.clear();
        for (Box b : active) b.take.clear();
        active.clear();
    }

    void clear() {
        nearby.clear();
        clearAssignments();
        memory.clear();
        spawners.clear();
        barrels.clear();
        candidate = current = null;
        open = null;
    }

    void clicked(int x, int y, int z) {
        candidate = locate(x, y, z);
        if (candidate != null && (!candidate.inventory || candidate.barrel)) candidate = null;
        if (Client.plan != null)
            Client.plan.machines.open(Client.plan, candidate, mc.thePlayer.inventory);
    }

    static boolean attached(Box box) {
        return Client.station != null && Client.station.attached(box);
    }

    Box locate(int x, int y, int z) {
        if (!mc.theWorld.blockExists(x, y, z)) return null;
        Block b = mc.theWorld.getBlock(x, y, z);
        TileEntity te = mc.theWorld.getTileEntity(x, y, z);
        if (te == null) return null;
        String type = te.getClass().getName().toLowerCase(Locale.ROOT);
        if (type.contains("enderchest") || type.contains("enderstorage")) return null;
        Box q = new Box();
        // A FindIt provider can return an inventory that doesn't implement IInventory
        // client-side. It is still a valid position, but not a source of exact counts.
        q.chest = b instanceof BlockChest || type.contains("chest");
        q.barrel = BarrelStock.TILE.equals(te.getClass().getName());
        q.inventory = q.chest || te instanceof IInventory || type.startsWith("gregtech.");
        q.meta = io.github.gtnhqol.bridge.BlockVariant.of(te);
        if (!q.chest) q.name = label(q.meta, b, type, q.barrel);
        q.x = q.x2 = x;
        q.y = y;
        q.z = q.z2 = z;
        q.dim = mc.thePlayer.dimension;
        q.stamp = Client.tick;
        q.block = b;
        if (b instanceof BlockChest) {
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (mc.theWorld.getBlock(x + d[0], y, z + d[1]) == b) {
                    q.x = Math.min(x, x + d[0]);
                    q.x2 = Math.max(x, x + d[0]);
                    q.z = Math.min(z, z + d[1]);
                    q.z2 = Math.max(z, z + d[1]);
                    break;
                }
            }
        }
        return q;
    }

    private static String label(int meta, Block block, String type, boolean barrel) {
        if (barrel) return Lang.t("barrel_stock.jabba_barrel");
        if (type.contains("storagedrawers")) return Lang.t("storage.drawer");
        boolean gt = type.startsWith("gregtech.");
        try {
            ItemStack item = new ItemStack(block, 1, meta);
            if (item.getItem() != null) {
                String name = Plan.label(item);
                if (!name.isEmpty() && !name.endsWith(".name")) return name;
            }
        } catch (LinkageError | RuntimeException ignored) {
        }
        return gt ? Lang.t("storage.gt_machine") : Lang.t("base_link.storage");
    }

    // Both halves of a double chest share one cache entry. Live slots take precedence.
    void observe(Station station) {
        Map<String, Box> linked = new LinkedHashMap<>();
        for (Map.Entry<IInventory, List<ItemStack>> entry : station.sides.entrySet()) {
            Box b = null;
            if (entry.getKey() instanceof TileEntity) {
                TileEntity te = (TileEntity) entry.getKey();
                b = locate(te.xCoord, te.yCoord, te.zCoord);
            } else if (entry.getKey() instanceof InventoryLargeChest) {
                for (Box marked : Settings.storedPositions(Settings.loot)) {
                    if (!Station.contains(entry.getKey(), marked)) continue;
                    b = locate(marked.x, marked.y, marked.z);
                    break;
                }
            }
            if (b == null || b.barrel) continue;
            linked.putIfAbsent(b.key(), b);
            b = linked.get(b.key());
            if (entry.getKey().hasCustomInventoryName()) b.name = entry.getKey().getInventoryName();
            else if (b.x != b.x2 || b.z != b.z2) b.name = Lang.t("storage.large_chest");
            for (ItemStack item : entry.getValue())
                if (item != null && item.stackSize > 0 && SteelTools.usable(item))
                    b.contents.add(BookmarkItem.of(-60, item.copy()));
        }
        for (Box box : linked.values()) remember(box);
    }

    void remember(Box box) {
        box.observedReport = BaseLink.INSTANCE.generation;
        memory.remove(box.key());
        memory.put(box.key(), box);
        while (memory.size() > MAX) memory.remove(memory.keySet().iterator().next());
    }

    boolean refreshBarrels() {
        return !BaseLink.INSTANCE.full
                && TRACK.on
                && SEARCH.on
                && mc.theWorld != null
                && mc.thePlayer != null
                && barrels.scan(this);
    }

    boolean tick() {
        boolean changed =
                !BaseLink.INSTANCE.full && Client.tick % 5 == 0 && SEARCH.on && holo.observe(this);
        if (Client.tick % 10 == 0
                && SEARCH.on
                && (Client.plan != null || mc.currentScreen instanceof BaseScreen)
                && VISIBLE.on
                && (Client.plan == null
                        || !Client.plan.complete
                        || nearby.focus != null
                        || mc.currentScreen instanceof BaseScreen)) changed |= refreshBarrels();
        if (Client.tick % 20 == 0) {
            changed |=
                    memory.values()
                            .removeIf(
                                    b ->
                                            Client.tick - b.stamp > (b.chest ? TTL : 200)
                                                    || mc.theWorld.blockExists(b.x, b.y, b.z)
                                                            && (mc.theWorld.getBlock(b.x, b.y, b.z)
                                                                            != b.block
                                                                    || mc.theWorld.getBlock(
                                                                                    b.x2, b.y, b.z2)
                                                                            != b.block));
        }
        if (candidate != null && Client.tick - candidate.stamp > 50) candidate = null;
        Container c = mc.thePlayer.openContainer;
        if (c == mc.thePlayer.inventoryContainer
                || c == null
                || !(mc.currentScreen instanceof GuiContainer)) {
            if (current != null && !current.chest) {
                current.hintOnly = true;
                changed = true;
            }
            current = null;
            open = null;
            return changed;
        }
        if (c != open) {
            if (current != null && !current.chest) {
                current.hintOnly = true;
                changed = true;
            }
            bind(c);
        }
        if (current == null || (current.chest && Client.tick - firstTick < 2)) return changed;
        return readSlots(c, current, mc.thePlayer.inventory) || changed;
    }

    private void bind(Container c) {
        Box clicked = candidate;
        candidate = null;
        watch(
                c,
                clicked != null && Client.tick - clicked.stamp <= 50 && clicked.distance() <= 100
                        ? clicked
                        : null);
    }

    void watch(Container c, Box clicked) {
        open = c;
        current = null;
        if (clicked == null) return;
        if (!StorageSlots.supported(c)) return;
        if (clicked.chest
                && !(c instanceof ContainerChest)
                && !c.getClass().getName().toLowerCase(Locale.ROOT).contains("chest")) return;
        current = clicked;
        firstTick = Client.tick;
        if (c instanceof ContainerChest) {
            IInventory inv = ((ContainerChest) c).getLowerChestInventory();
            if (inv.hasCustomInventoryName()) current.name = inv.getInventoryName();
            else if (inv.getSizeInventory() == 54) current.name = Lang.t("storage.large_chest");
        }
    }

    // At GuiOpenEvent the player may already point at their own inventory. The
    // outgoing GUI still owns the chest slots, including the last shift-click.
    boolean closing(Container c, IInventory playerInventory) {
        if (c != open && open == null && candidate != null) bind(c);
        if (c != open || current == null) return false;
        readSlots(c, current, playerInventory);
        if (Client.plan != null) Client.plan.machines.close();
        if (!current.chest) current.hintOnly = true;
        current = null;
        open = null;
        return true;
    }

    boolean readSlots(Container c, Box box, IInventory playerInventory) {
        List<ItemStack> seen = new ArrayList<>();
        for (Object o : c.inventorySlots) {
            Slot s = (Slot) o;
            if (!StorageSlots.real(s, playerInventory)) continue;
            if (c instanceof ContainerChest
                    && s.inventory != ((ContainerChest) c).getLowerChestInventory()) continue;
            seen.add(StorageSlots.read(s));
        }
        boolean transferred =
                Client.plan != null
                        && playerInventory instanceof InventoryPlayer
                        && Client.plan.machines.observe(
                                box, (InventoryPlayer) playerInventory, seen);
        if (seen.isEmpty() && (box.chest || box.prev == null)) return transferred;
        box.stamp = Client.tick;
        if (box.prev != null && seen.size() == box.prev.length) {
            int i = 0;
            while (i < seen.size() && ItemStack.areItemStacksEqual(seen.get(i), box.prev[i])) i++;
            if (i == seen.size()) return transferred;
        }
        snapshot(box, seen);
        return true;
    }

    boolean hologram(Box box, ItemStack[] slots) {
        if (box.barrel) return false;
        Box known = memory.get(box.key());
        if (known != null && !known.hologram && Client.tick - known.stamp < 40) return false;
        box.hologram = true;
        box.hintOnly = !box.chest;
        if (box.x != box.x2 || box.z != box.z2) box.name = Lang.t("storage.large_chest");
        snapshot(box, Arrays.asList(slots));
        return true;
    }

    private void snapshot(Box box, List<ItemStack> seen) {
        box.stamp = Client.tick;
        box.prev = new ItemStack[seen.size()];
        box.contents.clear();
        Map<String, ItemStack> combined = new LinkedHashMap<>();
        for (int i = 0; i < seen.size(); i++) {
            ItemStack s = seen.get(i);
            if (s == null || s.getItem() == null || s.stackSize <= 0) continue;
            box.prev[i] = s.copy();
            if (!SteelTools.usable(s)) continue;
            String k = Plan.key(s);
            if (combined.containsKey(k)) combined.get(k).stackSize += s.stackSize;
            else combined.put(k, s.copy());
        }
        for (ItemStack item : combined.values()) box.contents.add(BookmarkItem.of(-60, item));
        remember(box);
    }

    void assign(Plan p) {
        clearAssignments();
        for (Plan.Need n : p.needs) {
            n.located = 0;
            n.inStation = Client.station == null ? 0 : Client.station.inChest(n.item);
        }
        if (!TRACK.on || !SEARCH.on) return;
        Set<String> keys = new HashSet<>();
        if (BaseLink.INSTANCE.full)
            for (Plan.Need need : p.needs)
                if (need.free() > 0) keys.addAll(need.item.permutations.keySet());
        List<Box> boxes = new ArrayList<>(matching(keys).values());
        boxes.removeIf(box -> box.hintOnly || attached(box) || Settings.isLoot(box));
        // Never offer a machine's reserved inputs as stock for a second operation.
        boxes.replaceAll(box -> p.machines.unreserved(box));
        boxes.sort(Comparator.comparingDouble(Box::distance));
        // Reserve actual stacks across all ingredient permutations, never duplicate a pickup.
        List<Plan.Need> needs = new ArrayList<>(p.needs);
        needs.sort(Comparator.comparingInt(n -> n.item.permutations.size()));
        if (MOST_STOCK.on) reserveLargest(boxes, needs);
        else
            for (Box b : boxes) {
                for (BookmarkItem s : b.contents) {
                    long balance = s.getStackSize();
                    for (Plan.Need n : needs) {
                        if (balance <= 0) break;
                        if (n.free() <= 0 || !s.containsItems(n.item)) continue;
                        long take = View.take(n.free(), balance);
                        if (!n.hidden) b.add(s.itemStack, take);
                        balance -= take;
                        n.located += take;
                    }
                }
            }
        for (Box b : boxes) if (!b.take.isEmpty()) active.add(b);
        step = p.current();
        if (p.lootPickup != null) {
            step = p.lootPickup;
            for (Box box : p.lootPlaces) {
                Box shown = box.location();
                shown.take.addAll(box.take);
                shown.contents.addAll(box.contents);
                active.add(shown);
            }
        }
        nearby.plan(p);
        refreshSearch();
    }

    // Rank independently for each requested item. A box full of unrelated materials
    // must not outrank a smaller box with more of the requested ingredient.
    static void reserveLargest(List<Box> boxes, List<Plan.Need> needs) {
        Map<BookmarkItem, Long> used = new IdentityHashMap<>();
        Map<Box, Long> stock = new IdentityHashMap<>();
        List<Box> order = new ArrayList<>();
        for (Plan.Need n : needs) {
            if (n.free() <= 0) continue;
            order.clear();
            stock.clear();
            for (Box b : boxes) {
                long total = 0;
                for (BookmarkItem s : b.contents)
                    if (s.containsItems(n.item))
                        total += s.getStackSize() - used.getOrDefault(s, 0L);
                if (total > 0) {
                    order.add(b);
                    stock.put(b, total);
                }
            }
            // Stable ties retain the original nearest-first order.
            order.sort(Comparator.comparingLong((Box b) -> stock.get(b)).reversed());
            for (Box b : order) {
                if (n.free() <= 0) break;
                for (BookmarkItem s : b.contents) {
                    if (n.free() <= 0) break;
                    if (!s.containsItems(n.item)) continue;
                    long reserved = used.getOrDefault(s, 0L);
                    long take = View.take(n.free(), s.getStackSize() - reserved);
                    if (take == 0) continue;
                    if (!n.hidden) b.add(s.itemStack, take);
                    used.put(s, reserved + take);
                    n.located += take;
                }
            }
        }
    }

    void refreshSearch() {
        // Presence-only hits can change without altering stock or reservations.
        for (Box box : active) box.take.removeIf(a -> a.count == 0);
        active.removeIf(b -> b.take.isEmpty());
        Set<String> keys = new HashSet<>(nearby.wanted.keySet());
        if (nearby.focus != null) keys.addAll(nearby.focus.items.keySet());
        nearby.append(
                active,
                matching(keys),
                pos -> {
                    Box box = locate(pos.chunkPosX, pos.chunkPosY, pos.chunkPosZ);
                    return nearSpawner(box) ? null : box;
                });
        demand.update(step, active);
    }
}
