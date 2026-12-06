package com.warofthegods.rts;

import java.util.Map;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.DamageSource;
import net.minecraft.world.WorldServer;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Ruin;
import com.warofthegods.game.Team;
import com.warofthegods.item.ItemPrayerBook;
import com.warofthegods.shop.Shop;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.PlayerPrayers;
import com.warofthegods.unit.Prayer;
import com.warofthegods.unit.Units;

/**
 * What a commander the server plays does besides fighting, as a player would: it goes home to heal when hurt, buys
 * better weapons and armor at its town center and armory, loots ruin chests near it for gear and prayer books, keeps
 * a protection prayer up against what it fights while it has prayer points, and recharges them at its team's temple.
 * When it dies it drops everything it had.
 */
final class CommanderBrain {

    enum Task {
        /** Nothing of its own: it fights, follows its army or goes where it was ordered. */
        NONE,
        /** Hurt: walks home to its town center and heals there. */
        RETREAT,
        /** Walks to a shop to buy better gear. */
        SHOP,
        /** Walks to a ruin chest to loot it. */
        LOOT,
        /** Walks to its team's temple to recharge its prayer points. */
        RECHARGE
    }

    /** Below this share of its health it goes home; at this share it is ready to fight again. */
    private static final float FLEE_SHARE = 0.35F;
    private static final float READY_SHARE = 0.9F;
    /** Blocks within which it goes for a ruin chest, a shop or a temple between fights. */
    private static final double LOOT_REACH = 48;
    private static final double SHOP_REACH = 80;
    private static final double TEMPLE_REACH = 100;
    /** Blocks from a chest, a shop or a temple at which it has arrived. */
    private static final double ARRIVED = 4;
    /** Blocks from its town center within which it heals fast. */
    private static final double HOME = 14;
    /** Ticks after its last hurt before it starts healing. */
    private static final int CALM_TICKS = 160;
    /** Of each resource, what it leaves its team after buying. */
    private static final long RESERVE = 150;
    /** Points left at which it goes to recharge. */
    private static final int LOW_POINTS = 6;
    /** Ticks after its last fight before it lets its prayer down. */
    private static final int PRAYER_LINGER = 100;

    private final EntitySimCommander body;
    Task task = Task.NONE;
    private double taskX, taskY, taskZ;
    private int thinkTicks;
    private int calmTicks = CALM_TICKS;
    private int fightTicks = PRAYER_LINGER;

    boolean prayerBook;
    int prayerPoints;
    Prayer prayer = Prayer.NONE;
    private int drainTicks;

    CommanderBrain(EntitySimCommander body) {
        this.body = body;
    }

    /** Takes on the gear and prayer of the body it stands in for, such as one whose chunk unloaded. */
    void inherit(CommanderBrain from) {
        prayerBook = from.prayerBook;
        prayerPoints = from.prayerPoints;
    }

    /**
     * Runs a tick; true while it is busy with a task of its own and the fighting and following should wait. It gives
     * a task up to fight anything that comes near, unless it is fleeing.
     */
    boolean tick(Game game, Team team, EntityLivingBase target) {
        calmTicks++;
        fightTicks = target != null ? 0 : fightTicks + 1;
        heal(game, team);
        pray(target);
        if (--thinkTicks <= 0) {
            thinkTicks = 20;
            decide(game, team);
        }
        if (task == Task.NONE) {
            return false;
        }
        if (task != Task.RETREAT && target != null) {
            task = Task.NONE;
            return false;
        }
        double dx = taskX - body.posX;
        double dz = taskZ - body.posZ;
        double reach = task == Task.RETREAT ? HOME / 2 : ARRIVED;
        if (dx * dx + dz * dz > reach * reach) {
            body.walkToward(taskX, taskZ);
            return true;
        }
        body.getNavigator()
            .clearPathEntity();
        arrive(game, team);
        return task != Task.NONE;
    }

