package io.github.gtnhqol.server;

import cpw.mods.fml.common.*;
import cpw.mods.fml.common.event.*;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.*;
import cpw.mods.fml.relauncher.Side;

import io.github.gtnhqol.bridge.Roster;
import io.github.gtnhqol.bridge.SpawnerIndex;
import io.github.gtnhqol.bridge.TeamQuery;
import io.github.gtnhqol.bridge.Wire;
import io.github.gtnhqol.editor.TeamEditor;
import io.github.gtnhqol.editor.player.*;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;

import org.apache.logging.log4j.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Mod(
        modid = "gqolbridge",
        name = "GTNH QOL Base Bridge",
        version = "0.3.6",
        acceptableRemoteVersions = "*",
        acceptedMinecraftVersions = "[1.7.10]",
        dependencies = "after:serverutilities;after:modularui2")
public final class ServerBridge {
    private static final Logger LOG = LogManager.getLogger("GQOLBase");
    private FMLEventChannel channel;
    private Claims claims;
    private final Set<String> blocked = new HashSet<>();
    private final Map<NetworkManager, Session> sessions = new ConcurrentHashMap<>();
    private final ArrayDeque<Job> jobs = new ArrayDeque<>();
    private int ticks;
    private boolean warned;

    private final Set<NetworkManager> clients =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private boolean editor;

    @Mod.EventHandler
    public void pre(FMLPreInitializationEvent e) {
        if (e.getSide() == Side.SERVER && Loader.isModLoaded("modularui2"))
            PlayerInventoryUI.init();
    }

    @SubscribeEvent
    public void registration(FMLNetworkEvent.CustomPacketRegistrationEvent<?> e) {
        if (e.side != Side.SERVER || !e.registrations.contains(Wire.CHANNEL)) return;
        if ("REGISTER".equals(e.operation)) clients.add(e.manager);
        else clients.remove(e.manager);
    }

    private boolean fullMode(EntityPlayerMP viewer) throws ReflectiveOperationException {
        if (viewer.playerNetServerHandler == null) return false;
        NetworkManager net = viewer.playerNetServerHandler.netManager;
        Session s = sessions.get(net);
        return s != null
                && s.confirmed
                && s.history != null
                && ticks - s.updated < 400
                && clients.contains(net)
                && s.team != null
                && s.team == claims.team(viewer);
    }

    private boolean permitted(EntityPlayerMP viewer, UUID target) {
        if (!editor) return false;
        try {
            return fullMode(viewer) && claims.together(viewer.getUniqueID(), target);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return false;
        }
    }

    @Mod.EventHandler
    public void commands(FMLServerStartingEvent event) {
        if (!editor) return;
        InventoryTransactions.recover();
        event.registerServerCommand(new PlayerInventoryCommand());
    }

    @Mod.EventHandler
    public void start(FMLInitializationEvent event) {
        if (event.getSide() != Side.SERVER) return;
        Configuration cfg =
                new Configuration(
                        new java.io.File(Loader.instance().getConfigDir(), "gtnhqol-bridge.cfg"));
        cfg.load();
        for (String s :
                cfg.getStringList(
                        "blacklist",
                        "storage",
                        new String[0],
                        "One per line: dimension:x:y:z, modid:block, gregtech:gt.blockmachines@meta"
                                + " or full tile / machine class name."))
            if (!s.trim().isEmpty()) blocked.add(s.trim());
        boolean inventory =
                cfg.getBoolean(
                        "teamEditor",
                        "inventory",
                        true,
                        "Allow teammates with GQOL to edit online/offline inventories with"
                                + " /afinv.");
        if (cfg.hasChanged()) cfg.save();
        try {
            claims = new Claims();
        } catch (ReflectiveOperationException | LinkageError missing) {
            LOG.warn("ServerUtilities 2.5.12 API not available; base reporting disabled", missing);
            return;
        }
        MinecraftForge.EVENT_BUS.register(ChestOrigin.EVENTS);
        editor = inventory && Loader.isModLoaded("modularui2");
        if (editor) {
            TeamEditor.policy = this::permitted;
            FMLCommonHandler.instance().bus().register(InventoryEditors.INSTANCE);
            MinecraftForge.EVENT_BUS.register(InventoryEditors.INSTANCE);
        }
        channel = NetworkRegistry.INSTANCE.newEventDrivenChannel(Wire.CHANNEL);
        channel.register(this);
        FMLCommonHandler.instance().bus().register(this);
    }

