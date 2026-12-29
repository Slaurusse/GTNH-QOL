package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.bookmark.BookmarkItem.BookmarkItemType;
import codechicken.nei.recipe.GuiRecipeTab;
import codechicken.nei.recipe.Recipe;
import codechicken.nei.recipe.Recipe.RecipeId;
import codechicken.nei.recipe.StackInfo;
import codechicken.nei.recipe.chain.RecipeChainMath;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

/** A private snapshot. Never pass the actual grid or an active calculation to NEI autocraft. */
final class Plan {
    static final class Need {
        final BookmarkItem item;
        long have, missing, located, inStation;
        boolean noSteel, hidden;

        Need(BookmarkItem item) {
            this.item = item;
        }

        long total() {
            return have + missing;
        }

        long free() {
            return Math.max(0, missing - located);
        }
    }

    static final class Step {
        final RecipeId id;
        Need material;
        BookmarkItem output;
        final List<BookmarkItem> inputs = new ArrayList<>();
        List<BookmarkItem> visibleInputs = inputs;
        final List<Need> materials = new ArrayList<>();
        // A shared Need is for the whole plan. Remember this operation's share separately.
        final Map<Need, Long> shortages = new LinkedHashMap<>();
        final Map<BookmarkItem, ItemStack> chosenInputs = new IdentityHashMap<>();
        final Map<BookmarkItem, BookmarkItem> producers = new IdentityHashMap<>();

        ItemStack icon(BookmarkItem in) {
            return chosenInputs.getOrDefault(in, in.itemStack);
        }

        long want, have, runs, pickup;
        final Map<BookmarkItem, Long> loaded = new IdentityHashMap<>();
        long loadedRuns;
        // A grid output which must physically enter a machine before NEI can continue.
        boolean workbench;
        String category = FavoriteLibrary.NONE;
        int stage, position;

        boolean unfinished() {
            return material != null ? material.missing > 0 : runs > 0 || pickup > 0;
        }

        Object selectionKey() {
            if (material == null) return id;
            return output.permutations.isEmpty()
                    ? key(output.itemStack)
                    : new HashSet<>(output.permutations.keySet());
        }

        // Steps are replaced on each NEI calculation. Cache the display quantities for that
        // snapshot.
        private List<HudInputs.Part> parts;

        List<HudInputs.Part> parts() {
            if (parts == null) parts = HudInputs.parts(this);
            return parts;
        }

        private String neiTitle;

        String stationName() {
            return id != null && Recipes.grid(id) ? Lang.t("plan.crafting_table") : machine();
        }

        String machine() {
            return id == null ? "" : machineTitle(id.getHandlerName(), neiTitle);
        }

        Step(RecipeId id) {
            this.id = id;
        }

        static Step component(Need n) {
            Step step = new Step(null);
            step.material = n;
            step.category = FavoriteLibrary.category(n.item.itemStack);
            step.output = n.item;
            step.have = n.have;
            step.want = n.total();
            return step;
        }

        long toCollect() {
            return material == null ? pickup : material.located;
        }

        // A partial output is real, but does not require a separate trip for every plate.
        // Keep full-stack pickups actionable to avoid blocking the output slot.
        boolean waitingForOutput() {
            return runs > 0
                    && loadedRuns == runs
                    && pickup < Math.max(1, output.itemStack.getMaxStackSize());
        }

        long displayedHave() {
            return loadedRuns > 0 ? Math.min(want, have + pickup) : have;
        }

        String loadStatus() {
            if (waitingForOutput()) return Lang.t("machine_load.waiting");
            return Lang.t("machine_load.loaded") + " " + loadedRuns + "/" + runs;
        }

        long remaining() {
            return Math.max(0, want - have);
        }
    }

    /** NEI already accounts for GT tool wear, container returns, byproducts and fluid units. */
    static final class Trace extends RecipeChainMath {
        final Map<BookmarkItem, long[]> usage = new LinkedHashMap<>();
        final Map<BookmarkItem, long[]> demand = new LinkedHashMap<>();
        final List<BookmarkItem> stored = new ArrayList<>();
        final Map<BookmarkItem, Long> used = new HashMap<>();
        final Map<BookmarkItem, Long> heldTools = new HashMap<>();

