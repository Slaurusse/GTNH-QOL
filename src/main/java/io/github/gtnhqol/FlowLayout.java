package io.github.gtnhqol;

import static io.github.gtnhqol.RecipeGraph.*;

import java.util.*;

/** Place parallel production chains in at most three rows, extending the board horizontally. */
final class FlowLayout {
    private static final int[] INKS = {
        0x58cef8, 0xffb655, 0xaf8bff, 0x55dfae, 0xff7c99, 0xa9d968, 0x779fff, 0xf58ade, 0x50e4df,
        0xff885b, 0xf0dd6b, 0x91c5ad
    };

    private FlowLayout() {}

    static void arrange(List<Node> nodes, List<Link> wires) {
        for (Link l : wires) l.path.reset();
        List<List<Link>> parents = new ArrayList<>();
        int[] pending = new int[nodes.size()], depth = new int[nodes.size()];
        ArrayDeque<Node> topo = new ArrayDeque<>();
        for (Node n : nodes) {
            n.level = -1;
            n.row = 1;
            parents.add(new ArrayList<>());
        }
        for (Link l : wires) parents.get(l.to.index).add(l);
        for (Node n : nodes)
            if ((pending[n.index] = parents.get(n.index).size()) == 0) topo.addLast(n);
        while (!topo.isEmpty()) {
            Node n = topo.removeFirst();
            for (Link l : n.consumers) {
                int j = l.to.index;
                depth[j] = Math.max(depth[j], depth[n.index] + 1);
                if (--pending[j] == 0) topo.addLast(l.to);
            }
        }
        List<Node> ready = new ArrayList<>();
        for (Node n : nodes) if ((pending[n.index] = n.consumers.size()) == 0) ready.add(n);
        int level = 0, count = 0;
        int[] heights = new int[3];
        while (count < nodes.size()) {
            if (ready.isEmpty()) {
                // A custom NEI cycle cannot be laid out in dependency order.
                for (Node n : nodes)
                    if (n.level < 0) {
                        ready.add(n);
                        break;
                    }
            }
            List<Node> placed = new ArrayList<>();
            boolean[] used = new boolean[3];
            for (int i = 0; i < 3 && !ready.isEmpty(); i++) {
                // Continue each parallel chain before filling spare rows with side branches.
                int choice = 0, score = Integer.MIN_VALUE;
                for (int j = 0; j < ready.size(); j++) {
                    Node candidate = ready.get(j);
                    int weight = priority(candidate, level, depth, used);
                    if (weight > score
                            || (weight == score && candidate.index < ready.get(choice).index)) {
                        score = weight;
                        choice = j;
                    }
                }
                Node n = ready.remove(choice);
                Link next = nearest(n);
                int row = next == null ? 1 : next.to.row;
                if (used[row]) {
                    int best = 9999;
                    for (int candidate = 0; candidate < 3; candidate++)
                        if (!used[candidate]) {
                            int cost = Math.abs(row - candidate) * 100;
                            if (next != null) {
                                if (candidate < row) cost += next.input * 6;
                                else cost += (next.to.inputs.size() - 1 - next.input) * 6;
                                for (Node other : placed) {
                                    Link edge = nearest(other);
                                    if (edge != null
                                            && next.to == edge.to
                                            && (candidate - other.row) * (next.input - edge.input)
                                                    < 0) cost += 500;
                                }
                            }
                            if (cost < best) {
                                best = cost;
                                n.row = candidate;
                            }
                        }
                } else n.row = row;
                n.level = level;
                used[n.row] = true;
                placed.add(n);
                count++;
                heights[n.row] = Math.max(heights[n.row], n.height);
            }
            for (Node n : placed)
                for (Link l : parents.get(n.index))
                    if (--pending[l.from.index] == 0 && l.from.level < 0) ready.add(l.from);
            level++;
        }
        for (Node n : nodes) {
            n.x = (level - 1 - n.level) * (WIDTH + GAP);
            n.y = 0;
            for (int j = 0; j < n.row; j++) if (heights[j] > 0) n.y += heights[j] + 56;
        }
        assignColors(nodes);
        connect(nodes, wires);
    }

