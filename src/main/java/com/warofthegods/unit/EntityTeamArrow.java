package com.warofthegods.unit;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/**
 * An arrow shot by an archer or a tower, which remembers its team so it never hurts the team or its allies, nor sets
 * them alight. It flies as
 * fast as from a player's fully drawn bow, trailing the same crit sparks. It cannot be picked up and is gone a few
 * seconds after it lands.
 */
public class EntityTeamArrow extends EntityArrow {

    /**
     * The speed arrows fly at, that of a player's fully drawn bow; vanilla multiplies an arrow's damage by its speed
     * when it hits.
     */
    private static final float SPEED = 3.0F;

    /** Whether it is a fire arrow, kept where the client sees it to draw the flames. */
    private static final int FLAMING = 17;
    /** Whether it is a goblin's thrown axe rather than an arrow, kept where the client sees it to draw the axe. */
    private static final int AXE = 18;

    private String teamId = "";

    /** Whether it was loosed high in an arrow rain, which takes longer to come down. */
    private boolean volley;

    /** Whether it has come down in a block yet. */
    private boolean landed;

    public EntityTeamArrow(World world) {
        super(world);
        canBePickedUp = 0;
    }

    /** An arrow of a tower, which has no entity to shoot it. */
    public EntityTeamArrow(World world, double x, double y, double z, String teamId) {
        super(world, x, y, z);
        this.teamId = teamId;
        canBePickedUp = 0;
    }

    /** An arrow of an archer, starting at its eyes. */
    public EntityTeamArrow(World world, EntityUnit shooter) {
        super(world);
        shootingEntity = shooter;
        teamId = shooter.getTeamId();
        canBePickedUp = 0;
        setLocationAndAngles(shooter.posX, shooter.posY + shooter.getEyeHeight() - 0.1, shooter.posZ, 0, 0);
        yOffset = 0;
    }

    public String getTeamId() {
        return teamId;
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        dataWatcher.addObject(FLAMING, (byte) 0);
        dataWatcher.addObject(AXE, (byte) 0);
    }

    /** Makes it an axe a goblin threw: it flies and hits as an arrow does, but is drawn as a spinning axe. */
    public void setAxe(boolean axe) {
        dataWatcher.updateObject(AXE, (byte) (axe ? 1 : 0));
    }

    public boolean isAxe() {
        return dataWatcher.getWatchableObjectByte(AXE) != 0;
    }

    /**
     * A fire arrow flies in flames and sets what it hurts alight. It is not itself on fire, since a burning arrow sets
     * whatever it touches alight, friends it flies past included; {@link Combat} lights only enemies it hurts.
     */
    public void setFlaming(boolean flaming) {
        dataWatcher.updateObject(FLAMING, (byte) (flaming ? 1 : 0));
    }

    public boolean isFlaming() {
        return dataWatcher.getWatchableObjectByte(FLAMING) != 0;
    }

    @Override
    public boolean canRenderOnFire() {
        return isFlaming() || super.canRenderOnFire();
    }

    /**
     * Sends it at where the target will be when it gets there, a little high for the drop over the distance, to do
     * about damage when it hits; a crit adds up to half again.
     */
    public void aim(Entity target, double damage) {
        aim(target, damage, 0);
    }

    /**
     * As {@link #aim(Entity, double)}, aiming loosely: the spot it goes for strays from the target at random, by
     * spread blocks for each block away as the spread of a bell curve, half as much up and down.
     */
    public void aim(Entity target, double damage, double spread) {
        double height = target instanceof EntityLivingBase ? target.height * 0.6 : 0.5;
        double dx = target.posX - posX;
        double dz = target.posZ - posZ;
        double flat = Math.sqrt(dx * dx + dz * dz);
        double ticks = flat / SPEED;
        double stray = spread * flat;
        aimAt(
            target.posX + target.motionX * ticks + rand.nextGaussian() * stray,
            target.boundingBox.minY + height + rand.nextGaussian() * stray * 0.5,
            target.posZ + target.motionZ * ticks + rand.nextGaussian() * stray,
            damage);
    }

    public void aimAt(double x, double y, double z, double damage) {
        double dx = x - posX;
        double dy = y - posY;
        double dz = z - posZ;
        double flat = Math.sqrt(dx * dx + dz * dz);
        // Gravity pulls it down by about 0.0032 blocks times the distance squared at this speed.
        setThrowableHeading(dx, dy + flat * flat * 0.0032, dz, SPEED, 1);
        setDamage(damage / SPEED);
        setIsCritical(true);
    }

    /**
     * Looses it high in an arrow rain with the motion given, to do about damage where it comes down at the speed it
     * lands at. It is no crit: a volley is many arrows.
     */
    public void rain(double mx, double my, double mz, double damage, double landingSpeed) {
        motionX = mx;
        motionY = my;
        motionZ = mz;
        float flat = (float) Math.sqrt(mx * mx + mz * mz);
        prevRotationYaw = rotationYaw = (float) (Math.atan2(mx, mz) * 180 / Math.PI);
        prevRotationPitch = rotationPitch = (float) (Math.atan2(my, flat) * 180 / Math.PI);
        setDamage(damage / Math.max(0.5, landingSpeed));
        setIsCritical(false);
        volley = true;
    }

    public boolean isVolley() {
        return volley;
    }

    /** A copy of this arrow flying on from x, y, z, as when it passes a friend by. */
    EntityTeamArrow carryOn(double x, double y, double z) {
        EntityTeamArrow arrow = new EntityTeamArrow(worldObj);
        arrow.teamId = teamId;
        arrow.shootingEntity = shootingEntity;
        arrow.setLocationAndAngles(x, y, z, rotationYaw, rotationPitch);
        arrow.yOffset = 0;
        arrow.motionX = motionX;
        arrow.motionY = motionY;
        arrow.motionZ = motionZ;
        arrow.setDamage(getDamage());
        arrow.setIsCritical(getIsCritical());
        arrow.setFlaming(isFlaming());
        arrow.volley = volley;
        return arrow;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        // An arrow rain's arrow that comes down on an enemy building does it some damage.
        if (volley && !landed && arrowShake > 0 && !worldObj.isRemote) {
            landed = true;
            ArrowRain.landed(this);
        }
        // Arrows that stuck or flew off are not worth keeping around.
        // A volley's arrows fly high and long before they come down.
        int life = volley ? 300 : 100;
        if (!worldObj.isRemote && (ticksExisted > life || arrowShake > 0 && ticksExisted > life - 60)) {
            setDead();
        }
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setString("Team", teamId);
        tag.setBoolean("Flaming", isFlaming());
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        teamId = tag.getString("Team");
        setFlaming(tag.getBoolean("Flaming"));
    }
}
