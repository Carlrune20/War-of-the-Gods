package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.WorldServer;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.ai.AiPlayers.State;
import com.warofthegods.building.Buildings;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.rts.AttackAlerts;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;

/**
 * The computer player's army: its attacks and marches, answering attacks on its buildings, raids on the enemy's
 * workers and escorts for its own.
 */
final class AiArmy {

    /** Enemies this close to the town center are attacking it. */
    private static final double DANGER_RANGE = 32;

    /** Fighters away from home attack an enemy building this close, rather than walk up to it. */
    private static final double SIEGE_RANGE = 24;

    /** Fighters the first attack takes; each attack after takes this many more, up to the most it waits for. */
    private static final int FIRST_WAVE = 10;
    private static final int WAVE_GROWTH = 3;
    private static final int MAX_WAVE = 24;

    /** How near its target a marching army gets before it charges. */
    private static final double CHARGE_RANGE = 28;
    /** Blocks its target may move before a marching army is sent at where it is now. */
    private static final double RETARGET = 8;

    /** Formations its attacks march in, in turn. */
    private static final Units.Formation[] WAVE_FORMATIONS = { Units.Formation.BOX, Units.Formation.LINE };

    /** Blocks from the town center toward the enemy where its fighters at home gather, and the nearest it tries. */
    private static final double RALLY_DISTANCE = 22;
    private static final double MIN_RALLY_DISTANCE = 10;
    /** Blocks from the gathering spot past which an idle fighter at home is sent there, and fewest ticks between. */
    private static final double RALLY_RANGE = 12;
    private static final int RALLY_TICKS = 20 * 10;

    /** Fewest fighters out from home that go on by themselves; fewer march home to join the next attack. */
    private static final int MIN_ARMY = 6;

    /** Centaurs it keeps at most. */
    private static final int MAX_CENTAURS = 6;

    /** Fighters out from home go at an enemy building no further than this by themselves; else they hold the ground. */
    private static final double AWAY_REACH = 96;

    /** Blocks across the squares it groups its fighters out from home by, each group going its own way. */
    private static final int AWAY_CELL = 64;

    /** Enemies this close to where it was attacked away from home are attacking it. */
    private static final double OUTPOST_DANGER_RANGE = 24;

    /** Fighters it sends to where it was attacked away from home: some, and more for each enemy there. */
    private static final int MIN_RESPONDERS = 5;
    private static final int RESPONDERS_PER_ENEMY = 2;

    /** Fewest ticks between sending fighters to the same part of the map, which is so many blocks across. */
    private static final int DEFEND_TICKS = 20 * 15;
    private static final int DEFEND_CELL = 32;

    /** Fighters it keeps at home when it sends others off to raid, escort or help. */
    private static final int HOME_GUARD = 3;

    /** Fighters it sends with the workers laying out a building far from home, and how long it waits to have them. */
    private static final int ESCORT = 4;
    private static final int ESCORT_TICKS = 20 * 60;

    private AiArmy() {}