    @Mod.EventHandler
    public void stop(FMLServerStoppedEvent e) {
        sessions.clear();
        jobs.clear();
        clients.clear();
        if (editor) InventoryEditors.INSTANCE.reset();
    }

    static final class Session {
        int next, serial, previous, dim, status, updated, roster, nextRoster;
        volatile int last;
        volatile boolean confirmed;
        TeamQuery pending;
        int nextTeam;
        boolean busy;
        Object team;
        byte[] history;

        // A negative previous report number asks for a roster with the next base update.
        // Only accept it as an acknowledgement of this connection's last report.
        synchronized void request(int id, int prior) {
            if (busy || serial != 0) return;
            serial = id;
            previous = prior;
            if (prior < 0 && last > 0 && prior == -last && history != null) {
                confirmed = true;
                previous = last;
                if (roster == 0) roster = -last;
            }
        }

        // A report may finish while its predecessor's acknowledgement is still in flight.
        // Never discard a question just because confirmation has expired. Reply DENIED.
        synchronized void receive(io.netty.buffer.ByteBuf packet) {
            int size = packet.readableBytes();
            if (size == 8 || size == 12) {
                int op = packet.readInt(), id = packet.readInt();
                if (op == Roster.CONFIRM && size == 8) {
                    if (id == 0) {
                        confirmed = false;
                        roster = 0;
                        pending = null;
                    } else if (id > 0 && id == last) confirmed = true;
                } else if (op == Roster.ASK && id > 0) {
                    if (size == 12) {
                        int ack = packet.readInt();
                        if (ack > 0 && ack == last) confirmed = true;
                    }
                    roster = id;
                }
                return;
            }
            if (pending == null) pending = TeamQuery.read(packet);
        }
    }

    @SubscribeEvent
    public void requested(FMLNetworkEvent.ServerCustomPacketEvent event) {
        if (!Wire.CHANNEL.equals(event.packet.channel())
                || !(event.handler instanceof NetHandlerPlayServer)) return;
        int[] req = Wire.request(event.packet.payload());
        if (req == null) {
            Session session = sessions.get(event.manager);
            if (session != null) session.receive(event.packet.payload().duplicate());
            return;
        }
        clients.add(event.manager);
        Session s = sessions.computeIfAbsent(event.manager, key -> new Session());
        s.request(req[0], req[1]);
    }

    @SubscribeEvent
    public void disconnect(FMLNetworkEvent.ServerDisconnectionFromClientEvent event) {
        sessions.remove(event.manager);
        clients.remove(event.manager);
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ticks++;
        for (Map.Entry<NetworkManager, Session> pair : sessions.entrySet()) {
            NetworkManager net = pair.getKey();
            if (!net.isChannelOpen()) {
                sessions.remove(net);
                continue;
            }
            Session s = pair.getValue();
            TeamQuery lookup;
            int roster = 0;
            synchronized (s) {
                lookup = s.pending;
                s.pending = null;
                if (s.roster != 0 && ticks >= s.nextRoster) {
                    roster = s.roster;
                    s.roster = 0;
                    s.nextRoster = ticks + 20;
                }
            }
            if (roster != 0 && net.getNetHandler() instanceof NetHandlerPlayServer) {
                EntityPlayerMP viewer = ((NetHandlerPlayServer) net.getNetHandler()).playerEntity;
                if (viewer != null && viewer.playerNetServerHandler == net.getNetHandler()) {
                    int status = Roster.DENIED;
                    Map<String, Boolean> people = Collections.emptyMap();
                    try {
                        if (fullMode(viewer)) {
                            if (editor) {
                                people = claims.roster(viewer);
                                status = Roster.OK;
                            } else status = Roster.DISABLED;
                        }
                    } catch (ReflectiveOperationException
                            | LinkageError
                            | RuntimeException unavailable) {
                        LOG.warn("Cannot read ServerUtilities team roster", unavailable);
                        status = Roster.DENIED;
                    }
                    channel.sendTo(Roster.reply(roster, status, people), viewer);
                }
            }
            if (lookup != null && net.getNetHandler() instanceof NetHandlerPlayServer) {
                EntityPlayerMP player = ((NetHandlerPlayServer) net.getNetHandler()).playerEntity;
                if (player != null) {
                    if (ticks < s.nextTeam)
                        chat(player, "Подожди пару секунд перед повторным поиском.");
                    else {
                        s.nextTeam = ticks + 40;
                        try {
                            findTeam(player, lookup);
                        } catch (ReflectiveOperationException
                                | LinkageError
                                | RuntimeException bad) {
                            chat(player, "Не удалось проверить команду.");
                        }
                    }
                }
            }
            synchronized (s) {
                if (s.busy
                        || s.serial == 0
                        || ticks < s.next
                        || !(net.getNetHandler() instanceof NetHandlerPlayServer)) continue;
                EntityPlayerMP p = ((NetHandlerPlayServer) net.getNetHandler()).playerEntity;
                if (p == null || !(p.worldObj instanceof WorldServer)) continue;
                s.busy = true;
                s.next = ticks + 40;
                jobs.addLast(new Job(net, p, s, s.serial, s.previous));
                s.serial = 0;
            }
        }
        // Rotate players and spread loaded chunk reads across server ticks.
        long until = System.nanoTime() + 3500000L;
        int n = Math.min(8, jobs.size());
        for (int i = 0; i < n; i++) {
            Job job = jobs.removeFirst();
            boolean done = true;
            try {
                if (job.connected()) done = job.advance();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError bad) {
                if (!warned) {
                    LOG.warn("Cannot verify claims; refusing base report", bad);
                    warned = true;
                }
                job.session.history = null;
                if (job.connected()) job.empty(Wire.OFFLINE);
            }
            if (done) {
                synchronized (job.session) {
                    job.session.busy = false;
                }
            } else jobs.addLast(job);
            if (System.nanoTime() >= until) break;
        }
    }

