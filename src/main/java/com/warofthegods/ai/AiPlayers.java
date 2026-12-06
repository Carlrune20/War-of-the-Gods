package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Perf;
import com.warofthegods.game.SafeMode;
import com.warofthegods.game.Team;
import com.warofthegods.rts.AttackAlerts;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * A simple computer player. Every two seconds it looks over each team an op handed to it with /rts ai or the new
 * game lobby and gives the orders a player could. On a team with people on it, it plays alongside them as one more
 * player, commanding only the units it trained itself and sharing the team's resources. It trains workers and spreads
 * them over food, wood and gold, puts up houses, farms and barracks near its town center, takes its town into the next
 * age, trains warriors and archers, sends them on an attack move at the nearest enemy every few minutes and pulls
 * them back when its town center is attacked. It also puts up a storehouse and an armory and researches their
 * upgrades, builds its god's knights' fortress in Age III and trains knights and the hero there, sends workers to
 * repair damaged buildings once no enemy is at them, and spends what it has to spare on more barracks, towers and
 * houses. It puts storehouses by the forests and gold mines its workers gather far from home, walls its town between
 * its towers with a gate in each side, takes free settlements with more town centers and puts a barracks and a tower
 * by each. Its fighters at home gather in a box between its town and the enemy, and its attacks set out as one army
 * and march in box or line formation behind one leader, who finds the way for all of them.
 *
 * <p>
 * It fights over the map, not only at the enemy's town: it claims the gold mines on its side of the map and in the
 * middle with a storehouse and a tower, a few more each age, and sends an escort out with the workers; its attacks go
 * at the enemy buildings it has seen away from the enemy's main base, or, knowing of none, to hold the free gold mine
 * or settlement on the front between them, and only its fourth attack and every other one after go at the main base.
 * Fighters it has out march in groups at enemy buildings near them, or home to join the next attack when too few are
 * left to fight on, it sends a group of the fighters nearest to any of its buildings away from home that an enemy team
 * comes at, and after its first attack it sends its fastest fighters now and then to raid an enemy storehouse, farm or
 * mine. It lays out a few buildings at once and, with
 * resources to spare, keeps adding barracks, archery ranges, stables, towers, town centers and fortresses, spread over
 * its town centers and outposts.
 *
 * <p>
 * It plays by the fog of war: it attacks only enemy buildings its units or buildings have come near, and while it
 * knows of none it sends scouts, cavalry first, to where the enemy teams' bases are, which every player knows from the
 * team list, and on from one unexplored part of the map to the next until they find the enemy. Its
 * Sir Tradigee puts up the protection prayer against what most of the enemies around him fight with, and from then
 * on switches only to the one against what he is hit with. Playing
 * Zamorak, it raises a stone circle once it has dark wizards, keeps four of them standing at it and summons lesser
 * demons there when it has the favor; playing Saradomin, its monks earn favor and its wizards' tower trains blue
 * wizards. Once it has walls it researches stone and then citadel walls. When the gold mines round its town centers and
 * storehouses run low or out, it researches tunnel mining and digs quarries into the mined out mines near home, and
 * puts its gold workers at them. It pays for everything like a player and gets no bonuses.
 *
 * <p>
 * Handed a team only to run its economy, it commands all the team's workers, whoever trained them, and nothing else:
 * it trains workers, shares them over food, wood and gold, puts up houses, storehouses and farms, staffs building
 * sites nobody is at and repairs. The players lead the army, take the town into the next age and research, and may
 * still order any worker about; it puts a worker back to gathering once it stands idle.
 */
public final class AiPlayers {

