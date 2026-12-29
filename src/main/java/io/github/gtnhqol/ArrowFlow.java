package io.github.gtnhqol;

import static io.github.gtnhqol.RecipeGraph.*;

import org.lwjgl.opengl.GL11;

import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;

/** Straight animated arrows. A single time source keeps movement smooth while zooming. */
final class ArrowFlow {
    int x0, y0, x1, y1;
    double length;
    boolean shortcut, badge, vertical;

    void betweenRows(int x, int start, int target, int end) {
        reset();
        vertical = true;
        shortcut = false;
        badge = true;
        midX = (x + target) / 2;
        midY = (start + end) / 2;
        line(x, start, target, end);
        first.line(x, start, x, midY);
        last.line(midX, midY, target, end);
    }

    int midX, midY;
    private Integer manualX, manualY;
    private ArrowFlow first, last;

    void pin(int x, int y) {
        manualX = x;
        manualY = y;
    }

    void reset() {
        manualX = null;
        manualY = null;
    }

    boolean pinned() {
        return manualX != null;
    }

    boolean onBadge(double x, double y) {
        return badge && !shortcut && Math.abs(midX - x) <= 34 && Math.abs(midY - y) <= 17;
    }

    private void line(int x, int y, int endX, int endY) {
        x0 = x;
        y0 = y;
        x1 = endX;
        y1 = endY;
        length = Math.hypot(x1 - x0, y1 - y0);
    }

    boolean hits(Rectangle2D area) {
        if (pinned()) return first.hits(area) || last.hits(area);
        return area.intersectsLine(x0, y0, x1, y1);
    }

    private static double phase;

    void update(Link l) {
        vertical = false;
        x0 = l.from.x + WIDTH;
        y0 = l.from.portY(l.output);
        x1 = l.to.x;
        y1 = l.to.portY(l.input);
        badge = false;
        if (x1 - x0 < 132) reset();
        midX = pinned() ? View.clamp(manualX, x0 + 64, x1 - 64) : (x0 + x1) / 2;
        midY = pinned() ? manualY : (y0 + y1) / 2;
        if (first == null) {
            first = new ArrowFlow();
            last = new ArrowFlow();
        }
        first.line(x0, y0, midX, midY);
        last.line(midX, midY, x1, y1);
        length = first.length + last.length;
    }

    boolean crosses(Node n) {
        if (n.x > x1 + 10 || n.x + WIDTH < x0 - 10) return false;
        return hits(new Rectangle2D.Double(n.x - 12, n.y - 12, WIDTH + 24, n.height + 24));
    }

    boolean crosses(ArrowFlow q) {
        if (pinned()) return first.crosses(q) || last.crosses(q);
        if (q.pinned()) return crosses(q.first) || crosses(q.last);
        if (x0 == q.x0 && y0 == q.y0) {
            // Fork only where the two arms are distinguishable.
            double dot = (double) (x1 - x0) * (q.x1 - q.x0) + (double) (y1 - y0) * (q.y1 - q.y0);
            return dot > .961 * length * q.length;
        }
        if (x1 < q.x0 || x0 > q.x1) return false;
        return Line2D.linesIntersect(x0, y0, x1, y1, q.x0, q.y0, q.x1, q.y1)
                || Line2D.ptSegDistSq(x0, y0, x1, y1, q.x1, q.y1) < 225
                || Line2D.ptSegDistSq(q.x0, q.y0, q.x1, q.y1, x1, y1) < 225;
    }

    double distance(Link l, double a, double b) {
        if (onBadge(a, b) || shortcut && a >= x1 - 110 && a <= x1 - 31 && Math.abs(b - y1) <= 16)
            return 0;
        if (!shortcut && pinned()) return Math.min(first.distance(l, a, b), last.distance(l, a, b));
        return Line2D.ptSegDist(shortcut ? x1 - 31 : x0, shortcut ? y1 : y0, x1, y1, a, b);
    }

    static void begin() {
        phase = (System.nanoTime() % 60000000000L) * 1e-9;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glShadeModel(GL11.GL_SMOOTH);
        GL11.glBegin(GL11.GL_TRIANGLES);
    }

