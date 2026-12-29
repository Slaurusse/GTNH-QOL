package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;
import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.bookmark.BookmarkItem;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.*;

import io.github.gtnhqol.bridge.Roster;
import io.github.gtnhqol.bridge.Wire;
import io.netty.buffer.*;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetworkManager;

import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Negotiated on the play connection. World access, NEI and decoded snapshots stay on the client
 * tick.
 */
public final class BaseLink {
    static final BaseLink INSTANCE = new BaseLink();
    private FMLEventChannel channel;
    volatile NetworkManager advertised;
    private NetworkManager connection;
    private final ArrayBlockingQueue<byte[]> inbox = new ArrayBlockingQueue<>(64);
    private Wire.Receiver transfer;
    private int serial, ack, deadline, next, received, state = Wire.OFFLINE;
    int loaded, claims;
    boolean full;
    private int rosterSerial;
    private int waitingRoster;
    private int rosterReport;
    Roster roster;
    volatile TeamChat teamChat;
    Map<String, Storage.Box> records = Collections.emptyMap();
    BaseReport.Snapshot snapshot;
    private BaseReport pending;
    int generation;
    private boolean wasBusy;
    private boolean stale;
    private String scope;
    Storage.Box pin;
    private int pinUntil;

    void start() {
        channel = NetworkRegistry.INSTANCE.newEventDrivenChannel(Wire.CHANNEL);
        channel.register(this);
    }

    @SubscribeEvent
    public void read(FMLNetworkEvent.ClientCustomPacketEvent event) {
        if (event.manager != advertised || !Wire.CHANNEL.equals(event.packet.channel())) return;
        ByteBuf packet = event.packet.payload();
        if (packet.readableBytes() < 11 || packet.readableBytes() > Wire.HEADER + Wire.PAGE) return;
        byte[] copy = new byte[packet.readableBytes()];
        packet.getBytes(packet.readerIndex(), copy);
        inbox.offer(copy);
    }

    void reset() {
        clear();
        connection = null;
        scope = null;
        pin = null;
    }

    boolean teamAvailable() {
        return full
                && ENABLED.on
                && TRACK.on
                && SEARCH.on
                && BRIDGE.on
                && connection != null
                && connection == advertised
                && mc.thePlayer != null
                && mc.getNetHandler() != null
                && mc.getNetHandler().getNetworkManager() == connection
                && connection.isChannelOpen();
    }

    void forgetRoster() {
        roster = null;
        teamChat = null;
        waitingRoster = 0;
        rosterReport = 0;
    }

    void requestRoster() {
        if (!teamAvailable() || state == Wire.NO_TEAM) return;
        if (waitingRoster == 0) {
            if (++rosterSerial <= 0) rosterSerial = 1;
            waitingRoster = rosterSerial;
        }
        channel.sendToServer(Roster.ask(waitingRoster, ack));
    }

    // Older bridges expect two frames. Keep the same request ID so late replies remain usable.
    void retryRoster() {
        if (!teamAvailable() || !hasTeam() || waitingRoster == 0) return;
        channel.sendToServer(Roster.control(Roster.CONFIRM, ack));
        channel.sendToServer(Roster.control(Roster.ASK, waitingRoster));
        if (transfer == null) next = 0;
    }

    boolean hasTeam() {
        return state != Wire.NO_TEAM;
    }

    private void clear() {
        forgetRoster();
        if (full) {
            if (connection != null
                    && connection == advertised
                    && connection.isChannelOpen()
                    && mc.getNetHandler() != null
                    && mc.getNetHandler().getNetworkManager() == connection) {
                try {
                    channel.sendToServer(Roster.control(Roster.CONFIRM, 0));
                } catch (RuntimeException ignored) {
                    /* Disconnect in progress. */
                }
            }
            Client.store.nearby.clear();
            Client.store.clearAssignments();
            Client.overlay.clear();
            Client.dirty = true;
            pin = null;
        }
        records = Collections.emptyMap();
        snapshot = null;
        pending = null;
        generation++;
        transfer = null;
        inbox.clear();
        full = stale = false;
        ack = next = loaded = claims = received = 0;
        state = Wire.OFFLINE;
    }

    void refresh() {
        next = 0;
        if (!full && Client.store.refreshBarrels()) Client.dirty = true;
    }

    String mode() {
        return full ? Lang.t("base_link.full") : Lang.t("base_link.compatibility");
    }

    String detail() {
        if (!ENABLED.on) return Lang.t("base_link.mod_disabled");
        if (!TRACK.on || !SEARCH.on) return Lang.t("base_link.enable_storage_search_and_memory");
        if (!BRIDGE.on) return Lang.t("base_link.compatibility_selected_manually");
        if (stale) return Lang.t("base_link.no_response_from_the_bridge");
        if (!full)
            return transfer != null || pending != null
                    ? Lang.t("base_link.checking_for_a_bridge")
                    : Lang.t("base_link.local_data_findit");
        if (state == Wire.NO_TEAM) return Lang.t("base_link.no_team_or_access_changed");
        if (claims == 0) return Lang.t("base_link.no_accessible_claims");
        return (Lang.t("base_link.chunks") + " ")
                + loaded
                + "/"
                + claims
                + "  ·  "
                + Math.max(0, Client.tick - received) / 20
                + (" " + Lang.t("base_link.s_ago"))
                + (state == Wire.PARTIAL ? ("  " + Lang.t("base_link.partial_data")) : "");
    }

