package com.warofthegods.unit;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.world.IWorldAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

/**
 * The ground as {@link Routes} sees it, one column at a time: the block a unit would stand on, whether it is water, or
 * whether nothing can be stood on there at all. Reading a column means walking down it block by block, so each is read
 * once and remembered between searches. A column is forgotten again, to be read afresh when next needed, as soon as a
 * block in it changes: the world tells every {@link IWorldAccess} of each block set, so a wall going up or a tree
 * felled is seen by the next search that passes there.
 *
 * <p>
 * Buildings are not part of the ground: who may pass a building's footprint depends on the unit, so {@link Routes}
 * lays them over it for each search.
 */
final class Ground implements IWorldAccess {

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

    private static Ground current;

    private final World world;
    private final Map<Long, Columns> chunks = new HashMap<>();
    /** The chunk looked at last, as searches look at many columns of one chunk in a row. */
    private Columns last;

    private Ground(World world) {
        this.world = world;
    }

    /** The ground of the world, remembered from earlier searches while it is the same world. */
    static Ground of(World world) {
        if (current == null || current.world != world) {
            current = new Ground(world);
            world.addWorldAccess(current);
        }
        // A chunk may have been unloaded and loaded again since the last search.
        current.last = null;
        return current;
    }

    /** The columns of one chunk as it was loaded; a chunk loaded again is a new Chunk, and read afresh. */
    private static final class Columns {

        final int chunkX;
        final int chunkZ;
        final Chunk chunk;
        final int[] values = new int[256];

        Columns(int chunkX, int chunkZ, Chunk chunk) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.chunk = chunk;
            Arrays.fill(values, UNREAD);
        }
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    private static int index(int x, int z) {
        return (z & 15) << 4 | (x & 15);
    }

    /**
     * The block a unit stands on at x, z, with {@link #WATER_BIT} set for water; {@link #BLOCKED} where it cannot
     * stand,
     * {@link #UNKNOWN} where the chunk is not loaded.
     */
    int at(int x, int z) {
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        Columns columns = last;
        if (columns == null || columns.chunkX != chunkX || columns.chunkZ != chunkZ) {
            if (!isLoaded(chunkX, chunkZ)) {
                return UNKNOWN;
            }
            columns = columns(chunkX, chunkZ);
            if (columns == null) {
                // The world only tells of changes in chunks that have settled, so the others are read each time.
                return read(world, x, z);
            }
            last = columns;
        } else if (!isLoaded(chunkX, chunkZ)) {
            return UNKNOWN;
        }
        int i = index(x, z);
        int value = columns.values[i];
        if (value == UNREAD) {
            value = read(world, x, z);
            columns.values[i] = value;
        }
        return value;
    }

    private boolean isLoaded(int chunkX, int chunkZ) {
        return !(world instanceof WorldServer)
            || ((WorldServer) world).theChunkProviderServer.chunkExists(chunkX, chunkZ);
    }

    /**
     * The remembered columns of a loaded chunk, started afresh if the chunk was loaded again; null while the chunk has
     * not settled after loading (populated, lit and ticked once), as until then the world tells of no block changes in
     * it.
     */
    private Columns columns(int chunkX, int chunkZ) {
        Chunk chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
        if (!chunk.func_150802_k()) {
            return null;
        }
        long key = key(chunkX, chunkZ);
        Columns columns = chunks.get(key);
        if (columns == null || columns.chunk != chunk) {
            columns = new Columns(chunkX, chunkZ, chunk);
            chunks.put(key, columns);
        }
        return columns;
    }

    /** Forgets the column at x, z, if it was read. */
    private void forget(int x, int z) {
        Columns columns = chunks.get(key(x >> 4, z >> 4));
        if (columns != null) {
            columns.values[index(x, z)] = UNREAD;
        }
    }

    /** Walks down the column at x, z to the block a unit would stand on. */
    static int read(World world, int x, int z) {
        int y = world.getHeightValue(x, z) - 1;
        while (y > 0) {
            Block block = world.getBlock(x, y, z);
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

    // ---------------------------------------------------------------- told of changes by the world

    @Override
    public void markBlockForUpdate(int x, int y, int z) {
        forget(x, z);
    }

    @Override
    public void markBlockRangeForRenderUpdate(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        // Only ever a small area on a server; a big one is let go rather than walked.
        if ((long) (maxX - minX + 1) * (maxZ - minZ + 1) > 4096) {
            chunks.clear();
            last = null;
            return;
        }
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
