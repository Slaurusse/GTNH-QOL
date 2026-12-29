package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.recipe.Recipe.RecipeId;
import codechicken.nei.recipe.RecipeHandlerRef;
import codechicken.nei.recipe.ShapedRecipeHandler;
import codechicken.nei.recipe.TemplateRecipeHandler;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.*;

/** Only inspect loaded block identities and machine capabilities, never their inventories. */
final class WorkRoute {
    private static final String GT = "gregtech.api.metatileentity.BaseMetaTileEntity";
    private static final int RANGE = Overlay.ROUTE_RANGE;
    private Plan plan;
    private int calculation;
    private RecipeId recipe;
    private boolean bench;
    private Object map;
    private long voltage;
    private int steamInputs;
    static final int INVALID = -3, BRONZE = -2, STEEL = -1;
    private final Map<Integer, Integer> variants = new HashMap<>();
    private Storage.Box checking;
    private String title;
    private Storage.Box closest, supplied;
    private int scanAt, retryAt;
    private final ArrayDeque<TileEntity> pendingTiles = new ArrayDeque<>();
    private final ArrayDeque<int[]> chunks = new ArrayDeque<>();
    private final ArrayDeque<int[]> sections = new ArrayDeque<>();

    void clear() {
        plan = null;
        supplied = null;
        recipe = null;
        map = null;
        closest = null;
        variants.clear();
        sections.clear();
        chunks.clear();
        pendingTiles.clear();
    }

    static Plan.Step action(Plan p) {
        if (p == null || p.complete || p.lootPickup != null) return null;
        // A hidden tool for a later bench operation cannot block a ready machine.
        // ToolNotice already checks the inputs of the active branch.
        Plan.Step step = p.current();
        if (p.toolNotice != null) {
            ToolNotice note = p.toolNotice;
            if (note.pickup() || note.cost != null || note.recipe == null) return null;
            step = note.recipe;
        }
        if (step == null) {
            // Smart mode omits the final series of table crafts from the HUD.
            for (Plan.Need need : p.needs) if (need.missing > 0) return null;
            for (Plan.Step s : p.steps)
                if (s.pickup > 0 || s.runs > 0 && !Recipes.grid(s.id)) return null;
            step = p.goal();
        }
        if (step == null
                || step.material != null
                || step.runs <= 0
                || step.pickup > 0 && !step.waitingForOutput()
                || !step.shortages.isEmpty()) return null;
        // When browsing ahead, a producer may still have its previous batch in progress.
        for (codechicken.nei.bookmark.BookmarkItem source : step.producers.values())
            if (source != null)
                for (Plan.Step prev : p.steps)
                    if (source.recipeId.equals(prev.id)
                            && prev.unfinished()
                            && !Recipes.grid(prev.id)) return null;
        return step;
    }

    static long required(long eut, int amps) {
        if (eut <= 0 || amps <= 0) return 0;
        return 1 + (eut - 1) / amps;
    }

    static boolean compatible(
            Object wanted, Object actual, long required, long input, int tier, boolean electric) {
        return wanted != null
                && wanted == actual
                && electric
                && tier >= 0
                && required > 0
                && input >= required;
    }

    static Object cached(RecipeHandlerRef ref) {
        return ((TemplateRecipeHandler) ref.handler).arecipes.get(ref.recipeIndex);
    }

    private boolean needsTable(Plan p, Plan.Step current) {
        // A 2x2 result can still depend on a 3x3 intermediate.
        Set<RecipeId> chain = new HashSet<>();
        chain.add(current.id);
        for (int i = p.steps.size() - 1; i >= 0; i--) {
            Plan.Step s = p.steps.get(i);
            if (!chain.contains(s.id) || s.runs <= 0 || !Recipes.grid(s.id)) continue;
            RecipeHandlerRef ref = RecipeHandlerRef.of(s.id);
            if (ref == null) return true;
            if (ref.handler instanceof ShapedRecipeHandler) {
                if (!((ShapedRecipeHandler) ref.handler).isRecipe2x2(ref.recipeIndex)) return true;
            } else if (ref.handler.getIngredientStacks(ref.recipeIndex).size() > 4) return true;
            for (codechicken.nei.bookmark.BookmarkItem source : s.producers.values())
                if (source != null) chain.add(source.recipeId);
        }
        return false;
    }

