package com.warofthegods.unit;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.DamageSource;

import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;

/**
 * Armor and shields for units. Armor, from the padded and plate armor upgrades, takes a share off blows up close, and
 * plate a little off arrows too; knights wear plate of their own. Warriors and knights also carry a shield, which takes
 * a share off arrows and thrown axes that hit them from the front, more with the kiteshield upgrades, and as much
 * off the knockback of those arrows; runite kiteshields take all of it. A shield is down for a moment after each swing,
 * so a
 * warrior trading blows is easy to shoot, and arrows from the side or behind, spells and trebuchet stones get past it.
 */
public final class Shields {

    /** Share of a blow up close that armor takes off: none, padded, plate. */
    static final float[] MELEE_BLOCK = { 0, 0.15F, 0.3F };
    /** Share of an arrow that armor takes off: none, padded, plate. */
    static final float[] ARROW_ARMOR = { 0, 0, 0.1F };
    /** Share of an arrow from the front that a shield takes off: plain, kiteshield, runite kiteshield. */
    static final float[] ARROW_BLOCK = { 0.2F, 0.4F, 0.6F };
    /**
     * Share of knockback from the front a shield lets through: as much less as the arrow damage it takes off, and none
     * at all with runite kiteshields.
     */
    static final float[] KNOCKBACK = { 1 - ARROW_BLOCK[0], 1 - ARROW_BLOCK[1], 0 };
    /** Health each armor upgrade adds. */
    public static final int PADDED_HEALTH = 2, PLATE_HEALTH = 2;
    /** How far round from straight ahead a shield covers: the cosine of 60 degrees. */
    private static final double FRONT = 0.5;
    /** Ticks after a swing that the shield is down. */
    static final int LOWERED_TICKS = 10;

    private Shields() {}

    /** Whether units of the kind carry a shield. */
    public static boolean carries(UnitKind kind) {
        return kind == UnitKind.SOLDIER || kind == UnitKind.WHITE_KNIGHT || kind == UnitKind.BLACK_KNIGHT;
    }

    /** Whether units of the kind wear plate of their own, whatever their team's armor upgrades. */
    public static boolean ownPlate(UnitKind kind) {
        return kind == UnitKind.WHITE_KNIGHT || kind == UnitKind.BLACK_KNIGHT;
    }

    /** The team's shields: 0 plain, 1 kiteshields, 2 runite kiteshields. */
    public static int shieldTier(Team team) {
        if (team == null) {
            return 0;
        }
        return team.has(Upgrade.RUNITE_KITESHIELDS) ? 2 : team.has(Upgrade.KITESHIELDS) ? 1 : 0;
    }

    /** The armor units of the kind wear on the team: 0 none, 1 padded, 2 plate. */
    public static int armorTier(UnitKind kind, Team team) {
        if (!kind.fights() || kind.isSiege()) {
            return 0;
        }
        if (ownPlate(kind)) {
            return 2;
        }
        if (team == null) {
            return 0;
        }
        return team.has(Upgrade.PLATE_ARMOR) ? 2 : team.has(Upgrade.PADDED_ARMOR) ? 1 : 0;
    }

    /** The health the team's armor upgrades add to units of the kind. */
    public static int armorHealth(UnitKind kind, Team team) {
        if (team == null || !kind.fights() || kind.isSiege() || ownPlate(kind)) {
            return 0;
        }
        return (team.has(Upgrade.PADDED_ARMOR) ? PADDED_HEALTH : 0)
            + (team.has(Upgrade.PLATE_ARMOR) ? PLATE_HEALTH : 0);
    }

    /** Whether the hit is a blow up close: from a creature itself, not a missile, spell or blast. */
    static boolean isBlow(DamageSource source) {
        Entity attacker = source.getEntity();
        return attacker instanceof EntityLivingBase && source.getSourceOfDamage() == attacker
            && !source.isProjectile()
            && !source.isMagicDamage()
            && !source.isExplosion();
    }

    /** Whether the hit is an arrow or a thrown axe, which a shield can stop. */
    static boolean isMissile(DamageSource source) {
        return source.isProjectile() && !source.isMagicDamage() && !source.isExplosion();
    }

    /** Whether what hit it came at it from the front, where its shield is. */
    static boolean fromFront(EntityLivingBase unit, DamageSource source) {
        Entity from = source.getSourceOfDamage();
        if (from == null) {
            return false;
        }
        double dx, dz;
        if (isMissile(source) && from.motionX * from.motionX + from.motionZ * from.motionZ > 1.0E-4) {
            // A missile comes from where it flies from.
            dx = -from.motionX;
            dz = -from.motionZ;
        } else {
            dx = from.posX - unit.posX;
            dz = from.posZ - unit.posZ;
        }
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4) {
            return true;
        }
        // Where it looks, which in a fight is at its foe; its body lags behind and swings round as it is pushed about.
        double yaw = Math.toRadians(unit.rotationYawHead);
        // Minecraft's facing: yaw 0 looks along +z, 90 along -x.
        double lookX = -Math.sin(yaw), lookZ = Math.cos(yaw);
        return (dx * lookX + dz * lookZ) / length >= FRONT;
    }

    /**
     * What is left of a hit once the unit's armor and shield have had their share, and how much of its knockback gets
     * through, as { damage, knockback share }.
     */
    static float[] guard(EntityUnit unit, Team team, DamageSource source, float amount, boolean shieldDown) {
        int armor = armorTier(unit.kind, team);
        float knockback = 1;
        if (isBlow(source)) {
            amount *= 1 - MELEE_BLOCK[armor];
        } else if (isMissile(source)) {
            amount *= 1 - ARROW_ARMOR[armor];
        }
        if (carries(unit.kind) && !shieldDown && isMissile(source) && fromFront(unit, source)) {
            int shield = shieldTier(team);
            amount *= 1 - ARROW_BLOCK[shield];
            knockback = KNOCKBACK[shield];
        }
        return new float[] { amount, knockback };
    }
}
