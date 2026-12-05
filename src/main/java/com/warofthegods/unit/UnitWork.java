package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.building.Buildings;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Resource;
import com.warofthegods.game.SafeMode;
import com.warofthegods.game.Team;
import com.warofthegods.game.Tree;
import com.warofthegods.game.Upgrade;
import com.warofthegods.unit.EntityUnit.Order;
import com.warofthegods.web.WebMap;

/**
 * What a worker does at its work: building sites, working farms and other workplaces, chopping trees, mining gold,
 * putting up torches, hunting and carving animals, and carrying what it gathered to the nearest store.
 */
final class UnitWork {

    final EntityUnit unit;

    UnitWork(EntityUnit unit) {
        this.unit = unit;
    }

    /** Damage a worker's hit does to an animal it hunts. */
    private static final float HUNT_DAMAGE = 5;

    /** How far a worker looks for another animal once a carcass is eaten up. */
    private static final double NEXT_PREY_RANGE = 24;

    /** How close a worker has to be to a carcass to carve it. */
    private static final double CARVE_REACH = 1.8;

    /** How close a worker has to be to the foot of a tree to chop it: a player's reach. */
    private static final double CHOP_REACH = 4.5;

    /** How close to the foot of a tree a worker touching its leaves can chop it from. */
    private static final double LEAVES_REACH = 8;

    /** How close a worker has to be to where a torch goes. */
    private static final double TORCH_REACH = 2.5;

    /** How close a worker has to be to a gold mine's rock to mine it. */
    private static final double MINE_REACH = 2.5;

    /** How far a worker looks for the next gold mine once one is mined out. */
    private static final int NEXT_MINE_RANGE = 64;

    /** How far round a storehouse it has just put up a worker looks for a tree or gold mine to work. */
    private static final int STORE_GATHER_RANGE = 32;

    /** How far a worker looks for the next tree once one falls. */
    private static final int NEXT_TREE_RANGE = 14;

    int chopTicks;

    int mineTicks;

    /** Starts on the next queued site that still stands unfinished; false when there is none. */
    private boolean buildNext() {
        Game game = GameManager.getGame();
        while (game != null && !unit.buildQueue.isEmpty()) {
            Building next = game.getBuilding(unit.buildQueue.remove(0));
            if (next != null && next.team.equals(unit.teamId) && (!next.isComplete() || next.isDamaged())) {
                List<Integer> rest = new ArrayList<>(unit.buildQueue);
                unit.orderBuild(next);
                unit.buildQueue.addAll(rest);
                return true;
            }
        }
        return false;
    }

    /**
     * Sends a worker that has just put up a storehouse to the tree or gold mine nearest it, as that is what it was put
     * up for; false when there is neither near it.
     */
    private boolean gatherNear(Game game, Building store) {
        if (game == null || !unit.isWorker()) {
            return false;
        }
        double x = store.getCenterX();
        double z = store.getCenterZ();
        GoldMine mine = Units.nearestMine(game, x, z, STORE_GATHER_RANGE);
        int[] tree = Trees.nearest(unit.worldObj, game, x, z, STORE_GATHER_RANGE);
        double mineDistance = mine == null ? Double.MAX_VALUE : mine.distanceTo(x, z);
        double treeDistance = tree == null ? Double.MAX_VALUE : Math.hypot(tree[0] + 0.5 - x, tree[2] + 0.5 - z);
        if (mine != null && mineDistance <= treeDistance) {
            unit.orderMine(mine);
            return true;
        }
        if (tree != null) {
            unit.orderChop(tree[0], tree[1], tree[2]);
            return true;
        }
        return false;
    }

    void tickBuild() {
        Building site = unit.building();
        if (site == null) {
            if (!buildNext()) {
                unit.getNavigator()
                    .clearPathEntity();
                unit.guardHere();
            }
            return;
        }
        if (site.isComplete() && !site.isDamaged()) {
            // Built or repaired, by unit worker and others: on to the next queued site, or farmers stay to work it.
            if (buildNext()) {
                return;
            }
            // Only so many work a farm: the rest go to another nearby with room, or stand by.
            Game game = GameManager.getGame();
            Building workplace = game == null || !unit.isWorker() || !Units.takesWorkers(site) ? null
                : Units.workplaceFor(game, unit, site);
            if (workplace != null) {
                unit.orderBuild(workplace);
            } else if (site.type != BuildingType.STOREHOUSE || !gatherNear(game, site)) {
                unit.getNavigator()
                    .clearPathEntity();
                unit.guardHere();
            }
            return;
        }
        if (site.distanceTo(unit.posX, unit.posZ) <= Buildings.REACH) {
            if (!unit.working) {
                unit.working = true;
                unit.getNavigator()
                    .clearPathEntity();
            }
            unit.getLookHelper()
                .setLookPosition(site.getCenterX(), site.groundY + 1, site.getCenterZ(), 10, 30);
            if (unit.ticksExisted % 15 == 0) {
                unit.swingItem();
            }
            unit.progressTicks = 0;
            return;
        }
        unit.working = false;
        unit.walkTo(site);
    }

