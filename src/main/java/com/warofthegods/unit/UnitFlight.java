package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;

import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;

/**
 * How aviansie and Armadyl's heroes fly: keeping above the ground, diving to fight, and Kree'arra's wing beat.
 */
final class UnitFlight {

    final EntityUnit unit;

    UnitFlight(EntityUnit unit) {
        this.unit = unit;
    }

    /** Every so often Kree'arra beats his wings and throws the enemies round him back, hurting them. */
    void tickWingBeat() {
        if (--wingTicks > 0) {
            return;
        }
        List<EntityLivingBase> thrown = new ArrayList<>();
        for (Object object : unit.worldObj.getEntitiesWithinAABB(
            EntityLivingBase.class,
            unit.boundingBox.expand(WING_BEAT_RANGE, WING_BEAT_RANGE, WING_BEAT_RANGE))) {
            EntityLivingBase other = (EntityLivingBase) object;
            if (other != unit && other.isEntityAlive()
                && unit.getDistanceToEntity(other) <= WING_BEAT_RANGE
                && Units.get()
                    .isEnemy(unit, other)) {
                thrown.add(other);
            }
        }
        if (thrown.isEmpty()) {
            // Not yet; he beats them once there is someone to throw.
            wingTicks = 20;
            return;
        }
        wingTicks = WING_BEAT_TICKS;
        unit.swingItem();
        unit.playSound("mob.enderdragon.wings", 1.5F, 0.8F);
        for (EntityLivingBase other : thrown) {
            double dx = other.posX - unit.posX;
            double dz = other.posZ - unit.posZ;
            double distance = Math.max(0.5, Math.sqrt(dx * dx + dz * dz));
            other.attackEntityFrom(DamageSource.causeMobDamage(unit), WING_BEAT_DAMAGE);
            other.addVelocity(dx / distance * WING_BEAT_PUSH, 0.4, dz / distance * WING_BEAT_PUSH);
            other.velocityChanged = true;
        }
    }

    // ---------------------------------------------------------------- flight

    /** How high over the ground, trees and roofs included, fliers keep, and how fast they fly, in blocks a tick. */
    private static final double FLY_HEIGHT = 5;

    private static final double FLY_SPEED = 0.3;

    /** How much faster updrafts make them. */
    private static final double UPDRAFT_SPEED = 1.25;

    private static final int DIVE_TICKS = 60;

    /** How often Kree'arra beats his wings, how far that throws enemies round him, and how hard it hits them. */
    private static final int WING_BEAT_TICKS = 300;

    private static final double WING_BEAT_RANGE = 6;

    private static final double WING_BEAT_PUSH = 1.2;

    private static final float WING_BEAT_DAMAGE = 3;

    private boolean wasAirborne;

    private int wingTicks = WING_BEAT_TICKS;

    /**
     * A tick of flight: toward where it is going, keeping {@link #FLY_HEIGHT} over the ground under it and just
     * ahead, or down to the ground when it lands to fight; up over anything it flies into.
     */
    void fly() {
        Team team = unit.team();
        double speed = FLY_SPEED * (team != null && team.has(Upgrade.UPDRAFTS) ? UPDRAFT_SPEED : 1);
        double[] goal = unit.flight == null ? null : unit.flight.goal();
        double wantX = 0;
        double wantZ = 0;
        if (goal != null) {
            Game game = GameManager.getGame();
            if (game != null) {
                goal[0] = Math.max(game.getMinX() + 0.5, Math.min(game.getMaxX() + 0.5, goal[0]));
                goal[1] = Math.max(game.getMinZ() + 0.5, Math.min(game.getMaxZ() + 0.5, goal[1]));
            }
            double dx = goal[0] - unit.posX;
            double dz = goal[1] - unit.posZ;
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance < 0.5) {
                unit.flight.arrived();
            } else {
                double step = Math.min(speed, distance);
                wantX = dx / distance * step;
                wantZ = dz / distance * step;
                unit.rotationYaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90;
                unit.renderYawOffset = unit.rotationYaw;
            }
        }
        // Half its way each tick toward the speed it wants, so knockback and gusts still throw it about.
        unit.motionX = unit.motionX * 0.5 + wantX * 0.5;
        unit.motionZ = unit.motionZ * 0.5 + wantZ * 0.5;
        if (unit.landing) {
            unit.motionY = unit.onGround ? 0 : -FLY_SPEED;
        } else {
            int x = MathHelper.floor_double(unit.posX);
            int z = MathHelper.floor_double(unit.posZ);
            double ground = Math.max(
                unit.worldObj.getHeightValue(x, z),
                unit.worldObj.getHeightValue(
                    MathHelper.floor_double(unit.posX + wantX * 8),
                    MathHelper.floor_double(unit.posZ + wantZ * 8)));
            unit.motionY = Math.max(-FLY_SPEED, Math.min(FLY_SPEED, (ground + FLY_HEIGHT - unit.posY) * 0.2));
            if (unit.isCollidedHorizontally) {
                unit.motionY = FLY_SPEED;
            }
        }
        unit.moveEntity(unit.motionX, unit.motionY, unit.motionZ);
        boolean airborne = unit.isAirborne();
        if (wasAirborne && !airborne && unit.landing) {
            // Down on the enemy from above: the first blow lands harder.
            unit.diveTicks = DIVE_TICKS;
        }
        wasAirborne = airborne;
    }

    /** Whether one of Kree'arra's lieutenants lives on his team: Flight Kilisa, Wingman Skree or Flockleader Geerin. */
    boolean lieutenantLives() {
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            if (unit.teamId != null && unit.teamId.equals(unit.teamId)
                && (unit.kind == UnitKind.KILISA || unit.kind == UnitKind.SKREE || unit.kind == UnitKind.GEERIN)
                && unit.isEntityAlive()) {
                return true;
            }
        }
        return false;
    }
}
