package io.github.gtnhqol.editor.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureUtil;

import org.lwjgl.opengl.GL11;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * Client-only drawing. Glyphs are rasterized from the local UI font, without shipping a font file.
 */
public final class Surface {
    private static final Map<Integer, Face> faces = new HashMap<>();
    private static final String alphabet;
    private static boolean fallback;

    static {
        StringBuilder chars = new StringBuilder();
        for (char c = 32; c < 127; c++) chars.append(c);
        for (char c = 0x400; c <= 0x45f; c++) chars.append(c);
        alphabet = chars + "×÷°±·–—…№→←↑↓✓›«»−²³µ§“”’";
    }

    private Surface() {}

    private static final class Face {
        final int cell, px, side = 1024, columns;
        final float[] advance = new float[alphabet.length()];
        int texture;

        Face(int size, boolean bold) {
            px = size;
            cell = size + 12;
            columns = side / cell;
            BufferedImage image = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            Font font = new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, px);
            if (font.getFamily().equals("Dialog") || !font.canDisplay('Я'))
                font = new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, px);
            g.setFont(font);
            g.setColor(java.awt.Color.WHITE);
            g.setRenderingHint(
                    RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(
                    RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (int i = 0; i < advance.length; i++) {
                String symbol = alphabet.substring(i, i + 1);
                advance[i] =
                        (float) font.getStringBounds(symbol, g.getFontRenderContext()).getWidth();
                int x = (i % columns) * cell + 3, y = (i / columns) * cell + px;
                // At small sizes Segoe UI hinting can snap the dot and stem to different
                // pixels. Rasterize both contours together at their original coordinates.
                if ("ijі".indexOf(symbol.charAt(0)) >= 0)
                    g.fill(
                            font.createGlyphVector(g.getFontRenderContext(), symbol)
                                    .getOutline(x, y));
                else g.drawString(symbol, x, y);
            }
            g.dispose();
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
            try {
                texture = TextureUtil.glGenTextures();
                TextureUtil.uploadTextureImageAllocate(texture, image, true, false);
            } finally {
                GL11.glPopAttrib();
            }
        }
    }

    private static Face font(float size, boolean bold) {
        if (fallback) return null;
        int px = size < 13 ? 24 : size < 19 ? 36 : 54;
        try {
            return faces.computeIfAbsent(bold ? -px : px, k -> new Face(px, bold));
        } catch (RuntimeException | LinkageError | java.awt.AWTError error) {
            fallback = true;
            return null;
        }
    }

    private static boolean supported(String s) {
        for (int i = 0; i < s.length(); i++) if (alphabet.indexOf(s.charAt(i)) < 0) return false;
        return s.indexOf('§') < 0;
    }

    public static int width(String s, float size, boolean bold) {
        if (s == null || s.isEmpty()) return 0;
        Face face = font(size, bold);
        if (face == null || !supported(s))
            return Minecraft.getMinecraft().fontRenderer.getStringWidth(s);
        float w = 0;
        for (int i = 0; i < s.length(); i++) w += face.advance[alphabet.indexOf(s.charAt(i))];
        return (int) Math.ceil(w * size / face.px);
    }

    public static String trim(String s, int width, float size, boolean bold) {
        if (width <= 0 || s == null) return "";
        if (width(s, size, bold) <= width) return s;
        int lo = 0, hi = s.length();
        while (lo + 1 < hi) {
            int mid = (lo + hi) / 2;
            if (width(s.substring(0, mid) + "…", size, bold) <= width) lo = mid;
            else hi = mid;
        }
        return s.substring(0, lo) + "…";
    }

