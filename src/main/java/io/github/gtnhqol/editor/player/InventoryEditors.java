package io.github.gtnhqol.editor.player;

import com.cleanroommc.modularui.factory.GuiManager;
import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import io.github.gtnhqol.editor.TeamEditor;

import net.minecraft.command.CommandException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Exclusive target leases. Every edit runs on the server thread and commits before another login
 * can load it.
 */
public final class InventoryEditors {

    public static final InventoryEditors INSTANCE = new InventoryEditors();
    private final Map<UUID, Session> targets = new HashMap<>();
    private final Map<UUID, Session> viewers = new HashMap<>();
    private final Map<UUID, Integer> openedTicks = new HashMap<>();
    private final Map<UUID, Layout> layouts = new HashMap<>();
    private final List<Reopen> reopen = new ArrayList<>();
    private final java.util.Set<UUID> quarantined = new java.util.HashSet<>();
    private final java.util.Queue<Navigation> navigation =
            new java.util.concurrent.ConcurrentLinkedQueue<>();

    private InventoryEditors() {}

    void queueTab(Session session, String tab) {
        navigation.offer(new Navigation(session, tab));
    }

    public void open(EntityPlayerMP viewer, GameProfile target, String requestedTab) {
        if (!TeamEditor.allowed(viewer, target.getId()))
            throw new CommandException("ui.gtnhqol.editor.denied");
        if (isSelf(viewer, target)) throw new CommandException("ui.gtnhqol.editor.self");
        int tick = net.minecraft.server.MinecraftServer.getServer().getTickCounter();
        if (openedTicks.getOrDefault(viewer.getUniqueID(), -1) == tick) {
            reopen.removeIf(pending -> pending.viewer == viewer);
            reopen.add(new Reopen(viewer, target, requestedTab));
            return;
        }
        if (quarantined.contains(viewer.getUniqueID()) || quarantined.contains(target.getId()))
            throw new CommandException("ui.gtnhqol.editor.pending");
        Session occupied = targets.get(target.getId());
        if (occupied != null && occupied.viewer != viewer)
            throw new CommandException("ui.gtnhqol.editor.busy", target.getName());
        Session old = viewers.get(viewer.getUniqueID());
        if (old != null) viewer.closeContainer();
        // Flush a cached backpack/container before taking a view of its inventory.
        EntityPlayerMP online = PlayerProfiles.online(target.getId());
        if (online != null && online != viewer && online.openContainer != online.inventoryContainer)
            online.closeScreen();
        String key = viewer.getUniqueID() + ":" + target.getId();
        String tab = requestedTab == null ? EditorPreferences.get().tab(key) : requestedTab;
        if (!PlayerInventories.tabs().contains(tab)) tab = "main";
        try {
            Layout layout = layouts.get(viewer.getUniqueID());
            if (requestedTab == null || layout == null || !layout.target.equals(target.getId())) {
                int slots = 36;
                for (String candidate : PlayerInventories.tabs())
                    slots =
                            Math.max(
                                    slots,
                                    PlayerInventories.load(target, viewer, candidate)
                                            .inventory
                                            .getSizeInventory());
                layout = new Layout(target.getId(), slots);
                layouts.put(viewer.getUniqueID(), layout);
            }
            Session session =
                    new Session(
                            viewer,
                            target,
                            online,
                            tab,
                            PlayerInventories.load(target, viewer, tab));
            session.layoutSlots = layout.slots;
            targets.put(target.getId(), session);
            viewers.put(viewer.getUniqueID(), session);
            EditorPreferences.get().tab(key, tab);
            GuiManager.open(PlayerInventoryUI.FACTORY, new PlayerInventoryUI.Data(session), viewer);
            if (!(viewer.openContainer instanceof PlayerInventoryContainer)
                    || ((PlayerInventoryUI.Data)
                                            ((PlayerInventoryContainer) viewer.openContainer)
                                                    .getGuiData())
                                    .session
                            != session) {
                close(session);
                reopen.add(new Reopen(viewer, target, tab));
            }
            openedTicks.put(viewer.getUniqueID(), tick);
        } catch (IOException | RuntimeException e) {
            Session failed = viewers.get(viewer.getUniqueID());
            if (failed != null) close(failed);
            TeamEditor.LOG.error("Cannot open inventory section {} for {}", tab, target.getId(), e);
            throw new CommandException("ui.gtnhqol.editor.failed", target.getName());
        }
    }

    static boolean isSelf(EntityPlayerMP viewer, GameProfile target) {
        return viewer.getUniqueID().equals(target.getId())
                || viewer.getCommandSenderName().equalsIgnoreCase(target.getName());
    }

    boolean valid(Session session) {
        return session != null
                && targets.get(session.profile.getId()) == session
                && viewers.get(session.viewer.getUniqueID()) == session
                && PlayerProfiles.online(session.profile.getId()) == session.online
                && TeamEditor.allowed(session.viewer, session.profile.getId())
                && session.section.valid.getAsBoolean();
    }

    boolean reconnectIfChanged(Session session) {
        if (session != null
                && targets.get(session.profile.getId()) == session
                && PlayerProfiles.online(session.profile.getId()) != session.online) {
            transition(session.profile.getId());
            return true;
        }
        return false;
    }

    Session session(EntityPlayerMP viewer, long token) {
        Session session = viewers.get(viewer.getUniqueID());
        if (!valid(session) || session.token != token)
            throw new IllegalArgumentException("Expired inventory session");
        return session;
    }