    private void configure(Plan.Step step) {
        closest = null;
        variants.clear();
        sections.clear();
        chunks.clear();
        pendingTiles.clear();
        scanAt = 0;
        map = null;
        voltage = 0;
        retryAt = Client.tick + 200;
        title = null;
        recipe = step == null ? null : step.id;
        if (recipe == null) return;
        bench = Recipes.grid(recipe);
        if (bench) {
            title = Lang.t("plan.crafting_table");
            try {
                if (!needsTable(plan, step)) title = null;
            } catch (RuntimeException | LinkageError unsupported) {
            }
            return;
        }
        MachineRecipe resolved = MachineRecipe.find(step);
        if (resolved == null || resolved.voltage <= 0) return;
        map = resolved.map;
        voltage = resolved.voltage;
        steamInputs = resolved.steamInputs;
        title = step.machine();
    }

    static String benchName(String type) {
        if ("forestry.factory.tiles.TileWorktable".equals(type))
            return Lang.t("work_route.worktable_forestry");
        if ("tconstruct.tools.logic.CraftingStationLogic".equals(type))
            return Lang.t("work_route.crafting_station_tinkers");
        return null;
    }

    /** Only the distance-first policy can discard a farther machine before seeing its tier. */
    private boolean distanceFirst() {
        return bench || !HIGH_TIER.on;
    }

    static boolean prefer(
            boolean high, int tier, double distance, int oldTier, double oldDistance) {
        if (tier == INVALID) return false;
        if (oldTier == INVALID) return true;
        if (high && tier != oldTier) return tier > oldTier;
        return distance < oldDistance || distance == oldDistance && tier > oldTier;
    }

    private static String prefix(int tier) {
        if (tier == BRONZE) return (Lang.t("work_route.steam_bronze") + " ");
        if (tier == STEEL) return (Lang.t("work_route.steam_steel") + " ");
        if (tier == 0) return "ULV · ";
        return new MachineIcon(null, tier).prefix();
    }

    // Public GT API only. Cache lookups once, and keep GT optional for the client.
    private static final class GregTech {
        final Class<?> base = Class.forName(GT);
        final Class<?> basic =
                Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine");
        final Class<?> bronze = Class.forName(basic.getName() + "Bronze");
        final Class<?> steel = Class.forName(basic.getName() + "Steel");
        final Object[] registered =
                (Object[])
                        Class.forName("gregtech.api.GregTechAPI")
                                .getField("METATILEENTITIES")
                                .get(null);
        final java.lang.reflect.Method locked = base.getMethod("privateAccess"),
                owner = base.getMethod("getOwnerUuid"),
                id = base.getMethod("getMetaTileID"),
                meta = base.getMethod("getMetaTileEntity");

        GregTech() throws ReflectiveOperationException {}

        Object machine(TileEntity tile, int variant) throws ReflectiveOperationException {
            if ((Boolean) locked.invoke(tile)
                    && !mc.thePlayer.getUniqueID().equals(owner.invoke(tile))) return null;
            Object m = meta.invoke(tile);
            if (m == null && variant > 0 && variant < registered.length) m = registered[variant];
            return basic.isInstance(m) ? m : null;
        }
    }

    private static GregTech api;

    private static GregTech api() throws ReflectiveOperationException {
        if (api == null) api = new GregTech();
        return api;
    }