    private void decide(Game game, Team team) {
        Building hall = game.getTownHall(team);
        float share = body.getHealth() / body.getMaxHealth();
        if (task == Task.RETREAT) {
            if (share >= READY_SHARE || hall == null) {
                task = Task.NONE;
                shopNearby(game, team);
            }
            return;
        }
        if (share < FLEE_SHARE && hall != null && !near(hall, HOME)) {
            setTask(Task.RETREAT, hall.getCenterX(), hall.groundY, hall.getCenterZ());
            WarOfTheGods.LOG.info("{} of {} is falling back to heal", body.getOwnerName(), team.getName());
            return;
        }
        if (task != Task.NONE || Units.get()
            .findEnemyNear(body.worldObj, team, body.posX, body.posY + 1, body.posZ, 16) != null) {
            return;
        }
        if (shopNearby(game, team)) {
            return;
        }
        Building shop = wantedShop(game, team);
        if (shop != null) {
            setTask(Task.SHOP, shop.getCenterX(), shop.groundY, shop.getCenterZ());
            return;
        }
        if (prayerBook && prayerPoints <= LOW_POINTS) {
            Building temple = nearestTemple(game, team);
            if (temple != null) {
                setTask(Task.RECHARGE, temple.getCenterX(), temple.groundY, temple.getCenterZ());
                return;
            }
        }
        TileEntityChest chest = nearestChest(game);
        if (chest != null) {
            setTask(Task.LOOT, chest.xCoord + 0.5, chest.yCoord, chest.zCoord + 0.5);
        }
    }

    private void setTask(Task task, double x, double y, double z) {
        this.task = task;
        taskX = x;
        taskY = y;
        taskZ = z;
        body.getNavigator()
            .clearPathEntity();
    }

    private void arrive(Game game, Team team) {
        switch (task) {
            case SHOP:
                shopNearby(game, team);
                task = Task.NONE;
                break;
            case LOOT:
                TileEntity tile = body.worldObj
                    .getTileEntity((int) Math.floor(taskX), (int) Math.round(taskY), (int) Math.floor(taskZ));
                if (tile instanceof TileEntityChest) {
                    loot((TileEntityChest) tile, team);
                }
                task = Task.NONE;
                break;
            case RECHARGE:
                prayerPoints = PlayerPrayers.MAX_POINTS;
                WarOfTheGods.LOG.info("{} of {} recharged its prayer", body.getOwnerName(), team.getName());
                task = Task.NONE;
                break;
            default:
                // Fleeing: it stays home until healed.
                break;
        }
    }

    // Healing

    /** Heals slowly once out of a fight a while, and fast at its own town center. */
    private void heal(Game game, Team team) {
        if (calmTicks < CALM_TICKS || body.getHealth() >= body.getMaxHealth()) {
            return;
        }
        Building hall = game.getTownHall(team);
        int every = hall != null && near(hall, HOME) ? 10 : 40;
        if (calmTicks % every == 0) {
            body.heal(1);
        }
    }

    /** Takes what a hit does, after its prayer; heard of every hit, so it knows when it was last in a fight. */
    float hurt(DamageSource source, float amount) {
        calmTicks = 0;
        if (prayer != Prayer.NONE && Prayer.styleOf(source) == prayer) {
            return amount * Prayer.DAMAGE_TAKEN;
        }
        return amount;
    }

    // Prayer

    /** Keeps up the prayer against what it fights while it has points, draining one every so often. */
    private void pray(EntityLivingBase target) {
        choosePrayer(target);
        showPrayer(body, prayer);
    }

    /** Shows a prayer over a commander's head for everyone to see, as a player's shows. */
    static void showPrayer(EntitySimCommander commander, Prayer prayer) {
        byte shown = (byte) prayer.ordinal();
        if (commander.getDataWatcher()
            .getWatchableObjectByte(PlayerPrayers.WATCH_PRAYER) != shown) {
            commander.getDataWatcher()
                .updateObject(PlayerPrayers.WATCH_PRAYER, shown);
        }
    }

    private void choosePrayer(EntityLivingBase target) {
        if (!prayerBook || prayerPoints <= 0) {
            prayer = Prayer.NONE;
            return;
        }
        if (target != null) {
            prayer = styleOf(target);
        } else if (fightTicks > PRAYER_LINGER) {
            prayer = Prayer.NONE;
        }
        if (prayer == Prayer.NONE) {
            return;
        }
        if (++drainTicks >= PlayerPrayers.DRAIN_TICKS) {
            drainTicks = 0;
            prayerPoints--;
            if (prayerPoints <= 0) {
                prayer = Prayer.NONE;
            }
        }
    }