    void close(Session session) {
        if (targets.get(session.profile.getId()) == session)
            targets.remove(session.profile.getId());
        if (viewers.get(session.viewer.getUniqueID()) == session)
            viewers.remove(session.viewer.getUniqueID());
    }

    void refresh(Session session) throws IOException {
        if (session.online != null
                && session.online != session.viewer
                && session.online.openContainer != session.online.inventoryContainer)
            session.online.closeScreen();
        if (session.section.refreshOnClick) {
            PlayerInventorySection updated =
                    PlayerInventories.load(session.profile, session.viewer, session.tab);
            if (updated.inventory.getSizeInventory()
                    != session.section.inventory.getSizeInventory())
                throw new IOException("Inventory size changed");
            session.section = updated;
        }
    }

    private void transition(UUID target) {
        Session session = targets.get(target);
        if (session == null) return;
        close(session);
        session.viewer.closeContainer();
        if (!session.viewer.getUniqueID().equals(target)) {
            reopen.add(new Reopen(session.viewer, session.profile, session.tab));
            session.viewer.addChatMessage(
                    new ChatComponentTranslation(
                            "ui.gtnhqol.editor.transition", session.profile.getName()));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void loading(PlayerEvent.LoadFromFile event) {
        // Before Baubles/GC/backpack load hooks and before the player enters the online list.
        transition(UUID.fromString(event.playerUUID));
        try {
            InventoryTransactions.restoreCursor((EntityPlayerMP) event.entityPlayer);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot restore saved editor cursor", e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void cloning(PlayerEvent.Clone event) {
        transition(event.original.getUniqueID());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void login(cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) return;
        try {
            InventoryTransactions.restoreCursor((EntityPlayerMP) event.player);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot restore saved editor cursor", e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void logout(cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent event) {
        transition(event.player.getUniqueID());
        Session session = viewers.get(event.player.getUniqueID());
        if (session != null) {
            close(session);
            session.viewer.closeScreen();
        }
        reopen.removeIf(pending -> pending.viewer == event.player);
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Navigation action;
        while ((action = navigation.poll()) != null)
            if (valid(action.session)) {
                try {
                    open(action.session.viewer, action.session.profile, action.tab);
                } catch (CommandException ignored) {
                }
            }
        List<Reopen> pending = new ArrayList<>(reopen);
        reopen.clear();
        for (Reopen entry : pending)
            if (PlayerProfiles.online(entry.viewer.getUniqueID()) == entry.viewer) {
                try {
                    open(entry.viewer, entry.profile, entry.tab);
                } catch (CommandException e) {
                    entry.viewer.addChatMessage(
                            new ChatComponentTranslation(
                                    "ui.gtnhqol.editor.failed", entry.profile.getName()));
                }
            }
        for (Session session : new ArrayList<>(targets.values())) {
            if (reconnectIfChanged(session)) continue;
            if (!valid(session)
                    || !(session.viewer.openContainer instanceof PlayerInventoryContainer)) {
                close(session);
                session.viewer.closeScreen();
            } else if (session.online != null
                    && session.online != session.viewer
                    && session.online.openContainer != session.online.inventoryContainer)
                session.online.closeScreen();
        }
        for (Object player :
                net.minecraft.server.MinecraftServer.getServer()
                        .getConfigurationManager()
                        .playerEntityList)
            InventoryTransactions.deliverEscrow((EntityPlayerMP) player);
    }

    void quarantine(Session session) {
        quarantined.add(session.profile.getId());
        quarantined.add(session.viewer.getUniqueID());
        close(session);
        session.viewer.playerNetServerHandler.kickPlayerFromServer(
                "Inventory save failed; the transaction will be recovered after a server restart.");
        if (session.online != null && session.online != session.viewer)
            session.online.playerNetServerHandler.kickPlayerFromServer(
                    "Inventory save failed; the transaction will be recovered after a server"
                            + " restart.");
    }

    public void reset() {
        quarantined.clear();
        navigation.clear();
        targets.clear();
        viewers.clear();
        openedTicks.clear();
        layouts.clear();
        reopen.clear();
    }

    static final class Session {

        final EntityPlayerMP viewer;
        final GameProfile profile;
        final EntityPlayerMP online;
        final String tab;
        final long token = UUID.randomUUID().getMostSignificantBits();
        PlayerInventorySection section;
        int layoutSlots = 36;
        long revision;

        Session(
                EntityPlayerMP viewer,
                GameProfile profile,
                EntityPlayerMP online,
                String tab,
                PlayerInventorySection section) {
            this.viewer = viewer;
            this.profile = profile;
            this.online = online;
            this.tab = tab;
            this.section = section;
        }
    }

    private static final class Layout {

        final UUID target;
        final int slots;

        Layout(UUID target, int slots) {
            this.target = target;
            this.slots = slots;
        }
    }

    private static final class Reopen {

        final EntityPlayerMP viewer;
        final GameProfile profile;
        final String tab;

        Reopen(EntityPlayerMP viewer, GameProfile profile, String tab) {
            this.viewer = viewer;
            this.profile = profile;
            this.tab = tab;
        }
    }

    private static final class Navigation {

        final Session session;
        final String tab;

        Navigation(Session session, String tab) {
            this.session = session;
            this.tab = tab;
        }
    }
}
