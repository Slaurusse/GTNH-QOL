package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;

import java.util.*;

/** Inputs already delivered for a particular operation. Never grant a finished output. */
final class MachineLoads {
    private static final int TIMEOUT = 20 * 60 * 30;

    private static final class Feed {
        final ItemStack stack;
        final long once;
        long count, awaiting, lastVisible, surplus;
        int deadline;

        Feed(ItemStack item, long perRun) {
            stack = item.copy();
            once = perRun;
        }
    }

    private static final class Load {
        final Storage.Box box;
        final RecipeId recipe;
        final List<Feed> items = new ArrayList<>();
        long runs;
        int stamp;

        Load(Storage.Box source, Plan.Step step) {
            box = source.location();
            recipe = step.id;
            runs = step.runs;
            stamp = Client.tick;
        }
    }

    private final List<Load> loads = new ArrayList<>();
    private Storage.Box opened;
    private Plan.Step operation;
    private ItemStack[] previous;

    void clear() {
        loads.clear();
        close();
    }

    void close() {
        for (Load load : loads) for (Feed feed : load.items) feed.awaiting = 0;
        opened = null;
        operation = null;
        previous = null;
    }

    private static ItemStack[] carried(InventoryPlayer player) {
        // Moving a stack onto the cursor isn't a deposit.
        ItemStack[] copy = Arrays.copyOf(player.mainInventory, player.mainInventory.length + 1);
        copy[copy.length - 1] = player.getItemStack();
        return copy;
    }

    void open(Plan plan, Storage.Box box, InventoryPlayer player) {
        close();
        if (box == null || box.chest || box.barrel || plan.complete || Settings.isLoot(box)) return;
        Plan.Step step = plan.current();
        if (step == null || !WorkRoute.accepts(box, step)) {
            step = null;
            // Going back for spare inputs can happen after the HUD changed to a different step.
            for (Load load : loads) {
                if (!load.box.key().equals(box.key())) continue;
                for (Plan.Step candidate : plan.sequence)
                    if (load.recipe.equals(candidate.id) && WorkRoute.accepts(box, candidate)) {
                        if (step != null) return;
                        step = candidate;
                    }
            }
        }
        if (step == null) {
            for (Plan.Step candidate : plan.sequence) {
                if (!WorkRoute.accepts(box, candidate)) continue;
                if (step != null) return; // Several possible recipes, no explicit choice.
                step = candidate;
            }
        }
        if (step != null) begin(box, step, carried(player));
    }

    void begin(Storage.Box box, Plan.Step step, ItemStack[] inventory) {
        opened = box;
        operation = step;
        remember(inventory);
    }

    private void remember(ItemStack[] inventory) {
        previous = new ItemStack[inventory.length];
        for (int i = 0; i < inventory.length; i++)
            if (inventory[i] != null) previous[i] = inventory[i].copy();
    }

    boolean observe(Storage.Box box, InventoryPlayer player, List<ItemStack> slots) {
        return opened == box && observe(carried(player), slots);
    }

    private static long count(Iterable<ItemStack> items, ItemStack target) {
        long total = 0;
        for (ItemStack s : items)
            if (s != null && s.stackSize > 0 && Plan.same(target, s)) total += s.stackSize;
        return total;
    }

