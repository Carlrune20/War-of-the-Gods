package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.building.Buildings;
import com.warofthegods.game.Building;
import com.warofthegods.game.Faction;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.SafeMode;
import com.warofthegods.game.Spell;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.rts.Commanders;
import com.warofthegods.unit.EntityUnit.Order;
import com.warofthegods.unit.EntityUnit.Stance;

/**
 * How a unit fights: attacking units and buildings, guarding its post, archers drawing and shooting, mages casting,
 * lesser demons hurling fireballs and trebuchets bombarding.
 */
public final class UnitFighting {

    final EntityUnit unit;

    UnitFighting(EntityUnit unit) {
        this.unit = unit;
    }

    /** Ticks an archer draws its bow for, as long as a player takes to draw one fully. */
    private static final int DRAW_TICKS = 20;

    /** How much harder a Zamorak mage's fire strikes than a dark wizard's. */
    private static final int MAGE_EXTRA_DAMAGE = 4;

    /**
     * A lesser demon hurls a fireball between its blows every so often, at least and at most unit many ticks apart:
     * the fireball's damage, how far it throws one and how long it takes to wind up.
     */
    static final int FIREBALL_MIN_TICKS = 200;

    private static final int FIREBALL_MAX_TICKS = 300;

    private static final float FIREBALL_DAMAGE = 10;

    private static final double FIREBALL_RANGE = 16;

    private static final int FIREBALL_WINDUP = 12;

    /** Share of a blow's damage to a building that an arrow does with fire arrows, rather than half. */
    static final double FIRE_ARROW_BUILDING_SHARE = 0.8;

    /** Ticks an archer waits after a shot before drawing again. */
    private static final int ARCHER_REST = 10;

    /**
     * Most ticks an archer's draw runs short or long, at random each shot, so archers ordered together loose round the
     * same time but not all on one tick.
     */
    static final int SHOT_JITTER = 4;

    /**
     * How far an archer's arrow strays from where it aims, as the spread of a bell curve in blocks for each block to
     * the target; less once its team has steady aim from the archery range. A player's bow strays about 0.0075.
     */
    static final double AIM_SPREAD = 0.02;

    static final double STEADY_AIM_SPREAD = 0.006;

    /** Ticks this draw takes, picked when it starts. */
    private int drawLength = DRAW_TICKS;

    /**
     * A trebuchet takes aim for so many ticks, lets the arm swing, lets the stone go so many ticks into the swing, and
     * winds the arm back down for so many ticks after a throw before it can aim again.
     */
    private static final int TREBUCHET_AIM = 30;

    public static final int TREBUCHET_RELEASE = 4;

    public static final int TREBUCHET_RELOAD = 160;

    /** How far a target may move off before archers stop heading for the spots they were given to shoot from. */
    private static final double SPOT_DRIFT = 6;

    /** How far from its post a guarding unit follows whoever hit it, unless its stance lets it chase further. */
    private static final double PURSUIT_RANGE = 48;

    /** How far round where Skree's spells land they hit. */
    private static final double SKREE_SPLASH = 2;

    /** How far below it a target has to be for an archer of Armadyl or an aviansie ranger to shoot it from above. */
    private static final double HIGH_SHOT = 4;

    /** Times less an unarmed goblin's punch does to a building than an armed goblin's axe. */
    private static final int PUNCH_BUILDING_DIVISOR = 3;

    /** How much harder a hobgoblin's spear hits a rider or a centaur. */
    static final float SPEAR_VS_RIDERS = 2.0F;

    /** Whether the target picked up while guarding is one that hit the unit, which it follows further. */
    private boolean provoked;

    /**
     * The square of how close it has to be to hit the target with a blow, measured to the target's middle: a
     * man's reach and the target's half breadth as it is drawn, so it stops at the side of a trebuchet or a demon
     * rather than walking into it. Slack is added to the square of a man's reach, as when it only looks whether it
     * could.
     */
    private double meleeReachSq(EntityLivingBase target, double slack) {
        double reach = Math.sqrt(unit.width * 2 * unit.width * 2 + target.width + slack);
        if (target instanceof EntityUnit) {
            reach += ((EntityUnit) target).hitMargin();
        }
        return reach * reach;
    }

