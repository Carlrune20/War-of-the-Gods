package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.WarOfTheGods;
import com.warofthegods.ai.AiPlayers.Site;
import com.warofthegods.ai.AiPlayers.State;
import com.warofthegods.building.Buildings;
import com.warofthegods.building.Research;
import com.warofthegods.building.Training;
import com.warofthegods.building.Walls;
import com.warofthegods.building.Worship;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Market;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.game.WallLine;
import com.warofthegods.rts.AttackAlerts;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Hunting;
import com.warofthegods.unit.Trees;
import com.warofthegods.unit.Units;

/**
 * The computer player's economy: training workers and sharing them over food, wood and gold, laying out its buildings
 * and walls, staffing building sites, repairing, trading at its market, researching and training its army.
 */
final class AiEconomy {

    /** Workers it keeps in each age, by age. */
    private static final int[] WORKERS_WANTED = { 0, 12, 20, 25 };

    /** Share of the workers on food, wood and gold in Age I, and from Age II on, by resource ordinal. */
    private static final double[] SHARE_AGE_1 = { 0.45, 0.4, 0.15 };
    private static final double[] SHARE_LATER = { 0.4, 0.35, 0.25 };

    /** Blocks from the town center it hunts and chops in. */
    private static final int HUNT_RANGE = 48;
    private static final int TREE_RANGE = 64;

    /** Workers it puts up a storehouse with in Age I. */
    private static final int STOREHOUSE_WORKERS = 8;

    /**
     * Gold it sells food and wood for at the market once its gold mines run low, while it has less; what it keeps of
     * food or wood over what it is saving for when it sells them; the least gold it sells a lot for.
     */
    private static final long TRADE_GOLD = 300;
    private static final long TRADE_KEEP = 300;
    private static final long TRADE_MIN_SELL = 40;

    /**
     * Food or wood it runs so short of that it buys more at the market, gold it keeps in hand over what it is saving
     * for when it does, and the most gold it pays for a lot.
     */
    private static final long TRADE_LOW = 100;
    private static final long TRADE_GOLD_KEEP = 200;
    private static final long TRADE_MAX_BUY = 200;

    /** How much it has to have left over after paying for a building it does not need, to count it as to spare. */
    private static final long SPARE_MARGIN = 150;

    /** Most of each building it builds in all once it has resources to spare. */
    private static final int MAX_EXTRA_BARRACKS = 6;
    private static final int MAX_TOWERS = 16;
    private static final int MAX_FORTRESSES = 3;
    private static final int MAX_RANGES = 3;
    private static final int MAX_STABLES = 2;

    /** Building sites it has going at once, not counting walls, by age. */
    private static final int[] MAX_SITES = { 1, 1, 2, 3 };

    /** Workers it sends to repair a building, and most repairing at once. */
    private static final int REPAIRERS = 2;
    private static final int MAX_REPAIRERS = 6;

    /** Enemies this close to a damaged building keep its workers away until they are gone. */
    private static final double REPAIR_DANGER_RANGE = 16;

    /** Blocks from a storehouse it chops in once the trees by the town center are gone. */
    private static final int STORE_TREE_RANGE = 32;

    /** How long it waits to look again for a spot for one of its god's buildings that fit nowhere near home. */
    private static final int NO_SPOT_RETRY_TICKS = 20 * 120;

    /** Blocks round trees it found far off that it chops in until they run out. */
    private static final int FOREST_RANGE = 24;

    /** Workers gathering in one place before it puts a storehouse there, and how far from a store that is. */
    private static final int OUTPOST_WORKERS = 3;
    private static final double OUTPOST_DISTANCE = 28;
    private static final int MAX_STOREHOUSES = 10;

    /** Most town centers it keeps, its first among them. */
    private static final int MAX_TOWN_CENTERS = 6;

    /** Blocks from a town center that it looks for a barracks or tower of its own by, and puts one up in. */
    private static final double OUTPOST_RANGE = 32;

    /**
     * Pieces of wall it builds with at once, and how far out it bends a side of its wall round a building in the way
     * of it, whole pieces at a time so the bend meets the rest of the wall.
     */
    private static final int WALL_BUILDERS = 2;
    private static final int[] WALL_OFFSETS = { 0, 5, 10, 15, 20, 25 };

    /** Fewest towers its wall runs between, so that it goes all the way round the town. */
    private static final int WALL_TOWERS = 3;

    /**
     * Ticks between looks at its walls for pieces knocked down, and before it tries again a side it found no room for.
     */
    private static final int BREACH_CHECK_TICKS = 200;
    private static final int WALL_RETRY_TICKS = 2400;

    /**
     * Attacks within this many blocks of the town center it walls against, the most it remembers, and how many
     * attacks an enemy base counts for.
     */
    private static final double THREAT_RANGE = 80;
    private static final int MAX_THREATS = 12;
    private static final double BASE_THREAT = 3;

    /** Most outposts it screens with wall, blocks from an outpost's edge to its screen, and half a screen's length. */
    private static final int MAX_SCREENS = 3;
    private static final double SCREEN_GAP = 6;
    private static final double SCREEN_HALF = 10;

    /** Workers it lays a knights' fortress out with; other buildings get two. */
    private static final int FORTRESS_BUILDERS = 3;

    /** The upgrades it researches, in the order it wants them; the wall upgrades only once it has walls. */
    private static final Upgrade[] RESEARCH_ORDER = { Upgrade.ARMED_GOBLINS, Upgrade.BASKETS, Upgrade.SHARP_AXES,
        Upgrade.PLOUGHS, Upgrade.PICKAXES, Upgrade.FORGED_BLADES, Upgrade.PADDED_ARMOR, Upgrade.FLETCHING,
        Upgrade.STEADY_AIM, Upgrade.KITESHIELDS, Upgrade.WATCH_TOWER, Upgrade.MASONRY, Upgrade.PLATE_ARMOR,
        Upgrade.FIRE_ARROWS, Upgrade.FORTIFIED_WALLS, Upgrade.STONE_WALLS, Upgrade.DIAMOND_HOES, Upgrade.DIAMOND_AXES,
        Upgrade.DIAMOND_PICKAXES, Upgrade.TEMPERED_STEEL, Upgrade.RUNITE_KITESHIELDS, Upgrade.GUARD_TOWER,
        Upgrade.ELITE_BLACK_KNIGHTS, Upgrade.JUSTICIARS, Upgrade.CITADEL_WALLS, Upgrade.GREATER_DEMONS,
        Upgrade.BLACK_DEMONS, Upgrade.KEEN_SIGHT, Upgrade.UPDRAFTS, Upgrade.ARMADYL_CROSSBOWS, Upgrade.ARMADYL_ARMOUR,
        Upgrade.DIVINE_LAW };

    /**
     * Blocks from its town centers and finished storehouses that it counts a gold mine as near home, and digs quarries
     * into mined out mines within.
     */
    private static final double GOLD_RANGE = 96;

    /** Share of a gold mine's gold that, with less than it left in the mines near home, makes gold scarce. */
    private static final double SCARCE_GOLD = 0.5;

    /** Workers this close to where one of them was hit run from it, and stay away from work so many ticks. */
    private static final double FLEE_RANGE = 12;
    private static final int FLEE_TICKS = 20 * 20;

    private AiEconomy() {}

    static void trainWorkers(Game game, Team team, Building hall, int workers) {
        int wanted = WORKERS_WANTED[game.getAge(team)];
        UnitKind worker = team.getFaction() == Faction.BANDOS ? UnitKind.SLAVE : UnitKind.WORKER;
        if (workers + AiCounts.queued(game, team, worker) < wanted && hall.getQueue()
            .size() < AiPlayers.QUEUE && Training.room(game, team) > 0 && team.spend(worker.cost())) {
            hall.enqueue(worker, true);
        }
    }