    boolean observe(ItemStack[] inventory, List<ItemStack> slots) {
        if (previous == null || operation == null) return false;
        boolean changed = false;
        // The player slots and machine slots can arrive in separate packets.
        // Only a recent matching transfer may claim the later slot update.
        for (Load job : loads) {
            if (!job.recipe.equals(operation.id) || !job.box.key().equals(opened.key())) continue;
            for (Feed feed : job.items) {
                if (feed.awaiting == 0) continue;
                if (Client.tick > feed.deadline) feed.awaiting = 0;
                else changed |= confirm(feed, count(slots, feed.stack));
            }
        }
        // Compare only slots that actually moved. Summing their differences cancels
        // swaps with the cursor, hotbar changes and inventory sorting.
        List<ItemStack> before = new ArrayList<>(), after = new ArrayList<>();
        for (int i = 0; i < Math.max(inventory.length, previous.length); i++) {
            ItemStack old = i < previous.length ? previous[i] : null;
            ItemStack now = i < inventory.length ? inventory[i] : null;
            if (ItemStack.areItemStacksEqual(old, now)) continue;
            if (old != null) before.add(old);
            if (now != null) after.add(now);
        }
        if (!before.isEmpty() || !after.isEmpty()) remember(inventory);
        Set<String> seen = new HashSet<>();
        for (ItemStack stack : concat(before, after)) {
            if (stack == null || !seen.add(Plan.key(stack))) continue;
            long delta = count(before, stack) - count(after, stack);
            if (delta == 0) continue;
            for (BookmarkItem ingredient : operation.inputs) {
                ItemStack chosen = operation.icon(ingredient);
                if (HudInputs.reused(ingredient, chosen)
                        || !BookmarkItem.of(-50, stack).containsItems(ingredient)) continue;
                long once = ingredient.getStackSize(ingredient.getAmount(1, stack));
                if (once <= 0) continue;
                // GT may have consumed the first batch before the first slot sync.
                long visible = count(slots, stack);
                changed |= move(stack, once, delta, visible);
                break;
            }
        }
        // Later a top-up can arrive after more than one batch has been consumed.
        // Keep the previous slot level, so already processed inputs do not cap a new transfer.
        for (Load job : loads) {
            if (!job.recipe.equals(operation.id) || !job.box.key().equals(opened.key())) continue;
            for (Feed feed : job.items) feed.lastVisible = count(slots, feed.stack);
        }
        return changed;
    }

