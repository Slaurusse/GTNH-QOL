package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.Settings.Flag.*;

import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;

import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

import java.nio.*;
import java.util.*;

final class Overlay {
    static final int ROUTE_RANGE = 128;
    static final int[] COLORS = {0xff64e8dc, 0xffef79ae, 0xffffcb71, 0xff82c9ff, 0xffb299ef};
    final FloatBuffer model = BufferUtils.createFloatBuffer(16),
            projection = BufferUtils.createFloatBuffer(16),
            projected = BufferUtils.createFloatBuffer(4);
    final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    final Map<Storage.Box, int[]> points = new LinkedHashMap<>();
    private final ChestTrail trail = new ChestTrail();
    private NavigationPointer pointer;
    private Storage.Box destination;
    final WorkRoute work = new WorkRoute();

    void clear() {
        work.clear();
        points.clear();
        trail.clear();
        destination = null;
        pointer = null;
    }

    static double distance(Storage.Box b) {
        if ((!b.work && b.take.isEmpty()) || b.dim != mc.thePlayer.dimension)
            return Double.POSITIVE_INFINITY;
        double d = b.distance();
        if (d > ROUTE_RANGE * ROUTE_RANGE
                || !mc.theWorld.blockExists(b.x, b.y, b.z)
                || mc.theWorld.getBlock(b.x, b.y, b.z) != b.block
                || ((b.x2 != b.x || b.z2 != b.z)
                        && (!mc.theWorld.blockExists(b.x2, b.y, b.z2)
                                || mc.theWorld.getBlock(b.x2, b.y, b.z2) != b.block)))
            return Double.POSITIVE_INFINITY;
        return d;
    }

    private static double reachable(Storage.Box b) {
        return BaseLink.INSTANCE.full && b.dim == mc.thePlayer.dimension
                ? b.distance()
                : distance(b);
    }

    static int color(Storage.Box b) {
        if (b.work) return GOOD;
        return COLORS[Math.floorMod(b.x * 13 + b.z * 31 + b.y, COLORS.length)];
    }

    Storage.Box routeTarget() {
        // A deliberate HUD search temporarily takes priority. The normal route resumes on expiry.
        if (BaseLink.INSTANCE.pin != null) return BaseLink.INSTANCE.pin;
        HudSearch focus = Client.store.nearby.focus;
        if (ROUTE.on && SEARCH.on && TRACK.on) {
            if (focus != null) return focus.preferred(Overlay::reachable);
            Storage.Box pickup = Client.store.demand.nearest(Overlay::reachable);
            if (pickup != null) return pickup;
        }
        return focus == null ? work.target() : null;
    }

    void world(float partial) {
        points.clear();
        pointer = null;
        destination = routeTarget();
        if (destination == null) trail.clear();
        if (mc.renderViewEntity == null
                || (destination == null
                        && (Client.store.highlighted().isEmpty() || (!OUTLINE.on && !CARDS.on))))
            return;
        ScaledResolution size = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        int k = size.getScaleFactor();
        Entity camera = mc.renderViewEntity;
        double cx = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partial;
        double cy = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partial;
        double cz = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partial;
        if (CARDS.on || destination != null) {
            model.clear();
            projection.clear();
            viewport.clear();
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, model);
            GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
            GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        }
        if (destination != null) {
            pointer =
                    NavigationPointer.project(
                            model,
                            projection,
                            destination.centerX() - cx,
                            destination.y + .5 - cy,
                            destination.centerZ() - cz,
                            size.getScaledWidth(),
                            size.getScaledHeight());
        }
        begin();
        try {
            mc.entityRenderer.disableLightmap(0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDepthMask(false);
            if (destination != null && Double.isFinite(distance(destination))) {
                GL11.glPushMatrix();
                try {
                    GL11.glTranslated(-cx, -cy, -cz);
                    trail.draw(mc.thePlayer, destination, partial, model, projection, cx, cy, cz);
                } finally {
                    GL11.glPopMatrix();
                }
            }
            if (!SEARCH.on || !TRACK.on || !CARDS.on && !OUTLINE.on) return;
            for (Storage.Box b : Client.store.highlighted()) {
                if (b.distance() > 64 * 64 || !Double.isFinite(distance(b))) continue;
                double x = b.x - cx, y = b.y - cy, z = b.z - cz;
                double x2 = b.x2 + 1 - cx, z2 = b.z2 + 1 - cz;
                if (OUTLINE.on) {
                    AxisAlignedBB edge =
                            AxisAlignedBB.getBoundingBox(
                                    x + .025, y + .005, z + .025, x2 - .025, y + .97, z2 - .025);
                    GL11.glLineWidth(4);
                    RenderGlobal.drawOutlinedBoundingBox(edge, 0x15161a);
                    GL11.glLineWidth(2);
                    RenderGlobal.drawOutlinedBoundingBox(edge, color(b) & 0xffffff);
                }
                if (CARDS.on) {
                    projected.clear();
                    if (GLU.gluProject(
                                    (float) ((x + x2) / 2),
                                    (float) (y + 1.01),
                                    (float) ((z + z2) / 2),
                                    model,
                                    projection,
                                    viewport,
                                    projected)
                            && projected.get(2) > 0
                            && projected.get(2) < 1) {
                        int px = Math.round(projected.get(0) / k),
                                py = Math.round((mc.displayHeight - projected.get(1)) / k);
                        if (px >= 0
                                && py >= 0
                                && px < size.getScaledWidth()
                                && py < size.getScaledHeight()) points.put(b, new int[] {px, py});
                    }
                }
            }
        } finally {
            end();
        }
    }

