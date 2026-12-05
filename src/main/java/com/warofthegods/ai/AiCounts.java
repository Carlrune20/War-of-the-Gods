package com.warofthegods.ai;

import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.unit.EntityUnit;

/**
 * Counting what a team has, for the computer player's decisions.
 */
final class AiCounts {

    private AiCounts() {}

    /** The team's first finished town center, passing over town center sites; or null. */
    static Building finishedTownCenter(Game game, Team team) {
        for (Building building : game.getBuildings(team)) {
            if (building.type == BuildingType.TOWN_HALL && building.isComplete()) {
                return building;
            }
        }
        return null;
    }

    static double distance(EntityUnit unit, double x, double z) {
        double dx = unit.posX - x;
        double dz = unit.posZ - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    static double distance(double ax, double az, double bx, double bz) {
        double dx = ax - bx;
        double dz = az - bz;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** The team's buildings of the type, finished ones only or building sites too. */
    static int count(Game game, Team team, BuildingType type, boolean finishedOnly) {
        int count = 0;
        for (Building building : game.getBuildings(team)) {
            if (building.type == type && (building.isComplete() || !finishedOnly)) {
                count++;
            }
        }
        return count;
    }

    /** Units of the kind waiting in the team's training queues. */
    static int queued(Game game, Team team, UnitKind kind) {
        int count = 0;
        for (Building building : game.getBuildings(team)) {
            for (UnitKind queued : building.getQueue()) {
                count += queued == kind ? 1 : 0;
            }
        }
        return count;
    }
}
