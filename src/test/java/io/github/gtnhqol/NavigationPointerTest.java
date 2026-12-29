package io.github.gtnhqol;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.FloatBuffer;

class NavigationPointerTest {
    @Test
    void cameraSpaceAndBehind() {
        FloatBuffer model =
                FloatBuffer.wrap(new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
        FloatBuffer projection =
                FloatBuffer.wrap(new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, -1, -1, 0, 0, -1, 0});
        NavigationPointer front = NavigationPointer.project(model, projection, 0, 0, -10, 960, 505);
        assertFalse(front.edge);
        assertEquals(480, front.x);
        assertEquals(Math.PI / 2, front.angle);
        NavigationPointer back = NavigationPointer.project(model, projection, 0, 0, 10, 960, 505);
        assertTrue(back.edge && back.y > 400);
        for (int sign : new int[] {-1, 1}) {
            NavigationPointer side =
                    NavigationPointer.project(model, projection, sign, 0, 10, 960, 505);
            assertTrue(side.edge && (side.x - 480) * sign > 420);
            NavigationPointer vertical =
                    NavigationPointer.project(model, projection, 0, sign, 0, 960, 505);
            assertTrue(vertical.edge && (vertical.y - 252) * sign < -180);
            assertEquals(-sign * Math.PI / 2, vertical.angle, 1e-6);
        }
        model.put(12, -5f);
        assertEquals(480, NavigationPointer.project(model, projection, 5, 0, -10, 960, 505).x);
        assertEquals(0, model.position());
        assertEquals(0, projection.position());
    }

    @Test
    void avoidsHudAtBothEdges() {
        for (boolean left : new boolean[] {true, false})
            for (int w : new int[] {320, 640, 960, 1280}) {
                int h = Math.max(240, w * 9 / 16);
                View.Hud hud = View.hud(w, h, 15, left);
                for (int i = 0; i < 360; i += 3) {
                    double angle = Math.toRadians(i);
                    NavigationPointer m =
                            NavigationPointer.clamp(Math.cos(angle), Math.sin(angle), -1, w, h);
                    NavigationPointer a = m.avoid(hud, w, h);
                    assertTrue(a.edge);
                    assertEquals(m.angle, a.angle);
                    assertTrue(a.x >= 10 && a.x <= w - 10 && a.y >= 10 && a.y <= h - 10);
                    assertFalse(a.bounds().overlaps(hud));
                }
            }
    }
}
