package io.github.gtnhqol.editor.player;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.util.FakePlayer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Local profiles only: commands never contact Mojang or invent a new player save. */
public final class PlayerProfiles {

    private static File cachedWorld;
    private static long refreshAt;
    private static final Map<UUID, GameProfile> cachedProfiles = new LinkedHashMap<>();

    private PlayerProfiles() {}

    public static EntityPlayerMP online(UUID id) {
        for (Object entry :
                MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) entry;
            if (!(player instanceof FakePlayer) && player.getUniqueID().equals(id)) return player;
        }
        return null;
    }

    public static List<String> onlineNames() {
        List<String> names = new ArrayList<>();
        for (Object entry :
                MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) entry;
            if (!(player instanceof FakePlayer)) names.add(player.getCommandSenderName());
        }
        return names;
    }

    public static File worldDirectory() {
        return MinecraftServer.getServer()
                .worldServerForDimension(0)
                .getSaveHandler()
                .getWorldDirectory();
    }

    public static File dataFile(UUID id) {
        return new File(new File(worldDirectory(), "playerdata"), id + ".dat");
    }

    public static NBTTagCompound read(UUID id) throws IOException {
        try (FileInputStream input = new FileInputStream(dataFile(id))) {
            return CompressedStreamTools.readCompressed(input);
        }
    }

    public static List<GameProfile> existing() {
        File world = worldDirectory();
        if (!world.equals(cachedWorld) || System.currentTimeMillis() >= refreshAt) {
            cachedProfiles.clear();
            for (GameProfile profile : loadExisting()) cachedProfiles.put(profile.getId(), profile);
            cachedWorld = world;
            refreshAt = System.currentTimeMillis() + 3000;
        }
        for (Object entry :
                MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) entry;
            if (!(player instanceof FakePlayer))
                cachedProfiles.put(player.getUniqueID(), player.getGameProfile());
        }
        List<GameProfile> result = new ArrayList<>(cachedProfiles.values());
        return result;
    }

    private static List<GameProfile> loadExisting() {
        Map<UUID, GameProfile> profiles = new LinkedHashMap<>();
        // ServerUtilities remembers older players even after vanilla's usercache has expired.
        try {
            Object universe =
                    Class.forName("serverutils.lib.data.Universe").getMethod("get").invoke(null);
            Object players = universe.getClass().getMethod("getPlayers").invoke(universe);
            if (players instanceof Iterable<?>)
                for (Object player : (Iterable<?>) players) {
                    UUID id = (UUID) player.getClass().getMethod("getId").invoke(player);
                    String name = (String) player.getClass().getMethod("getName").invoke(player);
                    if (dataFile(id).isFile()) profiles.put(id, new GameProfile(id, name));
                }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Optional integration. Vanilla usercache and connected players still work.
        }
        File cache = MinecraftServer.getServer().getFile("usercache.json");
        if (cache.isFile())
            try (FileReader input = new FileReader(cache)) {
                for (JsonElement entry : new JsonParser().parse(input).getAsJsonArray()) {
                    UUID id = UUID.fromString(entry.getAsJsonObject().get("uuid").getAsString());
                    String name = entry.getAsJsonObject().get("name").getAsString();
                    if (dataFile(id).isFile()) profiles.putIfAbsent(id, new GameProfile(id, name));
                }
            } catch (IOException | RuntimeException ignored) {
                // A malformed cache must not prevent access to connected players.
            }
        for (Object entry :
                MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) entry;
            if (!(player instanceof FakePlayer))
                profiles.put(player.getUniqueID(), player.getGameProfile());
        }
        return new ArrayList<>(profiles.values());
    }

    public static GameProfile find(String name) {
        for (GameProfile profile : existing())
            if (profile.getName().equalsIgnoreCase(name)) return profile;
        return null;
    }
}
