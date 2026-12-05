package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Team;
import com.warofthegods.game.WallLine;
import com.warofthegods.world.GameWorld;
import com.warofthegods.world.Misthalin;

/**
 * Long-range paths across the map. Minecraft's own pathfinder only looks a few dozen blocks ahead, so a unit sent
 * across the map plans its whole way here first, over the ground surface block by block: around lakes, hills too
 * steep to climb, tree trunks and buildings. It then walks the route as a few waypoints, with the vanilla
 * pathfinder doing each short stretch. Chunks nobody has loaded are taken as open ground, and the route is planned
 * again once the unit gets there.
 *
 * <p>
 * Units would rather not swim: a way that goes through water is given up for one over a bridge, the river's own
 * bridges or those workers built, as long as going round by the bridge is not too far out of the way.
 *
 * <p>
 * A unit that may break through walls is routed through an enemy wall only when no way round it, through a gap or
 * one of its own gates, is found within {@link #BREACH_DETOUR} blocks further; its route then ends at the wall, which
 * it knocks down before going on.
 *
 * <p>
 * Searches run on worker threads, so they cost the server thread next to nothing: a unit asks for a route with
 * {@link #request}, which takes a snapshot of what the search needs to know of the game on the server thread, and
 * heads straight for its goal until the route is ready, usually a tick or two later. The ground itself is read from
 * {@link Ground}, which the workers may read at the same time as the world changes.
 */
public final class Routes {

    /** Most blocks one search may look at. */
    private static final int MAX_NODES = 40000;
    /** Threads searching: one, or two where the machine has cores to spare beside the server thread. */
    private static final int WORKERS = Math.max(
        1,
        Math.min(
            2,
            Runtime.getRuntime()
                .availableProcessors() - 1));
    /** How far apart waypoints may be. */
    private static final int WAYPOINT_SPACING = 16;
    /** Blocks around the straight line from start to goal a search may stray into. */
    private static final int MARGIN = 48;
    /** What a step through water costs, against 1 for a step on level ground. */
    private static final double WATER_COST = 6;
    /** Blocks further a unit will walk to cross by a bridge, for each block of water it would otherwise swim. */
    private static final double DETOUR_PER_WATER = 25;
    /** Fewest blocks of water on a way before a bridge is looked for. */
    private static final int MIN_WATER = 2;
    /** Blocks further a unit that may break through walls will walk round an enemy wall rather than through it. */
    private static final int BREACH_DETOUR = 64;
    /** What a step onto a block of enemy wall costs, so that going through a piece costs about the detour. */
    private static final double WALL_COST = (double) BREACH_DETOUR / WallLine.SIZE;
    /** Set on a height for a block of enemy wall a unit may break through. */
    private static final int WALL_BIT = 0x20000;