    /**
     * Draws an archer's bow a tick further; returns true once it is fully drawn, when the arrow goes, after which it
     * rests a moment before drawing again.
     */
    private boolean drawBow() {
        if (unit.attackCooldown > 0) {
            return false;
        }
        unit.drewThisTick = true;
        if (unit.drawTicks == 0) {
            unit.setDrawing(true);
            drawLength = unit.kind.isSiege() ? TREBUCHET_AIM
                : DRAW_TICKS + unit.getRNG()
                    .nextInt(SHOT_JITTER * 2 + 1) - SHOT_JITTER;
        }
        if (++unit.drawTicks < drawLength) {
            return false;
        }
        unit.drawTicks = 0;
        unit.drewThisTick = false;
        unit.setDrawing(false);
        unit.attackCooldown = unit.kind.isSiege() ? TREBUCHET_RELOAD : ARCHER_REST;
        return true;
    }

    void tickAttack() {
        EntityLivingBase current = resolveTarget();
        boolean tooFar = unit.defending && unit.hasPost
            && current != null
            && (unit.stance == Stance.HOLD ? !inReach(current)
                : current.getDistance(unit.postX, current.posY, unit.postZ) > leash());
        if (current == null || tooFar) {
            if (unit.defending) {
                unit.backToPost();
            } else {
                unit.nextAttack();
            }
            return;
        }
        unit.getLookHelper()
            .setLookPositionWithEntity(current, 30, 30);
        if (unit.kind == UnitKind.LESSER_DEMON && hurlFireball(current)) {
            unit.progressTicks = 0;
            return;
        }
        double distanceSq = unit.getDistanceSq(current.posX, current.boundingBox.minY, current.posZ);
        if (unit.hasSpot) {
            // First into line with the other archers, unless the target has gone elsewhere meanwhile.
            double drift = Math.hypot(current.posX - unit.anchorX, current.posZ - unit.anchorZ);
            if (drift > SPOT_DRIFT || unit.distanceTo(unit.spotX, unit.spotZ) <= 1.2) {
                unit.hasSpot = false;
                unit.getNavigator()
                    .clearPathEntity();
            } else {
                if (unit.getNavigator()
                    .noPath() && --unit.planTicks <= 0) {
                    unit.planTicks = SafeMode.stretch(20);
                    unit.navigation.walkToward(unit.spotX, unit.spotZ);
                }
                if (!unit.navigation.madeProgress()) {
                    unit.hasSpot = false;
                }
                return;
            }
        }
        if (!unit.kind.ranged && current instanceof EntityUnit
            && ((EntityUnit) current).isAirborne()
            && !unit.isAirborne()) {
            // Out of reach of its sword: let it go.
            unit.target = null;
            unit.targetId = null;
            if (unit.defending) {
                unit.backToPost();
            } else {
                unit.nextAttack();
            }
            return;
        }
        if (unit.kind.landsToFight() && Math.hypot(current.posX - unit.posX, current.posZ - unit.posZ) <= LAND_RANGE
            && !(current instanceof EntityUnit && ((EntityUnit) current).isAirborne())) {
            unit.landing = true;
        }
        double reach = unit.archerRange() + (shootsFromAbove(current) ? 2 : 0);
        if (unit.kind.ranged && distanceSq <= reach * reach
            && unit.getEntitySenses()
                .canSee(current)) {
            unit.getNavigator()
                .clearPathEntity();
            if (drawBow()) {
                shoot(current);
            }
            unit.progressTicks = 0;
            return;
        }
        if (!unit.kind.ranged && distanceSq <= meleeReachSq(current, 0)) {
            if (unit.attackCooldown <= 0 && unit.getEntitySenses()
                .canSee(current)) {
                unit.attackCooldown = 20;
                unit.swingItem();
                unit.attackEntityAsMob(current);
            }
            unit.progressTicks = 0;
            return;
        }
        if (--unit.planTicks <= 0) {
            unit.planTicks = 10 + unit.getRNG()
                .nextInt(5);
            if (Math.sqrt(distanceSq) > 3) {
                unit.triedToMove = true;
            }
            if (Math.sqrt(distanceSq) > EntityUnit.LEG || !unit.navigation.pathTo(current)) {
                unit.navigation.walkToward(current.posX, current.posZ);
            }
        }
        if (!unit.navigation.madeProgress()) {
            if (unit.defending) {
                unit.backToPost();
            } else {
                // Out of reach: on to the next enemy queued, if any.
                unit.nextAttack();
            }
        }
    }

