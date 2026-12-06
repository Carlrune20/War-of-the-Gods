package com.warofthegods.replay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.warofthegods.rts.RtsMessage;
import com.warofthegods.rts.RtsNetwork;
import com.warofthegods.rts.TerrainMessage;
import com.warofthegods.web.MapTiles;
import com.warofthegods.web.WebJson;
import com.warofthegods.web.WebRequest;

/**
 * The RTS view inside a replay: watchers press the RTS key in the replay world and get the same view as in a game, of
 * the replay as it plays, with the camera free to go anywhere. They see as one team saw, fog of war and all, or
 * everything with see-all on. Nothing can be ordered; it already happened.
 *
 * <p>
 * Each watcher in the view gets the game as the replay recorded it, the state as it is at the replay's time with its
 * entity ids changed to those of the stand-ins on the field, and the map's surface as it was then for the far terrain.
 */
final class ReplayRts {

    /** Blocks above the ground watchers hover in the view, as commanders do. */
    private static final int HOVER = 10;
    /** Server ticks between state messages while nothing changes, as when paused. */
    private static final int IDLE_STATE_TICKS = 20;
    /** Server ticks between sends of the map's surface, and bytes each watcher may be sent at a time. */
    private static final int TERRAIN_TICKS = 2;
    private static final int TERRAIN_BYTES = 48 * 1024;

    private static final class Watcher {

        /** The team whose eyes they see through, or null for everything. */
        String team;
        /** The chunk data each chunk of the far terrain was last sent as. */
        final Map<Long, byte[]> sent = new HashMap<>();
    }

    private final ReplayPlayer replay;
    private final String mapId;
    private final Map<UUID, Watcher> watchers = new HashMap<>();
    /** Every chunk of the map, by tile. */
    private final Map<Long, List<Long>> tiles = new HashMap<>();
    private int ticks;

    ReplayRts(ReplayPlayer replay, String name) {
        this.replay = replay;
        this.mapId = "replay:" + name;
        for (long chunk : replay.map()
            .chunkKeys()) {
            int chunkX = (int) (chunk >> 32);
            int chunkZ = (int) chunk;
            long tile = tileKey(
                Math.floorDiv(chunkX, MapTiles.CHUNKS_PER_TILE),
                Math.floorDiv(chunkZ, MapTiles.CHUNKS_PER_TILE));
            tiles.computeIfAbsent(tile, k -> new ArrayList<>())
                .add(chunk);
        }
    }

    boolean isIn(UUID player) {
        return watchers.containsKey(player);
    }

    boolean any() {
        return !watchers.isEmpty();
    }

    /** The team the player sees as, or null for everything. */
    String viewOf(UUID player) {
        Watcher watcher = watchers.get(player);
        return watcher == null ? null : watcher.team;
    }

    /** A message from the client of a watcher in the replay world. */
    void run(EntityPlayerMP player, WebRequest request) {
        switch (request.type) {
            case "rts.enter":
                enter(player, request);
                return;
            case "rts.leave":
                watchers.remove(player.getUniqueID());
                request.reply(WebJson.message("rts.left"));
                return;
            case "rts.look":
                if (isIn(player.getUniqueID()) && request.body.has("x") && request.body.has("z")) {
                    try {
                        hoverOver(
                            player,
                            request.body.get("x")
                                .getAsDouble(),
                            request.body.get("z")
                                .getAsDouble());
                    } catch (RuntimeException e) {
                        // Not numbers: nothing to look at.
                    }
                }
                return;
            default:
                request.replyError("This is a replay: what happened can't be changed");
        }
    }

    private void enter(EntityPlayerMP player, WebRequest request) {
        Watcher watcher = watchers.get(player.getUniqueID());
        if (watcher == null) {
            watcher = new Watcher();
            watcher.team = replay.defaultView();
            watchers.put(player.getUniqueID(), watcher);
        }
        // Whatever terrain the client holds, it is not the replay's as of now.
        watcher.sent.clear();
        JsonObject reply = WebJson.message("rts.entered");
        JsonObject me = new JsonObject();
        me.addProperty(
            "uuid",
            player.getUniqueID()
                .toString());
        me.addProperty("name", player.getCommandSenderName());
        reply.add("me", me);
        request.reply(reply);
        RtsNetwork.sendTo(player, replay.gameMessage());
        JsonObject state = replay.rtsState();
        if (state != null) {
            RtsNetwork.sendTo(player, new RtsMessage(forWatcher(state, player.getUniqueID(), watcher)));
        }
    }

    /** Takes the player out of the view, telling their client unless it is gone. */
    void leave(EntityPlayerMP player) {
        if (watchers.remove(player.getUniqueID()) != null && player.playerNetServerHandler != null) {
            RtsNetwork.sendTo(
                player,
                WebJson.message("rts.left")
                    .toString());
        }
    }

    void leaveAll() {
        for (UUID id : new ArrayList<>(watchers.keySet())) {
            EntityPlayerMP player = ReplayPlayer.player(id);
            if (player != null) {
                leave(player);
            }
        }
        watchers.clear();
    }

    /** Sees as the team, or everything if team is null, sending the state again at once. */
    void setView(EntityPlayerMP player, String team) {
        Watcher watcher = watchers.get(player.getUniqueID());
        if (watcher == null) {
            return;
        }
        watcher.team = team;
        JsonObject state = replay.rtsState();
        if (state != null) {
            RtsNetwork.sendTo(player, new RtsMessage(forWatcher(state, player.getUniqueID(), watcher)));
        }
    }