    /**
     * Takes the town into the next age once it has the workers, and in Age II a barracks and some fighters, for it.
     * Returns true while it is saving up for it, so nothing else spends what it needs.
     */
    static boolean advanceAge(Game game, Team team, Building hall, int workers, int fighters) {
        int age = game.getAge(team);
        if (age >= 3) {
            return false;
        }
        boolean ready = age == 1 ? workers >= 10
            : workers >= 16 && fighters >= 4 && AiCounts.count(game, team, own(team, BuildingType.BARRACKS), true) > 0;
        if (!ready || Research.levelUpProblem(game, hall) != null) {
            return false;
        }
        if (!team.spend(hall.type.upgradeCost(hall.getLevel() + 1))) {
            return true;
        }
        hall.startResearch(Building.LEVEL_UP);
        WarOfTheGods.LOG.info("AI {} is advancing to {}", team.getName(), BuildingType.ageName(age + 1));
        return false;
    }

    /**
     * Lays out a building, while it has fewer sites going than its age allows: a house near the town center when it
     * runs short of room, then what it needs for its age, then a storehouse by a forest or gold mine its workers
     * gather far from a store, then a barracks and a tower by each town center it took and a tower by each storehouse
     * far from home, then a storehouse to claim a gold mine nobody holds, then, with resources to spare, more town
     * centers, barracks, archery ranges, stables, towers, houses and fortresses. Running only the economy, it puts up
     * just houses, storehouses and farms, one at a time.
     */
    static void build(Game game, WorldServer world, Team team, State state, Building hall, List<EntityUnit> workers,
        boolean saving, int fighters, boolean economyOnly) {
        int sites = 0;
        for (Building building : game.getBuildings(team)) {
            sites += !building.isComplete() && !building.type.isWall() ? 1 : 0;
        }
        if (sites >= (economyOnly ? 1 : MAX_SITES[game.getAge(team)])) {
            return;
        }
        BuildingType type = economyOnly ? neededEconomyBuilding(game, team, workers.size())
            : neededBuilding(game, team, state, workers.size(), saving);
        if (economyOnly && type == null && wantsQuarry(game, team, state)) {
            type = BuildingType.QUARRY;
        }
        // Where to put it, when not round the town center.
        double[] near = null;
        if (type == null && !saving) {
            near = outpostStorehouse(game, team, workers);
            if (near != null) {
                type = BuildingType.STOREHOUSE;
            } else if (!economyOnly) {
                Object[] guard = outpostGuard(game, team, hall);
                if (guard != null) {
                    type = (BuildingType) guard[0];
                    near = (double[]) guard[1];
                } else {
                    near = AiScouting.claimSpot(game, team, state);
                    type = near == null ? null : BuildingType.STOREHOUSE;
                }
            }
        }
        // Put round its first town center when it finds no room where it meant to.
        boolean spread = false;
        if (type != null) {
            if (!team.canAfford(type.cost())) {
                return;
            }
        } else if (!saving && !economyOnly) {
            type = spareBuilding(game, team, state, fighters);
            near = type == null ? null : spreadSpot(game, team, hall, type);
            spread = near != null;
        }
        if (type == null) {
            return;
        }
        // Not straight back where the enemy just knocked down a site of the type, nor where its fighters stand.
        AiSiteMemory.Memory memory = state.siteMemory;
        if (memory.waiting(type, state.now)) {
            return;
        }
        memory.turnedDown = false;
        Predicate<Buildings.Plan> safe = candidate -> AiSiteMemory.safe(game, team, memory, state.now, candidate);
        Buildings.Plan plan;
        if (type == BuildingType.QUARRY) {
            // Dug into the middle of the mined out mine nearest home, not round the town center.
            GoldMine mine = quarryMine(game, team, state);
            plan = mine == null ? null
                : Buildings.get()
                    .plan(game, world, type, (int) mine.getCenterX(), (int) mine.getCenterZ(), 0, team.getFaction());
            plan = plan == null || plan.problem != null || !safe.test(plan) ? null : plan;
        } else {
            plan = near == null ? Buildings.get()
                .findSpot(game, world, team, type, safe) : spotNear(game, world, team, type, near[0], near[1], safe);
        }
        if (plan == null && spread) {
            plan = Buildings.get()
                .findSpot(game, world, team, type, safe);
        }
        if (plan == null && memory.turnedDown) {
            // Room enough, but none of it safe now: it looks again in a while rather than giving the type up.
            memory.waitUntil.put(type, state.now + AiSiteMemory.LOST_TYPE_TICKS);
            WarOfTheGods.LOG.info("AI {} found no safe spot for {} yet", team.getName(), type.displayName);
        } else if (plan == null && type.isFortress()) {
            state.noFortressSpot = true;
            WarOfTheGods.LOG.info("AI {} found no spot for {}", team.getName(), type.displayName);
        } else if (plan == null && Arrays.asList(godsBuildings(team))
            .contains(type)) {
                state.noSpotUntil.put(type, state.now + NO_SPOT_RETRY_TICKS);
                WarOfTheGods.LOG.info("AI {} found no spot for {} yet", team.getName(), type.displayName);
            }
        if (plan == null || !team.spend(type.cost())) {
            return;
        }
        Building site = Buildings.get()
            .startSite(game, team, plan);
        List<EntityUnit> builders = spareWorkers(
            workers,
            type.isFortress() || type == BuildingType.TOWN_HALL ? FORTRESS_BUILDERS : 2);
        Units.get()
            .orderBuild(builders, site);
        AiSiteMemory.track(memory, site);
        WarOfTheGods.LOG
            .info("AI {} laid out {} with {} workers", team.getName(), site.describe(game), builders.size());
        if (!economyOnly && site.distanceTo(hall.getCenterX(), hall.getCenterZ()) > AiPlayers.HOME_RANGE) {
            state.escortTo = new double[] { site.getCenterX(), site.getCenterZ() };
            state.escortTick = state.now;
        }
    }

    /** The building it needs next, which it waits to afford; or null when it needs none now. */
    private static BuildingType neededBuilding(Game game, Team team, State state, int workers, boolean saving) {
        int age = game.getAge(team);
        if (Training.room(game, team) <= 3 && game.getPopulationCap(team) < game.getUnitsPerTeam()) {
            return own(team, BuildingType.HOUSE);
        }
        if (saving) {
            return null;
        }
        if (AiCounts.count(game, team, BuildingType.STOREHOUSE, false) == 0
            && (workers >= STOREHOUSE_WORKERS || age >= 2)) {
            return BuildingType.STOREHOUSE;
        }
        if (age < 2) {
            return null;
        }
        int foodWorkers = (int) Math.round(WORKERS_WANTED[age] * SHARE_LATER[0]);
        BuildingType barracks = own(team, BuildingType.BARRACKS);
        if (AiCounts.count(game, team, barracks, false) == 0) {
            return barracks;
        }
        if (AiCounts.count(game, team, BuildingType.FARM, false) * BuildingType.FARM.maxWorkers() < foodWorkers) {
            return BuildingType.FARM;
        }
        if (wantsQuarry(game, team, state)) {
            return BuildingType.QUARRY;
        }
        if (wants(team, BuildingType.ARCHERY_RANGE)
            && AiCounts.count(game, team, BuildingType.ARCHERY_RANGE, false) == 0) {
            return BuildingType.ARCHERY_RANGE;
        }
        if (AiCounts.count(game, team, BuildingType.ARMORY, false) == 0) {
            return BuildingType.ARMORY;
        }
        if (wants(team, BuildingType.STABLES) && AiCounts.count(game, team, BuildingType.STABLES, false) == 0) {
            return BuildingType.STABLES;
        }
        // A market, to sell food and wood for gold once its gold mines run low, and anyway in Age III.
        if (AiCounts.count(game, team, BuildingType.MARKET, false) == 0
            && (age >= 3 || goldScarce(game, team, state))) {
            return BuildingType.MARKET;
        }
        // Its god's houses: Zamorak's chaos temple, Bandos's temple, or Saradomin's monastery and wizards' tower.
        for (BuildingType godly : godsBuildings(team)) {
            if (AiCounts.count(game, team, godly, false) == 0
                && state.noSpotUntil.getOrDefault(godly, 0) <= state.now) {
                return godly;
            }
        }
        if (age >= 3 && !state.noFortressSpot && AiCounts.count(game, team, fortressOf(team), false) == 0) {
            return fortressOf(team);
        }
        if (age >= 3 && AiCounts.count(game, team, barracks, false) < 2) {
            return barracks;
        }
        return null;
    }

