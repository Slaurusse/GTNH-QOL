package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Draw.*;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.fluids.IFluidHandler;

/** One world click, consumed by Forge before Minecraft can mine or use a block. */
final class BlockPicker {
    private static World world;
    private static int dimension;
    private static Storage.Box hover;
    private static boolean invalid, machines, loot;

    static void cancel() {
        world = null;
        hover = null;
        invalid = false;
        machines = false;
        loot = false;
    }

    static boolean active() {
        return world != null
                && world == mc.theWorld
                && mc.thePlayer != null
                && !mc.thePlayer.isDead
                && mc.thePlayer.dimension == dimension
                && Settings.Flag.ENABLED.on
                && mc.currentScreen == null;
    }

    static void beginSelection() {
        beginSelection(false);
    }

    static void beginSelection(boolean machine) {
        beginSelection(machine, false);
    }

    static void beginSelection(boolean machine, boolean forLoot) {
        if (mc.theWorld == null || mc.thePlayer == null || !Settings.Flag.ENABLED.on) return;
        mc.displayGuiScreen(null);
        machines = machine;
        loot = forLoot;
        world = mc.theWorld;
        dimension = mc.thePlayer.dimension;
        invalid = false;
        tick();
    }

    private static Storage.Box pointed() {
        MovingObjectPosition hit = mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK)
            return null;
        int x = hit.blockX, y = hit.blockY, z = hit.blockZ;
        if (machines) return WorkRoute.machineAt(x, y, z);
        Storage.Box box = Client.store.locate(x, y, z);
        if (box == null) return null;
        if (loot
                && !(box.chest
                        || box.barrel
                        || box.inventory && WorkRoute.machineAt(x, y, z) == null)) return null;
        if (box.inventory || box.barrel || BaseLink.INSTANCE.records.containsKey(box.key()))
            return box;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof IFluidHandler
                || te != null
                        && te.getClass()
                                .getName()
                                .startsWith("com.jaquadro.minecraft.storagedrawers.")) return box;
        for (Storage.Box known : Client.store.active) if (known.key().equals(box.key())) return box;
        return null;
    }

    static void tick() {
        if (world == null) return;
        if (!active()) {
            cancel();
            return;
        }
        hover = pointed();
    }

    static boolean click(int button) {
        if (!active() || button < 0 || button > 1) return false;
        if (button == 1) {
            Client.message(
                    machines
                            ? Lang.t("block_picker.machine_selection_canceled")
                            : Lang.t("block_picker.storage_selection_canceled"));
            cancel();
            return true;
        }
        Storage.Box pick = pointed();
        if (pick == null) {
            invalid = true;
            return true;
        }
        boolean machine = machines, forLoot = loot;
        cancel();
        if (forLoot) {
            Settings.setLoot(pick, true);
            Client.message(
                    Lang.t("loot.added")
                            + " · "
                            + pick.name
                            + " "
                            + pick.x
                            + " "
                            + pick.y
                            + " "
                            + pick.z);
            return true;
        }
        boolean added = machine ? Settings.excludeMachine(pick, true) : Settings.addExcluded(pick);
        Client.message(
                (added
                                ? (machine
                                        ? (Lang.t("block_picker.excluded_from_routes") + " ")
                                        : (Lang.t("block_picker.excluded_from_search") + " "))
                                : (Lang.t("block_picker.already_blacklisted") + " "))
                        + pick.name
                        + "  "
                        + pick.x
                        + " "
                        + pick.y
                        + " "
                        + pick.z);
        return true;
    }

    static void render(int w, int h) {
        if (!active()) return;
        int len = Math.min(284, w - 10), x = (w - len) / 2, y = h / 2 + 21;
        begin();
        try {
            card(x, y, len, 36, CANVAS);
            String label =
                    hover == null
                            ? machines
                                    ? (invalid
                                            ? Lang.t(
                                                    "block_picker.select_a_single_block_gt_machine")
                                            : Lang.t("block_picker.aim_at_a_gt_machine"))
                                    : (invalid
                                            ? Lang.t("block_picker.this_block_is_not_storage")
                                            : Lang.t("block_picker.aim_at_a_storage_block"))
                            : hover.name + "   ·   " + hover.x + " " + hover.y + " " + hover.z;
            center(label, x + 4, y + 6, len - 8, hover != null ? GOOD : invalid ? GOLD : TEXT);
            center(
                    loot
                            ? Lang.t("loot.click")
                            : Lang.t("block_picker.left_click_blacklist_right_click_cancel"),
                    x + 4,
                    y + 21,
                    len - 8,
                    DIM);
        } finally {
            end();
        }
    }
}
