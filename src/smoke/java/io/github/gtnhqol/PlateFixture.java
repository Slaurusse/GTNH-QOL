package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.*;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

final class PlateFixture {
    static ItemStack plates(int count) {
        return new ItemStack(Items.flower_pot, count).setStackDisplayName("Стальная пластина");
    }

    static ItemStack ingots(int count) {
        return new ItemStack(Items.ghast_tear, count).setStackDisplayName("Стальной слиток");
    }

    static void stock(int metal, int sheet) {
        Client.stock.clear();
        if (metal > 0) Client.stock.add(BookmarkItem.of(-50, ingots(metal)));
        if (sheet > 0) Client.stock.add(BookmarkItem.of(-50, plates(sheet)));
    }

    static void check() throws Exception {
        boolean smart = SMART.on, fav = FAVORITE_RECIPES.on, auto = AUTO.on, tools = TOOLS.on;
        java.nio.file.Path old = Favorites.folder;
        try {
            SMART.on = FAVORITE_RECIPES.on = AUTO.on = TOOLS.on = true;
            Favorites.folder = java.nio.file.Files.createTempDirectory("qol-plate");
            Client.store.clear();
            OreDictionary.registerOre("plateQolTestSteel", plates(1));
            OreDictionary.registerOre("ingotQolTestSteel", ingots(1));
            Recipe bend =
                    Recipe.of(
                            Arrays.asList(plates(1)),
                            "gt.recipe.metalbender",
                            Arrays.asList(ingots(1)));
            Recipe recover =
                    Recipe.of(
                            Arrays.asList(ingots(1)),
                            "codechicken.nei.recipe.FurnaceRecipeHandler",
                            Arrays.asList(plates(1)));
            Recipe cast =
                    Recipe.of(
                            Arrays.asList(plates(1)),
                            "gt.recipe.fluidsolidifier",
                            Arrays.asList(new ItemStack(Items.water_bucket)));
            Recipe end =
                    Recipe.of(
                            Arrays.asList(new ItemStack(Items.compass)),
                            "test.assembler",
                            Arrays.asList(ingots(22), plates(13)));
            Plan template = Recipes.single(bend, "NEI");
            template.update(Collections.emptyList());
            Favorites.save(template, "Стальная пластина");
            Plan p = Recipes.single(end, "NEI");
            stock(22, 6);
            Client.calculate(p);
            assertTrue(p.favoriteSteps.contains(bend.getRecipeId()));
            assertTrue(p.wouldLoop(recover));
            assertTrue(
                    Recipes.reverseMaterial(Plan.make(recover, 0))
                            && Recipes.reverseMaterial(Plan.make(cast, 0)));
            assertTrue(!Recipes.reverseMaterial(Plan.make(bend, 0)));
            shortage(p);
            // Old saved plans marked both accidental routes as tool dependencies.
            p.choose(null, recover, true);
            p.choose(null, cast, true);
            p.toolSteps.add(recover.getRecipeId());
            p.toolSteps.add(cast.getRecipeId());
            Plan resumed = Favorites.decode(Favorites.encode(p, "Проверка"), true);
            Client.calculate(resumed);
            assertTrue(resumed.extra.isEmpty() && resumed.toolSteps.isEmpty());
            shortage(resumed);
            assertTrue(!Recipes.expand(resumed, Client.stock));
            assertTrue(resumed.extra.isEmpty());
            System.out.println("QOL_PLATE_RECOVERY_RESTORE_AND_SHORTAGE_PASSED");

            Storage.Box one = new Storage.Box();
            one.contents.add(BookmarkItem.of(-60, plates(1)));
            Client.store.remember(one);
            stock(22, 5);
            Client.calculate(resumed);
            assertEquals(1, resumed.current().toCollect());
            assertEquals(7, resumed.current().material.free());
            assertEquals(
                    1,
                    resumed.tasks.stream()
                            .filter(s -> Plan.same(s.output.itemStack, plates(1)))
                            .count());
            Client.store.clear();
            stock(29, 6);
            Client.calculate(resumed);
            assertTrue(resumed.pausedPlates.isEmpty());
            assertTrue(bend.getRecipeId().equals(resumed.current().id));
            assertEquals(7, resumed.current().runs);
            stock(22, 6);
            Client.calculate(resumed);
            shortage(resumed);
            resumed.choose(bend.getRecipeId(), bend, false);
            Client.calculate(resumed);
            assertTrue(resumed.pausedPlates.isEmpty());
            assertTrue(Plan.same(ingots(1), resumed.current().output.itemStack));
            assertEquals(7, resumed.current().remaining());
            assertTrue(Favorites.list().size() == 1);
            System.out.println("QOL_PLATE_STOCK_RESUME_AND_MANUAL_OVERRIDE_PASSED");
        } finally {
            Client.store.clear();
            Client.stock.clear();
            SMART.on = smart;
            FAVORITE_RECIPES.on = fav;
            AUTO.on = auto;
            TOOLS.on = tools;
            Favorites.folder = old;
            FavoriteRecipes.invalidate();
        }
    }

    static void shortage(Plan plan) {
        if (!"Нужно 7 · Стальная пластина".equals(plan.currentHint()))
            throw new AssertionError(
                    "Expected 7 plates, got "
                            + plan.currentHint()
                            + " jobs "
                            + plan.steps.size()
                            + " paused "
                            + plan.pausedPlates.size());
        assertTrue(plan.current().material != null);
        assertEquals(6, plan.current().have);
        assertEquals(13, plan.current().want);
        assertEquals(
                1,
                plan.tasks.stream().filter(s -> Plan.same(s.output.itemStack, plates(1))).count());
        assertTrue(
                plan.needs.stream()
                        .noneMatch(n -> n.free() > 0 && !Plan.same(n.item.itemStack, plates(1))));
        assertTrue(
                plan.craftTrace().recipeResults.stream()
                        .noneMatch(r -> Plan.same(r.itemStack, plates(1))));
    }
}