    /** The prayer that protects from what an enemy fights with. */
    private static Prayer styleOf(EntityLivingBase enemy) {
        if (enemy instanceof EntityUnit) {
            EntityUnit unit = (EntityUnit) enemy;
            if (unit.getKind()
                .isCaster()) {
                return Prayer.MAGIC;
            }
            if (unit.getKind().ranged) {
                return Prayer.MISSILES;
            }
        }
        return Prayer.MELEE;
    }

    // Shopping

    /** Buys what betters its gear at any shop of its team in reach; whether it was at one. */
    private boolean shopNearby(Game game, Team team) {
        boolean atShop = false;
        for (Building building : game.getBuildings(team)) {
            if (!building.isComplete() || !Shop.keepsShop(building.type) || !near(building, 10)) {
                continue;
            }
            atShop = true;
            // For each slot, the best it can afford that betters what it has, and only that.
            Shop.Offer[] best = new Shop.Offer[5];
            for (Shop.Offer offer : Shop.offers(team, building.type)) {
                int slot = slotFor(offer.goods);
                if (slot >= 0 && value(offer.goods, slot) > value(body.getEquipmentInSlot(slot), slot)
                    && (best[slot] == null || value(offer.goods, slot) > value(best[slot].goods, slot))
                    && affords(game, team, offer.cost())) {
                    best[slot] = offer;
                }
            }
            for (int slot = 0; slot < best.length; slot++) {
                if (best[slot] != null && affords(game, team, best[slot].cost())
                    && Shop.buy(game, team, best[slot], body.getOwnerName())) {
                    body.setCurrentItemOrArmor(slot, best[slot].goods.copy());
                }
            }
        }
        return atShop;
    }

    /** The nearest shop within reach that sells something better it can afford, or null. */
    private Building wantedShop(Game game, Team team) {
        Building best = null;
        double bestDistance = SHOP_REACH * SHOP_REACH;
        for (Building building : game.getBuildings(team)) {
            if (!building.isComplete() || !Shop.keepsShop(building.type)) {
                continue;
            }
            double distance = distanceSq(building);
            if (distance >= bestDistance) {
                continue;
            }
            for (Shop.Offer offer : Shop.offers(team, building.type)) {
                int slot = slotFor(offer.goods);
                if (slot >= 0 && value(offer.goods, slot) > value(body.getEquipmentInSlot(slot), slot)
                    && affords(game, team, offer.cost())) {
                    best = building;
                    bestDistance = distance;
                    break;
                }
            }
        }
        return best;
    }

    /** Whether the team can pay and keep a reserve for its army, or plays a deathmatch, where nothing runs out. */
    private static boolean affords(Game game, Team team, Map<Resource, Long> cost) {
        if (game.isInfiniteResources()) {
            return true;
        }
        for (Map.Entry<Resource, Long> entry : cost.entrySet()) {
            if (team.getResource(entry.getKey()) < entry.getValue() + RESERVE) {
                return false;
            }
        }
        return true;
    }

    // Looting

