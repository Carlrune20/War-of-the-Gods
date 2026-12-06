package com.warofthegods.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.server.MinecraftServer;

import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Where the server's tick time goes, for /rts perf: each part of War of the Gods adds the time it took to its section,
 * and the report gives each as milliseconds a tick on average since the last reset. Timing costs a call to
 * {@link System#nanoTime()} on each side, which is nothing next to the work timed. Only the server thread times.
 */
public final class Perf {

    /** The parts timed. Sections inside another are listed under it, and their time is part of it. */
    public enum Section {

        SERVER_TICK("Whole server tick", 0),
        GAME_WORLD("Game world (blocks, entities, tracking)", 1),
        UNIT_AI("Unit AI", 2, true),
        ROUTES("Long routes, handed to worker threads", 3, true),
        SHORT_PATHS("Short paths (vanilla pathfinder)", 3, true),
        TARGETS("Looking for enemies", 3, true),
        UNITS("Units bookkeeping", 1),
        BUILDINGS("Buildings", 1),
        AI_PLAYERS("Computer players", 1),
        WEB_MAP("Web map and RTS view", 1),
        MOBS("Wild mobs", 1),
        BORDER("Map border", 2),
        WIN("Win conditions", 1),
        REPLAY("Replays, recording and playing", 1);

        final String label;
        final int depth;
        /** Whether how often it ran is worth showing: for work done many times a tick, not once a tick. */
        final boolean countsCalls;

        Section(String label, int depth) {
            this(label, depth, false);
        }

        Section(String label, int depth, boolean countsCalls) {
            this.label = label;
            this.depth = depth;
            this.countsCalls = countsCalls;
        }
    }

    private static final Section[] SECTIONS = Section.values();
    private static final long[] nanos = new long[SECTIONS.length];
    private static final long[] calls = new long[SECTIONS.length];
    private static final long[] started = new long[SECTIONS.length];
    private static long ticks;
    /** Work done on the route search threads, which time it themselves. */
    private static final AtomicLong workerNanos = new AtomicLong();
    private static final AtomicLong workerSearches = new AtomicLong();
    private static final AtomicLong nodes = new AtomicLong();
    private static long turnedDown;
    private static long resetAt = System.nanoTime();

    private Perf() {}

    /** The time now, to hand back to {@link #end} once the work is done. */
    public static long start() {
        return System.nanoTime();
    }

    /** Adds the time since start to the section. */
    public static void end(Section section, long start) {
        nanos[section.ordinal()] += System.nanoTime() - start;
        calls[section.ordinal()]++;
    }

    /** Counts blocks a route search looked at. Safe on any thread. */
    public static void addNodes(int count) {
        nodes.addAndGet(count);
    }

    /** Counts a route search turned down as too many were waiting. */
    public static void addTurnedDown() {
        turnedDown++;
    }

    /** Adds a route search done on a worker thread, and how long it took. Safe on any thread. */
    public static void addWorker(long nanos) {
        workerNanos.addAndGet(nanos);
        workerSearches.incrementAndGet();
    }

    public static void reset() {
        Arrays.fill(nanos, 0);
        Arrays.fill(calls, 0);
        ticks = 0;
        workerNanos.set(0);
        workerSearches.set(0);
        nodes.set(0);
        turnedDown = 0;
        resetAt = System.nanoTime();
    }

    /** The report, one line a section, indented under the section it is part of. */
    public static List<String> report() {
        List<String> lines = new ArrayList<>();
        long perTick = Math.max(1, ticks);
        double seconds = (System.nanoTime() - resetAt) / 1.0E9;
        lines.add(String.format(Locale.ROOT, "Over %d ticks (%.0f s), ms per tick on average:", ticks, seconds));
        for (Section section : SECTIONS) {
            int i = section.ordinal();
            if (calls[i] == 0) {
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (int d = 0; d < section.depth; d++) {
                line.append("  ");
            }
            line.append(String.format(Locale.ROOT, "%s: %.2f ms", section.label, nanos[i] / 1.0E6 / perTick));
            if (section.countsCalls) {
                line.append(String.format(Locale.ROOT, ", %.1f calls/tick", calls[i] / (double) perTick));
            }
            lines.add(line.toString());
        }
        if (workerSearches.get() > 0) {
            lines.add(
                String.format(
                    Locale.ROOT,
                    "Route searches on worker threads, beside the tick: %.2f ms of work per tick, %.2f searches/tick,"
                        + " %.0f blocks searched/tick, %.2f turned down/tick",
                    workerNanos.get() / 1.0E6 / perTick,
                    workerSearches.get() / (double) perTick,
                    nodes.get() / (double) perTick,
                    turnedDown / (double) perTick));
        }
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null) {
            lines.add(
                String.format(
                    Locale.ROOT,
                    "Vanilla's mean tick time, last 100 ticks: %.2f ms",
                    SafeMode.averageMs(server.tickTimeArray)));
        }
        return lines;
    }

    /** Times the whole server tick, and the game world's own tick within it. */
    public static final class Ticks {

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void onServerTickStart(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                started[Section.SERVER_TICK.ordinal()] = System.nanoTime();
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onServerTickEnd(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.END && started[Section.SERVER_TICK.ordinal()] != 0) {
                end(Section.SERVER_TICK, started[Section.SERVER_TICK.ordinal()]);
                ticks++;
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void onWorldTickStart(TickEvent.WorldTickEvent event) {
            if (event.phase == TickEvent.Phase.START && isGameWorld(event)) {
                started[Section.GAME_WORLD.ordinal()] = System.nanoTime();
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onWorldTickEnd(TickEvent.WorldTickEvent event) {
            if (event.phase == TickEvent.Phase.END && isGameWorld(event)
                && started[Section.GAME_WORLD.ordinal()] != 0) {
                end(Section.GAME_WORLD, started[Section.GAME_WORLD.ordinal()]);
            }
        }

        private static boolean isGameWorld(TickEvent.WorldTickEvent event) {
            return !event.world.isRemote && event.world.provider.dimensionId == GameWorld.dimensionId();
        }
    }
}
