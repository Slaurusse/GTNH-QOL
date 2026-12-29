package io.github.gtnhqol.bridge;

import net.minecraft.tileentity.TileEntityMobSpawner;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.chunk.Chunk;

import java.util.*;
import java.util.function.BiFunction;

/** Snapshot spawners only in loaded chunks touched by a chest search. */
public final class SpawnerIndex {
    private static final int RADIUS = 6;
    private final Map<Long, List<ChunkPosition>> chunks = new HashMap<>();
    private final BiFunction<Integer, Integer, Chunk> loaded;

    public SpawnerIndex(BiFunction<Integer, Integer, Chunk> loaded) {
        this.loaded = loaded;
    }

    public void clear() {
        chunks.clear();
    }

    private List<ChunkPosition> positions(int cx, int cz) {
        long key = ChunkCoordIntPair.chunkXZ2Int(cx, cz);
        List<ChunkPosition> known = chunks.get(key);
        if (known != null) return known;
        List<ChunkPosition> result = Collections.emptyList();
        Chunk chunk = loaded.apply(cx, cz);
        if (chunk != null) {
            for (Object tile : chunk.chunkTileEntityMap.values()) {
                if (!(tile instanceof TileEntityMobSpawner)) continue;
                TileEntityMobSpawner spawner = (TileEntityMobSpawner) tile;
                if (spawner.isInvalid()) continue;
                if (result.isEmpty()) result = new ArrayList<>();
                result.add(new ChunkPosition(spawner.xCoord, spawner.yCoord, spawner.zCoord));
            }
        }
        chunks.put(key, result);
        return result;
    }

    public boolean near(int x, int y, int z) {
        for (int cx = (x - RADIUS) >> 4; cx <= (x + RADIUS) >> 4; cx++)
            for (int cz = (z - RADIUS) >> 4; cz <= (z + RADIUS) >> 4; cz++)
                for (ChunkPosition p : positions(cx, cz)) {
                    int dx = p.chunkPosX - x, dy = p.chunkPosY - y, dz = p.chunkPosZ - z;
                    if (dx * dx + dy * dy + dz * dz <= RADIUS * RADIUS) return true;
                }
        return false;
    }
}