    /** Called every server tick with whether the replay's state changed. */
    void tick(boolean changed) {
        if (watchers.isEmpty()) {
            return;
        }
        ticks++;
        for (Iterator<UUID> it = watchers.keySet()
            .iterator(); it.hasNext();) {
            EntityPlayerMP player = ReplayPlayer.player(it.next());
            if (player == null || player.dimension != ReplayPlayer.dimensionId()) {
                it.remove();
            }
        }
        if (changed || ticks % IDLE_STATE_TICKS == 0) {
            JsonObject state = replay.rtsState();
            if (state != null) {
                for (Map.Entry<UUID, Watcher> entry : watchers.entrySet()) {
                    EntityPlayerMP player = ReplayPlayer.player(entry.getKey());
                    RtsNetwork.sendTo(player, new RtsMessage(forWatcher(state, entry.getKey(), entry.getValue())));
                }
            }
        }
        if (ticks % TERRAIN_TICKS == 0) {
            for (Map.Entry<UUID, Watcher> entry : watchers.entrySet()) {
                sendTerrain(ReplayPlayer.player(entry.getKey()), entry.getValue());
            }
        }
    }

    /**
     * The state as the watcher gets it: seeing everything, or as one team saw it, which they do by being one of its
     * members as far as their client knows.
     */
    private static String forWatcher(JsonObject state, UUID player, Watcher watcher) {
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : state.entrySet()) {
            out.add(entry.getKey(), entry.getValue());
        }
        out.addProperty("seeAll", watcher.team == null);
        JsonObject replayInfo = state.has("replay") ? copy(state.getAsJsonObject("replay")) : new JsonObject();
        replayInfo.addProperty("view", watcher.team == null ? "all" : watcher.team);
        out.add("replay", replayInfo);
        if (watcher.team != null && state.has("teams")) {
            JsonArray teams = new JsonArray();
            for (JsonElement element : state.getAsJsonArray("teams")) {
                JsonObject team = element.getAsJsonObject();
                if (watcher.team.equals(
                    team.has("id") ? team.get("id")
                        .getAsString() : "")) {
                    team = copy(team);
                    JsonArray members = new JsonArray();
                    if (team.has("members")) {
                        for (JsonElement member : team.getAsJsonArray("members")) {
                            members.add(member);
                        }
                    }
                    JsonObject me = new JsonObject();
                    me.addProperty("uuid", player.toString());
                    me.addProperty("name", "");
                    members.add(me);
                    team.add("members", members);
                }
                teams.add(team);
            }
            out.add("teams", teams);
        }
        return out.toString();
    }

    private static JsonObject copy(JsonObject json) {
        JsonObject copy = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            copy.add(entry.getKey(), entry.getValue());
        }
        return copy;
    }

    /** Moves the watcher over x, z, inside the map, high enough to clear the ground, so the land there loads. */
    private void hoverOver(EntityPlayerMP player, double x, double z) {
        int[] bounds = replay.map()
            .bounds();
        x = Math.max(bounds[0] + 0.5, Math.min(bounds[2] + 0.5, x));
        z = Math.max(bounds[1] + 0.5, Math.min(bounds[3] + 0.5, z));
        WorldServer world = player.getServerForPlayer();
        int top = world.getHeightValue(MathHelper.floor_double(x), MathHelper.floor_double(z));
        double y = Math.min(250, top + HOVER);
        double dx = x - player.posX;
        double dz = z - player.posZ;
        if (dx * dx + dz * dz < 4 && Math.abs(y - player.posY) < 3) {
            return;
        }
        player.playerNetServerHandler.setPlayerLocation(x, y, z, player.rotationYaw, player.rotationPitch);
        player.fallDistance = 0;
    }

    /** Sends the watcher the chunks of the map's surface they lack as of now, nearest tiles first. */
    private void sendTerrain(EntityPlayerMP player, Watcher watcher) {
        if (player == null) {
            return;
        }
        long now = replay.getTicks();
        ReplayMap map = replay.map();
        double px = player.posX / MapTiles.TILE_SIZE - 0.5;
        double pz = player.posZ / MapTiles.TILE_SIZE - 0.5;
        List<Long> order = new ArrayList<>(tiles.keySet());
        order.sort((a, b) -> Double.compare(distanceSq(a, px, pz), distanceSq(b, px, pz)));
        int budget = TERRAIN_BYTES;
        int count = MapTiles.CHUNKS_PER_TILE * MapTiles.CHUNKS_PER_TILE;
        int[] indexes = new int[count];
        byte[][] data = new byte[count][];
        for (long tile : order) {
            if (budget <= 0) {
                break;
            }
            int tileX = (int) (tile >> 32);
            int tileZ = (int) tile;
            int found = 0;
            for (long chunk : tiles.get(tile)) {
                int chunkX = (int) (chunk >> 32);
                int chunkZ = (int) chunk;
                byte[] then = map.dataAt(chunkX, chunkZ, now);
                if (then == null || watcher.sent.get(chunk) == then) {
                    continue;
                }
                watcher.sent.put(chunk, then);
                indexes[found] = (chunkX - tileX * MapTiles.CHUNKS_PER_TILE)
                    + (chunkZ - tileZ * MapTiles.CHUNKS_PER_TILE) * MapTiles.CHUNKS_PER_TILE;
                data[found] = then;
                found++;
            }
            if (found > 0) {
                TerrainMessage message = new TerrainMessage(mapId, tileX, tileZ, indexes, data, found);
                RtsNetwork.sendTerrain(player, message);
                budget -= message.size();
            }
        }
    }

    private static long tileKey(int tileX, int tileZ) {
        return ((long) tileX << 32) | (tileZ & 0xFFFFFFFFL);
    }

    private static double distanceSq(long tile, double x, double z) {
        double dx = (int) (tile >> 32) - x;
        double dz = (int) tile - z;
        return dx * dx + dz * dz;
    }
}
