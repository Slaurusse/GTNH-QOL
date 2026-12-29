package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Only the recipe graph is durable. Stock, reservations, open windows and searches are transient.
 */
final class ActivePlan {
    private final Path file;
    private Plan saved;
    private int revision, batch;
    private boolean warned;

    ActivePlan(Path folder, String player, String world) {
        UUID id = UUID.nameUUIDFromBytes((player + "\n" + world).getBytes(StandardCharsets.UTF_8));
        file = folder.resolve(id + ".json.gz");
    }

    static ActivePlan current() {
        if (mc.theWorld == null || mc.thePlayer == null) return null;
        String scope;
        if (mc.isSingleplayer()) {
            if (mc.getIntegratedServer() == null) return null;
            scope = "save/" + mc.getIntegratedServer().getFolderName();
        } else if (mc.func_147104_D() != null) {
            scope = "server/" + mc.func_147104_D().serverIP.trim().toLowerCase(Locale.ROOT);
        } else {
            if (mc.getNetHandler() == null
                    || mc.getNetHandler().getNetworkManager().getSocketAddress() == null)
                return null;
            scope = "remote/" + mc.getNetHandler().getNetworkManager().getSocketAddress();
        }
        return new ActivePlan(
                Favorites.folder.resolveSibling("gtnhqol-active"),
                mc.thePlayer.getUniqueID().toString(),
                scope);
    }

    Plan load() {
        try {
            if (Files.isRegularFile(file)) return Favorites.decode(Favorites.read(file), true);
        } catch (IOException | RuntimeException | LinkageError e) {
            Client.LOG.warn("Cannot restore active QOL plan", e);
            Client.message(Lang.t("active_plan.could_not_restore_the_plan_the"));
        }
        return null;
    }

    void save(Plan plan) {
        if (plan == null || (saved == plan && revision == plan.revision && batch == plan.batch))
            return;
        try {
            JsonObject data = Favorites.encode(plan, plan.source);
            data.addProperty("frozen", plan.frozen);
            Favorites.writeFile(file, data);
            saved = plan;
            revision = plan.revision;
            batch = plan.batch;
            warned = false;
        } catch (IOException | RuntimeException | LinkageError e) {
            if (!warned) {
                Client.LOG.warn("Cannot save active QOL plan", e);
                Client.message(Lang.t("active_plan.could_not_save_the_active_plan"));
                warned = true;
            }
        }
    }

    void forget() {
        saved = null;
        try {
            Files.deleteIfExists(file);
        } catch (IOException | SecurityException e) {
            Client.LOG.warn("Cannot remove active QOL plan", e);
            Client.message(Lang.t("active_plan.could_not_remove_the_saved_plan"));
        }
    }
}
