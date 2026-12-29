package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import java.nio.file.*;
import java.util.*;

/** Real NEI math with small synthetic chains, independent of GregTech item IDs. */
final class ProductionFixture {
    private static Recipe make(ItemStack out, String handler, ItemStack... in) {
        return Recipe.of(Collections.singletonList(out), handler, Arrays.asList(in));
    }

    private static void categorize(Recipe r, String category) {
        Plan p = Recipes.single(r, "Test");
        p.update(Collections.emptyList());
        Favorites.Entry saved = Favorites.save(p, Plan.label(p.goal().output.itemStack));
        FavoriteLibrary lib = new FavoriteLibrary();
        lib.assign(
                lib.entries.stream().filter(e -> e.id.equals(saved.id)).findFirst().get(),
                lib.categories.contains(category) ? category : lib.name(null, category));
    }

    private static Plan plan(Recipe... recipes) {
        List<BookmarkItem> rows = new ArrayList<>();
        for (Recipe r : recipes) rows.addAll(Plan.make(r, 1));
        return new Plan("Test", rows, Collections.emptySet());
    }

    private static List<BookmarkItem> stock(ItemStack... items) {
        List<BookmarkItem> inv = new ArrayList<>();
        for (ItemStack item : items) inv.add(BookmarkItem.of(-50, item.copy()));
        return inv;
    }

    private static void checkOrder(Plan p, Recipe... ordered) {
        List<Recipe.RecipeId> ids = new ArrayList<>();
        for (Plan.Step step : p.sequence) ids.add(step.id);
        assertTrue(
                new HashSet<>(ids).size() == p.visibleSteps.size()
                        && ids.size() == p.visibleSteps.size());
        int prev = -1;
        for (Recipe recipe : ordered) {
            int i = ids.indexOf(recipe.getRecipeId());
            if (i <= prev) throw new AssertionError("Unexpected branch order " + describe(p));
            prev = i;
        }
        for (Plan.Step step : p.sequence)
            if (step.runs > 0)
                for (BookmarkItem in : step.producers.values()) {
                    int source = ids.indexOf(in.recipeId);
                    assertTrue(source < ids.indexOf(step.id));
                }
    }

    private static String describe(Plan p) {
        String s = "";
        for (Plan.Step step : p.sequence) s += step.category + "." + step.runs + " ";
        return s + "current=" + p.currentHint();
    }

