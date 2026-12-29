package io.github.gtnhqol.server;

import cpw.mods.fml.common.eventhandler.*;

import io.github.gtnhqol.bridge.SpawnerIndex;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.nbt.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.structure.MapGenStructureData;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.terraingen.PopulateChunkEvent;
import net.minecraftforge.event.world.BlockEvent;

import java.util.*;

/** Per-world provenance wins over a structure's bounds, e.g. a base built in a village. */
public final class ChestOrigin extends WorldSavedData {
    public static final ChestOrigin EVENTS = new ChestOrigin("events");
    private static final String KEY = "gqol_chest_origin";
    private static final String[] FEATURES = {
        "Village",
        "Stronghold",
        "Mineshaft",
        "Temple",
        "Fortress",
        "Monument",
        "EndCity",
        "TFMajorFeature"
    };
    private final Map<String, Boolean> markers = new HashMap<>();
    private final List<MapGenStructureData> sources = new ArrayList<>();
    private final Map<Long, List<int[]>> parts = new HashMap<>();
    private int size = -1;

    public ChestOrigin(String key) {
        super(key);
    }

    private static ChestOrigin of(World w) {
        ChestOrigin data = (ChestOrigin) w.perWorldStorage.loadData(ChestOrigin.class, KEY);
        if (data == null) {
            data = new ChestOrigin(KEY);
            w.perWorldStorage.setData(KEY, data);
        }
        return data;
    }

    private static boolean chest(Block b) {
        return b instanceof BlockChest
                || b != null && b.getClass().getName().startsWith("cpw.mods.ironchest.");
    }

    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    public void readFromNBT(NBTTagCompound tag) {
        markers.clear();
        NBTTagCompound data = tag.getCompoundTag("Origins");
        for (String k : (Set<String>) data.func_150296_c()) markers.put(k, data.getBoolean(k));
    }

    public void writeToNBT(NBTTagCompound tag) {
        NBTTagCompound data = new NBTTagCompound();
        markers.forEach(data::setBoolean);
        tag.setTag("Origins", data);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void placed(BlockEvent.PlaceEvent e) {
        if (e.world.isRemote || e.player instanceof FakePlayer || !chest(e.placedBlock)) return;
        ChestOrigin data = of(e.world);
        data.markers.put(key(e.x, e.y, e.z), true);
        data.markDirty();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void broken(BlockEvent.BreakEvent e) {
        if (e.world.isRemote || !chest(e.block)) return;
        ChestOrigin data = of(e.world);
        if (data.markers.remove(key(e.x, e.y, e.z)) != null) data.markDirty();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void generated(PopulateChunkEvent.Post e) {
        if (!(e.world instanceof WorldServer)) return;
        WorldServer w = (WorldServer) e.world;
        // Structure generation uses an 8-block offset and can spill over the chunk border.
        for (int x = e.chunkX; x <= e.chunkX + 1; x++)
            for (int z = e.chunkZ; z <= e.chunkZ + 1; z++) {
                Chunk c =
                        (Chunk)
                                w.theChunkProviderServer.loadedChunkHashMap.getValueByKey(
                                        ChunkCoordIntPair.chunkXZ2Int(x, z));
                if (c == null) continue;
                for (TileEntity te : (Collection<TileEntity>) c.chunkTileEntityMap.values()) {
                    if (te == null || te.isInvalid() || !chest(te.getBlockType())) continue;
                    int dx = te.xCoord - e.chunkX * 16, dz = te.zCoord - e.chunkZ * 16;
                    if (dx < 8 || dx > 23 || dz < 8 || dz > 23) continue;
                    markGenerated(te);
                }
            }
    }

    public static void markGenerated(TileEntity te) {
        if (te.getWorldObj() == null || te.getWorldObj().isRemote || !chest(te.getBlockType()))
            return;
        ChestOrigin data = of(te.getWorldObj());
        if (data.markers.putIfAbsent(key(te.xCoord, te.yCoord, te.zCoord), false) == null)
            data.markDirty();
    }

    private void index(World world) {
        if (size < 0)
            for (String name : FEATURES) {
                WorldSavedData item =
                        world.perWorldStorage.loadData(MapGenStructureData.class, name);
                if (item instanceof MapGenStructureData) sources.add((MapGenStructureData) item);
            }
        int count = 0;
        for (MapGenStructureData data : sources)
            count += data.func_143041_a().func_150296_c().size();
        if (count == size) return;
        size = count;
        parts.clear();
        for (MapGenStructureData data : sources) index(data.func_143041_a());
    }

    void index(NBTTagCompound list) {
        for (String k : (Set<String>) list.func_150296_c()) {
            NBTTagCompound feature = list.getCompoundTag(k);
            NBTTagList children = feature.getTagList("Children", 10);
            if (children.tagCount() == 0) recordBox(feature.getIntArray("BB"));
            else
                for (int i = 0; i < children.tagCount(); i++)
                    recordBox(children.getCompoundTagAt(i).getIntArray("BB"));
        }
    }

    private void recordBox(int[] b) {
        if (b.length != 6 || b[3] - b[0] > 1024 || b[5] - b[2] > 1024) return;
        for (int x = b[0] >> 4; x <= (b[3] >> 4); x++)
            for (int z = b[2] >> 4; z <= (b[5] >> 4); z++)
                parts.computeIfAbsent(ChunkCoordIntPair.chunkXZ2Int(x, z), k -> new ArrayList<>())
                        .add(b);
    }

    boolean excluded(int x, int y, int z, SpawnerIndex spawners) {
        Boolean placed = markers.get(key(x, y, z));
        if (placed != null) return !placed;
        for (int[] b :
                parts.getOrDefault(
                        ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4), Collections.emptyList()))
            if (x >= b[0] && x <= b[3] && y >= b[1] && y <= b[4] && z >= b[2] && z <= b[5])
                return true;
        return spawners.near(x, y, z);
    }

    static boolean generated(TileEntity te, SpawnerIndex spawners) {
        if (!chest(te.getBlockType())) return false;
        ChestOrigin data = of(te.getWorldObj());
        data.index(te.getWorldObj());
        return data.excluded(te.xCoord, te.yCoord, te.zCoord, spawners);
    }
}
