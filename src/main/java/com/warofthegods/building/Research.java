package com.warofthegods.building;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.game.Upgrade;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;

/**
 * Levels, ages and research: how long each takes, what stands in its way, and finishing it.
 */
public final class Research {

    /** Ticks a building takes over what it researches. */
    public static int researchTicks(Building building) {
        if (Building.LEVEL_UP.equals(building.getResearch())) {
            return building.type.upgradeTicks(building.getLevel() + 1);
        }
        Upgrade upgrade = Upgrade.byId(building.getResearch());
        return upgrade == null ? 1 : upgrade.ticks();
    }

    /**
     * Why the building cannot go up a level now, or null if it can, leaving out whether the team can pay. Only the
     * town center goes up, taking its team into the next age; the other buildings follow by themselves.
     */
    public static String levelUpProblem(Game game, Building building) {
        if (building.type != BuildingType.TOWN_HALL) {
            return "Buildings take on the look of each new tier by themselves; advance the town center instead";
        }
        if (!building.isComplete()) {
            return "It is not built yet";
        }
        Team team = game.getTeam(building.team);
        if (team == null || game.getAge(team) >= building.type.levels) {
            return "Your town is in its last tier";
        }
        if (building.getResearch() != null) {
            return "It is busy";
        }
        for (Building other : game.getBuildings(team)) {
            if (Building.LEVEL_UP.equals(other.getResearch())) {
                return "Another town center is already advancing";
            }
        }
        return null;
    }

    /**
     * Takes the team of a town center into the next age: its town centers go up a level, and every other building of
     * the team takes on the new age's look with them.
     */
    public static void advanceAge(Game game, Building center) {
        Team team = game.getTeam(center.team);
        if (team != null) {
            team.setAge(game.getAge(team) + 1);
        }
        keepUpWithAge(game);
    }

    /**
     * Every finished building looks the age its team is in, as far as it has a look for it. Levels change only how
     * buildings look, so this takes nothing from them and gives them nothing. The age belongs to the team, so it stays
     * when the team loses its town centers.
     */
    static void keepUpWithAge(Game game) {
        for (Building building : game.getBuildings()) {
            if (!building.isComplete()) {
                continue;
            }
            Team team = game.getTeam(building.team);
            int level = building.type.isWall() ? wallLevel(team)
                : Math.min(building.type.levels, team == null ? 1 : game.getAge(team));
            if (building.getLevel() != level) {
                if (Building.LEVEL_UP.equals(building.getResearch())) {
                    // Going up by itself from before ages did it for every building.
                    building.cancelResearch();
                }
                building.setLevel(level);
            }
        }
    }

    /** The look of a team's walls: 1 wood, 2 stone with stone walls, 3 stone brick with citadel walls. */
    public static int wallLevel(Team team) {
        if (team == null) {
            return 1;
        }
        return team.has(Upgrade.CITADEL_WALLS) ? 3 : team.has(Upgrade.STONE_WALLS) ? 2 : 1;
    }

    /** Why the upgrade cannot be researched at the building now, or null; leaves out whether the team can pay. */
    public static String researchProblem(Game game, Building building, Upgrade upgrade) {
        Team team = game.getTeam(building.team);
        if (building.type != upgrade.at) {
            return "That is researched at the " + upgrade.at.displayName.toLowerCase();
        }
        if (!building.isComplete()) {
            return "It is not built yet";
        }
        if (team != null && upgrade.faction() != null && upgrade.faction() != team.getFaction()) {
            return "Only " + upgrade.faction().displayName + "'s teams research that";
        }
        if (team != null && team.has(upgrade)) {
            return "Already researched";
        }
        for (Building other : game.getBuildings()) {
            if (other.team.equals(building.team) && upgrade.id.equals(other.getResearch())) {
                return "Already being researched";
            }
        }
        if (building.getResearch() != null) {
            return "It is busy";
        }
        if (team == null || game.getAge(team) < upgrade.level) {
            return "Your town has to reach " + BuildingType.ageName(upgrade.level) + " first";
        }
        Upgrade first = upgrade.requires();
        if (first != null && !team.has(first)) {
            return "Research " + first.displayName.toLowerCase() + " first";
        }
        return null;
    }

    /** Moves research and level-ups along, and finishes what is done. */
    void tick(Game game) {
        for (Building building : new ArrayList<>(game.getBuildings())) {
            if (!building.isComplete() || building.getResearch() == null) {
                continue;
            }
            String done = building.research(Buildings.INTERVAL, researchTicks(building));
            if (done == null) {
                continue;
            }
            Team team = game.getTeam(building.team);
            if (Building.LEVEL_UP.equals(done)) {
                if (building.type == BuildingType.TOWN_HALL) {
                    advanceAge(game, building);
                }
                WarOfTheGods.LOG.info("Upgraded {}", building.describe(game));
                continue;
            }
            Upgrade upgrade = Upgrade.byId(done);
            if (team == null || upgrade == null) {
                continue;
            }
            Map<Building, Integer> before = new HashMap<>();
            for (Building own : game.getBuildings(team)) {
                before.put(own, own.getMaxHealth());
            }
            team.addUpgrade(upgrade);
            for (Map.Entry<Building, Integer> entry : before.entrySet()) {
                entry.getKey()
                    .addMaxHealth(entry.getValue());
            }
            for (EntityUnit unit : Units.get()
                .getUnits(team)) {
                unit.applyUpgrades(team);
            }
            WarOfTheGods.LOG.info("{} researched {}", team.getName(), upgrade.displayName.toLowerCase());
        }
    }
}