    private static final int BLOCKED = Ground.BLOCKED;
    private static final int UNKNOWN = Ground.UNKNOWN;
    private static final int[][] STEPS = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 }, { 1, 1 }, { 1, -1 }, { -1, 1 },
        { -1, -1 } };

    /** Most searches waiting or running at once; past that a unit is turned down, and asks again later. */
    private static final int MOST_PENDING = 32;
    private static final AtomicInteger pending = new AtomicInteger();

    private static final ExecutorService POOL = Executors.newFixedThreadPool(WORKERS, task -> {
        Thread thread = new Thread(task, "War of the Gods routes");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    private Routes() {}

    /**
     * Waypoints from x0, z0 to x1, z1 (the goal last), as {x, z} block centres, for a unit of no team, which goes
     * through no gates; null when no way was found. Searched there and then, on the server thread.
     */
    public static List<double[]> find(WorldServer world, Game game, double fromX, double fromZ, double toX,
        double toZ) {
        Route route = search(Snapshot.take(world, game, null, false), fromX, fromZ, toX, toZ);
        return route == null ? null : route.waypoints;
    }

    /** A route planned: its waypoints, and the enemy wall it ends at, to break through, by building id; 0 for none. */
    public static final class Route {

        public final List<double[]> waypoints;
        public final int breach;

        Route(List<double[]> waypoints, int breach) {
            this.waypoints = waypoints;
            this.breach = breach;
        }
    }

    /** A route asked for, being searched on a worker thread until it is done. */
    public static final class Request {

        /** Where the route was asked to go. */
        public final double toX;
        public final double toZ;
        private volatile boolean done;
        private volatile Route route;

        Request(double toX, double toZ) {
            this.toX = toX;
            this.toZ = toZ;
        }

        /** Whether the search has finished, found a way or not. */
        public boolean isDone() {
            return done;
        }

        /** The route found, once done; null when no way was found. */
        public Route getRoute() {
            return route;
        }

        /** Whether it was asked for a route to within a few blocks of x, z. */
        public boolean leadsTo(double x, double z) {
            return Math.abs(toX - x) <= 3 && Math.abs(toZ - z) <= 3;
        }
    }

    /**
     * Asks for a route for a unit of a team, which may go through the gates of its own team and its allies; with
     * breach, one that may end at an enemy wall to break through where going round it is too far or there is no way
     * round. Server thread only; the search itself runs on a worker thread.
     */
    public static Request request(World world, Game game, String team, boolean breach, double fromX, double fromZ,
        double toX, double toZ) {
        long start = Perf.start();
        Request request = new Request(toX, toZ);
        if (!(world instanceof WorldServer) || pending.get() >= MOST_PENDING) {
            // As if no way was found: the unit heads straight for its goal, and asks again next time it looks.
            Perf.addTurnedDown();
            request.done = true;
            return request;
        }
        Snapshot snapshot = Snapshot.take((WorldServer) world, game, team, breach);
        pending.incrementAndGet();
        POOL.execute(() -> {
            long began = System.nanoTime();
            try {
                request.route = search(snapshot, fromX, fromZ, toX, toZ);
            } catch (RuntimeException e) {
                WarOfTheGods.LOG.warn("A route search failed", e);
            } finally {
                request.done = true;
                pending.decrementAndGet();
                Perf.addWorker(System.nanoTime() - began);
            }
        });
        Perf.end(Perf.Section.ROUTES, start);
        return request;
    }

    /**
     * What a search may know of the game, taken on the server thread for a search on a worker: the ground, the map's
     * bounds, the buildings that may stand in the unit's way, and the ways across water by bridge.
     */
    private static final class Snapshot {

        final Ground ground;
        final int minX;
        final int minZ;
        final int maxX;
        final int maxZ;
        final List<Obstacle> obstacles = new ArrayList<>();
        final List<Crossing> crossings;

        private Snapshot(Ground ground, Game game) {
            this.ground = ground;
            minX = game.getMinX();
            minZ = game.getMinZ();
            maxX = game.getMaxX();
            maxZ = game.getMaxZ();
            crossings = crossings(game);
        }

        static Snapshot take(WorldServer world, Game game, String team, boolean breach) {
            Snapshot snapshot = new Snapshot(Ground.of(world), game);
            Team own = team == null ? null : game.getTeam(team);
            for (Building building : game.getBuildings()) {
                if (blocksTeam(game, own, building)) {
                    boolean breakable = breach && building.type.isWall() && isEnemy(game, own, building);
                    snapshot.obstacles.add(new Obstacle(building, breakable));
                }
            }
            return snapshot;
        }
    }

    /** A building that may stand in a unit's way; a breakable one is an enemy wall the unit may break through. */
    private static final class Obstacle {

        final Building building;
        final boolean breakable;

        Obstacle(Building building, boolean breakable) {
            this.building = building;
            this.breakable = breakable;
        }
    }

    /** The route from one point to another, over a bridge if that saves swimming; null when no way was found. */
    private static Route search(Snapshot snapshot, double fromX, double fromZ, double toX, double toZ) {
        Path direct = new Search(snapshot, true, floor(fromX), floor(fromZ), floor(toX), floor(toZ)).run();
        if (direct == null) {
            return null;
        }
        // A way that ends at a wall to break is taken as it is.
        if (direct.water >= MIN_WATER && direct.breach == 0) {
            List<double[]> over = overBridge(snapshot, fromX, fromZ, toX, toZ, direct);
            if (over != null) {
                return new Route(over, 0);
            }
        }
        return new Route(direct.waypoints, direct.breach);
    }

    /**
     * Whether a building may stand in the way of a unit of a team: not a gate of its own team or an ally, which lets
     * it through its opening; never a bridge, which anyone walks over; and not one not yet shown in the world.
     */
    private static boolean blocksTeam(Game game, Team own, Building building) {
        if (building.type == BuildingType.BRIDGE || building.getShown() == null) {
            return false;
        }
        Team owner = game.getTeam(building.team);
        return building.type != BuildingType.GATE || own == null || owner == null || game.areEnemies(own, owner);
    }

    /**
     * Whether a building that may stand in a unit's way does on its way from one point to another: not when the unit
     * starts or ends on its footprint, as one sent into a farm may go in.
     */
    private static boolean isInWay(Building building, double fromX, double fromZ, double toX, double toZ) {
        return !building.covers(fromX, fromZ, 0) && !building.covers(toX, toZ, 0);
    }

    /** Whether the building belongs to an enemy of the team; false for no team or a building of no team. */
    private static boolean isEnemy(Game game, Team own, Building building) {
        Team owner = game.getTeam(building.team);
        return own != null && owner != null && game.areEnemies(own, owner);
    }

    /**
     * Whether a building laid out after the one with id since stands across what is left of a route, from x, z on
     * through its waypoints: walking on, the unit would come up against it, so it plans its way again instead.
     */
    public static boolean isCut(Game game, String team, double x, double z, List<double[]> waypoints, int since) {
        if (waypoints.isEmpty() || game.getLastBuildingId() <= since) {
            return false;
        }
        Team own = team == null ? null : game.getTeam(team);
        double[] goal = waypoints.get(waypoints.size() - 1);
        for (Building building : game.getBuildings()) {
            if (building.id <= since || !blocksTeam(game, own, building)
                || !isInWay(building, x, z, goal[0], goal[1])) {
                continue;
            }
            double fromX = x;
            double fromZ = z;
            for (double[] point : waypoints) {
                if (crosses(building, fromX, fromZ, point[0], point[1])) {
                    return true;
                }
                fromX = point[0];
                fromZ = point[1];
            }
        }
        return false;
    }

    /** Whether the straight line between two points passes over the building's footprint, or a block either side. */
    private static boolean crosses(Building building, double x0, double z0, double x1, double z1) {
        if (!building.overlaps(
            floor(Math.min(x0, x1)),
            floor(Math.min(z0, z1)),
            floor(Math.abs(x1 - x0)) + 1,
            floor(Math.abs(z1 - z0)) + 1,
            1)) {
            return false;
        }
        int steps = (int) Math.ceil(Math.hypot(x1 - x0, z1 - z0) * 2);
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0 : i / (double) steps;
            if (building.covers(x0 + (x1 - x0) * t, z0 + (z1 - z0) * t, 1)) {
                return true;
            }
        }
        return false;
    }

    /** One way across water on a bridge: where it is stepped onto, where off, and how far it is between. */
    private static final class Crossing {

        final double x1;
        final double z1;
        final double x2;
        final double z2;

        Crossing(double x1, double z1, double x2, double z2) {
            this.x1 = x1;
            this.z1 = z1;
            this.x2 = x2;
            this.z2 = z2;
        }

        double length() {
            return Math.hypot(x2 - x1, z2 - z1);
        }
    }

    /**
     * The way over the bridge that saves the most swimming, if going round by it is worth it: waypoints to the near
     * end, across, and on to the goal. Null when no bridge is near enough or no way to one is found.
     */
    private static List<double[]> overBridge(Snapshot snapshot, double fromX, double fromZ, double toX, double toZ,
        Path direct) {
        double allowed = direct.length + direct.water * DETOUR_PER_WATER;
        Crossing best = null;
        boolean bestReversed = false;
        double bestEstimate = allowed;
        for (Crossing crossing : snapshot.crossings) {
            for (int way = 0; way < 2; way++) {
                boolean reversed = way == 1;
                double onX = reversed ? crossing.x2 : crossing.x1;
                double onZ = reversed ? crossing.z2 : crossing.z1;
                double offX = reversed ? crossing.x1 : crossing.x2;
                double offZ = reversed ? crossing.z1 : crossing.z2;
                double estimate = Math.hypot(onX - fromX, onZ - fromZ) + crossing.length()
                    + Math.hypot(toX - offX, toZ - offZ);
                if (estimate < bestEstimate) {
                    best = crossing;
                    bestReversed = reversed;
                    bestEstimate = estimate;
                }
            }
        }
        if (best == null) {
            return null;
        }
        double onX = bestReversed ? best.x2 : best.x1;
        double onZ = bestReversed ? best.z2 : best.z1;
        double offX = bestReversed ? best.x1 : best.x2;
        double offZ = bestReversed ? best.z1 : best.z2;
        Path to = new Search(snapshot, false, floor(fromX), floor(fromZ), floor(onX), floor(onZ)).run();
        if (to == null || to.length + best.length() > allowed) {
            return null;
        }
        Path from = new Search(snapshot, false, floor(offX), floor(offZ), floor(toX), floor(toZ)).run();
        if (from == null || to.length + best.length() + from.length > allowed
            || to.water + from.water >= direct.water) {
            return null;
        }
        List<double[]> points = new ArrayList<>(to.waypoints);
        // Straight across the deck, from one end to the other.
        points.add(new double[] { offX, offZ });
        points.addAll(from.waypoints);
        return points;
    }

    /**
     * Every way across the river's bridges and the bridges workers built, each end a step off the deck on the middle
     * line.
     */
    private static List<Crossing> crossings(Game game) {
        List<Crossing> crossings = new ArrayList<>();
        Misthalin layout = GameWorld.layout(game);
        if (layout != null) {
            for (Misthalin.Bridge bridge : layout.getBridges()) {
                crossings.add(across(bridge.minX, bridge.minZ, bridge.sizeX, bridge.sizeZ));
            }
        }
        // Built pieces of bridge in a row make one bridge.
        List<Building> pieces = new ArrayList<>();
        for (Building building : game.getBuildings()) {
            if (building.type == BuildingType.BRIDGE && building.isComplete()) {
                pieces.add(building);
            }
        }
        pieces.sort(
            Comparator.comparingInt((Building piece) -> piece.rotation & 1)
                .thenComparingInt(piece -> (piece.rotation & 1) == 0 ? piece.minZ : piece.minX)
                .thenComparingInt(piece -> (piece.rotation & 1) == 0 ? piece.minX : piece.minZ));
        Building first = null;
        Building last = null;
        for (Building piece : pieces) {
            boolean joins = last != null && (last.rotation & 1) == (piece.rotation & 1)
                && ((piece.rotation & 1) == 0 ? last.minZ == piece.minZ && last.minX + 1 == piece.minX
                    : last.minX == piece.minX && last.minZ + 1 == piece.minZ);
            if (!joins) {
                if (first != null) {
                    crossings.add(run(first, last));
                }
                first = piece;
            }
            last = piece;
        }
        if (first != null) {
            crossings.add(run(first, last));
        }
        return crossings;
    }

    /** The way along a footprint's longer side, from a step off one end to a step off the other. */
    private static Crossing across(int minX, int minZ, int sizeX, int sizeZ) {
        double centerX = minX + sizeX / 2.0;
        double centerZ = minZ + sizeZ / 2.0;
        if (sizeX >= sizeZ) {
            return new Crossing(minX - 0.5, centerZ, minX + sizeX + 0.5, centerZ);
        }
        return new Crossing(centerX, minZ - 0.5, centerX, minZ + sizeZ + 0.5);
    }

    /** The way along a row of bridge pieces, from first to last. */
    private static Crossing run(Building first, Building last) {
        int minX = Math.min(first.minX, last.minX);
        int minZ = Math.min(first.minZ, last.minZ);
        int maxX = Math.max(first.getMaxX(), last.getMaxX());
        int maxZ = Math.max(first.getMaxZ(), last.getMaxZ());
        // A single piece runs across its width, the way its deck goes.
        if ((first.rotation & 1) == 0) {
            double centerZ = minZ + (maxZ - minZ + 1) / 2.0;
            return new Crossing(minX - 0.5, centerZ, maxX + 1.5, centerZ);
        }
        double centerX = minX + (maxX - minX + 1) / 2.0;
        return new Crossing(centerX, minZ - 0.5, centerX, maxZ + 1.5);
    }

    /**
     * A way found: its waypoints, how long it is, how many of its blocks are water, and the enemy wall it ends at to
     * break through, by building id, or 0.
     */
    private static final class Path {

        final List<double[]> waypoints;
        final double length;
        final int water;
        final int breach;

        Path(List<double[]> waypoints, double length, int water, int breach) {
            this.waypoints = waypoints;
            this.length = length;
            this.water = water;
            this.breach = breach;
        }
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    /**
     * The working memory of searches, kept from one to the next so that a search does not ask for megabytes afresh:
     * for each block a search has touched, the cheapest way found to it so far, the step that came to it, and whether
     * a building stands on it; and the open list, a binary heap of blocks to look at by their estimated total cost.
     * Blocks are kept in a hash table by their x, z, in slots marked with the search that last used them, so nothing
     * needs clearing between searches and the memory stays the same size however big the map is.
     */
    private static final class Memory {

        /** Slots in the table: room for {@link #MAX_NODES} blocks looked at with all their neighbours. */
        private static final int SLOTS = 1 << 18;
        private static final int MASK = SLOTS - 1;
        /** Most blocks a search may touch before the table is too full to work well. */
        private static final int MOST_TOUCHED = SLOTS / 4 * 3;

        private final long[] keys = new long[SLOTS];
        private final int[] usedBy = new int[SLOTS];
        final float[] cost = new float[SLOTS];
        final byte[] cameBy = new byte[SLOTS];
        final byte[] cover = new byte[SLOTS];
        private int search;
        private int touched;

        private int[] heap = new int[4096];
        private float[] heapTotal = new float[4096];
        private float[] heapCost = new float[4096];
        int heapSize;
        /** The cost so far of the block {@link #poll} last took off the heap. */
        float polledCost;

        /** Starts a new search. */
        void begin() {
            if (++search == 0) {
                Arrays.fill(usedBy, 0);
                search = 1;
            }
            touched = 0;
            heapSize = 0;
        }

        /** Whether the table is too full for the search to go on. */
        boolean isFull() {
            return touched >= MOST_TOUCHED;
        }

        static long key(int x, int z) {
            return ((long) x << 32) | (z & 0xFFFFFFFFL);
        }

        static int x(long key) {
            return (int) (key >> 32);
        }

        static int z(long key) {
            return (int) key;
        }

        long keyAt(int slot) {
            return keys[slot];
        }

        /** The slot of the block in this search, or -1 if this search has not touched it. */
        int find(long key) {
            int slot = hash(key);
            while (usedBy[slot] == search) {
                if (keys[slot] == key) {
                    return slot;
                }
                slot = (slot + 1) & MASK;
            }
            return -1;
        }

        /** The slot of the block in this search, taking one for it, not reached and uncovered, if it has none. */
        int touch(long key) {
            int slot = hash(key);
            while (usedBy[slot] == search) {
                if (keys[slot] == key) {
                    return slot;
                }
                slot = (slot + 1) & MASK;
            }
            usedBy[slot] = search;
            keys[slot] = key;
            cost[slot] = Float.POSITIVE_INFINITY;
            cameBy[slot] = NO_STEP;
            cover[slot] = 0;
            touched++;
            return slot;
        }

        private static int hash(long key) {
            long h = key * 0x9E3779B97F4A7C15L;
            return (int) (h >>> 40) & MASK;
        }

        void push(int slot, float total, float costSoFar) {
            if (heapSize == heap.length) {
                heap = Arrays.copyOf(heap, heapSize * 2);
                heapTotal = Arrays.copyOf(heapTotal, heapSize * 2);
                heapCost = Arrays.copyOf(heapCost, heapSize * 2);
            }
            int at = heapSize++;
            while (at > 0) {
                int parent = (at - 1) >> 1;
                if (heapTotal[parent] <= total) {
                    break;
                }
                move(parent, at);
                at = parent;
            }
            heap[at] = slot;
            heapTotal[at] = total;
            heapCost[at] = costSoFar;
        }

        /** Takes the block with the lowest estimated total off the heap; its cost so far is left in polledCost. */
        int poll() {
            int top = heap[0];
            polledCost = heapCost[0];
            heapSize--;
            int lastSlot = heap[heapSize];
            float lastTotal = heapTotal[heapSize];
            float lastCost = heapCost[heapSize];
            int at = 0;
            while (true) {
                int child = at * 2 + 1;
                if (child >= heapSize) {
                    break;
                }
                if (child + 1 < heapSize && heapTotal[child + 1] < heapTotal[child]) {
                    child++;
                }
                if (heapTotal[child] >= lastTotal) {
                    break;
                }
                move(child, at);
                at = child;
            }
            heap[at] = lastSlot;
            heapTotal[at] = lastTotal;
            heapCost[at] = lastCost;
            return top;
        }

        private void move(int from, int to) {
            heap[to] = heap[from];
            heapTotal[to] = heapTotal[from];
            heapCost[to] = heapCost[from];
        }
    }

    /** Each worker thread's own working memory, and the server thread's for /rts route. */
    private static final ThreadLocal<Memory> MEMORY = ThreadLocal.withInitial(Memory::new);

    /** No step came to the block: it is where the search started, or was not reached. */
    private static final byte NO_STEP = -1;
    /** On a block's cover: a building stands there that the unit cannot pass. */
    private static final byte COVER_BUILDING = 1;
    /** On a block's cover: an enemy wall stands there that the unit may break through. */
    private static final byte COVER_WALL = 2;

    private static final class Search {

        final Ground ground;
        final Memory memory = MEMORY.get();
        final int startX;
        final int startZ;
        final int goalX;
        final int goalZ;
        final int minX;
        final int minZ;
        final int maxX;
        final int maxZ;
        /** Enemy walls and gates the unit may break through, when it may. */
        final List<Building> walls = new ArrayList<>();

        /** A search from start to goal; with breach, one that may go through enemy walls the unit may break. */
        Search(Snapshot snapshot, boolean breach, int startX, int startZ, int goalX, int goalZ) {
            this.ground = snapshot.ground;
            this.startX = startX;
            this.startZ = startZ;
            this.goalX = goalX;
            this.goalZ = goalZ;
            minX = Math.max(snapshot.minX, Math.min(startX, goalX) - MARGIN);
            maxX = Math.min(snapshot.maxX, Math.max(startX, goalX) + MARGIN);
            minZ = Math.max(snapshot.minZ, Math.min(startZ, goalZ) - MARGIN);
            maxZ = Math.min(snapshot.maxZ, Math.max(startZ, goalZ) + MARGIN);
            memory.begin();
            for (Obstacle obstacle : snapshot.obstacles) {
                Building building = obstacle.building;
                if (!building.overlaps(minX, minZ, maxX - minX + 1, maxZ - minZ + 1, 0)
                    || !isInWay(building, startX + 0.5, startZ + 0.5, goalX + 0.5, goalZ + 0.5)) {
                    continue;
                }
                boolean breakable = breach && obstacle.breakable;
                if (breakable) {
                    walls.add(building);
                }
                cover(building, breakable ? COVER_WALL : COVER_BUILDING);
            }
        }

        /** Marks the blocks of the building's footprint inside the searched area; a building outranks a wall. */
        void cover(Building building, byte what) {
            int x0 = Math.max(minX, building.minX);
            int x1 = Math.min(maxX, building.minX + building.sizeX - 1);
            int z0 = Math.max(minZ, building.minZ);
            int z1 = Math.min(maxZ, building.minZ + building.sizeZ - 1);
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    int slot = memory.touch(Memory.key(x, z));
                    if (memory.cover[slot] != COVER_BUILDING) {
                        memory.cover[slot] = what;
                    }
                }
            }
        }

        Path run() {
            int start = memory.touch(Memory.key(startX, startZ));
            memory.cost[start] = 0;
            memory.push(start, (float) estimate(startX, startZ), 0);
            int visited = 0;
            while (memory.heapSize > 0 && visited < MAX_NODES && !memory.isFull()) {
                int node = memory.poll();
                float nodeCost = memory.polledCost;
                if (nodeCost > memory.cost[node]) {
                    continue;
                }
                visited++;
                long nodeKey = memory.keyAt(node);
                int nodeX = Memory.x(nodeKey);
                int nodeZ = Memory.z(nodeKey);
                if (nodeX == goalX && nodeZ == goalZ) {
                    Perf.addNodes(visited);
                    return path(node);
                }
                int height = height(nodeX, nodeZ);
                for (byte step = 0; step < STEPS.length; step++) {
                    int x = nodeX + STEPS[step][0];
                    int z = nodeZ + STEPS[step][1];
                    if (x < minX || x > maxX || z < minZ || z > maxZ) {
                        continue;
                    }
                    double cost = stepCost(height, x, z);
                    if (cost < 0) {
                        continue;
                    }
                    if (STEPS[step][0] != 0 && STEPS[step][1] != 0) {
                        // No cutting corners past something in the way.
                        if (stepCost(height, nodeX + STEPS[step][0], nodeZ) < 0
                            || stepCost(height, nodeX, nodeZ + STEPS[step][1]) < 0) {
                            continue;
                        }
                        cost *= 1.4142;
                    }
                    int next = memory.touch(Memory.key(x, z));
                    float total = (float) (nodeCost + cost);
                    if (total < memory.cost[next]) {
                        memory.cost[next] = total;
                        memory.cameBy[next] = step;
                        memory.push(next, (float) (total + estimate(x, z)), total);
                    }
                }
            }
            Perf.addNodes(visited);
            return null;
        }

        double estimate(int x, int z) {
            int dx = Math.abs(goalX - x);
            int dz = Math.abs(goalZ - z);
            return Math.max(dx, dz) + 0.4142 * Math.min(dx, dz);
        }

        /** What one step from a block at the given height to x, z costs; negative when it cannot be taken. */
        double stepCost(int fromHeight, int x, int z) {
            int height = height(x, z);
            if (height == BLOCKED) {
                return -1;
            }
            if (height == UNKNOWN || fromHeight == UNKNOWN) {
                return 1.2;
            }
            // Into a wall to be broken it costs what going round would, and the rubble is left level.
            if ((height & WALL_BIT) != 0) {
                return WALL_COST;
            }
            if ((fromHeight & WALL_BIT) != 0) {
                return 1;
            }
            int climb = (height & Ground.HEIGHT_MASK) - (fromHeight & Ground.HEIGHT_MASK);
            if (climb > 1) {
                return -1;
            }
            // Dropping more than three blocks hurts; going round is better.
            if (climb < -3) {
                return -1;
            }
            boolean water = (height & Ground.WATER_BIT) != 0;
            return water ? WATER_COST : climb != 0 ? 1.5 : 1;
        }

        /**
         * The block a unit stands on at x, z, with bit 16 set for water and bit 17 for enemy wall it may break
         * through; BLOCKED for a tree trunk, lava or a building, UNKNOWN where the chunk is not loaded.
         */
        int height(int x, int z) {
            int value = ground.at(x, z);
            if (value == UNKNOWN) {
                return UNKNOWN;
            }
            int slot = memory.find(Memory.key(x, z));
            if (slot >= 0) {
                byte cover = memory.cover[slot];
                if (cover == COVER_BUILDING) {
                    return BLOCKED;
                }
                if (cover == COVER_WALL) {
                    return WALL_BIT;
                }
            }
            return value;
        }

        /** The enemy wall to break through at x, z, or null. */
        Building wallAt(int x, int z) {
            for (Building wall : walls) {
                if (wall.covers(x + 0.5, z + 0.5, 0)) {
                    return wall;
                }
            }
            return null;
        }

        boolean isWall(int x, int z) {
            int height = height(x, z);
            return height != BLOCKED && height != UNKNOWN && (height & WALL_BIT) != 0;
        }

        boolean isWater(int x, int z) {
            int height = height(x, z);
            return height != BLOCKED && height != UNKNOWN && (height & Ground.WATER_BIT) != 0;
        }

        /**
         * The route back from the goal, thinned out to waypoints the unit can walk between in a straight line, with
         * how long it is and how much of it is water. A route through an enemy wall stops short of it.
         */
        Path path(int goal) {
            List<int[]> path = new ArrayList<>();
            int at = goal;
            while (true) {
                long key = memory.keyAt(at);
                int x = Memory.x(key);
                int z = Memory.z(key);
                path.add(new int[] { x, z });
                byte step = memory.cameBy[at];
                if (step == NO_STEP) {
                    break;
                }
                at = memory.find(Memory.key(x - STEPS[step][0], z - STEPS[step][1]));
            }
            Collections.reverse(path);
            int breach = 0;
            for (int i = 0; i < path.size(); i++) {
                int x = path.get(i)[0];
                int z = path.get(i)[1];
                if (isWall(x, z)) {
                    breach = wallAt(x, z).id;
                    path = new ArrayList<>(path.subList(0, Math.max(1, i)));
                    break;
                }
            }
            double length = 0;
            int water = 0;
            for (int i = 0; i < path.size(); i++) {
                if (i > 0) {
                    length += distance(path.get(i - 1), path.get(i));
                }
                if (isWater(path.get(i)[0], path.get(i)[1])) {
                    water++;
                }
            }
            return new Path(waypoints(path), length, water, breach);
        }

        List<double[]> waypoints(List<int[]> path) {
            List<double[]> points = new ArrayList<>();
            int anchor = 0;
            while (anchor < path.size() - 1) {
                int next = anchor + 1;
                for (int i = anchor + 2; i < path.size() && i - anchor <= WAYPOINT_SPACING * 2; i++) {
                    if (distance(path.get(anchor), path.get(i)) > WAYPOINT_SPACING
                        || !straight(path.get(anchor), path.get(i))) {
                        break;
                    }
                    next = i;
                }
                points.add(new double[] { path.get(next)[0] + 0.5, path.get(next)[1] + 0.5 });
                anchor = next;
            }
            return points;
        }

        static double distance(int[] a, int[] b) {
            return Math.hypot(a[0] - b[0], a[1] - b[1]);
        }

        /**
         * Whether a unit can walk straight from a to b: every block on the line between can be stepped onto, and it
         * goes into no water unless a or b is in water, so a short cut never leaves dry land for a swim.
         */
        boolean straight(int[] a, int[] b) {
            boolean wet = isWater(a[0], a[1]) || isWater(b[0], b[1]);
            double dx = b[0] - a[0];
            double dz = b[1] - a[1];
            int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz)) * 2);
            int lastX = a[0];
            int lastZ = a[1];
            for (int i = 1; i <= steps; i++) {
                int x = (int) Math.floor(a[0] + 0.5 + dx * i / steps);
                int z = (int) Math.floor(a[1] + 0.5 + dz * i / steps);
                if (x == lastX && z == lastZ) {
                    continue;
                }
                if (stepCost(height(lastX, lastZ), x, z) < 0 || !wet && isWater(x, z) || isWall(x, z)) {
                    return false;
                }
                lastX = x;
                lastZ = z;
            }
            return true;
        }
    }
}
