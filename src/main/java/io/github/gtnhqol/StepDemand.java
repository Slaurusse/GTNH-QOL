package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;

import java.util.*;
import java.util.function.ToDoubleFunction;

/** The HUD's first unfinished task. Never change stock or FindIt hits to filter a view. */
final class StepDemand {
    static final class Part {
        final BookmarkItem item;
        final long missing, located;
        final boolean output;

        Part(BookmarkItem item, long missing, long located, boolean output) {
            this.item = item;
            this.missing = missing;
            this.located = Math.min(missing, located);
            this.output = output;
        }
    }

    static List<Part> parts(Plan.Step step) {
        if (step == null || step.workbench || step.waitingForOutput() || step.remaining() == 0)
            return Collections.emptyList();
        List<Part> result = new ArrayList<>();
        result.add(new Part(step.output, step.remaining(), step.toCollect(), true));
        // Smart mode already lists missing materials as separate HUD steps.
        // In the full operation list, include only inputs of this operation.
        if (step.material == null && !Settings.Flag.SMART.on && step.toCollect() == 0) {
            step.shortages.forEach(
                    (need, count) -> {
                        if (!need.hidden && count > 0)
                            result.add(new Part(need.item, count, need.located, false));
                    });
        }
        return result;
    }

    final List<Storage.Box> boxes = new ArrayList<>();
    private final Map<Storage.Box, Integer> ranks = new IdentityHashMap<>();

    void clear() {
        boxes.clear();
        ranks.clear();
    }

    void update(Plan.Step step, List<Storage.Box> active) {
        clear();
        List<Part> parts = parts(step);
        if (parts.isEmpty() && Settings.loot.isEmpty()) return;
        long[] remaining = new long[parts.size()];
        for (int i = 0; i < parts.size(); i++) remaining[i] = parts.get(i).located;
        // Exact reservations are already in pickup order. A presence-only result
        // is useful for navigation, but never satisfies a quantity.
        for (Storage.Box box : active) {
            // Loot is already part of project stock. Its current recipe card is
            // visible even for a folded bench step, but is never an automatic stop.
            boolean loot = Settings.isLoot(box);
            if (loot && box.take.stream().anyMatch(p -> p.count > 0)) {
                boxes.add(box);
                continue;
            }
            if (parts.isEmpty()) continue;
            Storage.Box shown = null;
            int rank = Integer.MAX_VALUE;
            for (Storage.Pickup pickup : box.take) {
                long rest = pickup.count;
                BookmarkItem stack = null;
                for (int i = 0; i < parts.size(); i++) {
                    Part part = parts.get(i);
                    boolean hint = pickup.count == 0;
                    if (hint ? part.missing <= part.located : remaining[i] <= 0) continue;
                    if (!Plan.same(part.item.itemStack, pickup.stack)) {
                        if (hint) continue;
                        if (stack == null) stack = BookmarkItem.of(-60, pickup.stack);
                        if (!stack.containsItems(part.item)) continue;
                    }
                    long count = Math.min(remaining[i], rest);
                    if (shown == null) shown = box.location();
                    shown.add(pickup.stack, count);
                    rank = Math.min(rank, (part.output ? 0 : 2) + (hint ? 1 : 0));
                    remaining[i] -= count;
                    rest -= count;
                    if (rest == 0) break;
                }
            }
            if (shown != null) {
                boxes.add(shown);
                if (!loot) ranks.put(shown, rank);
                if (Settings.Flag.MOST_STOCK.on)
                    for (BookmarkItem item : box.contents)
                        for (Storage.Pickup pick : shown.take)
                            if (pick.count > 0 && Plan.same(item.itemStack, pick.stack)) {
                                shown.matchingStock += item.getStackSize();
                                break;
                            }
            }
        }
    }

    Storage.Box nearest(ToDoubleFunction<Storage.Box> distance) {
        Storage.Box best = null;
        int bestRank = Integer.MAX_VALUE;
        double closest = Double.POSITIVE_INFINITY;
        for (Storage.Box box : boxes) {
            Integer rank = ranks.get(box);
            if (rank == null || rank > bestRank) continue;
            double d = distance.applyAsDouble(box);
            int stock =
                    Settings.Flag.MOST_STOCK.on && best != null
                            ? Long.compare(box.matchingStock, best.matchingStock)
                            : 0;
            if (Double.isFinite(d) && (rank < bestRank || stock > 0 || stock == 0 && d < closest)) {
                best = box;
                closest = d;
                bestRank = rank;
            }
        }
        return best;
    }
}