    static Storage.Box machineAt(int x, int y, int z) {
        if (mc.theWorld == null || mc.thePlayer == null || !mc.theWorld.blockExists(x, y, z))
            return null;
        TileEntity tile = mc.theWorld.getTileEntity(x, y, z);
        if (tile == null || tile.isInvalid() || !tile.getClass().getName().startsWith("gregtech."))
            return null;
        try {
            GregTech gt = api();
            if (!gt.base.isInstance(tile)) return null;
            int id = ((Number) gt.id.invoke(tile)).intValue();
            if (id <= 0 || gt.machine(tile, id) == null) return null;
            Storage.Box b = workBox(x, y, z, Lang.t("storage.gt_machine"), id, 0);
            if (b.workIcon != null) b.name = Plan.label(b.workIcon);
            return b;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null;
        }
    }

    // Independent of the route toggles. A player may load another compatible machine.
    static boolean accepts(Storage.Box box, Plan.Step step) {
        if (step.id == null || step.runs <= 0 || Recipes.grid(step.id)) return false;
        String handler = step.id.getHandlerName();
        if (box.block instanceof net.minecraft.block.BlockFurnace)
            return "codechicken.nei.recipe.FurnaceRecipeHandler".equals(handler)
                    || "Печь".equals(handler)
                    || "Furnace".equals(handler);
        TileEntity tile = mc.theWorld.getTileEntity(box.x, box.y, box.z);
        if (tile == null || !tile.getClass().getName().startsWith("gregtech.")) return false;
        try {
            GregTech gt = api();
            if (!gt.base.isInstance(tile)) return false;
            Object machine = gt.machine(tile, ((Number) gt.id.invoke(tile)).intValue());
            if (machine == null) return false;
            MachineRecipe r = MachineRecipe.find(step);
            return r != null && tier(gt, machine, r.map, r.voltage, r.steamInputs, true) != INVALID;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return false;
        }
    }

    private static int tier(
            GregTech gt, Object machine, Object map, long voltage, int steamInputs, boolean steam)
            throws ReflectiveOperationException {
        if (!gt.bronze.isInstance(machine)) return machineTier(gt.basic, machine, map, voltage);
        return steamTier(
                map,
                gt.basic.getMethod("getRecipeMap").invoke(machine),
                voltage,
                steamInputs,
                gt.basic.getField("mInputSlotCount").getInt(machine),
                gt.steel.isInstance(machine),
                steam && Boolean.TRUE.equals(gt.basic.getMethod("isSteampowered").invoke(machine)));
    }

    private void inspect(TileEntity tile) {
        if (tile == null || tile.isInvalid() || tile.getWorldObj() != mc.theWorld) return;
        double d = mc.thePlayer.getDistanceSq(tile.xCoord + .5, tile.yCoord + .5, tile.zCoord + .5);
        if (d > RANGE * RANGE || distanceFirst() && closest != null && d > closest.distance())
            return;
        String name = tile.getClass().getName();
        if (bench) {
            String kind = benchName(name);
            if (kind != null) offer(tile.xCoord, tile.yCoord, tile.zCoord, kind);
        } else if (name.startsWith("gregtech.")) {
            try {
                GregTech gt = api();
                if (!gt.base.isInstance(tile)) return;
                int variant = ((Number) gt.id.invoke(tile)).intValue();
                Object m = gt.machine(tile, variant);
                if (m == null) return;
                Integer tier = variants.get(variant);
                if (tier == null) {
                    tier = tier(gt, m, map, voltage, steamInputs, STEAM_ROUTE.on);
                    if (variant > 0
                            && variant < gt.registered.length
                            && gt.registered[variant] != null) variants.put(variant, tier);
                }
                if (!prefer(
                        HIGH_TIER.on,
                        tier,
                        d,
                        closest == null ? INVALID : closest.workTier,
                        closest == null ? Double.POSITIVE_INFINITY : closest.distance())) return;
                if (checking != null && checking.meta == variant && checking.workTier == tier) {
                    closest = checking;
                    return;
                }
                Storage.Box b =
                        workBox(
                                tile.xCoord,
                                tile.yCoord,
                                tile.zCoord,
                                prefix(tier) + title,
                                variant,
                                tier);
                if (!Settings.ignored(b) && !Settings.machineIgnored(b)) closest = b;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                /* No guessing from the icon. */
            }
        }
    }

