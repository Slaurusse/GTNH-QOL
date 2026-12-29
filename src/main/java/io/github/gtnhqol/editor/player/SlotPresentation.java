package io.github.gtnhqol.editor.player;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import io.github.gtnhqol.editor.client.ui.UiTheme;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemArmor;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

/** Empty-slot symbols and names from the installed equipment mods. */
@SideOnly(Side.CLIENT)
final class SlotPresentation {

    private SlotPresentation() {}

    static String name(String tab, int index) {
        if (tab.equals("baubles"))
            return StatCollector.translateToLocal(
                    "slot."
                            + ModAccess.call(
                                    ModAccess.type("baubles.api.expanded.BaubleExpandedSlots"),
                                    "getSlotType",
                                    index));
        if (tab.equals("armor") || tab.equals("cosmetic"))
            return UiTheme.tr(
                    "editor.slot."
                            + new String[] {"helmet", "chestplate", "leggings", "boots"}
                                    [tab.equals("armor") ? index : 3 - index]);
        if (tab.equals("space"))
            return UiTheme.tr(
                    "editor.slot."
                            + new String[] {
                                        "mask",
                                        "gear",
                                        "tank",
                                        "tank",
                                        "parachute",
                                        "frequency",
                                        "thermal_helmet",
                                        "thermal_chestplate",
                                        "thermal_leggings",
                                        "thermal_boots"
                                    }
                                    [index]);
        if (tab.equals("tinkers")) {
            if (index < 27) return StatCollector.translateToLocal("inventory.knapsack");
            if (index >= 31)
                return StatCollector.translateToLocal(
                        "slot.heartcanister_"
                                + new String[] {"red", "yellow", "green"}[index - 31]);
            return UiTheme.tr(
                    "editor.slot."
                            + new String[] {"gloves", "belt", "goggles", "boots"}[index - 27]);
        }
        if (tab.equals("adventure") && index >= 48)
            return UiTheme.tr("editor.slot." + (index < 50 ? "tool" : "tank_readonly"));
        if (tab.equals("backpack_worn")) return UiTheme.tr("editor.slot.backpack_initialized");
        return UiTheme.tr("editor.tab." + tab);
    }

    static void draw(String tab, int index) {
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glColor4f(1, 1, 1, 0.55f);
            if (tab.equals("armor") || tab.equals("cosmetic")) {
                icon(ItemArmor.func_94602_b(tab.equals("armor") ? index : 3 - index));
            } else if (tab.equals("baubles")) {
                Object item =
                        ModAccess.field(ModAccess.type("baubles.common.Baubles"), "itemDebugger");
                String type =
                        (String)
                                ModAccess.call(
                                        ModAccess.type("baubles.api.expanded.BaubleExpandedSlots"),
                                        "getSlotType",
                                        index);
                icon((IIcon) ModAccess.call(item, "getBackgroundIconForSlotType", type));
            } else if (tab.equals("space")) {
                int u =
                        index == 0 || index == 1
                                ? 125
                                : index == 2 || index == 3
                                        ? 116
                                        : index == 4 ? 143 : index == 5 ? 107 : 80;
                int v =
                        index == 0 || index == 4 || index == 5
                                ? 17
                                : index == 1
                                        ? 35
                                        : index == 2 || index == 3 ? 53 : 8 + (index - 6) * 18;
                texture("galacticraftcore", "textures/gui/inventory.png", u, v);
            } else if (tab.equals("tinkers") && index >= 27) {
                int n = index - 27;
                texture(
                        "tinker",
                        "textures/gui/armorextended.png",
                        n < 2 ? 177 : n < 4 ? 213 : 231,
                        n < 4 ? (n % 2 == 0 ? 10 : 28) : 1 + (n - 4) * 18);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static void texture(String mod, String path, int u, int v) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation(mod, path));
        Gui.func_152125_a(1, 1, u, v, 16, 16, 16, 16, 256, 256);
    }

    private static void icon(IIcon icon) {
        if (icon == null) return;
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationItemsTexture);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV(1, 17, 0, icon.getMinU(), icon.getMaxV());
        t.addVertexWithUV(17, 17, 0, icon.getMaxU(), icon.getMaxV());
        t.addVertexWithUV(17, 1, 0, icon.getMaxU(), icon.getMinV());
        t.addVertexWithUV(1, 1, 0, icon.getMinU(), icon.getMinV());
        t.draw();
    }
}
