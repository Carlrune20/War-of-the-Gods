package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.ai.AiPlayers.Site;
import com.warofthegods.ai.AiPlayers.State;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Settlement;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;

/**
 * What the computer player knows of the map: which parts of it its units and buildings have seen, the enemy buildings
 * it has come across there, and the gold mines and settlements it holds, contests or leaves to the enemy. Scouts go
 * out to find the enemy while it knows of no enemy building.
 */
final class AiScouting {

    /** Blocks across a cell of the map it keeps track of having explored. */
    private static final int FOG_CELL = 8;

    /** How far its units and buildings see, in blocks, as in the RTS view's fog of war. */
    private static final double UNIT_SIGHT = 36;
    private static final double BUILDING_SIGHT = 40;
    private static final double LOOKOUT_SIGHT = 60;

    /** Most scouts it has out at once: one for each enemy base it has not looked at yet, up to this many. */
    private static final int MAX_SCOUTS = 2;

    /** Times a scout that stopped short of a spot is sent again before the spot is given up on. */
    private static final int SCOUT_TRIES = 3;

    /** Blocks short of an unexplored cell's middle a scout counts as there, as it sees it from further off anyway. */
    private static final double SCOUTED = 16;

    /** Gold mines it holds before it stops claiming more, by age. */
    private static final int[] MINE_OUTPOSTS = { 0, 1, 3, 6 };

    /** Blocks round where an enemy team started that count as its main base. */
    private static final double MAIN_BASE_RANGE = 56;

    private AiScouting() {}

    /**
     * Marks the cells its units, its allies' units and their buildings are near as explored, and remembers the enemy
     * buildings in them.
     */
    static void explore(Game game, Team team, State state, List<EntityUnit> units) {
        if (state.explored == null || state.minX != game.getMinX() || state.minZ != game.getMinZ()) {
            state.minX = game.getMinX();
            state.minZ = game.getMinZ();
            state.columns = (game.getMaxX() - game.getMinX()) / FOG_CELL + 1;
            state.rows = (game.getMaxZ() - game.getMinZ()) / FOG_CELL + 1;
            state.explored = new boolean[state.columns * state.rows];
            state.knownBuildings.clear();
        }
        List<EntityUnit> seeing = new ArrayList<>(units);
        for (Team ally : game.getAllies(team)) {
            seeing.addAll(
                Units.get()
                    .getUnits(ally));
        }
        for (EntityUnit unit : seeing) {
            see(state, unit.posX, unit.posZ, UNIT_SIGHT);
        }
        for (Building building : game.getBuildings()) {
            Team owner = game.getTeam(building.team);
            if (owner == team || owner != null && game.getAllies(team)
                .contains(owner)) {
                boolean lookout = building.isComplete()
                    && (building.type == BuildingType.TOWER || building.type == BuildingType.TOWN_HALL);
                see(
                    state,
                    building.getCenterX(),
                    building.getCenterZ(),
                    (lookout ? LOOKOUT_SIGHT : BUILDING_SIGHT) + Math.max(building.sizeX, building.sizeZ) / 2.0);
            }
        }
        for (Building building : game.getBuildings()) {
            if (!state.knownBuildings.contains(building.id)
                && explored(state, building.getCenterX(), building.getCenterZ())) {
                state.knownBuildings.add(building.id);
            }
        }
    }

    private static void see(State state, double x, double z, double range) {
        int c0 = Math.max(0, (int) Math.floor((x - range - state.minX) / FOG_CELL));
        int c1 = Math.min(state.columns - 1, (int) Math.floor((x + range - state.minX) / FOG_CELL));
        int r0 = Math.max(0, (int) Math.floor((z - range - state.minZ) / FOG_CELL));
        int r1 = Math.min(state.rows - 1, (int) Math.floor((z + range - state.minZ) / FOG_CELL));
        for (int r = r0; r <= r1; r++) {
            double dz = state.minZ + r * FOG_CELL + FOG_CELL / 2.0 - z;
            for (int c = c0; c <= c1; c++) {
                double dx = state.minX + c * FOG_CELL + FOG_CELL / 2.0 - x;
                if (dx * dx + dz * dz <= range * range) {
                    state.explored[r * state.columns + c] = true;
                }
            }
        }
    }

    private static boolean explored(State state, double x, double z) {
        int c = (int) Math.floor((x - state.minX) / FOG_CELL);
        int r = (int) Math.floor((z - state.minZ) / FOG_CELL);
        return c >= 0 && r >= 0 && c < state.columns && r < state.rows && state.explored[r * state.columns + c];
    }