    // In GTNH 2.9.3 both steam variants query their recipe map at TierEU.LV.
    // Their electric input is zero and does not describe this limit.
    static int steamTier(
            Object wanted,
            Object actual,
            long required,
            int inputs,
            int slots,
            boolean steel,
            boolean enabled) {
        return enabled
                        && wanted != null
                        && wanted == actual
                        && required > 0
                        && required <= 32
                        && inputs > 0
                        && inputs <= slots
                ? (steel ? STEEL : BRONZE)
                : INVALID;
    }

    static int machineTier(Class<?> basic, Object machine, Object map, long voltage)
            throws ReflectiveOperationException {
        Object actual = basic.getMethod("getRecipeMap").invoke(machine);
        if (actual != map) return INVALID;
        int tier = basic.getField("mTier").getInt(machine);
        long max = ((Number) basic.getMethod("maxEUInput").invoke(machine)).longValue();
        boolean electric =
                Boolean.TRUE.equals(basic.getMethod("isElectric").invoke(machine))
                        && !Boolean.TRUE.equals(basic.getMethod("isSteampowered").invoke(machine));
        return compatible(map, actual, voltage, max, tier, electric) ? tier : INVALID;
    }

    private static Storage.Box workBox(int x, int y, int z, String name, int variant, int tier) {
        Storage.Box box = new Storage.Box();
        box.x = box.x2 = x;
        box.y = y;
        box.z = box.z2 = z;
        box.dim = mc.thePlayer.dimension;
        box.work = true;
        box.chest = false;
        box.name = name;
        box.block = mc.theWorld.getBlock(x, y, z);
        box.meta = variant;
        box.workTier = tier;
        if (variant > 0) {
            ItemStack icon = new ItemStack(box.block, 1, variant);
            if (icon.getItem() != null) box.workIcon = icon;
        }
        return box;
    }

    private void offer(int x, int y, int z, String name) {
        if (!mc.theWorld.blockExists(x, y, z)) return;
        Storage.Box box = workBox(x, y, z, name, 0, 0);
        if (!Settings.ignored(box) && (closest == null || box.distance() < closest.distance()))
            closest = box;
    }

    Storage.Box machineFor(Plan.Step step) {
        return !bench && recipe != null && recipe.equals(step.id) ? target() : null;
    }

    private static double distanceToSection(int[] p) {
        double x = Math.max(0, Math.abs((p[0] * 16 + 8) - mc.thePlayer.posX) - 8);
        double y = Math.max(0, Math.abs((p[1] * 16 + 8) - mc.thePlayer.posY) - 8);
        double z = Math.max(0, Math.abs((p[2] * 16 + 8) - mc.thePlayer.posZ) - 8);
        return x * x + y * y + z * z;
    }

    // Pre-sort horizontal offsets once, without reading the world or sorting
    // thousands of sections on the tick that starts a search.
    private static final List<int[]> OFFSETS = offsets();

