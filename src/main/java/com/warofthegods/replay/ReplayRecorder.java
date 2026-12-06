package com.warofthegods.replay;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import java.util.zip.GZIPOutputStream;

import net.minecraft.block.Block;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.warofthegods.Config;
import com.warofthegods.Tags;
import com.warofthegods.WarOfTheGods;
import com.warofthegods.block.ModBlocks;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.web.MapTiles;
import com.warofthegods.web.WebMap;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Records every game to a replay file in the server's replays folder: the map, and the live state the web map and
 * the RTS view get (every team, unit, building, mob, tree and mine) twice a second, so the whole game can be watched
 * again afterwards, on the web map or in game, and summed up for balancing (see {@link ReplayStats}).
 *
 * <p>
 * A replay is a gzipped file of JSON lines (see {@link ReplayFile} for what each line holds). The map comes as the
 * chunks the web map draws, written as they are first drawn and again whenever buildings go up or come down. States
 * are written whole once a minute and as changes ({@link ReplayDelta}) in between, which keeps an hour of a big game
 * to some tens of megabytes. The file is flushed every few seconds, so a server that stops without warning leaves a
 * replay that plays up to then.
 */
public final class ReplayRecorder {

    /** Ticks between whole states, which the player can start playing from when skipping about. */
    static final int KEY_TICKS = 1200;
    /** Ticks between looking for changed chunks of the map. */
    private static final int CHUNK_TICKS = 100;
    /** Ticks between flushing the file, so a crash loses little. */
    private static final int FLUSH_TICKS = 200;
    /** Ticks it records on once the game is over, so the end can be seen. */
    private static final int AFTER_TICKS = 200;

    private static ReplayRecorder instance;

    private Recording recording;

    public ReplayRecorder() {
        instance = this;
    }

    public static ReplayRecorder get() {
        return instance;
    }

    /** Whether a game is being recorded, so the web map should keep drawing the map even with nobody watching. */
    public static boolean isRecording() {
        return instance != null && instance.recording != null;
    }

    /** The file being written, or null. */
    public File currentFile() {
        return recording == null ? null : recording.file;
    }

    /** One replay being written. */
    private static final class Recording {

        final File file;
        final Writer out;
        final int gameNumber;
        final ReplayStats stats = new ReplayStats();
        final Map<Long, int[]> sentChunks = new HashMap<>();
        MapTiles tiles;
        JsonObject last;
        long ticks;
        long overTicks = -1;

        Recording(File file, Writer out, int gameNumber) {
            this.file = file;
            this.out = out;
            this.gameNumber = gameNumber;
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        long start = Perf.start();
        try {
            tick();
        } catch (IOException | RuntimeException e) {
            WarOfTheGods.LOG.warn("Replay recording failed and has stopped", e);
            abandon();
        }
        Perf.end(Perf.Section.REPLAY, start);
    }

    private void tick() throws IOException {
        Game game = GameManager.getGame();
        WorldServer world = game == null ? null : DimensionManager.getWorld(GameWorld.dimensionId());
        if (recording != null
            && (game == null || game.getNumber() != recording.gameNumber || !Config.replayRecording)) {
            finish();
        }
        if (recording == null) {
            if (!Config.replayRecording || game == null || world == null || game.isOver()) {
                return;
            }
            start(game);
        }
        if (world == null) {
            return;
        }
        Recording rec = recording;
        if (rec.ticks % CHUNK_TICKS == 0) {
            writeChunks(rec);
        }
        if (rec.ticks % Config.replayStateTicks == 0) {
            JsonObject state = WebMap.stateMessage(game, world);
            state.remove("type");
            rec.stats.add(state);
            JsonObject line = new JsonObject();
            line.addProperty("at", rec.ticks);
            if (rec.last == null || rec.ticks % KEY_TICKS == 0) {
                line.addProperty("t", "key");
                line.add("state", state);
                write(rec, line);
            } else {
                JsonObject delta = ReplayDelta.diff(rec.last, state);
                if (!ReplayDelta.isEmpty(delta)) {
                    line.addProperty("t", "delta");
                    line.add("d", delta);
                    write(rec, line);
                }
            }
            rec.last = state;
        }
        if (rec.ticks % FLUSH_TICKS == 0) {
            rec.out.flush();
        }
        rec.ticks++;
        if (game.isOver() && rec.overTicks < 0) {
            rec.overTicks = rec.ticks;
        }
        if (rec.overTicks >= 0 && rec.ticks - rec.overTicks >= AFTER_TICKS) {
            writeChunks(rec);
            finish();
        }
    }

