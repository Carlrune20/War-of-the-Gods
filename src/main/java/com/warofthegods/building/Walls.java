package com.warofthegods.building;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.passive.EntityAnimal;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Settlement;
import com.warofthegods.game.Team;
import com.warofthegods.game.WallLine;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * Walls and gates: laying out a wall between two points, piece by piece round what stands in the way, what it costs,
 * turning a piece into a gate, and gates opening for their own team and its allies and keeping animals out.
 */
public final class Walls {

    /** Why a wall planned where the team has all of it already cannot go there. */
    public static final String WALL_THERE = "There is wall there already";

    /** A wall laid out from one point to another: a plan for each of its pieces, or why it cannot go there. */
    public static final class WallPlan {

        public final List<Buildings.Plan> pieces;
        public final String problem;

        WallPlan(List<Buildings.Plan> pieces, String problem) {
            this.pieces = pieces;
            this.problem = problem;
        }
    }

    private final Buildings buildings;

    Walls(Buildings buildings) {
        this.buildings = buildings;
    }

    /**
     * Lays a wall out from x1, z1 to x2, z2 (see {@link WallLine}). An end on one of the team's towers starts from
     * the tower's middle, and the pieces on the tower are left out, so the wall runs up to it; pieces where the team
     * already has wall are left out too.
     */
    public WallPlan planWall(Game game, WorldServer world, Team team, int x1, int z1, int x2, int z2) {
        return planWall(game, world, team, x1, z1, x2, z2, 0, 0, false);
    }

    /**
     * Lays a wall out as above, bent out by outX, outZ round what is in the way (see {@link WallLine#bent}). Closed,
     * a short segment that cannot go where it would close a gap fails the plan rather than being left out, so the
     * wall has no hole.
     */
    public WallPlan planWall(Game game, WorldServer world, Team team, int x1, int z1, int x2, int z2, int outX,
        int outZ, boolean closed) {
        Building from = towerAt(game, team, x1, z1);
        if (from != null) {
            x1 = (int) Math.floor(from.getCenterX());
            z1 = (int) Math.floor(from.getCenterZ());
        }
        Building to = towerAt(game, team, x2, z2);
        if (to != null) {
            x2 = (int) Math.floor(to.getCenterX());
            z2 = (int) Math.floor(to.getCenterZ());
        }
        List<WallLine.Piece> pieces = WallLine.bent(x1, z1, x2, z2, outX, outZ, (minX, minZ) -> {
            int[] box = null;
            for (Building building : game.getBuildings(team)) {
                if ((building.type == BuildingType.TOWER || building.type.isWall())
                    && building.overlaps(minX, minZ, WallLine.SIZE, WallLine.SIZE, 0)) {
                    box = union(box, building.minX, building.minZ, building.sizeX, building.sizeZ);
                }
            }
            return box;
        });
        List<Buildings.Plan> plans = new ArrayList<>();
        for (WallLine.Piece piece : pieces) {
            String problem = wallPieceProblem(game, world, piece);
            if (problem != null) {
                if (piece.isShort() && !closed) {
                    // A short segment only closes a gap; the wall stands without it.
                    continue;
                }
                return new WallPlan(plans, problem);
            }
            Buildings.Site site = Buildings.survey(world, piece.minX, piece.minZ, piece.sizeX, piece.sizeZ);
            plans.add(
                new Buildings.Plan(
                    piece.type(),
                    piece.minX,
                    piece.minZ,
                    piece.sizeX,
                    piece.sizeZ,
                    piece.rotation,
                    site.groundY,
                    null));
        }
        if (plans.isEmpty()) {
            return new WallPlan(plans, WALL_THERE);
        }
        return new WallPlan(plans, null);
    }

    /** The box holding box, if any, and the one given; each as min x, min z, size x, size z. */
    private static int[] union(int[] box, int minX, int minZ, int sizeX, int sizeZ) {
        if (box == null) {
            return new int[] { minX, minZ, sizeX, sizeZ };
        }
        int x = Math.min(box[0], minX);
        int z = Math.min(box[1], minZ);
        return new int[] { x, z, Math.max(box[0] + box[2], minX + sizeX) - x,
            Math.max(box[1] + box[3], minZ + sizeZ) - z };
    }