    /** Ticks between looking over the computer's teams. */
    private static final int THINK_TICKS = 40;
    /** Fighters this close to the town center are at home; farther off they are out attacking. */
    static final double HOME_RANGE = 40;
    /** Fewest ticks between attacks. */
    static final int WAVE_TICKS = 20 * 150;
    /** Most fighters it trains. */
    static final int MAX_FIGHTERS = 40;
    /** Most units it keeps waiting in a building's training queue. */
    static final int QUEUE = 2;
    /** Fighters it has before it saves up for a knights' fortress rather than train more. */
    private static final int FORTRESS_FIGHTERS = 8;
    /** Of each resource a building or upgrade costs, how much more it keeps in hand after paying for it. */
    static final long RESEARCH_MARGIN = 50;
    /** Ticks between its trades at the market, a lot at a time. */
    static final int TRADE_TICKS = 200;
    /** Blocks from the town center it looks for trees when none stand nearer, and how often, in ticks. */
    static final int FAR_TREE_RANGE = 128;
    static final int FAR_TREE_TICKS = 20 * 30;
    /** Blocks round a gold mine or settlement a team's building holds it within. */
    static final double CLAIM_RANGE = 32;
    /** Fighters in a raid, and fewest ticks between raids. */
    static final int RAID_SIZE = 6;
    static final int RAID_TICKS = 20 * 180;
    /** Blocks from where a raid is headed its raiders look for workers to kill, and most ticks a raid goes on. */
    static final double RAID_RANGE = 24;
    static final int RAID_MAX_TICKS = 20 * 120;

    /** What the computer remembers about a team between looks; lost on a restart, which does no harm. */
    static final class State {

        int lastWave = -WAVE_TICKS;
        int waves;
        /** Whether no spot near the town center fits a knights' fortress, so it stops waiting to build one. */
        boolean noFortressSpot;
        /**
         * Its god's buildings no spot near home fit last time it looked, such as a roost on flat ground, with the tick
         * it looks again; meanwhile it goes on to what it needs after them.
         */
        final Map<BuildingType, Integer> noSpotUntil = new HashMap<>();
        /** The AI's tick, as of its last turn. */
        int now;
        /** Its tick when it last traded at a market. */
        int lastTrade = -TRADE_TICKS;
        /** The foot of a tree it found far from home, round which it chops; null when it knows of none. */
        int[] forest;
        int lastFarTreeSearch = -FAR_TREE_TICKS;
        /**
         * The corners of the ring of wall it puts round its town, the middles of its towers in order round the town
         * center when it started walling; null until then.
         */
        int[][] ring;
        /**
         * For each side of the ring, how its wall was bent out (x, z) once laid out, to lay out what was knocked down
         * of it again the same way; null while not yet laid out.
         */
        int[][] wallBends;
        /** For each side of the ring, when it last found no room to wall it. */
        int[] wallTried;
        int lastBreachCheck;
        /** Wall segments it makes gates of once they are built, by building id. */
        final List<Integer> gates = new ArrayList<>();
        /** Where its gates go, as the min x, min z of each, to make a gate again of wall rebuilt there. */
        final List<int[]> gateSpots = new ArrayList<>();
        /** The fighters marching on an attack in formation, and the formation. */
        final List<EntityUnit> march = new ArrayList<>();
        Units.Formation marchFormation;
        /** The map's cells its units and buildings have come near, FOG_CELL blocks across from minX, minZ. */
        boolean[] explored;
        int minX;
        int minZ;
        int columns;
        int rows;
        /** Enemy buildings it has seen, by id: the only ones it attacks. */
        final Set<Integer> knownBuildings = new HashSet<>();
        /** The units out finding the enemy while it knows of no enemy building, and the spot each is headed for. */
        final Map<EntityUnit, double[]> scouts = new HashMap<>();
        /** Times scouts stopped short of each spot, by its cell. */
        final Map<Integer, Integer> scoutTries = new HashMap<>();
        /** Dark wizards it keeps at its stone circle to summon lesser demons. */
        final List<EntityUnit> summoners = new ArrayList<>();
        /** The gold mines and free settlements of the map, and who holds each as far as it knows, as of this look. */
        final List<Site> sites = new ArrayList<>();
        /** Where the marching army goes to hold the front, rather than at a building; null for a building. */
        double[] marchSpot;
        /** Where the marching army was last sent; null when it is yet to be. */
        double[] marchGoal;
        /** The fighters at home it last sent to gather at the gathering spot, and when. */
        final Set<EntityUnit> rallying = new HashSet<>();
        int lastRally = -20 * 60;
        /** Whether the marching army, and whether its fighters out from home, may go at an enemy's main base. */
        boolean marchAssault;
        boolean assaulting;
        /** Where to send an escort, where it laid out a building far from home, and when; null for nowhere. */
        double[] escortTo;
        int escortTick;
        int lastRaid = -RAID_TICKS;
        /** The fighters out on a raid, where they are headed and when they set out. */
        final List<EntityUnit> raiders = new ArrayList<>();
        double[] raidSpot;
        /** When it last sent fighters to each part of the map it was attacked in, by DEFEND_CELL square. */
        final Map<Long, Integer> defended = new HashMap<>();
        /** Workers that ran from an attack, and when. */
        final Map<EntityUnit, Integer> fled = new HashMap<>();
        /** The attacks on the team since its last look. */
        List<AttackAlerts.Attack> attacks = new ArrayList<>();
        /** Where enemies attacked it from near home lately, as x, z and weight, to wall that way. */
        final List<double[]> wallThreats = new ArrayList<>();
        /** The short walls screening its outposts, by outpost building id, as x1, z1, x2, z2. */
        final Map<Integer, int[]> screens = new HashMap<>();
        /** Outposts it found no room to screen, and when it last laid a screen out. */
        final Set<Integer> screenTried = new HashSet<>();
        int lastScreenTry = -20 * 120;
                /** Its building sites, and where and of what type the enemy knocked them down lately. */
        final AiSiteMemory.Memory siteMemory = new AiSiteMemory.Memory();
    }