    // A branched assembly with three kinds of wire, two cables, shared sheet
    // stock, and an assembly category used both before and after the circuits.
    // Only the dependency topology is needed. All stacks are synthetic.
    private static void assembly() throws java.io.IOException {
        Favorites.folder = Files.createTempDirectory("qol-assembly");
        FavoriteRecipes.invalidate();
        int[][] parts = {
            {4, 5, 6, 7, 8},
            {},
            {},
            {},
            {6, 9, 10, 11, 7},
            {12, 9, 6},
            {14, 12},
            {15, 16, 17, 18, 19},
            {21, 6, 22, 23},
            {6, 24, 25, 26},
            {22, 6, 11, 9, 27},
            {},
            {13},
            {},
            {},
            {24, 28, 29},
            {24, 28, 11, 30, 31},
            {32, 12},
            {},
            {24, 20},
            {33},
            {},
            {},
            {22},
            {},
            {},
            {25},
            {11, 22},
            {},
            {},
            {34},
            {37},
            {38},
            {39},
            {36, 35},
            {},
            {},
            {38},
            {},
            {}
        };
        int[] group = {
            -1, -1, -1, -1, 16, 16, 1, 18, 11, 16, 16, 3, 2, -1, 0, 16, 16, 1, 14, 17, -1, 2, 2, 10,
            0, 3, 4, 7, 15, 9, 12, 5, 0, 2, 9, -1, -1, 3, 19, 9
        };
        Recipe[] recipes = new Recipe[group.length];
        ItemStack[] stacks = new ItemStack[group.length];
        for (int i = 0; i < stacks.length; i++)
            stacks[i] =
                    new ItemStack(
                            i < 16
                                    ? net.minecraft.init.Blocks.wool
                                    : i < 32
                                            ? net.minecraft.init.Blocks.stained_glass
                                            : net.minecraft.init.Blocks.stained_hardened_clay,
                            1,
                            i % 16);
        List<Integer> machines = Arrays.asList(12, 13, 14, 18, 21, 22, 24, 26, 28, 30, 32, 33, 38);
        List<BookmarkItem> rows = new ArrayList<>();
        for (int i = 0; i < stacks.length; i++) {
            if (i >= 1 && i <= 3) continue;
            List<ItemStack> in = new ArrayList<>();
            for (int dep : parts[i]) in.add(stacks[dep].copy());
            if (in.isEmpty()) in.add(new ItemStack(Items.clay_ball));
            recipes[i] =
                    Recipe.of(
                            Collections.singletonList(stacks[i]),
                            machines.contains(i) ? "test.machine." + i : "Верстак",
                            in);
            rows.addAll(Plan.make(recipes[i], 1));
        }
        for (int c = 0; c <= 19; c++)
            for (int i = 0; i < group.length; i++)
                if (group[i] == c) categorize(recipes[i], "C" + c);
        Plan p = new Plan("Assembly", rows, Collections.emptySet());
        p.update(Collections.emptyList());
        RecipeGraph board = new RecipeGraph(p);
        int wire = board.byId.get(recipes[14].getRecipeId()).note.index;
        int cable = board.byId.get(recipes[6].getRecipeId()).note.index;
        if (cable != wire + 1) throw new AssertionError("Unexpected rows " + describe(p));
        assertTrue(
                board.notes.get(wire - 1).cards.size() == 3
                        && board.notes.get(cable - 1).cards.size() == 2);
        checkOrder(p, recipes[38], recipes[32], recipes[17]);
        checkOrder(p, recipes[13], recipes[12], recipes[6], recipes[25], recipes[26]);
        for (boolean smart : new boolean[] {false, true}) {
            Settings.Flag.SMART.on = smart;
            p.update(
                    stock(
                            StageFixture.amount(stacks[14], 64),
                            StageFixture.amount(stacks[32], 64),
                            StageFixture.amount(stacks[24], 64),
                            StageFixture.amount(stacks[12], 64)));
            if (!"C1".equals(p.current().category) || !p.current().workbench)
                throw new AssertionError("Expected cables first " + describe(p));
        }
        System.out.println("QOL_BRANCH_ASSEMBLY_MIXED_CATEGORIES_PASSED");
    }

