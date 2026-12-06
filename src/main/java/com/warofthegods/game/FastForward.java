package com.warofthegods.game;

import net.minecraft.server.MinecraftServer;

import com.warofthegods.WarOfTheGods;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Runs the server faster than real time, for simulated games with nobody playing: after each tick it runs more whole
 * ticks straight away (worlds, entities and every tick handler of the mod), as many as the speed asks for, so a game
 * that would take an hour plays out in minutes and is recorded to its replay as usual. It never spends more than most
 * of a tick's 50 milliseconds on it, so the server still answers its console; the speed reached is then lower.
 *
 * <p>
 * For a server nobody plays on. Players online would see everything rush by, and are told so.
 */
public final class FastForward {

    /** Milliseconds of each real tick it may spend on extra ticks. */
    private static final long BUDGET_MS = 45;

    private static int speed = 1;
    private static boolean running;
    /** Ticks run in the last second of real time, to report the speed reached. */
    private static int ticksThisSecond;
    private static long secondStart;
    private static int reached = 1;

    public static int getSpeed() {
        return speed;
    }

    /** Ticks a second of real time were run in the last second, as a multiple of 20. */
    public static int getReached() {
        return reached;
    }

    public static void setSpeed(int newSpeed) {
        speed = Math.max(1, Math.min(100, newSpeed));
        WarOfTheGods.LOG.info("Fast forward at {}x", speed);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || running) {
            return;
        }
        long now = System.currentTimeMillis();
        ticksThisSecond++;
        if (now - secondStart >= 1000) {
            reached = Math.max(1, Math.round(ticksThisSecond / 20f));
            ticksThisSecond = 0;
            secondStart = now;
        }
        if (speed <= 1) {
            return;
        }
        MinecraftServer server = MinecraftServer.getServer();
        long deadline = now + BUDGET_MS;
        running = true;
        try {
            for (int i = 1; i < speed && System.currentTimeMillis() < deadline && server.isServerRunning(); i++) {
                FMLCommonHandler.instance()
                    .onPreServerTick();
                server.updateTimeLightAndEntities();
                FMLCommonHandler.instance()
                    .onPostServerTick();
                ticksThisSecond++;
            }
        } finally {
            running = false;
        }
    }
}
