package io.github.gtnhqol.editor.player;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Never truncate the only good player file. A failed commit leaves the original intact. */
final class AtomicPlayerData {

    private static final ThreadLocal<Capture> CAPTURE = new ThreadLocal<>();

    private AtomicPlayerData() {}

    static NBTTagCompound read(File file) throws IOException {
        Capture capture = CAPTURE.get();
        if (capture != null && capture.files.containsKey(file))
            return (NBTTagCompound) capture.files.get(file).copy();
        try (FileInputStream input = new FileInputStream(file)) {
            return CompressedStreamTools.readCompressed(input);
        }
    }

    static void write(File file, NBTTagCompound data) throws IOException {
        Capture capture = CAPTURE.get();
        if (capture != null) {
            capture.files.put(file, (NBTTagCompound) data.copy());
            return;
        }
        writeDirect(file, data);
    }

    static void writeDirect(File file, NBTTagCompound data) throws IOException {
        File temporary = new File(file.getParentFile(), file.getName() + ".gqol.tmp");
        try {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            CompressedStreamTools.writeCompressed(data, compressed);
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(compressed.toByteArray());
                output.getFD().sync();
            }
            // Refuse to replace the good copy if the new compressed stream cannot be read back.
            if (!data.equals(read(temporary)))
                throw new IOException("Player data verification failed");
            if (file.isFile())
                Files.copy(
                        file.toPath(),
                        new File(file.getParentFile(), file.getName() + ".gqol.bak").toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    static Capture beginCapture() {
        if (CAPTURE.get() != null) throw new IllegalStateException("Nested inventory transaction");
        Capture capture = new Capture();
        CAPTURE.set(capture);
        return capture;
    }

    static boolean isCapturing() {
        return CAPTURE.get() != null;
    }

    static void endCapture() {
        CAPTURE.remove();
    }

    static void afterCommit(Runnable callback) {
        Capture capture = CAPTURE.get();
        if (capture == null) callback.run();
        else capture.callbacks.add(callback);
    }

    static final class Capture {

        final java.util.Map<File, NBTTagCompound> files = new java.util.LinkedHashMap<>();
        final java.util.List<Runnable> callbacks = new java.util.ArrayList<>();
    }
}
