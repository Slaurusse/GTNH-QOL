package io.github.gtnhqol;

import java.util.*;

/** All positions are in logical Minecraft GUI units. No direct framebuffer coordinates. */
final class View {
    static class Rect {
        final int x, y, w, h;

        Rect(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean has(int px, int py) {
            return x <= px && px < x + w && y <= py && py < y + h;
        }

        boolean overlaps(Rect b) {
            return x < b.x + b.w + 3 && x + w + 3 > b.x && y < b.y + b.h + 3 && y + h + 3 > b.y;
        }
    }

    static int clamp(int x, int lo, int hi) {
        return Math.max(lo, Math.min(hi, x));
    }

    static final class Hud extends Rect {
        final int rows, rowHeight, inputs;

        Hud(int x, int w, int rows, int rowHeight, int inputs) {
            super(x, 6, w, 36 + rows * rowHeight);
            this.inputs = inputs;
            this.rows = rows;
            this.rowHeight = rowHeight;
        }

        Hud withInputs(int width, int desired, boolean left) {
            int space = Math.min(desired, width / 2 - 18 - w);
            return space < 62
                    ? this
                    : new Hud(left ? x : x - space, w + space, rows, rowHeight, space);
        }

        int top(int index) {
            return y + 21 + (rows - index - 1) * rowHeight;
        }
    }

    static Hud hud(int width, int height, int count, boolean left) {
        // Keep the normal padding while it fits. Reserve the cursor help strip even
        // when hidden, so toggling the cursor never moves a row out from under it.
        int w = Math.min(224, width - 12);
        int available = Math.max(0, height - 68);
        int rows = Math.min(count, available / 25);
        int rowHeight = rows == 0 ? 34 : Math.min(34, available / rows);
        return new Hud(left ? 6 : width - w - 6, w, rows, rowHeight, 0);
    }

    static Rect craftHint(int width, int guiTop) {
        // The NEI subset selector occupies the top 20 logical pixels. Stay inside
        // the central strip between NEI's side panels, above the inventory slots.
        int w = Math.min(172, width - 12);
        if (guiTop < 37 || w < 90) return null;
        int h = guiTop >= 58 ? 34 : 15;
        int y = Math.min(26, guiTop - h - 2);
        return new Rect((width - w) / 2, y, w, h);
    }

    static Rect panel(int width, int height) {
        int w = clamp((width - 176) / 2 - 12, Math.min(211, width - 10), 283);
        return new Rect(5, 5, w, height - 10);
    }

    static Rect place(int width, int height, int x, int y, int w, int h, List<Rect> used) {
        for (int dy = 0; dy < height; dy += h + 5) {
            for (int dx : new int[] {0, -w - 5, w + 5}) {
                Rect b =
                        new Rect(
                                clamp(x - w / 2 + dx, 4, width - 4 - w),
                                clamp(y - h - 13 - dy, 4, height - h - 45),
                                w,
                                h);
                boolean free = b.y + h < y - 3;
                for (Rect other : used) if (b.overlaps(other)) free = false;
                if (free) {
                    used.add(b);
                    return b;
                }
            }
        }
        return null;
    }

    static long take(long shortage, long remaining) {
        return Math.max(0, Math.min(shortage, remaining));
    }

    static <T> List<T> ordered(Collection<T> nodes, Map<T, Set<T>> edges) {
        List<T> order = new ArrayList<>();
        Set<T> seen = new HashSet<>();
        for (T node : nodes) visit(node, edges, seen, order);
        return order;
    }

    private static <T> void visit(T n, Map<T, Set<T>> edges, Set<T> seen, List<T> result) {
        if (!seen.add(n)) return;
        if (edges.containsKey(n)) for (T d : edges.get(n)) visit(d, edges, seen, result);
        result.add(n);
    }
}
