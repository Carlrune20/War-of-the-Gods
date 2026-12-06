package com.warofthegods.unit;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

import com.warofthegods.rts.EntityCommanderBody;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * What the players units follow are fighting: whom each player last hit, and who last hit them or their body, so the
 * units following them can join in. Hits by arrows count for whoever shot them.
 */
public final class LeaderFights {

    /** Ticks a hit stays fresh enough for followers to join the fight. */
    private static final int FRESH_TICKS = 100;

    /** By the UUID of the player or body: the last enemy in the fight and the world time of the hit. */
    private static final Map<UUID, Fight> fights = new HashMap<>();

    private static final class Fight {

        final EntityLivingBase enemy;
        final long time;

        Fight(EntityLivingBase enemy, long time) {
            this.enemy = enemy;
            this.time = time;
        }
    }

    /** Only hits that landed count, after anything else has had its say about them. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onHurt(LivingHurtEvent event) {
        EntityLivingBase victim = event.entityLiving;
        Entity attacker = event.source.getEntity();
        if (victim.worldObj.isRemote || event.ammount <= 0
            || !(attacker instanceof EntityLivingBase)
            || attacker == victim) {
            return;
        }
        long now = victim.worldObj.getTotalWorldTime();
        if (attacker instanceof EntityPlayer) {
            fights.put(attacker.getUniqueID(), new Fight(victim, now));
        }
        if (victim instanceof EntityPlayer || victim instanceof EntityCommanderBody) {
            fights.put(victim.getUniqueID(), new Fight((EntityLivingBase) attacker, now));
        }
    }

    /**
     * The enemy the leader, a player or a commander's body, hit or was hit by in the last few seconds, if it is still
     * alive; else null.
     */
    static EntityLivingBase enemyOf(Entity leader) {
        Fight fight = fights.get(leader.getUniqueID());
        if (fight == null) {
            return null;
        }
        if (leader.worldObj.getTotalWorldTime() - fight.time > FRESH_TICKS || !fight.enemy.isEntityAlive()
            || fight.enemy.worldObj != leader.worldObj) {
            fights.remove(leader.getUniqueID());
            return null;
        }
        return fight.enemy;
    }
}
