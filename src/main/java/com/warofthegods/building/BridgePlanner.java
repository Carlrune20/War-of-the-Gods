package com.warofthegods.building;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.material.Material;
import net.minecraft.world.WorldServer;

import com.warofthegods.game.BridgeLine;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Settlement;
import com.warofthegods.game.Team;

/**
 * Laying out the bridges workers build: a line of pieces from one bank to the other, at the height of the banks, and
 * what it costs. The pieces themselves are put in the world by Bridges.
 */
public final class BridgePlanner {

    /** A bridge laid out from one point to another: a plan for each of its pieces, or why it cannot go there. */
    public static final class BridgePlan {

        public final List<Buildings.Plan> pieces;
        public final String problem;

        BridgePlan(List<Buildings.Plan> pieces, String problem) {
            this.pieces = pieces;
            this.problem = problem;
        }
    }

    private final Buildings buildings;

    BridgePlanner(Buildings buildings) {
        this.buildings = buildings;
    }

    /**
     * Lays a bridge out from x1, z1 to x2, z2 (see {@link BridgeLine}). Its deck lies a block over the water, level
     * with the banks, and in the ground on land. Pieces where the team already has bridge are left out, so a bridge can
     * be carried on from where one ends. It may cross water or not, so it can as well run as a boardwalk over a marsh
     * or a gully.
     */
    public BridgePlan planBridge(Game game, WorldServer world, Team team, int x1, int z1, int x2, int z2) {
        List<Buildings.Plan> plans = new ArrayList<>();
        for (BridgeLine.Piece piece : BridgeLine.pieces(x1, z1, x2, z2)) {
            boolean built = false;
            for (Building building : game.getBuildings(team)) {
                built |= building.type == BuildingType.BRIDGE
                    && building.overlaps(piece.minX, piece.minZ, piece.sizeX, piece.sizeZ, 0);
            }
            if (built) {
                continue;
            }
            String problem = bridgePieceProblem(game, piece);
            if (problem != null) {
                return new BridgePlan(plans, problem);
            }
            // The middle of the piece decides: a block over water, or in the ground's top block.
            int x = (int) Math.floor(piece.centerX());
            int z = (int) Math.floor(piece.centerZ());
            int top = surfaceY(world, x, z);
            boolean wet = world.getBlock(x, top, z)
                .getMaterial()
                .isLiquid();
            int groundY = wet ? top + 1 : top;
            if (groundY < 2 || groundY > 250) {
                return new BridgePlan(plans, "The bridge would be too high or too low");
            }
            plans.add(
                new Buildings.Plan(
                    BuildingType.BRIDGE,
                    piece.minX,
                    piece.minZ,
                    piece.sizeX,
                    piece.sizeZ,
                    piece.rotation,
                    groundY,
                    null));
        }
        if (plans.isEmpty()) {
            return new BridgePlan(plans, "There is bridge there already");
        }
        return new BridgePlan(plans, null);
    }

    /**
     * The y of the topmost block at x, z that is ground or water, past air, plants and leaves. Unlike
     * {@code getTopSolidOrLiquidBlock}, which in 1.7.10 looks through water to the bed under it, this stops at the
     * water's surface.
     */
    private static int surfaceY(WorldServer world, int x, int z) {
        int y = Math.min(255, world.getHeightValue(x, z));
        for (; y > 0; y--) {
            Material material = world.getBlock(x, y, z)
                .getMaterial();
            if (material != Material.air && material != Material.plants
                && material != Material.vine
                && material != Material.leaves
                && material != Material.snow) {
                break;
            }
        }
        return y;
    }

    /** Why a piece of bridge cannot go where it is, or null. */
    private static String bridgePieceProblem(Game game, BridgeLine.Piece piece) {
        if (piece.minX < game.getMinX() || piece.minZ < game.getMinZ()
            || piece.minX + piece.sizeX - 1 > game.getMaxX()
            || piece.minZ + piece.sizeZ - 1 > game.getMaxZ()) {
            return "The bridge would run off the map";
        }
        for (Building other : game.getBuildings()) {
            if (other.overlaps(piece.minX, piece.minZ, piece.sizeX, piece.sizeZ, 0)) {
                return "The bridge would run into a " + other.type.displayName.toLowerCase();
            }
        }
        for (Settlement settlement : game.getSettlements()) {
            if (settlement.overlaps(piece.minX, piece.minZ, piece.sizeX, piece.sizeZ, 0)) {
                return "The bridge would run over a settlement";
            }
        }
        for (GoldMine mine : game.getMines()) {
            if (mine.overlaps(piece.minX, piece.minZ, piece.sizeX, piece.sizeZ, 0)) {
                return "The bridge would run into a gold mine";
            }
        }
        if (MapFeatures.bridgeNear(game, piece.minX, piece.minZ, piece.sizeX, piece.sizeZ, 0)) {
            return "There is a bridge there already";
        }
        return null;
    }

    /** What a bridge so many blocks long costs: a piece's cost for each block. */
    public static Map<Resource, Long> bridgeCost(int pieces) {
        Map<Resource, Long> cost = new LinkedHashMap<>();
        for (Map.Entry<Resource, Long> entry : BuildingType.BRIDGE.cost()
            .entrySet()) {
            cost.put(entry.getKey(), entry.getValue() * pieces);
        }
        return cost;
    }

    /** Lays out the building sites of a planned bridge, in order along it; returns them. */
    public List<Building> startBridge(Game game, Team team, BridgePlan plan) {
        List<Building> sites = new ArrayList<>();
        for (Buildings.Plan piece : plan.pieces) {
            sites.add(buildings.startSite(game, team, piece));
        }
        return sites;
    }
}