    /** Running only the economy: a house when short of room, its first storehouse, or farms for its food workers. */
    private static BuildingType neededEconomyBuilding(Game game, Team team, int workers) {
        int age = game.getAge(team);
        if (Training.room(game, team) <= 3 && game.getPopulationCap(team) < game.getUnitsPerTeam()) {
            return own(team, BuildingType.HOUSE);
        }
        if (AiCounts.count(game, team, BuildingType.STOREHOUSE, false) == 0
            && (workers >= STOREHOUSE_WORKERS || age >= 2)) {
            return BuildingType.STOREHOUSE;
        }
        int foodWorkers = (int) Math.round(WORKERS_WANTED[age] * SHARE_LATER[0]);
        if (age >= 2
            && AiCounts.count(game, team, BuildingType.FARM, false) * BuildingType.FARM.maxWorkers() < foodWorkers) {
            return BuildingType.FARM;
        }
        return null;
    }

    /**
     * Whether it wants another quarry: with tunnel mining, gold scarce near home, a mined out mine near home to dig
     * into, and fewer quarries than it takes to keep its gold workers busy.
     */
    private static boolean wantsQuarry(Game game, Team team, State state) {
        if (!team.has(Upgrade.TUNNEL_MINING) || !goldScarce(game, team, state)) {
            return false;
        }
        int goldWorkers = (int) Math.round(WORKERS_WANTED[game.getAge(team)] * SHARE_LATER[Resource.GOLD.ordinal()]);
        return AiCounts.count(game, team, BuildingType.QUARRY, false) * BuildingType.QUARRY.maxWorkers() < goldWorkers
            && quarryMine(game, team, state) != null;
    }

    /**
     * Whether the gold mines near its town centers and finished storehouses, leaving out those it has seen an enemy
     * building by, have less gold left in all than half a fresh gold mine holds.
     */
    private static boolean goldScarce(Game game, Team team, State state) {
        List<double[]> homes = homes(game, team);
        long gold = 0;
        for (GoldMine mine : game.getMines()) {
            if (!mine.isDepleted() && nearAny(mine, homes) && !enemyHeld(game, team, state, mine)) {
                gold += mine.getGold();
            }
        }
        return gold < Config.goldMineGold * SCARCE_GOLD;
    }