    void tickAttackBuilding() {
        Building building = unit.targetBuilding();
        if (building == null && unit.breakingId != 0 && unit.buildingId == unit.breakingId) {
            // Through the wall: on with what it was doing.
            unit.navigation.resumeAfterBreach();
            return;
        }
        if (building == null) {
            if (unit.defending) {
                unit.backToPost();
            } else {
                unit.nextAttack();
            }
            return;
        }
        // Enemies coming at a unit on guard, or on an attack move, come first.
        if ((unit.defending || unit.attackMove) && --unit.scanTicks <= 0) {
            unit.scanTicks = 10 + unit.getRNG()
                .nextInt(5);
            EntityLivingBase enemy = Units.get()
                .findEnemyNear(unit, unit.guardRange());
            if (enemy != null) {
                if (unit.defending) {
                    defend(enemy);
                } else {
                    unit.engage(enemy);
                }
                return;
            }
        }
        if (unit.kind.landsToFight() && building.distanceTo(unit.posX, unit.posZ) <= LAND_RANGE) {
            unit.landing = true;
        }
        if (building.distanceTo(unit.posX, unit.posZ) <= unit.buildingReach()) {
            unit.getNavigator()
                .clearPathEntity();
            unit.getLookHelper()
                .setLookPosition(building.getCenterX(), building.groundY + 1, building.getCenterZ(), 30, 30);
            // Knights hit buildings harder than warriors, and heroes harder still.
            // Orks and ogres smash them harder still.
            int damage = (int) (Config.unitBuildingDamage
                * (1 + (unit.kind.extraDamage + unit.kind.extraArrowDamage) / 3)
                * unit.kind.buildingDamageFactor());
            // Bare fists barely dent a wall: unarmed goblins hit buildings a third as hard.
            if (EntityUnit.unarmed(unit.kind, unit.team())) {
                damage = Math.max(1, damage / PUNCH_BUILDING_DIVISOR);
            }
            if (unit.kind.ranged) {
                if (drawBow()) {
                    // A trebuchet's stone does its damage where it bursts.
                    if (unit.kind.isSiege()) {
                        unit.throwStone(building.getCenterX(), building.groundY + 1, building.getCenterZ());
                        unit.progressTicks = 0;
                        return;
                    }
                    // A wizard's spell, or an archer's arrow; either way the building takes the same.
                    if (unit.kind.isCaster()) {
                        EntitySpell spell = new EntitySpell(unit.worldObj, unit, unit.teamId, pickSpell(null), 0);
                        spell.aimAt(building.getCenterX(), building.groundY + 2, building.getCenterZ());
                        unit.worldObj.spawnEntityInWorld(spell);
                    } else {
                        EntityTeamArrow arrow = new EntityTeamArrow(unit.worldObj, unit);
                        arrow.aimAt(building.getCenterX(), building.groundY + 2, building.getCenterZ(), 0);
                        Team shooter = unit.team();
                        arrow.setFlaming(shooter != null && shooter.has(Upgrade.FIRE_ARROWS));
                        arrow.setAxe(unit.kind.throwsAxes());
                        unit.worldObj.spawnEntityInWorld(arrow);
                        unit.playSound(
                            "random.bow",
                            1.0F,
                            1.0F / (unit.getRNG()
                                .nextFloat() * 0.4F + 0.8F));
                    }
                    // An arrow does half a blow; a fire arrow, which sets the timbers smouldering, a good deal more.
                    Team team = unit.team();
                    boolean fire = !unit.kind.isCaster() && team != null && team.has(Upgrade.FIRE_ARROWS);
                    int hit = fire ? (int) (damage * FIRE_ARROW_BUILDING_SHARE) : damage / 2;
                    Buildings.get()
                        .damage(building, hit, unit.getLabel(), unit);
                }
            } else if (unit.attackCooldown <= 0) {
                unit.attackCooldown = 20;
                unit.swingItem();
                Buildings.get()
                    .damage(building, damage, unit.getLabel(), unit);
            }
            if (GameManager.getGame() != null && GameManager.getGame()
                .getBuilding(building.id) == null) {
                WarFavor.razed(unit);
            }
            unit.progressTicks = 0;
            return;
        }
        unit.walkTo(building);
    }