    void draw(int w, int h) {
        draw(w, h, mc.currentScreen instanceof HudCursor ? (HudCursor) mc.currentScreen : null);
    }

    void draw(int w, int h, HudCursor cursor) {
        draw(
                w,
                h,
                cursor,
                cursor == null
                        && mc.currentScreen == null
                        && Keyboard.isKeyDown(Keyboard.KEY_LSHIFT));
    }

    void draw(int w, int h, HudCursor cursor, boolean details) {
        if (cursor != null) cursor.targets.clear();
        begin();
        try {
            List<View.Rect> used = new ArrayList<>();
            View.Hud hud = null;
            if (HUD.on && Client.plan != null) {
                int n =
                        Client.plan.complete
                                ? 0
                                : Math.min(Settings.limit, Client.plan.tasks.size());
                hud = View.hud(w, h, n, LEFT.on);
                if (LOAD_COUNTS.on) hud = HudInputs.expand(hud, w, Client.plan);
                used.add(hud);
                if (Client.store.nearby.focus != null || cursor != null)
                    used.add(new View.Rect(hud.x, hud.y + hud.h + 2, hud.w, 17));
            }
            NavigationPointer marker = null;
            if (pointer != null
                    && destination != null
                    && (destination.work
                            ? work.target() == destination
                            : SEARCH.on
                                    && TRACK.on
                                    && (BaseLink.INSTANCE.pin == destination
                                            || ROUTE.on
                                                    && (Client.store.nearby.focus == null
                                                                    ? Client.store.demand.boxes
                                                                    : Client.store
                                                                            .nearby
                                                                            .focus
                                                                            .boxes)
                                                            .contains(destination)))) {
                View.Rect occupied = hud;
                if (hud != null && used.size() > 1)
                    occupied = new View.Rect(hud.x, hud.y, hud.w, hud.h + 19);
                marker = pointer.avoid(occupied, w, h);
                used.add(marker.bounds());
            }
            if (SEARCH.on && TRACK.on && CARDS.on) {
                Map<Storage.Box, View.Rect> cards = new LinkedHashMap<>();
                for (Map.Entry<Storage.Box, int[]> e : points.entrySet()) {
                    Storage.Box b = e.getKey();
                    if (b.take.isEmpty() || b.dim != mc.thePlayer.dimension) continue;
                    int[] target = e.getValue();
                    int count = Math.min(12, b.take.size()), cols = Math.min(4, count);
                    int cw = Math.max(138, 15 + cols * 48), ch = 43 + ((count + 3) / 4) * 32;
                    View.Rect p = View.place(w, h, target[0], target[1], cw, ch, used);
                    if (p == null) continue;
                    if (ARROWS.on)
                        connector(
                                View.clamp(target[0], p.x + 4, p.x + p.w - 4),
                                p.y + p.h,
                                target[0],
                                target[1],
                                color(b));
                    cards.put(b, p);
                }
                for (Map.Entry<Storage.Box, View.Rect> entry : cards.entrySet())
                    pickup(entry.getKey(), entry.getValue(), cursor);
            }
            if (marker != null) navigation(marker, destination, w, h, used);
            if (hud != null) {
                tasks(hud, cursor);
                if (details) HudInputs.next(hud, w, h, Client.plan);
                HudSearch focus = Client.store.nearby.focus;
                if (focus != null || cursor != null) {
                    int sy = hud.y + hud.h + 2;
                    card(hud.x, sy, hud.w, 17, CANVAS);
                    fit(
                            focus == null
                                    ? Lang.t("overlay.lmb_item_rmb_ingredients_esc_exit")
                                    : focus.status(),
                            hud.x + 6,
                            sy + 5,
                            hud.w - 12,
                            focus == null ? DIM : BLUE);
                }
            }
        } finally {
            end();
        }
    }

