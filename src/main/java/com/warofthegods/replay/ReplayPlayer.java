package com.warofthegods.replay;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.S3BPacketScoreboardObjective;
import net.minecraft.network.play.server.S3CPacketUpdateScore;
import net.minecraft.network.play.server.S3DPacketDisplayScoreboard;
import net.minecraft.scoreboard.IScoreObjectiveCriteria;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import org.apache.commons.io.FileUtils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.warofthegods.Config;
import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Faction;
import com.warofthegods.game.GameMap;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.rts.Commanders;
import com.warofthegods.rts.EntitySimCommander;
import com.warofthegods.unit.ArrowArc;
import com.warofthegods.unit.EntityReplayUnit;
import com.warofthegods.unit.Prayer;
import com.warofthegods.web.WebRequest;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Plays a replay in game. The replay's map is rebuilt as a world of its own, in the replay dimension, block for block
 * as the web map drew it, and changes as the game's did while buildings went up and came down. Every unit is there as
 * it was, moving, fighting and dying as it did. Players watch flying over it, with the time, speed and each team's
 * units and resources at the side of the screen and a row of buttons in chat to pause, skip and change speed.
 *
 * <p>
 * One replay plays at a time; others can join it with /rts replay watch. Each player goes back to where they were
 * when they stop watching, even after logging out in the replay world.
 */
public final class ReplayPlayer {

    private static final String RETURN_KEY = "warofthegods.replayReturn";
    private static final double[] SPEEDS = { 0.25, 0.5, 1, 2, 4, 8, 16 };
    /** Seconds the buttons in chat skip back and forward. */
    private static final int SKIP_SECONDS = 30;
    /** Blocks within which a unit striking at its target is close enough to swing at it. */
    private static final double REACH = 4;
    /** Replay ticks between the arrows an archer is shown loosing. */
    private static final int ARROW_TICKS = 30;

    private static ReplayPlayer current;
    /** A replay read on another thread, waiting for the server thread to start it. */
    private static final AtomicReference<Loaded> loaded = new AtomicReference<>();

    private static final class Loaded {

        final ReplayFile replay;
        final ReplayMap map;
        final UUID player;
        final String error;

        Loaded(ReplayFile replay, ReplayMap map, UUID player, String error) {
            this.replay = replay;
            this.map = map;
            this.player = player;
            this.error = error;
        }
    }

    private final ReplayFile replay;
    private final ReplayMap map;
    private final String name;
    private final boolean wilderness;
    private final long length;
    private final int stateTicks;
    /** Indexes into the replay's lines of its whole states, which skipping starts from. */
    private final List<Integer> keys = new ArrayList<>();
    private final List<int[]> bases;
    private final Set<UUID> viewers = new HashSet<>();
    private final Map<String, EntityReplayUnit> puppets = new HashMap<>();
    /** Commanders, players' and simulated alike, by their uuid. */
    private final Map<String, EntitySimCommander> commanders = new HashMap<>();
    /** When each archer was last shown loosing an arrow, in replay ticks. */
    private final Map<Integer, Long> lastShots = new HashMap<>();
    /** Arrow rain arrows each archer was last seen to have loosed, and where its arrow rain comes down. */
    private final Map<Integer, Integer> rainShots = new HashMap<>();
    private final Map<Integer, double[]> rainTargets = new HashMap<>();
    /** The recorded gear each commander was last dressed in, so it is dressed again only when it changes. */
    private final Map<String, JsonArray> gearShown = new HashMap<>();
    private final Map<String, Team> teams = new LinkedHashMap<>();
    private final Map<String, String> teamUpgrades = new HashMap<>();
    /** The chunk data each loaded chunk of the world was last given. */
    private final Map<Long, byte[]> applied = new HashMap<>();
    private final Scoreboard sidebarBoard = new Scoreboard();
    private ScoreObjective sidebar;
    private final Set<String> sidebarLines = new HashSet<>();
    /** Watchers whose client has the sidebar. */
    private final Set<UUID> sidebarShown = new HashSet<>();

    /**
     * Whether it plays with nobody watching, as when started from the server console: the land round the first base
     * is kept loaded, so its units play out, and it plays until stopped. For checking replays play.
     */
    private boolean headless;
    private WorldServer world;
    private double ticks;
    private double speed = 1;
    private boolean paused;
    private boolean ended;
    private int nextLine;
    private JsonObject state;
    private int clock;
    /** Watchers in the RTS view, and the state as they get it, made again only after the state changed. */
    private final ReplayRts rts;
    private JsonObject rtsState;
    private boolean stateDirty = true;

    private ReplayPlayer(ReplayFile replay, ReplayMap map) {
        this.replay = replay;
        this.map = map;
        this.name = ReplayFile.baseName(replay.file);
        this.wilderness = GameMap.FORINTHRY.id.equals(
            replay.header.has("map") ? replay.header.get("map")
                .getAsString() : "");
        this.length = replay.length();
        this.stateTicks = replay.header.has("stateTicks") ? replay.header.get("stateTicks")
            .getAsInt() : 10;
        for (int i = 0; i < replay.lines.size(); i++) {
            if ("key".equals(replay.lines.get(i).type)) {
                keys.add(i);
            }
        }
        bases = findBases();
        rts = new ReplayRts(this, name);
    }

    /** The replay playing, or null. */
    public static ReplayPlayer get() {
        return current;
    }

    public static int dimensionId() {
        return Config.replayDimensionId;
    }

