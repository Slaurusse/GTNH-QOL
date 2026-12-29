package io.github.gtnhqol;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class ViewTest {
    @Test
    void centeredCraftHint() {
        for (int w : new int[] {320, 427, 640, 960, 1280}) {
            for (int top = 37; top <= 200; top++) {
                View.Rect r = View.craftHint(w, top);
                assertTrue(r.y >= 20 && r.y + r.h <= top - 2);
                assertTrue(Math.abs(2 * r.x + r.w - w) <= 1);
                assertTrue(r.w <= 176);
            }
        }
        assertNull(View.craftHint(320, 35));
        View.Rect r = View.craftHint(960, (505 - 166) / 2);
        assertEquals(34, r.h);
        assertFalse(r.overlaps(View.panel(960, 505)));
    }

    @Test
    void viewport2x() {
        int width = 1920 / 2, height = (1009 + 1) / 2;
        View.Rect panel = View.panel(width, height);
        View.Rect hud = View.hud(width, height, 5, false);
        assertTrue(panel.x + panel.w < width / 2 - 88);
        assertTrue(panel.y + panel.h <= height);
        assertTrue(hud.has(hud.x, hud.y));
        assertFalse(hud.has(hud.x + hud.w, hud.y + hud.h));
        assertTrue(hud.h >= 5 * 30);
        List<View.Rect> used = new ArrayList<>(Arrays.asList(hud));
        View.Rect one = View.place(width, height, 370, 310, 165, 85, used);
        View.Rect two = View.place(width, height, 373, 311, 165, 85, used);
        assertNotNull(one);
        assertNotNull(two);
        assertFalse(one.overlaps(two));
        assertFalse(hud.overlaps(one));
        assertFalse(hud.overlaps(two));
    }

    @Test
    void fifteenTasksAtDoubleScale() {
        for (boolean left : new boolean[] {true, false}) {
            for (int count = 0; count <= 15; count++) {
                View.Hud h = View.hud(960, 505, count, left);
                assertEquals(count, h.rows);
                assertTrue(h.rowHeight >= 29);
                if (count <= 12) assertEquals(34, h.rowHeight);
                assertTrue(h.y + h.h + 19 <= 505);
                assertEquals(left ? 6 : 960 - 224 - 6, h.x);
                if (count == 0) continue;
                assertEquals(h.y + 21, h.top(count - 1));
                assertEquals(h.y + h.h - 15, h.top(0) + h.rowHeight);
                for (int i = 1; i < count; i++) assertEquals(h.top(i - 1), h.top(i) + h.rowHeight);
            }
        }
    }

    @Test
    void reducedHeightKeepsHelpAndFooterInBounds() {
        for (int height = 240; height <= 600; height++) {
            View.Hud h = View.hud(640, height, 15, true);
            assertTrue(h.y + h.h + 19 <= height);
            assertTrue(h.rowHeight >= 25 && h.rowHeight <= 34);
            assertTrue(h.rows >= 5 && h.rows <= 15);
            if (height >= 443) assertEquals(15, h.rows);
        }
    }

    @Test
    void smallWindow() {
        for (int w : new int[] {320, 427, 640, 960, 1280}) {
            View.Rect p = View.panel(w, 240);
            View.Rect h = View.hud(w, 240, 5, true);
            assertTrue(p.x >= 0 && p.x + p.w <= w && p.y + p.h <= 240);
            assertTrue(h.y + h.h <= 240 && h.x + h.w <= w);
        }
    }

    @Test
    void splitChests() {
        long shortage = 12 - 8;
        long first = View.take(shortage, 2);
        long second = View.take(shortage - first, 45);
        assertEquals(2, first);
        assertEquals(2, second);
        assertEquals(0, View.take(shortage - first - second, 60));
        assertEquals(0, View.take(0, 32));
    }

    @Test
    void sharedDependencyAndLoop() {
        Map<String, Set<String>> m = new HashMap<>();
        m.put("motor", new LinkedHashSet<>(Arrays.asList("cable", "magnet")));
        m.put("cable", Collections.singleton("rod"));
        m.put("magnet", Collections.singleton("rod"));
        assertEquals(
                Arrays.asList("rod", "cable", "magnet", "motor"),
                View.ordered(Collections.singleton("motor"), m));
        m.put("rod", Collections.singleton("motor"));
        assertEquals(4, View.ordered(Collections.singleton("motor"), m).size());
    }
}
