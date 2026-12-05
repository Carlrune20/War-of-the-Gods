package com.warofthegods.unit;

import java.util.List;
import java.util.UUID;

import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Team;
import com.warofthegods.unit.EntityUnit.Order;

/**
 * How a unit finds its way: long routes planned by Routes, walked as waypoints with the vanilla pathfinder doing each
 * short leg; walls in the way and breaking through enemy ones; and getting unstuck.
 */
final class UnitNavigation {

    final EntityUnit unit;

    UnitNavigation(EntityUnit unit) {
        this.unit = unit;
    }

    /** Times in a row a unit may fail to make progress before it gives up on an order. */
    private static final int MAX_STALLS = 6;

    private static final double SPEED = 1.0;

    /**
     * A second watch on whether the unit gets anywhere, which no new order starts again: an attack move given every
     * few seconds, a chase that keeps switching targets, or following never let the one above run its course.
     */
    private int stuckTicks;

    double stuckX;

    double stuckZ;

    private int stuckChecks;

    /** Waypoints of the long route being walked, and where it leads; not saved, planned again after a restart. */
    private List<double[]> route;

    private double routeX = Double.NaN;

    private double routeZ = Double.NaN;

    /** The route asked for and being searched, or null. */
    private Routes.Request planning;

    /** The newest building when the route was planned, by id: one laid out since across the route has it plan again. */
    private int routeBuildingId;

    /** The enemy wall the route ends at, to break through, by building id; 0 for none. */
    private int breachId;

    private EntityUnit.Order resumeOrder;

    private int resumeBuildingId;

    private EntityLivingBase resumeTarget;

    private UUID resumeTargetId;

