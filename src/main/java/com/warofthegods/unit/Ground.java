package com.warofthegods.unit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLongArray;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.world.IWorldAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.ChunkEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * The ground as {@link Routes} sees it, one column at a time: the block a unit would stand on, whether it is water, or
 * whether nothing can be stood on there at all. Reading a column means walking down it block by block, so each is read
 * once and remembered between searches. A column is forgotten again, to be read afresh when next needed, as soon as a
 * block in it changes: the world tells every {@link IWorldAccess} of each block set, so a wall going up or a tree
 * felled is seen by the next search that passes there.
 *
 * <p>
 * Searches run on worker threads, so the ground keeps its own list of the loaded chunks, kept up to date on the server
 * thread as chunks load and unload, rather than asking the world, which only the server thread may. A column read on a
 * worker is only remembered if it was not forgotten meanwhile: each column's value carries a count of the times it
 * was forgotten, and is stored only if that count is still the one seen before reading.
 *
 * <p>
 * Buildings are not part of the ground: who may pass a building's footprint depends on the unit, so {@link Routes}
 * lays them over it for each search.
 */
public final class Ground implements IWorldAccess {

    /** Nothing can be stood on here: a tree trunk, lava, cactus, or no ground at all. */
    static final int BLOCKED = Integer.MIN_VALUE;
    /** In a chunk that is not loaded, so not known; taken as open ground. */
    static final int UNKNOWN = Integer.MIN_VALUE + 1;
    /** Set on a column's value for water. */
    static final int WATER_BIT = 0x10000;
    /** The block's height in a column's value. */
    static final int HEIGHT_MASK = 0xFFFF;

    /** Not read yet, or forgotten since a block in the column changed. */
    private static final int UNREAD = Integer.MIN_VALUE + 2;
    private static final long LOW_HALF = 0xFFFFFFFFL;

    private static volatile Ground current;

    private final World world;
    private final Map<Long, Columns> chunks = new ConcurrentHashMap<>();

    private Ground(World world) {
        this.world = world;
    }

    /** The ground of the world, remembered from earlier searches while it is the same world. Server thread only. */
    static Ground of(WorldServer world) {
        Ground ground = current;
        if (ground == null || ground.world != world) {
            ground = new Ground(world);
            for (Chunk chunk : world.theChunkProviderServer.loadedChunks) {
                ground.loaded(chunk);
            }
            world.addWorldAccess(ground);
            current = ground;
        }
        return ground;
    }

    /**
     * The columns of one loaded chunk. Each value holds, in its high half, how often the column was forgotten, and in
     * its low half what was read of it, or UNREAD.
     */
    private static final class Columns {

        final Chunk chunk;
        final AtomicLongArray values = new AtomicLongArray(256);

        Columns(Chunk chunk) {
            this.chunk = chunk;
            for (int i = 0; i < 256; i++) {
                values.set(i, UNREAD & LOW_HALF);
            }
        }
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & LOW_HALF);
    }

    private static int index(int x, int z) {
        return (z & 15) << 4 | (x & 15);
    }

    /**
     * The block a unit stands on at x, z, with {@link #WATER_BIT} set for water; {@link #BLOCKED} where it cannot
     * stand,
     * {@link #UNKNOWN} where the chunk is not loaded. Safe on any thread.
     */
    int at(int x, int z) {
        Columns columns = chunks.get(key(x >> 4, z >> 4));
        if (columns == null) {
            return UNKNOWN;
        }
        // The world only tells of changes in chunks that have settled after loading (populated, lit and ticked
        // once), so columns of the others are read each time.
        if (!columns.chunk.func_150802_k()) {
            return read(columns.chunk, x & 15, z & 15);
        }
        int i = index(x, z);
        long seen = columns.values.get(i);
        int value = (int) seen;
        if (value == UNREAD) {
            value = read(columns.chunk, x & 15, z & 15);
            columns.values.compareAndSet(i, seen, (seen & ~LOW_HALF) | (value & LOW_HALF));
        }
        return value;
    }

    /** Forgets the column at x, z, if its chunk is loaded. */
    private void forget(int x, int z) {
        Columns columns = chunks.get(key(x >> 4, z >> 4));
        if (columns == null) {
            return;
        }
        int i = index(x, z);
        while (true) {
            long seen = columns.values.get(i);
            long forgotten = (((seen >>> 32) + 1) << 32) | (UNREAD & LOW_HALF);
            if (columns.values.compareAndSet(i, seen, forgotten)) {
                return;
            }
        }
    }

    /** Walks down the column at x, z within the chunk to the block a unit would stand on. */
    private static int read(Chunk chunk, int x, int z) {
        int y = chunk.getHeightValue(x, z) - 1;
        while (y > 0) {
            Block block = chunk.getBlock(x, y, z);
            Material material = block.getMaterial();
            if (material == Material.leaves || material == Material.air
                || material == Material.plants
                || material == Material.vine
                || material == Material.snow
                || !material.blocksMovement() && !material.isLiquid()) {
                y--;
                continue;
            }
            if (block == Blocks.fence_gate) {
                // The opening of a gate, which opens as the unit comes up to it.
                y--;
                continue;
            }
            if (Trees.isLog(block) || material == Material.lava || material == Material.cactus) {
                return BLOCKED;
            }
            return material.isLiquid() ? (y | WATER_BIT) : y;
        }
        return BLOCKED;
    }

    private void loaded(Chunk chunk) {
        chunks.put(key(chunk.xPosition, chunk.zPosition), new Columns(chunk));
    }

    /** Keeps the list of loaded chunks of the ground being searched up to date. */
    public static final class Events {

        @SubscribeEvent
        public void onChunkLoad(ChunkEvent.Load event) {
            Ground ground = current;
            if (ground != null && event.world == ground.world) {
                ground.loaded(event.getChunk());
            }
        }

        @SubscribeEvent
        public void onChunkUnload(ChunkEvent.Unload event) {
            Ground ground = current;
            if (ground != null && event.world == ground.world) {
                Chunk chunk = event.getChunk();
                ground.chunks.remove(key(chunk.xPosition, chunk.zPosition));
            }
        }
    }

    // ---------------------------------------------------------------- told of changes by the world

    @Override
    public void markBlockForUpdate(int x, int y, int z) {
        forget(x, z);
    }

    @Override
    public void markBlockRangeForRenderUpdate(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                forget(x, z);
            }
        }
    }

    @Override
    public void markBlockForRenderUpdate(int x, int y, int z) {}

    @Override
    public void playSound(String sound, double x, double y, double z, float volume, float pitch) {}

    @Override
    public void playSoundToNearExcept(EntityPlayer player, String sound, double x, double y, double z, float volume,
        float pitch) {}

    @Override
    public void spawnParticle(String particle, double x, double y, double z, double dx, double dy, double dz) {}

    @Override
    public void onEntityCreate(Entity entity) {}

    @Override
    public void onEntityDestroy(Entity entity) {}

    @Override
    public void playRecord(String record, int x, int y, int z) {}

    @Override
    public void broadcastSound(int id, int x, int y, int z, int data) {}

    @Override
    public void playAuxSFX(EntityPlayer player, int id, int x, int y, int z, int data) {}

    @Override
    public void destroyBlockPartially(int breakerId, int x, int y, int z, int progress) {}

    @Override
    public void onStaticEntitiesChanged() {}
}
