package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ScreenShotHelper;

import org.lwjgl.opengl.GL11;

import java.nio.file.*;
import java.util.*;

/** In-memory demonstration with a temporary library and vanilla item textures. */
final class StageFixture {
    static ItemStack amount(ItemStack in, int count) {
        ItemStack copy = in.copy();
        copy.stackSize = count;
        return copy;
    }

    static void check(Minecraft mc, ScaledResolution size) {
        Path original = Favorites.folder;
        boolean dirty = Client.dirty;
        try {
            Favorites.folder = Files.createTempDirectory("qol-stage-demo");
            FavoriteRecipes.invalidate();
            ItemStack red = new ItemStack(Items.redstone).setStackDisplayName("Красная пыль"),
                    stick = new ItemStack(Items.stick).setStackDisplayName("Палка"),
                    torch =
                            new ItemStack(Blocks.redstone_torch)
                                    .setStackDisplayName("Красный факел"),
                    stone = new ItemStack(Blocks.stone).setStackDisplayName("Камень"),
                    goal = new ItemStack(Items.repeater).setStackDisplayName("Повторитель"),
                    board = new ItemStack(Blocks.planks).setStackDisplayName("Дубовые доски"),
                    cobble = new ItemStack(Blocks.cobblestone).setStackDisplayName("Булыжник");
            Recipe[] recipes = {
                Recipe.of(
                        Arrays.asList(goal),
                        "Сборочная машина",
                        Arrays.asList(amount(torch, 2), red, amount(stone, 3))),
                Recipe.of(Arrays.asList(torch), "Верстак", Arrays.asList(stick, red.copy())),
                Recipe.of(
                        Arrays.asList(amount(stick, 4)),
                        "Верстак",
                        Arrays.asList(amount(board, 2))),
                Recipe.of(Arrays.asList(stone), "Печь", Arrays.asList(cobble))
            };
            List<BookmarkItem> entries = new ArrayList<>();
            String[] categories = {"Автоматика", "Компоненты", "Заготовки", "Заготовки"};
            for (int i = 0; i < recipes.length; i++) {
                entries.addAll(Plan.make(recipes[i], i == 0 ? 8 : 1));
                Plan p = Recipes.single(recipes[i], "Этап");
                p.update(Collections.emptyList());
                Favorites.Entry saved = Favorites.save(p, Plan.label(p.goal().output.itemStack));
                FavoriteLibrary lib = new FavoriteLibrary();
                lib.assign(
                        lib.entries.stream().filter(e -> e.id.equals(saved.id)).findFirst().get(),
                        lib.categories.contains(categories[i])
                                ? categories[i]
                                : lib.name(null, categories[i]));
            }
            Plan plan = new Plan("Демонстрация", entries, Collections.emptySet());
            plan.update(Collections.emptyList());
            RecipeBoard b = new RecipeBoard(plan, null);
            b.resize(size.getScaledWidth(), size.getScaledHeight());
            for (RecipeGraph.Node n : b.graph.nodes) {
                boolean end = n.target, oven = n.recipe.id.equals(recipes[3].getRecipeId());
                plan.icons.put(
                        n.recipe.id,
                        new MachineIcon(
                                new ItemStack(
                                        end
                                                ? Blocks.dispenser
                                                : oven ? Blocks.furnace : Blocks.crafting_table),
                                end ? 1 : 0));
            }
            StageSummary.Component item =
                    b.graph.summary.groups.stream()
                            .flatMap(g -> g.items.stream())
                            .filter(c -> Plan.same(c.stack, red))
                            .findFirst()
                            .get();
            assertTrue(
                    item.amount == 24
                            && item.uses.size() == 2
                            && item.uses.get("Верстак").amount == 16
                            && item.uses.get("Сборочная машина").amount == 8);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            b.drawScreen(0, 0, 1);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-stages.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            assertTrue(b.graph.sections.get(1).note == b.graph.notes.get(0));
            assertTrue(b.graph.sections.get(1).items.size() == 2);
            double zoom = b.zoom, px = b.panX, py = b.panY;
            b.fitAll();
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            b.drawScreen(0, 0, 1);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    "qol-blueprint.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
            b.zoom = zoom;
            b.panX = px;
            b.panY = py;
            b.drawScreen(0, 0, 1);
            assertTrue(b.graph.notes.size() == 3 && b.graph.grouped);
            Blueprint group = b.graph.notes.get(0);
            assertTrue(
                    group.cards.size() == 2
                            && group.totals.size() == 2
                            && group.name.equals("Заготовки"));
            RecipeGraph.Node a = group.cards.get(0), c = group.cards.get(1);
            assertTrue(a.y == c.y && a.x + RecipeGraph.WIDTH < c.x);
            for (int i = 1; i < b.graph.notes.size(); i++) {
                Blueprint before = b.graph.notes.get(i - 1);
                assertTrue(before.y + before.h < b.graph.notes.get(i).y);
            }
            assertTrue(b.graph.wires.stream().anyMatch(l -> l.path.vertical && l.path.badge));
            int left = a.x, right = c.x;
            int hx = b.screenX(group.x + 40), hy = b.screenY(group.y + 20);
            b.mouseClicked(hx, hy, 0);
            b.mouseClickMove(hx + 12, hy, 0, 10);
            b.mouseMovedOrUp(hx + 12, hy, 0);
            assertTrue(a.x > left && a.x - left == c.x - right && a.y == c.y);
            b.graph.arrange();
            b.drawScreen(0, 0, 1);
            RecipeGraph.Link exit =
                    b.graph.wires.stream()
                            .filter(l -> l.path.shortcut && l.from.note.index == 1)
                            .findFirst()
                            .get();
            b.mouseClicked(
                    b.screenX(exit.from.x + RecipeGraph.WIDTH + 60),
                    b.screenY(exit.from.portY(exit.output)),
                    0);
            assertTrue(b.selected == exit.to);
            b.mouseClicked(b.screenX(exit.path.x1 - 69), b.screenY(exit.path.y1), 0);
            b.mouseMovedOrUp(b.screenX(exit.path.x1 - 69), b.screenY(exit.path.y1), 0);
            assertTrue(b.selected == exit.from);
            b.toggleGrouping();
            b.drawScreen(0, 0, 1);
            assertTrue(!b.graph.grouped && b.graph.notes.isEmpty());
            System.out.println("QOL_BLUEPRINT_ROWS_DRAG_AND_BOTH_PORTS_PASSED");
            RecipeGraph.Link wire =
                    b.graph.wires.stream()
                            .filter(l -> l.path.badge && l.path.y0 == l.path.y1)
                            .findFirst()
                            .get();
            ArrowFlow path = wire.path;
            int x = b.screenX(path.midX), y = b.screenY(path.midY), y0 = path.midY;
            b.mouseClicked(x, y, 0);
            b.mouseClickMove(x, y - 12, 0, 10);
            b.mouseMovedOrUp(x, y - 12, 0);
            assertTrue(path.pinned() && path.midY < y0 && !path.shortcut);
            b.mouseClicked(b.screenX(path.midX), b.screenY(path.midY), 1);
            assertTrue(!path.pinned() && path.midY == y0);
            b.mouseClicked(74, RecipeBoard.BAR + 6, 0);
            assertTrue(!b.stages);
            System.out.println("QOL_STAGE_TOTAL_SPLIT_AND_WAYPOINT_DRAG_PASSED");
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            Favorites.folder = original;
            FavoriteRecipes.invalidate();
            Client.dirty = dirty;
        }
    }
}
