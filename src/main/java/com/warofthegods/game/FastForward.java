package com.warofthegods.game;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;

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
 * It also runs the game slower than real time, or holds it still: paused, the server does nothing but run console
 * commands and keep connections alive until it is told to go on, or to step forward some ticks and stop again. That is
 * for a game played by hand from the console, one considered move at a time, however long each takes to decide.
 *
 * <p>
 * For a server nobody plays on. Players online would see everything rush by, and are told so.
 */
public final class FastForward {

    /** Milliseconds of each real tick it may spend on extra ticks. */
    private static final long BUDGET_MS = 45;

    private static int speed = 1;
    /** Below 1, how much slower than real time: 0.1 is a tenth of the speed. */
    private static double slow = 1;
    private static volatile boolean paused;
    /** Ticks still to run before pausing again, while paused. */
    private static int stepTicks;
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
        slow = 1;
        WarOfTheGods.LOG.info("Fast forward at {}x", speed);
    }

    /** Runs the game slower than real time: 0.5 is half as fast, down to 0.05. */
    public static void setSlow(double factor) {
        slow = Math.max(0.05, Math.min(1, factor));
        speed = 1;
        WarOfTheGods.LOG.info("Slow motion at {}x", slow);
    }

    public static double getSlow() {
        return slow;
    }

    public static boolean isPaused() {
        return paused;
    }

    /** Holds the game still, or lets it go on. */
    public static void setPaused(boolean pause) {
        paused = pause;
        stepTicks = 0;
        WarOfTheGods.LOG.info(pause ? "Game paused" : "Game going on");
    }

    /** While paused, runs the game for some ticks and pauses again. */
    public static void step(int ticks) {
        paused = true;
        stepTicks = Math.max(0, ticks);
        WarOfTheGods.LOG.info("Stepping {} ticks", stepTicks);
    }

    /** Ticks still to run before the game is held again. */
    public static int getStepTicks() {
        return stepTicks;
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
        MinecraftServer server = MinecraftServer.getServer();
        if (paused) {
            if (stepTicks > 0) {
                stepTicks--;
                // A step runs as fast as the game was set to go, so thinking between steps is the only pause.
                if (speed > 1) {
                    stepTicks -= extraTicks(server, now, Math.min(speed - 1, stepTicks));
                }
            }
            if (stepTicks == 0) {
                hold(server);
            }
            return;
        }
        if (slow < 1) {
            // Each tick takes longer: a tick's 50 milliseconds become 50 / slow.
            sleep(Math.round(50 / slow) - 50);
            return;
        }
        if (speed <= 1) {
            return;
        }
        extraTicks(server, now, speed - 1);
    }

    /** Runs up to so many game ticks more in this server tick, as many as fit in its time; how many it ran. */
    private int extraTicks(MinecraftServer server, long now, long most) {
        long deadline = now + BUDGET_MS;
        int ran = 0;
        running = true;
        try {
            while (ran < most && System.currentTimeMillis() < deadline && server.isServerRunning()) {
                FMLCommonHandler.instance()
                    .onPreServerTick();
                server.updateTimeLightAndEntities();
                FMLCommonHandler.instance()
                    .onPostServerTick();
                ticksThisSecond++;
                ran++;
            }
        } finally {
            running = false;
        }
        return ran;
    }

    /** Runs nothing but console commands and connections until the game may go on. */
    private static void hold(MinecraftServer server) {
        while (paused && stepTicks == 0 && server.isServerRunning()) {
            if (server instanceof DedicatedServer) {
                ((DedicatedServer) server).executePendingCommands();
            }
            server.func_147137_ag()
                .networkTick();
            sleep(50);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        }
    }
}