    /** Rolls in range of the spot, takes aim and throws, then stands where it threw from. */
    void tickBombard() {
        if (unit.distanceTo(unit.goalX, unit.goalZ) > unit.archerRange()) {
            if (unit.getNavigator()
                .noPath() && --unit.planTicks <= 0) {
                unit.planTicks = SafeMode.stretch(20);
                unit.navigation.walkToward(unit.goalX, unit.goalZ);
            }
            if (!unit.navigation.madeProgress()) {
                unit.guardHere();
            }
            return;
        }
        unit.getNavigator()
            .clearPathEntity();
        unit.getLookHelper()
            .setLookPosition(unit.goalX, unit.bombardY, unit.goalZ, 30, 30);
        unit.progressTicks = 0;
        if (drawBow()) {
            unit.throwStone(unit.goalX, unit.bombardY, unit.goalZ);
            unit.guardHere();
        }
    }

    void tickGuard() {
        if (!unit.hasPost) {
            unit.postX = unit.posX;
            unit.postZ = unit.posZ;
            unit.hasPost = true;
        }
        if (unit.kind.fights() && unit.stance != Stance.PASSIVE && --unit.scanTicks <= 0) {
            unit.scanTicks = SafeMode.stretch(
                10 + unit.getRNG()
                    .nextInt(5));
            EntityLivingBase enemy = Units.get()
                .findEnemyNear(unit, unit.guardRange());
            if (enemy != null && (unit.stance != Stance.HOLD || inReach(enemy))) {
                defend(enemy);
                return;
            }
            double buildingRange = unit.kind.ranged ? unit.archerRange()
                : unit.stance == Stance.HOLD ? Buildings.REACH : EntityUnit.GUARD_RANGE;
            Building building = Units.get()
                .findEnemyBuildingNear(unit, buildingRange, !unit.aiControlled);
            if (building != null) {
                unit.order = Order.ATTACK_BUILDING;
                unit.buildingId = building.id;
                unit.defending = true;
                unit.startOrder();
                return;
            }
        }
        if (unit.distanceTo(unit.postX, unit.postZ) > 2 && unit.getNavigator()
            .noPath() && --unit.planTicks <= 0) {
            unit.planTicks = SafeMode.stretch(40);
            unit.navigation.walkToward(unit.postX, unit.postZ);
        }
    }

    void defend(EntityLivingBase enemy) {
        defend(enemy, false);
    }

    /** Fights the enemy from guard; one that hit the unit it follows further from its post. */
    void defend(EntityLivingBase enemy, boolean hitBy) {
        unit.order = Order.ATTACK;
        unit.target = enemy;
        unit.targetId = null;
        unit.defending = true;
        unit.startOrder();
        provoked = hitBy;
    }

    /** Whether it is an archer of Armadyl or an aviansie ranger well above the target, to shoot farther and harder. */
    private boolean shootsFromAbove(EntityLivingBase target) {
        if (target == null || unit.posY - target.posY < HIGH_SHOT) {
            return false;
        }
        Team team = unit.team();
        return unit.kind == UnitKind.AVIANSIE_RANGER
            || unit.kind == UnitKind.ARCHER && team != null && team.getFaction() == Faction.ARMADYL;
    }