    public static void label(String s, float x, float y, float size, int ink, boolean bold) {
        if (s == null || s.isEmpty()) return;
        Face face = font(size, bold);
        if (face == null || !supported(s)) {
            Minecraft.getMinecraft().fontRenderer.drawString(s, Math.round(x), Math.round(y), ink);
            return;
        }
        float scale = size / face.px, cell = face.cell * scale, uv = face.cell / (float) face.side;
        x -= 3 * scale;
        y -= .24f * size;
        GL11.glPushAttrib(
                GL11.GL_COLOR_BUFFER_BIT
                        | GL11.GL_ENABLE_BIT
                        | GL11.GL_TEXTURE_BIT
                        | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, face.texture);
        tint(ink);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < s.length(); i++) {
            int index = alphabet.indexOf(s.charAt(i));
            float u = (index % face.columns) * uv, v = (index / face.columns) * uv;
            GL11.glTexCoord2f(u, v);
            GL11.glVertex2f(x, y);
            GL11.glTexCoord2f(u, v + uv);
            GL11.glVertex2f(x, y + cell);
            GL11.glTexCoord2f(u + uv, v + uv);
            GL11.glVertex2f(x + cell, y + cell);
            GL11.glTexCoord2f(u + uv, v);
            GL11.glVertex2f(x + cell, y);
            x += face.advance[index] * scale;
        }
        GL11.glEnd();
        GL11.glPopAttrib();
    }

    public static void middle(String s, float x, float y, int w, float size, int c, boolean bold) {
        s = trim(s, w - 4, size, bold);
        label(s, x + (w - width(s, size, bold)) / 2, y, size, c, bold);
    }

    private static void tint(int c) {
        GL11.glColor4ub((byte) (c >> 16), (byte) (c >> 8), (byte) c, (byte) (c >>> 24));
    }

    private static void start() {
        GL11.glPushAttrib(
                GL11.GL_COLOR_BUFFER_BIT
                        | GL11.GL_ENABLE_BIT
                        | GL11.GL_CURRENT_BIT
                        | GL11.GL_LINE_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static final float[] cos = new float[36], sin = new float[36];

    static {
        for (int i = 0; i < 36; i++) {
            double a = Math.PI * .5 * (i / 9 + (i % 9) / 8.);
            cos[i] = (float) Math.cos(a);
            sin[i] = (float) Math.sin(a);
        }
    }

    // Keep circles, switch tracks and hairlines at their native radius.
    private static float radius(float w, float h, float r) {
        float side = Math.min(w, h);
        r = Math.max(0, Math.min(r, side / 2));
        return r >= side / 2 || r <= 1.5f ? r : Math.max(1.25f, r * .52f);
    }

    public static void round(float x, float y, float w, float h, float r, int c) {
        fill(x, y, w, h, radius(w, h, r), c, c);
    }

    public static void gradient(float x, float y, float w, float h, float r, int top, int bottom) {
        fill(x, y, w, h, radius(w, h, r), top, bottom);
    }

    private static void fill(float x, float y, float w, float h, float r, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        start();
        GL11.glShadeModel(GL11.GL_SMOOTH);
        for (int pass = 0; pass < 2; pass++) {
            GL11.glBegin(pass == 0 ? GL11.GL_TRIANGLE_FAN : GL11.GL_QUAD_STRIP);
            if (pass == 0) {
                tint(mix(top, bottom, .5f));
                GL11.glVertex2f(x + w / 2, y + h / 2);
            }
            for (int j = 0; j <= 36; j++) {
                int i = j % 36;
                float px = x + (i < 9 || i >= 27 ? w - r : r) + cos[i] * r,
                        py = y + (i < 18 ? h - r : r) + sin[i] * r;
                int col = top == bottom ? top : mix(top, bottom, (py - y) / h);
                tint(col);
                GL11.glVertex2f(px, py);
                if (pass == 1) {
                    tint(col & 0xffffff);
                    GL11.glVertex2f(px + .46f * cos[i], py + .46f * sin[i]);
                }
            }
            GL11.glEnd();
        }
        GL11.glPopAttrib();
    }

    private static int mix(int a, int b, float t) {
        int c = 0;
        for (int i = 0; i <= 24; i += 8)
            c |= Math.round(((a >>> i) & 255) * (1 - t) + ((b >>> i) & 255) * t) << i;
        return c;
    }

    public static void box(float x, float y, float w, float h, float r, int bg, int edge) {
        r = radius(w, h, r);
        fill(x, y, w, h, r, edge, edge);
        fill(x + .75f, y + .75f, w - 1.5f, h - 1.5f, Math.max(0, r - .75f), bg, bg);
    }

    public static void path(int c, float thickness, float... xy) {
        start();
        tint(c);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glLineWidth(thickness);
        GL11.glBegin(GL11.GL_LINE_STRIP);
        for (int i = 0; i < xy.length; i += 2) GL11.glVertex2f(xy[i], xy[i + 1]);
        GL11.glEnd();
        GL11.glPopAttrib();
    }

    public static void toggle(int x, int y, boolean on) {
        round(x, y, 21, 11, 5.5f, on ? 0xff47deba : 0xff414950);
        round(x + (on ? 11.5f : 1.5f), y + 1.5f, 8, 8, 4, on ? 0xff0f292a : 0xffcad1d6);
    }
}
