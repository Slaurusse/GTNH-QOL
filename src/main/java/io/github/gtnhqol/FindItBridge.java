package io.github.gtnhqol;

import static io.github.gtnhqol.Client.mc;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.SimpleIndexedCodec;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

import io.netty.channel.*;

import net.minecraft.item.ItemStack;
import net.minecraft.network.NetworkManager;
import net.minecraft.world.ChunkPosition;

import java.lang.reflect.*;
import java.util.*;

/**
 * Adapter for FindIt 1.4.9. Only use its existing client channel when the other side advertised it.
 * No registration of packets, server classes or new channel. A normal FindIt response closes the
 * player's GUI and may rotate the camera. Consume just the reply pair for our one in-flight
 * background search.
 */
final class FindItBridge extends ChannelDuplexHandler {
    static volatile NetworkManager server;
    private static final String PREFIX = "com.gtnh.findit.";
    private static final String HOOK = "gtnhqol-nearby";
    private static FindItBridge instance;
    private static boolean unsupported;
    private final Class<?> blocksType, itemType;
    private final Method positions, found;
    private final Constructor<?> request;
    private final java.util.function.Consumer<IMessage> sender;
    int delay = interval(10);
    private Object outgoing;
    private long manualUntil;
    private Search pending;
    private Object blocks;

    static final class Search {
        final ItemStack stack;
        final int sent;
        final long deadline = System.nanoTime() + 2500000000L;
        final double x, y, z;
        volatile boolean cancelled;
        volatile List<ChunkPosition> result;

        Search(ItemStack s, int tick) {
            this(s, tick, 0, 0, 0);
        }

        Search(ItemStack s, int tick, double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            stack = s.copy();
            stack.stackSize = 1;
            sent = tick;
        }
    }

    static int interval(int cooldown) {
        // FindIt silently drops requests inside the server cooldown. Leave one tick for jitter.
        return (int) Math.max(3L, Math.min(Integer.MAX_VALUE - 100L, 1L + cooldown));
    }

    static boolean supported() {
        return !unsupported
                && mc.getNetHandler() != null
                && (mc.isSingleplayer()
                        || (server != null && mc.getNetHandler().getNetworkManager() == server))
                && NetworkRegistry.INSTANCE.getChannel("findit", Side.CLIENT) != null;
    }

    static FindItBridge connect() {
        if (!supported()) return null;
        if (instance != null) return instance;
        try {
            ClassLoader loader = FindItBridge.class.getClassLoader();
            SimpleNetworkWrapper channel =
                    (SimpleNetworkWrapper)
                            loader.loadClass(PREFIX + "FindItNetwork")
                                    .getField("CHANNEL")
                                    .get(null);
            FindItBridge hook = new FindItBridge(loader, channel::sendToServer);
            hook.delay =
                    interval(
                            loader.loadClass(PREFIX + "FindItConfig")
                                    .getField("SEARCH_COOLDOWN")
                                    .getInt(null));
            ChannelPipeline pipeline =
                    NetworkRegistry.INSTANCE.getChannel("findit", Side.CLIENT).pipeline();
            ChannelHandlerContext codec = pipeline.context(SimpleIndexedCodec.class);
            if (codec == null) throw new IllegalStateException("FindIt codec missing");
            pipeline.addAfter(codec.name(), HOOK, hook);
            instance = hook;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            disable(error);
        }
        return instance;
    }

    FindItBridge(ClassLoader loader, java.util.function.Consumer<IMessage> sender)
            throws ReflectiveOperationException {
        this.sender = sender;
        request =
                loader.loadClass(PREFIX + "service.itemfinder.FindItemRequest")
                        .getConstructor(ItemStack.class);
        blocksType = loader.loadClass(PREFIX + "service.blockfinder.BlockFoundResponse");
        itemType = loader.loadClass(PREFIX + "service.itemfinder.ItemFoundResponse");
        positions = blocksType.getMethod("getPositions");
        found = itemType.getMethod("getFoundStack");
    }

    private static void disable(Throwable error) {
        unsupported = true;
        Client.LOG.warn("FindIt automatic search unavailable. Using known storage.", error);
    }

    synchronized boolean begin(Search search) {
        long now = System.nanoTime();
        if (now < manualUntil || (pending != null && now < pending.deadline)) return false;
        pending = search;
        blocks = null;
        return true;
    }

    synchronized boolean send(Search search) {
        if (!begin(search)) return false;
        try {
            outgoing = request.newInstance(search.stack.copy());
            sender.accept((IMessage) outgoing);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            pending = null;
            disable(error);
            return false;
        } finally {
            outgoing = null;
        }
    }

    @Override
    public synchronized void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
            throws Exception {
        // FindIt has no query id. A manual T or Y takes priority over an outstanding search.
        if (msg != outgoing && msg instanceof IMessage) {
            manualUntil = System.nanoTime() + Math.max(1000000000L, delay * 50000000L);
            if (blocks == null && pending != null) {
                pending.cancelled = true;
                pending = null;
            }
        }
        ctx.write(msg, promise);
    }

    @Override
    public synchronized void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (pending != null && System.nanoTime() >= pending.deadline) {
            pending = null;
            blocks = null;
        }
        if (pending != null && blocksType.isInstance(msg) && blocks == null) {
            blocks = msg;
            return;
        }
        if (pending != null && itemType.isInstance(msg) && blocks != null) {
            Search query = pending;
            Object first = blocks;
            pending = null;
            blocks = null;
            try {
                ItemStack reply = (ItemStack) found.invoke(msg);
                if (reply != null && query.stack.isItemEqual(reply)) {
                    List<ChunkPosition> hits = new ArrayList<>();
                    if (ItemStack.areItemStackTagsEqual(query.stack, reply)) {
                        for (Object point : (List<?>) positions.invoke(first))
                            if (point instanceof ChunkPosition) hits.add((ChunkPosition) point);
                    }
                    // Positions are only presence hints. No world access from the channel.
                    query.result = hits;
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                disable(error);
            }
            ctx.fireChannelRead(first);
        }
        ctx.fireChannelRead(msg);
    }
}
