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

import java.util.*;

/** Reproduce the fan-out of an assembly machine using vanilla substitutes in dev Forge. */
final class DenseFixture {
    static void check(Minecraft mc, ScaledResolution size) {
        int[][] edges = {
            {1, 2, 3, -1, 4, 5},
            {3, 6, 7, 8, 9},
            {-1, -1},
            {10, 16},
            {11, 3, 2, 12},
            {16, 13, 15},
            {3, 18, 19, 20},
            {2, 3, 8, 6, 21},
            {-1, -1},
            {22, 23, 24, 25, 26},
            {-1, -1},
            {-1, -1},
            {2, -1},
            {14, 28},
            {-1, -1},
            {-1, 29, 11, 30},
            {-1, 17},
            {-1, -1},
            {-1, -1},
            {-1, -1},
            {19},
            {8, 2, -1},
            {-1, 18, -1, 31},
            {18, -1, 8, 32},
            {33, 16},
            {-1, -1},
            {18, 27},
            {-1, -1},
            {19},
            {-1, 16},
            {11, -1},
            {-1},
            {-1, 34},
            {35, -1},
            {35},
            {-1, -1}
        };
        String[] labels =
                ("Сборочная машина|Роборука|Стальная пластина|Оловянный кабель|Корпус"
                     + " машины|Насос|Электромотор|Электропоршень|Стальной"
                     + " стержень|Электросхема|Оловянный провод|Железная пластина|Стальной"
                     + " корпус|Цистерна|Стекло|Ротор|Резиновая пластина|Резина|Медный"
                     + " провод|Медный стержень|Стальной стержень|Малая"
                     + " шестерня|Резистор|Конденсатор|Кабель|Стальной винт|Печатная"
                     + " плата|Подложка|Железное кольцо|Тонкий провод|Железный корпус|Угольная"
                     + " пыль|Фольга|Проволока|Алюминиевый стержень|Слиток")
                        .split("[|]");
        List<BookmarkItem> entries = new ArrayList<>();
        net.minecraft.item.Item[] icons = {
            Items.compass,
            Items.clock,
            Items.iron_ingot,
            Items.string,
            Items.minecart,
            Items.bucket,
            Items.repeater,
            Items.comparator,
            Items.stick,
            Items.emerald,
            Items.flint,
            Items.gold_ingot,
            Items.cauldron,
            Items.glass_bottle,
            Items.quartz,
            Items.shears,
            Items.leather,
            Items.slime_ball,
            Items.redstone,
            Items.blaze_rod,
            Items.bone,
            Items.fire_charge,
            Items.fireworks,
            Items.firework_charge,
            Items.feather,
            Items.arrow,
            Items.map,
            Items.paper,
            Items.lead,
            Items.fishing_rod,
            Items.iron_door,
            Items.gunpowder,
            Items.book,
            Items.netherbrick,
            Items.brick,
            Items.gold_nugget
        };
        List<ItemStack> results = new ArrayList<>();
        for (int i = 0; i < edges.length; i++)
            results.add(new ItemStack(icons[i]).setStackDisplayName(labels[i]));
        for (int i = 0; i < edges.length; i++) {
            List<ItemStack> input = new ArrayList<>();
            for (int p : edges[i])
                input.add(
                        p >= 0
                                ? results.get(p).copy()
                                : new ItemStack(Blocks.wool, 1, (i + input.size()) % 16));
            if (input.isEmpty()) input.add(new ItemStack(Blocks.log, 1, i % 4));
            entries.addAll(
                    Plan.make(
                            Recipe.of(
                                    Collections.singletonList(results.get(i)),
                                    "demo.machine." + i,
                                    input),
                            1));
        }
        Plan dense = new Plan("Демонстрация", entries, Collections.emptySet());
        dense.update(Collections.emptyList());
        RecipeBoard b = new RecipeBoard(dense, null);
        for (RecipeGraph.Node node : b.graph.nodes)
            dense.icons.put(
                    node.recipe.id,
                    new MachineIcon(
                            new ItemStack(
                                    node.index % 3 == 0 ? Blocks.furnace : Blocks.crafting_table),
                            0));
        assertTrue(b.graph.nodes.size() == 36);
        b.resize(size.getScaledWidth(), size.getScaledHeight());
        if (b.graph.grouped) b.toggleGrouping();
        Set<Integer> palette = new HashSet<>();
        int direct = 0;
        Set<Integer> rows = new HashSet<>();
        for (RecipeGraph.Node n : b.graph.nodes) rows.add(n.y);
        assertTrue(rows.size() <= 3);
        for (RecipeGraph.Link l : b.graph.wires) {
            assertTrue(l.from.x + RecipeGraph.WIDTH < l.to.x);
            int color = l.from.outputs.get(l.output).tint;
            assertTrue(color != 0 && l.to.inputs.get(l.input).tint == color);
            palette.add(color);
            assertTrue(l.path.distance(l, l.to.x, l.to.portY(l.input)) < 1);
            ArrowFlow p = l.path;
            if (!p.shortcut) {
                direct++;
                assertTrue(p.distance(l, (p.x0 + p.x1) * .5, (p.y0 + p.y1) * .5) < 1);
                for (RecipeGraph.Link q : b.graph.wires)
                    if (q != l && !q.path.shortcut) assertTrue(!p.crosses(q.path));
            } else assertTrue(p.distance(l, p.x1 - 40, p.y1) < 1);
            for (RecipeGraph.Node node : b.graph.nodes) {
                if (node != l.from && node != l.to) {
                    for (int y = 4; y < node.height; y += 6)
                        assertTrue(l.path.distance(l, node.x + 155, node.y + y) > 3);
                }
            }
        }
        System.out.println(
                "QOL_GRAPH_SAMPLE "
                        + b.graph.nodes.size()
                        + " cards "
                        + b.graph.wires.size()
                        + " arrows "
                        + palette.size()
                        + " colors "
                        + direct
                        + " direct");
        assertTrue(direct >= 12);
        assertTrue(palette.size() >= 8 && b.graph.wires.size() >= 52);
        for (int i = 0; i < 2; i++) {
            if (i == 1) {
                b.panX = b.cx() - (b.graph.goal.x + RecipeGraph.WIDTH) * .35 / 2;
                b.panY = b.cy() - b.worldY(b.cy()) * .35;
                b.zoom = .35;
            }
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            b.drawScreen(0, 0, 1);
            ScreenShotHelper.saveScreenshot(
                    mc.mcDataDir,
                    i == 0 ? "qol-dense.png" : "qol-dense-zoom.png",
                    mc.displayWidth,
                    mc.displayHeight,
                    mc.getFramebuffer());
        }
        RecipeGraph.Link jump =
                b.graph.wires.stream().filter(l -> l.path.shortcut).findFirst().get();
        b.focus(jump.to, false);
        int px = b.screenX(jump.path.x1 - 56), py = b.screenY(jump.path.y1);
        b.mouseClicked(px, py, 0);
        b.drawScreen(px, py, 1);
        b.mouseMovedOrUp(px, py, 0);
        assertTrue(b.selected == jump.from);
        b.mouseClicked(px, py, 1);
        assertTrue(b.selected == jump.to);
        RecipeGraph.Link directLink =
                b.graph.wires.stream().filter(l -> !l.path.shortcut).findFirst().get();
        b.focus(directLink.from, false);
        px = b.screenX(directLink.from.x + 130);
        py = b.screenY(directLink.from.y + 18);
        int before = directLink.path.y0;
        b.mouseClicked(px, py, 0);
        b.mouseClickMove(px, py + 57, 0, 50);
        b.mouseMovedOrUp(px, py + 57, 0);
        assertTrue(
                directLink.path.y0 != before
                        && directLink.path.y0 == directLink.from.portY(directLink.output));
        System.out.println("QOL_ARROW_CLICK_DRAG_AND_RETURN_PASSED");
        System.out.println("QOL_DENSE_LAYOUT_COLORS_AND_PORTS_PASSED");
        for (RecipeGraph.Node n : b.graph.nodes) n.recipe.category = "Тест " + n.index % 7;
        b.toggleGrouping();
        assertTrue(b.graph.notes.size() == 7);
        int rowBottom = -1, number = 0;
        for (Blueprint group : b.graph.notes) {
            assertTrue(group.y > rowBottom);
            rowBottom = group.y + group.h;
            int last = -1;
            for (RecipeGraph.Node n : group.cards) {
                assertTrue(n.y == group.y + Blueprint.HEADER && n.x > last && n.number == ++number);
                last = n.x + RecipeGraph.WIDTH;
                assertTrue(last < group.x + group.w && n.y + n.height < rowBottom);
            }
        }
        assertTrue(number == 36);
        for (RecipeGraph.Link l : b.graph.wires) {
            ArrowFlow p = l.path;
            if (p.shortcut) continue;
            for (RecipeGraph.Node n : b.graph.nodes) {
                if (n == l.to || n == l.from) continue;
                assertTrue(
                        !p.hits(
                                new java.awt.geom.Rectangle2D.Double(
                                        n.x, n.y, RecipeGraph.WIDTH, n.height)));
            }
            if (p.vertical)
                for (RecipeGraph.Link q : b.graph.wires) {
                    if (q == l || !q.path.vertical) continue;
                    assertTrue(
                            !java.awt.geom.Line2D.linesIntersect(
                                    p.x0, p.y0, p.x1, p.y1, q.path.x0, q.path.y0, q.path.x1,
                                    q.path.y1));
                }
        }
        b.drawScreen(0, 0, 1);
        System.out.println("QOL_BLUEPRINT_DENSE_ROWS_AND_CLEARANCE_PASSED");
    }
}
