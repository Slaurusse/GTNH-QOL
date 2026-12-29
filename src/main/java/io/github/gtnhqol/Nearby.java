package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Settings.Flag.*;

import net.minecraft.item.ItemStack;
import net.minecraft.world.ChunkPosition;

import java.util.*;

/** One pass over unmet demand. Never put approximate FindIt results into inventory math. */
final class Nearby {
    final Map<String, ItemStack> wanted = new LinkedHashMap<>();
    final Map<String, FindItBridge.Search> checked = new HashMap<>();
    private final Set<String> repeatKeys = new HashSet<>();
    private final Map<String, Integer> retryAfter = new HashMap<>();
    private final Set<String> changing = new HashSet<>();
    private FindItBridge.Search pending;
    HudSearch focus;
    private String pendingKey;
    private Plan owner;
    private int failures, penalty, repeatTotal;
    private long nextTick;
    private double x, y, z;

    static boolean allowed() {
        return ENABLED.on
                && TRACK.on
                && SEARCH.on
                && VISIBLE.on
                && (CARDS.on || OUTLINE.on || ROUTE.on);
    }

    boolean running() {
        return !BaseLink.INSTANCE.full
                && (!repeatKeys.isEmpty() || (AUTOSEARCH.on && checked.size() < wanted.size()));
    }

    void clear() {
        focus = null;
        checked.clear();
        changing.clear();
        wanted.clear();
        repeatKeys.clear();
        retryAfter.clear();
        pending = null;
        pendingKey = null;
        owner = null;
        failures = repeatTotal = penalty = 0;
        // Don't shorten the interval after the last actual request.
    }

    void collect(Plan p) {
        wanted.clear();
        Plan.Step current = p.lootPickup != null ? p.lootPickup : p.current();
        if (current == null) return;
        if (STEP_SEARCH.on) {
            for (StepDemand.Part part : StepDemand.parts(current))
                if (part.missing > part.located) add(part.item.itemStack);
            return;
        }
        // Queue each operation next to its raw inputs instead of searching every
        // intermediate in a large chain before looking for the next missing material.
        for (int i = 0; i < p.tasks.size(); i++) {
            Plan.Step step = p.tasks.get((p.currentIndex + i) % p.tasks.size());
            if (step.material != null) {
                if (step.material.free() > 0) add(step.output.itemStack);
                continue;
            }
            if (SMART.on && Recipes.grid(step.id)) continue;
            if (step.runs <= 0 || step.waitingForOutput()) continue;
            if ((step == current || !p.targets.containsKey(step.id))
                    && step.remaining() > step.pickup) add(step.output.itemStack);
            for (Plan.Need need : step.materials)
                if (!need.hidden && need.free() > 0) add(need.item.itemStack);
        }
        for (Plan.Need need : p.needs)
            if (!need.hidden && need.free() > 0) add(need.item.itemStack);
    }

    private void add(ItemStack stack) {
        wanted.putIfAbsent(Plan.key(stack), stack);
    }

    void plan(Plan p) {
        if (!allowed() || (p.complete && focus == null)) {
            clear();
            return;
        }
        if (owner != p) {
            clear();
            owner = p;
        }
        collect(p);
        checked.keySet().retainAll(wanted.keySet());
        repeatKeys.retainAll(wanted.keySet());
        retryAfter.keySet().retainAll(wanted.keySet());
    }

    int repeat() {
        focus = null;
        // Keep old hits visible until the corresponding new reply arrives.
        repeatKeys.clear();
        repeatKeys.addAll(wanted.keySet());
        retryAfter.clear();
        failures = 0;
        return repeatTotal = repeatKeys.size();
    }

    void select(Plan p, HudSearch selection) {
        if (owner != p) {
            clear();
            owner = p;
        }
        focus = selection;
    }

    boolean tick(Plan p) {
        if (!allowed() || owner != p) return false;
        int now = Client.tick;
        if (focus != null && focus.until > 0 && now >= focus.until) focus = null;
        if (BaseLink.INSTANCE.full) return false;
        boolean refresh = receive(now);
        boolean clicked = focus != null && focus.next() != null;
        if (pending != null
                || (!clicked
                        && (p.complete
                                || wanted.isEmpty()
                                || (!AUTOSEARCH.on && repeatKeys.isEmpty())))
                || now < nextTick
                || !Client.visible()
                || (!mc.inGameHasFocus && !(mc.currentScreen instanceof HudCursor))
                || mc.thePlayer.isDead
                || !mc.thePlayer.isEntityAlive()) return refresh;
        FindItBridge bridge = FindItBridge.connect();
        if (bridge == null) return refresh;
        x = mc.thePlayer.posX;
        y = mc.thePlayer.posY;
        z = mc.thePlayer.posZ;
        dispatch(bridge, now);
        return refresh;
    }

    boolean receive(int now) {
        if (pending == null) return false;
        boolean changed = false;
        if (pending.result != null) {
            if (wanted.containsKey(pendingKey)) {
                checked.put(pendingKey, pending);
                repeatKeys.remove(pendingKey);
                retryAfter.remove(pendingKey);
                changed = true;
            }
            if (failures == 0 && penalty > 0) penalty--;
            failures = 0;
        } else if (!pending.cancelled) {
            if (System.nanoTime() < pending.deadline) return false;
            // Do not block the rest of the queue on a missed reply. Slow down for lagging servers.
            penalty = Math.min(40, penalty + 4);
            failures = Math.min(6, failures + 1);
            if (wanted.containsKey(pendingKey)) {
                retryAfter.put(pendingKey, now + Math.min(600, 10 << failures));
                repeatKeys.remove(pendingKey);
            }
            if (failures > 1) nextTick = Math.max(nextTick, now + Math.min(600, 5 << failures));
        }
        if (!pending.cancelled && focus != null && focus.items.containsKey(pendingKey)) {
            focus.accept(pendingKey, pending, now);
            changed = true;
        }
        pending = null;
        pendingKey = null;
        return changed;
    }

