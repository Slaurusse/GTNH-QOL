package io.github.gtnhqol.editor.client.ui;

import com.cleanroommc.modularui.drawable.GuiDraw;

import io.github.gtnhqol.Lang;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

/** Shared card language for the workspace, inventory and HUD. Coordinates are local GUI pixels. */
public final class UiTheme {

    public static final int CANVAS = 0xff14171a, SURFACE = 0xff1a1e22, RAISED = 0xff22272c;
    public static final int EDGE = 0xFF3C3E45,
            HAIR = 0xFF303239,
            TEXT = 0xFFE8E9EE,
            MUTED = 0xFF9A9CA4;
    public static final int ACCENT = 0xff57e5bf, SELECTED = 0xff203b36, GOOD = 0xFF68DDB0;
    public static final CardFont FONT = new CardFont();
    public static final ResourceLocation LOGO =
            new ResourceLocation("gtnhqol", "textures/gui/dragon_logo_hd.png");

    private UiTheme() {}

    public static String tr(String key, Object... args) {
        return Lang.format(key, args);
    }

    public static void rect(float x, float y, float w, float h, int color) {
        if (w >= 12 && h >= 12) Surface.round(x, y, w, h, 5, color);
        else if (w > 0 && h > 0) GuiDraw.drawRect(x, y, w, h, color);
    }

    public static void card(int w, int h, boolean hover) {
        card(w, h, hover, 1);
    }

    public static void card(int w, int h, boolean hover, float opacity) {
        rect(2, 3, w, h, 0x35000000);
        rect(0, 0, w, h, alpha(hover ? 0xFF52545C : 0xFF34363C, opacity));
        rect(1, 1, w - 2, h - 2, alpha(hover ? RAISED : SURFACE, opacity));
    }

    private static int alpha(int color, float opacity) {
        return color & 0xFFFFFF | Math.round(255 * opacity) << 24;
    }

    public static void text(String text, float x, float y, int color) {
        FONT.draw(text == null ? "" : text, x, y, color);
    }

    public static void fit(String text, float x, float y, int width, int color) {
        text(FONT.trim(text == null ? "" : text, Math.max(0, width)), x, y, color);
    }

    public static void right(String text, int right, float y, int color) {
        text(text, right - FONT.width(text), y, color);
    }

    public static void logo(int x, int y, int size) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1, 1, 1, 1);
        Minecraft.getMinecraft().getTextureManager().bindTexture(LOGO);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        Gui.func_152125_a(x, y, 0, 0, 1254, 1254, size, size, 1254, 1254);
        GL11.glPopAttrib();
    }

    public static void toggle(int x, int y, boolean enabled) {
        rect(x, y, 26, 12, enabled ? ACCENT : EDGE);
        rect(x + (enabled ? 15 : 2), y + 2, 9, 8, enabled ? TEXT : MUTED);
    }

    /** The planner's crisp Minecraft type scale, shared by every card and the world overlay. */
    public static final class CardFont {

        public int width(String text) {
            return Surface.width(text, 10.5f, false);
        }

        public String trim(String text, int width) {
            if (width <= 0) return "";
            if (width(text) <= width) return text;
            return Surface.trim(text, width, 10.5f, false);
        }

        public void draw(String text, float x, float y, int color) {
            Surface.label(text, x, y, 10.5f, color, false);
        }
    }
}
