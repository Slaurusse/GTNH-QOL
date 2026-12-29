package io.github.gtnhqol;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/** Navigation geometry is relative to the player's feet. */
final class ChestTrail {
    private static final int EDGE = 0xff16181d;
    private static final double LIFT = .025, STEP = .5, SPACING = 1.8;
    private final List<Vec3> points = new ArrayList<>();
    private final NavigationPointer.Clip clip = new NavigationPointer.Clip();
    private Storage.Box cached;
    private long sampledAt;
    private final FloatBuffer lastModel = FloatBuffer.allocate(16),
            lastProjection = FloatBuffer.allocate(16);
    private boolean lastDirect;
    private double lastX, lastY, lastZ;
    private static final double[] DX = new double[25], DZ = new double[25];

    static {
        for (int i = 0; i <= 24; i++) {
            DX[i] = Math.cos(i * Math.PI / 12);
            DZ[i] = Math.sin(i * Math.PI / 12);
        }
    }

    private boolean airborne;
    boolean spatial;

    interface Surface {
        double height(double x, double y, double z);
    }

    void clear() {
        cached = null;
        points.clear();
    }

    Vec3 destination() {
        return points.get(points.size() - 1);
    }

    void draw(
            EntityPlayer player,
            Storage.Box target,
            float partialTicks,
            FloatBuffer model,
            FloatBuffer projection,
            double cx,
            double cy,
            double cz) {
        double x = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks;
        double y =
                player.boundingBox.minY + (player.lastTickPosY - player.posY) * (1 - partialTicks);
        double z = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks;
        long now = System.nanoTime();
        boolean flying = !player.onGround || player.capabilities.isFlying;
        boolean resample =
                cached != target
                        || flying != airborne
                        || now - sampledAt >= 300000000L
                        || points.get(0).squareDistanceTo(x, y + LIFT, z) > STEP * STEP / 4;
        if (resample) {
            sample(x, y, z, target, flying, (px, py, pz) -> floor(player.worldObj, px, py, pz));
            sampledAt = now;
            cached = target;
            airborne = flying;
        }
        double yaw = Math.toRadians(Minecraft.getMinecraft().renderViewEntity.rotationYaw);
        double phase = (now % 1800000000L) / 1e9;
        Vec3 from = Vec3.createVectorHelper(x, y + LIFT, z);
        Vec3 goal = Vec3.createVectorHelper(target.centerX(), target.y + .5, target.centerZ());
        if (resample
                || cx != lastX
                || cy != lastY
                || cz != lastZ
                || !model.equals(lastModel)
                || !projection.equals(lastProjection)) {
            lastDirect = spatial || folds(from, goal, model, projection, cx, cy, cz);
            lastX = cx;
            lastY = cy;
            lastZ = cz;
            for (int i = 0; i < 16; i++) {
                lastModel.put(i, model.get(i));
                lastProjection.put(i, projection.get(i));
            }
        }
        boolean direct = lastDirect;
        render(from, goal, direct, yaw, phase, Overlay.color(target));
    }

    // Compare each projected tangent with the direct route. A drop off a bed
    // or workbench can move *towards* the viewer on screen. Use one straight
    // segment in that case, without changing the cached terrain profile.
    boolean folds(
            Vec3 from,
            Vec3 goal,
            FloatBuffer model,
            FloatBuffer projection,
            double cx,
            double cy,
            double cz) {
        clip.set(model, projection, from.xCoord - cx, from.yCoord - cy, from.zCoord - cz);
        double x = clip.x, y = clip.y, w = clip.w;
        clip.set(model, projection, goal.xCoord - cx, goal.yCoord - cy, goal.zCoord - cz);
        // The derivative of x/w has positive denominator w². Avoid dividing
        // by w here because the trail starts directly under the camera.
        double dx = clip.x * w - x * clip.w, dy = clip.y * w - y * clip.w;
        if (dx * dx + dy * dy < 1e-12) return true;
        int n = points.size();
        boolean riser = Math.abs(goal.yCoord - destination().yCoord) > .8;
        for (int i = 1; i < n || (riser && i == n); i++) {
            Vec3 p = i == n ? goal : points.get(i);
            clip.set(model, projection, p.xCoord - cx, p.yCoord - cy, p.zCoord - cz);
            if ((w > 0 || clip.w > 0)
                    && dx * (clip.x * w - x * clip.w) + dy * (clip.y * w - y * clip.w) <= 0)
                return true;
            x = clip.x;
            y = clip.y;
            w = clip.w;
        }
        return false;
    }