    String nextKey(int now, double px, double py, double pz) {
        String stale = null;
        int oldest = Integer.MAX_VALUE;
        boolean manual = !repeatKeys.isEmpty();
        String first = wanted.isEmpty() ? null : wanted.keySet().iterator().next();
        for (String key : wanted.keySet()) {
            if (manual && !repeatKeys.contains(key) || retryAfter.getOrDefault(key, 0) > now)
                continue;
            FindItBridge.Search seen = checked.get(key);
            if (manual || seen == null) return key;
            // Moving within the base no longer restarts the entire queue.
            // Refresh old positions only after new items have had a turn.
            double dx = px - seen.x, dy = py - seen.y, dz = pz - seen.z;
            // Machine outputs can finish or be moved by pipes while we stand still.
            int age = key.equals(first) || changing.contains(key) ? 160 : 1200;
            if (seen.sent < oldest
                    && (now - seen.sent >= age || dx * dx + dy * dy + dz * dz >= 64)) {
                stale = key;
                oldest = seen.sent;
            }
        }
        return stale;
    }

    void dispatch(FindItBridge bridge, int now) {
        if (now < nextTick || pending != null) return;
        String selection = focus == null ? null : focus.next();
        String next = selection != null ? selection : nextKey(now, x, y, z);
        if (next == null) return;
        ItemStack item = selection != null ? focus.items.get(next) : wanted.get(next);
        FindItBridge.Search search = new FindItBridge.Search(item, now, x, y, z);
        if (bridge.send(search)) {
            pendingKey = next;
            pending = search;
            nextTick = (long) now + bridge.delay + penalty;
        }
    }

    String status() {
        if (BaseLink.INSTANCE.full) return BaseLink.INSTANCE.detail();
        if (!allowed()) return Lang.t("nearby.search_paused");
        if (!FindItBridge.supported()) return Lang.t("nearby.findit_unavailable_on_this_server");
        if (wanted.isEmpty()) return Lang.t("nearby.no_items_to_search_for");
        if (failures > 0) return Lang.t("nearby.findit_missed_server_response");
        if (!repeatKeys.isEmpty())
            return (Lang.t("client.searching_again") + " ")
                    + (repeatTotal - repeatKeys.size())
                    + "/"
                    + repeatTotal;
        if (!AUTOSEARCH.on) return Lang.t("nearby.auto_search_disabled");
        return (Lang.t("nearby.findit_checked") + " ") + checked.size() + "/" + wanted.size();
    }

    void append(
            List<Storage.Box> active,
            Map<String, Storage.Box> memory,
            java.util.function.Function<ChunkPosition, Storage.Box> lookup) {
        if (focus != null) focus.collect(memory, lookup);
        if (BaseLink.INSTANCE.full && wanted.isEmpty()) return;
        changing.clear();
        Map<String, Storage.Box> cards = new LinkedHashMap<>();
        for (Storage.Box box : active) cards.put(box.key(), box);
        for (Storage.Box box : memory.values()) {
            if ((!BaseLink.INSTANCE.full && !box.hintOnly) || Storage.attached(box)) continue;
            for (codechicken.nei.bookmark.BookmarkItem item : box.contents) {
                String key = Plan.key(item.itemStack);
                ItemStack wantedItem = wanted.get(key);
                if (wantedItem != null
                        && current(box, checked.get(key))
                        && !Settings.isLoot(box)
                        && (Client.plan == null || !Client.plan.machines.reserved(box, wantedItem)))
                    hint(cards, box, wantedItem);
            }
        }
        for (String key : wanted.keySet()) {
            FindItBridge.Search query = checked.get(key);
            if (query == null || query.result == null) continue;
            for (ChunkPosition pos : query.result) {
                Storage.Box b = lookup.apply(pos);
                if (b == null
                        || Storage.attached(b)
                        || Settings.ignored(b)
                        || Settings.isLoot(b) && memory.containsKey(b.key())
                        || Client.plan != null && Client.plan.machines.reserved(b, query.stack))
                    continue;
                if (!b.chest) changing.add(key);
                String id = b.key();
                Storage.Box known = memory.get(id);
                // A more recent snapshot supersedes this hint, including an empty chest.
                if (known != null && known.stamp >= query.sent) continue;
                b.stamp = query.sent;
                hint(cards, b, query.stack);
            }
        }
        active.clear();
        active.addAll(cards.values());
    }

    // A later FindIt check supersedes an old machine display, even on an empty reply.
    static boolean current(Storage.Box box, FindItBridge.Search reply) {
        return box.barrel || reply == null || reply.result == null || reply.sent <= box.stamp;
    }

    static void hint(Map<String, Storage.Box> found, Storage.Box box, ItemStack stack) {
        String id = box.key();
        Storage.Box marker = found.get(id);
        if (marker == null) {
            if (found.size() >= Storage.MAX) return;
            marker = box.location();
            found.put(id, marker);
        }
        marker.add(stack, 0);
    }
}
