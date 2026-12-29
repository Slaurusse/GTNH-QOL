package io.github.gtnhqol;

import codechicken.nei.recipe.RecipeHandlerRef;
import codechicken.nei.recipe.TemplateRecipeHandler;

import net.minecraft.item.ItemStack;

import java.lang.reflect.Field;
import java.util.*;

/** Resolve power from the recipe itself. A displayed NEI catalyst is not proof of compatibility. */
final class MachineRecipe {
    final Object map;
    final long voltage;
    final int steamInputs;

    private MachineRecipe(Object map, int eut, int steamInputs)
            throws ReflectiveOperationException {
        this.map = map;
        this.steamInputs = steamInputs;
        int amps = ((Number) map.getClass().getMethod("getAmperage").invoke(map)).intValue();
        this.voltage = WorkRoute.required(eut, amps);
    }

    static MachineRecipe find(Plan.Step step) {
        String handler = step.id.getHandlerName();
        if ("codechicken.nei.recipe.FurnaceRecipeHandler".equals(handler)
                || "Печь".equals(handler)
                || "Furnace".equals(handler)) return smelting(step);
        if (handler == null || !handler.startsWith("gt.recipe.")) return null;
        try {
            RecipeHandlerRef ref = RecipeHandlerRef.of(step.id);
            if (ref != null && ref.handler instanceof TemplateRecipeHandler) {
                Object cached = WorkRoute.cached(ref);
                Object gt = cached.getClass().getField("mRecipe").get(cached);
                if (!enabled(gt)) return null;
                Object map = ref.handler.getClass().getMethod("getRecipeMap").invoke(ref.handler);
                return new MachineRecipe(
                        map,
                        gt.getClass().getField("mEUt").getInt(gt),
                        steamInputs(gt, step.output.itemStack));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException missing) {
            Client.LOG.debug("NEI recipe reference unavailable", missing);
        }
        // A restored favorite can have a zero-count result in the RecipeId. Match the
        // real per-operation output, including the configuration of zero-count catalysts.
        try {
            Class<?> maps = Class.forName("gregtech.api.recipe.RecipeMap");
            Object map =
                    ((Map<?, ?>) maps.getField("ALL_RECIPE_MAPS").get(null))
                            .get(step.id.getHandlerName());
            if (map == null) return null;
            Class<?> type = Class.forName("gregtech.api.util.GTRecipe");
            Collection<?> recipes = (Collection<?>) maps.getMethod("getAllRecipes").invoke(map);
            long count = step.output.getStackSize(step.output.getAmount(1));
            int eut = match(type, recipes, step.output.itemStack, count, step.id.getIngredients());
            if (eut > 0) return new MachineRecipe(map, eut, step.id.getIngredients().size());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException missing) {
            Client.LOG.debug("GregTech recipe map unavailable", missing);
        }
        return null;
    }

    // Both GT furnace variants and the GTNH furnace backend use the same
    // smelting lookup. Verify this exact input/output before routing a vanilla NEI entry.
    private static MachineRecipe smelting(Plan.Step step) {
        try {
            List<ItemStack> ingredients = step.id.getIngredients();
            if (ingredients.size() != 1) return null;
            ItemStack input = ingredients.get(0).copy();
            input.stackSize = 1;
            ItemStack result =
                    (ItemStack)
                            Class.forName("gregtech.api.util.GTModHandler")
                                    .getMethod(
                                            "getSmeltingOutput",
                                            ItemStack.class,
                                            boolean.class,
                                            ItemStack.class)
                                    .invoke(null, input, false, null);
            if (result == null
                    || !Plan.same(result, step.output.itemStack)
                    || result.stackSize != step.output.getStackSize(step.output.getAmount(1)))
                return null;
            return new MachineRecipe(
                    Class.forName("gregtech.api.recipe.RecipeMaps")
                            .getField("furnaceRecipes")
                            .get(null),
                    4,
                    1);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }

    // Bronze and steel single-block machines only read item inputs and roll output 0.
    static int steamInputs(Object recipe, ItemStack wanted) {
        try {
            Class<?> type = recipe.getClass();
            if (present((Object[]) type.getField("mFluidInputs").get(recipe))
                    || present((Object[]) type.getField("mFluidOutputs").get(recipe))) return 0;
            ItemStack[] outputs = (ItemStack[]) type.getField("mOutputs").get(recipe);
            if (outputs == null
                    || outputs.length == 0
                    || outputs[0] == null
                    || !Plan.same(outputs[0], wanted)) return 0;
            int slots = 0;
            for (ItemStack item : (ItemStack[]) type.getField("mInputs").get(recipe))
                if (item != null) slots++;
            return slots;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return 0;
        }
    }

    private static boolean enabled(Object gt) throws ReflectiveOperationException {
        return gt.getClass().getField("mEnabled").getBoolean(gt)
                && !gt.getClass().getField("mFakeRecipe").getBoolean(gt);
    }

    // The fallback is intentionally limited to unambiguous single-product item recipes.
    // Recipes with fluids or by-products need an exact NEI reference.
    static int match(
            Class<?> type,
            Collection<?> recipes,
            ItemStack result,
            long count,
            List<ItemStack> wanted)
            throws ReflectiveOperationException {
        Field outputs = type.getField("mOutputs"),
                inputs = type.getField("mInputs"),
                fluidsIn = type.getField("mFluidInputs"),
                fluidsOut = type.getField("mFluidOutputs"),
                power = type.getField("mEUt");
        int found = 0;
        for (Object gt : recipes) {
            ItemStack[] out = (ItemStack[]) outputs.get(gt);
            if (out == null
                    || out.length != 1
                    || out[0] == null
                    || out[0].stackSize != count
                    || !out[0].isItemEqual(result)
                    || !Plan.same(out[0], result)
                    || present((Object[]) fluidsIn.get(gt))
                    || present((Object[]) fluidsOut.get(gt))
                    || !enabled(gt)
                    || !sameInputs((ItemStack[]) inputs.get(gt), wanted)) continue;
            int eut = power.getInt(gt);
            if (eut <= 0 || found != 0 && found != eut) return 0;
            found = eut;
        }
        return found;
    }

    private static boolean present(Object[] array) {
        if (array != null) for (Object item : array) if (item != null) return true;
        return false;
    }

    private static boolean sameInputs(ItemStack[] actual, List<ItemStack> wanted) {
        if (actual == null || wanted.isEmpty()) return false;
        List<ItemStack> rest = new ArrayList<>(wanted);
        for (ItemStack stack : actual) {
            if (stack == null) continue;
            int i = 0;
            while (i < rest.size()
                    && !(Plan.same(stack, rest.get(i)) && stack.stackSize == rest.get(i).stackSize))
                i++;
            if (i == rest.size()) return false;
            rest.remove(i);
        }
        return rest.isEmpty();
    }
}