        Trace(List<BookmarkItem> entries, Set<RecipeId> collapsed) {
            super(entries, collapsed);
        }

        @Override
        protected void calculationStepTrigger(
                BookmarkItem in,
                BookmarkItem out,
                long request,
                long returned,
                long inventory,
                long left,
                long produced) {
            if (in == out) return;
            long pickup = 0;
            if (inventory > 0) {
                for (BookmarkItem stack : stored) {
                    long current = requiredAmount.getOrDefault(stack, 0L);
                    long before = used.getOrDefault(stack, 0L);
                    if (current > before) {
                        pickup += current - before;
                        used.put(stack, current);
                    }
                }
            }
            long tools = 0;
            boolean reusable = in.itemStack.getItem().hasContainerItem(in.itemStack);
            if (reusable && inventory > 0) {
                for (BookmarkItem stack : initialItems) {
                    if (stack.groupId != -50 || !stack.containsItems(in)) continue;
                    long count = requiredAmount.getOrDefault(stack, 0L);
                    tools += count - heldTools.getOrDefault(stack, 0L);
                    heldTools.put(stack, count);
                }
            }
            long[] u = usage.computeIfAbsent(in, k -> new long[3]);
            u[0] += reusable ? tools : Math.max(0, inventory - pickup);
            u[1] += produced;
            u[2] += pickup;
            if (out != null) {
                long[] d = demand.computeIfAbsent(out, k -> new long[3]);
                d[0] += reusable ? tools : Math.max(0, inventory - pickup);
                d[1] += produced;
                d[2] += pickup;
            }
        }
    }

    final List<BookmarkItem> entries = new ArrayList<>();
    final Map<RecipeId, Long> targets = new LinkedHashMap<>();
    final Set<RecipeId> collapsed = new HashSet<>();
    final Map<RecipeId, String> titles = new HashMap<>();
    final Map<RecipeId, MachineIcon> icons = new HashMap<>();
    final Set<RecipeId> extra = new LinkedHashSet<>();
    final Set<RecipeId> favoriteSteps = new LinkedHashSet<>();
    final Set<String> favoriteRaw = new HashSet<>();
    final Set<RecipeId> toolSteps = new LinkedHashSet<>();
    final Set<String> attempted = new HashSet<>();
    final Map<String, List<Recipe>> deferredGrid = new HashMap<>();
    final Set<String> unavailableTools = new HashSet<>();
    final Set<String> pinnedRaw = new HashSet<>();
    // Recomputed from live stock. A paused component is still editable and saved.
    final Map<String, RecipeId> pausedPlates = new HashMap<>();
    final List<Step> steps = new ArrayList<>();
    final List<Step> visibleSteps = new ArrayList<>();
    // The full operations list stays editable in the panel even when the HUD folds a recipe.
    final List<Step> tasks = new ArrayList<>();
    List<Step> sequence = Collections.emptyList();
    boolean categorized;

    String categoryTitle(Step step) {
        return FavoriteLibrary.NONE.equals(step.category) && targets.containsKey(step.id)
                ? Lang.t("plan.plan_goal")
                : CategoryPicker.label(step.category);
    }

    final List<Need> needs = new ArrayList<>();
    final MachineLoads machines = new MachineLoads();
    Step lootPickup;
    final List<Storage.Box> lootPlaces = new ArrayList<>();
    final String source;
    int batch = 1;
    int revision;
    int calculation;
    long favoriteGeneration = -1;
    int currentIndex;
    // Keep an explicit cursor through temporary gaps (live GUI vs. bridge, recipe expansion).
    // When the selected pickup is done, follow its next operation instead of jumping to row 1.
    private final Map<Object, Integer> selectedOrder = new HashMap<>();

    boolean select(int direction) {
        if (current() == null || direction == 0) return false;
        for (int i = 1; i < tasks.size(); i++) {
            int index = Math.floorMod(currentIndex + Integer.signum(direction) * i, tasks.size());
            Step next = tasks.get(index);
            if (!next.unfinished()) continue;
            currentIndex = index;
            selectedOrder.clear();
            for (int offset = 0; offset < tasks.size(); offset++) {
                Step task = tasks.get((index + offset) % tasks.size());
                if (task.unfinished()) selectedOrder.putIfAbsent(task.selectionKey(), offset);
            }
            return true;
        }
        return false;
    }