    void tickWork() {
        Building workplace = unit.building();
        if (workplace == null || !workplace.type.isWorkplace()) {
            unit.getNavigator()
                .clearPathEntity();
            unit.guardHere();
            return;
        }
        if (!workplace.isComplete()) {
            unit.order = Order.BUILD;
            unit.working = false;
            return;
        }
        if (unit.delivering) {
            deliver();
            return;
        }
        if (workplace.distanceTo(unit.posX, unit.posZ) <= Buildings.REACH) {
            if (!unit.working) {
                unit.working = true;
                unit.getNavigator()
                    .clearPathEntity();
            }
            unit.getLookHelper()
                .setLookPosition(workplace.getCenterX(), workplace.groundY + 1, workplace.getCenterZ(), 10, 30);
            // Now and then, as a farmer hoeing.
            if (unit.getRNG()
                .nextInt(25) == 0) {
                unit.swingItem();
            }
            unit.progressTicks = 0;
            return;
        }
        unit.working = false;
        unit.walkTo(workplace);
    }

    /**
     * Chops the tree, carrying the wood to a store whenever its hands are full. When the tree falls it goes on to
     * the nearest tree around; when there is none, it takes home what it has and waits there.
     */
    void tickChop() {
        if (unit.delivering) {
            deliver();
            return;
        }
        Game game = GameManager.getGame();
        if (game == null) {
            return;
        }
        if (!Trees.isTrunk(unit.worldObj.getBlock(unit.treeX, unit.treeY, unit.treeZ))) {
            // Felled, by unit worker or another: on to the next of the same sort, so a woodcutter does not wander off
            // picking mushrooms nor a picker off felling trees.
            int[] next = unit.harvesting == null
                ? Trees.nearest(unit.worldObj, game, unit.treeX + 0.5, unit.treeZ + 0.5, NEXT_TREE_RANGE)
                : Trees.nearestOnly(
                    unit.worldObj,
                    game,
                    unit.treeX + 0.5,
                    unit.treeZ + 0.5,
                    NEXT_TREE_RANGE,
                    unit.harvesting);
            if (next != null) {
                unit.orderChop(next[0], next[1], next[2]);
            } else if (unit.getCarried() > 0) {
                unit.delivering = true;
                unit.working = false;
                unit.startOrder();
            } else {
                unit.getNavigator()
                    .clearPathEntity();
                unit.guardHere();
            }
            return;
        }
        double dx = unit.treeX + 0.5 - unit.posX;
        double dz = unit.treeZ + 0.5 - unit.posZ;
        double away = Math.sqrt(dx * dx + dz * dz);
        // Leaves often stand in the way of the trunk; a worker in among them can chop it from there.
        if (away > CHOP_REACH && !(away <= LEAVES_REACH && touchingLeaves())) {
            unit.working = false;
            if (unit.getNavigator()
                .noPath() && --unit.planTicks <= 0) {
                unit.planTicks = SafeMode.stretch(20);
                // To the side of the trunk facing the worker; the trunk itself is solid.
                double distance = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
                unit.navigation
                    .walkToward(unit.treeX + 0.5 - dx / distance * 1.2, unit.treeZ + 0.5 - dz / distance * 1.2);
            }
            if (!unit.navigation.madeProgress()) {
                unit.guardHere();
            }
            return;
        }
        if (!unit.working) {
            unit.working = true;
            unit.getNavigator()
                .clearPathEntity();
        }
        unit.progressTicks = 0;
        unit.getLookHelper()
            .setLookPosition(unit.treeX + 0.5, unit.treeY + 1, unit.treeZ + 0.5, 10, 30);
        boolean mushroom = Trees.isMushroom(unit.worldObj.getBlock(unit.treeX, unit.treeY, unit.treeZ));
        unit.harvesting = mushroom;
        if (unit.ticksExisted % 12 == 0) {
            unit.swingItem();
            unit.worldObj.playSoundAtEntity(
                unit,
                mushroom ? "dig.cloth" : "dig.wood",
                0.5F,
                0.8F + unit.getRNG()
                    .nextFloat() * 0.4F);
        }
        Team team = game.getTeam(unit.teamId);
        int needed = Config.chopSeconds * 20;
        if (team != null && team.has(Upgrade.DIAMOND_AXES)) {
            needed = needed / 2;
        } else if (team != null && team.has(Upgrade.SHARP_AXES)) {
            needed = needed * 2 / 3;
        }
        if (++chopTicks < Math.max(1, needed)) {
            return;
        }
        chopTicks = 0;
        Tree tree = Trees.track(unit.worldObj, game, unit.treeX, unit.treeY, unit.treeZ);
        long[] wood = new long[unit.carrying.length];
        // A mushroom gives food, gathered with a hoe; a tree wood.
        Resource gives = mushroom ? Resource.FOOD : Resource.WOOD;
        wood[gives.ordinal()] = game.chopTree(tree, Config.chopWood);
        // Cracks spread up the trunk as it is chopped.
        int stage = (int) (10 * (1 - tree.getWood() / (double) tree.maxWood));
        unit.worldObj.destroyBlockInWorldPartially(
            (int) (tree.key() & 0x7FFFFFFF),
            unit.treeX,
            unit.treeY,
            unit.treeZ,
            Math.min(9, stage));
        if (tree.getWood() <= 0) {
            unit.worldObj
                .destroyBlockInWorldPartially((int) (tree.key() & 0x7FFFFFFF), unit.treeX, unit.treeY, unit.treeZ, -1);
            Trees.fell(unit.worldObj, game, tree);
        }
        if (wood[gives.ordinal()] > 0) {
            unit.gather(wood);
        }
    }