    /** Registers the replay dimension, as the game dimension is registered. */
    public static void register() {
        int id = dimensionId();
        if (!DimensionManager.registerProviderType(id, WorldProviderReplay.class, true)) {
            throw new IllegalStateException(
                "War of the Gods: dimension provider id " + id + " is taken, change replayDimensionId in the config");
        }
        if (DimensionManager.isDimensionRegistered(id)) {
            throw new IllegalStateException(
                "War of the Gods: dimension " + id + " is taken, change replayDimensionId in the config");
        }
        DimensionManager.registerDimension(id, id);
    }

    /**
     * Reads a replay on another thread, as a long one takes a while, then starts playing it for the player on the
     * server thread.
     */
    public static void load(File file, EntityPlayerMP player) {
        UUID id = player == null ? null : player.getUniqueID();
        Thread thread = new Thread(() -> {
            try {
                ReplayFile replay = ReplayFile.read(file);
                ReplayMap map = new ReplayMap(replay.header);
                for (ReplayFile.Line line : replay.lines) {
                    if ("chunks".equals(line.type)) {
                        map.add(line.json());
                    }
                }
                loaded.set(new Loaded(replay, map, id, null));
            } catch (IOException | RuntimeException e) {
                WarOfTheGods.LOG.warn("Could not read replay {}", file, e);
                loaded.set(new Loaded(null, null, id, e.getMessage()));
            }
        }, "War of the Gods replay loader");
        thread.setDaemon(true);
        thread.start();
    }

    ReplayMap map() {
        return map;
    }

    /** Where watchers start, as x, z: the first team's base, else the middle of the map. */
    int[] focus() {
        return bases.isEmpty() ? map.center() : bases.get(0);
    }

    /** The teams' bases, as x, z, from the first whole state that has them; bases are chosen as the game starts. */
    private List<int[]> findBases() {
        List<int[]> found = new ArrayList<>();
        for (int index : keys) {
            JsonObject keyState = replay.lines.get(index)
                .json()
                .getAsJsonObject("state");
            for (JsonElement element : array(keyState, "teams")) {
                JsonObject team = element.getAsJsonObject();
                if (team.has("base")) {
                    JsonObject base = team.getAsJsonObject("base");
                    found.add(
                        new int[] { MathHelper.floor_double(number(base, "x")),
                            MathHelper.floor_double(number(base, "z")) });
                }
            }
            if (!found.isEmpty()) {
                break;
            }
        }
        return found;
    }

    boolean isWilderness() {
        return wilderness;
    }

    public long getTicks() {
        return (long) ticks;
    }

    public boolean isViewer(ICommandSender sender) {
        return sender instanceof EntityPlayerMP && viewers.contains(((EntityPlayerMP) sender).getUniqueID());
    }

    public int viewerCount() {
        return viewers.size();
    }

    // ------------------------------------------------------------------ the RTS view

    /** Whether the player watches the replay from its world, where the RTS view shows it rather than the game. */
    public boolean isWatching(EntityPlayerMP player) {
        return viewers.contains(player.getUniqueID()) && player.dimension == dimensionId();
    }

    /** A message from the RTS view of a player watching. */
    public void runRts(EntityPlayerMP player, WebRequest request) {
        rts.run(player, request);
    }

    /** The game message of the recorded game, for the RTS view. */
    String gameMessage() {
        JsonObject message = new JsonObject();
        message.addProperty("type", "game");
        message.add("game", replay.header.has("game") ? replay.header.get("game") : new JsonObject());
        return message.toString();
    }

    /** The team watchers see as when they enter the RTS view: the first. */
    String defaultView() {
        JsonArray list = array(replay.header, "teams");
        return list.size() == 0 ? null
            : string(
                list.get(0)
                    .getAsJsonObject(),
                "id");
    }

    /** The ids of the recorded teams. */
    public List<String> teamIds() {
        List<String> ids = new ArrayList<>();
        for (JsonElement team : array(replay.header, "teams")) {
            ids.add(string(team.getAsJsonObject(), "id"));
        }
        return ids;
    }

    /** Whether the player is in the RTS view of the replay. */
    public boolean isInRtsView(EntityPlayerMP player) {
        return rts.isIn(player.getUniqueID());
    }

    /** The team the player sees the replay as in the RTS view, or null for everything. */
    public String viewOf(EntityPlayerMP player) {
        return rts.viewOf(player.getUniqueID());
    }

    /** Sees the replay as the team in the RTS view, or everything for null. */
    public void setView(EntityPlayerMP player, String team) {
        rts.setView(player, team);
    }