    private void restoreSelection() {
        if (complete) selectedOrder.clear();
        if (selectedOrder.isEmpty()) return;
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < tasks.size(); i++) {
            Step step = tasks.get(i);
            if (!step.unfinished()) continue;
            Integer rank = selectedOrder.get(step.selectionKey());
            if (rank != null && rank < best) {
                currentIndex = i;
                best = rank;
                if (best == 0) break;
            }
        }
    }

    ToolNotice toolNotice;
    boolean complete;
    boolean checking;
    boolean frozen;
    boolean groupCollapsed;
    codechicken.nei.BookmarkPanel.BookmarkViewMode mode =
            codechicken.nei.BookmarkPanel.BookmarkViewMode.TODO_LIST;
    int autoLookups;

    Plan(String source, List<BookmarkItem> input, Set<RecipeId> folded) {
        this.source = source;
        if (input.size() > 1200)
            throw new IllegalArgumentException(Lang.t("plan.group_too_large_split_it_into"));
        for (BookmarkItem i : input) entries.add(i.copy());
        if (entries.stream()
                .noneMatch(i -> i.type == BookmarkItemType.RESULT && i.recipeId != null))
            throw new IllegalArgumentException(Lang.t("plan.no_saved_nei_recipes_in_this"));
        collapsed.addAll(folded);
        Trace t = new Trace(entries, collapsed);
        for (BookmarkItem i : entries)
            if (i.type == BookmarkItemType.RESULT && t.outputRecipes.containsKey(i.recipeId))
                targets.put(i.recipeId, t.outputRecipes.get(i.recipeId));
        if (targets.isEmpty())
            throw new IllegalArgumentException(Lang.t("plan.crafting_goal_not_found"));
        if (Collections.max(targets.values()) == 0)
            targets.put(targets.keySet().iterator().next(), 1L);
    }

    static String label(ItemStack stack) {
        if (stack == null) return "?";
        String s = stack.getDisplayName();
        return EnumChatFormatting.getTextWithoutFormattingCodes(s).replace('\n', ' ').trim();
    }

    static String title(RecipeId id) {
        return machineTitle(id.getHandlerName(), neiTitle(id));
    }

    private static String neiTitle(RecipeId id) {
        String key = id.getHandlerName();
        if (key == null || key.isEmpty()) return "NEI";
        String name = GuiRecipeTab.getHandlerTitle(key);
        return EnumChatFormatting.getTextWithoutFormattingCodes(name == null ? key : name).trim();
    }

    // NEI may return the handler ID before the tab is registered. GregTech's category
    // name is itself a translation key. Keep the lookup live across language reloads.
    private static String machineTitle(String key, String fallback) {
        if (key == null || key.isEmpty()) return "NEI";
        if ("Верстак".equals(key) || "Crafting table".equals(key))
            return Lang.t("plan.crafting_table");
        if ("Печь".equals(key) || "Furnace".equals(key)) return Lang.t("machine_icon.furnace");
        if (key.startsWith("gt.recipe.") || key.equals(fallback)) {
            String localized = StatCollector.translateToLocal(key);
            if (!key.equals(localized) && !localized.trim().isEmpty())
                return EnumChatFormatting.getTextWithoutFormattingCodes(localized).trim();
        }
        if (key.equals(fallback) && key.startsWith("gt.recipe.")) {
            String suffix =
                    key.substring("gt.recipe.".length()).replace('_', ' ').replace('.', ' ').trim();
            if (!suffix.isEmpty())
                return Character.toUpperCase(suffix.charAt(0)) + suffix.substring(1);
        }
        return fallback;
    }

    static boolean same(ItemStack a, ItemStack b) {
        return a != null && b != null && StackInfo.equalItemAndNBT(a, b, true);
    }

    static String key(ItemStack a) {
        return String.valueOf(StackInfo.itemStackToNBT(a, false));
    }

    static boolean ore(ItemStack i, String prefix) {
        for (int id : OreDictionary.getOreIDs(i))
            if (OreDictionary.getOreName(id).startsWith(prefix)) return true;
        return false;
    }

    static List<BookmarkItem> make(Recipe recipe, long runs) {
        List<BookmarkItem> items = new ArrayList<>();
        ItemStack result = recipe.getResult();
        if (result == null) throw new IllegalArgumentException(Lang.t("plan.no_recipe_output"));
        items.add(
                BookmarkItem.builder(-1, result.copy(), recipe, BookmarkItemType.RESULT)
                        .multiplier(runs)
                        .build());
        Set<String> seen = new HashSet<>();
        for (Recipe.RecipeIngredient i : recipe.getIngredients()) {
            ItemStack s = i.getItemStack();
            if (s != null && seen.add(key(s)))
                items.add(
                        BookmarkItem.builder(-1, s.copy(), recipe, BookmarkItemType.INGREDIENT)
                                .multiplier(runs)
                                .build());
        }
        return items;
    }

    Trace fresh() {
        List<BookmarkItem> active = entries;
        if (!pausedPlates.isEmpty()) {
            active = new ArrayList<>(entries);
            active.removeIf(b -> pausedPlates.containsValue(b.recipeId));
        }
        Trace t = new Trace(active, collapsed);
        // Keep loose bookmarks for restoration only. They are never stock for NEI autocraft.
        t.initialItems.clear();
        t.outputRecipes.clear();
        for (Map.Entry<RecipeId, Long> e : targets.entrySet()) {
            long runs = Math.multiplyExact(e.getValue(), (long) batch);
            if (runs > Integer.MAX_VALUE)
                throw new IllegalArgumentException(Lang.t("plan.too_many_operations"));
            if (runs > 0) t.outputRecipes.put(e.getKey(), runs);
        }
        return t;
    }

    // Both the inventory preview and the actual key press must stop at the same
    // machine input. Do not change the stored goal, or feed chest stock into NEI.
    Trace craftTrace() {
        Trace t = fresh();
        Step step = current();
        if (step != null && step.workbench) {
            long yieldPerRun = step.output.getStackSize(step.output.getAmount(1));
            if (yieldPerRun > 0) {
                // NEI subtracts the live inventory from the new root again. Credit
                // whole batches already held, without rounding half a batch up.
                long batches = Math.addExact(step.runs, step.have / yieldPerRun);
                t.outputRecipes.clear();
                t.outputRecipes.put(step.id, batches);
            }
        }
        return t;
    }

    void update(List<BookmarkItem> inventory) {
        update(inventory, Collections.emptyList());
    }

    void update(List<BookmarkItem> inventory, List<BookmarkItem> stored) {
        Trace t = fresh();
        RecipeId master = t.createMasterRoot();
        for (BookmarkItem i : inventory)
            if (SteelTools.usable(i.itemStack)) t.initialItems.add(i.copy());
        // Intermediate items can save an entire sub-tree. Never count the final target in a
        // closed chest as completed or feed a chest snapshot into the actual autocrafter.
        Set<String> middle = new HashSet<>(), goals = new HashSet<>();
        for (BookmarkItem b : t.recipeResults)
            if (!master.equals(b.recipeId))
                (targets.containsKey(b.recipeId) ? goals : middle).addAll(b.permutations.keySet());
        middle.removeAll(goals);
        Set<String> craftable = null;
        for (BookmarkItem b : stored) {
            if (Collections.disjoint(middle, b.permutations.keySet())
                    || !SteelTools.usable(b.itemStack)
                    || (b.itemStack.getItem().hasContainerItem(b.itemStack) && !SteelTools.tool(b)))
                continue;
            if (Settings.Flag.SMART.on && !SteelTools.tool(b)) {
                if (craftable == null) craftable = readyGridOutputs(inventory, master, t, stored);
                if (!Collections.disjoint(craftable, b.permutations.keySet())) continue;
            }
            BookmarkItem copy = b.copy();
            copy.groupId = -1000 - t.stored.size();
            t.stored.add(copy);
            t.initialItems.add(copy);
        }
        t.refresh();
        Map<RecipeId, Step> jobs = new LinkedHashMap<>();
        Map<RecipeId, Set<RecipeId>> links = new LinkedHashMap<>();
        for (BookmarkItem out : t.recipeResults) {
            if (master.equals(out.recipeId)) continue;
            long[] d = t.demand.get(out);
            if (d == null) continue;
            Step s = jobs.computeIfAbsent(out.recipeId, Step::new);
            if (s.output != null && s.runs >= out.multiplier) continue;
            s.output = out;
            s.runs = out.multiplier;
            s.have = out.getStackSize(d[0]);
            s.pickup = out.getStackSize(d[2]);
            s.want = out.getStackSize(d[0] + d[1] + d[2]);
            s.neiTitle = titles.computeIfAbsent(out.recipeId, Plan::neiTitle);
        }
        List<Need> raw = new ArrayList<>();
        for (Map.Entry<BookmarkItem, Long> reservation : t.used.entrySet()) {
            Need n = new Need(reservation.getKey());
            n.missing = n.item.getStackSize(reservation.getValue());
            raw.add(n);
        }
        for (BookmarkItem in : t.recipeIngredients) {
            Step step = jobs.get(in.recipeId);
            if (step == null) continue;
            step.inputs.add(in);
            BookmarkItem pre = t.preferredItems.get(in);
            if (pre != null) {
                // Render the actual output selected by the chain, including GT material NBT.
                step.chosenInputs.put(in, pre.itemStack);
                step.producers.put(in, pre);
                if (jobs.containsKey(pre.recipeId))
                    links.computeIfAbsent(in.recipeId, k -> new LinkedHashSet<>())
                            .add(pre.recipeId);
                continue;
            }
            if (in.emptyFactor() || step.runs <= 0) continue;
            long[] u = t.usage.get(in);
            if (u == null) continue;
            long absent = in.getStackSize(t.requiredAmount.getOrDefault(in, 0L));
            long owned = in.getStackSize(u[0]);
            if (owned + absent <= 0) continue;
            Need n = null;
            for (Need a : raw)
                if (same(a.item.itemStack, in.itemStack)
                        && a.item.permutations.keySet().equals(in.permutations.keySet())) {
                    n = a;
                    break;
                }
            if (n == null) {
                n = new Need(in);
                raw.add(n);
            }
            n.have += owned;
            n.missing += absent;
            step.materials.add(n);
            if (absent > 0) step.shortages.merge(n, absent, Long::sum);
        }
        List<Step> order = new ArrayList<>();
        for (RecipeId id : View.ordered(jobs.keySet(), links))
            if (jobs.containsKey(id)) order.add(jobs.get(id));
        needs.clear();
        needs.addAll(raw);
        for (Need n : needs)
            n.noSteel = n.missing > 0 && unavailableTools.contains(key(n.item.itemStack));
        needs.sort(Comparator.comparingInt(n -> n.missing > 0 ? 0 : 1));
        steps.clear();
        steps.addAll(order);
        complete = !steps.isEmpty() && steps.stream().allMatch(s -> s.runs == 0 && s.pickup == 0);
        // Depth is the earliest production stage. A consumer always follows
        // its producers, even when its favorite category is ordered first.
        for (Step step : steps) {
            step.stage = 1;
            step.category = FavoriteLibrary.category(step.output.itemStack);
            for (RecipeId source : links.getOrDefault(step.id, Collections.emptySet())) {
                Step producer = jobs.get(source);
                if (producer != null) step.stage = Math.max(step.stage, producer.stage + 1);
            }
        }
        updateDisplay(jobs, links, t);
        restoreSelection();
        toolNotice = ToolNotice.find(this, jobs, t);
        calculation++;
        checking = !complete && (Settings.Flag.TOOLS.on || (Settings.Flag.AUTO.on && !frozen));
    }

    // A cached intermediate is unnecessary if the active inventory covers its entire
    // workbench subtree. Run an inventory-only NEI calculation only for such candidates.
    private Set<String> readyGridOutputs(
            List<BookmarkItem> inventory, RecipeId master, Trace model, List<BookmarkItem> stored) {
        Set<String> candidates = new HashSet<>();
        for (BookmarkItem out : model.recipeResults)
            if (!master.equals(out.recipeId)
                    && !targets.containsKey(out.recipeId)
                    && Recipes.grid(out.recipeId)) candidates.addAll(out.permutations.keySet());
        if (candidates.isEmpty()
                || stored.stream()
                        .noneMatch(s -> !Collections.disjoint(candidates, s.permutations.keySet())))
            return Collections.emptySet();
        Trace dry = fresh();
        dry.createMasterRoot();
        for (BookmarkItem b : inventory)
            if (SteelTools.usable(b.itemStack)) dry.initialItems.add(b.copy());
        dry.refresh();
        Set<RecipeId> blocked = new HashSet<>();
        Map<RecipeId, Set<RecipeId>> parents = new HashMap<>();
        for (BookmarkItem in : dry.recipeIngredients) {
            BookmarkItem pre = dry.preferredItems.get(in);
            if (pre == null) {
                if (dry.requiredAmount.getOrDefault(in, 0L) > 0) blocked.add(in.recipeId);
            } else if (pre.multiplier > 0) {
                if (!Recipes.grid(pre.recipeId)) blocked.add(in.recipeId);
                else parents.computeIfAbsent(pre.recipeId, k -> new HashSet<>()).add(in.recipeId);
            }
        }
        Deque<RecipeId> todo = new ArrayDeque<>(blocked);
        while (!todo.isEmpty())
            for (RecipeId parent : parents.getOrDefault(todo.pop(), Collections.emptySet()))
                if (blocked.add(parent)) todo.push(parent);
        Set<String> ready = new HashSet<>();
        for (BookmarkItem out : dry.recipeResults)
            if (out.multiplier > 0 && Recipes.grid(out.recipeId) && !blocked.contains(out.recipeId))
                ready.addAll(out.permutations.keySet());
        return ready;
    }

    // Keep every recipe and reservation in the actual NEI plan. Only the displayed
    // graph stops at tools. A shared precursor remains visible via its other parent.
    private void updateDisplay(
            Map<RecipeId, Step> jobs, Map<RecipeId, Set<RecipeId>> links, Trace trace) {
        visibleSteps.clear();
        if (!Settings.Flag.HIDE_TOOLS.on) {
            visibleSteps.addAll(steps);
        } else {
            Set<RecipeId> shown = new HashSet<>();
            Deque<RecipeId> pending = new ArrayDeque<>(targets.keySet());
            while (!pending.isEmpty()) {
                RecipeId id = pending.pop();
                Step step = jobs.get(id);
                if (step == null
                        || shown.contains(id)
                        || (!targets.containsKey(id) && SteelTools.hidden(step.output))) continue;
                shown.add(id);
                pending.addAll(links.getOrDefault(id, Collections.emptySet()));
            }
            Set<Need> materials = new HashSet<>();
            for (Step step : steps) {
                if (!shown.contains(step.id)) continue;
                visibleSteps.add(step);
                step.visibleInputs = new ArrayList<>(step.inputs);
                step.visibleInputs.removeIf(
                        i -> SteelTools.hidden(i) || SteelTools.stats(step.icon(i)) != null);
                materials.addAll(step.materials);
            }
            for (Need n : needs) {
                boolean pickup =
                        n.item.recipeId == null
                                && visibleSteps.stream()
                                        .anyMatch(
                                                s ->
                                                        s.pickup > 0
                                                                && s.output.containsItems(n.item));
                n.hidden = SteelTools.hidden(n.item) || (!pickup && !materials.contains(n));
            }
        }
        tasks.clear();
        currentIndex = 0;
        // Keep NEI entries and trace allocations in their original order.
        categorized = visibleSteps.stream().anyMatch(s -> !FavoriteLibrary.NONE.equals(s.category));
        sequence =
                categorized
                        ? ProductionOrder.arrange(visibleSteps, targets.keySet())
                        : visibleSteps;
        for (int i = 0; i < sequence.size(); i++) sequence.get(i).position = i;
        if (categorized) markHandoffs(jobs, trace);
        if (Settings.Flag.SMART.on) {
            // NEI already reserved shared inputs and rounded batches. Reuse those exact
            // totals, once per need, without re-multiplying across workbench branches.
            Set<Need> added = new HashSet<>();
            Set<Step> visible = categorized ? Collections.emptySet() : new HashSet<>(visibleSteps);
            for (Step step : sequence) {
                if (step.runs == 0 && step.pickup == 0) continue;
                for (Need n : step.materials)
                    if (!n.hidden && n.missing > 0 && added.add(n)) tasks.add(Step.component(n));
                // Uncategorised plans still postpone a grid step until its machine.
                if (!categorized && step.runs > 0 && !Recipes.grid(step.id)) {
                    for (BookmarkItem input : step.visibleInputs) {
                        BookmarkItem source = step.producers.get(input);
                        long[] used = trace.usage.get(input);
                        if (source == null
                                || used == null
                                || used[1] <= 0
                                || !Recipes.grid(source.recipeId)) continue;
                        Step craft = jobs.get(source.recipeId);
                        if (!visible.contains(craft)
                                || craft.workbench
                                || craft.runs == 0
                                || craft.pickup > 0) continue;
                        craft.workbench = true;
                        tasks.add(craft);
                    }
                }
                if (step.workbench || step.pickup > 0 || !Recipes.grid(step.id)) tasks.add(step);
            }
            return;
        }
        tasks.addAll(sequence);
        while (currentIndex < tasks.size() && current().runs == 0 && current().pickup == 0)
            currentIndex++;
    }

    // Give the NEI shortcut a concrete intermediate target at a category boundary.
    // Inside one category the ordinary workbench chain can still run in one go.
    private void markHandoffs(Map<RecipeId, Step> jobs, Trace trace) {
        Set<Step> visible = new HashSet<>(visibleSteps);
        for (Step user : sequence) {
            if (user.runs == 0) continue;
            for (BookmarkItem in : user.visibleInputs) {
                BookmarkItem output = user.producers.get(in);
                if (output == null || in.emptyFactor()) continue;
                Step supplier = jobs.get(output.recipeId);
                if (supplier == null || !visible.contains(supplier)) continue;
                if (!Recipes.grid(user.id)) {
                    long[] used = trace.usage.get(in);
                    if (supplier.runs > 0
                            && supplier.pickup == 0
                            && Recipes.grid(supplier.id)
                            && used != null
                            && used[1] > 0) supplier.workbench = true;
                } else if (user.pickup == 0
                        && !targets.containsKey(user.id)
                        && !FavoriteLibrary.NONE.equals(user.category)
                        && !user.category.equals(supplier.category)) {
                    user.workbench = true;
                }
            }
        }
    }

    Step current() {
        return currentIndex < tasks.size() ? tasks.get(currentIndex) : null;
    }

    Step requiredTool() {
        if (current() != null && current().workbench)
            return toolNotice != null && toolNotice.pickup() ? toolNotice.recipe : null;
        for (Step step : steps)
            if (step.pickup > 0 && toolSteps.contains(step.id) && SteelTools.tool(step.output))
                return step;
        return null;
    }

    String currentHint() {
        Step step = current();
        if (lootPickup != null)
            return Lang.t("loot.take")
                    + " "
                    + lootPickup.toCollect()
                    + " · "
                    + label(lootPickup.output.itemStack);
        if (step != null && step.loadedRuns > 0 && (step.waitingForOutput() || step.pickup == 0))
            return step.loadStatus() + " · " + label(step.output.itemStack);
        if (toolNotice != null) return toolNotice.summary();
        if (step == null) {
            if (complete) return Lang.t("options.done");
            if (!Settings.Flag.SMART.on) return Lang.t("overlay.no_operations");
            if (needs.stream().anyMatch(n -> n.missing > 0)
                    || steps.stream()
                            .anyMatch(s -> (s.runs > 0 && !Recipes.grid(s.id)) || s.pickup > 0))
                return Lang.t("plan.hidden_steps_remain");
            return Lang.t("plan.all_collected_nei_craft");
        }
        if (step.workbench)
            return (Lang.t("plan.craft") + " ")
                    + step.remaining()
                    + " · "
                    + label(step.output.itemStack);
        String verb =
                step.toCollect() > 0
                        ? (Lang.t("overlay.take") + " ") + step.toCollect()
                        : (Lang.t("base_screen.need") + " ") + step.remaining();
        return verb + " · " + label(step.output.itemStack);
    }

    Step goal() {
        for (Step s : steps) if (targets.containsKey(s.id) && s.runs > 0) return s;
        return steps.isEmpty() ? null : steps.get(steps.size() - 1);
    }

    void remove(RecipeId id) {
        revision++;
        entries.removeIf(i -> id.equals(i.recipeId));
        extra.remove(id);
        favoriteSteps.remove(id);
        toolSteps.remove(id);
        pausedPlates.values().remove(id);
        collapsed.remove(id);
    }

    void resetAuto(boolean toolsOnly) {
        for (RecipeId id : new ArrayList<>(toolsOnly ? toolSteps : extra))
            if (!targets.containsKey(id)) remove(id);
        attempted.clear();
        deferredGrid.clear();
        unavailableTools.clear();
        autoLookups = 0;
    }

    boolean raw(String key) {
        return pinnedRaw.contains(key)
                || favoriteRaw.contains(key)
                || pausedPlates.containsKey(key);
    }

    // Compare the entire plan's demand with real stock. A bender cannot spend
    // ingots already needed for rods, tools or casings even if NEI allocated it first.
    boolean pauseUnfundedPlates() {
        if (!Settings.Flag.SMART.on) return false;
        boolean changed = false;
        for (Step step : steps) {
            if (step.runs <= 0
                    || targets.containsKey(step.id)
                    || (!extra.contains(step.id) && !favoriteSteps.contains(step.id))
                    || !ore(step.output.itemStack, "plate")) continue;
            for (Need feed : step.materials) {
                if (feed.free() <= 0 || SteelTools.tool(feed.item)) continue;
                if (pausedPlates.putIfAbsent(key(step.output.itemStack), step.id) == null)
                    changed = true;
                break;
            }
        }
        return changed;
    }

    // Repair cached choices before favorite rebinding discards the original graph.
    // Targets, hand-picked routes and the stored template files are never removed.
    void repairAuto() {
        for (RecipeId id : new ArrayList<>(extra)) {
            if (targets.containsKey(id)) continue;
            List<BookmarkItem> row = new ArrayList<>();
            for (BookmarkItem b : entries) if (id.equals(b.recipeId)) row.add(b);
            if (Recipes.reverseMaterial(row)
                    || FavoriteRecipes.cyclic(
                            entries, Collections.emptyList(), Collections.singleton(id))) {
                remove(id);
            }
        }
    }

    void resetFavorites() {
        for (RecipeId id : new ArrayList<>(favoriteSteps)) if (!targets.containsKey(id)) remove(id);
        favoriteRaw.clear();
    }

    // A material can feed several independent branches. The first merged
    // Need does not necessarily belong to the branch that would form a cycle.
    boolean wouldLoop(Recipe recipe) {
        return FavoriteRecipes.cyclic(
                entries, make(recipe, 0), Collections.singleton(recipe.getRecipeId()));
    }

    void choose(RecipeId old, Recipe recipe, boolean automatic) {
        List<BookmarkItem> pieces = make(recipe, 0);
        RecipeId id = pieces.get(0).recipeId;
        if (id.equals(old)) {
            if (!automatic && (!toolSteps.contains(id) || pausedPlates.containsValue(id))) {
                toolSteps.remove(id);
                pausedPlates.values().remove(id);
                boolean unlinked = favoriteSteps.remove(id);
                if (extra.remove(id) || unlinked) revision++;
            }
            return;
        }
        if (entries.stream().anyMatch(i -> id.equals(i.recipeId)))
            throw new IllegalArgumentException(Lang.t("plan.this_recipe_is_already_in_the"));
        if (old != null) {
            if (targets.containsKey(old)) {
                BookmarkItem before = null;
                for (BookmarkItem i : entries)
                    if (old.equals(i.recipeId) && i.type == BookmarkItemType.RESULT) {
                        before = i;
                        break;
                    }
                long q = before.getAmount(targets.remove(old));
                targets.put(id, pieces.get(0).getMultiplierFromAmount(q));
            }
            remove(old);
        }
        if (automatic) extra.add(id);
        entries.addAll(pieces);
        revision++;
    }
}