    /**
     * Mines the gold mine, carrying the gold to a store whenever its hands are full. When the mine is mined out it goes
     * on to the nearest mine around; when there is none, it takes home what it has and waits there.
     */
    void tickMine() {
        if (unit.delivering) {
            deliver();
            return;
        }
        Game game = GameManager.getGame();
        GoldMine mine = unit.mine();
        if (game == null) {
            return;
        }
        if (mine == null || mine.isDepleted()) {
            GoldMine next = Units.nearestMine(game, unit.posX, unit.posZ, NEXT_MINE_RANGE);
            if (next != null) {
                unit.orderMine(next);
            } else if (unit.getCarried() > 0) {
                unit.delivering = true;
                unit.working = false;
                unit.startOrder();
            } else {
                unit.getNavigator()
                    .clearPathEntity();
                unit.guardHere();
            }
            return;
        }
        if (mine.distanceTo(unit.posX, unit.posZ) > MINE_REACH) {
            unit.working = false;
            if (unit.getNavigator()
                .noPath() && --unit.planTicks <= 0) {
                unit.planTicks = SafeMode.stretch(20);
                double[] spot = mine.nearestOutside(unit.posX, unit.posZ);
                unit.navigation.walkToward(spot[0], spot[1]);
            }
            if (!unit.navigation.madeProgress()) {
                unit.guardHere();
            }
            return;
        }
        if (!unit.working) {
            unit.working = true;
            unit.getNavigator()
                .clearPathEntity();
        }
        unit.progressTicks = 0;
        unit.getLookHelper()
            .setLookPosition(mine.getCenterX(), mine.groundY + 1.5, mine.getCenterZ(), 10, 30);
        if (unit.ticksExisted % 12 == 0) {
            unit.swingItem();
            unit.worldObj.playSoundAtEntity(
                unit,
                "dig.stone",
                0.5F,
                0.8F + unit.getRNG()
                    .nextFloat() * 0.4F);
        }
        Team team = game.getTeam(unit.teamId);
        int needed = Config.mineSeconds * 20;
        if (team != null && team.has(Upgrade.DIAMOND_PICKAXES)) {
            needed = needed / 2;
        } else if (team != null && team.has(Upgrade.PICKAXES)) {
            needed = needed * 2 / 3;
        }
        if (++mineTicks < Math.max(1, needed)) {
            return;
        }
        mineTicks = 0;
        long[] gold = new long[unit.carrying.length];
        gold[Resource.GOLD.ordinal()] = game.mine(mine, Config.mineGold);
        if (mine.isDepleted()) {
            Buildings.get()
                .features()
                .deplete((WorldServer) unit.worldObj, game, mine);
        }
        if (gold[Resource.GOLD.ordinal()] > 0) {
            unit.gather(gold);
        }
    }