    private static List<int[]> offsets() {
        List<int[]> list = new ArrayList<>();
        int r = RANGE / 16;
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) list.add(new int[] {dx, dz});
        list.sort(Comparator.comparingInt(p -> p[0] * p[0] + p[1] * p[1]));
        return list;
    }

    private int originX, originZ;

    private void refresh() {
        scanAt = Client.tick + (closest == null ? 40 : 100);
        originX = mc.thePlayer.chunkCoordX;
        originZ = mc.thePlayer.chunkCoordZ;
        chunks.addAll(OFFSETS);
    }

    // Only inspect loaded chunks inside the scan budget. A vanilla workbench
    // has no TileEntity, so queue its nonempty block sections separately.
    private void enqueue(int[] offset) {
        int cx = originX + offset[0], cz = originZ + offset[1];
        double bound = closest == null || !distanceFirst() ? RANGE * RANGE : closest.distance();
        if (distanceToSection(new int[] {cx, mc.thePlayer.chunkCoordY, cz}) > bound
                || !mc.theWorld.getChunkProvider().chunkExists(cx, cz)) return;
        net.minecraft.world.chunk.Chunk chunk = mc.theWorld.getChunkFromChunkCoords(cx, cz);
        for (Object te : chunk.chunkTileEntityMap.values())
            if (te instanceof TileEntity) pendingTiles.add((TileEntity) te);
        if (!bench) return;
        ExtendedBlockStorage[] parts = chunk.getBlockStorageArray();
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] == null || parts[i].isEmpty()) continue;
            int[] p = {cx, i, cz};
            if (distanceToSection(p) <= bound) sections.add(p);
        }
    }

    private void section(int[] p) {
        if (closest != null && distanceToSection(p) >= closest.distance()) return;
        if (!mc.theWorld.getChunkProvider().chunkExists(p[0], p[2])) return;
        ExtendedBlockStorage part =
                mc.theWorld.getChunkFromChunkCoords(p[0], p[2]).getBlockStorageArray()[p[1]];
        if (part == null || part.isEmpty()) return;
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, y = i >> 8, z = (i >> 4) & 15;
            Block block = part.getBlockByExtId(x, y, z);
            if (block == Blocks.crafting_table
                    || block instanceof net.minecraft.block.BlockWorkbench) {
                int bx = (p[0] << 4) + x, by = (p[1] << 4) + y, bz = (p[2] << 4) + z;
                if (mc.thePlayer.getDistanceSq(bx + .5, by + .5, bz + .5) <= RANGE * RANGE)
                    offer(bx, by, bz, Lang.t("plan.crafting_table"));
            }
        }
    }

    private void scan(Plan active) {
        boolean retry = recipe != null && !bench && map == null && Client.tick >= retryAt;
        if (active != plan || active.calculation != calculation || retry) {
            boolean different = active != plan;
            plan = active;
            calculation = active.calculation;
            Plan.Step step = action(active);
            supplied = active.machines.destination(step);
            if (different || retry || step == null || !step.id.equals(recipe)) configure(step);
        }
        if (supplied != null
                && MACHINE_ROUTE.on
                && supplied.distance() <= RANGE * RANGE
                && mc.theWorld.blockExists(supplied.x, supplied.y, supplied.z)
                && !Settings.ignored(supplied)
                && !Settings.machineIgnored(supplied)) {
            Block block = mc.theWorld.getBlock(supplied.x, supplied.y, supplied.z);
            if (supplied.block instanceof net.minecraft.block.BlockFurnace
                    && block instanceof net.minecraft.block.BlockFurnace) {
                if (closest == null
                        || closest.block != block
                        || !closest.key().equals(supplied.key()))
                    closest =
                            workBox(
                                    supplied.x,
                                    supplied.y,
                                    supplied.z,
                                    Lang.t("machine_icon.furnace"),
                                    0,
                                    0);
                return;
            }
            if (block == supplied.block && map != null) {
                checking = closest != null && closest.key().equals(supplied.key()) ? closest : null;
                closest = null;
                try {
                    inspect(mc.theWorld.getTileEntity(supplied.x, supplied.y, supplied.z));
                    if (closest != null) return;
                } finally {
                    checking = null;
                }
            }
        }
        if (recipe == null
                || (bench ? !BENCH_ROUTE.on || title == null : !MACHINE_ROUTE.on || map == null)) {
            closest = null;
            return;
        }
        if (closest != null) {
            Storage.Box old = closest;
            closest = null;
            if (old.distance() <= RANGE * RANGE
                    && mc.theWorld.blockExists(old.x, old.y, old.z)
                    && mc.theWorld.getBlock(old.x, old.y, old.z) == old.block
                    && !Settings.ignored(old)
                    && (bench || !Settings.machineIgnored(old))) {
                if (old.block instanceof net.minecraft.block.BlockWorkbench) closest = old;
                else {
                    checking = old;
                    try {
                        inspect(mc.theWorld.getTileEntity(old.x, old.y, old.z));
                    } finally {
                        checking = null;
                    }
                }
            }
            if (closest == null) scanAt = 0;
        }
        net.minecraft.util.MovingObjectPosition hit = mc.objectMouseOver;
        if (hit != null
                && hit.typeOfHit == net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK
                && mc.theWorld.blockExists(hit.blockX, hit.blockY, hit.blockZ))
            inspect(mc.theWorld.getTileEntity(hit.blockX, hit.blockY, hit.blockZ));

        if (chunks.isEmpty()
                && pendingTiles.isEmpty()
                && sections.isEmpty()
                && (Client.tick >= scanAt
                        || originX != mc.thePlayer.chunkCoordX
                        || originZ != mc.thePlayer.chunkCoordZ)) refresh();
        long until = System.nanoTime() + 800000;
        // The global ticking list omits non-ticking tiles. Read only existing client
        // chunks, nearest first, with a bounded per-tick queue and no chunk loads.
        for (int i = 0; i < 160; i++) {
            if (System.nanoTime() >= until) break;
            if (i % 4 == 3 && !sections.isEmpty()) {
                section(sections.removeFirst());
                continue;
            }
            if (!pendingTiles.isEmpty()) {
                TileEntity tile = pendingTiles.removeFirst();
                if (mc.theWorld.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
                        && mc.theWorld.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile)
                    inspect(tile);
                continue;
            }
            if (chunks.isEmpty()) break;
            enqueue(chunks.removeFirst());
        }
        for (int i = 0; i < 24 && !sections.isEmpty() && System.nanoTime() < until; i++)
            section(sections.removeFirst());
    }

    String status() {
        if (Client.plan == null || Client.plan.complete) return Lang.t("work_route.no_active_plan");
        if (!VISIBLE.on) return Lang.t("work_route.hints_hidden");
        if (BaseLink.INSTANCE.pin != null || Client.store.nearby.focus != null)
            return Lang.t("work_route.manual_search_active");
        Plan.Step step = action(Client.plan);
        if (step == null) return Lang.t("work_route.gather_the_ingredients_or_tool_for");
        if (Recipes.grid(step.id) ? !BENCH_ROUTE.on : !MACHINE_ROUTE.on)
            return Lang.t("work_route.routing_disabled_in_settings");
        if (recipe == null) return Lang.t("work_route.waiting_for_the_plan_to_update");
        if (bench && title == null) return Lang.t("work_route.the_2_2_grid_is_enough");
        if (!bench && map == null)
            return (Lang.t("work_route.could_not_determine_recipe_and_voltage") + " ")
                    + recipe.getHandlerName();
        String info =
                title + (bench ? "" : (" " + Lang.t("work_route.min") + " ") + voltage + " EU/t");
        if (closest != null)
            return closest.name + " · " + closest.x + ", " + closest.y + ", " + closest.z;
        return info
                + " · "
                + (chunks.isEmpty() && pendingTiles.isEmpty() && sections.isEmpty()
                        ? Lang.t("work_route.no_compatible_block_in_loaded_chunks")
                        : Lang.t("work_route.searching"));
    }

    void tick(Plan active) {
        if (active == null
                || active.complete
                || !VISIBLE.on
                || !(BENCH_ROUTE.on || MACHINE_ROUTE.on)
                || Client.ownedCraft) {
            clear();
            return;
        }
        try {
            scan(active);
        } catch (RuntimeException | LinkageError bad) {
            clear();
            Client.LOG.debug("Unable to resolve work location", bad);
        }
    }

    Storage.Box target() {
        return closest != null
                        && plan == Client.plan
                        && !plan.complete
                        && calculation == plan.calculation
                        && (bench ? BENCH_ROUTE.on : MACHINE_ROUTE.on)
                        && BaseLink.INSTANCE.pin == null
                        && Client.store.nearby.focus == null
                ? closest
                : null;
    }
}