    /** A gold mine with gold left or a free settlement: what the teams contest. */
    static final class Site {

        final double x;
        final double z;
        /** The gold mine, or null for a settlement. */
        final GoldMine mine;
        /** 1 when a building of its own or an ally's stands by it, -1 when an enemy building it has seen does, or 0. */
        int hold;

        Site(double x, double z, GoldMine mine) {
            this.x = x;
            this.z = z;
            this.mine = mine;
        }
    }

    private final Map<String, State> states = new HashMap<>();
    private int gameNumber;
    private int ticks;

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        long start = Perf.start();
        tick(event);
        Perf.end(Perf.Section.AI_PLAYERS, start);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % SafeMode.stretch(THINK_TICKS) != 0) {
            return;
        }
        Game game = DimensionManager.getWorld(0) == null ? null : GameManager.getGame();
        WorldServer world = DimensionManager.getWorld(GameWorld.dimensionId());
        if (game == null || world == null || game.isOver()) {
            states.clear();
            return;
        }
        if (game.getNumber() != gameNumber) {
            states.clear();
            AttackAlerts.get()
                .clear();
            gameNumber = game.getNumber();
        }
        for (Team team : game.getTeams()) {
            if (team.isAi() && !team.isDefeated()) {
                think(game, world, team, states.computeIfAbsent(team.getId(), id -> new State()));
            }
        }
    }

    private void think(Game game, WorldServer world, Team team, State state) {
        state.now = ticks;
        Building hall = AiCounts.finishedTownCenter(game, team);
        if (hall == null) {
            return;
        }
        state.attacks = AttackAlerts.get()
            .take(team);
        AiSiteMemory.update(game, team, state.siteMemory, state.now);
        if (team.isAiEconomy()) {
            runEconomy(game, world, team, state, hall);
            return;
        }
        List<EntityUnit> workers = new ArrayList<>();
        List<EntityUnit> fighters = new ArrayList<>();
        // Playing alongside people, it commands only the units it trained; on its own, the whole team's.
        boolean alongsidePlayers = !team.getMembers()
            .isEmpty();
        List<EntityUnit> all = Units.get()
            .getUnits(team);
        // Units a player took over still count towards how many it has, though it leaves them be.
        int workerCount = 0;
        int fighterCount = 0;
        for (EntityUnit unit : all) {
            // Priests and monks only pray, and are left where they are; goblin priests too, though they can fight.
            if ((!alongsidePlayers || unit.isAiControlled()) && (unit.isWorker() || unit.getKind()
                .fights()
                && !unit.getKind()
                    .praysAtTemple())) {
                if (unit.isWorker()) {
                    workerCount++;
                } else {
                    fighterCount++;
                }
                if (!heldByPlayer(unit)) {
                    (unit.isWorker() ? workers : fighters).add(unit);
                }
            }
        }
        letGo(state);
        AiScouting.explore(game, team, state, all);
        AiScouting.survey(game, team, state);
        AiGods.summon(game, world, team, state, hall, fighters);
        fighters.removeAll(state.summoners);
        AiGods.pray(game, world, team, fighters);
        AiEconomy.flee(game, team, hall, workers, state);
        AiEconomy.trainWorkers(game, team, hall, workerCount);
        boolean saving = AiEconomy.advanceAge(game, team, hall, workerCount, fighterCount);
        // In Age III, with a few fighters to hold the town, it saves up for its knights' fortress before more of them.
        boolean savingForFortress = !saving && !state.noFortressSpot
            && game.getAge(team) >= 3
            && AiCounts.count(game, team, AiEconomy.fortressOf(team), false) == 0
            && fighterCount >= FORTRESS_FIGHTERS;
        AiEconomy.build(game, world, team, state, hall, workers, saving, fighterCount, false);
        AiEconomy.wall(game, world, team, state, hall, workers, !saving && !savingForFortress, ticks);
        AiEconomy.makeGates(game, world, state);
        AiEconomy.staffSites(game, team, workers);
        AiEconomy.repair(game, world, team, workers);
        AiEconomy.gather(game, world, team, hall, workers, state);
        AiEconomy.trade(game, team, state, hall);
        if (!saving && !savingForFortress) {
            AiEconomy.research(game, team, state);
            AiArmy.trainFighters(game, team, state, fighterCount);
            AiEconomy.trainWorshippers(game, team);
        }
        AiArmy.fight(game, world, team, hall, fighters, state);
        AiScouting.scout(game, team, hall, fighters, state);
    }

    /** Runs only the team's economy, with every worker the team has, and leaves the rest to its players. */
    private static void runEconomy(Game game, WorldServer world, Team team, State state, Building hall) {
        List<EntityUnit> workers = new ArrayList<>();
        int workerCount = 0;
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.isWorker()) {
                workerCount++;
                if (!heldByPlayer(unit)) {
                    workers.add(unit);
                }
            }
        }
        letGo(state);
        AiEconomy.flee(game, team, hall, workers, state);
        AiEconomy.trainWorkers(game, team, hall, workerCount);
        AiEconomy.build(game, world, team, state, hall, workers, false, 0, true);
        AiEconomy.staffSites(game, team, workers);
        AiEconomy.repair(game, world, team, workers);
        AiEconomy.gather(game, world, team, hall, workers, state);
    }

    /**
     * Whether a player has taken the unit over and it is still busy with their orders; once it stands idle again the
     * computer has it back.
     */
    private static boolean heldByPlayer(EntityUnit unit) {
        if (unit.isCommanded() && unit.getOrder() == EntityUnit.Order.IDLE) {
            unit.setCommanded(false);
        }
        return unit.isCommanded();
    }

    /** Forgets the units players took over from its marches, scouting, raids, summoning and flight. */
    private static void letGo(State state) {
        state.march.removeIf(EntityUnit::isCommanded);
        state.raiders.removeIf(EntityUnit::isCommanded);
        state.rallying.removeIf(EntityUnit::isCommanded);
        state.summoners.removeIf(EntityUnit::isCommanded);
        state.scouts.keySet()
            .removeIf(EntityUnit::isCommanded);
        state.fled.keySet()
            .removeIf(EntityUnit::isCommanded);
    }

}
