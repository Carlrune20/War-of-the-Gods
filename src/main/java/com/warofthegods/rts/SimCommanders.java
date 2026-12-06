package com.warofthegods.rts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Team;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * The commanders the server plays in simulated games, one a team at most (see {@link EntitySimCommander}). They are
 * kept here by team: one that died comes back at its town center after a while, and one whose chunk unloaded comes
 * back where it was. They belong to the running game, and go with it.
 */
public final class SimCommanders {

    /** Ticks a dead commander waits before coming back, as long as a player waits to respawn and walk back. */
    private static final int RESPAWN_TICKS = 600;

    private static final SimCommanders INSTANCE = new SimCommanders();

    private static final class Entry {

        final String name;
        EntitySimCommander body;
        EntitySimCommander.Mode mode = EntitySimCommander.Mode.FOLLOW;
        double goalX, goalZ;
        double lastX, lastY, lastZ;
        int respawnTicks = -1;

        Entry(String name) {
            this.name = name;
        }
    }

    private final Map<String, Entry> commanders = new LinkedHashMap<>();
    /** Ruin chests a commander has looted this game, by place, so none goes back for more. */
    private final java.util.Set<Long> looted = new java.util.HashSet<>();
    private int gameNumber = -1;

    public static SimCommanders get() {
        return INSTANCE;
    }

    /** The commanders on the field now. */
    public List<EntitySimCommander> all() {
        List<EntitySimCommander> bodies = new ArrayList<>();
        for (Entry entry : commanders.values()) {
            if (entry.body != null && entry.body.isEntityAlive()) {
                bodies.add(entry.body);
            }
        }
        return bodies;
    }

    /** Gives a team a commander, at its town center; false if it has no town center to stand at. */
    public boolean spawn(Team team, String name) {
        Entry entry = new Entry(name);
        Entry old = commanders.put(team.getId(), entry);
        if (old != null && old.body != null) {
            old.body.setDead();
        }
        return place(team, entry, null);
    }

    public boolean remove(Team team) {
        Entry entry = commanders.remove(team.getId());
        if (entry != null && entry.body != null) {
            entry.body.setDead();
        }
        return entry != null;
    }

    /** Orders a team's commander; false if it has none. */
    public boolean order(Team team, EntitySimCommander.Mode mode, double x, double z) {
        Entry entry = commanders.get(team.getId());
        if (entry == null) {
            return false;
        }
        entry.mode = mode;
        entry.goalX = x;
        entry.goalZ = z;
        if (entry.body != null) {
            entry.body.order(mode, x, z);
        }
        return true;
    }

    /** Where a team's commander is and what it is doing, for /rts commander. */
    public String describe(Team team) {
        Entry entry = commanders.get(team.getId());
        if (entry == null) {
            return null;
        }
        if (entry.body == null || !entry.body.isEntityAlive()) {
            return entry.name + ": down, back in " + Math.max(0, entry.respawnTicks / 20) + "s";
        }
        EntitySimCommander body = entry.body;
        return entry.name + " at "
            + MathHelper.floor_double(body.posX)
            + ","
            + MathHelper.floor_double(body.posY)
            + ","
            + MathHelper.floor_double(body.posZ)
            + ", health "
            + Math.round(body.getHealth())
            + "/"
            + Math.round(body.getMaxHealth())
            + ", "
            + entry.mode.name()
                .toLowerCase()
            + (entry.mode == EntitySimCommander.Mode.MOVE || entry.mode == EntitySimCommander.Mode.ATTACK
                ? " to " + (int) entry.goalX + "," + (int) entry.goalZ
                : "")
            + (body.getTarget() != null ? ", fighting" : "");
    }

    boolean looted(int x, int y, int z) {
        return looted.contains(chestKey(x, y, z));
    }

    void markLooted(int x, int y, int z) {
        looted.add(chestKey(x, y, z));
    }