    static boolean hideDistance(boolean edge, boolean cards, boolean work, double distance) {
        return !edge && cards && !work && distance <= ROUTE_RANGE;
    }

    static void navigation(
            NavigationPointer marker, Storage.Box box, int w, int h, List<View.Rect> used) {
        int c = color(box);
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(marker.x, marker.y, 0);
            if (marker.edge) {
                GL11.glRotated(Math.toDegrees(marker.angle), 0, 0, 1);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glBegin(GL11.GL_TRIANGLES);
                try {
                    triangle(10, 8, 7, CANVAS);
                    triangle(7, 6, 5, c);
                } finally {
                    GL11.glEnd();
                }
            } else {
                // A visible destination is an endpoint, not a command to go down.
                GL11.glRotatef(45, 0, 0, 1);
                rect(-6, -6, 12, 12, 0xff101318);
                rect(-5, -5, 10, 10, c);
                rect(-3, -3, 6, 6, CANVAS);
                rect(-1, -1, 2, 2, c);
            }
        } finally {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glColor4f(1, 1, 1, 1);
            GL11.glPopMatrix();
        }
        double distance = Math.sqrt(box.distance());
        if (!Double.isFinite(distance) || hideDistance(marker.edge, CARDS.on, box.work, distance))
            return;
        long height = Math.round(box.y - mc.thePlayer.boundingBox.minY);
        String label =
                (box.work ? clip(box.name, Math.min(w - 100, 182)) + "  ·  " : "")
                        + Math.round(distance)
                        + (" " + Lang.t("base_screen.m"))
                        + (height == 0 ? "" : "  Y " + (height > 0 ? "+" : "") + height);
        int width = width(label) + 10;
        int x = View.clamp(marker.x - width / 2, 4, w - width - 4);
        for (int y : new int[] {marker.y + 14, marker.y - 29, marker.y + 31, marker.y - 46}) {
            View.Rect r = new View.Rect(x, y, width, 15);
            if (y < 3 || y + 15 > h - 29 || used.stream().anyMatch(r::overlaps)) continue;
            card(x, y, width, 15, CANVAS);
            text(label, x + 5, y + 4, c);
            break;
        }
    }

    private static void triangle(int tip, int base, int half, int c) {
        GL11.glColor4ub((byte) (c >> 16), (byte) (c >> 8), (byte) c, (byte) 255);
        GL11.glVertex2f(tip, 0);
        GL11.glVertex2f(-base, -half);
        GL11.glVertex2f(-base, half);
    }

    static void connector(int x, int y, int tx, int ty, int c) {
        double dx = tx - x, dy = ty - y, length = Math.hypot(dx, dy);
        if (length < 3) return;
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(x, y, 0);
            GL11.glRotated(-Math.toDegrees(Math.atan2(dx, dy)), 0, 0, 1);
            int l = (int) length;
            rect(-2, 0, 4, l, CANVAS);
            rect(-1, 0, 2, l, c);
        } finally {
            GL11.glPopMatrix();
        }
    }

    static void pickup(Storage.Box b, View.Rect p) {
        pickup(b, p, null);
    }

    static void pickup(Storage.Box b, View.Rect p, HudCursor cursor) {
        int x = p.x, y = p.y, w = p.w, h = p.h, c = color(b);
        card(x, y, w, h, BG);
        marker(x, y, h, c);
        String label =
                b.take.stream().anyMatch(a -> a.count == 0)
                        ? Lang.t("overlay.found")
                        : Settings.isLoot(b)
                                        && b != BaseLink.INSTANCE.pin
                                        && Client.store.nearby.focus == null
                                ? Lang.t("loot.tab")
                                : Lang.t("craft_hint.take");
        fit(b.name, x + 8, y + 6, w - 20 - width(label), TEXT);
        right(label, x + w - 7, y + 6, c);
        fit(
                b.x
                        + ", "
                        + b.y
                        + ", "
                        + b.z
                        + "   ·   "
                        + (Client.tick - BaseLink.INSTANCE.checkedAt(b)) / 20
                        + (" " + Lang.t("base_link.s_ago")),
                x + 8,
                y + 18,
                w - 13,
                DIM);
        int count = Math.min(12, b.take.size()), cols = Math.min(4, count), cw = (w - 10) / cols;
        for (int i = 0; i < count; i++) {
            int sx = x + 6 + (i % 4) * cw, sy = y + 30 + (i / 4) * 32;
            Storage.Pickup a = b.take.get(i);
            if (cursor != null && Client.plan != null) {
                Plan.Step source = null;
                for (Plan.Step step : Client.plan.visibleSteps)
                    if (Plan.same(step.output.itemStack, a.stack)) {
                        source = step;
                        break;
                    }
                cursor.add(sx, sy, cw, 30, a.stack, source);
            }
            item(a.stack, sx + cw / 2 - 13, sy);
            long amount = a.count == 0 ? BaseLink.INSTANCE.located(b, a.stack) : a.count;
            String n =
                    amount == 0
                            ? Lang.t("overlay.available")
                            : number(amount)
                                    + (b.fluidLabel != null ? (" " + Lang.t("base_screen.l")) : "");
            mc.fontRenderer.drawStringWithShadow(n, sx + cw / 2 + 12 - width(n) / 2, sy + 8, TEXT);
            center(b.fluidLabel == null ? Plan.label(a.stack) : b.fluidLabel, sx, sy + 19, cw, DIM);
        }
        if (b.take.size() > count)
            right(
                    (Lang.t("overlay.more") + " ") + (b.take.size() - count),
                    x + w - 6,
                    y + h - 11,
                    GOLD);
    }

    static void tasks(View.Hud p, HudCursor cursor) {
        int x = p.x, y = p.y, w = p.w - p.inputs;
        Plan plan = Client.plan;
        Plan.Step goal = plan.goal();
        card(x, y, p.w, p.h, BG);
        if (goal == null) {
            text(Lang.t("overlay.no_operations"), x + 8, y + 8, DIM);
            return;
        }
        if (cursor != null) cursor.add(x + 1, y + 1, p.w - 2, 20, goal.output.itemStack, goal);
        if (p.inputs > 0) center(Lang.t("hud_inputs.insert"), x + w, y + 7, p.inputs, BLUE);
        item(goal.output.itemStack, x + 6, y + 4);
        fit(Plan.label(goal.output.itemStack), x + 27, y + 7, w - 72, TEXT);
        right("×" + number(goal.want), x + w - 6, y + 7, GOLD);
        if (plan.complete) {
            text(Lang.t("options.done"), x + 8, y + 23, GOOD);
            return;
        }
        int first = plan.currentIndex;
        int shown = p.rows, height = p.rowHeight;
        int from = Math.max(0, Math.min(first, plan.tasks.size() - shown));
        for (int i = 0; i < shown; i++) {
            int index = from + i;
            Plan.Step s = plan.tasks.get(index);
            int top = p.top(i);
            int nameY = top + (height - 17) / 4;
            int detailY = top + (height + 1) / 2;
            int barY = top + height - (height >= 32 ? 4 : 2);
            if (cursor != null) cursor.add(x + 1, top, p.w - 2, height, s.output.itemStack, s);
            boolean current = index == first;
            rect(x + 1, top, p.w - 2, 1, EDGE);
            if (current) {
                rect(x + 1, top + 1, p.w - 2, height - 1, ACTIVE);
                marker(x, top, height, GOOD);
            }
            if (p.inputs > 0) HudInputs.row(s, x + w, top, p.inputs, height);
            right("" + (index + 1), x + 18, top + (height - 9) / 2, current ? GOOD : DIM);
            item(s.output.itemStack, x + 21, top + (height - 17) / 2);
            String qty = number(s.displayedHave()) + "/" + number(s.want);
            fit(Plan.label(s.output.itemStack), x + 41, nameY, w - 51 - width(qty), TEXT);
            right(
                    qty,
                    x + w - 6,
                    nameY,
                    s.material == null && s.runs == 0 && s.pickup == 0 ? GOOD : GOLD);
            MachineIcon icon = plan.icons.getOrDefault(s.id, MachineIcon.NONE);
            Storage.Box selected = current ? Client.overlay.work.machineFor(s) : null;
            net.minecraft.item.ItemStack machineStack =
                    selected == null ? icon.stack : selected.workIcon;
            int left = x + 41;
            if (s.material != null && s.toCollect() > 0 && s.material.free() > 0)
                fit(
                        (Lang.t("overlay.take") + " ")
                                + number(s.toCollect())
                                + (" " + Lang.t("overlay.missing") + " ")
                                + number(s.material.free()),
                        left,
                        detailY,
                        w - 47,
                        current ? GOOD : DIM);
            else if (s.toCollect() > 0 && !s.waitingForOutput())
                fit(
                        (Lang.t("client.take") + " ") + s.toCollect(),
                        left,
                        detailY,
                        w - 47,
                        current ? GOOD : DIM);
            else if (s.material != null)
                fit(
                        (Lang.t("craft_hint.missing") + " ") + number(s.remaining()),
                        left,
                        detailY,
                        w - 47,
                        current ? GOOD : DIM);
            else if (s.runs == 0) text(Lang.t("options.done"), left, detailY, GOOD);
            else {
                if (machineStack != null) {
                    GL11.glPushMatrix();
                    try {
                        GL11.glTranslatef(left, detailY - 2, 0);
                        GL11.glScalef(.75f, .75f, 1);
                        item(machineStack, 0, 0);
                    } finally {
                        GL11.glPopMatrix();
                    }
                    left += 15;
                }
                String runs = "×" + number(s.runs);
                String caption = selected == null ? icon.prefix() + s.machine() : selected.name;
                if (s.loadedRuns > 0) runs = s.loadStatus();
                if (s.workbench) {
                    String key = CraftHint.shortcut(Client.Action.CRAFT.key);
                    caption =
                            Lang.t("overlay.crafting_table_nei")
                                    + (key == null ? "" : " [" + key.replace(" + ", "+") + "]");
                }
                String machine = clip(caption, x + w - 12 - left - width(runs));
                text(machine + "  " + runs, left, detailY, current ? GOOD : DIM);
            }
            rect(x + 41, barY, w - 48, 1, CANVAS);
            rect(
                    x + 41,
                    barY,
                    (int)
                            ((w - 48)
                                    * Math.min(
                                            1d, s.displayedHave() / (double) Math.max(1, s.want))),
                    1,
                    GOOD);
        }
        if (cursor != null && plan.current() != null)
            cursor.add(
                    x + 1,
                    y + p.h - 15,
                    p.w - 2,
                    14,
                    plan.current().output.itemStack,
                    plan.current());
        String group = plan.current() == null ? FavoriteLibrary.NONE : plan.current().category;
        int room = p.w - 14;
        if (!FavoriteLibrary.NONE.equals(group)) {
            String badge = clip(group, room / 3);
            int size = width(badge) + 9;
            if (width(plan.currentHint()) + size + 5 <= room) {
                right(badge, x + p.w - 7, y + p.h - 11, GOOD);
                room -= size + 4;
            }
        }
        fit(plan.currentHint(), x + 7, y + p.h - 11, room, GOLD);
    }
}