    /** The nearest ruin chest within reach that no commander has looted yet, among the loaded ones. */
    private TileEntityChest nearestChest(Game game) {
        TileEntityChest best = null;
        double bestDistance = LOOT_REACH * LOOT_REACH;
        for (Ruin ruin : game.getRuins()) {
            double rx = ruin.getCenterX() - body.posX;
            double rz = ruin.getCenterZ() - body.posZ;
            if (rx * rx + rz * rz > (LOOT_REACH + 16) * (LOOT_REACH + 16)) {
                continue;
            }
            for (Object object : body.worldObj.loadedTileEntityList) {
                if (!(object instanceof TileEntityChest)) {
                    continue;
                }
                TileEntityChest chest = (TileEntityChest) object;
                if (chest.xCoord < ruin.minX - 1 || chest.xCoord > ruin.minX + ruin.sizeX
                    || chest.zCoord < ruin.minZ - 1
                    || chest.zCoord > ruin.minZ + ruin.sizeZ
                    || chest.yCoord < ruin.groundY - 2
                    || chest.yCoord > ruin.groundY + 16
                    || SimCommanders.get()
                        .looted(chest.xCoord, chest.yCoord, chest.zCoord)) {
                    continue;
                }
                double dx = chest.xCoord + 0.5 - body.posX;
                double dz = chest.zCoord + 0.5 - body.posZ;
                double distance = dx * dx + dz * dz;
                if (distance < bestDistance) {
                    best = chest;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** Takes from a chest what betters its gear, and a prayer book; the rest it leaves. */
    private void loot(TileEntityChest chest, Team team) {
        SimCommanders.get()
            .markLooted(chest.xCoord, chest.yCoord, chest.zCoord);
        StringBuilder took = new StringBuilder();
        for (int index = 0; index < chest.getSizeInventory(); index++) {
            ItemStack stack = chest.getStackInSlot(index);
            if (stack == null) {
                continue;
            }
            if (stack.getItem() instanceof ItemPrayerBook && !prayerBook) {
                prayerBook = true;
                prayerPoints = PlayerPrayers.MAX_POINTS;
                chest.setInventorySlotContents(index, null);
                took.append(took.length() > 0 ? ", " : "")
                    .append(stack.getDisplayName());
                continue;
            }
            int slot = slotFor(stack);
            if (slot >= 0 && value(stack, slot) > value(body.getEquipmentInSlot(slot), slot)) {
                ItemStack one = stack.splitStack(1);
                chest.setInventorySlotContents(index, stack.stackSize > 0 ? stack : null);
                body.setCurrentItemOrArmor(slot, one);
                took.append(took.length() > 0 ? ", " : "")
                    .append(one.getDisplayName());
            }
        }
        chest.markDirty();
        WarOfTheGods.LOG.info(
            "{} of {} looted a ruin chest at {},{},{}{}",
            body.getOwnerName(),
            team.getName(),
            chest.xCoord,
            chest.yCoord,
            chest.zCoord,
            took.length() > 0 ? ": " + took : ", nothing it wanted");
    }

    // Gear

    /** The equipment slot an item goes in: 0 for a weapon, 1 to 4 for boots to helmet, -1 for neither. */
    static int slotFor(ItemStack stack) {
        if (stack == null) {
            return -1;
        }
        if (stack.getItem() instanceof ItemArmor) {
            return 4 - ((ItemArmor) stack.getItem()).armorType;
        }
        return attackDamage(stack) > 0 ? 0 : -1;
    }

    /** How good an item is in a slot: a weapon's damage, a piece of armor's protection. */
    static double value(ItemStack stack, int slot) {
        if (stack == null) {
            return 0;
        }
        if (slot == 0) {
            return slotFor(stack) == 0 ? attackDamage(stack) : 0;
        }
        return stack.getItem() instanceof ItemArmor ? ((ItemArmor) stack.getItem()).damageReduceAmount : 0;
    }

    /** The damage an item adds when held, from its attack damage modifiers. */
    private static double attackDamage(ItemStack stack) {
        double damage = 0;
        for (Object modifier : stack.getAttributeModifiers()
            .get(SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName())) {
            AttributeModifier attribute = (AttributeModifier) modifier;
            if (attribute.getOperation() == 0) {
                damage += attribute.getAmount();
            }
        }
        return damage;
    }

    // Where things are

    private boolean near(Building building, double blocks) {
        return distanceSq(building) <= blocks * blocks;
    }

    private double distanceSq(Building building) {
        double dx = building.getCenterX() - body.posX;
        double dz = building.getCenterZ() - body.posZ;
        return dx * dx + dz * dz;
    }

    private Building nearestTemple(Game game, Team team) {
        Building best = null;
        double bestDistance = TEMPLE_REACH * TEMPLE_REACH;
        for (Building building : game.getBuildings(team)) {
            if (building.isComplete() && isTemple(building.type) && distanceSq(building) < bestDistance) {
                best = building;
                bestDistance = distanceSq(building);
            }
        }
        return best;
    }

    private static boolean isTemple(BuildingType type) {
        return PlayerPrayers.recharges(type);
    }

    /** Drops everything it had where it fell: its gear and its prayer book. */
    void dropAll(WorldServer world) {
        for (int slot = 0; slot < 5; slot++) {
            ItemStack stack = body.getEquipmentInSlot(slot);
            if (stack != null) {
                body.entityDropItem(stack.copy(), 0.5F);
                body.setCurrentItemOrArmor(slot, null);
            }
        }
        if (prayerBook) {
            body.entityDropItem(new ItemStack(WarOfTheGods.prayerBook), 0.5F);
            prayerBook = false;
            prayerPoints = 0;
            prayer = Prayer.NONE;
        }
    }
}