    private static void chat(EntityPlayerMP p, String message) {
        p.addChatMessage(new ChatComponentText("§b[QOL] §r" + message));
    }

    private void findTeam(EntityPlayerMP viewer, TeamQuery query)
            throws ReflectiveOperationException {
        int others = 0, matches = 0;
        if (!fullMode(viewer)) {
            chat(viewer, "Нет активной команды ServerUtilities.");
            return;
        }
        for (Object entry :
                MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayerMP other = (EntityPlayerMP) entry;
            if (other == viewer
                    || other instanceof net.minecraftforge.common.util.FakePlayer
                    || !claims.together(viewer.getUniqueID(), other.getUniqueID())) continue;
            others++;
            Map<String, ItemStack> found = new LinkedHashMap<>();
            for (ItemStack item : other.inventory.mainInventory) {
                if (!query.matches(item)) continue;
                String key =
                        net.minecraft.item.Item.getIdFromItem(item.getItem())
                                + "/"
                                + item.getItemDamage()
                                + "/"
                                + (item.hasTagCompound() ? item.getTagCompound().hashCode() : 0);
                ItemStack prev = found.get(key);
                if (prev == null) found.put(key, item.copy());
                else prev.stackSize += item.stackSize;
            }
            for (ItemStack stack : found.values()) {
                if (++matches > 40) {
                    chat(viewer, "Показаны первые 40 совпадений.");
                    return;
                }
                IChatComponent title =
                        stack.hasDisplayName()
                                ? new ChatComponentText(stack.getDisplayName())
                                : new ChatComponentTranslation(
                                        stack.getUnlocalizedName() + ".name");
                viewer.addChatMessage(
                        new ChatComponentText(
                                        "§b[QOL] §a" + other.getCommandSenderName() + " §7· §f")
                                .appendSibling(title)
                                .appendText(" §6×" + stack.stackSize));
            }
        }
        if (matches == 0)
            chat(
                    viewer,
                    others == 0
                            ? "Сейчас напарников онлайн нет."
                            : "У напарников недостающих предметов нет.");
    }

    private final class Job {
        final NetworkManager net;
        final EntityPlayerMP player;
        final Session session;
        final int request, ack, dim;
        final WorldServer world;
        final Wire.Writer writer = new Wire.Writer();
        Object team;
        Map<ChunkPosition, Object> area;
        ChunkPosition scanning;
        WorldServer source;
        final SpawnerIndex spawners =
                new SpawnerIndex(
                        (x, z) -> {
                            Chunk chunk =
                                    (Chunk)
                                            source.theChunkProviderServer.loadedChunkHashMap
                                                    .getValueByKey(
                                                            ChunkCoordIntPair.chunkXZ2Int(x, z));
                            return chunk != null && chunk.isChunkLoaded ? chunk : null;
                        });
        Iterator<ChunkPosition> chunks;
        Iterator<TileEntity> tiles = Collections.emptyIterator();
        int loaded, visited;

        Job(NetworkManager connection, EntityPlayerMP p, Session s, int seq, int previous) {
            net = connection;
            player = p;
            session = s;
            request = seq;
            ack = previous;
            world = (WorldServer) p.worldObj;
            dim = p.dimension;
        }

