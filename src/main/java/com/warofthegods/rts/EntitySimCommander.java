package com.warofthegods.rts;

import java.util.UUID;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.DamageSource;
import net.minecraft.world.World;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Team;
import com.warofthegods.unit.Units;

import io.netty.buffer.ByteBuf;

/**
 * A commander the server plays, for simulated games: a body like a player's commander body, in their team's armor and
 * with a sword, that walks the field with its army and fights. It is told where to go and what to do with
 * /rts commander (see {@link SimCommanders}); between orders it fights any enemy that comes near, and with no order
 * it keeps with its team's army. When it dies it comes back at its town center a while later, as a player would.
 *
 * <p>
 * In a replay the same body stands in for every commander, played or simulated: then it only goes where the replay
 * says, and nothing hurts it.
 */
public class EntitySimCommander extends EntityCommanderBody {

    public enum Mode {
        /** Keeps with its team's fighting units, and fights what they fight. */
        FOLLOW,
        /** Walks to a point and stays there, fighting what comes near. */
        MOVE,
        /** Walks to a point, fighting everything on the way. */
        ATTACK,
        /** Stands where it is, fighting only what comes within reach. */
        HOLD
    }

    /** Blocks within which it goes for an enemy on its own. */
    private static final double SIGHT = 12;
    /** Blocks within which it strikes. */
    private static final double REACH = 2.6;
    private static final int STRIKE_TICKS = 12;
    private static final double SPEED = 0.32;
    /** Blocks of a long walk it plans at a time. */
    private static final int LEG = 24;

    private String teamId = "";
    private boolean puppet;
    private Mode mode = Mode.FOLLOW;
    private double goalX, goalZ;
    private EntityLivingBase target;
    private int strikeCooldown;
    private int thinkTicks;
    private double toX, toY, toZ;
    private float toYaw;
    private int steps;

    public EntitySimCommander(World world) {
        super(world);
    }

    /** A commander for the team, played by the server. */
    public static EntitySimCommander simulated(World world, Team team, String name) {
        EntitySimCommander commander = new EntitySimCommander(world);
        commander.teamId = team.getId();
        commander.setIdentity(UUID.randomUUID(), name);
        commander.setCustomNameTag(team.getColor() + name);
        commander.getEntityAttribute(SharedMonsterAttributes.maxHealth)
            .setBaseValue(40);
        commander.setHealth(40);
        commander.dress(team);
        return commander;
    }

    /** A commander as a replay shows it: where the replay puts it, nothing more. */
    public static EntitySimCommander puppet(World world, UUID id, String name, Team team) {
        EntitySimCommander commander = new EntitySimCommander(world);
        commander.puppet = true;
        commander.teamId = team == null ? "" : team.getId();
        commander.setIdentity(id, name);
        if (team != null) {
            commander.setCustomNameTag(team.getColor() + name);
            commander.dress(team);
        }
        return commander;
    }

    /** Puts on the team's armor, iron for Saradomin and Armadyl, dark iron for Zamorak, leather for Bandos. */
    void dress(Team team) {
        Item[] armor;
        if (team.getFaction() == Faction.ZAMORAK) {
            armor = new Item[] { WarOfTheGods.darkIron[3], WarOfTheGods.darkIron[2], WarOfTheGods.darkIron[1],
                WarOfTheGods.darkIron[0] };
        } else if (team.getFaction() == Faction.BANDOS) {
            armor = new Item[] { Items.leather_boots, Items.leather_leggings, Items.leather_chestplate,
                Items.leather_helmet };
        } else {
            armor = new Item[] { Items.iron_boots, Items.iron_leggings, Items.iron_chestplate, Items.iron_helmet };
        }
        setCurrentItemOrArmor(0, new ItemStack(Items.diamond_sword));
        for (int slot = 1; slot <= 4; slot++) {
            ItemStack stack = new ItemStack(armor[slot - 1]);
            if (((ItemArmor) armor[slot - 1]).getArmorMaterial() == ItemArmor.ArmorMaterial.CLOTH) {
                ((ItemArmor) armor[slot - 1]).func_82813_b(stack, team.getRgb());
            }
            setCurrentItemOrArmor(slot, stack);
        }
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        getAttributeMap().registerAttribute(SharedMonsterAttributes.attackDamage);
        getEntityAttribute(SharedMonsterAttributes.attackDamage).setBaseValue(7);
        getEntityAttribute(SharedMonsterAttributes.movementSpeed).setBaseValue(SPEED);
        // Far enough for the pathfinder to plan each leg of a long walk; with the default 16 every leg failed.
        getEntityAttribute(SharedMonsterAttributes.followRange).setBaseValue(LEG + 8);
    }

    @Override
    public boolean isSimulated() {
        return !puppet;
    }

    public boolean isPuppet() {
        return puppet;
    }

    /** Tells clients whether it is a replay's, so they never let it fall either. */
    @Override
    public void writeSpawnData(ByteBuf buffer) {
        super.writeSpawnData(buffer);
        buffer.writeBoolean(puppet);
    }

    @Override
    public void readSpawnData(ByteBuf buffer) {
        super.readSpawnData(buffer);
        puppet = buffer.readBoolean();
    }

    /** No player of its own: the server plays it, or a replay moves it. */
    @Override
    protected boolean followsOwner() {
        return false;
    }