    private static List<ItemStack> concat(List<ItemStack> first, List<ItemStack> second) {
        List<ItemStack> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    private boolean move(ItemStack stack, long once, long delta, long visible) {
        Load job = null;
        for (Load load : loads)
            if (load.recipe.equals(operation.id) && load.box.key().equals(opened.key())) job = load;
        if (job == null) {
            if (delta < 0) return false;
            job = new Load(opened, operation);
            loads.add(job);
        }
        Feed feed = null;
        for (Feed f : job.items) if (Plan.same(stack, f.stack)) feed = f;
        if (feed == null) {
            if (delta < 0) return false;
            feed = new Feed(stack, once);
            job.items.add(feed);
        }
        job.stamp = Client.tick;
        if (delta < 0) {
            // Taking back an extra stack must not cancel the stack left in the machine.
            long returned = Math.min(-delta, feed.surplus);
            feed.surplus -= returned;
            delta += returned;
            long before = feed.count;
            feed.count = Math.max(0, before + Math.min(0, delta + feed.awaiting));
            feed.awaiting = Math.max(0, feed.awaiting + delta);
            return before != feed.count || returned > 0;
        }
        long room = job.runs * once;
        for (Load other : loads)
            if (other.recipe.equals(job.recipe))
                for (Feed used : other.items) if (Plan.same(stack, used.stack)) room -= used.count;
        long excess = Math.max(0, feed.awaiting + delta - Math.max(0, room));
        feed.surplus += excess;
        feed.awaiting = Math.max(0, Math.min(room, feed.awaiting + delta));
        feed.deadline = Client.tick + 20;
        return confirm(feed, visible) || excess > 0;
    }

    private static boolean confirm(Feed feed, long visible) {
        long processed = Math.max(feed.once, feed.count - feed.lastVisible);
        long received = Math.min(feed.awaiting, visible + processed - feed.count);
        if (received <= 0) return false;
        feed.count += received;
        feed.awaiting -= received;
        return true;
    }

    boolean expire() {
        return loads.removeIf(load -> Client.tick - load.stamp >= TIMEOUT);
    }

    Storage.Box destination(Plan.Step step) {
        if (step == null || step.loadedRuns == 0) return null;
        Storage.Box best = null;
        for (Load load : loads) {
            Storage.Box b = load.box;
            if (!load.recipe.equals(step.id) || Settings.ignored(b) || Settings.machineIgnored(b))
                continue;
            if (best == null || b.distance() < best.distance()) best = b;
        }
        return best;
    }

    boolean reserved(Storage.Box box, ItemStack stack) {
        for (Load job : loads)
            if (job.box.key().equals(box.key()))
                for (Feed f : job.items) if (f.count > 0 && Plan.same(stack, f.stack)) return true;
        return false;
    }

    Storage.Box unreserved(Storage.Box box) {
        if (loads.isEmpty() || box.contents.isEmpty()) return box;
        // A report may list several slots of the same item. Subtract the reservation
        // exactly once across them and expose the remainder only as a physical pickup.
        Map<String, Long> held = null;
        for (Load job : loads) {
            if (!job.box.key().equals(box.key())) continue;
            for (Feed f : job.items) {
                if (f.count <= 0) continue;
                if (held == null) held = new HashMap<>();
                held.merge(Plan.key(f.stack), f.count, Long::sum);
            }
        }
        if (held == null) return box;
        Storage.Box filtered = box.location();
        for (BookmarkItem item : box.contents) {
            String key = Plan.key(item.itemStack);
            long reserved = held.getOrDefault(key, 0L);
            if (reserved == 0) {
                filtered.contents.add(item);
                continue;
            }
            long amount = item.getStackSize();
            held.put(key, Math.max(0, reserved - amount));
            if (amount > reserved) {
                ItemStack rest = item.itemStack.copy();
                rest.stackSize = (int) Math.min(Integer.MAX_VALUE, amount - reserved);
                filtered.contents.add(BookmarkItem.of(-60, rest));
            }
        }
        return filtered;
    }

    void addTo(List<ItemStack> stock) {
        for (Load job : loads)
            for (Feed f : job.items)
                if (f.count > 0) {
                    ItemStack s = f.stack.copy();
                    s.stackSize = (int) Math.min(Integer.MAX_VALUE, f.count);
                    stock.add(s);
                }
    }

    // As results appear in real inventory or storage, retire the corresponding inputs.
    // A decrease is shared by all machines doing the same recipe, never charged twice.
    boolean reconcile(Plan plan) {
        if (loads.isEmpty()) return false;
        boolean changed = false;
        Map<RecipeId, Plan.Step> current = new HashMap<>();
        for (Plan.Step step : plan.steps) current.put(step.id, step);
        Map<RecipeId, Long> retired = new HashMap<>();
        for (Load job : loads) {
            Plan.Step step = current.get(job.recipe);
            long runs = step == null ? 0 : step.runs;
            long done = retired.computeIfAbsent(job.recipe, k -> Math.max(0, job.runs - runs));
            long used = 0;
            for (Feed feed : job.items) {
                long batches = Math.min(done, (feed.count + feed.once - 1) / feed.once);
                used = Math.max(used, batches);
                long keep =
                        Math.min(runs * feed.once, Math.max(0, feed.count - batches * feed.once));
                changed |= keep != feed.count;
                feed.count = keep;
                feed.awaiting = Math.min(feed.awaiting, runs * feed.once - keep);
            }
            retired.put(job.recipe, done - used);
            job.runs = runs;
            job.items.removeIf(f -> f.count == 0);
            if (step == null) continue;
            for (Feed f : job.items)
                for (BookmarkItem input : step.inputs)
                    if (BookmarkItem.of(-50, f.stack).containsItems(input)) {
                        step.loaded.merge(input, f.count, Long::sum);
                        break;
                    }
        }
        loads.removeIf(job -> job.items.isEmpty());
        for (Plan.Step step : plan.steps)
            if (!step.loaded.isEmpty()) {
                long batches = step.runs;
                for (BookmarkItem input : step.inputs) {
                    if (HudInputs.reused(input, step.icon(input))) continue;
                    long once = input.getStackSize(input.getAmount(1, step.icon(input)));
                    if (once > 0)
                        batches = Math.min(batches, step.loaded.getOrDefault(input, 0L) / once);
                }
                step.loadedRuns = batches;
            }
        return changed;
    }
}