    private static long chestKey(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    void died(EntitySimCommander body) {
        for (Map.Entry<String, Entry> entry : commanders.entrySet()) {
            if (entry.getValue().body == body) {
                entry.getValue().respawnTicks = RESPAWN_TICKS;
                entry.getValue().body = null;
                WarOfTheGods.LOG.info("Commander {} of {} has fallen", entry.getValue().name, entry.getKey());
            }
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || commanders.isEmpty()) {
            return;
        }
        Game game = GameManager.getGame();
        if (game == null || game.getNumber() != gameNumber && gameNumber >= 0) {
            for (Entry entry : commanders.values()) {
                if (entry.body != null) {
                    entry.body.setDead();
                }
            }
            commanders.clear();
            looted.clear();
            gameNumber = game == null ? -1 : game.getNumber();
            return;
        }
        gameNumber = game.getNumber();
        WorldServer world = GameWorld.getWorld();
        if (world == null) {
            return;
        }
        for (Map.Entry<String, Entry> pair : commanders.entrySet()) {
            Entry entry = pair.getValue();
            Team team = game.getTeam(pair.getKey());
            if (team == null || team.isDefeated()) {
                if (entry.body != null) {
                    entry.body.setDead();
                    entry.body = null;
                }
                continue;
            }
            EntitySimCommander body = entry.body;
            if (body != null && body.isEntityAlive() && world.getEntityByID(body.getEntityId()) == body) {
                entry.lastX = body.posX;
                entry.lastY = body.posY;
                entry.lastZ = body.posZ;
                continue;
            }
            if (body != null && !body.isDead) {
                // Its chunk unloaded: it comes back where it was, with all it had.
                entry.body = null;
                if (place(team, entry, new double[] { entry.lastX, entry.lastY, entry.lastZ })) {
                    entry.body.inherit(body);
                }
                continue;
            }
            if (entry.respawnTicks > 0) {
                entry.respawnTicks--;
            } else if (place(team, entry, null)) {
                entry.respawnTicks = -1;
            }
        }
    }

    /** Puts the commander on the field, at a spot or else beside its team's town center. */
    private boolean place(Team team, Entry entry, double[] spot) {
        WorldServer world = GameWorld.getWorld();
        Game game = GameManager.getGame();
        if (world == null || game == null) {
            return false;
        }
        if (spot == null) {
            Building hall = null;
            for (Building building : game.getBuildings()) {
                if (building.team.equals(team.getId()) && building.type == BuildingType.TOWN_HALL
                    && building.isComplete()) {
                    hall = building;
                    break;
                }
            }
            int[] base = team.getBase();
            double x = hall != null ? hall.minX + hall.sizeX + 2 : base != null ? base[0] : Double.NaN;
            double z = hall != null ? hall.minZ + hall.sizeZ / 2.0 : base != null ? base[1] : Double.NaN;
            if (Double.isNaN(x)) {
                return false;
            }
            int y = world.getHeightValue(MathHelper.floor_double(x), MathHelper.floor_double(z));
            spot = new double[] { x + 0.5, y, z + 0.5 };
        }
        if (!world.getChunkProvider()
            .chunkExists(MathHelper.floor_double(spot[0]) >> 4, MathHelper.floor_double(spot[2]) >> 4)) {
            world.theChunkProviderServer
                .loadChunk(MathHelper.floor_double(spot[0]) >> 4, MathHelper.floor_double(spot[2]) >> 4);
        }
        EntitySimCommander body = EntitySimCommander.simulated(world, team, entry.name);
        body.setLocationAndAngles(spot[0], spot[1], spot[2], 0, 0);
        body.order(entry.mode, entry.goalX, entry.goalZ);
        if (!world.spawnEntityInWorld(body)) {
            return false;
        }
        entry.body = body;
        entry.lastX = spot[0];
        entry.lastY = spot[1];
        entry.lastZ = spot[2];
        return true;
    }

    /** The middle of a team's fighting units near the commander, or null when it has none. */
    static double[] armyCenter(Game game, Team team, EntitySimCommander commander) {
        double x = 0, z = 0;
        int count = 0;
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.getKind()
                .fights()) {
                x += unit.posX;
                z += unit.posZ;
                count++;
            }
        }
        return count == 0 ? null : new double[] { x / count, z / count };
    }
}