    /** Whether the unit can hit the target from where it stands, by sword or by bow. */
    private boolean inReach(EntityLivingBase target) {
        double distanceSq = unit.getDistanceSq(target.posX, target.boundingBox.minY, target.posZ);
        if (unit.kind.ranged) {
            double range = unit.archerRange() + (shootsFromAbove(target) ? 2 : 0);
            return distanceSq <= range * range;
        }
        return distanceSq <= meleeReachSq(target, 1);
    }

    private void shoot(EntityLivingBase victim) {
        if (unit.kind.isSiege()) {
            unit.throwStone(victim.posX, victim.boundingBox.minY, victim.posZ);
            return;
        }
        if (unit.kind.isCaster()) {
            cast(victim);
            return;
        }
        Team team = unit.team();
        EntityTeamArrow arrow = new EntityTeamArrow(unit.worldObj, unit);
        arrow.aim(
            victim,
            arrowDamage() + (shootsFromAbove(victim) ? 1 : 0)
                + (unit.kind == UnitKind.KREEARRA && unit.wings.lieutenantLives() ? LIEUTENANT_BONUS : 0),
            aimSpread());
        arrow.setFlaming(team != null && team.has(Upgrade.FIRE_ARROWS));
        if (unit.kind.throwsAxes()) {
            // An axe-thrower throws the axe in its hand, with a swing of its arm.
            arrow.setAxe(true);
            unit.swingItem();
            unit.worldObj.spawnEntityInWorld(arrow);
            unit.playSound(
                "random.bow",
                0.8F,
                0.5F + unit.getRNG()
                    .nextFloat() * 0.2F);
            return;
        }
        unit.worldObj.spawnEntityInWorld(arrow);
        unit.playSound(
            "random.bow",
            1.0F,
            1.0F / (unit.getRNG()
                .nextFloat() * 0.4F + 0.8F));
    }

    /** The damage of the unit's arrows, with its team's upgrades. */
    double arrowDamage() {
        Team team = unit.team();
        return Config.archerDamage + unit.kind.extraArrowDamage
            + (team != null && team.has(Upgrade.FLETCHING) ? 1 : 0)
            + (unit.kind == UnitKind.ARCHER && team != null && team.has(Upgrade.ARMADYL_CROSSBOWS) ? 2 : 0);
    }

    /**
     * How far the unit's arrows stray for each block to the target: archers from the archery range aim loosely until
     * their team has steady aim; heroes and everyone else aim true.
     */
    double aimSpread() {
        if (unit.kind != UnitKind.ARCHER) {
            return 0;
        }
        Team team = unit.team();
        return team != null && team.has(Upgrade.STEADY_AIM) ? STEADY_AIM_SPREAD : AIM_SPREAD;
    }

    /** Casts a spell at the victim: now and then a curse it is not already under, otherwise a strike. */
    private void cast(EntityLivingBase victim) {
        Spell spell = pickSpell(victim);
        float damage = spell.isCurse() ? 0
            : spell.damage + (unit.kind == UnitKind.ZAMORAK_MAGE ? MAGE_EXTRA_DAMAGE : unit.kind.extraArrowDamage);
        EntitySpell bolt = new EntitySpell(unit.worldObj, unit, unit.teamId, spell, damage);
        if (unit.kind == UnitKind.SKREE) {
            // Skree's gusts blow over everyone round where they land.
            bolt.setSplash(SKREE_SPLASH);
        }
        bolt.aim(victim);
        unit.worldObj.spawnEntityInWorld(bolt);
        unit.playSound(
            spell == Spell.FIRE ? "mob.ghast.fireball" : "random.fizz",
            0.6F,
            1.2F + unit.getRNG()
                .nextFloat() * 0.3F);
    }

