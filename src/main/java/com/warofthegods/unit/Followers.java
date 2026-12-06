package com.warofthegods.unit;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Team;
import com.warofthegods.rts.RtsNetwork;
import com.warofthegods.web.WebJson;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Tells each player on the game map which units follow them and how many of each kind, for the icons in the corner
 * of their screen; only when that changed, and once a second at most.
 */
public final class Followers {

    private static final int TICKS = 20;

    /** What each player was last told, by UUID. */
    private final Map<UUID, String> told = new HashMap<>();
    private int ticks;

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % TICKS != 0) {
            return;
        }
        Game game = GameManager.getGame();
        WorldServer world = GameWorld.getWorld();
        if (game == null || world == null) {
            told.clear();
            return;
        }
        // Kind ids in a steady order, so the same followers make the same message.
        Map<UUID, Map<String, Integer>> counts = new HashMap<>();
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            UUID player = unit.getFollowedPlayer();
            if (player != null) {
                counts.computeIfAbsent(player, id -> new TreeMap<>())
                    .merge(unit.getKind().id, 1, Integer::sum);
            }
        }
        Map<UUID, String> now = new HashMap<>();
        for (Object entity : world.playerEntities) {
            if (!(entity instanceof EntityPlayerMP)) {
                continue;
            }
            EntityPlayerMP player = (EntityPlayerMP) entity;
            UUID id = player.getUniqueID();
            Team team = game.getTeamOf(id);
            JsonObject message = WebJson.message("followers");
            message.addProperty("faction", team == null ? "saradomin" : team.getFaction().id);
            JsonArray units = new JsonArray();
            for (Map.Entry<String, Integer> entry : counts.getOrDefault(id, new TreeMap<>())
                .entrySet()) {
                JsonObject kind = new JsonObject();
                kind.addProperty("kind", entry.getKey());
                kind.addProperty("count", entry.getValue());
                units.add(kind);
            }
            message.add("units", units);
            String json = message.toString();
            now.put(id, json);
            if (!json.equals(told.get(id))) {
                RtsNetwork.sendTo(player, json);
            }
        }
        told.clear();
        told.putAll(now);
    }
}
