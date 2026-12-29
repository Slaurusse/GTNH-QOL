package io.github.gtnhqol;

import io.github.gtnhqol.editor.client.ui.Surface;

/** All geometry lives in scaled GUI coordinates. The grab point stays under the cursor. */
final class ScrollHandle {
    private int x, top, length, thumb, knob, limit, grab;
    private boolean held, visible;

    boolean active() {
        return held;
    }

    void hide() {
        visible = held = false;
    }

    boolean over(int mx, int my) {
        return visible && Math.abs(mx - x) <= 4 && my >= top && my < top + length;
    }

    void layout(int center, int y, int h, int offset, int rows, int count) {
        if (rows <= 0 || count <= rows || h < 4) {
            hide();
            return;
        }
        visible = true;
        x = center;
        top = y;
        length = h;
        limit = count - rows;
        knob = Math.min(h - 1, Math.max(13, (int) Math.round((double) h * rows / count)));
        thumb =
                top
                        + (int)
                                Math.round(
                                        (double) (length - knob)
                                                * View.clamp(offset, 0, limit)
                                                / limit);
    }

    void draw(int mx, int my) {
        if (!visible) return;
        boolean hot = held || over(mx, my);
        float w = hot ? 4 : 2.5f;
        Surface.round(x - w / 2, top, w, length, 1, 0xff30393d);
        Surface.round(
                x - w / 2, thumb, w, knob, 1, held ? 0xffc1fff1 : hot ? 0xff89f5da : Draw.GOOD);
    }

    boolean press(int mx, int my) {
        if (!over(mx, my)) return false;
        held = true;
        grab = my >= thumb && my < thumb + knob ? my - thumb : knob / 2;
        return true;
    }

    int move(int my) {
        int dy = View.clamp(my - top - grab, 0, length - knob);
        return (int) Math.round((double) dy * limit / (length - knob));
    }

    void release() {
        held = false;
    }
}
