package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.send;

import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

import com.google.gson.JsonObject;
import com.warofthegods.Config;
import com.warofthegods.replay.ReplayFile;
import com.warofthegods.replay.ReplayPlayer;
import com.warofthegods.replay.ReplayRecorder;
import com.warofthegods.replay.ReplayStats;
import com.warofthegods.web.Viewer;
import com.warofthegods.web.WebServer;

/** /rts replay: the replays every game is recorded to, and watching them again in game or on the web map. */
final class RtsReplayCommands {

    static final List<String> ACTIONS = java.util.Arrays.asList(
        "list",
        "status",
        "info",
        "play",
        "watch",
        "pause",
        "resume",
        "speed",
        "seek",
        "stop",
        "web",
        "record",
        "view");
    /** Replays /rts replay list shows. */
    private static final int LISTED = 10;

    private RtsReplayCommands() {}

    static void replay(ICommandSender sender, String[] args) {
        String action = args.length == 0 ? "list" : args[0].toLowerCase();
        String[] rest = args.length == 0 ? args : java.util.Arrays.copyOfRange(args, 1, args.length);
        switch (action) {
            case "list":
                list(sender);
                break;
            case "status":
                status(sender);
                break;
            case "info":
                info(sender, rest);
                break;
            case "play":
                play(sender, rest);
                break;
            case "watch":
                watch(sender);
                break;
            case "pause":
                session(sender).pause();
                break;
            case "resume":
                session(sender).resume();
                break;
            case "speed":
                speed(sender, rest);
                break;
            case "seek":
                seek(sender, rest);
                break;
            case "stop":
                stop(sender);
                break;
            case "web":
                web(sender, rest);
                break;
            case "record":
                record(sender, rest);
                break;
            case "view":
                view(sender, rest);
                break;
            default:
                throw new CommandException("Usage: /rts replay <" + String.join("|", ACTIONS) + ">");
        }
    }