    /**
     * The state as of now for the RTS view: as recorded, with the entity ids those of the stand-ins on the field, so
     * the
     * view finds them, and the replay's time and speed.
     */
    JsonObject rtsState() {
        if (state == null) {
            return null;
        }
        if (rtsState == null) {
            JsonObject out = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : state.entrySet()) {
                JsonElement value = entry.getValue();
                if (value.isJsonArray()) {
                    value = withEntityIds(entry.getKey(), value.getAsJsonArray());
                }
                out.add(entry.getKey(), value);
            }
            out.addProperty("type", "state");
            JsonObject info = new JsonObject();
            info.addProperty("name", name);
            info.addProperty("at", getTicks());
            info.addProperty("length", length);
            info.addProperty("speed", speed);
            info.addProperty("paused", paused || ended);
            out.add("replay", info);
            rtsState = out;
        }
        return rtsState;
    }

    /** The list with each thing's entity id that of its stand-in, or none where there is none. */
    private JsonArray withEntityIds(String list, JsonArray things) {
        JsonArray out = new JsonArray();
        for (JsonElement element : things) {
            if (!element.isJsonObject() || !element.getAsJsonObject()
                .has("eid")) {
                out.add(element);
                continue;
            }
            JsonObject thing = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject()
                .entrySet()) {
                if (!"eid".equals(entry.getKey())) {
                    thing.add(entry.getKey(), entry.getValue());
                }
            }
            net.minecraft.entity.Entity standIn = null;
            if ("units".equals(list)) {
                standIn = puppets.get(string(thing, "id"));
            } else if ("players".equals(list)) {
                standIn = commanders.get(string(thing, "uuid"));
            }
            if (standIn != null && !standIn.isDead) {
                thing.addProperty("eid", standIn.getEntityId());
            }
            out.add(thing);
        }
        return out;
    }

    // ------------------------------------------------------------------ starting and stopping

    private static void start(Loaded load) {
        EntityPlayerMP player = load.player == null ? null : player(load.player);
        if (load.error != null || load.replay == null) {
            WarOfTheGods.LOG.info("Could not read the replay: {}", load.error);
            if (player != null) {
                player.addChatMessage(text(EnumChatFormatting.RED + "Could not read the replay: " + load.error));
            }
            return;
        }
        if (player == null && load.player != null) {
            return;
        }
        if (current != null) {
            current.stop();
        }
        if (load.map.isEmpty()) {
            WarOfTheGods.LOG.info("Replay {} holds no map to play on", load.replay.file.getName());
            if (player != null) {
                player.addChatMessage(text(EnumChatFormatting.RED + "That replay holds no map to play on"));
            }
            return;
        }
        ReplayPlayer session = new ReplayPlayer(load.replay, load.map);
        current = session;
        session.world = session.rebuildWorld();
        session.seek(0);
        if (player == null) {
            session.headless = true;
            double[] spot = session.startSpot();
            List<int[]> around = session.bases.isEmpty() ? java.util.Collections.singletonList(session.focus())
                : session.bases;
            for (int[] base : around) {
                for (int dx = -4; dx <= 4; dx++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        session.world.theChunkProviderServer.loadChunk((base[0] >> 4) + dx, (base[1] >> 4) + dz);
                    }
                }
            }
            session.syncUnits(0);
            WarOfTheGods.LOG.info(
                "Playing replay {} with nobody watching, {} long, round {},{}",
                session.name,
                ReplayStats.clock(session.length / 20),
                (int) spot[0],
                (int) spot[2]);
            return;
        }
        session.addViewer(player);
        WarOfTheGods.LOG.info("Playing replay {} for {}", session.name, player.getCommandSenderName());
    }

    /** Units on show right now, for checking replays play. */
    public int puppetCount() {
        int count = 0;
        for (EntityReplayUnit puppet : puppets.values()) {
            count += puppet.isDead || puppet.isDying() ? 0 : 1;
        }
        return count;
    }

    /** Where it is, how fast it plays and how many units are on show. */
    public String status() {
        return name + " at "
            + ReplayStats.clock(getTicks() / 20)
            + " of "
            + ReplayStats.clock(length / 20)
            + ", "
            + (paused ? "paused" : ended ? "over" : speedText())
            + ", "
            + puppetCount()
            + " units on show";
    }

    /** Throws away the replay world of the last replay and loads a fresh one, built from this replay's map. */
    private WorldServer rebuildWorld() {
        int id = dimensionId();
        WorldServer old = DimensionManager.getWorld(id);
        if (old != null) {
            for (Object player : new ArrayList<Object>(old.playerEntities)) {
                sendBack((EntityPlayerMP) player);
            }
            MinecraftForge.EVENT_BUS.post(new WorldEvent.Unload(old));
            old.flush();
            DimensionManager.setWorld(id, null);
        }
        // Its own folder, and the one older versions kept it in under another name.
        for (String name : new String[] { WorldProviderReplay.SAVE_FOLDER, WorldProviderReplay.OLD_SAVE_FOLDER }) {
            File folder = new File(DimensionManager.getCurrentSaveRootDirectory(), name);
            try {
                FileUtils.deleteDirectory(folder);
            } catch (IOException e) {
                WarOfTheGods.LOG.warn("Could not delete the old replay world {}", folder, e);
            }
        }
        DimensionManager.initDimension(id);
        return DimensionManager.getWorld(id);
    }

    /** Stops the replay and sends everyone watching back. */
    public void stop() {
        rts.leaveAll();
        for (UUID id : new ArrayList<>(viewers)) {
            EntityPlayerMP player = player(id);
            if (player != null) {
                hideSidebar(player);
                sendBack(player);
                player.addChatMessage(text(EnumChatFormatting.GOLD + "The replay has stopped."));
            }
        }
        viewers.clear();
        for (EntityReplayUnit puppet : puppets.values()) {
            puppet.setDead();
        }
        puppets.clear();
        for (EntitySimCommander commander : commanders.values()) {
            commander.setDead();
        }
        commanders.clear();
        if (current == this) {
            current = null;
        }
        WarOfTheGods.LOG.info("Stopped replay {}", name);
    }

    public void addViewer(EntityPlayerMP player) {
        if (viewers.contains(player.getUniqueID())) {
            controls(player);
            return;
        }
        Commanders.get()
            .leave(player);
        NBTTagCompound data = player.getEntityData();
        if (!data.hasKey(RETURN_KEY) || player.dimension != dimensionId()) {
            NBTTagCompound back = new NBTTagCompound();
            back.setInteger("dim", player.dimension);
            back.setDouble("x", player.posX);
            back.setDouble("y", player.posY);
            back.setDouble("z", player.posZ);
            back.setFloat("yaw", player.rotationYaw);
            back.setFloat("pitch", player.rotationPitch);
            back.setBoolean("allowFlying", player.capabilities.allowFlying);
            back.setBoolean("flying", player.capabilities.isFlying);
            back.setBoolean("noDamage", player.capabilities.disableDamage);
            data.setTag(RETURN_KEY, back);
        }
        viewers.add(player.getUniqueID());
        sidebarShown.remove(player.getUniqueID());
        double[] spot = startSpot();
        GameWorld.teleport(player, world, spot[0], spot[1], spot[2]);
        player.rotationPitch = 50;
        player.capabilities.allowFlying = true;
        player.capabilities.isFlying = true;
        player.capabilities.disableDamage = true;
        player.sendPlayerAbilities();
        player.addChatMessage(
            text(
                EnumChatFormatting.GOLD + "Watching "
                    + name
                    + ": "
                    + ReplayStats.clock(length / 20)
                    + " long. Fly about to watch; nothing here can hurt you."));
        controls(player);
    }

    public void removeViewer(EntityPlayerMP player) {
        if (viewers.remove(player.getUniqueID())) {
            rts.leave(player);
            hideSidebar(player);
            sendBack(player);
        }
        if (viewers.isEmpty() && !headless) {
            stop();
        }
    }

    /** Where watchers start: above {@link #focus}. */
    private double[] startSpot() {
        int[] focus = focus();
        int top = world.getTopSolidOrLiquidBlock(focus[0], focus[1]);
        return new double[] { focus[0] + 0.5, Math.max(top, 64) + 24, focus[1] + 0.5 };
    }

    /** Sends a player back to where they were before watching, as stored on them, or to the overworld's spawn. */
    private static void sendBack(EntityPlayerMP player) {
        NBTTagCompound data = player.getEntityData();
        MinecraftServer server = MinecraftServer.getServer();
        if (data.hasKey(RETURN_KEY)) {
            NBTTagCompound back = data.getCompoundTag(RETURN_KEY);
            data.removeTag(RETURN_KEY);
            WorldServer target = server.worldServerForDimension(back.getInteger("dim"));
            if (target == null || back.getInteger("dim") == dimensionId()) {
                target = server.worldServerForDimension(0);
            }
            GameWorld.teleport(player, target, back.getDouble("x"), back.getDouble("y"), back.getDouble("z"));
            player.rotationYaw = back.getFloat("yaw");
            player.rotationPitch = back.getFloat("pitch");
            player.capabilities.allowFlying = back.getBoolean("allowFlying") || player.capabilities.isCreativeMode;
            player.capabilities.isFlying = back.getBoolean("flying") && player.capabilities.allowFlying;
            player.capabilities.disableDamage = back.getBoolean("noDamage") || player.capabilities.isCreativeMode;
        } else {
            WorldServer overworld = server.worldServerForDimension(0);
            ChunkCoordinates spawn = overworld.getSpawnPoint();
            GameWorld.teleport(
                player,
                overworld,
                spawn.posX + 0.5,
                overworld.getTopSolidOrLiquidBlock(spawn.posX, spawn.posZ),
                spawn.posZ + 0.5);
            player.capabilities.allowFlying = player.capabilities.isCreativeMode;
            player.capabilities.isFlying = false;
            player.capabilities.disableDamage = player.capabilities.isCreativeMode;
        }
        player.sendPlayerAbilities();
    }

    // ------------------------------------------------------------------ controls

    public void pause() {
        paused = true;
        stateDirty = true;
        tell(EnumChatFormatting.GOLD + "Paused at " + ReplayStats.clock(getTicks() / 20));
    }

    public void resume() {
        if (ended) {
            seek(0);
        }
        paused = false;
        stateDirty = true;
        tell(EnumChatFormatting.GOLD + "Playing at " + speedText());
    }

    public void setSpeed(double speed) {
        this.speed = Math.max(0.25, Math.min(16, speed));
        stateDirty = true;
        tell(EnumChatFormatting.GOLD + "Speed " + speedText());
    }

    private String speedText() {
        return (speed == Math.floor(speed) ? String.valueOf((int) speed) : String.valueOf(speed)) + "x";
    }

    /** Skips to a time, in ticks from the start, rebuilding where everything was then. */
    public void seek(long target) {
        target = Math.max(0, Math.min(target, length));
        int key = 0;
        for (int index : keys) {
            if (replay.lines.get(index).at <= target) {
                key = index;
            } else {
                break;
            }
        }
        state = null;
        nextLine = keys.isEmpty() ? 0 : key;
        ticks = target;
        ended = false;
        // Every state up to the time, with nobody moved until the last.
        while (nextLine < replay.lines.size() && replay.lines.get(nextLine).at <= target) {
            readState(replay.lines.get(nextLine));
            nextLine++;
        }
        for (EntityReplayUnit puppet : puppets.values()) {
            puppet.setDead();
        }
        puppets.clear();
        for (EntitySimCommander commander : commanders.values()) {
            commander.setDead();
        }
        commanders.clear();
        stateDirty = true;
        if (world != null) {
            refreshMap();
            if (state != null) {
                syncUnits(0);
            }
            if (!viewers.isEmpty()) {
                tell(EnumChatFormatting.GOLD + "At " + ReplayStats.clock(target / 20));
            }
        }
    }

    /** The row of buttons in chat: back, pause, play, speeds, forward and stop. */
    public void controls(EntityPlayerMP player) {
        ChatComponentText row = new ChatComponentText(EnumChatFormatting.GRAY + "Replay: ");
        row.appendSibling(button("« " + SKIP_SECONDS + "s", "/rts replay seek -" + SKIP_SECONDS, "Back"));
        row.appendSibling(button(paused ? "Play" : "Pause", paused ? "/rts replay resume" : "/rts replay pause", ""));
        for (double option : SPEEDS) {
            if (option < 1) {
                continue;
            }
            String label = (int) option + "x";
            row.appendSibling(button(label, "/rts replay speed " + (int) option, "Play at " + label));
        }
        row.appendSibling(button(SKIP_SECONDS + "s »", "/rts replay seek +" + SKIP_SECONDS, "Forward"));
        row.appendSibling(button("See all", "/rts seeall", "In the RTS view: everything, or as one team saw it"));
        row.appendSibling(button("Stop", "/rts replay stop", "Stop watching"));
        player.addChatMessage(row);
    }

    private static IChatComponent button(String label, String command, String hover) {
        ChatComponentText button = new ChatComponentText("[" + label + "] ");
        button.getChatStyle()
            .setColor(EnumChatFormatting.AQUA)
            .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        if (!hover.isEmpty()) {
            button.getChatStyle()
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText(hover)));
        }
        return button;
    }

    private void tell(String message) {
        if (headless) {
            WarOfTheGods.LOG.info("Replay: {}", message.replaceAll("\u00a7.", ""));
        }
        for (UUID id : viewers) {
            EntityPlayerMP player = player(id);
            if (player != null) {
                player.addChatMessage(text(message));
            }
        }
    }

    // ------------------------------------------------------------------ playing

    /** Players who left the replay world, by dying or another way, stop watching. */
    private void dropLeavers() {
        for (Iterator<UUID> it = viewers.iterator(); it.hasNext();) {
            EntityPlayerMP player = player(it.next());
            if (player == null || player.dimension != dimensionId()) {
                if (player != null) {
                    hideSidebar(player);
                    player.getEntityData()
                        .removeTag(RETURN_KEY);
                }
                it.remove();
            }
        }
    }

    private void tick() {
        dropLeavers();
        if (viewers.isEmpty() && !headless || world == null || DimensionManager.getWorld(dimensionId()) != world) {
            stop();
            return;
        }
        clock++;
        if (!paused && !ended) {
            ticks += speed;
            boolean stateChanged = false;
            while (nextLine < replay.lines.size() && replay.lines.get(nextLine).at <= ticks) {
                ReplayFile.Line line = replay.lines.get(nextLine++);
                if ("chunks".equals(line.type)) {
                    applyChunks(line.json());
                } else if (readState(line)) {
                    stateChanged = true;
                }
            }
            if (stateChanged && state != null) {
                syncUnits(Math.max(1, (int) Math.round(stateTicks / speed)));
                stateDirty = true;
            }
            if (nextLine >= replay.lines.size()) {
                ended = true;
                ticks = length;
                announceEnd();
            }
        }
        if (paused && clock % 20 == 0 && state != null) {
            // Units come into view as watchers fly to where they stand.
            syncUnits(0);
        }
        if (clock % 10 == 0) {
            updateSidebar();
        }
        boolean changed = stateDirty;
        if (changed) {
            rtsState = null;
            stateDirty = false;
        }
        rts.tick(changed);
    }

    /** Takes in a state line; whether it was one. */
    private boolean readState(ReplayFile.Line line) {
        if ("key".equals(line.type)) {
            state = line.json()
                .getAsJsonObject("state");
            return true;
        }
        if ("delta".equals(line.type) && state != null) {
            ReplayDelta.apply(
                state,
                line.json()
                    .getAsJsonObject("d"));
            return true;
        }
        return false;
    }

    private void announceEnd() {
        StringBuilder message = new StringBuilder(EnumChatFormatting.GOLD + "The replay is over");
        if (replay.summary != null) {
            List<String> lines = ReplayStats.lines(replay.summary);
            message.append(": ")
                .append(lines.get(1));
        }
        message.append(". Click Play to watch it again.");
        tell(message.toString());
        for (UUID id : viewers) {
            EntityPlayerMP player = player(id);
            if (player != null) {
                controls(player);
            }
        }
    }

    /** Called by the chunk provider as it builds a chunk: the data it builds it from, as of now. */
    byte[] chunkLoaded(int chunkX, int chunkZ) {
        byte[] data = map.dataAt(chunkX, chunkZ, getTicks());
        applied.put(key(chunkX, chunkZ), data);
        return data;
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /** Brings the loaded chunks a chunks line names up to date. */
    private void applyChunks(JsonObject line) {
        int tx = line.get("tx")
            .getAsInt();
        int tz = line.get("tz")
            .getAsInt();
        for (JsonElement element : line.getAsJsonArray("c")) {
            int index = element.getAsJsonArray()
                .get(0)
                .getAsInt();
            int chunkX = tx * 8 + index % 8;
            int chunkZ = tz * 8 + index / 8;
            refreshChunk(chunkX, chunkZ);
        }
    }

    /** Brings every loaded chunk up to date, after skipping. */
    private void refreshMap() {
        for (Long chunk : new ArrayList<>(applied.keySet())) {
            refreshChunk((int) (chunk >> 32), (int) (long) chunk);
        }
    }

    private void refreshChunk(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        if (!world.theChunkProviderServer.chunkExists(chunkX, chunkZ)) {
            applied.remove(key);
            return;
        }
        byte[] now = map.dataAt(chunkX, chunkZ, getTicks());
        byte[] was = applied.get(key);
        if (now != was) {
            map.change(world, chunkX, chunkZ, was, now);
            applied.put(key, now);
        }
    }

    /** Moves, adds and removes units to match the state, moving them over the given ticks. */
    private void syncUnits(int moveTicks) {
        updateTeams();
        Map<String, JsonObject> units = new HashMap<>();
        for (JsonElement element : array(state, "units")) {
            JsonObject unit = element.getAsJsonObject();
            units.put(string(unit, "id"), unit);
        }
        for (Iterator<Map.Entry<String, EntityReplayUnit>> it = puppets.entrySet()
            .iterator(); it.hasNext();) {
            Map.Entry<String, EntityReplayUnit> entry = it.next();
            if (!units.containsKey(entry.getKey())) {
                // Gone from the game: it died.
                entry.getValue()
                    .die();
                it.remove();
            }
        }
        for (Map.Entry<String, JsonObject> entry : units.entrySet()) {
            JsonObject unit = entry.getValue();
            double x = number(unit, "x");
            double y = number(unit, "y");
            double z = number(unit, "z");
            float yaw = (float) number(unit, "yaw");
            EntityReplayUnit puppet = puppets.get(entry.getKey());
            if (puppet != null && world.getEntityByID(puppet.getEntityId()) != puppet) {
                // Its chunk unloaded with it in it.
                puppets.remove(entry.getKey());
                puppet = null;
            }
            if (puppet == null) {
                puppet = spawn(entry.getKey(), unit, x, y, z, yaw);
                if (puppet == null) {
                    continue;
                }
            } else {
                puppet.moveTo(x, y, z, yaw, moveTicks);
            }
            puppet.setReplayHealth((float) number(unit, "health"));
            act(puppet, unit, units, x, z);
        }
        syncCommanders(moveTicks);
    }

    /** Moves, adds and removes the commanders on the field to match the state. */
    private void syncCommanders(int moveTicks) {
        Map<String, JsonObject> players = new HashMap<>();
        for (JsonElement element : array(state, "players")) {
            JsonObject player = element.getAsJsonObject();
            if (!string(player, "team").isEmpty()) {
                players.put(string(player, "uuid"), player);
            }
        }
        for (Iterator<Map.Entry<String, EntitySimCommander>> it = commanders.entrySet()
            .iterator(); it.hasNext();) {
            Map.Entry<String, EntitySimCommander> entry = it.next();
            if (!players.containsKey(entry.getKey())) {
                entry.getValue()
                    .setDead();
                it.remove();
            }
        }
        for (Map.Entry<String, JsonObject> entry : players.entrySet()) {
            JsonObject player = entry.getValue();
            double x = number(player, "x");
            double y = number(player, "y");
            double z = number(player, "z");
            float yaw = (float) number(player, "yaw");
            EntitySimCommander body = commanders.get(entry.getKey());
            if (body != null && world.getEntityByID(body.getEntityId()) != body) {
                commanders.remove(entry.getKey());
                body = null;
            }
            if (body == null) {
                if (!world.theChunkProviderServer
                    .chunkExists(MathHelper.floor_double(x) >> 4, MathHelper.floor_double(z) >> 4)) {
                    continue;
                }
                UUID id;
                try {
                    id = UUID.fromString(entry.getKey());
                } catch (IllegalArgumentException e) {
                    continue;
                }
                body = EntitySimCommander.puppet(world, id, string(player, "name"), teams.get(string(player, "team")));
                gearShown.remove(entry.getKey());
                body.setLocationAndAngles(x, y, z, yaw, 0);
                if (!world.spawnEntityInWorld(body)) {
                    continue;
                }
                commanders.put(entry.getKey(), body);
            } else {
                body.moveTo(x, y, z, yaw, moveTicks);
            }
            body.setReplayHealth((float) number(player, "health"));
            if (player.has("gear") && player.get("gear")
                .isJsonArray()) {
                JsonArray gear = player.getAsJsonArray("gear");
                if (!gear.equals(gearShown.get(entry.getKey()))) {
                    Gear.put(body, gear);
                    gearShown.put(entry.getKey(), gear);
                }
            }
            Prayer prayer = player.has("prayer") ? Prayer.byId(string(player, "prayer")) : null;
            body.showPrayer(prayer == null ? Prayer.NONE : prayer);
            body.setStriking(player.has("fighting"));
        }
    }

    private EntityReplayUnit spawn(String id, JsonObject unit, double x, double y, double z, float yaw) {
        if (!world.theChunkProviderServer
            .chunkExists(MathHelper.floor_double(x) >> 4, MathHelper.floor_double(z) >> 4)) {
            // Nobody is watching there; it is added when someone comes near.
            return null;
        }
        Team team = teams.get(string(unit, "team"));
        UnitKind kind = UnitKind.byId(string(unit, "kind"));
        if (team == null || kind == null) {
            return null;
        }
        EntityReplayUnit puppet = new EntityReplayUnit(world);
        puppet.setLocationAndAngles(x, y, z, yaw, 0);
        puppet.rotationYawHead = yaw;
        int number = unit.has("number") ? unit.get("number")
            .getAsInt() : 0;
        puppet.dress(team, kind, number, id.hashCode());
        if (!world.spawnEntityInWorld(puppet)) {
            return null;
        }
        puppets.put(id, puppet);
        return puppet;
    }

    /**
     * Looses an arrow from an archer at what it fights every so often of replay time, to show the shooting; it only
     * looks the part, flying about the right way and hurting nothing.
     */
    private void shoot(EntityReplayUnit archer, String targetId, JsonObject victim) {
        Long last = lastShots.get(archer.getEntityId());
        if (last != null && ticks - last < ARROW_TICKS && ticks >= last) {
            return;
        }
        lastShots.put(archer.getEntityId(), (long) ticks);
        EntityReplayUnit aimed = puppets.get(targetId);
        EntityArrow arrow;
        if (aimed != null && aimed.isEntityAlive()) {
            arrow = new EntityArrow(world, archer, aimed, 1.6F, 8F);
        } else {
            arrow = new EntityArrow(world, archer.posX, archer.posY + archer.getEyeHeight() - 0.1, archer.posZ);
            double dx = number(victim, "x") - archer.posX;
            double dz = number(victim, "z") - archer.posZ;
            double dy = number(victim, "y") + 1 - arrow.posY;
            arrow.setThrowableHeading(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.2, dz, 1.6F, 8F);
        }
        arrow.setDamage(0);
        arrow.canBePickedUp = 0;
        world.spawnEntityInWorld(arrow);
    }

    /** Most arrow rain arrows one archer is shown loosing at once, so a jump through the replay is no downpour. */
    private static final int MOST_RAIN_ARROWS = 9;

    /**
     * An archer on an arrow rain draws and holds once the archers have drawn, and each arrow it looses since it was
     * last seen flies high to come down round the spot; returns whether it is on one.
     */
    private boolean rain(EntityReplayUnit puppet, JsonObject unit) {
        int id = puppet.getEntityId();
        JsonObject volley = null;
        if (unit.has("volley")) {
            int volleyId = (int) number(unit, "volley");
            for (JsonElement element : array(state, "volleys")) {
                JsonObject each = element.getAsJsonObject();
                if ((int) number(each, "id") == volleyId) {
                    volley = each;
                }
            }
        }
        if (volley != null) {
            rainTargets.put(
                id,
                new double[] { number(volley, "x"), number(volley, "y"), number(volley, "z"),
                    number(volley, "scatter") });
        }
        int shots = (int) number(unit, "rainShots");
        Integer seen = rainShots.put(id, shots);
        double[] target = rainTargets.get(id);
        if (seen != null && shots > seen && target != null) {
            for (int i = 0; i < Math.min(MOST_RAIN_ARROWS, shots - seen); i++) {
                rainArrow(puppet, target);
            }
        }
        if (volley == null) {
            return false;
        }
        puppet.act(volley.has("charging"), false);
        return true;
    }

    /** One arrow of an arrow rain, flying high from the archer to come down round the spot; it hurts nothing. */
    private void rainArrow(EntityReplayUnit archer, double[] target) {
        java.util.Random random = archer.getRNG();
        double fromY = archer.posY + archer.getEyeHeight() - 0.1;
        double[] go = ArrowArc.launch(
            archer.posX,
            fromY,
            archer.posZ,
            target[0] + random.nextGaussian() * target[3],
            target[1] + 0.5,
            target[2] + random.nextGaussian() * target[3]);
        if (go == null) {
            return;
        }
        EntityArrow arrow = new EntityArrow(world, archer.posX, fromY, archer.posZ);
        arrow.motionX = go[0];
        arrow.motionY = go[1];
        arrow.motionZ = go[2];
        arrow.setDamage(0);
        arrow.canBePickedUp = 0;
        world.spawnEntityInWorld(arrow);
    }

    /** Draws bows at far targets, and swings at near ones and at whatever a worker works on. */
    private void act(EntityReplayUnit puppet, JsonObject unit, Map<String, JsonObject> units, double x, double z) {
        if (rain(puppet, unit)) {
            return;
        }
        String target = string(unit, "target");
        if (!target.isEmpty()) {
            JsonObject victim = units.get(target);
            double distance = victim == null ? REACH : Math.hypot(number(victim, "x") - x, number(victim, "z") - z);
            UnitKind kind = UnitKind.byId(string(unit, "kind"));
            boolean ranged = kind != null && kind.ranged && distance > REACH;
            puppet.act(ranged, !ranged && distance <= REACH);
            if (ranged && victim != null && !kind.isCaster() && !kind.isSiege()) {
                shoot(puppet, target, victim);
            }
            return;
        }
        boolean working = unit.has("chopping") || unit.has("mining")
            || unit.has("carving")
            || unit.has("building") && "build".equals(string(unit, "order"));
        puppet.act(false, working);
    }

    /** The teams as the replay shows them now, for their units' colors and the armor and tools of their upgrades. */
    private void updateTeams() {
        for (JsonElement element : array(state, "teams")) {
            JsonObject json = element.getAsJsonObject();
            String id = string(json, "id");
            String upgrades = json.has("upgrades") ? json.get("upgrades")
                .toString() : "[]";
            if (teams.containsKey(id) && upgrades.equals(teamUpgrades.get(id))) {
                continue;
            }
            List<Upgrade> list = new ArrayList<>();
            for (JsonElement upgrade : array(json, "upgrades")) {
                Upgrade known = Upgrade.byId(upgrade.getAsString());
                if (known != null) {
                    list.add(known);
                }
            }
            Team team = Team.forReplay(
                string(json, "name"),
                Team.colorOfHex(string(json, "color")),
                Faction.byId(string(json, "faction")),
                list);
            boolean changed = teams.containsKey(id);
            teams.put(id, team);
            teamUpgrades.put(id, upgrades);
            if (changed) {
                for (Map.Entry<String, EntityReplayUnit> puppet : puppets.entrySet()) {
                    if (id.equals(
                        puppet.getValue()
                            .getTeamId())) {
                        puppet.getValue()
                            .redress(team);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ the sidebar

    /**
     * The time and speed, and each team's units and resources, at the side of each watcher's screen. It is sent only
     * to them, so the server's own scoreboard, which every player shares, is left alone.
     */
    private void updateSidebar() {
        String title = EnumChatFormatting.GOLD + ReplayStats.clock(getTicks() / 20)
            + EnumChatFormatting.GRAY
            + " / "
            + ReplayStats.clock(length / 20)
            + (paused ? " paused" : ended ? " over" : " " + speedText());
        if (sidebar == null) {
            sidebar = sidebarBoard.addScoreObjective("wotg_replay", IScoreObjectiveCriteria.field_96641_b);
        }
        sidebar.setDisplayName(title.length() > 32 ? title.substring(0, 32) : title);
        Map<String, Integer> lines = new LinkedHashMap<>();
        if (state != null) {
            for (JsonElement element : array(state, "teams")) {
                JsonObject team = element.getAsJsonObject();
                EnumChatFormatting color = Team.colorOfHex(string(team, "color"));
                String teamName = string(team, "name");
                if (team.has("defeated")) {
                    lines.put(color + teamName + EnumChatFormatting.GRAY + " defeated", 0);
                    continue;
                }
                lines.put(
                    color + teamName + " units",
                    team.has("units") ? team.get("units")
                        .getAsInt() : 0);
                if (team.has("resources")) {
                    for (Map.Entry<String, JsonElement> resource : team.getAsJsonObject("resources")
                        .entrySet()) {
                        if ("favor".equals(resource.getKey()) && resource.getValue()
                            .getAsLong() == 0) {
                            continue;
                        }
                        String line = color + teamName + " " + EnumChatFormatting.GRAY + resource.getKey();
                        lines.put(
                            line.length() > 40 ? line.substring(0, 40) : line,
                            (int) Math.min(
                                Integer.MAX_VALUE,
                                resource.getValue()
                                    .getAsLong()));
                    }
                }
            }
        }
        List<Object> packets = new ArrayList<>();
        packets.add(new S3BPacketScoreboardObjective(sidebar, 2));
        for (String gone : new ArrayList<>(sidebarLines)) {
            if (!lines.containsKey(gone)) {
                packets.add(new S3CPacketUpdateScore(gone));
                sidebarLines.remove(gone);
            }
        }
        for (Map.Entry<String, Integer> line : lines.entrySet()) {
            Score score = new Score(sidebarBoard, sidebar, line.getKey());
            score.setScorePoints(line.getValue());
            packets.add(new S3CPacketUpdateScore(score, 0));
            sidebarLines.add(line.getKey());
        }
        // Those who have no sidebar yet get it whole; the RTS view shows all of it already, so there it goes.
        List<Object> whole = new ArrayList<>();
        whole.add(new S3BPacketScoreboardObjective(sidebar, 0));
        whole.add(new S3DPacketDisplayScoreboard(1, sidebar));
        for (Map.Entry<String, Integer> line : lines.entrySet()) {
            Score score = new Score(sidebarBoard, sidebar, line.getKey());
            score.setScorePoints(line.getValue());
            whole.add(new S3CPacketUpdateScore(score, 0));
        }
        for (UUID id : viewers) {
            EntityPlayerMP player = player(id);
            if (player == null) {
                continue;
            }
            if (rts.isIn(id)) {
                hideSidebar(player);
                continue;
            }
            for (Object packet : sidebarShown.add(id) ? whole : packets) {
                player.playerNetServerHandler.sendPacket((net.minecraft.network.Packet) packet);
            }
        }
    }

    private void hideSidebar(EntityPlayerMP player) {
        if (sidebar != null && sidebarShown.remove(player.getUniqueID())) {
            player.playerNetServerHandler.sendPacket(new S3BPacketScoreboardObjective(sidebar, 1));
        }
    }

    // ------------------------------------------------------------------ players coming and going

    /**
     * Plays the replay each tick, and sends a player who logged out while watching back where they were before when
     * they log in again, rather than into the replay world.
     */
    public static final class Events {

        @SubscribeEvent
        public void onServerTick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            long start = Perf.start();
            try {
                Loaded load = loaded.getAndSet(null);
                if (load != null) {
                    start(load);
                }
                if (current != null) {
                    current.tick();
                }
            } catch (RuntimeException e) {
                WarOfTheGods.LOG.warn("Replay failed and has stopped", e);
                if (current != null) {
                    current.stop();
                }
            }
            Perf.end(Perf.Section.REPLAY, start);
        }

        @SubscribeEvent
        public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.player instanceof EntityPlayerMP && event.player.dimension == dimensionId()) {
                sendBack((EntityPlayerMP) event.player);
            }
        }

        @SubscribeEvent
        public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            ReplayPlayer session = current;
            if (session != null) {
                session.viewers.remove(event.player.getUniqueID());
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    static EntityPlayerMP player(UUID id) {
        for (Object object : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) object;
            if (player.getUniqueID()
                .equals(id)) {
                return player;
            }
        }
        return null;
    }

    private static ChatComponentText text(String message) {
        return new ChatComponentText(message);
    }

    private static JsonArray array(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }

    private static double number(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? 0 : element.getAsDouble();
    }
}