    void sample(double x, double y, double z, Storage.Box target, boolean flying, Surface surface) {
        points.clear();
        points.add(Vec3.createVectorHelper(x, y + LIFT, z));
        double dx = target.centerX() - x, dz = target.centerZ() - z;
        double dy = target.y + .5 - y;
        double distance = Math.hypot(dx, dz);
        spatial = flying || Math.abs(dy) > 4 || (distance < .5 && Math.abs(dy) > .8);
        if (!spatial) {
            int steps = Math.max(1, (int) Math.ceil(distance / STEP));
            double height = y;
            for (int i = 1; i <= steps; i++) {
                double px = x + dx * i / steps, pz = z + dz * i / steps;
                double next = surface.height(px, height, pz);
                if (!Double.isFinite(next) || Math.abs(next - height) > 1.1) {
                    spatial = true;
                    break;
                }
                // Keep both sides of each height change, coalesce level runs.
                if (next != height) {
                    if (i > 1
                            && points.get(points.size() - 1)
                                            .squareDistanceTo(
                                                    x + dx * (i - 1) / steps,
                                                    height + LIFT,
                                                    z + dz * (i - 1) / steps)
                                    > .000001)
                        points.add(
                                Vec3.createVectorHelper(
                                        x + dx * (i - 1) / steps,
                                        height + LIFT,
                                        z + dz * (i - 1) / steps));
                    height = next;
                    points.add(Vec3.createVectorHelper(px, height + LIFT, pz));
                } else if (i == steps) points.add(Vec3.createVectorHelper(px, height + LIFT, pz));
            }
        }
        if (spatial) {
            // One continuous 3D segment, including a purely vertical flight.
            points.subList(1, points.size()).clear();
            points.add(Vec3.createVectorHelper(target.centerX(), target.y + .5, target.centerZ()));
        }
    }

    private static double floor(World world, double x, double referenceY, double z) {
        if (!(world.getChunkProvider() instanceof ChunkProviderClient)) return Double.NaN;
        ChunkProviderClient chunks = (ChunkProviderClient) world.getChunkProvider();
        int bx = MathHelper.floor_double(x), bz = MathHelper.floor_double(z);
        // Collision boxes may inspect an adjacent block. Guard those chunks as well.
        for (int cx = (bx - 1) >> 4; cx <= (bx + 1) >> 4; cx++)
            for (int cz = (bz - 1) >> 4; cz <= (bz + 1) >> 4; cz++)
                if (!chunks.provideChunk(cx, cz).isChunkLoaded) return Double.NaN;
        for (int by = Math.min(world.getHeight() - 1, MathHelper.floor_double(referenceY + 0.9));
                by >= Math.max(0, MathHelper.floor_double(referenceY - 3));
                by--) {
            Block block = world.getBlock(bx, by, bz);
            AxisAlignedBB box = block.getCollisionBoundingBoxFromPool(world, bx, by, bz);
            if (box != null
                    && box.maxY <= referenceY + 1.05
                    && x >= box.minX
                    && x <= box.maxX
                    && z >= box.minZ
                    && z <= box.maxZ) return box.maxY;
        }
        return Double.NaN;
    }

