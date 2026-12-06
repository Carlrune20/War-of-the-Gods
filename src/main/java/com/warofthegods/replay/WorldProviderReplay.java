package com.warofthegods.replay;

import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManagerHell;
import net.minecraft.world.chunk.IChunkProvider;

import com.warofthegods.world.BiomeWilderness;

/**
 * The dimension replays are watched in: a world rebuilt from the replay's map, kept in a save folder of its own that
 * is thrown away each time a replay starts. Clients are told it is an overworld-type dimension, as for the game map.
 * The sun stands still: at noon, or at midnight for a game on Forinthry, where it is always night.
 */
public class WorldProviderReplay extends WorldProvider {

    /** Where in the world folder the map being watched is rebuilt; only scratch, never where replays are kept. */
    static final String SAVE_FOLDER = "replay-map";
    /** What older versions called that folder. */
    static final String OLD_SAVE_FOLDER = "warofthegods-replay";
    private static final long NOON = 6000;
    private static final long MIDNIGHT = 18000;

    private boolean wild;

    @Override
    protected void registerWorldChunkManager() {
        ReplayPlayer session = ReplayPlayer.get();
        wild = session != null && session.isWilderness() && BiomeWilderness.get() != null;
        worldChunkMgr = new WorldChunkManagerHell(wild ? BiomeWilderness.get() : BiomeGenBase.plains, 0.5F);
    }

    @Override
    public IChunkProvider createChunkGenerator() {
        return new ChunkProviderReplay(worldObj);
    }

    @Override
    public long getWorldTime() {
        return wild ? MIDNIGHT : NOON;
    }

    @Override
    public float calculateCelestialAngle(long time, float partialTicks) {
        return super.calculateCelestialAngle(wild ? MIDNIGHT : NOON, 0);
    }

    @Override
    public String getSaveFolder() {
        return SAVE_FOLDER;
    }

    @Override
    public String getDimensionName() {
        return "War of the Gods replay";
    }

    @Override
    public void updateWeather() {
        worldObj.prevRainingStrength = 0;
        worldObj.rainingStrength = 0;
        worldObj.prevThunderingStrength = 0;
        worldObj.thunderingStrength = 0;
    }

    /**
     * While a replay plays, the land round where watchers start stays loaded, as an overworld's spawn does, so the
     * world is not emptied between one watcher leaving and the next coming, nor with nobody watching from the
     * console. With no replay every chunk unloads once nobody is there, leaving an empty world.
     */
    @Override
    public boolean canRespawnHere() {
        return ReplayPlayer.get() != null;
    }

    @Override
    public ChunkCoordinates getSpawnPoint() {
        ReplayPlayer session = ReplayPlayer.get();
        int[] focus = session == null ? new int[] { 0, 0 } : session.focus();
        return new ChunkCoordinates(focus[0], 100, focus[1]);
    }
}