    static void check() {
        Path original = Favorites.folder;
        boolean dirty = Client.dirty, smart = Settings.Flag.SMART.on;
        try {
            Favorites.folder = Files.createTempDirectory("qol-order");
            FavoriteRecipes.invalidate();
            Settings.Flag.SMART.on = true;
            ItemStack a = new ItemStack(Items.iron_ingot),
                    b = new ItemStack(Items.gold_ingot),
                    wire = new ItemStack(Items.string),
                    cable = new ItemStack(Items.lead),
                    rubber = new ItemStack(Items.leather),
                    rod = new ItemStack(Items.stick),
                    bolt = new ItemStack(Items.arrow),
                    screw = new ItemStack(Items.flint),
                    result = new ItemStack(Items.repeater);
            Recipe wires = make(wire, "mill", a),
                    cables = make(cable, "Верстак", wire, rubber),
                    rods = make(rod, "lathe", b),
                    bolts = make(bolt, "cutter", rod),
                    screws = make(screw, "Верстак", bolt),
                    goal = make(result, "Верстак", screw, cable);
            // Deliberately put the unrelated recipe between each producer and consumer.
            categorize(wires, "Провода");
            categorize(rods, "Стержни");
            categorize(screws, "Винты");
            categorize(cables, "Кабели");
            categorize(bolts, "Болты");
            Plan p = plan(goal, rods, wires, screws, bolts, cables);
            p.update(stock(a, b, rubber));
            checkOrder(p, wires, cables, rods, bolts, screws, goal);
            assertTrue(p.current().id.equals(wires.getRecipeId()));
            RecipeGraph g = new RecipeGraph(p);
            assertTrue(g.grouped && g.notes.size() == 6);
            for (int i = 0; i < g.notes.size(); i++)
                assertTrue(g.notes.get(i).cards.get(0).recipe.id.equals(p.sequence.get(i).id));
            assertTrue(g.wires.stream().filter(l -> l.path.vertical).count() >= 3);
            p.update(stock(wire, b, rubber));
            if (p.current() == null
                    || !p.current().workbench
                    || !cables.getRecipeId().equals(p.current().id))
                throw new AssertionError("Lost intermediate grid step: " + describe(p));
            assertTrue(
                    p.craftTrace()
                            .outputRecipes
                            .keySet()
                            .equals(Collections.singleton(cables.getRecipeId())));
            assertTrue(p.select(1) && p.current().id.equals(rods.getRecipeId()));
            p.update(stock(wire, b, rubber));
            assertTrue(p.current().id.equals(rods.getRecipeId()));
            assertTrue(p.select(-1) && p.current().workbench);
            p.update(stock(cable, b));
            assertTrue(p.current().id.equals(rods.getRecipeId()));
            p.update(stock(cable, rod));
            assertTrue(p.current().id.equals(bolts.getRecipeId()));
            p.update(stock(cable, bolt));
            assertTrue(p.current().workbench && p.current().id.equals(screws.getRecipeId()));
            p.update(stock(cable, screw));
            assertTrue(p.tasks.isEmpty() && !p.complete);
            p.update(stock(result));
            assertTrue(p.complete);
            p.update(stock(wire, b));
            assertTrue(
                    p.current().material != null
                            && Plan.same(p.current().output.itemStack, rubber));
            p.update(stock(b), Collections.singletonList(BookmarkItem.of(-60, cable.copy())));
            assertTrue(p.tasks.stream().noneMatch(s -> wires.getRecipeId().equals(s.id)));
            System.out.println("QOL_BRANCH_HUD_BENCH_STOCK_AND_SWITCH_PASSED");
            Recipe sheet = make(rubber, "press", new ItemStack(Items.slime_ball));
            Plan prep = plan(goal, rods, wires, screws, bolts, cables, sheet);
            prep.update(Collections.emptyList());
            checkOrder(prep, sheet, wires, cables, rods, bolts, screws, goal);
            Settings.Flag.SMART.on = false;
            prep.update(stock(wire, rubber, b));
            assertTrue(prep.current().id.equals(cables.getRecipeId()));
            // Two consumers compete for the same product. The one ready now wins,
            // even if the other category has an earlier rank.
            Recipe complex = make(rod, "lathe", wire, screw);
            Recipe parallel = make(screw, "cut", new ItemStack(Items.paper));
            Recipe end = make(result, "assembler", rod, cable);
            Plan fork = plan(end, complex, parallel, wires, cables);
            fork.update(Collections.emptyList());
            checkOrder(fork, wires, cables, parallel, complex, end);
            Recipe missing = make(rod, "lathe", wire, new ItemStack(Items.feather));
            Plan available = plan(end, missing, wires, cables);
            available.update(stock(a, rubber));
            checkOrder(available, wires, cables, missing, end);
            Settings.Flag.SMART.on = true;
            p.update(stock(bolt));
            assertTrue(p.current().id.equals(screws.getRecipeId()));
            System.out.println("QOL_BRANCH_COMPLEMENT_AND_NEAREST_FORK_PASSED");
            assembly();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            Favorites.folder = original;
            FavoriteRecipes.invalidate();
            Client.dirty = dirty;
            Settings.Flag.SMART.on = smart;
        }
    }
}
