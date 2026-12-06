package com.warofthegods.building;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.event.entity.player.PlayerEvent;

import com.warofthegods.game.Building;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Team;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Players playing in person can hurt enemy buildings too: their arrows take a little off a building they stick in,
 * and picking at a building's blocks wears it down every second they keep at it, a pickaxe twice as fast as a sword.
 * The blocks themselves never break (see {@link Buildings#onBlockBreak}).
 */
public final class PlayerSiege {

    /** Damage a player's arrow does to an enemy building it sticks in, and a burning one. */
    static final int ARROW_DAMAGE = 5;

    static final int FIRE_ARROW_DAMAGE = 8;

    /** Damage a second of mining a building's block does, with a sword and with a pickaxe. */
    static final int SWORD_DAMAGE = 5;

    static final int PICKAXE_DAMAGE = 10;

    /** Ticks of mining for each lot of damage. */
    private static final int MINING_TICKS = 20;

    /** Ticks without mining after which the count starts again. */
    private static final int MINING_GAP = 5;

    /** Marks a player's arrow that already counted, in its entity data. */
    private static final String COUNTED = "wotgBuildingHit";

    /** For each player mining a building's block: {building id, ticks mined, world tick last mined}. */
    private final Map<UUID, long[]> mining = new HashMap<>();

    /**
     * Fires each tick a player mines a block, on the server too: mining an enemy building's block with a sword or a
     * pickaxe takes damage off it every second.
     */
    @SubscribeEvent
    public void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        EntityPlayer player = event.entityPlayer;
        if (player == null || player.worldObj.isRemote
            || !GameWorld.isGameWorld(player.worldObj)
            || player.capabilities.isCreativeMode) {
            return;
        }
        int damage = miningDamage(player.getCurrentEquippedItem());
        Game game = GameManager.getGame();
        if (damage == 0 || game == null) {
            return;
        }
        Building building = Buildings.get()
            .buildingWithBlock(game, event.x, event.y, event.z);
        if (building == null || !enemies(game, player, building)) {
            return;
        }
        float hardness = event.block.getBlockHardness(player.worldObj, event.x, event.y, event.z);
        if (Buildings.isFlimsy(hardness, event.block)) {
            return;
        }
        long now = player.worldObj.getTotalWorldTime();
        long[] state = mining.get(player.getUniqueID());
        if (state == null || state[0] != building.id || now - state[2] > MINING_GAP) {
            state = new long[] { building.id, 0, now };
            mining.put(player.getUniqueID(), state);
        }
        if (state[2] == now && state[1] > 0) {
            // Asked twice in one tick.
            return;
        }
        state[2] = now;
        if (++state[1] % MINING_TICKS == 0) {
            Buildings.get()
                .damage(building, damage, player.getCommandSenderName() + " hacked at it", player);
        }
    }

    /** Damage a second of mining a building's block does with what the player holds, or 0. */
    static int miningDamage(ItemStack held) {
        Item item = held == null ? null : held.getItem();
        if (item instanceof ItemPickaxe) {
            return PICKAXE_DAMAGE;
        }
        return item instanceof ItemSword ? SWORD_DAMAGE : 0;
    }

    /** Players' arrows that have just stuck in an enemy building take a little off it, once each. */
    @SubscribeEvent
    public void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.world.isRemote || !GameWorld.isGameWorld(event.world)) {
            return;
        }
        Game game = GameManager.getGame();
        if (game == null) {
            return;
        }
        for (Object object : event.world.loadedEntityList) {
            if (!(object instanceof EntityArrow)) {
                continue;
            }
            EntityArrow arrow = (EntityArrow) object;
            if (arrow.arrowShake <= 0 || !(arrow.shootingEntity instanceof EntityPlayer)) {
                continue;
            }
            NBTTagCompound data = arrow.getEntityData();
            if (data.getBoolean(COUNTED)) {
                continue;
            }
            data.setBoolean(COUNTED, true);
            EntityPlayer player = (EntityPlayer) arrow.shootingEntity;
            // Stuck in a wall it may sit just outside the footprint, so look a little on into the wall too.
            Building building = game.getBuildingAt(arrow.posX, arrow.posZ);
            if (building == null) {
                building = game.getBuildingAt(arrow.posX + arrow.motionX * 0.5, arrow.posZ + arrow.motionZ * 0.5);
            }
            if (building == null || !enemies(game, player, building)) {
                continue;
            }
            int damage = arrow.isBurning() ? FIRE_ARROW_DAMAGE : ARROW_DAMAGE;
            Buildings.get()
                .damage(building, damage, player.getCommandSenderName() + "'s arrow", player);
        }
    }

    private static boolean enemies(Game game, EntityPlayer player, Building building) {
        Team owner = game.getTeam(building.team);
        Team team = game.getTeamOf(player.getUniqueID());
        return owner != null && team != null && game.areEnemies(team, owner);
    }
}
