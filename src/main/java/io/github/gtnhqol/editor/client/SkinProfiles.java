package io.github.gtnhqol.editor.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.minecraft.MinecraftProfileTexture.Type;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.common.config.Configuration;

import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Public skin lookup stays off the render thread. Cached URLs retain their matching arm metadata.
 */
public final class SkinProfiles {

    private static final Map<String, State> SKINS = new ConcurrentHashMap<>();
    private static final ExecutorService WORKER =
            Executors.newFixedThreadPool(
                    2,
                    task -> {
                        Thread thread = new Thread(task, "GQOL skin lookup");
                        thread.setDaemon(true);
                        return thread;
                    });
    private static Configuration cache;

    private SkinProfiles() {}

    private static Configuration cache() {
        if (cache == null) {
            cache =
                    new Configuration(
                            new File(
                                    Minecraft.getMinecraft().mcDataDir,
                                    "config/gtnhqol-skins.cfg"));
            cache.load();
        }
        return cache;
    }

    public static ResourceLocation location(String name) {
        State state = state(name);
        LoadedSkin loaded = state == null ? null : state.loaded;
        return loaded == null ? null : loaded.location;
    }

    /** Null means that the native profile/default model should be used until the skin is ready. */
    public static Boolean model(String name) {
        State state = state(name);
        LoadedSkin loaded = state == null ? null : state.loaded;
        return loaded == null ? null : loaded.texture.slim;
    }

    public static boolean isDefaultSkin(ResourceLocation skin) {
        return SkinTexture.isDefault(skin.getResourceDomain(), skin.getResourcePath());
    }

    private static State state(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}")) return null;
        String key = name.toLowerCase(Locale.ROOT);
        State state = SKINS.get(key);
        if (state == null) {
            state = new State();
            SKINS.put(key, state);
            String saved = cache().get("skins", key, "").getString();
            try {
                loadTexture(
                        state,
                        new SkinTexture(saved, cache().get("models", key, "default").getString()));
            } catch (IllegalArgumentException ignored) {
                // An empty/older cache is repaired by the background profile lookup.
            }
            fetch(key, state);
        }
        if (state.pending != null && Minecraft.getMinecraft().theWorld != null)
            loadTexture(state, state.pending);
        return state;
    }

    public static String status(String name) {
        if (name == null || name.isEmpty()) return "default";
        State state = state(name);
        if (state == null) return "error";
        if (state.loaded != null) return "ready";
        return state.failed || System.currentTimeMillis() - state.startedAt > 30000
                ? "error"
                : "loading";
    }

    public static void retry(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}")) return;
        String key = name.toLowerCase(Locale.ROOT);
        State previous = SKINS.get(key);
        if (previous != null) {
            State replacement = new State();
            replacement.loaded = previous.loaded;
            SKINS.put(key, replacement);
            fetch(key, replacement);
        }
    }

    private static void fetch(String name, State state) {
        WORKER.submit(
                () -> {
                    Minecraft mc = Minecraft.getMinecraft();
                    HttpURLConnection connection = null;
                    try {
                        connection =
                                (HttpURLConnection)
                                        new URL(
                                                        "https://api.mojang.com/users/profiles/minecraft/"
                                                                + name)
                                                .openConnection(mc.getProxy());
                        connection.setConnectTimeout(7000);
                        connection.setReadTimeout(7000);
                        if (connection.getResponseCode() != 200)
                            throw new IllegalStateException("Profile not found");
                        JsonObject json;
                        try (InputStreamReader reader =
                                new InputStreamReader(
                                        connection.getInputStream(), StandardCharsets.UTF_8)) {
                            json = new JsonParser().parse(reader).getAsJsonObject();
                        }
                        String id = json.get("id").getAsString();
                        if (!id.matches("[a-fA-F0-9]{32}"))
                            throw new IllegalStateException("Invalid profile ID");
                        UUID account =
                                UUID.fromString(
                                        id.substring(0, 8)
                                                + "-"
                                                + id.substring(8, 12)
                                                + "-"
                                                + id.substring(12, 16)
                                                + "-"
                                                + id.substring(16, 20)
                                                + "-"
                                                + id.substring(20));
                        GameProfile profile =
                                mc.func_152347_ac()
                                        .fillProfileProperties(
                                                new GameProfile(account, name), true);
                        MinecraftProfileTexture skin =
                                mc.func_152347_ac().getTextures(profile, true).get(Type.SKIN);
                        if (skin == null) throw new IllegalStateException("Profile has no skin");
                        SkinTexture texture =
                                new SkinTexture(skin.getUrl(), skin.getMetadata("model"));
                        mc.func_152344_a(
                                () -> {
                                    if (SKINS.get(name) != state) return;
                                    cache().get("skins", name, "").set(texture.url);
                                    cache().get("models", name, "default").set(texture.model());
                                    cache.save();
                                    loadTexture(state, texture);
                                });
                    } catch (Exception ignored) {
                        state.failed = true;
                    } finally {
                        if (connection != null) connection.disconnect();
                    }
                });
    }

    private static void loadTexture(State state, SkinTexture texture) {
        Minecraft mc = Minecraft.getMinecraft();
        state.pending = texture;
        if (mc.theWorld == null) return;
        state.pending = null;
        int generation = ++state.generation;
        // SSB selects BOTH its 64x64 decoder and its texture namespace by callback instanceof
        // EntityPlayer.
        // A lambda invokes vanilla's 64x32 cropper, even when a modern player model is installed.
        // This detached receiver is never spawned and cannot overwrite the real actor's
        // profile/skin callbacks.
        mc.func_152342_ad()
                .func_152789_a(
                        new MinecraftProfileTexture(texture.url, texture.metadata()),
                        Type.SKIN,
                        new TextureReceiver(mc.theWorld, state, texture, generation));
    }

    private static final class TextureReceiver extends EntityOtherPlayerMP {

        private final State state;
        private final SkinTexture texture;
        private final int generation;

        TextureReceiver(World world, State state, SkinTexture texture, int generation) {
            super(world, new GameProfile(new UUID(0, 0), ""));
            this.state = state;
            this.texture = texture;
            this.generation = generation;
            // The texture manager may retain its callback; do not retain a disconnected client
            // world with it.
            worldObj = null;
        }

        @Override
        public String getCommandSenderName() {
            // AbstractClientPlayer's constructor must not start another profile request for this
            // receiver.
            return "";
        }

        @Override
        public void func_152121_a(Type type, ResourceLocation location) {
            if (type != Type.SKIN) return;
            // Downloads finish on a worker. Serialize the generation check and publication with
            // profile changes.
            Minecraft.getMinecraft()
                    .func_152344_a(
                            () -> {
                                if (state.generation == generation)
                                    state.loaded = new LoadedSkin(texture, location);
                            });
        }
    }

    private static final class LoadedSkin {

        final SkinTexture texture;
        final ResourceLocation location;

        LoadedSkin(SkinTexture texture, ResourceLocation location) {
            this.texture = texture;
            this.location = location;
        }
    }

    private static final class State {

        final long startedAt = System.currentTimeMillis();
        volatile LoadedSkin loaded;
        volatile int generation;
        SkinTexture pending;
        volatile boolean failed;
    }
}