    /**
     * Plans a path toward x, z: straight at it at most {@link #LEG} blocks, or if that fails a shorter leg off to
     * either side. When nothing works it walks straight ahead and hopes.
     */
    void walkToward(double x, double z) {
        if (unit.distanceTo(x, z) > 3) {
            unit.triedToMove = true;
        }
        if (unit.kind.flies()) {
            // Straight there, over whatever is in the way.
            unit.getNavigator()
                .tryMoveToXYZ(x, unit.posY, z, SPEED);
            return;
        }
        double[] next = nextWaypoint(x, z);
        if (next == null) {
            return;
        }
        x = next[0];
        z = next[1];
        double dx = x - unit.posX;
        double dz = z - unit.posZ;
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < 0.01) {
            return;
        }
        double side = unit.stalls % 2 == 0 ? 1 : -1;
        double[] angles = unit.stalls == 0 ? new double[] { 0, 35, -35, 70, -70 }
            : new double[] { 35 * side, -35 * side, 70 * side, -70 * side, 0 };
        for (double leg : new double[] { Math.min(distance, EntityUnit.LEG), Math.min(distance, EntityUnit.LEG / 2) }) {
            for (double degrees : angles) {
                double angle = Math.toRadians(degrees);
                double ux = (dx * Math.cos(angle) - dz * Math.sin(angle)) / distance;
                double uz = (dx * Math.sin(angle) + dz * Math.cos(angle)) / distance;
                double wx = unit.posX + ux * leg;
                double wz = unit.posZ + uz * leg;
                Game game = GameManager.getGame();
                if (game != null) {
                    wx = Math.max(game.getMinX() + 0.5, Math.min(game.getMaxX() + 0.5, wx));
                    wz = Math.max(game.getMinZ() + 0.5, Math.min(game.getMaxZ() + 0.5, wz));
                }
                int wy = unit.worldObj
                    .getTopSolidOrLiquidBlock(MathHelper.floor_double(wx), MathHelper.floor_double(wz));
                if (pathTo(wx, wy, wz)) {
                    return;
                }
            }
        }
        unit.getMoveHelper()
            .setMoveTo(unit.posX + dx / distance * 4, unit.posY, unit.posZ + dz / distance * 4, SPEED);
    }

    /**
     * Takes the route asked for once its search is done, and has the unit set out on it now rather than at its next
     * look at the way.
     */
    void takePlannedRoute() {
        if (planning == null || !planning.isDone()) {
            return;
        }
        Routes.Route found = planning.getRoute();
        if (found != null) {
            route = found.waypoints;
            breachId = found.breach;
            routeX = planning.toX;
            routeZ = planning.toZ;
            unit.planTicks = 0;
            unit.getNavigator()
                .clearPathEntity();
        }
        planning = null;
    }

    /**
     * Every two seconds, whether a unit that is trying to get somewhere got anywhere, whatever it has been ordered
     * meanwhile. Stuck in water, as in a river with banks it cannot climb, it is put on dry land; stuck on land, it
     * gets one hop out to open ground, and another only once it has got going again.
     */
    void watchStuck() {
        if (++stuckTicks < 40) {
            return;
        }
        stuckTicks = 0;
        boolean tried = unit.triedToMove;
        unit.triedToMove = false;
        double moved = unit.distanceTo(stuckX, stuckZ);
        stuckX = unit.posX;
        stuckZ = unit.posZ;
        if (!tried || moved >= 1.5 || unit.order == Order.IDLE) {
            stuckChecks = 0;
            return;
        }
        stuckChecks++;
        if (unit.isInWater() ? stuckChecks % 2 == 0 : stuckChecks == 2) {
            route = null;
            unit.planTicks = 0;
            unit.rescue();
        }
    }

    /** The wall it broke through is down: back to the order it had before. */
    void resumeAfterBreach() {
        unit.breakingId = 0;
        unit.order = resumeOrder == null ? Order.IDLE : resumeOrder;
        unit.buildingId = resumeBuildingId;
        unit.target = resumeTarget;
        unit.targetId = resumeTargetId;
        resumeOrder = null;
        resumeTarget = null;
        resumeTargetId = null;
        if (unit.order == Order.IDLE) {
            unit.nextAttack();
            return;
        }
        unit.startOrder();
    }

    /**
     * Where to head for now on the way to x, z: past one leg away, or with a wall in between, the next waypoint of a
     * route planned around what is in the way; close by, or with no route, x, z itself. Null when it got to an enemy
     * wall its route goes through and set about breaking it instead.
     */
    private double[] nextWaypoint(double x, double z) {
        Game game = GameManager.getGame();
        if (unit.distanceTo(x, z) <= EntityUnit.LEG && (game == null || !wallBetween(game, x, z))) {
            route = null;
            breachId = 0;
            return new double[] { x, z };
        }
        if (route != null && game != null && game.getLastBuildingId() > routeBuildingId) {
            if (Routes.isCut(game, unit.teamId, unit.posX, unit.posZ, route, routeBuildingId)) {
                // Something went up across the way since it was planned.
                route = null;
            }
            routeBuildingId = game.getLastBuildingId();
        }
        if (route == null || Math.abs(routeX - x) > 3 || Math.abs(routeZ - z) > 3) {
            route = null;
            breachId = 0;
            if (game != null && (planning == null || !planning.leadsTo(x, z))) {
                planning = Routes.request(unit.worldObj, game, unit.teamId, mayBreach(), unit.posX, unit.posZ, x, z);
                routeBuildingId = game.getLastBuildingId();
            }
            // Until the route is ready, or when no way was found, straight at it; with none found, asked again next
            // time.
            return new double[] { x, z };
        }
        while (!route.isEmpty() && unit.distanceTo(route.get(0)[0], route.get(0)[1]) < 3) {
            route.remove(0);
        }
        if (route.isEmpty() && breachId != 0) {
            return breakThrough(game) ? null : new double[] { x, z };
        }
        return route.isEmpty() ? new double[] { x, z } : route.get(0);
    }

    /**
     * Whether a wall or gate it cannot go through stands on the straight line from the unit to x, z, so that the
     * vanilla pathfinder, which looks only a short way ahead, would walk it into the wall.
     */
    private boolean wallBetween(Game game, double x, double z) {
        Team own = unit.team();
        int minX = MathHelper.floor_double(Math.min(unit.posX, x));
        int minZ = MathHelper.floor_double(Math.min(unit.posZ, z));
        int sizeX = MathHelper.floor_double(Math.max(unit.posX, x)) - minX + 1;
        int sizeZ = MathHelper.floor_double(Math.max(unit.posZ, z)) - minZ + 1;
        double distance = unit.distanceTo(x, z);
        int steps = (int) Math.ceil(distance * 2);
        for (Building building : game.getBuildings()) {
            if (!building.type.isWall() || !building.overlaps(minX, minZ, sizeX, sizeZ, 0)
                || building.covers(unit.posX, unit.posZ, 0)
                || building.covers(x, z, 0)) {
                continue;
            }
            Team owner = game.getTeam(building.team);
            if (building.type == BuildingType.GATE && own != null && owner != null && !game.areEnemies(own, owner)) {
                continue;
            }
            for (int i = 1; i < steps; i++) {
                if (building
                    .covers(unit.posX + (x - unit.posX) * i / steps, unit.posZ + (z - unit.posZ) * i / steps, 0)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether the computer may have it break through an enemy wall in its way: one of its fighters on an attack, but
     * not one on guard, which keeps near its post.
     */
    private boolean mayBreach() {
        return unit.aiControlled && unit.kind.fights()
            && !unit.isWorker()
            && !unit.defending
            && (unit.attackMove || unit.order == Order.ATTACK || unit.order == Order.ATTACK_BUILDING);
    }

    /**
     * At the enemy wall its route goes through: attacks the wall, to go back to what it was doing once it is down.
     * False when the wall is gone meanwhile, and the way is planned again.
     */
    private boolean breakThrough(Game game) {
        Building wall = game == null ? null : game.getBuilding(breachId);
        breachId = 0;
        route = null;
        Team own = unit.team();
        Team owner = wall == null ? null : game.getTeam(wall.team);
        if (wall == null || own == null || owner == null || !game.areEnemies(own, owner)) {
            return false;
        }
        // Already breaking a wall, it goes back to what it was doing before that one.
        if (unit.breakingId == 0 || unit.order != Order.ATTACK_BUILDING || unit.buildingId != unit.breakingId) {
            resumeOrder = unit.order;
            resumeBuildingId = unit.buildingId;
            resumeTarget = unit.target;
            resumeTargetId = unit.targetId;
        }
        unit.breakingId = wall.id;
        unit.order = Order.ATTACK_BUILDING;
        unit.buildingId = wall.id;
        unit.target = null;
        unit.targetId = null;
        unit.startOrder();
        WarOfTheGods.LOG.debug("{} breaks through {} in its way", unit.getLabel(), wall.describe(game));
        return true;
    }

    /** Checks every two seconds that the unit got somewhere; returns false once it has been stuck too long. */
    boolean madeProgress() {
        if (++unit.progressTicks < 40) {
            return true;
        }
        unit.progressTicks = 0;
        double moved = unit.distanceTo(unit.progressX, unit.progressZ);
        unit.progressX = unit.posX;
        unit.progressZ = unit.posZ;
        if (moved >= 1.5) {
            unit.stalls = 0;
            return true;
        }
        unit.stalls++;
        unit.planTicks = 0;
        route = null;
        unit.getNavigator()
            .clearPathEntity();
        if (unit.stalls == 2 && !unit.kind.flies()) {
            // Stuck in a hole, on a ledge or in a corner of a building: a hop out to open ground, as in Millenaire.
            unit.rescue();
        }
        return unit.stalls < MAX_STALLS;
    }

    /** Whether the unit stands on leaves, up a tree. */
    boolean onLeaves() {
        return unit.onGround && unit.worldObj
            .getBlock(
                MathHelper.floor_double(unit.posX),
                MathHelper.floor_double(unit.posY - 0.2),
                MathHelper.floor_double(unit.posZ))
            .getMaterial() == Material.leaves;
    }

    /**
     * Whether a unit can stand with its feet at x, y, z: solid ground under it that is not leaves, two free blocks,
     * no water.
     */
    boolean standable(int x, int y, int z) {
        Material ground = unit.worldObj.getBlock(x, y - 1, z)
            .getMaterial();
        Material feet = unit.worldObj.getBlock(x, y, z)
            .getMaterial();
        Material head = unit.worldObj.getBlock(x, y + 1, z)
            .getMaterial();
        return ground.isSolid() && ground != Material.leaves
            && !feet.blocksMovement()
            && !feet.isLiquid()
            && !head.blocksMovement()
            && !head.isLiquid();
    }

    /** A short path to a spot by the vanilla pathfinder, timed for /rts perf; false when none was found. */
    boolean pathTo(double x, double y, double z) {
        long start = Perf.start();
        boolean found = unit.getNavigator()
            .tryMoveToXYZ(x, y, z, SPEED);
        Perf.end(Perf.Section.SHORT_PATHS, start);
        return found;
    }

    /** A short path to an entity by the vanilla pathfinder, timed for /rts perf; false when none was found. */
    boolean pathTo(Entity entity) {
        long start = Perf.start();
        boolean found = unit.getNavigator()
            .tryMoveToEntityLiving(entity, SPEED);
        Perf.end(Perf.Section.SHORT_PATHS, start);
        return found;
    }
}