    /**
     * Walks to each spot in turn and puts a torch there, paying for it in wood, unless the spot has been lit or built
     * on meanwhile. Out of wood, or out of spots, it stands guard where it is.
     */
    void tickLight() {
        if (unit.torches.isEmpty()) {
            unit.getNavigator()
                .clearPathEntity();
            unit.guardHere();
            return;
        }
        int[] spot = unit.torches.get(0);
        if (!Torches.stillDark(unit.worldObj, spot[0], spot[1], spot[2])) {
            unit.torches.remove(0);
            unit.startOrder();
            return;
        }
        if (unit.distanceTo(spot[0] + 0.5, spot[2] + 0.5) > TORCH_REACH || Math.abs(unit.posY - spot[1]) > 3) {
            if (unit.getNavigator()
                .noPath() && --unit.planTicks <= 0) {
                unit.planTicks = SafeMode.stretch(20);
                unit.navigation.walkToward(spot[0] + 0.5, spot[2] + 0.5);
            }
            if (!unit.navigation.madeProgress()) {
                // Cannot get there: on to the next one.
                unit.torches.remove(0);
                unit.startOrder();
            }
            return;
        }
        Game game = GameManager.getGame();
        Team team = game == null ? null : game.getTeam(unit.teamId);
        if (team == null) {
            return;
        }
        if (Config.torchWood > 0) {
            Map<Resource, Long> cost = new EnumMap<>(Resource.class);
            cost.put(Resource.WOOD, (long) Config.torchWood);
            if (!team.spend(cost)) {
                unit.getNavigator()
                    .clearPathEntity();
                unit.guardHere();
                return;
            }
        }
        unit.getLookHelper()
            .setLookPosition(spot[0] + 0.5, spot[1], spot[2] + 0.5, 10, 30);
        unit.swingItem();
        unit.worldObj.setBlock(spot[0], spot[1], spot[2], Blocks.torch, 5, 3);
        unit.worldObj.playSoundEffect(spot[0] + 0.5, spot[1] + 0.5, spot[2] + 0.5, "dig.wood", 0.6F, 1.2F);
        WebMap.blocksChanged(unit.worldObj, spot[0], spot[2], spot[0], spot[2]);
        unit.torches.remove(0);
        unit.startOrder();
    }

    /**
     * Hunts an animal down, then carves food off its carcass, carrying it to a store whenever its hands are full and
     * coming back for more. Once the carcass is eaten up it goes after the nearest animal around; with none left, it
     * takes home what it has and waits there.
     */
    void tickHunt() {
        if (unit.delivering) {
            deliver();
            return;
        }
        Hunting.Carcass carcass = Hunting.get(unit.carcassId);
        if (carcass == null) {
            unit.carcassId = 0;
            EntityLivingBase animal = resolvePrey();
            if (animal != null) {
                chase(animal);
                return;
            }
            // Down, by unit worker or another unit: to its carcass, if it left one, or on to the next.
            Hunting.Carcass left = Hunting.nearest(unit.preyX, unit.preyZ, 4);
            EntityLivingBase next = left == null ? nearestPrey() : null;
            if (left != null) {
                unit.carcassId = left.id;
                unit.working = false;
                unit.startOrder();
            } else if (next != null) {
                unit.orderHunt(next);
            } else if (unit.getCarried() > 0) {
                unit.delivering = true;
                unit.working = false;
                unit.startOrder();
            } else {
                unit.getNavigator()
                    .clearPathEntity();
                unit.guardHere();
            }
            return;
        }
        if (unit.distanceTo(carcass.x, carcass.z) > CARVE_REACH) {
            unit.working = false;
            if (unit.getNavigator()
                .noPath() && --unit.planTicks <= 0) {
                unit.planTicks = SafeMode.stretch(20);
                unit.navigation.walkToward(carcass.x, carcass.z);
            }
            if (!unit.navigation.madeProgress()) {
                unit.guardHere();
            }
            return;
        }
        if (!unit.working) {
            unit.working = true;
            unit.getNavigator()
                .clearPathEntity();
        }
        unit.progressTicks = 0;
        unit.getLookHelper()
            .setLookPosition(carcass.x, carcass.y, carcass.z, 10, 30);
        if (unit.ticksExisted % 15 == 0) {
            unit.swingItem();
        }
        if (++unit.carveTicks < Math.max(1, Config.huntSeconds * 20)) {
            return;
        }
        unit.carveTicks = 0;
        long[] food = new long[unit.carrying.length];
        food[Resource.FOOD.ordinal()] = Hunting.carve(carcass, Config.huntFood);
        if (food[Resource.FOOD.ordinal()] > 0) {
            unit.gather(food);
        }
        if (carcass.getFood() <= 0) {
            unit.carcassId = 0;
            unit.prey = null;
            unit.preyId = null;
            unit.preyX = carcass.x;
            unit.preyZ = carcass.z;
        }
    }