    String scope() {
        if (scope == null) {
            String key =
                    mc.isSingleplayer() && mc.getIntegratedServer() != null
                            ? "local/" + mc.getIntegratedServer().getFolderName()
                            : mc.func_147104_D() != null
                                    ? "server/"
                                            + mc.func_147104_D().serverIP.toLowerCase(Locale.ROOT)
                                    : mc.getNetHandler() != null
                                                    && mc.getNetHandler().getNetworkManager()
                                                            != null
                                            ? "net/"
                                                    + mc.getNetHandler()
                                                            .getNetworkManager()
                                                            .getSocketAddress()
                                            : "local";
            scope =
                    UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                            .toString();
        }
        return scope;
    }

    void tick() {
        int now = Client.tick;
        if (pin != null
                && (now >= pinUntil
                        || !SEARCH.on
                        || !TRACK.on
                        || pin.dim != mc.thePlayer.dimension)) pin = null;
        NetworkManager current =
                mc.getNetHandler() == null ? null : mc.getNetHandler().getNetworkManager();
        if (!BRIDGE.on || !TRACK.on || !SEARCH.on || advertised == null || current != advertised) {
            if (connection != null || full) {
                clear();
                connection = null;
            }
            return;
        }
        if (connection != current) {
            clear();
            connection = current;
        }
        try {
            byte[] msg;
            while ((msg = inbox.poll()) != null) {
                if (Unpooled.wrappedBuffer(msg).getInt(0) == Roster.REPLY) {
                    ByteBuf payload = Unpooled.wrappedBuffer(msg);
                    int expected =
                            payload.getInt(4) < 0 && waitingRoster != 0 && rosterReport == ack
                                    ? -rosterReport
                                    : waitingRoster;
                    Roster fresh = Roster.read(payload, expected);
                    if (fresh != null && teamAvailable() && hasTeam()) {
                        roster = fresh;
                        waitingRoster = 0;
                        rosterReport = 0;
                    }
                    continue;
                }
                if (transfer != null && transfer.accept(Unpooled.wrappedBuffer(msg))) {
                    Wire.Receiver packet = transfer;
                    transfer = null;
                    acceptReport(packet);
                }
            }
            if (transfer != null && now >= deadline) {
                clear();
                stale = true;
                next = now + 120;
            }
            boolean busy =
                    Client.plan != null && !Client.plan.complete
                            || mc.currentScreen instanceof BaseScreen
                            || pin != null
                            || waitingRoster != 0;
            if (busy && !wasBusy && full && now - received >= 40) next = 0;
            wasBusy = busy;
            if (pending != null) {
                // Yield even in the middle of a large chest. Keep the last complete report
                // live until the replacement (including its search index) is ready.
                if (!advanceReport(System.nanoTime() + (busy ? 1100000L : 450000L), 2048)) return;
            }
            if (transfer == null && now >= next) {
                if (++serial <= 0) serial = 1;
                transfer = new Wire.Receiver(serial, mc.thePlayer.dimension);
                deadline = now + 240;
                boolean includeTeam = waitingRoster != 0 && teamAvailable() && hasTeam() && ack > 0;
                if (includeTeam) rosterReport = ack;
                channel.sendToServer(Wire.request(serial, includeTeam ? -ack : ack));
                next = now + Settings.pollSeconds(busy) * 20;
            }
        } catch (RuntimeException | LinkageError bad) {
            clear();
            stale = true;
            next = now + 300;
            Client.LOG.warn("Base report unavailable; staying in compatibility mode", bad);
        }
    }