    /**
     * A lesser demon's fireball, between its blows: when it is due and the target is in sight and in range, the demon
     * stops and winds up, its arm raised, and then hurls it. Returns whether it is busy throwing unit tick.
     */
    private boolean hurlFireball(EntityLivingBase victim) {
        if (unit.hurlTicks > 0) {
            unit.getNavigator()
                .clearPathEntity();
            if (--unit.hurlTicks > 0) {
                return true;
            }
            unit.setDrawing(false);
            unit.fireballTicks = FIREBALL_MIN_TICKS + unit.getRNG()
                .nextInt(FIREBALL_MAX_TICKS - FIREBALL_MIN_TICKS + 1);
            EntitySpell ball = new EntitySpell(unit.worldObj, unit, unit.teamId, Spell.FIREBALL, FIREBALL_DAMAGE);
            ball.aim(victim);
            unit.worldObj.spawnEntityInWorld(ball);
            unit.swingItem();
            unit.playSound(
                "mob.ghast.fireball",
                1.5F,
                0.6F + unit.getRNG()
                    .nextFloat() * 0.2F);
            return true;
        }
        if (unit.fireballTicks > 0 || unit.getDistanceSqToEntity(victim) > FIREBALL_RANGE * FIREBALL_RANGE
            || !unit.getEntitySenses()
                .canSee(victim)) {
            return false;
        }
        unit.hurlTicks = FIREBALL_WINDUP;
        unit.setDrawing(true);
        unit.getNavigator()
            .clearPathEntity();
        ((WorldServer) unit.worldObj)
            .func_147487_a("flame", unit.posX, unit.posY + unit.height * 0.8, unit.posZ, 15, 0.4, 0.4, 0.4, 0.02);
        unit.playSound("mob.blaze.breathe", 1.0F, 0.6F);
        return true;
    }

    /** One of the spells it knows: a curse the victim is not under, one time in three, else a strike at random. */
    private Spell pickSpell(EntityLivingBase victim) {
        List<Spell> strikes = new ArrayList<>();
        List<Spell> curses = new ArrayList<>();
        for (Spell spell : unit.kind.spells()) {
            if (!spell.isCurse()) {
                strikes.add(spell);
            } else if (victim != null && !victim.isPotionActive(spell.potion)) {
                curses.add(spell);
            }
        }
        if (!curses.isEmpty() && (strikes.isEmpty() || unit.getRNG()
            .nextInt(3) == 0)) {
            return curses.get(
                unit.getRNG()
                    .nextInt(curses.size()));
        }
        return strikes.isEmpty() ? Spell.FIRE
            : strikes.get(
                unit.getRNG()
                    .nextInt(strikes.size()));
    }

    /**
     * How far from the unit's post an enemy it picked up on guard may be before it gives up and goes back. An archer
     * shoots from where it stands, so its range adds to how far it walks; whoever hit the unit it follows further.
     */
    private double leash() {
        double chase = provoked ? Math.max(unit.stance.chaseRange, PURSUIT_RANGE) : unit.stance.chaseRange;
        return chase + (unit.kind.ranged ? unit.archerRange() : 0);
    }

    EntityLivingBase resolveTarget() {
        if (unit.target != null && (!unit.target.isEntityAlive() || unit.target.worldObj != unit.worldObj)) {
            unit.target = null;
        }
        if (unit.target instanceof EntityPlayer && Commanders.get()
            .isCommanding(unit.target.getUniqueID())) {
            // They went up to command; their body stayed here.
            unit.target = Commanders.get()
                .bodyOf(unit.target.getUniqueID());
        }
        if (unit.target == null && unit.targetId != null) {
            unit.target = Units.get()
                .findLiving(unit.worldObj, unit.targetId);
            if (unit.target == null || !unit.target.isEntityAlive()) {
                unit.target = null;
                unit.targetId = null;
            }
        }
        return unit.target;
    }

    /** How close to what it fights, across the ground, an aviansie warrior comes down to fight it on foot. */
    private static final double LAND_RANGE = 6;

    /** What the first blow after a dive adds, Kilisa's more, and how long after landing it has to land. */
    static final int DIVE_BONUS = 4;

    static final int KILISA_DIVE_BONUS = 6;

    /** What Kree'arra's shots add while one of his lieutenants lives. */
    private static final int LIEUTENANT_BONUS = 3;
}