    /** A replay's commander only goes where the replay puts it, never falling or pushed on the client either. */
    @Override
    public void moveEntityWithHeading(float strafe, float forward) {
        if (!puppet) {
            super.moveEntityWithHeading(strafe, forward);
        }
    }

    @Override
    public String getTeamIdOrNull() {
        return teamId.isEmpty() ? null : teamId;
    }

    @Override
    public boolean isFightable() {
        return !puppet && isEntityAlive();
    }

    public Mode getMode() {
        return mode;
    }

    /** Gives it an order: where to go and how. */
    public void order(Mode mode, double x, double z) {
        this.mode = mode;
        goalX = x;
        goalZ = z;
        if (mode != Mode.ATTACK) {
            target = null;
        }
        getNavigator().clearPathEntity();
    }

    public EntityLivingBase getTarget() {
        return target;
    }

    @Override
    protected boolean isAIEnabled() {
        return true;
    }

    @Override
    protected boolean canDespawn() {
        return false;
    }

    @Override
    public void onLivingUpdate() {
        if (worldObj.isRemote) {
            super.onLivingUpdate();
            return;
        }
        if (puppet) {
            updateArmSwingProgress();
            if (steps > 0) {
                double share = 1.0 / steps;
                float turn = net.minecraft.util.MathHelper.wrapAngleTo180_float(toYaw - rotationYaw);
                setPositionAndRotation(
                    posX + (toX - posX) * share,
                    posY + (toY - posY) * share,
                    posZ + (toZ - posZ) * share,
                    rotationYaw + turn * (float) share,
                    0);
                rotationYawHead = rotationYaw;
                renderYawOffset = rotationYaw;
                steps--;
            }
            motionX = 0;
            motionY = 0;
            motionZ = 0;
            return;
        }
        updateArmSwingProgress();
        super.onLivingUpdate();
    }

    /** Thinks where to go and whom to fight, a few times a second. */
    @Override
    protected void updateAITick() {
        if (puppet || worldObj.isRemote) {
            return;
        }
        if (strikeCooldown > 0) {
            strikeCooldown--;
        }
        Game game = GameManager.getGame();
        Team team = game == null ? null : game.getTeam(teamId);
        if (team == null) {
            return;
        }
        if (target != null && (!target.isEntityAlive() || target.worldObj != worldObj
            || getDistanceSqToEntity(target) > SIGHT * SIGHT * 4)) {
            target = null;
        }
        if (target == null && thinkTicks-- <= 0) {
            thinkTicks = 5;
            double sight = mode == Mode.HOLD ? REACH + 1 : SIGHT;
            target = Units.get()
                .findEnemyNear(worldObj, team, posX, posY + 1, posZ, sight);
        }
        if (target != null) {
            getLookHelper().setLookPositionWithEntity(target, 30, 30);
            double distance = getDistanceToEntity(target);
            if (distance <= REACH) {
                getNavigator().clearPathEntity();
                if (strikeCooldown == 0) {
                    swingItem();
                    attackEntityAsMob(target);
                    strikeCooldown = STRIKE_TICKS;
                }
            } else if (mode != Mode.HOLD && getNavigator().noPath()) {
                getNavigator().tryMoveToEntityLiving(target, 1.0);
            } else if (mode != Mode.HOLD && thinkTicks == 5) {
                getNavigator().tryMoveToEntityLiving(target, 1.0);
            }
            return;
        }
        double gx = goalX;
        double gz = goalZ;
        if (mode == Mode.FOLLOW) {
            double[] army = SimCommanders.armyCenter(game, team, this);
            if (army == null) {
                return;
            }
            gx = army[0];
            gz = army[1];
        } else if (mode == Mode.HOLD) {
            return;
        }
        double dx = gx - posX;
        double dz = gz - posZ;
        if (dx * dx + dz * dz > (mode == Mode.FOLLOW ? 36 : 4) && getNavigator().noPath()) {
            // A long way is walked a piece at a time, as the vanilla pathfinder looks only so far.
            double length = Math.sqrt(dx * dx + dz * dz);
            double step = Math.min(length, LEG);
            double x = posX + dx / length * step;
            double z = posZ + dz / length * step;
            int y = worldObj.getHeightValue((int) Math.floor(x), (int) Math.floor(z));
            getNavigator().tryMoveToXYZ(x, y, z, 1.0);
        }
    }

    /** Moves a replay's commander to a place over some ticks. */
    public void moveTo(double x, double y, double z, float yaw, int ticks) {
        toX = x;
        toY = y;
        toZ = z;
        toYaw = yaw;
        steps = ticks;
        if (ticks <= 0) {
            setPositionAndRotation(x, y, z, yaw, 0);
            rotationYawHead = yaw;
        }
    }

    public void setReplayHealth(float health) {
        if (getHealth() > 0) {
            setHealth(Math.max(0.5F, Math.min(health, getMaxHealth())));
        }
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        if (puppet) {
            return false;
        }
        return super.attackEntityFrom(source, amount);
    }

    @Override
    public void onDeath(DamageSource source) {
        super.onDeath(source);
        if (!worldObj.isRemote && !puppet) {
            SimCommanders.get()
                .died(this);
        }
    }

    @Override
    public boolean writeToNBTOptional(NBTTagCompound tag) {
        return false;
    }
}