    /**
     * Trains warriors at its barracks, archers at its archery range, cavalry at its stables, dark wizards and now and
     * then a Zamorak mage at a chaos temple, blue wizards at a wizards' tower, centaurs at a monastery whenever its
     * monks have earned the favor, goblins at a goblin cave, hobgoblins, axe-throwers and orks at a war pit, and at a
     * fortress its heroes when it lacks one, and its own fighters otherwise.
     */
    static void trainFighters(Game game, Team team, State state, int fighters) {
        int planned = fighters;
        for (UnitKind kind : UnitKind.values()) {
            planned += kind.fights() ? AiCounts.queued(game, team, kind) : 0;
        }
        if (planned >= AiPlayers.MAX_FIGHTERS) {
            return;
        }
        for (Building building : game.getBuildings(team)) {
            if (!building.isComplete() || building.getQueue()
                .size() >= AiPlayers.QUEUE || Buildings.room(game, team) <= 0) {
                continue;
            }
            UnitKind trains = building.type == BuildingType.BARRACKS ? UnitKind.SOLDIER
                : building.type == BuildingType.ARCHERY_RANGE ? UnitKind.ARCHER
                    : building.type == BuildingType.STABLES ? UnitKind.CAVALRY
                        : building.type == BuildingType.CHAOS_TEMPLE ? (ThreadLocalRandom.current()
                            .nextInt(3) == 0 ? UnitKind.ZAMORAK_MAGE : UnitKind.DARK_WIZARD)
                            : building.type == BuildingType.WIZARDS_TOWER ? UnitKind.BLUE_WIZARD
                                : building.type == BuildingType.GOBLIN_CAVE ? UnitKind.GOBLIN
                                    : building.type == BuildingType.WAR_PIT ? warPitFighter()
                                        : building.type == BuildingType.ROOST ? roostFighter(team) : null;
            if (trains != null) {
                if (team.spend(trains.cost())) {
                    building.enqueue(trains, true);
                }
            } else if (building.type == BuildingType.MONASTERY) {
                int centaurs = AiCounts.queued(game, team, UnitKind.CENTAUR);
                for (EntityUnit unit : Units.get()
                    .getUnits(team)) {
                    centaurs += unit.getKind() == UnitKind.CENTAUR ? 1 : 0;
                }
                if (centaurs < MAX_CENTAURS && team.spend(UnitKind.CENTAUR.cost())) {
                    building.enqueue(UnitKind.CENTAUR, true);
                    WarOfTheGods.LOG.info("AI {} is training a centaur", team.getName());
                }
            } else if (building.type.isFortress()) {
                // The hero first, whenever it has none.
                List<UnitKind> kinds = new ArrayList<>(building.type.trains);
                kinds.sort((a, b) -> Boolean.compare(b.hero, a.hero));
                for (UnitKind kind : kinds) {
                    if (game.heroRoom(team, kind) > 0 && kind.unlockedFor(team) && team.spend(kind.cost())) {
                        building.enqueue(kind, true);
                        WarOfTheGods.LOG.info("AI {} is training {}", team.getName(), kind.displayName);
                        break;
                    }
                }
            }
        }
    }

    /** Mostly aviansie rangers from a roost, and once the team is in its third age warriors and mages too. */
    private static UnitKind roostFighter(Team team) {
        int roll = ThreadLocalRandom.current()
            .nextInt(4);
        UnitKind kind = roll < 2 ? UnitKind.AVIANSIE_RANGER
            : roll < 3 ? UnitKind.AVIANSIE_WARRIOR : UnitKind.AVIANSIE_MAGE;
        return kind.unlockedFor(team) ? kind : UnitKind.AVIANSIE_RANGER;
    }

    /** Mostly hobgoblins and goblin axe-throwers from a war pit, and now and then an ork. */
    private static UnitKind warPitFighter() {
        int roll = ThreadLocalRandom.current()
            .nextInt(5);
        return roll < 2 ? UnitKind.HOBGOBLIN : roll < 4 ? UnitKind.GOBLIN_THROWER : UnitKind.ORK;
    }