    /** Why a piece of wall cannot go where it is, or null. Walls follow the ground, however steep. */
    private static String wallPieceProblem(Game game, WorldServer world, WallLine.Piece piece) {
        int sizeX = piece.sizeX;
        int sizeZ = piece.sizeZ;
        if (piece.minX < game.getMinX() || piece.minZ < game.getMinZ()
            || piece.minX + sizeX - 1 > game.getMaxX()
            || piece.minZ + sizeZ - 1 > game.getMaxZ()) {
            return "The wall would run off the map";
        }
        for (Building other : game.getBuildings()) {
            if (other.overlaps(piece.minX, piece.minZ, sizeX, sizeZ, 0)) {
                return "The wall would run into a " + other.type.displayName.toLowerCase();
            }
        }
        for (Settlement settlement : game.getSettlements()) {
            if (settlement.overlaps(piece.minX, piece.minZ, sizeX, sizeZ, 1)) {
                return "The wall would run over a settlement";
            }
        }
        for (GoldMine mine : game.getMines()) {
            if (mine.overlaps(piece.minX, piece.minZ, sizeX, sizeZ, 1)) {
                return "The wall would run into a gold mine";
            }
        }
        if (MapFeatures.bridgeNear(game, piece.minX, piece.minZ, sizeX, sizeZ, 1)) {
            return "The wall would block a bridge";
        }
        if (Buildings.survey(world, piece.minX, piece.minZ, sizeX, sizeZ).water > 2) {
            return "The wall would run through water";
        }
        return null;
    }

    /** The team's tower with its footprint at x, z, or within a block of it; null if none. */
    private static Building towerAt(Game game, Team team, int x, int z) {
        for (Building building : game.getBuildings(team)) {
            if (building.type == BuildingType.TOWER && building.covers(x + 0.5, z + 0.5, 1)) {
                return building;
            }
        }
        return null;
    }

    /** What a wall of so many pieces costs: each piece, post or segment, what a wall does. */
    public static Map<Resource, Long> wallCost(int pieces) {
        Map<Resource, Long> cost = new LinkedHashMap<>();
        for (Map.Entry<Resource, Long> entry : BuildingType.WALL.cost()
            .entrySet()) {
            cost.put(entry.getKey(), entry.getValue() * pieces);
        }
        return cost;
    }

    /** Lays out the building sites of a planned wall, in order along it; returns them. */
    public List<Building> startWall(Game game, Team team, WallPlan plan) {
        List<Building> sites = new ArrayList<>();
        for (Buildings.Plan piece : plan.pieces) {
            sites.add(buildings.startSite(game, team, piece));
        }
        return sites;
    }

    /** Blocks from a gate's middle within which the team's own people and its allies open it. */
    private static final double GATE_REACH = 7;

    /** Why a building cannot be made a gate, or null. */
    public static String gateProblem(Building building) {
        if (building.type != BuildingType.WALL) {
            return "Only a wall segment can be made a gate";
        }
        if (building.sizeX < WallLine.SIZE || building.sizeZ < WallLine.SIZE) {
            return "A short wall segment is too small for a gate";
        }
        if (!building.isComplete()) {
            return "It is not built yet";
        }
        return null;
    }

    /**
     * Makes a finished wall segment a gate at once, as damaged as the wall was; returns the gate, which has a new
     * id.
     */
    public Building makeGate(Game game, WorldServer world, Building wall) {
        Team team = game.getTeam(wall.team);
        double health = wall.getHealth() / (double) wall.getMaxHealth();
        game.removeBuilding(wall);
        Building gate = game.addBuilding(
            BuildingType.GATE,
            team,
            wall.minX,
            wall.minZ,
            wall.sizeX,
            wall.sizeZ,
            wall.groundY,
            wall.rotation,
            true);
        gate.setLevel(Research.wallLevel(team));
        gate.damage(gate.getMaxHealth() - Math.max(1, (int) Math.round(gate.getMaxHealth() * health)));
        buildings.show(world, game, gate);
        WarOfTheGods.LOG.info("Made {} of wall #{}", gate.describe(game), wall.id);
        return gate;
    }