    // Older bridges sent damage 0 for every non-GT tank. Never label stored water as an anchor.
    static int variant(Wire.Location loc, Block block) {
        if (loc.meta != 0
                || loc.fluids.isEmpty()
                || !loc.block.toLowerCase(Locale.ROOT).startsWith("railcraft:")) return loc.meta;
        if (mc.theWorld != null
                && mc.theWorld.provider.dimensionId == loc.dimension
                && mc.theWorld.blockExists(loc.x, loc.y, loc.z)
                && mc.theWorld.getBlock(loc.x, loc.y, loc.z) == block) {
            int meta =
                    io.github.gtnhqol.bridge.BlockVariant.of(
                            mc.theWorld.getTileEntity(loc.x, loc.y, loc.z));
            if (meta > 0) return meta;
        }
        try {
            Class<?> type =
                    Class.forName("mods.railcraft.common.blocks.machine.alpha.EnumMachineAlpha");
            Object tower = type.getField("TANK_WATER").get(null);
            if (type.getMethod("getBlock").invoke(tower) != block) return loc.meta;
            if (loc.fluids.containsKey("water")) {
                ItemStack stack = (ItemStack) type.getMethod("getItem").invoke(tower);
                if (stack != null && stack.getItemDamage() > 0) return stack.getItemDamage();
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unsupported) {
            // An unknown tank is preferable to a misleading name or icon.
        }
        return -1;
    }

    static Storage.Box location(Wire.Location loc) {
        Storage.Box b = new Storage.Box();
        b.inventory = true;
        b.dim = loc.dimension;
        b.x = b.x2 = loc.x;
        b.y = loc.y;
        b.z = b.z2 = loc.z;
        b.block = Block.getBlockFromName(loc.block);
        if (b.block == null) return null;
        b.meta = variant(loc, b.block);
        b.stamp = Client.tick;
        b.barrel = loc.block.toLowerCase(Locale.ROOT).contains("jabba");
        b.chest =
                b.block instanceof net.minecraft.block.BlockChest
                        || loc.block.toLowerCase(Locale.ROOT).contains("ironchest");
        if (b.barrel) b.name = Lang.t("barrel_stock.jabba_barrel");
        else if (b.meta < 0) b.name = Lang.t("base_link.railcraft_tank");
        else if (!b.chest) {
            b.name = Lang.t("base_link.storage");
            try {
                ItemStack icon = new ItemStack(b.block, 1, b.meta);
                if (icon.getItem() != null) b.name = Plan.label(icon);
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        b.fluids.putAll(loc.fluids);
        return b;
    }

    void acceptReport(Wire.Receiver packet) {
        if (packet.state == Wire.OFFLINE) {
            clear();
            next = Client.tick + 600;
            return;
        }
        if (packet.state == Wire.SAME) {
            if (!full || snapshot == null || packet.data.length != 0)
                throw new IllegalArgumentException();
            confirm(packet);
            return;
        }
        // Revocation and empty inventories must be visible immediately.
        if (packet.state == Wire.NO_TEAM && packet.data.length != 0)
            throw new IllegalArgumentException();
        pending = new BaseReport(packet, snapshot);
        if (packet.data.length == 0) advanceReport(Long.MAX_VALUE, 1);
    }

    boolean advanceReport(long until, int budget) {
        if (pending == null) return true;
        if (!pending.advance(until, budget)) return false;
        BaseReport report = pending;
        pending = null;
        Wire.Receiver packet = report.packet;
        BaseReport.Snapshot old = snapshot;
        if (!full || packet.state == Wire.NO_TEAM) {
            Client.store.nearby.clear();
            Client.store.clearAssignments();
            Client.overlay.clear();
            pin = null;
        }
        state = packet.state;
        if (!hasTeam()) forgetRoster();
        full = true;
        snapshot = report.result;
        records = snapshot.boxes;
        generation++;
        if (pin != null) {
            Storage.Box target = records.get(pin.key());
            if (target != null) {
                pin.name = target.name;
                pin.meta = target.meta;
                pin.block = target.block;
            }
            if (target == null || Settings.ignored(target)) pin = null;
            else if (pin.fluidLabel == null && !pin.take.isEmpty()) {
                long remaining = located(target, pin.take.get(0).stack);
                if (remaining == 0) pin = null;
                else pin.take.get(0).count = remaining;
            }
        }
        if (Client.plan != null) {
            if (old == null || !hasTeam() || snapshot.changed(old, Client.plan))
                Client.dirty = true;
            else if (!Client.dirty && !Client.ownedCraft) {
                if (Client.store.active.stream().anyMatch(b -> records.get(b.key()) != b))
                    Client.store.assign(Client.plan);
                else if (Client.store.nearby.focus != null) Client.store.refreshSearch();
            }
        }
        confirm(packet);
        return true;
    }

    private void confirm(Wire.Receiver packet) {
        ack = packet.serial;
        loaded = packet.loaded;
        claims = packet.claims;
        received = Client.tick;
        if (teamAvailable())
            channel.sendToServer(Roster.control(Roster.CONFIRM, hasTeam() ? ack : 0));
    }

    int checkedAt(Storage.Box b) {
        return full && (b == pin || records.get(b.key()) == b) ? received : b.stamp;
    }

    void searchTeam(List<ItemStack> wanted) {
        if (!teamAvailable() || !hasTeam() || channel == null) return;
        if (wanted.size() > io.github.gtnhqol.bridge.TeamQuery.LIMIT)
            Client.message(Lang.t("base_link.checking_the_first_512_item_types"));
        teamChat = new TeamChat(wanted);
        channel.sendToServer(io.github.gtnhqol.bridge.TeamQuery.make(wanted));
    }

    long located(Storage.Box box, ItemStack item) {
        if (!full) return 0;
        Storage.Box fresh = records.get(box.key());
        if (fresh == null) return 0;
        long total = 0;
        for (BookmarkItem stack : fresh.contents)
            if (Plan.same(stack.itemStack, item)) total += stack.getStackSize();
        return total;
    }

    void navigate(Storage.Box box, ItemStack item, long count) {
        pin = box.location();
        pin.add(item, count);
        pinUntil = Client.tick + 600;
        Client.overlay.clear();
    }
}
