package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.*;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;
import codechicken.nei.recipe.chain.RecipeChainIterator;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import java.util.*;

final class WorkbenchFixture {
    static ToolNotice warning;
    private static final String GRID = "codechicken.nei.recipe.ShapedRecipeHandler";

    static void check() throws Exception {
        boolean smart = SMART.on,
                hide = HIDE_TOOLS.on,
                search = STEP_SEARCH.on,
                favorites = FAVORITE_RECIPES.on;
        java.nio.file.Path folder = Favorites.folder;
        try {
            SMART.on = HIDE_TOOLS.on = STEP_SEARCH.on = FAVORITE_RECIPES.on = true;
            Favorites.folder = java.nio.file.Files.createTempDirectory("qol-ring");
            Client.stock.clear();
            ItemStack iron = new ItemStack(Items.iron_ingot, 2);
            ItemStack rod = new ItemStack(Items.stick);
            ItemStack ring =
                    new ItemStack(Items.gold_nugget).setStackDisplayName("Железное кольцо");
            ItemStack glass = new ItemStack(Items.quartz);
            ItemStack tank = new ItemStack(Items.bucket).setStackDisplayName("Цистерна");
            ItemStack hammer = toolStack(0, "Steel", 0);
            ItemStack file = toolStack(1, "Steel", 0);
            Recipe bend =
                    Recipe.of(
                            Arrays.asList(rod),
                            GRID,
                            Arrays.asList(new ItemStack(Items.iron_ingot)));
            Recipe make = Recipe.of(Arrays.asList(ring), GRID, Arrays.asList(hammer, file, rod));
            ItemStack pair = ring.copy();
            pair.stackSize = 2;
            Recipe assemble =
                    Recipe.of(
                            Arrays.asList(tank), "gt.recipe.assembler", Arrays.asList(glass, pair));
            Recipe finish =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.compass)), GRID, Arrays.asList(tank));

            List<BookmarkItem> rows = Plan.make(make, 1);
            rows.addAll(Plan.make(bend, 1));
            Plan saved = new Plan("NEI", rows, Collections.emptySet());
            saved.update(Collections.emptyList());
            Favorites.save(saved, "Железное кольцо");
            Plan tankPlan = Recipes.single(assemble, "NEI");
            Client.calculate(tankPlan);
            Favorites.save(tankPlan, "Цистерна");
            Plan p = Recipes.single(finish, "NEI");
            Client.calculate(p);
            assertTrue(p.favoriteSteps.contains(make.getRecipeId()));
            assertTrue(p.favoriteSteps.contains(assemble.getRecipeId()));
            assertTrue(!p.current().workbench && p.current().material != null);
            assertTrue(p.tasks.stream().noneMatch(s -> bend.getRecipeId().equals(s.id)));
            ItemStack[] inputs = {iron, glass, hammer, file};
            checkTools(p, iron, glass, hammer, file);
            for (ItemStack item : inputs) Client.stock.add(BookmarkItem.of(-50, item.copy()));
            Client.calculate(p);
            assertTrue(p.current().workbench && p.current().id.equals(make.getRecipeId()));
            assertEquals(2, p.tasks.size());
            assertEquals(2, p.current().remaining());
            assertEquals(2, p.current().runs);
            assertTrue(p.currentHint().equals("Сделать 2 · Железное кольцо"));
            assertTrue(p.tasks.get(1).id.equals(assemble.getRecipeId()));
            assertTrue(p.current().visibleInputs.size() == 1);
            Nearby nearby = new Nearby();
            nearby.collect(p);
            assertTrue(nearby.wanted.isEmpty());
            assertTrue(StepDemand.parts(p.current()).isEmpty());
            Map<Recipe.RecipeId, Long> submitted = queue(p, inputs);
            assertEquals(2, submitted.get(make.getRecipeId()));
            assertEquals(2, submitted.get(bend.getRecipeId()));
            assertTrue(
                    !submitted.containsKey(assemble.getRecipeId())
                            && !submitted.containsKey(finish.getRecipeId()));
            assertTrue(p.fresh().outputRecipes.containsKey(finish.getRecipeId()));
            assertTrue(p.targets.size() == 1 && p.batch == 1);
            Client.stock.add(BookmarkItem.of(-50, ring.copy()));
            Client.calculate(p);
            assertTrue(p.current().workbench && p.current().remaining() == 1);
            assertEquals(1, queue(p, iron, glass, hammer, file, ring).get(make.getRecipeId()));
            // Client.capture merges matching slots before passing stock to NEI.
            Client.stock.set(Client.stock.size() - 1, BookmarkItem.of(-50, pair.copy()));
            Client.calculate(p);
            if (p.current().workbench || !assemble.getRecipeId().equals(p.current().id))
                throw new AssertionError("Expected assembler, got " + p.currentHint());
            assertTrue(p.craftTrace().outputRecipes.containsKey(finish.getRecipeId()));
            Client.stock.add(BookmarkItem.of(-50, tank.copy()));
            Client.calculate(p);
            assertTrue(p.current() == null && !p.complete && p.currentHint().contains("Крафт NEI"));
            System.out.println("QOL_FAVORITE_RING_BEFORE_ASSEMBLER_PASSED");

            Recipe batch =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.stick, 4)),
                            GRID,
                            Arrays.asList(new ItemStack(Items.iron_ingot)));
            Recipe use =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.bucket)),
                            "test.assembler",
                            Arrays.asList(new ItemStack(Items.stick, 9)));
            rows = Plan.make(use, 1);
            rows.addAll(Plan.make(batch, 1));
            Plan batches = new Plan("NEI", rows, Collections.emptySet());
            for (int count = 0; count <= 9; count++) {
                ItemStack raw = new ItemStack(Items.iron_ingot, 5),
                        held = new ItemStack(Items.stick, count);
                List<BookmarkItem> stock = new ArrayList<>();
                stock.add(BookmarkItem.of(-50, raw));
                if (count > 0) stock.add(BookmarkItem.of(-50, held));
                batches.update(stock);
                if (count == 9) {
                    assertTrue(batches.current().id.equals(use.getRecipeId()));
                    continue;
                }
                assertTrue(batches.current().workbench);
                assertEquals((9 - count + 3) / 4, batches.current().runs);
                assertEquals(
                        (9 - count + 3) / 4, queue(batches, raw, held).get(batch.getRecipeId()));
            }
            batches.update(
                    Collections.emptyList(),
                    Collections.singletonList(BookmarkItem.of(-60, new ItemStack(Items.stick, 9))));
            assertTrue(!batches.current().workbench && batches.current().toCollect() == 9);
            SMART.on = false;
            batches.update(Collections.emptyList());
            assertTrue(
                    !batches.current().workbench
                            && batches.craftTrace().outputRecipes.containsKey(use.getRecipeId()));
            System.out.println("QOL_WORKBENCH_BATCH_AND_PICKUP_PASSED");
        } finally {
            SMART.on = smart;
            HIDE_TOOLS.on = hide;
            STEP_SEARCH.on = search;
            FAVORITE_RECIPES.on = favorites;
            Client.stock.clear();
            Favorites.folder = folder;
            FavoriteRecipes.invalidate();
        }
    }

    private static void checkTools(
            Plan p, ItemStack iron, ItemStack glass, ItemStack hammer, ItemStack file) {
        List<BookmarkItem> stock = new ArrayList<>();
        for (ItemStack item : new ItemStack[] {iron, glass, hammer})
            stock.add(BookmarkItem.of(-50, item.copy()));
        p.update(stock);
        if (!p.current().workbench || p.current().visibleInputs.size() != 1) {
            for (Plan.Step s : p.tasks)
                System.out.println(
                        "QOL_DEBUG_TASK "
                                + Plan.label(s.output.itemStack)
                                + " workbench="
                                + s.workbench
                                + " visible="
                                + s.visibleInputs.size()
                                + " pickup="
                                + s.pickup
                                + " want="
                                + s.want);
            throw new AssertionError("Unexpected workbench step " + p.currentHint());
        }
        if (!p.currentHint().equals("Не хватает · Напильник"))
            throw new AssertionError("Raw file: " + p.currentHint());
        assertTrue(p.toolNotice.recipe == null);
        warning = p.toolNotice;
        stock.add(BookmarkItem.of(-50, toolStack(1, "Steel", 1000)));
        p.update(stock);
        assertTrue(p.currentHint().contains("Напильник"));
        stock.remove(stock.size() - 1);
        Recipe makeFile =
                Recipe.of(
                        Arrays.asList(file.copy()),
                        GRID,
                        Arrays.asList(
                                new ItemStack(Items.brick, 2)
                                        .setStackDisplayName("Стальная пластина"),
                                new ItemStack(Items.bone)));
        p.choose(null, makeFile, true);
        p.toolSteps.add(makeFile.getRecipeId());
        p.update(stock);
        assertTrue(p.current().workbench);
        if (p.toolNotice == null || p.toolNotice.recipe == null || p.toolNotice.cost == null)
            throw new AssertionError("Hidden tool: " + p.currentHint());
        assertTrue(
                p.currentHint().contains("Напильник")
                        && p.currentHint().contains("Стальная пластина"));
        p.update(stock, Collections.singletonList(BookmarkItem.of(-60, file.copy())));
        assertTrue(
                p.currentHint().equals("Взять из хранилища · Напильник")
                        && p.requiredTool() != null);
        stock.add(
                BookmarkItem.of(
                        -50,
                        new ItemStack(Items.brick, 2).setStackDisplayName("Стальная пластина")));
        stock.add(BookmarkItem.of(-50, new ItemStack(Items.bone)));
        p.update(stock);
        assertTrue(p.currentHint().equals("Докрафт · Напильник"));
        stock.add(BookmarkItem.of(-50, file.copy()));
        p.update(stock);
        assertTrue(p.toolNotice == null && p.current().workbench);
        p.remove(makeFile.getRecipeId());
        Recipe mill =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.string)),
                        "test.wiremill",
                        Arrays.asList(new ItemStack(Items.iron_ingot)));
        Recipe later =
                Recipe.of(
                        Arrays.asList(new ItemStack(Items.book)),
                        GRID,
                        Arrays.asList(new ItemStack(Items.string), file.copy()));
        List<BookmarkItem> jobs = Plan.make(later, 1);
        jobs.addAll(Plan.make(mill, 1));
        Plan mixed = new Plan("NEI", jobs, Collections.emptySet());
        mixed.update(Collections.singletonList(BookmarkItem.of(-50, iron.copy())));
        assertTrue(mixed.current().id.equals(mill.getRecipeId()) && mixed.toolNotice == null);
        mixed.update(Collections.singletonList(BookmarkItem.of(-50, new ItemStack(Items.string))));
        assertTrue(mixed.toolNotice != null && mixed.toolNotice.name.equals("Напильник"));
        System.out.println("QOL_HIDDEN_FILE_NOTICE_AND_AUTOCRAFT_PASSED");
    }

    private static Map<Recipe.RecipeId, Long> queue(Plan p, ItemStack... inputs) {
        Plan.Trace t = p.craftTrace();
        t.createMasterRoot();
        RecipeChainIterator it = new RecipeChainIterator(t, Collections.emptyList());
        it.updateInventory(inputs);
        Map<Recipe.RecipeId, Long> result = new LinkedHashMap<>();
        while (it.hasNext()) result.putAll(it.next());
        return result;
    }
}