    private static Link nearest(Node n) {
        Link best = null;
        for (Link l : n.consumers)
            if (l.to.level >= 0 && (best == null || l.to.level > best.to.level)) best = l;
        return best;
    }

    private static int priority(Node n, int column, int[] depth, boolean[] used) {
        Link l = nearest(n);
        int continuity = l != null && l.to.level == column - 1 ? (used[l.to.row] ? 6 : 36) : 0;
        return depth[n.index] * 4 + continuity + (n.target ? 50 : 0);
    }

    static void assignColors(List<Node> nodes) {
        int[] counts = new int[INKS.length];
        Map<Port, Integer> colors = new IdentityHashMap<>();
        List<Node> order = new ArrayList<>(nodes);
        order.sort(Comparator.comparingInt((Node n) -> n.x).thenComparingInt(n -> n.y));
        for (Node n : order)
            for (int i = 0; i < n.outputs.size(); i++) {
                Port out = n.outputs.get(i);
                if (out.links.isEmpty()) continue;
                int[] cost = counts.clone();
                for (Node target : out.links)
                    for (Port p : target.inputs)
                        if (colors.containsKey(p)) cost[colors.get(p)] += 500;
                for (Port p : n.inputs) if (colors.containsKey(p)) cost[colors.get(p)] += 50;
                int k = 0;
                for (int j = 1; j < cost.length; j++) if (cost[j] < cost[k]) k = j;
                counts[k]++;
                out.tint = INKS[k];
                for (Link l : n.consumers)
                    if (l.output == i) {
                        Port p = l.to.inputs.get(l.input);
                        p.tint = out.tint;
                        colors.put(p, k);
                    }
            }
    }

    // Prefer short, level links. A crossing or a line through a card becomes a numbered
    // input arrow. Both ends are still live navigation targets; nothing is removed from the plan.
    static void connect(List<Node> nodes, List<Link> wires) {
        List<Link> direct = new ArrayList<>();
        for (Link l : wires) l.path.update(l);
        List<Link> byLength = new ArrayList<>(wires);
        byLength.sort(Comparator.comparingDouble(l -> l.path.length));
        outer:
        for (Link l : byLength) {
            ArrowFlow path = l.path;
            path.shortcut = true;
            if (l.from.note != l.to.note || path.x1 - path.x0 < 50) continue;
            for (Node n : nodes) if (n != l.from && n != l.to && path.crosses(n)) continue outer;
            for (Link q : direct) if (path.crosses(q.path)) continue outer;
            path.shortcut = false;
            direct.add(l);
        }
        // A newly shortened link may add a badge next to another diagonal.
        ArrayDeque<Link> badges = new ArrayDeque<>();
        for (Link l : wires) if (l.path.shortcut) badges.addLast(l);
        while (!badges.isEmpty()) {
            ArrowFlow badge = badges.removeFirst().path;
            java.awt.geom.Rectangle2D bounds =
                    new java.awt.geom.Rectangle2D.Double(badge.x1 - 115, badge.y1 - 19, 115, 38);
            for (Link l : direct) {
                ArrowFlow p = l.path;
                if (!p.shortcut && p.hits(bounds)) {
                    p.shortcut = true;
                    badges.addLast(l);
                }
            }
        }

        // Show intermediate item badges only in free space, never covering another arrow.
        List<java.awt.geom.Rectangle2D> occupied = new ArrayList<>();
        for (Link l : wires)
            if (l.path.shortcut)
                occupied.add(
                        new java.awt.geom.Rectangle2D.Double(
                                l.path.x1 - 115, l.path.y1 - 19, 115, 38));
        outer:
        for (Link l : direct) {
            ArrowFlow p = l.path;
            if (p.shortcut || p.x1 - p.x0 < 132) continue;
            java.awt.geom.Rectangle2D badge =
                    new java.awt.geom.Rectangle2D.Double(p.midX - 39, p.midY - 21, 78, 42);
            for (Node n : nodes) if (badge.intersects(n.x, n.y, WIDTH, n.height)) continue outer;
            for (java.awt.geom.Rectangle2D r : occupied) if (badge.intersects(r)) continue outer;
            for (Link q : direct)
                if (l != q && !q.path.shortcut && q.path.hits(badge)) continue outer;
            occupied.add(badge);
            p.badge = true;
        }
    }
}
