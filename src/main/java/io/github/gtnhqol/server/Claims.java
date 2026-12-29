package io.github.gtnhqol.server;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.ChunkPosition;

import java.lang.reflect.*;
import java.util.*;

/** ServerUtilities 2.5.12. Missing mod, disabled claims or incompatible API never grant access. */
final class Claims {
    private final Class<?> players = Class.forName("serverutils.lib.data.ForgePlayer"),
            teams = Class.forName("serverutils.lib.data.ForgeTeam"),
            universe = Class.forName("serverutils.lib.data.Universe"),
            claims = Class.forName("serverutils.data.ClaimedChunks"),
            claim = Class.forName("serverutils.data.ClaimedChunk"),
            pos = Class.forName("serverutils.lib.math.ChunkDimPos");
    private final Method active = claims.getMethod("isActive"),
            get = universe.getMethod("get"),
            player = universe.getMethod("getPlayer", UUID.class),
            valid = teams.getMethod("isValid"),
            member = teams.getMethod("isMember", players),
            fake = players.getMethod("isFake"),
            chunks = claims.getMethod("getTeamChunks", teams, OptionalInt.class),
            position = claim.getMethod("getPos"),
            owner = claims.getMethod("getChunkTeam", pos),
            claimData = claim.getMethod("getData"),
            required =
                    Class.forName("serverutils.data.ServerUtilitiesTeamData")
                            .getMethod("getInteractWithBlocksStatus"),
            hasStatus =
                    teams.getMethod(
                            "hasStatus", players, Class.forName("serverutils.lib.EnumTeamStatus")),
            denied =
                    claims.getMethod(
                            "blockBlockInteractions",
                            EntityPlayer.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class);
    private final Field manager = claims.getField("instance"),
            team = players.getField("team"),
            x = pos.getField("posX"),
            z = pos.getField("posZ"),
            dim = pos.getField("dim");

    Claims() throws ReflectiveOperationException {}

    boolean enabled() throws ReflectiveOperationException {
        return (Boolean) active.invoke(null)
                && manager.get(null) != null
                && get.invoke(null) != null;
    }

    Object team(EntityPlayerMP p) throws ReflectiveOperationException {
        if (!enabled()) return null;
        return memberTeam(p.getUniqueID());
    }

    boolean together(UUID from, UUID to) throws ReflectiveOperationException {
        if (from == null || to == null || get.invoke(null) == null) return false;
        Object t = memberTeam(from);
        return t != null && t == memberTeam(to);
    }

    private Object memberTeam(UUID uuid) throws ReflectiveOperationException {
        Object user = player.invoke(get.invoke(null), uuid);
        if (user == null || (Boolean) fake.invoke(user)) return null;
        Object group = team.get(user);
        return group != null
                        && (Boolean) valid.invoke(group)
                        && (Boolean) member.invoke(group, user)
                ? group
                : null;
    }

    Map<ChunkPosition, Object> area(Object group, UUID who) throws ReflectiveOperationException {
        Map<ChunkPosition, Object> result = new LinkedHashMap<>();
        Object data = manager.get(null), user = player.invoke(get.invoke(null), who);
        if (user == null || memberTeam(who) != group) return result;
        for (Object entry : (Set<?>) chunks.invoke(data, group, OptionalInt.empty())) {
            Object point = position.invoke(entry);
            if (owner.invoke(data, point) != group) continue;
            Object status = required.invoke(claimData.invoke(entry));
            if ((Boolean) hasStatus.invoke(group, user, status))
                result.put(
                        new ChunkPosition(x.getInt(point), dim.getInt(point), z.getInt(point)),
                        point);
        }
        return result;
    }

    Map<String, Boolean> roster(EntityPlayerMP viewer) throws ReflectiveOperationException {
        Object group = team(viewer);
        if (group == null) return Collections.emptyMap();
        // Universe includes saved ForgePlayers even without a connection, a client mod
        // or a vanilla playerdata file. Only a verified team member may be listed.
        Collection<?> all =
                (Collection<?>) universe.getMethod("getPlayers").invoke(get.invoke(null));
        return list(
                all,
                viewer.getUniqueID(),
                group,
                team,
                players.getMethod("getId"),
                players.getMethod("getName"),
                this::memberTeam,
                uuid -> {
                    EntityPlayerMP live =
                            io.github.gtnhqol.editor.player.PlayerProfiles.online(uuid);
                    return live == null ? null : live.getCommandSenderName();
                });
    }

    interface Membership {
        Object of(UUID id) throws ReflectiveOperationException;
    }

    static Map<String, Boolean> list(
            Iterable<?> all,
            UUID viewer,
            Object group,
            Field team,
            Method id,
            Method name,
            Membership verified,
            java.util.function.Function<UUID, String> online)
            throws ReflectiveOperationException {
        Map<String, Boolean> result = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Object p : all) {
            if (p == null || group == null || team.get(p) != group) continue;
            UUID uuid = (UUID) id.invoke(p);
            if (uuid == null || uuid.equals(viewer) || verified.of(uuid) != group) continue;
            String live = online.apply(uuid);
            String nick = live == null ? (String) name.invoke(p) : live;
            if (io.github.gtnhqol.bridge.Roster.valid(nick)) result.put(nick, live != null);
            if (result.size() >= io.github.gtnhqol.bridge.Roster.LIMIT) break;
        }
        return result;
    }

    boolean owns(Object group, Object point) throws ReflectiveOperationException {
        return group != null && point != null && owner.invoke(manager.get(null), point) == group;
    }

    boolean permits(EntityPlayerMP p, int x, int y, int z) throws ReflectiveOperationException {
        return !(Boolean) denied.invoke(null, p, x, y, z, 0);
    }
}