    static void end() {
        GL11.glEnd();
        GL11.glPopAttrib();
    }

    private static void color(int c) {
        GL11.glColor3ub((byte) (c >> 16), (byte) (c >> 8), (byte) c);
    }

    private static int mix(int a, int b, int w) {
        int out = 0;
        for (int i = 0; i <= 16; i += 8)
            out |= (((a >> i & 255) * (256 - w) + (b >> i & 255) * w) >> 8) << i;
        return out;
    }

    private float dx, dy;

    private void vertex(float along, float side, int c) {
        color(c);
        GL11.glVertex2f(x1 - dx * along - dy * side, y1 - dy * along + dx * side);
    }

    private void band(float start, float end, float top, float bottom, int c1, int c2) {
        vertex(start, top, c1);
        vertex(end, top, c1);
        vertex(end, bottom, c2);
        vertex(start, top, c1);
        vertex(end, bottom, c2);
        vertex(start, bottom, c2);
    }

    private void arrow(float tip, float len, float height, int light, int dark) {
        vertex(tip, 0, light);
        vertex(tip + len, -height, light);
        vertex(tip + len * .70f, 0, light);
        vertex(tip, 0, dark);
        vertex(tip + len * .70f, 0, dark);
        vertex(tip + len, height, dark);
    }

    void paint(Link l, boolean lit, boolean dim, double zoom) {
        if (!shortcut && (badge || pinned())) {
            first.paint(l, lit, dim, zoom);
            last.paint(l, lit, dim, zoom);
            return;
        }
        float size = (float) Math.min(1.38, Math.max(.7, .44 / zoom));
        float half = (lit ? 3.3f : dim ? 1.5f : 2.1f) * size;
        int ink = l.from.outputs.get(l.output).tint;
        int face = dim ? mix(ink, 0x151b21, 194) : lit ? mix(ink, 0xffffff, 40) : ink;
        int bright = mix(face, 0xffffff, dim ? 10 : lit ? 180 : 100);
        int shadow = mix(face, 0x0b1219, dim ? 80 : 119);
        dx = shortcut ? 1 : (float) ((x1 - x0) / length);
        dy = shortcut ? 0 : (float) ((y1 - y0) / length);
        float start = shortcut ? 33 : (float) length;
        float gap = half + 1.6f * size;
        band(start, 5, -gap, gap, 0x0b0f13, 0x0b0f13);
        band(start, 5, -half, 0, bright, face);
        band(start, 5, 0, half, face, shadow);
        if (!shortcut || dim) arrow(3, 17 * size, 9 * size, bright, face);
        if (!dim) {
            if (shortcut) {
                float at = 3 + 11 * (1 - (float) (phase % 1));
                arrow(at, 12 * size, 7 * size, bright, face);
            } else {
                float run = Math.max(0, start - 38 * size);
                int count = Math.max(1, (int) (start / 320));
                for (int i = 0; i < count; i++) {
                    float t = (float) ((phase * (lit ? 1 : .75) + i / (double) count) % 1);
                    float k = (float) Math.min(1, Math.min(t, 1 - t) * 6);
                    float at = 21 * size + (1 - t) * run;
                    arrow(at, 14 * size * k, 7.5f * size * k, mix(bright, 0xffffff, 110), bright);
                }
            }
        }
    }

    static void hatch(int x, int y, int w, int h, int ink) {
        begin();
        try {
            color(ink);
            for (int i = 0; i < w + h; i += 10) {
                int x1 = x + Math.min(i, w - 2), y1 = y + Math.max(0, i - w + 2);
                int x2 = x + Math.max(0, i - h), y2 = y + Math.min(i, h);
                if (y1 >= y2) continue;
                GL11.glVertex2i(x1, y1);
                GL11.glVertex2i(x1 + 2, y1);
                GL11.glVertex2i(x2, y2);
                GL11.glVertex2i(x2, y2);
                GL11.glVertex2i(x2 + 2, y2);
                GL11.glVertex2i(x1 + 2, y1);
            }
        } finally {
            end();
        }
    }
}
