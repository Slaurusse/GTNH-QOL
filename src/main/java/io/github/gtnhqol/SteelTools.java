package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import java.util.*;

/**
 * GT registers a bare metatool in craftingTool* and puts the material on the real recipe output.
 * NEI deliberately ignores that material for crafting compatibility, so check it separately.
 */
final class SteelTools {
    private SteelTools() {}

    // A rotating GGfab placeholder may have no useful display name. Look up
    // the role of the tool in this slot, independent of wear and material.
    static String role(ItemStack stack) {
        if (stack == null) return null;
        for (int id : OreDictionary.getOreIDs(stack)) {
            switch (OreDictionary.getOreName(id)) {
                case "craftingToolFile":
                    return Lang.t("steel_tools.file");
                case "craftingToolHardHammer":
                    return Lang.t("steel_tools.hammer");
                case "craftingToolSoftHammer":
                case "craftingToolSoftMallet":
                    return Lang.t("steel_tools.soft_mallet");
                case "craftingToolSaw":
                    return Lang.t("steel_tools.saw");
                case "craftingToolScrewdriver":
                    return Lang.t("steel_tools.screwdriver");
                case "craftingToolWireCutter":
                    return Lang.t("steel_tools.wire_cutters");
                case "craftingToolWrench":
                    return Lang.t("steel_tools.wrench");
                case "craftingToolMortar":
                    return Lang.t("steel_tools.mortar");
                case "craftingToolKnife":
                    return Lang.t("steel_tools.knife");
                case "craftingToolCrowbar":
                    return Lang.t("steel_tools.crowbar");
            }
        }
        return null;
    }

    static String role(BookmarkItem input) {
        String name = role(input.itemStack);
        if (name != null) return name;
        for (ItemStack item : input.permutations.values()) {
            name = role(item);
            if (name != null) return name;
        }
        ItemStack pick = query(input);
        return Plan.label(pick == null ? input.itemStack : pick);
    }

    static NBTTagCompound stats(ItemStack s) {
        if (s == null || !s.hasTagCompound() || !s.getTagCompound().hasKey("GT.ToolStats", 10))
            return null;
        return s.getTagCompound().getCompoundTag("GT.ToolStats");
    }

    static boolean usable(ItemStack s) {
        NBTTagCompound tag = stats(s);
        if (tag == null || !tag.hasKey("MaxDamage")) return true;
        return tag.getLong("MaxDamage") > tag.getLong("Damage");
    }

    static boolean steel(ItemStack s) {
        NBTTagCompound tag = stats(s);
        return tag != null
                && Settings.material.equals(tag.getString("PrimaryMaterial"))
                && !tag.getBoolean("Electric")
                && usable(s);
    }

    static boolean hidden(BookmarkItem b) {
        return Settings.Flag.HIDE_TOOLS.on && (stats(b.itemStack) != null || tool(b));
    }

    static boolean tool(BookmarkItem b) {
        if (Plan.ore(b.itemStack, "craftingTool")) return true;
        for (ItemStack item : b.permutations.values())
            if (Plan.ore(item, "craftingTool")) return true;
        return false;
    }

    // Auto-expand tool heads only when their parent is actually a steel tool.
    static boolean head(Plan plan, BookmarkItem input) {
        if (!Plan.ore(input.itemStack, "toolHead") || input.recipeId == null) return false;
        for (BookmarkItem b : plan.entries)
            if (b.type == BookmarkItem.BookmarkItemType.RESULT
                    && input.recipeId.equals(b.recipeId)
                    && steel(b.itemStack)) return true;
        return false;
    }

    // Prefer a simple GT tool (low metadata) over electric and pocket alternatives in the
    // same ore entry. Never introduce a type not accepted in this NEI ingredient slot.
    static ItemStack query(BookmarkItem need) {
        ItemStack best = null;
        int rank = Integer.MAX_VALUE;
        List<ItemStack> candidates = new ArrayList<>(need.permutations.values());
        candidates.add(need.itemStack);
        for (ItemStack s : candidates) {
            if (!Plan.ore(s, "craftingTool")) continue;
            NBTTagCompound tag = stats(s);
            if (tag != null && tag.getBoolean("Electric")) continue;
            int score = s.getItemDamage();
            if (!s.getItem().getClass().getName().startsWith("gregtech.")) score += 65536;
            if (score < rank) {
                rank = score;
                best = s;
            }
        }
        return best;
    }
}
