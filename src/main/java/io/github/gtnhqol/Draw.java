package io.github.gtnhqol;

import codechicken.nei.guihook.GuiContainerManager;

import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

final class Draw {
    static final int CANVAS = 0xff14171a,
            BG = 0xff1a1e22,
            UP = 0xff22272c,
            EDGE = 0xff363d43,
            TEXT = 0xfff0f3f5,
            DIM = 0xffb5bbc2,
            GOOD = 0xff57e5bf,
            BAD = 0xffff747b,
            GOLD = 0xffffcb71,
            BLUE = 0xff82c9ff,
            ACTIVE = 0xff203b36;

    static void rect(int x, int y, int w, int h, int color) {
        if (w >= 12
                && h >= 12
                && (color == UP
                        || color == ACTIVE
                        || color == CANVAS
                        || color == BG
                        || color == 0xff454b55)) {
            Surface.round(x, y, w, h, 4, color);
            return;
        }
        if (w > 0 && h > 0) Gui.drawRect(x, y, x + w, y + h, color);
    }

    static void card(int x, int y, int w, int h, int fill) {
        int r = h < 32 ? 4 : 8;
        Surface.round(x, y + 2, w, h, r, 0x55000000);
        Surface.box(x, y, w, h, r, fill, EDGE);
    }

    static void text(String s, int x, int y, int color) {
        Surface.label(s, x, y, 10.5f, color, false);
    }

    static void marker(int x, int y, int h, int ink) {
        int inset = h < 20 ? 3 : 5;
        Surface.round(x + 2, y + inset, 2, h - 2 * inset, 1, ink);
    }

    static int width(String s) {
        return Surface.width(s, 10.5f, false);
    }

    static void right(String s, int x, int y, int c) {
        text(s, x - width(s), y, c);
    }

    static String clip(String s, int w) {
        if (w <= 2) return "";
        return Surface.trim(s, w, 10.5f, false);
    }

    static void fit(String s, int x, int y, int w, int c) {
        text(clip(s, w), x, y, c);
    }

    static void center(String s, int x, int y, int w, int c) {
        s = clip(s, w - 4);
        text(s, x + (w - width(s)) / 2, y, c);
    }

    static void item(ItemStack stack, int x, int y) {
        if (stack == null) return;
        // A zero-size NEI catalyst is still a real icon. Never mutate the recipe stack.
        if (stack.stackSize <= 0) {
            stack = stack.copy();
            stack.stackSize = 1;
        }
        float lightX = OpenGlHelper.lastBrightnessX, lightY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            // HUD rendering can inherit world lighting. Match the inventory's item pass.
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            RenderHelper.enableGUIStandardItemLighting();
            GL11.glColor4f(1, 1, 1, 1);
            GuiContainerManager.drawItem(x, y, stack, false, "");
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    static String number(long q) {
        if (q >= 10000000) return q / 1000000 + "M";
        if (q >= 10000) return q / 1000 + "k";
        return Long.toString(q);
    }

    static void begin() {
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1, 1, 1, 1);
    }

    static void end() {
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    private Draw() {}
}