    /** Gates stand open while a unit or player of their team or an ally is near, and shut otherwise. */
    void tickGates(Game game, WorldServer world) {
        for (Building gate : game.getBuildings()) {
            if (gate.type != BuildingType.GATE || !gate.isComplete()) {
                continue;
            }
            boolean open = friendNear(game, world, gate, GATE_REACH);
            for (int x = gate.minX; x <= gate.getMaxX(); x++) {
                for (int z = gate.minZ; z <= gate.getMaxZ(); z++) {
                    for (int y = gate.groundY + 1; y <= gate.groundY + 3; y++) {
                        if (world.getBlock(x, y, z) != Blocks.fence_gate) {
                            continue;
                        }
                        int meta = world.getBlockMetadata(x, y, z);
                        if (((meta & 4) != 0) != open) {
                            world.setBlockMetadataWithNotify(x, y, z, open ? meta | 4 : meta & ~4, 2);
                            world.playAuxSFXAtEntity(null, 1003, x, y, z, 0);
                        }
                    }
                }
            }
        }
    }

    /**
     * Animals that wander onto a town center, a building site or any other building are put back outside it, at the
     * nearest edge, so herds graze round towns rather than in them.
     */
    static void keepAnimalsOut(Game game, WorldServer world) {
        for (Object object : world.loadedEntityList) {
            if (!(object instanceof EntityAnimal)) {
                continue;
            }
            EntityAnimal animal = (EntityAnimal) object;
            Building building = game.getBuildingAt(animal.posX, animal.posZ);
            if (building == null || building.type == BuildingType.BRIDGE) {
                continue;
            }
            // Out over the nearest side, a block clear of it.
            double toWest = animal.posX - building.minX;
            double toEast = building.minX + building.sizeX - animal.posX;
            double toNorth = animal.posZ - building.minZ;
            double toSouth = building.minZ + building.sizeZ - animal.posZ;
            double nearest = Math.min(Math.min(toWest, toEast), Math.min(toNorth, toSouth));
            double x = animal.posX;
            double z = animal.posZ;
            if (nearest == toWest) {
                x = building.minX - 1.5;
            } else if (nearest == toEast) {
                x = building.minX + building.sizeX + 1.5;
            } else if (nearest == toNorth) {
                z = building.minZ - 1.5;
            } else {
                z = building.minZ + building.sizeZ + 1.5;
            }
            int y = world.getTopSolidOrLiquidBlock((int) Math.floor(x), (int) Math.floor(z));
            animal.getNavigator()
                .clearPathEntity();
            animal.setPositionAndUpdate(x, y, z);
        }
    }

    /** Whether a unit or player of the building's team or an ally is within reach of its middle. */
    private static boolean friendNear(Game game, WorldServer world, Building building, double reach) {
        Team owner = game.getTeam(building.team);
        if (owner == null) {
            return false;
        }
        double cx = building.getCenterX();
        double cz = building.getCenterZ();
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            Team team = game.getTeam(unit.getTeamId());
            if (team != null && !game.areEnemies(owner, team)
                && (unit.posX - cx) * (unit.posX - cx) + (unit.posZ - cz) * (unit.posZ - cz) <= reach * reach) {
                return true;
            }
        }
        for (Object object : world.playerEntities) {
            EntityPlayer player = (EntityPlayer) object;
            Team team = game.getTeamOf(player.getUniqueID());
            if (team != null && !game.areEnemies(owner, team)
                && (player.posX - cx) * (player.posX - cx) + (player.posZ - cz) * (player.posZ - cz) <= reach * reach) {
                return true;
            }
        }
        return false;
    }

    /** Only a gate's own team and its allies open it by hand. */
    @SubscribeEvent
    public void onInteract(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || event.world.isRemote
            || event.world.provider.dimensionId != GameWorld.dimensionId()
            || event.world.getBlock(event.x, event.y, event.z) != Blocks.fence_gate) {
            return;
        }
        Game game = GameManager.getGame();
        Building gate = game == null ? null : game.getBuildingAt(event.x + 0.5, event.z + 0.5);
        if (gate == null || gate.type != BuildingType.GATE) {
            return;
        }
        Team owner = game.getTeam(gate.team);
        Team team = game.getTeamOf(event.entityPlayer.getUniqueID());
        if (owner != null && (team == null || game.areEnemies(owner, team))) {
            event.setCanceled(true);
        }
    }
}
