package io.github.gtnhqol.server;

import io.github.gtnhqol.bridge.Roster;
import io.github.gtnhqol.bridge.SpawnerIndex;
import io.github.gtnhqol.bridge.Wire;

import net.minecraft.nbt.*;
import net.minecraft.tileentity.TileEntityMobSpawner;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;

import java.util.*;

public final class StructureFixture {
    public static final class Member {
        public Object team;
        private final UUID uuid = UUID.randomUUID();
        private final String nick;

        Member(String name, Object group) {
            nick = name;
            team = group;
        }

        public UUID getId() {
            return uuid;
        }

        public String getName() {
            return nick;
        }
    }

    static void offlineTeam() throws ReflectiveOperationException {
        Object group = new Object();
        Member viewer = new Member("Me", group),
                other = new Member("Other", new Object()),
                live = new Member("OldName", group),
                absent = new Member("NoMod", group),
                invalid = new Member("Fake", group);
        Map<String, Boolean> people =
                Claims.list(
                        Arrays.asList(viewer, other, live, absent, invalid),
                        viewer.uuid,
                        group,
                        Member.class.getField("team"),
                        Member.class.getMethod("getId"),
                        Member.class.getMethod("getName"),
                        id -> id.equals(invalid.uuid) ? null : group,
                        id -> id.equals(live.uuid) ? "Online" : null);
        if (people.size() != 2
                || !Boolean.FALSE.equals(people.get("NoMod"))
                || !Boolean.TRUE.equals(people.get("Online"))) throw new AssertionError();
        ServerBridge.Session s = new ServerBridge.Session();
        s.last = 8;
        s.history = new byte[0];
        int[] req = Wire.request(Wire.request(9, -8).payload());
        s.request(req[0], req[1]);
        if (!s.confirmed || s.roster != -8 || s.previous != 8 || s.serial != 9)
            throw new AssertionError();
        io.netty.buffer.ByteBuf response = Roster.reply(s.roster, Roster.OK, people).payload();
        if (Roster.read(response.duplicate(), -7) != null
                || !Roster.read(response, -8).people.equals(people)) throw new AssertionError();
        s = new ServerBridge.Session();
        s.last = 8;
        s.history = new byte[0];
        s.request(9, -7);
        if (s.confirmed || s.roster != 0) throw new AssertionError();
        System.out.println("QOL_OFFLINE_MEMBER_WITHOUT_MOD_AND_REPORT_RETRY_PASSED");
    }

    public static void check(World world) {
        try {
            offlineTeam();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        ServerBridge.Session s = new ServerBridge.Session();
        s.last = 8;
        s.receive(io.github.gtnhqol.bridge.Roster.ask(7, 8).payload());
        if (!s.confirmed || s.roster != 7) throw new AssertionError();
        s.receive(
                io.github.gtnhqol.bridge.Roster.control(io.github.gtnhqol.bridge.Roster.CONFIRM, 6)
                        .payload());
        if (!s.confirmed) throw new AssertionError();
        s.receive(
                io.github.gtnhqol.bridge.Roster.control(io.github.gtnhqol.bridge.Roster.CONFIRM, 0)
                        .payload());
        if (s.confirmed || s.roster != 0) throw new AssertionError();
        s.receive(io.github.gtnhqol.bridge.Roster.ask(12, 2).payload());
        if (s.confirmed || s.roster != 12) throw new AssertionError();
        System.out.println("QOL_ROSTER_CONFIRM_RETRY_AND_LEAVE_PASSED");
        NBTTagCompound list = new NBTTagCompound(),
                feature = new NBTTagCompound(),
                piece = new NBTTagCompound();
        feature.setIntArray("BB", new int[] {-150, 0, -150, 150, 255, 150});
        piece.setIntArray("BB", new int[] {-17, 20, 3, 7, 30, 17});
        NBTTagList parts = new NBTTagList();
        parts.appendTag(piece);
        feature.setTag("Children", parts);
        list.setTag("[-1,0]", feature);
        ChestOrigin data = new ChestOrigin("test");
        data.index(list);
        SpawnerIndex empty = new SpawnerIndex((x, z) -> null);
        if (!data.excluded(-17, 25, 17, empty)
                || !data.excluded(7, 20, 3, empty)
                || data.excluded(7, 31, 3, empty)
                || data.excluded(8, 28, 3, empty)) throw new AssertionError();
        NBTTagCompound root = new NBTTagCompound(), markers = new NBTTagCompound();
        markers.setBoolean("-17,25,17", true);
        markers.setBoolean("90,20,8", false);
        markers.setBoolean("1,64,10", true);
        root.setTag("Origins", markers);
        data.readFromNBT(root);
        NBTTagCompound save = new NBTTagCompound();
        data.writeToNBT(save);
        data.readFromNBT(save);
        if (data.excluded(-17, 25, 17, empty) || !data.excluded(90, 20, 8, empty))
            throw new AssertionError();
        System.out.println("QOL_STRUCTURE_BOUNDS_PLAYER_AND_LOOT_OVERRIDE_PASSED");
        Chunk neighbor = new Chunk(world, -1, 0);
        TileEntityMobSpawner mob = new TileEntityMobSpawner();
        mob.xCoord = -1;
        mob.yCoord = 64;
        mob.zCoord = 10;
        neighbor.chunkTileEntityMap.put(new ChunkPosition(15, 64, 10), mob);
        SpawnerIndex nearby = new SpawnerIndex((x, z) -> x == -1 && z == 0 ? neighbor : null);
        if (!data.excluded(5, 64, 10, nearby)
                || data.excluded(6, 64, 10, nearby)
                || data.excluded(0, 70, 10, nearby)
                || data.excluded(1, 64, 10, nearby)) throw new AssertionError();
        mob.invalidate();
        nearby.clear();
        if (data.excluded(5, 64, 10, nearby)) throw new AssertionError();
        System.out.println("QOL_SPAWNER_RADIUS_CHUNK_BORDER_AND_PLAYER_OVERRIDE_PASSED");
    }
}
