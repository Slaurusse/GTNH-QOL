package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;

import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.world.ChunkPosition;

import java.util.*;
import java.util.function.Function;

/** An explicit HUD selection, separate from the plan's background search and stock. */
final class HudSearch {
    final Map<String, ItemStack> items = new LinkedHashMap<>();
    final Map<String, FindItBridge.Search> answers = new LinkedHashMap<>();
    final List<Storage.Box> boxes = new ArrayList<>();
    final String label;
    int until;
    boolean aimed, localOnly;
    int failures;

    HudSearch(String label, List<ItemStack> stacks) {
        this.label = label;
        for (ItemStack item : stacks)
            if (item != null) items.putIfAbsent(Plan.key(item), item.copy());
    }

    String next() {
        if (localOnly) return null;
        for (String k : items.keySet()) if (!answers.containsKey(k)) return k;
        return null;
    }

    // Time spent in an inventory, chat or another mod's menu shouldn't expire a HUD selection.
    void pause() {
        if (until > 0) until++;
    }

    void accept(String key, FindItBridge.Search reply, int now) {
        if (!items.containsKey(key) || answers.containsKey(key)) return;
        answers.put(key, reply);
        if (reply.result == null) failures++;
        if (next() == null) until = now + 160;
    }

    String status() {
        if (localOnly)
            return (Lang.t("hud_search.remembered") + " ") + boxes.size() + " · " + label;
        if (next() != null)
            return (Lang.t("hud_search.searching") + " ")
                    + answers.size()
                    + "/"
                    + items.size()
                    + " · "
                    + label;
        if (boxes.isEmpty())
            return (failures > 0
                            ? (Lang.t("hud_search.no_response") + " ")
                            : (Lang.t("hud_search.not_found") + " "))
                    + label;
        return (Lang.t("hud_search.locations_found") + " ") + boxes.size() + " · " + label;
    }

    void collect(Map<String, Storage.Box> memory, Function<ChunkPosition, Storage.Box> lookup) {
        Map<String, Storage.Box> found = new LinkedHashMap<>();
        for (Storage.Box box : memory.values()) {
            if ((box.chest && !localOnly) || Storage.attached(box)) continue;
            for (codechicken.nei.bookmark.BookmarkItem item : box.contents) {
                String key = Plan.key(item.itemStack);
                ItemStack requested = items.get(key);
                if (requested != null && Nearby.current(box, answers.get(key)))
                    hint(found, box, requested);
            }
        }
        for (FindItBridge.Search query : answers.values()) {
            if (query.result == null) continue;
            for (ChunkPosition pos : query.result) {
                Storage.Box b = lookup.apply(pos);
                if (b == null || Settings.ignored(b)) continue;
                String id = b.key();
                Storage.Box known = memory.get(id);
                if (known != null
                        && known.stamp >= query.sent
                        && known.contents.stream()
                                .noneMatch(i -> Plan.same(i.itemStack, query.stack))) continue;
                b.stamp = query.sent;
                hint(found, b, query.stack);
            }
        }
        boxes.clear();
        boxes.addAll(found.values());
        for (Storage.Box box : boxes) {
            Storage.Box known = memory.get(box.key());
            if (known == null || known.hintOnly) continue;
            for (codechicken.nei.bookmark.BookmarkItem item : known.contents)
                if (items.containsKey(Plan.key(item.itemStack)))
                    box.matchingStock += item.getStackSize();
        }
        boxes.sort(
                Comparator.comparingLong(
                                (Storage.Box b) ->
                                        Settings.Flag.MOST_STOCK.on ? b.matchingStock : 0L)
                        .reversed()
                        .thenComparingDouble(Storage.Box::distance));
        if (boxes.size() > Storage.MAX) boxes.subList(Storage.MAX, boxes.size()).clear();
    }

    // Apply the display limit only after ranking all matching locations.
    private static void hint(Map<String, Storage.Box> found, Storage.Box box, ItemStack stack) {
        found.computeIfAbsent(box.key(), k -> box.location()).add(stack, 0);
    }

    Storage.Box preferred(java.util.function.ToDoubleFunction<Storage.Box> distance) {
        Storage.Box best = null;
        double closest = Double.POSITIVE_INFINITY;
        for (Storage.Box b : boxes) {
            double d = distance.applyAsDouble(b);
            if (!Double.isFinite(d)) continue;
            int order =
                    Settings.Flag.MOST_STOCK.on && best != null
                            ? Long.compare(b.matchingStock, best.matchingStock)
                            : 0;
            if (order > 0 || order == 0 && d < closest) {
                best = b;
                closest = d;
            }
        }
        return best;
    }

    void aim() {
        if (aimed || boxes.isEmpty() || !Client.visible()) return;
        Storage.Box chosen = preferred(Storage.Box::distance);
        if (chosen == null) return;
        aimed = true;
        List<ChunkPosition> targets = new ArrayList<>();
        targets.add(new ChunkPosition(chosen.x, chosen.y, chosen.z));
        if (chosen.x2 != chosen.x || chosen.z2 != chosen.z)
            targets.add(new ChunkPosition(chosen.x2, chosen.y, chosen.z2));
        try {
            Class.forName("com.gtnh.findit.util.ClientFinderHelperUtils")
                    .getMethod("rotateViewHelper", EntityClientPlayerMP.class, List.class)
                    .invoke(null, mc.thePlayer, targets);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            Client.LOG.warn("FindIt view rotation unavailable", error);
        }
    }
}
