package io.github.gtnhqol;

import static io.github.gtnhqol.RecipeGraph.*;

import net.minecraft.item.ItemStack;

import java.util.*;

/** One batch-wide material balance. Incoming ports count consumption, never produced surplus. */
final class StageSummary {
    static final class Destination {
        final Node node;
        final Set<String> products = new LinkedHashSet<>();
        long amount;

        Destination(Node node) {
            this.node = node;
        }
    }

    static final class Component {
        final String name, category;
        final ItemStack stack;
        final boolean reusable;
        final Map<String, Destination> uses = new LinkedHashMap<>();
        Node producer;
        long amount;
        int stage;

        Component(Port port, Node producer, int stage) {
            name = port.name;
            stack = port.stack;
            category = FavoriteLibrary.category(stack);
            reusable = port.reusable;
            this.producer = producer;
            this.stage = stage;
        }

        void add(Node consumer, long count) {
            // Keep one tool, mould or programmed circuit across repeated operations.
            amount = reusable ? Math.max(amount, count) : Math.addExact(amount, count);
            Destination use =
                    uses.computeIfAbsent(
                            consumer.recipe.stationName(), k -> new Destination(consumer));
            use.amount = reusable ? Math.max(use.amount, count) : Math.addExact(use.amount, count);
            use.products.add(consumer.outputs.get(0).name);
        }

        Node focus() {
            return producer == null ? uses.values().iterator().next().node : producer;
        }
    }

    static final class Group {
        final int stage;
        final String title;
        final List<Component> items = new ArrayList<>();
        Blueprint note;

        Group(int stage, String name) {
            this.stage = stage;
            title = name;
        }
    }

    final List<Group> groups = new ArrayList<>();

    // Keep the side index in the same order as the notes, including a category
    // that produces both an early ingredient and a later assembly.
    List<Group> byRow(List<Blueprint> notes) {
        if (notes.isEmpty()) return groups;
        List<Group> result = new ArrayList<>();
        Map<Blueprint, Group> sections = new LinkedHashMap<>();
        Map<String, Group> names = new HashMap<>();
        for (Blueprint note : notes) {
            Group row = new Group(note.index, note.name);
            row.note = note;
            sections.put(note, row);
            names.put(note.name, row);
        }
        for (Group group : groups) {
            Group raw = new Group(0, group.title);
            for (Component item : group.items) {
                Group target =
                        item.producer == null
                                ? names.getOrDefault(item.category, raw)
                                : sections.get(item.producer.note);
                target.items.add(item);
            }
            if (!raw.items.isEmpty()) result.add(raw);
        }
        for (Group group : sections.values()) {
            if (group.items.isEmpty()) continue;
            group.items.sort(Comparator.comparingInt(c -> c.producer == null ? -1 : c.producer.x));
            result.add(group);
        }
        return result;
    }

    StageSummary(List<Node> nodes) {
        Map<String, Component> byItem = new LinkedHashMap<>();
        for (Node n : nodes) {
            for (Port port : n.inputs) {
                if (port.amount <= 0) continue;
                Node from = port.links.isEmpty() ? null : port.links.get(0);
                String key = (port.reusable ? "tool/" : "part/") + Plan.key(port.stack);
                Component item =
                        byItem.computeIfAbsent(
                                key,
                                k ->
                                        new Component(
                                                port, from, from == null ? 0 : from.recipe.stage));
                if (from != null && (item.producer == null || from.recipe.stage < item.stage)) {
                    item.producer = from;
                    item.stage = from.recipe.stage;
                }
                item.add(n, port.amount);
            }
        }
        Map<String, Group> sections = new LinkedHashMap<>();
        for (Component c : byItem.values()) {
            String name =
                    FavoriteLibrary.NONE.equals(c.category)
                            ? c.reusable
                                    ? Lang.t("stage_summary.tooling")
                                    : c.stage == 0
                                            ? Lang.t("stage_summary.raw_materials")
                                            : Lang.t("stage_summary.components")
                            : c.category;
            sections.computeIfAbsent(c.stage + "/" + name, k -> new Group(c.stage, name))
                    .items
                    .add(c);
        }
        groups.addAll(sections.values());
        groups.sort(
                Comparator.comparingInt((Group g) -> g.stage)
                        .thenComparingInt(g -> FavoriteLibrary.rank(g.title)));
        Group goals = new Group(-1, Lang.t("plan.plan_goal"));
        for (Node n : nodes)
            if (n.target) {
                Port out = n.outputs.get(0);
                Component product = new Component(out, n, n.recipe.stage);
                product.add(n, out.amount);
                goals.items.add(product);
            }
        if (!goals.items.isEmpty()) groups.add(goals);
    }
}
