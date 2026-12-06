package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.building.Buildings;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;

/**
 * What the computer player remembers of its building sites the enemy knocked down, so it does not lay the same one
 * out again on the same spot as soon as it is gone. It keeps clear of where a site was lost for a few minutes, waits a
 * while before it lays out another building of that type, longer each time one is lost, and never lays out a site
 * where enemy fighters stand. Its wall goes by the same rules, every piece of it counting as one type.
 */
final class AiSiteMemory {

    /** Ticks it keeps clear of where a site of its was knocked down. */
    static final int LOST_SPOT_TICKS = 20 * 240;
    /** Blocks round where a site was knocked down it keeps clear of. */
    static final double LOST_SPOT_RANGE = 24;
    /** Ticks it waits before laying out another building of a type it just lost a site of, at first. */
    static final int LOST_TYPE_TICKS = 20 * 30;
    /** The most it waits before laying out another of a type, however many it lost. */
    static final int LOST_TYPE_MAX_TICKS = 20 * 120;
    /** Blocks round a spot within which an enemy fighter keeps it from laying out a site there. */
    static final double ENEMY_RANGE = 24;

    private AiSiteMemory() {}

    /** A spot where one of its sites was knocked down, and the tick it stops keeping clear of it. */
    static final class LostSpot {

        final double x;
        final double z;
        final int until;

        LostSpot(double x, double z, int until) {
            this.x = x;
            this.z = z;
            this.until = until;
        }
    }

    /** What it remembers, kept in the team's state. */
    static final class Memory {

        /** Its unfinished sites, by building id, with their type and middle. */
        final Map<Integer, Object[]> sites = new HashMap<>();
        final List<LostSpot> lostSpots = new ArrayList<>();
        /** Sites it lost of each type lately, and the tick it lays out another of the type again. */
        final Map<BuildingType, Integer> lostCount = new HashMap<>();
        final Map<BuildingType, Integer> waitUntil = new HashMap<>();
        /** Whether the last spot search passed over a spot for being unsafe, rather than finding none at all. */
        boolean turnedDown;

        /** Whether a spot is close to where a site was lost and is still kept clear of at tick now. */
        boolean nearLostSpot(double x, double z, int now) {
            for (LostSpot spot : lostSpots) {
                if (now < spot.until && AiCounts.distance(spot.x, spot.z, x, z) <= LOST_SPOT_RANGE) {
                    return true;
                }
            }
            return false;
        }

        /** Whether it is still waiting to lay out another building of the type at tick now. */
        boolean waiting(BuildingType type, int now) {
            Integer until = waitUntil.get(type);
            return until != null && now < until;
        }

        /** Notes a site of the type lost at x, z at tick now. */
        void lost(BuildingType type, double x, double z, int now) {
            lostSpots.add(new LostSpot(x, z, now + LOST_SPOT_TICKS));
            int count = lostCount.merge(type, 1, Integer::sum);
            waitUntil.put(type, now + waitAfter(count));
        }

        /** Notes a site of the type finished, so the next one lost waits only the shortest time again. */
        void finished(BuildingType type) {
            lostCount.remove(type);
        }

        /** Forgets spots it no longer keeps clear of. */
        void expire(int now) {
            lostSpots.removeIf(spot -> now >= spot.until);
        }
    }

    /** Ticks it waits after losing the count'th site of a type in a row: doubling each time, up to the most. */
    static int waitAfter(int count) {
        long wait = (long) LOST_TYPE_TICKS << Math.min(Math.max(count - 1, 0), 10);
        return (int) Math.min(wait, LOST_TYPE_MAX_TICKS);
    }

    /** Starts watching a site it laid out; every piece of wall counts as wall. */
    static void track(Memory memory, Building site) {
        BuildingType type = site.type.isWall() ? BuildingType.WALL : site.type;
        memory.sites.put(site.id, new Object[] { type, site.getCenterX(), site.getCenterZ() });
    }

    /** Notes which of its sites were finished and which were knocked down since its last look. */
    static void update(Game game, Team team, Memory memory, int now) {
        memory.expire(now);
        for (Iterator<Map.Entry<Integer, Object[]>> it = memory.sites.entrySet()
            .iterator(); it.hasNext();) {
            Map.Entry<Integer, Object[]> entry = it.next();
            Building building = game.getBuilding(entry.getKey());
            BuildingType type = (BuildingType) entry.getValue()[0];
            if (building == null) {
                double x = (Double) entry.getValue()[1];
                double z = (Double) entry.getValue()[2];
                memory.lost(type, x, z, now);
                WarOfTheGods.LOG.info(
                    "AI {} lost its {} site at {}, {}; it keeps clear of there for a while",
                    team.getName(),
                    type.displayName,
                    (int) x,
                    (int) z);
                it.remove();
            } else if (building.isComplete()) {
                memory.finished(type);
                it.remove();
            }
        }
    }

    /** Whether a site may go where the plan puts it: not by a lost site and not where enemy fighters are. */
    static boolean safe(Game game, Team team, Memory memory, int now, Buildings.Plan plan) {
        double x = plan.minX + plan.sizeX / 2.0;
        double z = plan.minZ + plan.sizeZ / 2.0;
        if (memory.nearLostSpot(x, z, now) || enemyNear(game, team, x, z)) {
            memory.turnedDown = true;
            return false;
        }
        return true;
    }

    /** Whether an enemy fighter stands within range of x, z. */
    static boolean enemyNear(Game game, Team team, double x, double z) {
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            if (!unit.isEntityAlive() || unit.isWorker()
                || !unit.getKind()
                    .fights()
                || AiCounts.distance(unit, x, z) > ENEMY_RANGE) {
                continue;
            }
            Team owner = game.getTeam(unit.getTeamId());
            if (owner != null && game.areEnemies(team, owner)) {
                return true;
            }
        }
        return false;
    }
}
