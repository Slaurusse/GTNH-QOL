package io.github.gtnhqol;

import java.nio.FloatBuffer;

/** Edge pointer using the actual GL camera, including third person and zoom. */
final class NavigationPointer {
    final int x, y;
    final double angle;
    final boolean edge;

    private NavigationPointer(int x, int y, double angle, boolean edge) {
        this.x = x;
        this.y = y;
        this.angle = angle;
        this.edge = edge;
    }

    private static double row(FloatBuffer m, int i, double x, double y, double z, double w) {
        return m.get(i) * x + m.get(i + 4) * y + m.get(i + 8) * z + m.get(i + 12) * w;
    }

    /** Homogeneous screen coordinates, also usable on the camera plane (w = 0). */
    static final class Clip {
        double x, y, w;

        void set(FloatBuffer model, FloatBuffer projection, double dx, double dy, double dz) {
            double a = row(model, 0, dx, dy, dz, 1), b = row(model, 1, dx, dy, dz, 1);
            double c = row(model, 2, dx, dy, dz, 1), d = row(model, 3, dx, dy, dz, 1);
            x = row(projection, 0, a, b, c, d);
            y = row(projection, 1, a, b, c, d);
            w = row(projection, 3, a, b, c, d);
        }
    }

    static NavigationPointer project(
            FloatBuffer model,
            FloatBuffer projection,
            double x,
            double y,
            double z,
            int width,
            int height) {
        Clip point = new Clip();
        point.set(model, projection, x, y, z);
        return clamp(point.x, point.y, point.w, width, height);
    }

    static NavigationPointer clamp(double clipX, double clipY, double w, int width, int height) {
        double cx = width / 2d, cy = height / 2d;
        // Behind the camera, dividing by a negative w would mirror the direction.
        double x = clipX * cx, y = -clipY * cy;
        if (w <= 0 && Math.abs(x) + Math.abs(y) < .001) y = 1;
        double limitX = Math.max(1, cx - 18), limitY = Math.max(1, cy - (y > 0 ? 47 : 22));
        double scale = Math.max(Math.abs(x) / limitX, Math.abs(y) / limitY);
        boolean edge = w <= 0 || scale > w;
        double divisor = Math.max(.000001, Math.max(scale, w));
        return new NavigationPointer(
                (int) Math.round(cx + x / divisor),
                (int) Math.round(cy + y / divisor),
                edge ? Math.atan2(y, x) : Math.PI / 2,
                edge);
    }

    NavigationPointer avoid(View.Rect hud, int width, int height) {
        if (hud == null || !hud.overlaps(bounds())) return this;
        int px = hud.x + hud.w / 2 < width / 2 ? hud.x + hud.w + 16 : hud.x - 16;
        int py = hud.y + hud.h + 16;
        if (py < height - 43 && py - y < Math.abs(px - x))
            return new NavigationPointer(x, py, edge ? angle : -Math.PI / 2, true);
        return new NavigationPointer(px, y, edge ? angle : Math.atan2(0, x - px), true);
    }

    View.Rect bounds() {
        return new View.Rect(x - 10, y - 10, 20, 20);
    }
}