    private static void list(ICommandSender sender) {
        List<File> replays = ReplayFile.list(ReplayRecorder.folder());
        if (replays.isEmpty()) {
            send(
                sender,
                "No replays yet. Every game is recorded" + (Config.replayRecording ? "." : " once recording is on."));
            return;
        }
        send(
            sender,
            EnumChatFormatting.GOLD + "Replays, newest first ("
                + replays.size()
                + " in "
                + ReplayRecorder.folder()
                    .getName()
                + "/):");
        File recording = ReplayRecorder.get()
            .currentFile();
        for (File replay : replays.subList(0, Math.min(LISTED, replays.size()))) {
            String name = ReplayFile.baseName(replay);
            String about;
            if (replay.equals(recording)) {
                about = "recording now";
            } else {
                about = describe(replay);
            }
            if (!(sender instanceof EntityPlayer)) {
                send(sender, name + " - " + about);
                continue;
            }
            ChatComponentText line = new ChatComponentText(name + EnumChatFormatting.GRAY + " - " + about);
            line.getChatStyle()
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/rts replay play " + name))
                .setChatHoverEvent(
                    new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText("Click to play it, or see /rts replay info " + name)));
            sender.addChatMessage(line);
        }
    }

    /** One line about a replay: its teams, who won and how long it took. */
    private static String describe(File replay) {
        try {
            JsonObject summary = ReplayFile.summary(replay);
            List<String> lines = ReplayStats.lines(summary);
            return lines.get(0) + ", " + lines.get(1);
        } catch (IOException | RuntimeException e) {
            return "unreadable";
        }
    }

    private static void info(ICommandSender sender, String[] args) {
        File replay = replayFile(args);
        JsonObject summary;
        try {
            if (args.length > 1 && "recount".equalsIgnoreCase(args[1])) {
                // Sums the game up again from its states, as after the summing changed, and saves that.
                requireOp(sender);
                summary = ReplayFile.resummarize(replay);
            } else {
                summary = ReplayFile.summary(replay);
            }
        } catch (IOException | RuntimeException e) {
            throw new CommandException("Could not read " + replay.getName() + ": " + e.getMessage());
        }
        send(sender, EnumChatFormatting.GOLD + ReplayFile.baseName(replay));
        for (String line : ReplayStats.lines(summary)) {
            send(sender, line);
        }
    }

    private static File replayFile(String[] args) {
        File folder = ReplayRecorder.folder();
        if (args.length == 0) {
            List<File> replays = ReplayFile.list(folder);
            if (replays.isEmpty()) {
                throw new CommandException("There are no replays yet");
            }
            File recording = ReplayRecorder.get()
                .currentFile();
            for (File replay : replays) {
                if (!replay.equals(recording)) {
                    return replay;
                }
            }
            return replays.get(0);
        }
        File replay = ReplayFile.find(folder, args[0]);
        if (replay == null) {
            throw new CommandException("No replay called " + args[0] + ". See /rts replay list");
        }
        return replay;
    }

    private static void play(ICommandSender sender, String[] args) {
        requireOp(sender);
        // From the console it plays with nobody watching, which checks that a replay plays.
        EntityPlayerMP player = sender instanceof EntityPlayerMP ? (EntityPlayerMP) sender : null;
        File replay = replayFile(args);
        if (ReplayPlayer.get() != null) {
            ReplayPlayer.get()
                .stop();
        }
        send(sender, EnumChatFormatting.GOLD + "Loading " + ReplayFile.baseName(replay) + "...");
        ReplayPlayer.load(replay, player);
    }

    private static void status(ICommandSender sender) {
        ReplayPlayer session = ReplayPlayer.get();
        send(sender, session == null ? "No replay is playing" : "Playing " + session.status());
        if (session != null && session.isViewer(sender)) {
            session.controls((EntityPlayerMP) sender);
        }
    }

    private static void watch(ICommandSender sender) {
        EntityPlayerMP player = CommandBase.getCommandSenderAsPlayer(sender);
        ReplayPlayer session = ReplayPlayer.get();
        if (session == null) {
            throw new CommandException("No replay is playing. An op can start one with /rts replay play");
        }
        session.addViewer(player);
    }

    /**
     * Whose eyes a watcher sees the replay through in the RTS view: a team's, fog of war and all, or everything. With
     * no team named it flips between everything and the first team.
     */
    static void view(ICommandSender sender, String[] args) {
        EntityPlayerMP player = CommandBase.getCommandSenderAsPlayer(sender);
        ReplayPlayer session = ReplayPlayer.get();
        if (session == null || !session.isWatching(player)) {
            throw new CommandException("Watch a replay first, with /rts replay watch");
        }
        List<String> teams = session.teamIds();
        String team;
        if (args.length == 0) {
            team = session.viewOf(player) == null && !teams.isEmpty() ? teams.get(0) : null;
        } else if ("all".equalsIgnoreCase(args[0]) || "seeall".equalsIgnoreCase(args[0])) {
            team = null;
        } else if (teams.contains(args[0].toLowerCase())) {
            team = args[0].toLowerCase();
        } else {
            throw new CommandException("Usage: /rts replay view <all|" + String.join("|", teams) + ">");
        }
        session.setView(player, team);
        if (!session.isInRtsView(player)) {
            send(sender, EnumChatFormatting.GRAY + "This is for the RTS view: press the RTS key to open it.");
        }
        send(
            sender,
            EnumChatFormatting.GOLD + (team == null ? "Seeing everything"
                : "Seeing as " + team + " saw it. F in the RTS view, or /rts seeall, shows everything"));
    }

    private static ReplayPlayer session(ICommandSender sender) {
        ReplayPlayer session = ReplayPlayer.get();
        if (session == null) {
            throw new CommandException("No replay is playing. Start one with /rts replay play <name>");
        }
        if (!session.isViewer(sender)) {
            requireOp(sender);
        }
        return session;
    }

    private static void speed(ICommandSender sender, String[] args) {
        ReplayPlayer session = session(sender);
        if (args.length == 0) {
            throw new CommandException("Usage: /rts replay speed <0.25-16>, such as 2 for twice as fast");
        }
        double speed;
        try {
            speed = Double.parseDouble(args[0].replace("x", ""));
        } catch (NumberFormatException e) {
            throw new CommandException("Not a speed: " + args[0]);
        }
        session.setSpeed(speed);
    }

    private static void seek(ICommandSender sender, String[] args) {
        ReplayPlayer session = session(sender);
        if (args.length == 0) {
            throw new CommandException("Usage: /rts replay seek <m:ss|+seconds|-seconds>");
        }
        String text = args[0];
        long ticks;
        try {
            if (text.startsWith("+") || text.startsWith("-")) {
                ticks = session.getTicks() + Math.round(Double.parseDouble(text) * 20);
            } else {
                ticks = parseClock(text) * 20;
            }
        } catch (NumberFormatException e) {
            throw new CommandException("Not a time: " + text + ". Try 12:30, +30 or -30");
        }
        session.seek(ticks);
    }

    /** m:ss, h:mm:ss or plain seconds, in seconds. */
    static long parseClock(String text) {
        long seconds = 0;
        for (String part : text.split(":")) {
            seconds = seconds * 60 + Long.parseLong(part);
        }
        return seconds;
    }

    private static void stop(ICommandSender sender) {
        ReplayPlayer session = ReplayPlayer.get();
        if (session == null) {
            throw new CommandException("No replay is playing");
        }
        if (sender instanceof EntityPlayerMP && session.isViewer(sender) && session.viewerCount() > 1) {
            // One of several watching leaves; the replay plays on for the rest.
            session.removeViewer((EntityPlayerMP) sender);
            return;
        }
        if (!session.isViewer(sender)) {
            requireOp(sender);
        }
        session.stop();
    }

    /** A web map link that plays the replay in the browser. */
    private static void web(ICommandSender sender, String[] args) {
        WebServer server = WebServer.get();
        if (server == null) {
            throw new CommandException("The web map is not running. Check the web section of config/warofthegods.cfg");
        }
        File replay = replayFile(args);
        Viewer viewer = sender instanceof EntityPlayerMP
            ? Viewer.player(((EntityPlayerMP) sender).getUniqueID(), sender.getCommandSenderName())
            : Viewer.observer();
        String url;
        try {
            url = WebServer.publicUrl() + "/?replay="
                + URLEncoder.encode(ReplayFile.baseName(replay), "UTF-8")
                + "&token="
                + server.getSessions()
                    .createLinkToken(viewer);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        String message = "Web replay of " + ReplayFile.baseName(replay)
            + ", link valid once for "
            + Config.webLinkMinutes
            + " minutes:";
        if (!(sender instanceof EntityPlayer)) {
            send(sender, message + " " + url);
            return;
        }
        send(sender, EnumChatFormatting.GOLD + message);
        ChatComponentText link = new ChatComponentText(url);
        link.getChatStyle()
            .setColor(EnumChatFormatting.AQUA)
            .setUnderlined(true)
            .setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        sender.addChatMessage(link);
    }

    private static void record(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            File recording = ReplayRecorder.get()
                .currentFile();
            send(
                sender,
                "Recording is " + (Config.replayRecording ? "on" : "off")
                    + (recording == null ? "" : ", writing " + recording.getName()));
            return;
        }
        requireOp(sender);
        boolean on = args[0].equalsIgnoreCase("on");
        if (!on && !args[0].equalsIgnoreCase("off")) {
            throw new CommandException("Usage: /rts replay record [on|off]");
        }
        Config.replayRecording = on;
        if (!on) {
            ReplayRecorder.get()
                .finish();
        }
        send(
            sender,
            on ? "Games are recorded to replays again; the running game's replay starts now"
                : "Recording stopped; the replay so far is saved");
    }

    /** Tab completion of replay names. */
    static List<String> names() {
        List<String> names = new java.util.ArrayList<>();
        for (File replay : ReplayFile.list(ReplayRecorder.folder())) {
            names.add(ReplayFile.baseName(replay));
        }
        return names;
    }

}
