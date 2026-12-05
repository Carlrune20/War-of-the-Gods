package com.warofthegods.building;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.game.Upgrade;
import com.warofthegods.unit.EntityTeamArrow;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

/**
 * Towers, and the other buildings that shoot: what they shoot at, how far and from where, and the towers a team starts
 * with.
 */
public final class Towers {

    /** Blocks above the ground a knights' fortress shoots from: the top of its curtain walls. */
    private static final int FORTRESS_SHOOT_HEIGHT = 9;

    private final Map<Integer, Integer> shotTicks = new HashMap<>();

    private final Buildings buildings;

    Towers(Buildings buildings) {
        this.buildings = buildings;
    }

    /**
     * Watch towers and town centers shoot arrows at the nearest enemy in range; knights' fortresses
     * shoot a volley at the nearest few.
     */
    void tick(Game game, WorldServer world) {
        for (Building building : game.getBuildings()) {
            Team team = game.getTeam(building.team);
            int range = building.isComplete() ? rangeOf(team, building) : 0;
            if (range <= 0) {
                shotTicks.remove(building.id);
                continue;
            }
            int every = Config.towerShotTicks;
            int elapsed = shotTicks.getOrDefault(building.id, 0) + Buildings.INTERVAL;
            if (elapsed < every) {
                shotTicks.put(building.id, elapsed);
                continue;
            }
            double y = building.groundY + shootHeight(building);
            List<EntityLivingBase> targets = Units.get()
                .findEnemiesNear(
                    world,
                    team,
                    building.getCenterX(),
                    y,
                    building.getCenterZ(),
                    range,
                    building.type.arrowsPerVolley());
            if (targets.isEmpty()) {
                shotTicks.put(building.id, every);
                continue;
            }
            shotTicks.put(building.id, 0);
            // A fortress shoots its whole volley, sharing its arrows out over the enemies it sees.
            for (int i = 0; i < building.type.arrowsPerVolley(); i++) {
                EntityLivingBase target = targets.get(i % targets.size());
                double[] from = shotFrom(building, target.posX, target.posZ);
                EntityTeamArrow arrow = new EntityTeamArrow(world, from[0], y, from[1], team.getId());
                arrow.aim(target, Config.towerDamage + (team.has(Upgrade.FLETCHING) ? 1 : 0));
                world.spawnEntityInWorld(arrow);
            }
        }
    }

    /**
     * Where a building's arrow at x, z sets off, as x, z: just outside the footprint, where the line from its center
     * towards the target leaves it, so the arrow clears the building's own walls whichever side or corner the target
     * is at. On the way from there the arrow stays clear of the footprint, so even an enemy right up against the walls
     * is hit.
     */
    static double[] shotFrom(Building building, double x, double z) {
        double dx = x - building.getCenterX();
        double dz = z - building.getCenterZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 0.01) {
            dx = 1;
            dz = 0;
            length = 1;
        }
        double ux = dx / length;
        double uz = dz / length;
        double outX = Math.abs(ux) < 1.0E-6 ? Double.MAX_VALUE : (building.sizeX / 2.0 + 0.6) / Math.abs(ux);
        double outZ = Math.abs(uz) < 1.0E-6 ? Double.MAX_VALUE : (building.sizeZ / 2.0 + 0.6) / Math.abs(uz);
        double out = Math.min(outX, outZ);
        return new double[] { building.getCenterX() + ux * out, building.getCenterZ() + uz * out };
    }

    /**
     * How far a building shoots, with its team's upgrades; 0 for one that does not shoot, such as a tower before its
     * team has watch towers.
     */
    public static int rangeOf(Team team, Building building) {
        int range = building.type.range(building.getLevel());
        if (range <= 0 || team == null) {
            return 0;
        }
        if (building.type == BuildingType.TOWER) {
            if (!team.has(Upgrade.WATCH_TOWER)) {
                return 0;
            }
            if (team.has(Upgrade.GUARD_TOWER)) {
                range += Config.guardTowerRange;
            }
            if (team.getFaction() == Faction.ARMADYL && Heights.isHigh(GameWorld.getWorld(), building)) {
                range += Config.highTowerRange;
            }
            if (team.has(Upgrade.KEEN_SIGHT)) {
                range += 2;
            }
        }
        return team.has(Upgrade.FLETCHING) ? range + 4 : range;
    }

    /**
     * Four towers round a team's first town center, one off each corner, so between them they watch over the ground
     * all round it. They only shoot once the team has watch towers.
     */
    public void raiseStartingTowers(Game game, WorldServer world, Team team) {
        Building center = game.getTownHall(team);
        if (center == null) {
            return;
        }
        int raised = 0;
        for (int corner = 0; corner < 4; corner++) {
            int signX = corner % 2 == 0 ? -1 : 1;
            int signZ = corner < 2 ? -1 : 1;
            Buildings.Plan plan = null;
            // Off the corner, a little further out if the ground there will not do.
            for (int step = 0; step < 6 && (plan == null || plan.problem != null); step++) {
                double out = 14 + step * 2;
                int x = (int) Math.round(center.getCenterX() + signX * (center.sizeX / 2.0 + out));
                int z = (int) Math.round(center.getCenterZ() + signZ * (center.sizeZ / 2.0 + out));
                plan = buildings.plan(game, world, BuildingType.TOWER, x, z, center.rotation, team.getFaction());
            }
            if (plan.problem != null) {
                continue;
            }
            Building tower = game.addBuilding(
                BuildingType.TOWER,
                team,
                plan.minX,
                plan.minZ,
                plan.sizeX,
                plan.sizeZ,
                plan.groundY,
                plan.rotation,
                false);
            tower.setLevel(Math.min(BuildingType.TOWER.levels, game.getAge(team)));
            buildings.raise(world, tower);
            raised++;
        }
        WarOfTheGods.LOG.info("Raised {} towers round the town center of {}", raised, team.getName());
    }

    /** Blocks above the ground a building shoots from: a tower's deck, the town center's gate posts. */
    private static int shootHeight(Building building) {
        if (building.type == BuildingType.TOWER) {
            return building.getLevel() >= 2 ? 14 : 11;
        }
        if (building.type.isFortress()) {
            return FORTRESS_SHOOT_HEIGHT;
        }
        return 4;
    }

    /** Forgets a building that is gone. */
    void forget(Building building) {
        shotTicks.remove(building.id);
    }

}