    /** The middle of the unexplored cell nearest x, z, or null once all the map is explored. */
    private static double[] nearestUnexplored(State state, double x, double z) {
        double[] best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r < state.rows; r++) {
            for (int c = 0; c < state.columns; c++) {
                if (state.explored[r * state.columns + c]) {
                    continue;
                }
                double cx = state.minX + c * FOG_CELL + FOG_CELL / 2.0;
                double cz = state.minZ + r * FOG_CELL + FOG_CELL / 2.0;
                double distance = (cx - x) * (cx - x) + (cz - z) * (cz - z);
                if (distance < bestDistance) {
                    best = new double[] { cx, cz };
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /**
     * While it knows of no enemy building, sends scouts, cavalry first as they are fastest: one to each enemy base it
     * has not looked at yet, as that is where the enemy most likely is, then on from one unexplored part of the map to
     * the next. A scout that stops short of a spot, as at water it found no way across, is sent again a few times
     * before the spot is given up on. Once it has found an enemy building, the scouts are fighters again and its
     * attacks go there.
     */
    static void scout(Game game, Team team, Building hall, List<EntityUnit> fighters, State state) {
        state.scouts.keySet()
            .removeIf(scout -> !scout.isEntityAlive() || !fighters.contains(scout));
        if (AiArmy.nearestEnemyBuilding(game, team, state, hall.getCenterX(), hall.getCenterZ()) != null) {
            state.scouts.clear();
            return;
        }
        List<double[]> bases = new ArrayList<>();
        for (Team other : game.getTeams()) {
            int[] base = other.getBase();
            if (base != null && !other.isDefeated()
                && game.areEnemies(team, other)
                && !explored(state, base[0] + 0.5, base[1] + 0.5)) {
                bases.add(new double[] { base[0] + 0.5, base[1] + 0.5 });
            }
        }
        int wanted = Math.min(MAX_SCOUTS, Math.max(1, bases.size()));
        while (state.scouts.size() < wanted) {
            EntityUnit pick = null;
            for (EntityUnit fighter : fighters) {
                if (fighter.getOrder() == EntityUnit.Order.IDLE && !state.march.contains(fighter)
                    && !state.scouts.containsKey(fighter)
                    && fighter.getKind() != UnitKind.LESSER_DEMON
                    && (pick == null || fighter.getKind() == UnitKind.CAVALRY)) {
                    pick = fighter;
                }
            }
            if (pick == null) {
                break;
            }
            state.scouts.put(pick, null);
            WarOfTheGods.LOG.info(
                "AI {} sent {} to scout",
                team.getName(),
                pick.getCommandSenderName()
                    .replaceAll("\u00a7.", ""));
        }
        for (Map.Entry<EntityUnit, double[]> entry : state.scouts.entrySet()) {
            EntityUnit scout = entry.getKey();
            double[] goal = entry.getValue();
            boolean there = goal == null || AiCounts.distance(scout, goal[0], goal[1]) <= SCOUTED
                || explored(state, goal[0], goal[1]);
            if (!there && scout.getOrder() != EntityUnit.Order.IDLE) {
                continue;
            }
            if (!there && state.scoutTries.merge(cellOf(state, goal[0], goal[1]), 1, Integer::sum) >= SCOUT_TRIES) {
                // Stopped short again and again: no way there, so that spot is given up on.
                markExplored(state, goal[0], goal[1]);
            }
            if (!there && !explored(state, goal[0], goal[1])) {
                go(scout, goal);
                continue;
            }
            // The nearest enemy base no other scout is headed for, else the nearest unexplored spot.
            double[] next = null;
            for (double[] base : bases) {
                boolean taken = false;
                for (double[] other : state.scouts.values()) {
                    taken |= other != null && other[0] == base[0] && other[1] == base[1];
                }
                if (!taken && !explored(state, base[0], base[1])
                    && (next == null
                        || AiCounts.distance(scout, base[0], base[1]) < AiCounts.distance(scout, next[0], next[1]))) {
                    next = base;
                }
            }
            if (next == null) {
                next = nearestUnexplored(state, scout.posX, scout.posZ);
            }
            entry.setValue(next);
            if (next != null) {
                go(scout, next);
            }
        }
    }

    private static void go(EntityUnit unit, double[] spot) {
        List<EntityUnit> one = new ArrayList<>();
        one.add(unit);
        Units.get()
            .orderMove(one, spot[0], spot[1]);
    }

    private static int cellOf(State state, double x, double z) {
        int c = (int) Math.floor((x - state.minX) / FOG_CELL);
        int r = (int) Math.floor((z - state.minZ) / FOG_CELL);
        return r * state.columns + c;
    }

    private static void markExplored(State state, double x, double z) {
        int c = (int) Math.floor((x - state.minX) / FOG_CELL);
        int r = (int) Math.floor((z - state.minZ) / FOG_CELL);
        if (c >= 0 && r >= 0 && c < state.columns && r < state.rows) {
            state.explored[r * state.columns + c] = true;
        }
    }

    /**
     * Lists the gold mines with gold left and the free settlements, and marks which its own or its allies' buildings
     * hold and which enemy buildings it has seen hold.
     */
    static void survey(Game game, Team team, State state) {
        state.sites.clear();
        for (GoldMine mine : game.getMines()) {
            if (!mine.isDepleted()) {
                state.sites.add(new Site(mine.getCenterX(), mine.getCenterZ(), mine));
            }
        }
        for (Settlement settlement : game.getSettlements()) {
            if (game.townCenterOn(settlement) == null) {
                state.sites.add(new Site(settlement.getCenterX(), settlement.getCenterZ(), null));
            }
        }
        List<Team> allies = game.getAllies(team);
        for (Building building : game.getBuildings()) {
            Team owner = game.getTeam(building.team);
            if (owner == null || building.type.isWall()) {
                continue;
            }
            int side = owner == team || allies.contains(owner) ? 1
                : !owner.isDefeated() && game.areEnemies(team, owner) && state.knownBuildings.contains(building.id) ? -1
                    : 0;
            if (side == 0) {
                continue;
            }
            for (Site site : state.sites) {
                // Its own hold wins where both stand by it: it is its to keep.
                if ((side == 1 || site.hold == 0) && building.distanceTo(site.x, site.z) <= AiPlayers.CLAIM_RANGE) {
                    site.hold = side;
                }
            }
        }
    }

    /** The middles of the team's town centers, sites too. */
    private static double[][] ownCenters(Game game, Team team) {
        List<double[]> centers = new ArrayList<>();
        for (Building building : game.getBuildings(team)) {
            if (building.type == BuildingType.TOWN_HALL) {
                centers.add(new double[] { building.getCenterX(), building.getCenterZ() });
            }
        }
        return centers.toArray(new double[0][]);
    }

    /** Where the enemy teams still in the game started, which every player knows from the team list. */
    private static double[][] enemyBases(Game game, Team team) {
        List<double[]> bases = new ArrayList<>();
        for (Team other : game.getTeams()) {
            int[] base = other.getBase();
            if (base != null && !other.isDefeated() && game.areEnemies(team, other)) {
                bases.add(new double[] { base[0] + 0.5, base[1] + 0.5 });
            }
        }
        return bases.toArray(new double[0][]);
    }

    /** Whether the building stands at its team's main base, round where the team started. */
    static boolean inMainBase(Team owner, Building building) {
        int[] base = owner.getBase();
        return base != null && building.distanceTo(base[0] + 0.5, base[1] + 0.5) <= MAIN_BASE_RANGE;
    }

    /** The middles of the sites it knows nobody holds, gold mines only or settlements too. */
    private static List<Site> freeSites(State state, boolean minesOnly) {
        List<Site> free = new ArrayList<>();
        for (Site site : state.sites) {
            if (site.hold == 0 && (site.mine != null || !minesOnly)) {
                free.add(site);
            }
        }
        return free;
    }

    private static double[][] spots(List<Site> sites) {
        double[][] spots = new double[sites.size()][];
        for (int i = 0; i < spots.length; i++) {
            spots[i] = new double[] { sites.get(i).x, sites.get(i).z };
        }
        return spots;
    }

    /**
     * Where to put a storehouse to claim a gold mine nobody holds, on its side of the map or in the middle, while it
     * holds fewer than its age allows; or null.
     */
    static double[] claimSpot(Game game, Team team, State state) {
        int held = 0;
        for (Site site : state.sites) {
            held += site.mine != null && site.hold == 1 ? 1 : 0;
        }
        if (held >= MINE_OUTPOSTS[game.getAge(team)]) {
            return null;
        }
        List<Site> free = freeSites(state, true);
        int pick = Territory.claimNext(spots(free), ownCenters(game, team), enemyBases(game, team));
        return pick < 0 ? null : new double[] { free.get(pick).x, free.get(pick).z };
    }

    /** The free gold mine or settlement on the front between it and its enemies, for its army to hold; or null. */
    static double[] frontSpot(Game game, Team team, State state) {
        List<Site> free = freeSites(state, false);
        int pick = Territory.front(spots(free), ownCenters(game, team), enemyBases(game, team));
        return pick < 0 ? null : new double[] { free.get(pick).x, free.get(pick).z };
    }
}
