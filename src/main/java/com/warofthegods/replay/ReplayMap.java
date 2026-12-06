package com.warofthegods.replay;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.warofthegods.block.ModBlocks;
import com.warofthegods.web.MapTiles;

/**
 * The map of a replay over time: every version of every chunk the recording wrote, as the web map draws them (see
 * MapTiles). A chunk is a column of blocks from a base up for each of its 256 columns; everything under the base was
 * solid ground nobody could see, and is filled with stone here.
 */
final class ReplayMap {

    private static final class Version {

        final long at;
        final byte[] data;

        Version(long at, byte[] data) {
            this.at = at;
            this.data = data;
        }
    }

    private final Map<Long, List<Version>> chunks = new HashMap<>();
    /** Blocks by the ids the recording gave them, which may differ from this server's for blocks of other mods. */
    private final Block[] blocks = new Block[4096];
    private int minChunkX = Integer.MAX_VALUE, minChunkZ = Integer.MAX_VALUE, maxChunkX = Integer.MIN_VALUE,
        maxChunkZ = Integer.MIN_VALUE;

    ReplayMap(JsonObject header) {
        JsonObject names = header.has("blocks") ? header.getAsJsonObject("blocks") : new JsonObject();
        for (int id = 0; id < blocks.length; id++) {
            Block block = null;
            JsonElement name = names.get(String.valueOf(id));
            if (name != null && (id < ModBlocks.GRAYSTONE_ID || id > ModBlocks.LAST_ID)) {
                block = Block.getBlockFromName(name.getAsString());
            }
            if (block == null) {
                block = ModBlocks.fromStored(id);
            }
            blocks[id] = block == null ? Blocks.stone : block;
        }
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /** Takes in a "chunks" line of the replay. */
    void add(JsonObject line) {
        long at = line.get("at")
            .getAsLong();
        int tx = line.get("tx")
            .getAsInt();
        int tz = line.get("tz")
            .getAsInt();
        Base64.Decoder base64 = Base64.getDecoder();
        for (JsonElement element : line.getAsJsonArray("c")) {
            JsonArray chunk = element.getAsJsonArray();
            int index = chunk.get(0)
                .getAsInt();
            int chunkX = tx * MapTiles.CHUNKS_PER_TILE + index % MapTiles.CHUNKS_PER_TILE;
            int chunkZ = tz * MapTiles.CHUNKS_PER_TILE + index / MapTiles.CHUNKS_PER_TILE;
            byte[] data = base64.decode(
                chunk.get(1)
                    .getAsString());
            chunks.computeIfAbsent(key(chunkX, chunkZ), k -> new ArrayList<>())
                .add(new Version(at, data));
            minChunkX = Math.min(minChunkX, chunkX);
            minChunkZ = Math.min(minChunkZ, chunkZ);
            maxChunkX = Math.max(maxChunkX, chunkX);
            maxChunkZ = Math.max(maxChunkZ, chunkZ);
        }
    }

    boolean isEmpty() {
        return chunks.isEmpty();
    }

    /** Every chunk the recording drew, by key: chunk x in the high half, z in the low. */
    java.util.Set<Long> chunkKeys() {
        return chunks.keySet();
    }

    /** The blocks the map spans, as min x, min z, max x, max z. */
    int[] bounds() {
        if (chunks.isEmpty()) {
            return new int[] { 0, 0, 0, 0 };
        }
        return new int[] { minChunkX * 16, minChunkZ * 16, maxChunkX * 16 + 15, maxChunkZ * 16 + 15 };
    }

    /** The middle of the map, as x, z. */
    int[] center() {
        if (chunks.isEmpty()) {
            return new int[] { 0, 0 };
        }
        return new int[] { (minChunkX + maxChunkX + 1) * 8, (minChunkZ + maxChunkZ + 1) * 8 };
    }

    /**
     * A chunk as it was at a time: its last version by then, or its first one if it had not been drawn yet, so the
     * land is there from the start. Null for a chunk the recording never drew.
     */
    byte[] dataAt(int chunkX, int chunkZ, long ticks) {
        List<Version> versions = chunks.get(key(chunkX, chunkZ));
        if (versions == null) {
            return null;
        }
        byte[] data = versions.get(0).data;
        for (Version version : versions) {
            if (version.at > ticks) {
                break;
            }
            data = version.data;
        }
        return data;
    }

    /** A new chunk holding the blocks of the data, or an empty one for none. */
    Chunk build(World world, int chunkX, int chunkZ, byte[] data) {
        Block[] chunkBlocks = new Block[65536];
        byte[] metadata = new byte[65536];
        if (data != null) {
            int pos = 512;
            for (int index = 0; index < 256; index++) {
                int x = index & 15;
                int z = index >> 4;
                int base = data[index * 2] & 0xFF;
                int count = data[index * 2 + 1] & 0xFF;
                int column = (x * 16 + z) * 256;
                if (count > 0) {
                    for (int y = 0; y < base; y++) {
                        chunkBlocks[column + y] = y == 0 ? Blocks.bedrock : Blocks.stone;
                    }
                }
                for (int y = base; y < base + count && y < 256; y++) {
                    int value = (data[pos] & 0xFF) << 8 | data[pos + 1] & 0xFF;
                    pos += 2;
                    chunkBlocks[column + y] = blocks[value >> 4];
                    metadata[column + y] = (byte) (value & 15);
                }
            }
        }
        Chunk chunk = new Chunk(world, chunkBlocks, metadata, chunkX, chunkZ);
        chunk.generateSkylightMap();
        chunk.isTerrainPopulated = true;
        return chunk;
    }

    /**
     * Changes a loaded chunk of the world from what one version of it holds to another, column by column, setting only
     * the blocks that differ, so buildings rise and fall as they did in the game.
     */
    void change(World world, int chunkX, int chunkZ, byte[] from, byte[] to) {
        int[] fromOffsets = offsets(from);
        int[] toOffsets = offsets(to);
        for (int index = 0; index < 256; index++) {
            if (sameColumn(from, fromOffsets, to, toOffsets, index)) {
                continue;
            }
            int x = chunkX * 16 + (index & 15);
            int z = chunkZ * 16 + (index >> 4);
            int fromBase = from == null ? 0 : from[index * 2] & 0xFF;
            int fromCount = from == null ? 0 : from[index * 2 + 1] & 0xFF;
            int toBase = to == null ? 0 : to[index * 2] & 0xFF;
            int toCount = to == null ? 0 : to[index * 2 + 1] & 0xFF;
            int bottom = Math.max(1, Math.min(fromCount > 0 ? fromBase : 256, toCount > 0 ? toBase : 256));
            int top = Math.min(255, Math.max(fromBase + fromCount, toBase + toCount));
            for (int y = bottom; y < top; y++) {
                Block block;
                int meta = 0;
                if (toCount == 0 || y >= toBase + toCount) {
                    block = Blocks.air;
                } else if (y < toBase) {
                    block = Blocks.stone;
                } else {
                    int pos = toOffsets[index] + (y - toBase) * 2;
                    int value = (to[pos] & 0xFF) << 8 | to[pos + 1] & 0xFF;
                    block = blocks[value >> 4];
                    meta = value & 15;
                }
                if (world.getBlock(x, y, z) != block || world.getBlockMetadata(x, y, z) != meta) {
                    world.setBlock(x, y, z, block, meta, 2);
                }
            }
        }
    }

    /** Where each column's blocks start in a chunk's data. */
    private static int[] offsets(byte[] data) {
        int[] offsets = new int[256];
        if (data == null) {
            return offsets;
        }
        int pos = 512;
        for (int index = 0; index < 256; index++) {
            offsets[index] = pos;
            pos += (data[index * 2 + 1] & 0xFF) * 2;
        }
        return offsets;
    }

    private static boolean sameColumn(byte[] a, int[] aOffsets, byte[] b, int[] bOffsets, int index) {
        if (a == null || b == null) {
            return a == b;
        }
        if (a[index * 2] != b[index * 2] || a[index * 2 + 1] != b[index * 2 + 1]) {
            return false;
        }
        int length = (a[index * 2 + 1] & 0xFF) * 2;
        for (int i = 0; i < length; i++) {
            if (a[aOffsets[index] + i] != b[bOffsets[index] + i]) {
                return false;
            }
        }
        return true;
    }
}