        boolean connected() {
            return net.isChannelOpen()
                    && sessions.get(net) == session
                    && player.worldObj == world
                    && player.dimension == dim
                    && player.playerNetServerHandler == net.getNetHandler()
                    && !player.isDead;
        }

        void empty(int status) {
            session.history = null;
            session.confirmed = false;
            channel.sendTo(Wire.page(request, dim, status, 0, 0, new byte[0], 0), player);
        }

        boolean advance() throws ReflectiveOperationException {
            if (!claims.enabled()) {
                empty(Wire.OFFLINE);
                return true;
            }
            Object current = claims.team(player);
            if (current == null || team != null && team != current) {
                empty(Wire.NO_TEAM);
                return true;
            }
            if (area == null) {
                team = current;
                area = claims.area(team, player.getUniqueID());
                chunks = area.keySet().iterator();
            }
            int perTick = 96, chunkBudget = 12;
            long deadline = System.nanoTime() + 2200000L;
            while (perTick-- > 0) {
                if (!tiles.hasNext()) {
                    if (!chunks.hasNext()) return finish();
                    if (chunkBudget-- == 0) return false;
                    scanning = chunks.next();
                    long key =
                            ChunkCoordIntPair.chunkXZ2Int(scanning.chunkPosX, scanning.chunkPosZ);
                    if (!claims.owns(team, area.get(scanning))) {
                        empty(Wire.NO_TEAM);
                        return true;
                    }
                    WorldServer next = DimensionManager.getWorld(scanning.chunkPosY);
                    if (next != source) spawners.clear();
                    source = next;
                    if (source == null) continue;
                    // Direct lookup only: never load or generate chunks for a search.
                    Chunk chunk =
                            (Chunk)
                                    source.theChunkProviderServer.loadedChunkHashMap.getValueByKey(
                                            key);
                    if (chunk == null || !chunk.isChunkLoaded) continue;
                    loaded++;
                    tiles = new ArrayList<TileEntity>(chunk.chunkTileEntityMap.values()).iterator();
                    continue;
                }
                TileEntity te = tiles.next();
                if (++visited > 20000) {
                    writer.partial = true;
                    return finish();
                }
                if (te == null
                        || te.isInvalid()
                        || te.getWorldObj() != source
                        || (te.xCoord >> 4) != scanning.chunkPosX
                        || (te.zCoord >> 4) != scanning.chunkPosZ) continue;
                long key = ChunkCoordIntPair.chunkXZ2Int(te.xCoord >> 4, te.zCoord >> 4);
                if (!claims.owns(team, area.get(scanning))) continue;
                Chunk chunk =
                        (Chunk) source.theChunkProviderServer.loadedChunkHashMap.getValueByKey(key);
                if (chunk == null
                        || !chunk.isChunkLoaded
                        || chunk.chunkTileEntityMap.get(
                                        new ChunkPosition(
                                                te.xCoord & 15, te.yCoord, te.zCoord & 15))
                                != te) continue;
                if (source == world && !claims.permits(player, te.xCoord, te.yCoord, te.zCoord))
                    continue;
                try {
                    if (ChestOrigin.generated(te, spawners)) continue;
                    Wire.Location loc =
                            InventoryReader.read(
                                    te, player.getUniqueID(), scanning.chunkPosY, blocked);
                    if (loc != null && !writer.append(loc)) {
                        writer.partial = true;
                        return finish();
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError badTile) {
                    writer.partial = true;
                }
                if (System.nanoTime() >= deadline) return false;
            }
            return false;
        }

        boolean finish() throws ReflectiveOperationException {
            if (!connected()) return true;
            if (claims.team(player) != team
                    || !area.keySet().equals(claims.area(team, player.getUniqueID()).keySet())) {
                empty(Wire.NO_TEAM);
                return true;
            }
            byte[] data = writer.finish();
            int state = writer.partial ? Wire.PARTIAL : Wire.OK;
            int previous = session.last;
            if (team != session.team) session.confirmed = false;
            session.updated = ticks;
            session.last = request;
            if (ack == previous
                    && team == session.team
                    && session.dim == dim
                    && state == session.status
                    && Arrays.equals(data, session.history)) {
                channel.sendTo(
                        Wire.page(request, dim, Wire.SAME, loaded, area.size(), new byte[0], 0),
                        player);
            } else {
                for (int offset = 0; offset < Math.max(1, data.length); offset += Wire.PAGE)
                    channel.sendTo(
                            Wire.page(request, dim, state, loaded, area.size(), data, offset),
                            player);
                session.history = data;
                session.team = team;
                session.dim = dim;
                session.status = state;
            }
            return true;
        }
    }
}