    private void start(Game game) throws IOException {
        File folder = folder();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("Could not make the replays folder " + folder);
        }
        SimpleDateFormat stamp = new SimpleDateFormat("yyyyMMdd-HHmmss");
        String name = "game-" + game.getNumber() + "-" + stamp.format(new Date()) + ReplayFile.EXTENSION;
        File file = new File(folder, name);
        Writer out = new BufferedWriter(
            new OutputStreamWriter(
                new GZIPOutputStream(new FileOutputStream(file), 1 << 16, true),
                StandardCharsets.UTF_8),
            1 << 16);
        recording = new Recording(file, out, game.getNumber());
        JsonObject header = header(game);
        recording.stats.setCosts(header.getAsJsonObject("costs"));
        write(recording, header);
        recording.out.flush();
        WarOfTheGods.LOG.info("Recording game #{} to replay {}", game.getNumber(), name);
        prune(folder);
    }

    /** The first line: what the replay is of, with everything the viewer needs to draw it. */
    private static JsonObject header(Game game) {
        JsonObject header = new JsonObject();
        header.addProperty("t", "header");
        header.addProperty("format", ReplayFile.FORMAT);
        header.addProperty("mod", Tags.VERSION);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        header.addProperty("created", iso.format(new Date()));
        header.addProperty("number", game.getNumber());
        header.addProperty("map", game.getMap().id);
        header.addProperty("seed", game.getSeed());
        header.addProperty("size", game.getSize());
        header.addProperty("stateTicks", Config.replayStateTicks);
        header.addProperty("keyTicks", KEY_TICKS);
        JsonArray teams = new JsonArray();
        for (Team team : game.getTeams()) {
            JsonObject json = new JsonObject();
            json.addProperty("id", team.getId());
            json.addProperty("name", team.getName());
            json.addProperty("faction", team.getFaction().id);
            json.addProperty("ai", team.isAi() ? team.getAiMode() : "");
            teams.add(json);
        }
        header.add("teams", teams);
        JsonObject gameJson = WebMap.gameMessage(game)
            .getAsJsonObject("game");
        header.add("game", gameJson);
        // Block ids differ from one server to another for blocks of mods; the names say which is which.
        JsonObject blocks = new JsonObject();
        for (Object object : Block.blockRegistry) {
            Block block = (Block) object;
            String blockName = Block.blockRegistry.getNameForObject(block);
            if (blockName != null) {
                blocks.addProperty(String.valueOf(ModBlocks.storedId(block)), blockName);
            }
        }
        header.add("blocks", blocks);
        header.add("costs", costs());
        return header;
    }

    /** What each unit and building cost as the game was played, for what the summary says teams put into them. */
    private static JsonObject costs() {
        JsonObject costs = new JsonObject();
        JsonObject units = new JsonObject();
        for (UnitKind kind : UnitKind.values()) {
            units.add(kind.id, costJson(kind.cost()));
        }
        costs.add("units", units);
        JsonObject buildings = new JsonObject();
        for (BuildingType type : BuildingType.values()) {
            buildings.add(type.id, costJson(type.cost()));
        }
        costs.add("buildings", buildings);
        return costs;
    }

    private static JsonObject costJson(Map<Resource, Long> cost) {
        JsonObject json = new JsonObject();
        for (Map.Entry<Resource, Long> entry : cost.entrySet()) {
            json.addProperty(entry.getKey().id, entry.getValue());
        }
        return json;
    }