    /**
     * The mined out mine with no quarry on it nearest its town centers and finished storehouses, within reach of them
     * and with no enemy building it has seen by it; or null.
     */
    private static GoldMine quarryMine(Game game, Team team, State state) {
        List<double[]> homes = homes(game, team);
        GoldMine best = null;
        double bestDistance = GOLD_RANGE;
        for (GoldMine mine : game.getMines()) {
            if (!mine.isDepleted() || game.quarryOn(mine) != null || enemyHeld(game, team, state, mine)) {
                continue;
            }
            for (double[] home : homes) {
                double distance = mine.distanceTo(home[0], home[1]);
                if (distance <= bestDistance) {
                    best = mine;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** The middles of its town centers and finished storehouses. */
    private static List<double[]> homes(Game game, Team team) {
        List<double[]> homes = new ArrayList<>();
        for (Building building : game.getBuildings(team)) {
            if (building.type == BuildingType.TOWN_HALL
                || building.type == BuildingType.STOREHOUSE && building.isComplete()) {
                homes.add(new double[] { building.getCenterX(), building.getCenterZ() });
            }
        }
        return homes;
    }

    private static boolean nearAny(GoldMine mine, List<double[]> homes) {
        for (double[] home : homes) {
            if (mine.distanceTo(home[0], home[1]) <= GOLD_RANGE) {
                return true;
            }
        }
        return false;
    }

    /** Whether it has seen an enemy building standing by the mine. */
    private static boolean enemyHeld(Game game, Team team, State state, GoldMine mine) {
        for (Building building : game.getBuildings()) {
            Team owner = game.getTeam(building.team);
            if (owner != null && owner != team
                && !building.type.isWall()
                && !owner.isDefeated()
                && game.areEnemies(team, owner)
                && state.knownBuildings.contains(building.id)
                && building.distanceTo(mine.getCenterX(), mine.getCenterZ()) <= AiPlayers.CLAIM_RANGE) {
                return true;
            }
        }
        return false;
    }

    /**
     * A building it does not need but has the resources to spare for, or null: a house when it is short of room for
     * the army it means to train, else of those it builds more of, the one it has the fewest of for the most it builds.
     */
    private static BuildingType spareBuilding(Game game, Team team, State state, int fighters) {
        int age = game.getAge(team);
        BuildingType house = own(team, BuildingType.HOUSE);
        if (Training.room(game, team) <= 8 && fighters < AiPlayers.MAX_FIGHTERS
            && game.getPopulationCap(team) < game.getUnitsPerTeam()
            && affords(team, house.cost(), SPARE_MARGIN)) {
            return house;
        }
        if (age < 2) {
            return null;
        }
        Map<BuildingType, Integer> most = new LinkedHashMap<>();
        most.put(BuildingType.TOWN_HALL, MAX_TOWN_CENTERS);
        if (age >= 3 && !state.noFortressSpot) {
            most.put(fortressOf(team), MAX_FORTRESSES);
        }
        most.put(own(team, BuildingType.BARRACKS), MAX_EXTRA_BARRACKS);
        most.put(BuildingType.TOWER, MAX_TOWERS);
        if (wants(team, BuildingType.ARCHERY_RANGE)) {
            most.put(BuildingType.ARCHERY_RANGE, MAX_RANGES);
        }
        if (wants(team, BuildingType.STABLES)) {
            most.put(BuildingType.STABLES, MAX_STABLES);
        }
        BuildingType best = null;
        double bestShare = 1;
        for (Map.Entry<BuildingType, Integer> entry : most.entrySet()) {
            BuildingType type = entry.getKey();
            double share = AiCounts.count(game, team, type, false) / (double) entry.getValue();
            if (share < bestShare && affords(team, type.cost(), SPARE_MARGIN)) {
                best = type;
                bestShare = share;
            }
        }
        return best;
    }

    /**
     * Where to put another barracks, archery range, stables or tower: by whichever of its town centers, or for a
     * tower its storehouses far from home too, has the fewest of them round it; or null for round its first.
     */
    private static double[] spreadSpot(Game game, Team team, Building hall, BuildingType type) {
        if (type != BuildingType.TOWER && type != own(team, BuildingType.BARRACKS)
            && type != BuildingType.ARCHERY_RANGE
            && type != BuildingType.STABLES) {
            return null;
        }
        double hx = hall.getCenterX();
        double hz = hall.getCenterZ();
        double[] best = null;
        int fewest = countNear(game, team, type, hx, hz, 2 * OUTPOST_RANGE);
        for (Building place : game.getBuildings(team)) {
            boolean outpost = place.isComplete() && place != hall
                && (place.type == BuildingType.TOWN_HALL
                    || type == BuildingType.TOWER && place.type == BuildingType.STOREHOUSE
                        && place.distanceTo(hx, hz) > AiPlayers.HOME_RANGE);
            if (!outpost) {
                continue;
            }
            int near = countNear(game, team, type, place.getCenterX(), place.getCenterZ(), OUTPOST_RANGE);
            if (near < fewest) {
                best = new double[] { place.getCenterX(), place.getCenterZ() };
                fewest = near;
            }
        }
        return best;
    }

    /** The team's buildings of the type, sites too, within range of x, z. */
    private static int countNear(Game game, Team team, BuildingType type, double x, double z, double range) {
        int count = 0;
        for (Building building : game.getBuildings(team)) {
            count += building.type == type && building.distanceTo(x, z) <= range ? 1 : 0;
        }
        return count;
    }

    /**
     * Where to put a storehouse: by the gold mine or among the trees where most of its workers gather, when at least
     * a few do and no town center or storehouse of its own stands near; or null.
     */
    private static double[] outpostStorehouse(Game game, Team team, List<EntityUnit> workers) {
        if (AiCounts.count(game, team, BuildingType.STOREHOUSE, false) >= MAX_STOREHOUSES) {
            return null;
        }
        Map<Integer, Integer> miners = new HashMap<>();
        double treeX = 0;
        double treeZ = 0;
        int choppers = 0;
        for (EntityUnit worker : workers) {
            if (worker.getMineId() != 0) {
                miners.merge(worker.getMineId(), 1, Integer::sum);
            }
            int[] tree = worker.getTree();
            if (tree != null) {
                treeX += tree[0];
                treeZ += tree[2];
                choppers++;
            }
        }
        GoldMine busiest = null;
        int most = 0;
        for (Map.Entry<Integer, Integer> entry : miners.entrySet()) {
            GoldMine mine = game.getMine(entry.getKey());
            if (mine != null && !mine.isDepleted() && entry.getValue() > most) {
                busiest = mine;
                most = entry.getValue();
            }
        }
        List<double[]> spots = new ArrayList<>();
        if (most >= OUTPOST_WORKERS) {
            spots.add(new double[] { busiest.minX + busiest.size / 2.0, busiest.minZ + busiest.size / 2.0, most });
        }
        if (choppers >= OUTPOST_WORKERS) {
            spots.add(new double[] { treeX / choppers, treeZ / choppers, choppers });
        }
        spots.sort((a, b) -> Double.compare(b[2], a[2]));
        for (double[] spot : spots) {
            if (nearestOwn(game, team, spot[0], spot[1], BuildingType.TOWN_HALL, BuildingType.STOREHOUSE)
                > OUTPOST_DISTANCE) {
                return spot;
            }
        }
        return null;
    }

    /**
     * A barracks or tower a town center it took besides its first still wants by it, or a tower a storehouse far from
     * home still wants, and where: the type and the town center's or storehouse's middle; or null.
     */
    private static Object[] outpostGuard(Game game, Team team, Building hall) {
        if (game.getAge(team) < 2) {
            return null;
        }
        for (Building center : game.getBuildings(team)) {
            if (center.type != BuildingType.TOWN_HALL || !center.isComplete() || center == hall) {
                continue;
            }
            double[] middle = { center.getCenterX(), center.getCenterZ() };
            for (BuildingType type : new BuildingType[] { own(team, BuildingType.BARRACKS), BuildingType.TOWER }) {
                if (nearestOwn(game, team, middle[0], middle[1], type) > OUTPOST_RANGE) {
                    return new Object[] { type, middle };
                }
            }
        }
        for (Building store : game.getBuildings(team)) {
            if (store.type == BuildingType.STOREHOUSE && store.isComplete()
                && store.distanceTo(hall.getCenterX(), hall.getCenterZ()) > AiPlayers.HOME_RANGE
                && nearestOwn(game, team, store.getCenterX(), store.getCenterZ(), BuildingType.TOWER) > OUTPOST_RANGE) {
                return new Object[] { BuildingType.TOWER, new double[] { store.getCenterX(), store.getCenterZ() } };
            }
        }
        return null;
    }

    /** Blocks from x, z to the nearest of the team's buildings of the types, sites too; very far if none. */
    private static double nearestOwn(Game game, Team team, double x, double z, BuildingType... types) {
        double best = Double.MAX_VALUE;
        for (Building building : game.getBuildings(team)) {
            for (BuildingType type : types) {
                if (building.type == type) {
                    best = Math.min(best, building.distanceTo(x, z));
                }
            }
        }
        return best;
    }

    /** The nearest spot round x, z a building of the type fits, a few blocks out and further; or null. */
    private static Buildings.Plan spotNear(Game game, WorldServer world, Team team, BuildingType type, double x,
        double z, Predicate<Buildings.Plan> allowed) {
        for (int ring = 8; ring <= OUTPOST_RANGE; ring += 3) {
            for (int step = 0; step < 16; step++) {
                double angle = 2 * Math.PI * step / 16;
                Buildings.Plan plan = Buildings.get()
                    .plan(
                        game,
                        world,
                        type,
                        (int) Math.round(x + Math.cos(angle) * ring),
                        (int) Math.round(z + Math.sin(angle) * ring),
                        step / 4,
                        team.getFaction());
                if (plan.problem == null && allowed.test(plan)) {
                    return plan;
                }
            }
        }
        return null;
    }

    /**
     * Walls its town once it has an armory, where the enemy comes from: the sides of a ring from tower to tower round
     * the town center that face the enemy bases or where it was attacked, most threatened first, each with a gate in
     * the middle, laid out one side at a time when it has gold to spare; sides nobody comes from it leaves open. A
     * side with a building or water in the way is bent out round it; one it finds no room for it tries again now and
     * then. Once those stand it screens each outpost away from home with a short wall across the enemy's way to it.
     * Whatever of its wall is knocked down it builds again first, spare or not, gates as gates; but not while enemy
     * fighters stand by the gap, and, where the enemy knocked down wall it was building, only after a while.
     */
    static void wall(Game game, WorldServer world, Team team, State state, Building hall, List<EntityUnit> workers,
        boolean spare, int now) {
        if (game.getAge(team) < 2 || AiCounts.count(game, team, BuildingType.ARMORY, true) == 0) {
            return;
        }
        for (Building building : game.getBuildings(team)) {
            if (building.type.isWall() && !building.isComplete()) {
                return;
            }
        }
        if (state.ring == null) {
            state.ring = spare ? ring(game, team, hall) : null;
            if (state.ring == null) {
                return;
            }
            state.wallBends = new int[state.ring.length][];
            state.wallTried = new int[state.ring.length];
            Arrays.fill(state.wallTried, now - WALL_RETRY_TICKS);
        }
        int sides = state.ring.length;
        noteThreats(state, hall);
        if (now - state.lastBreachCheck >= BREACH_CHECK_TICKS) {
            state.lastBreachCheck = now;
            for (int side = 0; side < sides; side++) {
                int[] bend = state.wallBends[side];
                if (bend != null && layWall(game, world, team, state, workers, side, bend[0], bend[1], 0)) {
                    WarOfTheGods.LOG.info("AI {} is closing a breach in its wall", team.getName());
                    return;
                }
            }
            state.screens.keySet()
                .removeIf(id -> game.getBuilding(id) == null);
            for (int[] ends : state.screens.values()) {
                if (layLine(game, world, team, state, workers, ends, 0, 0, false, false, 0)) {
                    WarOfTheGods.LOG.info("AI {} is closing a breach in an outpost's wall", team.getName());
                    return;
                }
            }
        }
        if (!spare) {
            return;
        }
        double[][] threats = threats(game, team, state);
        for (int side : WallStrategy.sidesToWall(state.ring, hall.getCenterX(), hall.getCenterZ(), threats)) {
            if (state.wallBends[side] != null || now - state.wallTried[side] < WALL_RETRY_TICKS) {
                continue;
            }
            int[] from = state.ring[side];
            int[] to = state.ring[(side + 1) % sides];
            // Out is away from the town center, square to the side.
            double ex = to[0] - from[0];
            double ez = to[1] - from[1];
            double length = Math.max(1, Math.sqrt(ex * ex + ez * ez));
            double nx = -ez / length;
            double nz = ex / length;
            double midX = (from[0] + to[0]) / 2.0 - hall.getCenterX();
            double midZ = (from[1] + to[1]) / 2.0 - hall.getCenterZ();
            if (midX * nx + midZ * nz < 0) {
                nx = -nx;
                nz = -nz;
            }
            for (int offset : WALL_OFFSETS) {
                int ox = (int) Math.round(nx * offset);
                int oz = (int) Math.round(nz * offset);
                Walls.WallPlan plan = Buildings.get()
                    .walls()
                    .planWall(game, world, team, from[0], from[1], to[0], to[1], ox, oz, true);
                if (Walls.WALL_THERE.equals(plan.problem)) {
                    state.wallBends[side] = new int[] { ox, oz };
                    return;
                }
                if (plan.problem != null) {
                    continue;
                }
                if (layWall(game, world, team, state, workers, side, ox, oz, SPARE_MARGIN)) {
                    state.wallBends[side] = new int[] { ox, oz };
                    WarOfTheGods.LOG.info("AI {} laid out side {} of its wall", team.getName(), side + 1);
                }
                // Laid out, or to be once it has the gold.
                return;
            }
            state.wallTried[side] = now;
            WarOfTheGods.LOG.info("AI {} found no room to wall side {} of its town", team.getName(), side + 1);
            return;
        }
        screenOutpost(game, world, team, state, hall, workers);
    }

    /** Remembers where enemies attacked it near home from, to wall that way; the latest few. */
    private static void noteThreats(State state, Building hall) {
        for (AttackAlerts.Attack attack : state.attacks) {
            double x = attack.attacker != null ? attack.attacker.posX : attack.x;
            double z = attack.attacker != null ? attack.attacker.posZ : attack.z;
            if (hall.distanceTo(x, z) <= THREAT_RANGE) {
                state.wallThreats.add(new double[] { x, z, 1 });
            }
        }
        while (state.wallThreats.size() > MAX_THREATS) {
            state.wallThreats.remove(0);
        }
    }

    /** What its wall guards against: the enemy bases, each counting for a few attacks, and the attacks it noted. */
    private static double[][] threats(Game game, Team team, State state) {
        List<double[]> threats = new ArrayList<>(state.wallThreats);
        for (double[] base : AiScouting.enemyBases(game, team)) {
            threats.add(new double[] { base[0], base[1], BASE_THREAT });
        }
        return threats.toArray(new double[0][]);
    }

    /**
     * Lays out a short wall across the way to the first of its outposts away from home with none yet, a town center
     * or storehouse, between it and the nearest enemy base; a little further out each try if the first spot has no
     * room.
     */
    private static void screenOutpost(Game game, WorldServer world, Team team, State state, Building hall,
        List<EntityUnit> workers) {
        if (state.screens.size() >= MAX_SCREENS || state.now - state.lastScreenTry < WALL_RETRY_TICKS) {
            return;
        }
        double[][] bases = AiScouting.enemyBases(game, team);
        if (bases.length == 0) {
            return;
        }
        for (Building outpost : game.getBuildings(team)) {
            if (!outpost.isComplete() || outpost == hall
                || state.screens.containsKey(outpost.id)
                || state.screenTried.contains(outpost.id)
                || outpost.type != BuildingType.TOWN_HALL && outpost.type != BuildingType.STOREHOUSE
                || outpost.distanceTo(hall.getCenterX(), hall.getCenterZ()) <= AiPlayers.HOME_RANGE) {
                continue;
            }
            double x = outpost.getCenterX();
            double z = outpost.getCenterZ();
            double[] enemy = bases[0];
            for (double[] base : bases) {
                if (AiCounts.distance(x, z, base[0], base[1]) < AiCounts.distance(x, z, enemy[0], enemy[1])) {
                    enemy = base;
                }
            }
            double out = Math.max(outpost.sizeX, outpost.sizeZ) / 2.0 + SCREEN_GAP;
            for (int extra = 0; extra <= 8; extra += 4) {
                int[] ends = WallStrategy.screen(x, z, enemy[0], enemy[1], out + extra, SCREEN_HALF);
                Walls.WallPlan plan = Buildings.get()
                    .walls()
                    .planWall(game, world, team, ends[0], ends[1], ends[2], ends[3], 0, 0, false);
                if (plan.problem != null) {
                    continue;
                }
                state.lastScreenTry = state.now;
                if (layLine(game, world, team, state, workers, ends, 0, 0, false, true, SPARE_MARGIN)) {
                    state.screens.put(outpost.id, ends);
                    WarOfTheGods.LOG.info("AI {} laid out a wall screening {}", team.getName(), outpost.describe(game));
                }
                // Laid out, or to be once it has the gold.
                return;
            }
            state.screenTried.add(outpost.id);
        }
    }

    /**
     * Lays out what is missing of one side of its wall, bent out by ox, oz, and sends workers to build it; the
     * segment in the middle of a new side, and any rebuilt where a gate stood, to be made a gate. False when there is
     * nothing missing, no room, or not the gold to keep margin of after.
     */
    private static boolean layWall(Game game, WorldServer world, Team team, State state, List<EntityUnit> workers,
        int side, int ox, int oz, long margin) {
        int[] from = state.ring[side];
        int[] to = state.ring[(side + 1) % state.ring.length];
        int[] ends = { from[0], from[1], to[0], to[1] };
        return layLine(game, world, team, state, workers, ends, ox, oz, true, state.wallBends[side] == null, margin);
    }

    /**
     * Lays out what is missing of a line of wall between ends (x1, z1, x2, z2), bent out by ox, oz, closed or not
     * (see {@link Walls#planWall}), and sends workers to build it; the segment in the middle of a fresh line, and any
     * rebuilt where a gate stood, to be made a gate. False when there is nothing missing, no room, it is not safe to,
     * or it has not the gold to keep margin of after.
     */
    private static boolean layLine(Game game, WorldServer world, Team team, State state, List<EntityUnit> workers,
        int[] ends, int ox, int oz, boolean closed, boolean fresh, long margin) {
        Walls.WallPlan plan = Buildings.get()
            .walls()
            .planWall(game, world, team, ends[0], ends[1], ends[2], ends[3], ox, oz, closed);
        if (plan.problem != null) {
            return false;
        }
        // Not straight back where the enemy just knocked its wall down, nor while enemy fighters stand by the gap.
        AiSiteMemory.Memory memory = state.siteMemory;
        if (memory.waiting(BuildingType.WALL, state.now)) {
            return false;
        }
        for (Buildings.Plan piece : plan.pieces) {
            if (!AiSiteMemory.safe(game, team, memory, state.now, piece)) {
                return false;
            }
        }
        Map<Resource, Long> cost = Walls.wallCost(plan.pieces.size());
        if (!affords(team, cost, margin)) {
            return false;
        }
        team.spend(cost);
        List<Building> sites = Buildings.get()
            .walls()
            .startWall(game, team, plan);
        List<Building> segments = new ArrayList<>();
        for (Building site : sites) {
            // A gate takes a full segment, not a post or a short one.
            if (site.type == BuildingType.WALL && site.sizeX >= WallLine.SIZE && site.sizeZ >= WallLine.SIZE) {
                segments.add(site);
                for (int[] spot : state.gateSpots) {
                    if (spot[0] == site.minX && spot[1] == site.minZ) {
                        state.gates.add(site.id);
                    }
                }
            }
        }
        if (fresh && !segments.isEmpty()) {
            Building gate = segments.get(segments.size() / 2);
            state.gates.add(gate.id);
            state.gateSpots.add(new int[] { gate.minX, gate.minZ });
        }
        for (Building site : sites) {
            AiSiteMemory.track(memory, site);
        }
        List<EntityUnit> builders = spareWorkers(workers, WALL_BUILDERS);
        for (int i = 0; i < sites.size(); i++) {
            Units.get()
                .orderBuild(builders, sites.get(i), i > 0);
        }
        WarOfTheGods.LOG
            .info("AI {} laid out {} pieces of wall with {} workers", team.getName(), sites.size(), builders.size());
        return true;
    }

    /**
     * The ring to wall its town in along: the middles of its towers by the town center in order round it, or null
     * while there are too few, or all on one side of the town center so a ring through them would leave it out.
     */
    private static int[][] ring(Game game, Team team, Building hall) {
        double cx = hall.getCenterX();
        double cz = hall.getCenterZ();
        List<Building> towers = new ArrayList<>();
        for (Building tower : game.getBuildings(team)) {
            if (tower.type == BuildingType.TOWER && tower.isComplete()
                && tower.distanceTo(cx, cz) <= AiPlayers.HOME_RANGE) {
                towers.add(tower);
            }
        }
        if (towers.size() < WALL_TOWERS) {
            return null;
        }
        towers.sort(Comparator.comparingDouble(tower -> Math.atan2(tower.getCenterZ() - cz, tower.getCenterX() - cx)));
        int[][] ring = new int[towers.size()][];
        for (int i = 0; i < towers.size(); i++) {
            Building tower = towers.get(i);
            Building next = towers.get((i + 1) % towers.size());
            double turn = Math.atan2(next.getCenterZ() - cz, next.getCenterX() - cx)
                - Math.atan2(tower.getCenterZ() - cz, tower.getCenterX() - cx);
            if (turn <= 0) {
                turn += 2 * Math.PI;
            }
            if (turn >= Math.PI) {
                return null;
            }
            ring[i] = new int[] { (int) Math.floor(tower.getCenterX()), (int) Math.floor(tower.getCenterZ()) };
        }
        return ring;
    }

    /** Makes the wall segments it meant for gates gates once they are built; forgets those that are gone. */
    static void makeGates(Game game, WorldServer world, State state) {
        for (int i = state.gates.size() - 1; i >= 0; i--) {
            Building wall = game.getBuilding(state.gates.get(i));
            if (wall == null || wall.type != BuildingType.WALL) {
                state.gates.remove(i);
            } else if (Walls.gateProblem(wall) == null) {
                Buildings.get()
                    .walls()
                    .makeGate(game, world, wall);
                state.gates.remove(i);
            }
        }
    }

    /** The houses of the team's god. */
    private static BuildingType[] godsBuildings(Team team) {
        switch (team.getFaction()) {
            case ZAMORAK:
                return new BuildingType[] { BuildingType.CHAOS_TEMPLE };
            case BANDOS:
                return new BuildingType[] { BuildingType.BANDOS_TEMPLE };
            case ARMADYL:
                return new BuildingType[] { BuildingType.ARMADYL_TEMPLE, BuildingType.OBSERVATORY, BuildingType.ROOST };
            default:
                return new BuildingType[] { BuildingType.MONASTERY, BuildingType.WIZARDS_TOWER };
        }
    }

    /** The fortress of the team's god. */
    static BuildingType fortressOf(Team team) {
        switch (team.getFaction()) {
            case ZAMORAK:
                return BuildingType.BLACK_KNIGHTS_FORTRESS;
            case BANDOS:
                return BuildingType.BANDOS_BASTION;
            case ARMADYL:
                return BuildingType.ARMADYL_EYRIE;
            default:
                return BuildingType.WHITE_KNIGHTS_FORTRESS;
        }
    }

    /** What the team builds for a house or a barracks: Bandos's goblin caves and war pits, Armadyl's tower houses. */
    private static BuildingType own(Team team, BuildingType type) {
        if (team.getFaction() == Faction.ARMADYL && type == BuildingType.HOUSE) {
            return BuildingType.TOWER_HOUSE;
        }
        if (team.getFaction() == Faction.BANDOS) {
            if (type == BuildingType.HOUSE) {
                return BuildingType.GOBLIN_CAVE;
            }
            if (type == BuildingType.BARRACKS) {
                return BuildingType.WAR_PIT;
            }
        }
        return type;
    }

    /** Whether the team's god lets it build the type at all. */
    private static boolean wants(Team team, BuildingType type) {
        return !type.shunnedBy(team.getFaction());
    }

    /** Whether the team can pay the cost and keep the margin of each resource it costs. */
    static boolean affords(Team team, Map<Resource, Long> cost, long margin) {
        for (Map.Entry<Resource, Long> entry : cost.entrySet()) {
            if (team.getResource(entry.getKey()) < entry.getValue() + margin) {
                return false;
            }
        }
        return true;
    }

    /**
     * Starts researching the first upgrade it wants that one of its buildings can research now and it can pay for;
     * with gold scarce, diamond pickaxes and tunnel mining before all else, so it can dig quarries.
     */
    static void research(Game game, Team team, State state) {
        boolean walls = AiCounts.count(game, team, BuildingType.WALL, false) > 0;
        List<Upgrade> order = new ArrayList<>();
        if (!team.has(Upgrade.TUNNEL_MINING) && goldScarce(game, team, state)) {
            order.add(Upgrade.DIAMOND_PICKAXES);
            order.add(Upgrade.TUNNEL_MINING);
        }
        order.addAll(Arrays.asList(RESEARCH_ORDER));
        for (Upgrade upgrade : order) {
            if (team.has(upgrade) || game.getAge(team) < upgrade.level
                || !walls && (upgrade == Upgrade.STONE_WALLS || upgrade == Upgrade.CITADEL_WALLS)) {
                continue;
            }
            for (Building building : game.getBuildings(team)) {
                if (building.type != upgrade.at || Research.researchProblem(game, building, upgrade) != null) {
                    continue;
                }
                if (!affords(team, upgrade.cost(), AiPlayers.RESEARCH_MARGIN) || !team.spend(upgrade.cost())) {
                    // It waits for this one rather than spend on those after it.
                    return;
                }
                building.startResearch(upgrade.id);
                WarOfTheGods.LOG.info("AI {} is researching {}", team.getName(), upgrade.displayName.toLowerCase());
                return;
            }
        }
    }

    /**
     * Trades a lot at its market now and then. Short of gold for going up an age, or once its gold mines run low, it
     * sells whichever of food and wood it has most to spare over what it is saving for, while the market still pays
     * fairly for it; short of food or wood with gold to spare, it buys some, while the price is not too steep.
     */
    static void trade(Game game, Team team, State state, Building hall) {
        // In a deathmatch there is nothing to trade for.
        if (team.hasInfiniteResources() || state.now - state.lastTrade < AiPlayers.TRADE_TICKS
            || AiCounts.count(game, team, BuildingType.MARKET, true) == 0) {
            return;
        }
        Map<Resource, Long> goal = new EnumMap<>(Resource.class);
        if (game.getAge(team) < 3 && Research.levelUpProblem(game, hall) == null) {
            goal.putAll(hall.type.upgradeCost(hall.getLevel() + 1));
        }
        long gold = team.getResource(Resource.GOLD);
        long goldWanted = Math
            .max(goal.getOrDefault(Resource.GOLD, 0L), goldScarce(game, team, state) ? TRADE_GOLD : 0);
        if (gold < goldWanted) {
            Resource best = null;
            long bestSpare = 0;
            for (Resource good : Market.GOODS) {
                long spare = team.getResource(good) - goal.getOrDefault(good, 0L) - TRADE_KEEP;
                if (spare >= Config.marketLot && spare > bestSpare && team.marketSellGain(good) >= TRADE_MIN_SELL) {
                    best = good;
                    bestSpare = spare;
                }
            }
            if (best != null) {
                long gain = team.marketSellGain(best);
                if (team.sellToMarket(best)) {
                    state.lastTrade = state.now;
                    WarOfTheGods.LOG
                        .info("AI {} sold {} {} for {} gold", team.getName(), Config.marketLot, best.id, gain);
                }
            }
            return;
        }
        for (Resource good : Market.GOODS) {
            long cost = team.marketBuyCost(good);
            if (team.getResource(good) < Math.max(goal.getOrDefault(good, 0L), TRADE_LOW) && cost <= TRADE_MAX_BUY
                && gold - cost >= goldWanted + TRADE_GOLD_KEEP
                && team.buyFromMarket(good)) {
                state.lastTrade = state.now;
                WarOfTheGods.LOG
                    .info("AI {} bought {} {} for {} gold", team.getName(), Config.marketLot, good.id, cost);
                return;
            }
        }
    }

    /**
     * Sends workers to repair its damaged buildings that no enemy is at, most damaged first, a few workers at a time.
     */
    static void repair(Game game, WorldServer world, Team team, List<EntityUnit> workers) {
        int repairing = 0;
        List<Building> damaged = new ArrayList<>();
        for (Building building : game.getBuildings(team)) {
            if (building.isDamaged()) {
                damaged.add(building);
                repairing += assigned(workers, building);
            }
        }
        damaged.sort(
            (a, b) -> Double
                .compare(a.getHealth() / (double) a.getMaxHealth(), b.getHealth() / (double) b.getMaxHealth()));
        for (Building building : damaged) {
            int wanted = REPAIRERS - assigned(workers, building);
            if (wanted <= 0 || repairing >= MAX_REPAIRERS
                || Units.get()
                    .findEnemyNear(
                        world,
                        team,
                        building.getCenterX(),
                        building.groundY + 1,
                        building.getCenterZ(),
                        REPAIR_DANGER_RANGE)
                    != null) {
                continue;
            }
            List<EntityUnit> repairers = spareWorkers(workers, Math.min(wanted, MAX_REPAIRERS - repairing));
            int sent = Units.get()
                .orderBuild(repairers, building);
            repairing += sent;
            if (sent > 0) {
                WarOfTheGods.LOG
                    .info("AI {} sent {} workers to repair {}", team.getName(), sent, building.describe(game));
            }
        }
    }

    /** Its workers sent to build or repair the building, whether there yet or on the way. */
    private static int assigned(List<EntityUnit> workers, Building building) {
        int count = 0;
        for (EntityUnit worker : workers) {
            count += worker.getOrder() == EntityUnit.Order.BUILD && worker.getBuildingId() == building.id ? 1 : 0;
        }
        return count;
    }

    /**
     * Has its workers near where one of them was just hit by an enemy team run to the nearest of its town centers and
     * storehouses that is clear of the attacker, and leaves them out of work a while, so the fighters it sends there
     * can deal with the enemy first.
     */
    static void flee(Game game, Team team, Building hall, List<EntityUnit> workers, State state) {
        state.fled.entrySet()
            .removeIf(
                entry -> !entry.getKey()
                    .isEntityAlive() || state.now - entry.getValue() >= FLEE_TICKS);
        for (AttackAlerts.Attack attack : state.attacks) {
            EntityLivingBase attacker = attack.attacker;
            if (attack.victim == null || !attack.victim.isWorker() || attacker == null || !attacker.isEntityAlive()) {
                continue;
            }
            double[] safe = { hall.getCenterX(), hall.getCenterZ() };
            double best = Double.MAX_VALUE;
            for (Building refuge : game.getBuildings(team)) {
                if ((refuge.type == BuildingType.TOWN_HALL || refuge.type == BuildingType.STOREHOUSE)
                    && refuge.isComplete()
                    && refuge.distanceTo(attacker.posX, attacker.posZ) > 2 * AiPlayers.RAID_RANGE
                    && refuge.distanceTo(attack.x, attack.z) < best) {
                    safe = new double[] { refuge.getCenterX(), refuge.getCenterZ() };
                    best = refuge.distanceTo(attack.x, attack.z);
                }
            }
            List<EntityUnit> running = new ArrayList<>();
            for (EntityUnit worker : workers) {
                if (AiCounts.distance(worker, attack.x, attack.z) <= FLEE_RANGE && !state.fled.containsKey(worker)) {
                    running.add(worker);
                    state.fled.put(worker, state.now);
                }
            }
            if (!running.isEmpty()) {
                Units.get()
                    .orderMove(running, safe[0], safe[1]);
                WarOfTheGods.LOG.info(
                    "AI {} has {} workers run from {}",
                    team.getName(),
                    running.size(),
                    attacker.getCommandSenderName()
                        .replaceAll("\u00a7.", ""));
            }
        }
    }

    /**
     * Sends a worker to every building site nobody is building, but to unbuilt wall only while fewer than a couple
     * are on it, as each goes on along the wall by itself.
     */
    static void staffSites(Game game, Team team, List<EntityUnit> workers) {
        int onWalls = 0;
        for (EntityUnit worker : workers) {
            Building site = worker.getOrder() == EntityUnit.Order.BUILD ? game.getBuilding(worker.getBuildingId())
                : null;
            onWalls += site != null && site.type.isWall() && !site.isComplete() ? 1 : 0;
        }
        for (Building site : game.getBuildings(team)) {
            if (site.type.isWall() && !site.isComplete()) {
                if (onWalls < WALL_BUILDERS && assigned(workers, site) == 0) {
                    onWalls += Units.get()
                        .orderBuild(spareWorkers(workers, 1), site);
                }
                continue;
            }
            if (!site.isComplete() && Buildings.countBuilders(site) == 0 && assigned(workers, site) == 0) {
                Units.get()
                    .orderBuild(spareWorkers(workers, 1), site);
            }
        }
    }

    /**
     * Puts idle workers on whichever of food, wood and gold has the fewest workers for its share, and moves a worker
     * a look from what has the most workers over its share to what has the most too few, so the share comes right
     * again once what ran short, such as trees, is found.
     */
    static void gather(Game game, WorldServer world, Team team, Building hall, List<EntityUnit> workers, State state) {
        int[] on = new int[Resource.values().length];
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit worker : workers) {
            Resource resource = resourceOf(game, worker);
            if (resource != null) {
                on[resource.ordinal()]++;
            } else if (worker.getOrder() == EntityUnit.Order.IDLE && !state.fled.containsKey(worker)) {
                idle.add(worker);
            }
        }
        double[] share = game.getAge(team) >= 2 ? SHARE_LATER : SHARE_AGE_1;
        int[] sent = new int[Resource.values().length];
        for (EntityUnit worker : idle) {
            Resource best = null;
            for (Resource resource : Resource.GATHERED) {
                if (best == null || on[resource.ordinal()] / share[resource.ordinal()]
                    < on[best.ordinal()] / share[best.ordinal()]) {
                    best = resource;
                }
            }
            // Where there is nothing of it to gather, the others in turn.
            Resource[] tries = { best, Resource.WOOD, Resource.GOLD, Resource.FOOD };
            for (Resource resource : tries) {
                if (sendTo(game, world, team, hall, worker, resource, state)) {
                    on[resource.ordinal()]++;
                    sent[resource.ordinal()]++;
                    break;
                }
            }
        }
        rebalance(game, world, team, hall, workers, state, on, share);
        if (sent[0] + sent[1] + sent[2] > 0) {
            WarOfTheGods.LOG.info(
                "AI {} put idle workers to work: {} on food, {} on wood, {} on gold",
                team.getName(),
                sent[Resource.FOOD.ordinal()],
                sent[Resource.WOOD.ordinal()],
                sent[Resource.GOLD.ordinal()]);
        }
    }

    private static void rebalance(Game game, WorldServer world, Team team, Building hall, List<EntityUnit> workers,
        State state, int[] on, double[] share) {
        int total = on[0] + on[1] + on[2];
        Resource over = null;
        Resource under = null;
        for (Resource resource : Resource.GATHERED) {
            double off = on[resource.ordinal()] - share[resource.ordinal()] * total;
            if (off >= 2 && (over == null || off > on[over.ordinal()] - share[over.ordinal()] * total)) {
                over = resource;
            }
            if (off <= -2 && (under == null || off < on[under.ordinal()] - share[under.ordinal()] * total)) {
                under = resource;
            }
        }
        if (over == null || under == null) {
            return;
        }
        for (EntityUnit worker : workers) {
            // Not one carrying home what it has gathered.
            if (resourceOf(game, worker) == over && !worker.isDelivering()) {
                if (sendTo(game, world, team, hall, worker, under, state)) {
                    WarOfTheGods.LOG.info(
                        "AI {} moved a worker from {} to {}",
                        team.getName(),
                        over.displayName.toLowerCase(),
                        under.displayName.toLowerCase());
                }
                return;
            }
        }
    }

    private static boolean sendTo(Game game, WorldServer world, Team team, Building hall, EntityUnit worker,
        Resource resource, State state) {
        List<EntityUnit> one = new ArrayList<>();
        one.add(worker);
        double x = hall.getCenterX();
        double z = hall.getCenterZ();
        switch (resource) {
            case FOOD: {
                Building farm = workplaceWithRoom(game, team, BuildingType.FARM);
                if (farm != null) {
                    return Units.get()
                        .orderBuild(one, farm) > 0;
                }
                // Mushrooms, where they grow (all the food there is round a town on Forinthry), before the hunt.
                int[] mushroom = Trees.nearestOnly(world, game, x, z, HUNT_RANGE, true);
                if (mushroom != null && Units.get()
                    .orderChop(one, mushroom[0], mushroom[1], mushroom[2]) > 0) {
                    Trees.track(world, game, mushroom[0], mushroom[1], mushroom[2]);
                    return true;
                }
                Hunting.Carcass carcass = Hunting.nearest(x, z, HUNT_RANGE);
                if (carcass != null && carcass.getFood() > 0) {
                    return Units.get()
                        .orderCarve(one, carcass) > 0;
                }
                EntityLiving animal = nearestAnimal(game, world, x, z);
                return animal != null && Units.get()
                    .orderHunt(one, animal) > 0;
            }
            case WOOD: {
                int[] tree = nearestTree(game, world, team, x, z, state);
                if (tree == null || Units.get()
                    .orderChop(one, tree[0], tree[1], tree[2]) == 0) {
                    return false;
                }
                Trees.track(world, game, tree[0], tree[1], tree[2]);
                return true;
            }
            default: {
                // A quarry it dug with room first: it never runs out.
                Building quarry = workplaceWithRoom(game, team, BuildingType.QUARRY);
                if (quarry != null && Units.get()
                    .orderBuild(one, quarry) > 0) {
                    return true;
                }
                GoldMine mine = goldMine(game, team, state, x, z);
                return mine != null && Units.get()
                    .orderMine(one, mine) > 0;
            }
        }
    }

    /**
     * The tree it chops next for wood, never a mushroom: the nearest to the town center, else by one of its
     * storehouses, else round trees it found further off, looking for those now and then as far again; or null.
     */
    private static int[] nearestTree(Game game, WorldServer world, Team team, double x, double z, State state) {
        int[] tree = Trees.nearestOnly(world, game, x, z, TREE_RANGE, false);
        if (tree != null) {
            return tree;
        }
        for (Building store : game.getBuildings(team)) {
            if (store.type == BuildingType.STOREHOUSE && store.isComplete()) {
                tree = Trees.nearestOnly(world, game, store.getCenterX(), store.getCenterZ(), STORE_TREE_RANGE, false);
                if (tree != null) {
                    return tree;
                }
            }
        }
        if (state.forest != null) {
            tree = Trees.nearestOnly(world, game, state.forest[0] + 0.5, state.forest[2] + 0.5, FOREST_RANGE, false);
            state.forest = tree;
            if (tree != null) {
                return tree;
            }
        }
        if (state.now - state.lastFarTreeSearch < AiPlayers.FAR_TREE_TICKS) {
            return null;
        }
        state.lastFarTreeSearch = state.now;
        state.forest = Trees.nearestOnly(world, game, x, z, AiPlayers.FAR_TREE_RANGE, false);
        if (state.forest != null) {
            WarOfTheGods.LOG.info(
                "AI {} found trees {} blocks from its town center",
                team.getName(),
                (int) Math.sqrt(
                    (state.forest[0] - x) * (state.forest[0] - x) + (state.forest[2] - z) * (state.forest[2] - z)));
        }
        return state.forest;
    }

    /**
     * The gold mine with gold left nearest the town center or one of its finished storehouses, passing over those it
     * has seen an enemy building by while any other is left; or null.
     */
    private static GoldMine goldMine(Game game, Team team, State state, double x, double z) {
        List<Building> stores = new ArrayList<>();
        for (Building store : game.getBuildings(team)) {
            if (store.type == BuildingType.STOREHOUSE && store.isComplete()) {
                stores.add(store);
            }
        }
        GoldMine best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Site site : state.sites) {
            if (site.mine == null || site.hold < 0) {
                continue;
            }
            double distance = site.mine.distanceTo(x, z);
            for (Building store : stores) {
                distance = Math.min(distance, site.mine.distanceTo(store.getCenterX(), store.getCenterZ()));
            }
            if (distance < bestDistance) {
                best = site.mine;
                bestDistance = distance;
            }
        }
        return best != null ? best : Units.nearestMine(game, x, z, Double.MAX_VALUE);
    }

    /**
     * What the worker is gathering, or null if it is gathering nothing: picking mushrooms is food, not wood, and
     * working a quarry is gold, not food.
     */
    private static Resource resourceOf(Game game, EntityUnit worker) {
        switch (worker.getOrder()) {
            case HUNT:
                return Resource.FOOD;
            case WORK: {
                Building workplace = game.getBuilding(worker.getBuildingId());
                return workplace != null && workplace.type == BuildingType.QUARRY ? Resource.GOLD : Resource.FOOD;
            }
            case CHOP:
                return worker.isHarvesting() ? Resource.FOOD : Resource.WOOD;
            case MINE:
                return Resource.GOLD;
            default:
                return null;
        }
    }

    /** One of its farms or quarries, as asked, that has room for another worker; or null. */
    private static Building workplaceWithRoom(Game game, Team team, BuildingType type) {
        for (Building workplace : game.getBuildings(team)) {
            // Counting workers on their way there and carrying from it, not only those at it, so it sends no more
            // than it takes.
            if (workplace.type == type && Units.takesWorkers(workplace) && Units.hasRoom(workplace)) {
                return workplace;
            }
        }
        return null;
    }

    private static EntityLiving nearestAnimal(Game game, WorldServer world, double x, double z) {
        EntityLiving best = null;
        double bestDistance = HUNT_RANGE * HUNT_RANGE;
        for (EntityLiving mob : Units.get()
            .getMobs(game, world)) {
            if (Hunting.foodOf(mob) <= 0) {
                continue;
            }
            double dx = mob.posX - x;
            double dz = mob.posZ - z;
            if (dx * dx + dz * dz < bestDistance) {
                best = mob;
                bestDistance = dx * dx + dz * dz;
            }
        }
        return best;
    }

    /** Up to count workers to take off what they are doing: idle ones first, then woodcutters. */
    private static List<EntityUnit> spareWorkers(List<EntityUnit> workers, int count) {
        List<EntityUnit> spare = new ArrayList<>();
        for (EntityUnit.Order order : new EntityUnit.Order[] { EntityUnit.Order.IDLE, EntityUnit.Order.CHOP }) {
            for (EntityUnit worker : workers) {
                if (spare.size() < count && worker.getOrder() == order) {
                    spare.add(worker);
                }
            }
        }
        return spare;
    }

    /** Priests at each chaos temple, as many as pray there for favor, and monks at a monastery. */
    private static final int PRIESTS_WANTED = Worship.PRIESTS_PER_TEMPLE;
    private static final int MONKS_WANTED = 4;

    /**
     * Trains chaos priests to pray at its chaos temples, goblin priests at its Bandos temples, or monks at its
     * monastery, for its god's favor.
     */
    static void trainWorshippers(Game game, Team team) {
        for (Building building : game.getBuildings(team)) {
            UnitKind kind = building.type == BuildingType.CHAOS_TEMPLE ? UnitKind.CHAOS_PRIEST
                : building.type == BuildingType.BANDOS_TEMPLE ? UnitKind.GOBLIN_PRIEST
                    : building.type == BuildingType.ARMADYL_TEMPLE ? UnitKind.ARMADYL_PRIEST
                        : building.type == BuildingType.MONASTERY ? UnitKind.MONK : null;
            if (kind == null || !building.isComplete()
                || building.getQueue()
                    .size() >= AiPlayers.QUEUE
                || Training.room(game, team) <= 0) {
                continue;
            }
            int wanted = kind == UnitKind.MONK ? MONKS_WANTED
                : PRIESTS_WANTED * AiCounts.count(game, team, building.type, true);
            int have = AiCounts.queued(game, team, kind);
            for (EntityUnit unit : Units.get()
                .getUnits(team)) {
                have += unit.getKind() == kind ? 1 : 0;
            }
            if (have < wanted && team.spend(kind.cost())) {
                building.enqueue(kind, true);
            }
        }
    }
}
