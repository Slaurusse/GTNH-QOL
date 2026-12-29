package io.github.gtnhqol;

import static io.github.gtnhqol.RecipeGraph.*;

import java.util.*;

/** A category occupies exactly one row. Card coordinates remain in board space. */
final class Blueprint {
    static final int PAD = 126, PITCH = WIDTH + 2 * PAD, HEADER = 60, SEPARATION = 106;
    private static final int[] COLORS = {
        0xfff5d274, 0xff87d8f8, 0xff74e3be, 0xffc7a6fd, 0xffffa982, 0xfff29cbb
    };
    final String name;
    final List<Node> cards = new ArrayList<>();
    final Map<String, Long> totals = new LinkedHashMap<>();
    final Map<String, Port> items = new LinkedHashMap<>();

    int x, y, w, h, ink, index;

    Blueprint(String name) {
        this.name = name;
    }

    void place(int row, int top) {
        index = row + 1;
        ink = COLORS[row % COLORS.length];
        x = 0;
        y = top;
        w = cards.size() * PITCH;

        for (int i = 0; i < cards.size(); i++) {
            Node n = cards.get(i);
            n.note = this;
            n.x = x + PAD + PITCH * i;
            n.y = y + HEADER;
            h = Math.max(h, HEADER + n.height + 18);
            for (Port port : n.outputs) {
                if (port.amount <= 0) continue;
                String key = Plan.key(port.stack);
                totals.merge(key, port.amount, Math::addExact);
                items.putIfAbsent(key, port);
            }
        }
        w = Math.max(w, 306 + items.size() * 92);
    }

    boolean header(double px, double py) {
        return px >= x && px < x + w && py >= y && py < y + HEADER - 3;
    }

    void move(int left, int top) {
        for (Node n : cards) {
            n.x += left - x;
            n.y += top - y;
        }
        x = left;
        y = top;
    }

    static List<Blueprint> arrange(List<Node> nodes, Plan plan) {
        // Group by first use in the same execution order as the HUD. If a
        // category recurs, keep one note and preserve recipe order inside it.
        List<Node> ordered = new ArrayList<>(nodes);
        ordered.sort(Comparator.comparingInt(n -> n.recipe.position));
        Map<String, Blueprint> byName = new LinkedHashMap<>();
        for (Node n : ordered) {
            String name = plan.categoryTitle(n.recipe);
            Blueprint note = byName.computeIfAbsent(name, Blueprint::new);
            note.cards.add(n);
        }
        int top = 0, index = 0;
        for (Blueprint next : byName.values()) {
            next.place(index++, top);
            top += next.h + SEPARATION;
        }
        return new ArrayList<>(byName.values());
    }

    static void connections(List<Link> wires) {
        List<Link> adjacent = new ArrayList<>();
        for (Link l : wires) {
            Blueprint a = l.from.note, b = l.to.note;
            if (a == b) continue;
            l.path.shortcut = true;
            l.path.badge = false;
            if (b.index == a.index + 1
                    && b.y - (a.y + a.h) >= 92
                    && Math.abs(l.from.x - l.to.x) <= PITCH + 64) adjacent.add(l);
        }
        // Every arrow goes through one empty gap. Maintain the same order at
        // both ends and leave room for badges, including when a row is dragged.
        adjacent.sort(Comparator.comparingInt(l -> Math.abs(l.from.x - l.to.x)));
        List<Link> placed = new ArrayList<>();
        outer:
        for (Link l : adjacent) {
            Blueprint a = l.from.note, b = l.to.note;
            int shift = View.clamp((l.to.x - l.from.x) / 2, -112, 112);
            int x = l.from.x + WIDTH / 2 + shift, end = l.to.x + WIDTH / 2 - shift;
            for (Link q : placed) {
                if (q.from.note != a) continue;
                int left = x - q.path.x0, right = end - q.path.x1;
                if (Math.min(left, right) < 96 && Math.max(left, right) > -96) continue outer;
            }
            l.path.betweenRows(x, a.y + a.h, end, b.y);
            placed.add(l);
        }
    }
}