    /**
     * Defends the town center first: fighters at home go at any enemy near it, and all of them when a team rather
     * than a mob comes. Otherwise it sends fighters to its buildings away from home that an enemy team comes at, now
     * and then a raid and an escort for workers building far off, and, once enough fighters are at home, an attack:
     * at the enemy buildings it has seen away from the enemy's main base, else to hold the front, and now and then at
     * the main base itself. Fighters out from home take on the enemy buildings near them, group by group, and else
     * hold the ground they are on.
     */
    static void fight(Game game, WorldServer world, Team team, Building hall, List<EntityUnit> fighters, State state) {
        double x = hall.getCenterX();
        double z = hall.getCenterZ();
        List<EntityUnit> home = new ArrayList<>();
        List<EntityUnit> away = new ArrayList<>();
        for (EntityUnit fighter : fighters) {
            (AiCounts.distance(fighter, x, z) <= AiPlayers.HOME_RANGE ? home : away).add(fighter);
        }
        EntityLivingBase intruder = Units.get()
            .findEnemyNear(world, team, x, hall.groundY + 1, z, DANGER_RANGE);
        if (intruder != null) {
            state.march.clear();
            List<EntityUnit> defenders = new ArrayList<>(Units.isMob(intruder) ? home : fighters);
            defenders.removeIf(
                unit -> unit.getOrder() == EntityUnit.Order.ATTACK || unit.isAttackMoving() || unit.isMarching());
            if (!defenders.isEmpty()) {
                Units.get()
                    .orderAttackMove(defenders, intruder.posX, intruder.posZ, Units.Formation.BOX);
            }
            return;
        }
        state.march.retainAll(fighters);
        march(game, team, state);
        home.removeIf(unit -> !free(unit, state));
        away.removeIf(unit -> !free(unit, state));
        answerAttacks(game, world, team, hall, home, away, state);
        raid(game, world, team, hall, fighters, home, state);
        escort(team, home, state);
        if (home.size() >= Math.min(MAX_WAVE, FIRST_WAVE + WAVE_GROWTH * state.waves)
            && state.now - state.lastWave >= AiPlayers.WAVE_TICKS) {
            attack(game, team, state, x, z, home);
            home.clear();
        }
        double[] rally = rallySpot(game, team, hall);
        advance(game, team, state, away, rally);
        rally(state, home, rally);
    }

    /**
     * Whether the fighter is free for an order: standing idle, or on its way to the gathering spot at home, and not
     * marching, scouting or raiding.
     */
    private static boolean free(EntityUnit unit, State state) {
        boolean idle = unit.getOrder() == EntityUnit.Order.IDLE
            || unit.getOrder() == EntityUnit.Order.MOVE && state.rallying.contains(unit) && !unit.isMarching();
        return idle && !state.march.contains(unit) && !state.scouts.containsKey(unit) && !state.raiders.contains(unit);
    }

