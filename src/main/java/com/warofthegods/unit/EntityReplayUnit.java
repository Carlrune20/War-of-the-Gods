package com.warofthegods.unit;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.DamageSource;
import net.minecraft.world.World;

import com.warofthegods.game.Building;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;

/**
 * A unit in a replay: drawn just as the unit was, by its kind, team color, god and upgrades, but with no mind of its
 * own. The replay moves it where the unit went, turns it the way it faced, swings its weapon when it fought and lets it
 * fall when it died. Nothing can hurt it, and it is never saved: the replay world is rebuilt each time.
 */
public class EntityReplayUnit extends EntityUnit {

    /** Ticks it takes to fall over and vanish, as a mob does. */
    private static final int DEATH_TICKS = 20;

    private Team replayTeam;
    private double toX, toY, toZ;
    private float toYaw;
    private int steps;

    public EntityReplayUnit(World world) {
        super(world);
        noClip = true;
    }

    /** Dresses it as a unit of the team, of a kind and look. */
    public void dress(Team team, UnitKind kind, int number, int look) {
        replayTeam = team;
        setTeam(team, kind, number);
        setLook(look);
        updateTeam(team);
    }

    /** Takes in the team's upgrades as they change during the replay, for the armor and tools it shows. */
    public void redress(Team team) {
        replayTeam = team;
        updateTeam(team);
    }

    /** Moves it to a place over some ticks, turning to a heading; with 0 ticks it is there at once. */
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

    /** Swings its weapon or tool, or draws its bow, at what it is fighting or working on. */
    public void act(boolean shooting, boolean striking) {
        setDrawing(shooting);
        if (striking) {
            swingItem();
        }
    }

    /** Falls over and vanishes, as the unit did when it died. */
    public void die() {
        setDrawing(false);
        setHealth(0);
    }

    public boolean isDying() {
        return getHealth() <= 0;
    }

    @Override
    Team team() {
        return replayTeam;
    }

    /** It works at no building and no mine of the running game, whose ids are not the replay's. */
    @Override
    Building building() {
        return null;
    }

    @Override
    GoldMine mine() {
        return null;
    }

    @Override
    public void onLivingUpdate() {
        if (worldObj.isRemote) {
            super.onLivingUpdate();
            return;
        }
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
            steps--;
        }
        motionX = 0;
        motionY = 0;
        motionZ = 0;
    }

    /**
     * Never falls or is pushed, on the client either: it goes only where the replay puts it. It walks through
     * blocks, so falling on the client would take it down through the ground between the server's updates.
     */
    @Override
    public void moveEntityWithHeading(float strafe, float forward) {}

    @Override
    protected void onDeathUpdate() {
        if (++deathTime >= DEATH_TICKS) {
            setDead();
        }
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isEntityInvulnerable() {
        return true;
    }

    @Override
    public boolean canBePushed() {
        return false;
    }

    @Override
    protected void collideWithEntity(Entity entity) {}

    @Override
    public boolean writeToNBTOptional(NBTTagCompound tag) {
        return false;
    }

    @Override
    public boolean writeMountToNBT(NBTTagCompound tag) {
        return false;
    }
}