    /** Writes the chunks of the map that changed since they were last written. */
    private static void writeChunks(Recording rec) throws IOException {
        MapTiles tiles = WebMap.mapTiles();
        if (tiles == null || tiles.getGameNumber() != rec.gameNumber) {
            return;
        }
        if (tiles != rec.tiles) {
            // The map was drawn again from the start, as after a restart: every chunk goes out again.
            rec.tiles = tiles;
            rec.sentChunks.clear();
        }
        int perTile = MapTiles.CHUNKS_PER_TILE * MapTiles.CHUNKS_PER_TILE;
        int[] indexes = new int[perTile];
        byte[][] data = new byte[perTile][];
        Base64.Encoder base64 = Base64.getEncoder();
        for (Long key : tiles.versionsByKey()
            .keySet()) {
            int[] sent = rec.sentChunks.computeIfAbsent(key, k -> new int[perTile]);
            int count = tiles.newerChunks(key, sent, indexes, data);
            if (count == 0) {
                continue;
            }
            JsonObject line = new JsonObject();
            line.addProperty("t", "chunks");
            line.addProperty("at", rec.ticks);
            line.addProperty("tx", MapTiles.tileX(key));
            line.addProperty("tz", MapTiles.tileZ(key));
            JsonArray chunks = new JsonArray();
            for (int i = 0; i < count; i++) {
                JsonArray chunk = new JsonArray();
                chunk.add(new JsonPrimitive(indexes[i]));
                chunk.add(new JsonPrimitive(base64.encodeToString(data[i])));
                chunks.add(chunk);
            }
            line.add("c", chunks);
            write(rec, line);
        }
    }

    private static void write(Recording rec, JsonObject line) throws IOException {
        rec.out.write(line.toString());
        rec.out.write('\n');
    }

    /** Ends the replay with the game's summary, and writes the summary beside it. */
    public void finish() {
        Recording rec = recording;
        recording = null;
        if (rec == null) {
            return;
        }
        JsonObject summary = rec.stats.toJson();
        try {
            JsonObject end = new JsonObject();
            end.addProperty("t", "end");
            end.addProperty("at", rec.ticks);
            end.add("summary", summary);
            write(rec, end);
            rec.out.close();
            ReplayFile.writeSummary(rec.file, summary);
            WarOfTheGods.LOG.info(
                "Replay {} saved: {} of game #{}",
                rec.file.getName(),
                ReplayStats.clock(rec.ticks / 20),
                rec.gameNumber);
        } catch (IOException e) {
            WarOfTheGods.LOG.warn("Could not finish replay {}", rec.file, e);
        }
    }

    private void abandon() {
        Recording rec = recording;
        recording = null;
        if (rec != null) {
            try {
                rec.out.close();
            } catch (IOException e) {
                // Already failing; what was flushed still plays.
            }
        }
    }

    /**
     * The folder replays are kept in: replays in the game's own folder, the server's folder on a dedicated server and
     * the client's game folder (beside saves) in singleplayer, never in a world, so they outlive the game's world.
     */
    public static File folder() {
        File folder = new File(Config.replayFolder);
        if (!folder.isAbsolute()) {
            MinecraftServer server = MinecraftServer.getServer();
            folder = server != null ? server.getFile(Config.replayFolder) : folder.getAbsoluteFile();
        }
        return folder;
    }

    /** Deletes the oldest replays beyond the number kept. */
    private static void prune(File folder) {
        if (Config.replayKeep <= 0) {
            return;
        }
        java.util.List<File> replays = ReplayFile.list(folder);
        for (int i = Config.replayKeep; i < replays.size(); i++) {
            File old = replays.get(i);
            if (old.delete()) {
                File summary = ReplayFile.summaryFile(old);
                if (summary.exists()) {
                    summary.delete();
                }
                WarOfTheGods.LOG.info("Deleted old replay {}", old.getName());
            }
        }
    }
}