    /**
     * Where its fighters at home gather into an army: a way out from the town center toward the nearest enemy base, or
     * the middle of the map, on open ground.
     */
    private static double[] rallySpot(Game game, Team team, Building hall) {
        double x = hall.getCenterX();
        double z = hall.getCenterZ();
        double tx = game.getCenterX() + 0.5;
        double tz = game.getCenterZ() + 0.5;
        double best = Double.MAX_VALUE;
        for (double[] base : AiScouting.enemyBases(game, team)) {
            double d = AiCounts.distance(base[0], base[1], x, z);
            if (d < best) {
                best = d;
                tx = base[0];
                tz = base[1];
            }
        }
        double dx = tx - x;
        double dz = tz - z;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1) {
            return new double[] { x, z + RALLY_DISTANCE };
        }
        for (double distance = RALLY_DISTANCE; distance >= MIN_RALLY_DISTANCE; distance -= 4) {
            double rx = x + dx / length * distance;
            double rz = z + dz / length * distance;
            boolean open = true;
            for (Building building : game.getBuildings()) {
                open &= !building.covers(rx, rz, 3);
            }
            if (open) {
                return new double[] { rx, rz };
            }
        }
        return new double[] { x + dx / length * RALLY_DISTANCE, z + dz / length * RALLY_DISTANCE };
    }

    /**
     * Gathers the free fighters at home into a box at the gathering spot, so the next attack sets out as one army:
     * all of them again whenever one stands idle away from it, now and then.
     */
    private static void rally(State state, List<EntityUnit> home, double[] rally) {
        state.rallying.removeIf(unit -> !unit.isEntityAlive() || unit.getOrder() != EntityUnit.Order.MOVE);
        if (home.isEmpty() || state.now - state.lastRally < RALLY_TICKS) {
            return;
        }
        boolean straggler = false;
        for (EntityUnit unit : home) {
            straggler |= unit.getOrder() == EntityUnit.Order.IDLE
                && AiCounts.distance(unit, rally[0], rally[1]) > RALLY_RANGE;
        }
        if (!straggler) {
            return;
        }
        state.lastRally = state.now;
        Units.get()
            .orderMove(home, rally[0], rally[1], Units.Formation.BOX);
        state.rallying.clear();
        state.rallying.addAll(home);
    }

    /**
     * Sends the fighters at home off on an attack: at the enemy building it has seen nearest that is not at an
     * enemy's main base, else to hold the free gold mine or settlement on the front, else, as on its fourth attack
     * and every other one after, at the enemy's town centers, main bases too.
     */
    private static void attack(Game game, Team team, State state, double x, double z, List<EntityUnit> home) {
        boolean assault = Territory.isAssault(state.waves);
        Building target = pickTarget(game, team, state, x, z, assault, Double.MAX_VALUE);
        double[] spot = target == null && !assault ? AiScouting.frontSpot(game, team, state) : null;
        if (target == null && spot == null) {
            assault = true;
            target = pickTarget(game, team, state, x, z, true, Double.MAX_VALUE);
        }
        if (target == null && spot == null) {
            return;
        }
        double gx = target != null ? target.getCenterX() : spot[0];
        double gz = target != null ? target.getCenterZ() : spot[1];
        state.assaulting = assault;
        state.march.clear();
        state.march.addAll(home);
        state.marchFormation = WAVE_FORMATIONS[state.waves % WAVE_FORMATIONS.length];
        state.marchAssault = assault;
        state.marchSpot = target == null ? spot : null;
        state.marchGoal = null;
        march(game, team, state);
        state.waves++;
        state.lastWave = state.now;
        if (target == null) {
            WarOfTheGods.LOG.info(
                "AI {} is sending {} units to hold the front at {}, {}",
                team.getName(),
                home.size(),
                (int) gx,
                (int) gz);
        } else {
            WarOfTheGods.LOG.info(
                "AI {} is {} {} with {} units",
                team.getName(),
                assault ? "assaulting" : "attacking",
                target.describe(game),
                home.size());
        }
    }

    /**
     * Groups the idle fighters out from home by where they stand, and marches each group at the enemy building it has
     * seen nearest it within reach, not at an enemy's main base unless its last attack went there or the group is
     * right by it; a group with none holds where it is. A group too small to go on by itself marches home to the
     * gathering spot, to set out with the next attack rather than fight on in twos and threes.
     */
    private static void advance(Game game, Team team, State state, List<EntityUnit> away, double[] rally) {
        Map<Long, List<EntityUnit>> groups = new HashMap<>();
        for (EntityUnit fighter : away) {
            long key = (long) Math.floor(fighter.posX / AWAY_CELL) << 32
                | (long) Math.floor(fighter.posZ / AWAY_CELL) & 0xffffffffL;
            groups.computeIfAbsent(key, k -> new ArrayList<>())
                .add(fighter);
        }
        for (List<EntityUnit> group : groups.values()) {
            double cx = 0;
            double cz = 0;
            for (EntityUnit fighter : group) {
                cx += fighter.posX / group.size();
                cz += fighter.posZ / group.size();
            }
            Building target = pickTarget(game, team, state, cx, cz, state.assaulting, AWAY_REACH);
            if (target == null) {
                target = pickTarget(game, team, state, cx, cz, true, CHARGE_RANGE);
            }
            if (target != null && target.distanceTo(cx, cz) <= SIEGE_RANGE) {
                Units.get()
                    .orderAttackBuilding(group, target);
            } else if (group.size() < MIN_ARMY) {
                Units.get()
                    .orderMarch(group, rally[0], rally[1], Units.Formation.BOX, true);
            } else if (target != null) {
                Units.get()
                    .orderMarch(group, target.getCenterX(), target.getCenterZ(), Units.Formation.BOX, true);
            }
        }
    }

    /**
     * Sends the free fighters nearest to where an enemy team, its units or commanders, hit its units or buildings
     * since its last look, away from its town center, which it defends anyway: a few, and more for each enemy there,
     * keeping a few at home, and not to the same part of the map again for a while.
     */
    private static void answerAttacks(Game game, WorldServer world, Team team, Building hall, List<EntityUnit> home,
        List<EntityUnit> away, State state) {
        state.defended.values()
            .removeIf(tick -> state.now - tick >= DEFEND_TICKS);
        for (AttackAlerts.Attack attack : state.attacks) {
            long cell = (long) Math.floor(attack.x / DEFEND_CELL) << 32
                | (long) Math.floor(attack.z / DEFEND_CELL) & 0xffffffffL;
            if (state.defended.containsKey(cell) || hall.distanceTo(attack.x, attack.z) <= DANGER_RANGE) {
                continue;
            }
            List<EntityLivingBase> enemies = Units.get()
                .findEnemiesNear(world, team, attack.x, hall.groundY + 1, attack.z, OUTPOST_DANGER_RANGE, 8);
            enemies.removeIf(Units::isMob);
            if (enemies.isEmpty() && attack.attacker != null && attack.attacker.isEntityAlive()) {
                enemies.add(attack.attacker);
            }
            if (enemies.isEmpty()) {
                continue;
            }
            state.defended.put(cell, state.now);
            List<EntityUnit> free = new ArrayList<>(away);
            if (home.size() > HOME_GUARD) {
                free.addAll(home.subList(HOME_GUARD, home.size()));
            }
            free.sort(Comparator.comparingDouble(unit -> AiCounts.distance(unit, attack.x, attack.z)));
            List<EntityUnit> sent = new ArrayList<>(
                free.subList(0, Math.min(free.size(), MIN_RESPONDERS + RESPONDERS_PER_ENEMY * enemies.size())));
            // Too few to make a fight of it: the buildings there hold out by themselves until the army comes by.
            if (sent.size() < MIN_RESPONDERS) {
                continue;
            }
            EntityLivingBase enemy = enemies.get(0);
            Units.get()
                .orderMarch(sent, enemy.posX, enemy.posZ, Units.Formation.BOX, true);
            home.removeAll(sent);
            away.removeAll(sent);
            WarOfTheGods.LOG.info(
                "AI {} sent {} units to {}, {} where {} enemies attacked it",
                team.getName(),
                sent.size(),
                (int) attack.x,
                (int) attack.z,
                enemies.size());
        }
    }

    /**
     * After its first attack, sends its fastest fighters at home every so often at the enemy storehouse, farm or
     * other building by a gold mine it has seen nearest home, not at an enemy's main base. There they go after the
     * enemy's workers, fight off a few defenders, and fall back home when as many defenders come as there are
     * raiders, when no one is left to kill, or when the raid has gone on long enough.
     */
    private static void raid(Game game, WorldServer world, Team team, Building hall, List<EntityUnit> fighters,
        List<EntityUnit> home, State state) {
        state.raiders.removeIf(unit -> !unit.isEntityAlive() || !fighters.contains(unit));
        if (!state.raiders.isEmpty()) {
            leadRaid(world, team, hall, state);
            return;
        }
        if (state.waves == 0 || state.now - state.lastRaid < AiPlayers.RAID_TICKS
            || home.size() < AiPlayers.RAID_SIZE + HOME_GUARD) {
            return;
        }
        Building target = null;
        double bestDistance = Double.MAX_VALUE;
        for (Building building : game.getBuildings()) {
            Team owner = game.getTeam(building.team);
            if (owner == null || owner.isDefeated()
                || !game.areEnemies(team, owner)
                || !state.knownBuildings.contains(building.id)
                || building.type.isWall()
                || AiScouting.inMainBase(owner, building)) {
                continue;
            }
            boolean gathering = building.type == BuildingType.STOREHOUSE || building.type == BuildingType.FARM;
            for (GoldMine mine : game.getMines()) {
                gathering |= mine.distanceTo(building.getCenterX(), building.getCenterZ()) <= AiPlayers.CLAIM_RANGE;
            }
            double distance = building.distanceTo(hall.getCenterX(), hall.getCenterZ());
            if (gathering && distance < bestDistance) {
                target = building;
                bestDistance = distance;
            }
        }
        if (target == null) {
            return;
        }
        List<EntityUnit> raiders = new ArrayList<>(home);
        raiders.removeIf(unit -> unit.getKind() == UnitKind.LESSER_DEMON);
        raiders.sort(
            (a, b) -> Boolean.compare(
                !a.getKind()
                    .isFast(),
                !b.getKind()
                    .isFast()));
        if (raiders.size() < AiPlayers.RAID_SIZE) {
            return;
        }
        state.raiders.addAll(raiders.subList(0, AiPlayers.RAID_SIZE));
        state.raidSpot = new double[] { target.getCenterX(), target.getCenterZ() };
        state.lastRaid = state.now;
        Units.get()
            .orderMarch(
                new ArrayList<>(state.raiders),
                state.raidSpot[0],
                state.raidSpot[1],
                Units.Formation.BOX,
                true);
        home.removeAll(state.raiders);
        WarOfTheGods.LOG
            .info("AI {} sent {} raiders at {}", team.getName(), state.raiders.size(), target.describe(game));
    }

    /** Leads the raid on: at the workers where it is headed, back home when it is over. */
    private static void leadRaid(WorldServer world, Team team, Building hall, State state) {
        double cx = 0;
        double cz = 0;
        for (EntityUnit raider : state.raiders) {
            cx += raider.posX / state.raiders.size();
            cz += raider.posZ / state.raiders.size();
        }
        List<EntityUnit> raiders = new ArrayList<>(state.raiders);
        boolean idle = false;
        for (EntityUnit raider : raiders) {
            idle |= raider.getOrder() == EntityUnit.Order.IDLE;
        }
        String over = state.now - state.lastRaid > AiPlayers.RAID_MAX_TICKS ? "it went on long enough" : null;
        double dx = state.raidSpot[0] - cx;
        double dz = state.raidSpot[1] - cz;
        if (over == null && dx * dx + dz * dz > AiPlayers.RAID_RANGE * AiPlayers.RAID_RANGE) {
            if (idle) {
                Units.get()
                    .orderMarch(raiders, state.raidSpot[0], state.raidSpot[1], Units.Formation.BOX, true);
            }
            return;
        }
        List<EntityLivingBase> workers = new ArrayList<>();
        List<EntityLivingBase> defenders = new ArrayList<>();
        if (over == null) {
            for (EntityLivingBase enemy : Units.get()
                .findEnemiesNear(world, team, cx, raiders.get(0).posY, cz, AiPlayers.RAID_RANGE, 16)) {
                if (Units.isMob(enemy)) {
                    continue;
                }
                (enemy instanceof EntityUnit && ((EntityUnit) enemy).isWorker() ? workers : defenders).add(enemy);
            }
            if (defenders.size() >= raiders.size()) {
                over = defenders.size() + " defenders came";
            } else if (workers.isEmpty() && defenders.isEmpty()) {
                over = "no one was left to kill";
            }
        }
        if (over != null) {
            Units.get()
                .orderMove(raiders, hall.getCenterX(), hall.getCenterZ());
            state.raiders.clear();
            WarOfTheGods.LOG.info("AI {} called its raiders home: {}", team.getName(), over);
            return;
        }
        if (idle) {
            // The workers first, as killing them is what the raid is for; the few defenders after.
            Units.get()
                .orderAttackAll(raiders, workers.isEmpty() ? defenders : workers, false);
        }
    }

    /** Sends a few fighters from home to where it last laid out a building far from home, once it has them. */
    private static void escort(Team team, List<EntityUnit> home, State state) {
        if (state.escortTo == null) {
            return;
        }
        if (state.now - state.escortTick > ESCORT_TICKS) {
            state.escortTo = null;
            return;
        }
        if (home.size() < ESCORT + HOME_GUARD) {
            return;
        }
        List<EntityUnit> escort = new ArrayList<>(home.subList(0, ESCORT));
        Units.get()
            .orderMarch(escort, state.escortTo[0], state.escortTo[1], Units.Formation.BOX, true);
        home.removeAll(escort);
        WarOfTheGods.LOG.info(
            "AI {} sent {} units to guard its outpost at {}, {}",
            team.getName(),
            escort.size(),
            (int) state.escortTo[0],
            (int) state.escortTo[1]);
        state.escortTo = null;
    }

    /**
     * Marches the army on in its formation at the enemy building nearest it or the spot on the front it holds: one
     * route for the whole army, the fighters keeping their places around its leader and fighting what they meet. It
     * is sent again when its target moves on, as when the building it went at falls, and when the march broke up
     * short of it; near enough, it charges and stops marching.
     */
    private static void march(Game game, Team team, State state) {
        state.march.removeIf(unit -> !unit.isEntityAlive());
        if (state.march.isEmpty()) {
            return;
        }
        double cx = 0;
        double cz = 0;
        for (EntityUnit unit : state.march) {
            cx += unit.posX / state.march.size();
            cz += unit.posZ / state.march.size();
        }
        Building target = state.marchSpot != null ? null
            : pickTarget(game, team, state, cx, cz, state.marchAssault, Double.MAX_VALUE);
        if (target == null && state.marchSpot == null) {
            state.march.clear();
            return;
        }
        double gx = target != null ? target.getCenterX() : state.marchSpot[0];
        double gz = target != null ? target.getCenterZ() : state.marchSpot[1];
        boolean near = target != null ? target.distanceTo(cx, cz) <= CHARGE_RANGE
            : AiCounts.distance(gx, gz, cx, cz) <= CHARGE_RANGE;
        if (near) {
            Units.get()
                .orderAttackMove(new ArrayList<>(state.march), gx, gz, state.marchFormation);
            state.march.clear();
            state.marchSpot = null;
            state.marchGoal = null;
            return;
        }
        boolean moved = state.marchGoal == null
            || AiCounts.distance(gx, gz, state.marchGoal[0], state.marchGoal[1]) > RETARGET;
        boolean marching = false;
        for (EntityUnit unit : state.march) {
            marching |= unit.isMarching() || unit.getOrder() == EntityUnit.Order.ATTACK
                || unit.getOrder() == EntityUnit.Order.ATTACK_BUILDING;
        }
        if (!moved && marching) {
            return;
        }
        // Those still fighting what they met catch up when they are done.
        List<EntityUnit> walking = new ArrayList<>(state.march);
        walking.removeIf(
            unit -> unit.getOrder() == EntityUnit.Order.ATTACK || unit.getOrder() == EntityUnit.Order.ATTACK_BUILDING);
        Units.get()
            .orderMarch(walking, gx, gz, state.marchFormation, true);
        state.marchGoal = new double[] { gx, gz };
    }

    /** The enemy building it has seen nearest x, z, a town center if it knows of any; or null. */
    static Building nearestEnemyBuilding(Game game, Team team, State state, double x, double z) {
        return pickTarget(game, team, state, x, z, true, Double.MAX_VALUE);
    }

    /**
     * The enemy building it has seen to go at from x, z, no further than reach: on an assault, the nearest town
     * center if it knows of any, else the nearest building; otherwise the nearest not at an enemy's main base, walls
     * last. Null if none.
     */
    private static Building pickTarget(Game game, Team team, State state, double x, double z, boolean assault,
        double reach) {
        Building best = null;
        double bestScore = Double.MAX_VALUE;
        for (Building building : game.getBuildings()) {
            Team owner = game.getTeam(building.team);
            if (owner == null || owner.isDefeated()
                || !game.areEnemies(team, owner)
                || !state.knownBuildings.contains(building.id)) {
                continue;
            }
            double distance = building.distanceTo(x, z);
            if (distance > reach || !assault && AiScouting.inMainBase(owner, building)) {
                continue;
            }
            double score = distance
                + (assault ? building.type == BuildingType.TOWN_HALL ? 0 : 10000 : building.type.isWall() ? 64 : 0);
            if (score < bestScore) {
                best = building;
                bestScore = score;
            }
        }
        return best;
    }
}