    /** Carries what the worker gathered to the nearest store and hands it to the team, then goes back to work. */
    private void deliver() {
        unit.working = false;
        Building store = unit.store();
        if (store == null) {
            // Nowhere to take it; wait where it is until there is.
            unit.getNavigator()
                .clearPathEntity();
            unit.progressTicks = 0;
            return;
        }
        if (store.distanceTo(unit.posX, unit.posZ) > Buildings.REACH) {
            unit.walkTo(store);
            return;
        }
        Game game = GameManager.getGame();
        Team team = game.getTeam(unit.teamId);
        if (team != null) {
            for (Resource resource : Resource.values()) {
                if (unit.carrying[resource.ordinal()] > 0) {
                    team.addResource(resource, unit.carrying[resource.ordinal()]);
                }
            }
        }
        Arrays.fill(unit.carrying, 0);
        unit.delivering = false;
        unit.startOrder();
    }

    /** Whether any leaves are right up against it. */
    private boolean touchingLeaves() {
        AxisAlignedBB box = unit.boundingBox.expand(0.3, 0.1, 0.3);
        for (int x = MathHelper.floor_double(box.minX); x <= MathHelper.floor_double(box.maxX); x++) {
            for (int y = MathHelper.floor_double(box.minY); y <= MathHelper.floor_double(box.maxY); y++) {
                for (int z = MathHelper.floor_double(box.minZ); z <= MathHelper.floor_double(box.maxZ); z++) {
                    if (unit.worldObj.getBlock(x, y, z)
                        .getMaterial() == Material.leaves) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Runs the animal down and hits it until it falls. */
    private void chase(EntityLivingBase animal) {
        unit.working = false;
        unit.preyX = animal.posX;
        unit.preyZ = animal.posZ;
        unit.getLookHelper()
            .setLookPositionWithEntity(animal, 30, 30);
        double distanceSq = unit.getDistanceSq(animal.posX, animal.boundingBox.minY, animal.posZ);
        double reach = unit.width * 2 * unit.width * 2 + animal.width;
        if (distanceSq <= reach + 1) {
            if (unit.attackCooldown <= 0) {
                unit.attackCooldown = 15;
                unit.swingItem();
                animal.attackEntityFrom(DamageSource.causeMobDamage(unit), HUNT_DAMAGE);
            }
            unit.progressTicks = 0;
            return;
        }
        if (--unit.planTicks <= 0) {
            unit.planTicks = 10 + unit.getRNG()
                .nextInt(5);
            if (Math.sqrt(distanceSq) > EntityUnit.LEG || !unit.navigation.pathTo(animal)) {
                unit.navigation.walkToward(animal.posX, animal.posZ);
            }
        }
        if (!unit.navigation.madeProgress()) {
            unit.guardHere();
        }
    }

    private EntityLivingBase resolvePrey() {
        if (unit.prey != null && (!unit.prey.isEntityAlive() || unit.prey.worldObj != unit.worldObj)) {
            unit.prey = null;
            unit.preyId = null;
        }
        if (unit.prey == null && unit.preyId != null) {
            unit.prey = Units.get()
                .findLiving(unit.worldObj, unit.preyId);
            if (unit.prey == null || !unit.prey.isEntityAlive()) {
                unit.prey = null;
                unit.preyId = null;
            }
        }
        return unit.prey;
    }

    /** The nearest animal worth hunting around where the last one fell, or null. */
    private EntityLivingBase nearestPrey() {
        EntityLivingBase best = null;
        double bestDistance = NEXT_PREY_RANGE * NEXT_PREY_RANGE;
        for (Object object : unit.worldObj.getEntitiesWithinAABB(
            EntityLivingBase.class,
            unit.boundingBox.expand(NEXT_PREY_RANGE, 6, NEXT_PREY_RANGE))) {
            EntityLivingBase other = (EntityLivingBase) object;
            if (!other.isEntityAlive() || Hunting.foodOf(other) <= 0) {
                continue;
            }
            double dx = other.posX - unit.preyX;
            double dz = other.posZ - unit.preyZ;
            if (dx * dx + dz * dz < bestDistance) {
                best = other;
                bestDistance = dx * dx + dz * dz;
            }
        }
        return best;
    }
}
