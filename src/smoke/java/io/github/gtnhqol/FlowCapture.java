package io.github.gtnhqol;

import net.minecraft.client.Minecraft;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.locks.LockSupport;

import javax.imageio.ImageIO;

/** Record one cycle of the actual 2x board and verify motion inside a horizontal link. */
final class FlowCapture {
    static void check(RecipeBoard b, Minecraft mc) throws IOException {
        int x = (b.left + 8) * 2, y = b.screenY(0) * 2 - 20;
        int w = mc.displayWidth - x - 16,
                h =
                        2
                                        * (b.screenY(
                                                        b.graph.nodes.stream()
                                                                .mapToInt(n -> n.y + n.height)
                                                                .max()
                                                                .getAsInt())
                                                + 10)
                                - y;
        int frames = 32;
        ByteBuffer pixels = BufferUtils.createByteBuffer(w * h * 4);
        BufferedImage[] samples = new BufferedImage[frames];
        long start = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            long due = start + i * 4000000000L / (3 * frames);
            while (System.nanoTime() < due) LockSupport.parkNanos(due - System.nanoTime());
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.setupOverlayRendering();
            b.drawScreen(0, 0, 1);
            samples[i] = read(mc, x, y, w, h, pixels);
        }
        ArrowFlow line =
                b.graph.wires.stream().map(l -> l.path).filter(p -> p.y0 == p.y1).findFirst().get();
        int changes = 0, cy = 2 * b.screenY(line.y1) - y;
        for (int i = 2 * b.screenX(line.x0) - x + 10; i < 2 * b.screenX(line.x1) - x - 10; i++)
            for (int j = cy - 10; j <= cy + 10; j++)
                if (samples[0].getRGB(i, j) != samples[frames / 2].getRGB(i, j)) changes++;
        PlanTest.assertTrue(changes > 6);
        File dir = new File(mc.mcDataDir, "screenshots");
        for (int i = 0; i < frames; i++)
            ImageIO.write(samples[i], "png", new File(dir, "qol-arrow-" + i + ".png"));
        System.out.println("QOL_ANIMATED_ARROWS_2X_PASSED");
    }

    private static BufferedImage read(Minecraft mc, int x, int y, int w, int h, ByteBuffer pixels) {
        pixels.clear();
        GL11.glReadPixels(
                x, mc.displayHeight - y - h, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] rgb = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int j = 0; j < h; j++)
            for (int k = 0; k < w; k++) {
                int off = 4 * (j * w + k);
                rgb[(h - 1 - j) * w + k] =
                        ((pixels.get(off) & 255) << 16)
                                | ((pixels.get(off + 1) & 255) << 8)
                                | (pixels.get(off + 2) & 255);
            }
        return image;
    }

    static void save(Minecraft mc, String file, int w, int h) {
        try {
            ImageIO.write(
                    read(mc, 0, 0, w, h, BufferUtils.createByteBuffer(w * h * 4)),
                    "png",
                    new File(new File(mc.mcDataDir, "screenshots"), "qol-" + file + ".png"));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