    // Batch the strips, direction markers and rings in a single draw.
    void render(Vec3 from, Vec3 goal, boolean direct, double yaw, double phase, int accent) {
        double targetY = goal.yCoord;
        GL11.glBegin(GL11.GL_TRIANGLES);
        try {
            ring(from, .26, accent);
            double marker = phase < 0 ? phase + SPACING : phase;
            int count = direct ? 2 : points.size();
            for (int i = 1; i < count; i++) {
                Vec3 to = direct ? goal : points.get(i);
                double dx = to.xCoord - from.xCoord,
                        dy = to.yCoord - from.yCoord,
                        dz = to.zCoord - from.zCoord;
                double horizontal = Math.hypot(dx, dz);
                double length = Math.hypot(horizontal, dy);
                if (length > .001) {
                    double nx = horizontal > .001 ? -dz / horizontal : Math.cos(yaw);
                    double nz = horizontal > .001 ? dx / horizontal : Math.sin(yaw);
                    band(from, to, nx, nz, .09, EDGE);
                    band(from, to, nx, nz, .05, accent);
                    while (marker < length) {
                        double t = marker / length;
                        double x = from.xCoord + dx * t,
                                y = from.yCoord + dy * t,
                                z = from.zCoord + dz * t;
                        arrow(
                                x,
                                y,
                                z,
                                dx / length,
                                dy / length,
                                dz / length,
                                nx,
                                nz,
                                .28,
                                .18,
                                EDGE);
                        arrow(
                                x,
                                y,
                                z,
                                dx / length,
                                dy / length,
                                dz / length,
                                nx,
                                nz,
                                .22,
                                .13,
                                accent);
                        marker += SPACING;
                    }
                    marker -= length;
                }
                from = to;
            }
            ring(from, .32, accent);
            if (Math.abs(targetY - from.yCoord) > .8) {
                Vec3 end = Vec3.createVectorHelper(from.xCoord, targetY, from.zCoord);
                double nx = Math.cos(yaw), nz = Math.sin(yaw);
                band(from, end, nx, nz, .08, EDGE);
                band(from, end, nx, nz, .04, accent);
                arrow(
                        end.xCoord,
                        targetY,
                        end.zCoord,
                        0,
                        Math.signum(targetY - from.yCoord),
                        0,
                        nx,
                        nz,
                        .22,
                        .14,
                        accent);
            }
        } finally {
            GL11.glEnd();
        }
    }

    private static void ring(Vec3 center, double radius, int accent) {
        double x = center.xCoord + radius, z = center.zCoord;
        for (int i = 1; i <= 24; i++) {
            double xx = center.xCoord + DX[i] * radius, zz = center.zCoord + DZ[i] * radius;
            band(x, center.yCoord, z, xx, center.yCoord, zz, DX[i], DZ[i], .05, EDGE);
            band(x, center.yCoord, z, xx, center.yCoord, zz, DX[i], DZ[i], .03, accent);
            x = xx;
            z = zz;
        }
    }

    private static void band(Vec3 a, Vec3 b, double nx, double nz, double radius, int color) {
        band(a.xCoord, a.yCoord, a.zCoord, b.xCoord, b.yCoord, b.zCoord, nx, nz, radius, color);
    }

    private static void band(
            double ax,
            double ay,
            double az,
            double bx,
            double by,
            double bz,
            double nx,
            double nz,
            double radius,
            int color) {
        color(color);
        double x = nx * radius, z = nz * radius;
        GL11.glVertex3d(ax + x, ay, az + z);
        GL11.glVertex3d(bx + x, by, bz + z);
        GL11.glVertex3d(bx - x, by, bz - z);
        GL11.glVertex3d(bx - x, by, bz - z);
        GL11.glVertex3d(ax - x, ay, az - z);
        GL11.glVertex3d(ax + x, ay, az + z);
    }

    private static void arrow(
            double x,
            double y,
            double z,
            double ux,
            double uy,
            double uz,
            double nx,
            double nz,
            double length,
            double width,
            int color) {
        color(color);
        GL11.glVertex3d(x + ux * length, y + uy * length, z + uz * length);
        GL11.glVertex3d(
                x - ux * length / 2 + nx * width,
                y - uy * length / 2,
                z - uz * length / 2 + nz * width);
        GL11.glVertex3d(
                x - ux * length / 2 - nx * width,
                y - uy * length / 2,
                z - uz * length / 2 - nz * width);
    }

    private static void color(int c) {
        GL11.glColor4ub((byte) (c >> 16), (byte) (c >> 8), (byte) c, (byte) 255);
    }
}
