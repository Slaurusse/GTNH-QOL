package io.github.gtnhqol;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.GuiRecipeTab;
import codechicken.nei.recipe.HandlerInfo;
import codechicken.nei.recipe.Recipe.RecipeId;
import codechicken.nei.recipe.RecipeCatalysts;
import codechicken.nei.recipe.RecipeHandlerRef;
import codechicken.nei.recipe.TemplateRecipeHandler;

import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/** Display only. Never change the recipe, NEI's catalyst order or its transfer handler. */
final class MachineIcon {
    static final MachineIcon NONE = new MachineIcon(null, 0);
    private static final String[] TIERS = {
        "ULV", "LV", "MV", "HV", "EV", "IV", "LuV", "ZPM", "UV", "UHV", "UEV", "UIV", "UMV", "UXV",
        "MAX"
    };
    final ItemStack stack;
    final int tier;

    MachineIcon(ItemStack stack, int tier) {
        this.stack = stack == null ? null : stack.copy();
        this.tier = tier;
    }

    String prefix() {
        return tier > 0 && tier < TIERS.length ? TIERS[tier] + " · " : "";
    }

    // NEI may have to resolve a saved recipe. Do this once per id outside the render loop.
    static void prepare(Plan p) {
        int end = Math.min(p.tasks.size(), p.currentIndex + Settings.limit);
        int start = Math.max(0, end - Settings.limit);
        for (int i = start; i < end; i++) {
            Plan.Step s = p.tasks.get(i);
            if (s.material != null || p.icons.containsKey(s.id)) continue;
            cache(p, s.id);
            if (s.id.getHandlerName() != null && s.id.getHandlerName().startsWith("gt.recipe."))
                break;
        }
    }

    static void cache(Plan p, RecipeId id) {
        try {
            p.icons.put(id, resolve(id));
        } catch (RuntimeException | LinkageError ex) {
            p.icons.put(id, NONE);
            Client.LOG.debug("No NEI machine icon for " + id.getHandlerName(), ex);
        }
    }

    static MachineIcon resolve(RecipeId id) {
        String key = id.getHandlerName();
        if (key == null) return NONE;
        if (Recipes.grid(id)) return new MachineIcon(new ItemStack(Blocks.crafting_table), 0);
        if (key.equals("codechicken.nei.recipe.FurnaceRecipeHandler")
                || key.equals("Печь")
                || key.equals("Furnace")) return new MachineIcon(new ItemStack(Blocks.furnace), 0);
        HandlerInfo info = GuiRecipeTab.getHandlerInfo(key, key);
        ItemStack tab = info == null ? null : info.getItemStack();
        List<PositionedStack> machines = RecipeCatalysts.getRecipeCatalysts(key);
        if (!key.startsWith("gt.recipe.")) {
            if (tab == null && !machines.isEmpty()) tab = machines.get(0).item;
            return new MachineIcon(tab, 0);
        }
        try {
            Object[] metas =
                    (Object[])
                            Class.forName("gregtech.api.GregTechAPI")
                                    .getField("METATILEENTITIES")
                                    .get(null);
            int min = minimumTier(id);
            MachineIcon best = NONE;
            ItemStack fallback = null;
            List<ItemStack> candidates = new ArrayList<>();
            if (tab != null) candidates.add(tab);
            for (PositionedStack machine : machines)
                if (machine.item != null) candidates.add(machine.item);
            for (ItemStack item : candidates) {
                int meta = item.getItemDamage();
                if (!"gregtech:gt.blockmachines"
                                .equals(Item.itemRegistry.getNameForObject(item.getItem()))
                        || meta < 0
                        || meta >= metas.length
                        || metas[meta] == null) continue;
                Object m = metas[meta];
                try {
                    if (!electric(m)) continue;
                    int tier = m.getClass().getField("mTier").getInt(m);
                    best = pick(best, item, tier, min);
                } catch (NoSuchFieldException nonTiered) {
                    // A multiblock may have no fixed tier. Never label it LV.
                    if (fallback == null) fallback = item;
                } catch (ReflectiveOperationException ignored) {
                }
            }
            if (best.stack != null) return best;
            if (fallback != null) return new MachineIcon(fallback, 0);
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
        return NONE;
    }

    static boolean electric(Object machine) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(machine.getClass().getMethod("isElectric").invoke(machine))
                && !Boolean.TRUE.equals(
                        machine.getClass().getMethod("isSteampowered").invoke(machine));
    }

    static MachineIcon pick(MachineIcon old, ItemStack item, int tier, int min) {
        return tier >= Math.max(1, min) && (old.stack == null || tier < old.tier)
                ? new MachineIcon(item, tier)
                : old;
    }

    private static int minimumTier(RecipeId id) {
        try {
            RecipeHandlerRef ref = RecipeHandlerRef.of(id);
            if (ref == null || !(ref.handler instanceof TemplateRecipeHandler)) return 1;
            Object cached = ((TemplateRecipeHandler) ref.handler).arecipes.get(ref.recipeIndex);
            Object gt = cached.getClass().getField("mRecipe").get(cached);
            int eut = gt.getClass().getField("mEUt").getInt(gt);
            Number tier =
                    (Number)
                            Class.forName("gregtech.api.util.GTUtility")
                                    .getMethod("getTier", long.class)
                                    .invoke(null, (long) eut);
            return Math.max(1, tier.intValue());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError noTier) {
            return 1;
        }
    }
}
