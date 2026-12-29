package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;

import net.minecraft.item.ItemStack;

import java.util.*;

/** One card per recipe, with independent full-batch quantities and live work remaining. */
final class RecipeGraph {
    static final int WIDTH = 320, ROW = 44, TOP = 54, GAP = 152, RAIL = 116;
    final Plan plan;
    final int revision, batch;
    final boolean hideTools;
    final List<Node> nodes = new ArrayList<>();
    final List<Link> wires = new ArrayList<>();
    final Map<RecipeId, Node> byId = new LinkedHashMap<>();
    final List<Plan.Need> materials = new ArrayList<>();
    final Map<Plan.Need, Node> uses = new IdentityHashMap<>();
    private int calculation = -1, nextIcon;
    Node goal;
    final StageSummary summary;
    List<StageSummary.Group> sections;
    boolean grouped;
    List<Blueprint> notes = Collections.emptyList();

    static final class Port {
        final ItemStack stack;
        final String name;
        final long amount;
        final boolean reusable;
        int tint;
        final List<Node> links = new ArrayList<>();

        Port(BookmarkItem item, ItemStack chosen, long runs, boolean input) {
            stack = chosen;
            name = Plan.label(chosen);
            reusable = input && HudInputs.reused(item, chosen);
            amount = reusable ? 1 : item.getStackSize(item.getAmount(runs, chosen));
        }
    }

    static final class Node {
        final Plan.Step recipe;
        final int index;
        final boolean target;
        boolean fromFavorite;
        final List<Port> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        final List<Link> consumers = new ArrayList<>();
        int x, y, level, height, row, number;
        Plan.Step live;
        Blueprint note;

        Node(Plan.Step step, int index, boolean target) {
            recipe = step;
            this.index = index;
            this.target = target;
        }

        int portY(int index) {
            return y + TOP + index * ROW + ROW / 2;
        }

        long remaining() {
            return live == null ? 0 : live.runs;
        }

        boolean ready() {
            return remaining() == 0 && (live == null || live.pickup == 0);
        }

        int output(BookmarkItem item) {
            for (int i = 0; i < outputs.size(); i++)
                if (Plan.same(item.itemStack, outputs.get(i).stack)) return i;
            outputs.add(new Port(item, item.itemStack, recipe.runs, false));
            return outputs.size() - 1;
        }
    }

    static final class Link {
        final Node from, to;
        final int output, input;
        final ArrowFlow path = new ArrowFlow();

        Link(Node from, int output, Node to, int input) {
            this.from = from;
            this.output = output;
            this.to = to;
            this.input = input;
            from.outputs.get(output).links.add(to);
            to.inputs.get(input).links.add(from);
            from.consumers.add(this);
        }
    }

    RecipeGraph(Plan active) {
        plan = active;
        revision = plan.revision;
        batch = plan.batch;
        hideTools = Settings.Flag.HIDE_TOOLS.on;
        // Already-owned items should not erase their upstream recipes from the diagram.
        Plan full = new Plan(plan.source, plan.entries, plan.collapsed);
        full.targets.clear();
        full.targets.putAll(plan.targets);
        full.batch = batch;
        full.toolSteps.addAll(plan.toolSteps);
        full.update(Collections.emptyList());
        for (Plan.Step step : full.visibleSteps) {
            Node node = new Node(step, nodes.size(), plan.targets.containsKey(step.id));
            node.fromFavorite = plan.favoriteSteps.contains(step.id);
            node.output(step.output);
            nodes.add(node);
            byId.put(step.id, node);
            if (node.target && goal == null) goal = node;
        }
        if (nodes.isEmpty())
            throw new IllegalArgumentException(Lang.t("recipe_graph.no_recipes_to_display"));
        if (goal == null) goal = nodes.get(nodes.size() - 1);
        for (Node node : nodes) {
            for (BookmarkItem b : node.recipe.visibleInputs) {
                int slot = node.inputs.size();
                node.inputs.add(new Port(b, node.recipe.icon(b), node.recipe.runs, true));
                BookmarkItem producer = node.recipe.producers.get(b);
                Node source = producer == null ? null : byId.get(producer.recipeId);
                if (source != null && source != node)
                    wires.add(new Link(source, source.output(producer), node, slot));
            }
        }
        for (BookmarkItem item : plan.entries) {
            if (item.type != BookmarkItem.BookmarkItemType.RESULT) continue;
            Node node = byId.get(item.recipeId);
            if (node != null) node.output(item);
        }
        for (Node node : nodes)
            node.height =
                    TOP + Math.max(3, Math.max(node.inputs.size(), node.outputs.size())) * ROW + 21;
        summary = new StageSummary(nodes);
        grouped = nodes.stream().anyMatch(n -> !FavoriteLibrary.NONE.equals(n.recipe.category));
        arrange();
        refresh();
    }

    boolean outdated() {
        return revision != plan.revision
                || batch != plan.batch
                || hideTools != Settings.Flag.HIDE_TOOLS.on;
    }

    void refresh() {
        if (calculation == plan.calculation) return;
        calculation = plan.calculation;
        for (Node n : nodes) n.live = null;
        for (Plan.Step s : plan.steps) {
            Node n = byId.get(s.id);
            if (n != null) n.live = s;
        }
        materials.clear();
        uses.clear();
        for (Plan.Need n : plan.needs)
            if (!n.hidden) {
                materials.add(n);
                Node consumer = byId.get(n.item.recipeId);
                if (consumer == null) {
                    outer:
                    for (Node node : nodes)
                        for (Port p : node.inputs)
                            if (Plan.same(p.stack, n.item.itemStack)) {
                                consumer = node;
                                break outer;
                            }
                }
                uses.put(n, consumer);
            }
    }

    void icons() {
        int count = 0;
        while (nextIcon < nodes.size() && count < 8) {
            RecipeId id = nodes.get(nextIcon++).recipe.id;
            if (plan.icons.containsKey(id)) continue;
            MachineIcon.cache(plan, id);
            count++;
            if (id.getHandlerName() != null && id.getHandlerName().startsWith("gt.recipe.")) break;
        }
    }

    void arrange() {
        for (Node n : nodes) {
            n.note = null;
            n.number = n.index + 1;
        }
        notes = Collections.emptyList();
        if (grouped) {
            for (Link l : wires) l.path.reset();
            notes = Blueprint.arrange(nodes, plan);
            int next = 1;
            for (Blueprint note : notes) for (Node n : note.cards) n.number = next++;
            FlowLayout.assignColors(nodes);
            connect();
        } else FlowLayout.arrange(nodes, wires);
        sections = summary.byRow(notes);
    }

    void connect() {
        FlowLayout.connect(nodes, wires);
        if (grouped) Blueprint.connections(wires);
    }
}
