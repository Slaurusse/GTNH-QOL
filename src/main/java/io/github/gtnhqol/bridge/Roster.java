package io.github.gtnhqol.bridge;

import cpw.mods.fml.common.network.internal.FMLProxyPacket;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Only the server chooses names. No inventories or profile data in this response. */
public final class Roster {
    public static final int CONFIRM = 0x47514302, ASK = 0x47514102, REPLY = 0x47515202;
    public static final int OK = 0, DISABLED = 1, DENIED = 2, LIMIT = 512;
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_]{1,16}");
    public final int request, state;
    public final Map<String, Boolean> people;

    private Roster(int id, int status, Map<String, Boolean> rows) {
        request = id;
        state = status;
        people = Collections.unmodifiableMap(rows);
    }

    public static boolean valid(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    public static FMLProxyPacket control(int type, int id) {
        return new FMLProxyPacket(Unpooled.buffer(8).writeInt(type).writeInt(id), Wire.CHANNEL);
    }

    public static FMLProxyPacket ask(int id, int report) {
        return new FMLProxyPacket(
                Unpooled.buffer(12).writeInt(ASK).writeInt(id).writeInt(report), Wire.CHANNEL);
    }

    public static FMLProxyPacket reply(int id, int status, Map<String, Boolean> rows) {
        if (rows.size() > LIMIT || status != OK && !rows.isEmpty())
            throw new IllegalArgumentException();
        // Forge 1.7.10 toS3FPacket sends payload.array(), including unused capacity.
        int bytes = 11;
        for (String nick : rows.keySet()) {
            if (!valid(nick)) throw new IllegalArgumentException();
            bytes += 2 + nick.length();
        }
        ByteBuf b =
                Unpooled.buffer(bytes, bytes)
                        .writeInt(REPLY)
                        .writeInt(id)
                        .writeByte(status)
                        .writeShort(rows.size());
        for (Map.Entry<String, Boolean> row : rows.entrySet()) {
            String name = row.getKey();
            b.writeBoolean(row.getValue())
                    .writeByte(name.length())
                    .writeBytes(name.getBytes(StandardCharsets.US_ASCII));
        }
        return new FMLProxyPacket(b, Wire.CHANNEL);
    }

    public static Roster read(ByteBuf b, int expected) {
        int frameSize = b.readableBytes();
        if (expected == 0
                || b.readableBytes() < 11
                || b.readInt() != REPLY
                || b.readInt() != expected) return null;
        int status = b.readUnsignedByte(), n = b.readUnsignedShort();
        if (status > DENIED || n > LIMIT || status != OK && n != 0) return null;
        Map<String, Boolean> rows = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < n; i++) {
            if (b.readableBytes() < 2) return null;
            int online = b.readUnsignedByte(), len = b.readUnsignedByte();
            if (online > 1 || len < 1 || len > 16 || b.readableBytes() < len) return null;
            byte[] data = new byte[len];
            b.readBytes(data);
            String name = new String(data, StandardCharsets.US_ASCII);
            if (!valid(name) || rows.put(name, online == 1) != null) return null;
        }
        // Old bridges used a growable heap buffer. Accept only the exact zero
        // padding of that allocator, and reject trailing data in all other cases.
        if (b.isReadable()) {
            int allocated = 256;
            while (allocated < frameSize - b.readableBytes()) allocated <<= 1;
            if (frameSize != allocated) return null;
            while (b.isReadable()) if (b.readByte() != 0) return null;
        }
        return new Roster(expected, status, rows);
    }
}
