package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.requireGame;
import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.requireTeam;
import static com.warofthegods.command.CommandRts.send;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.common.DimensionManager;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.warofthegods.game.FastForward;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.rts.EntitySimCommander;
import com.warofthegods.rts.SimCommanders;
import com.warofthegods.web.Viewer;
import com.warofthegods.web.WebCommand;
import com.warofthegods.web.WebMap;
import com.warofthegods.web.WebRequest;
import com.warofthegods.world.GameWorld;

/**
 * /rts fastforward and /rts commander: for simulated games, played on a server nobody is on. Fast forward runs the
 * game faster than real time; commanders are bodies the server plays for teams with no players, told where to go.
 */
final class RtsSimCommands {

    static final List<String> COMMANDER_ACTIONS = Arrays.asList("spawn", "move", "attack", "follow", "hold", "remove");

    private RtsSimCommands() {}

    static void fastForward(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            send(
                sender,
                FastForward.isPaused() ? "The game is paused"
                    + (FastForward.getStepTicks() > 0 ? ", stepping " + FastForward.getStepTicks() + " more ticks" : "")
                    : FastForward.getSlow() < 1 ? "Slow motion at " + FastForward.getSlow() + "x"
                        : "Fast forward is at " + FastForward.getSpeed()
                            + "x, reaching "
                            + FastForward.getReached()
                            + "x of real time");
            return;
        }
        requireOp(sender);
        String arg = args[0].toLowerCase();
        if ("pause".equals(arg)) {
            FastForward.setPaused(true);
            send(sender, "The game is paused. /rts fastforward step <seconds> runs it a little; resume lets it go on");
            return;
        }
        if ("resume".equals(arg)) {
            FastForward.setPaused(false);
            send(sender, "The game goes on");
            return;
        }
        if ("step".equals(arg)) {
            double seconds;
            try {
                seconds = args.length > 1 ? Double.parseDouble(args[1]) : 1;
            } catch (NumberFormatException e) {
                throw new CommandException("Usage: /rts fastforward step <seconds>");
            }
            int ticks = (int) Math.max(1, Math.min(20 * 600, Math.round(seconds * 20)));
            FastForward.step(ticks);
            send(sender, "Stepping " + ticks + " ticks, then pausing");
            return;
        }
        double speed;
        try {
            speed = "off".equals(arg) ? 1 : Double.parseDouble(arg.replace("x", ""));
        } catch (NumberFormatException e) {
            throw new CommandException("Usage: /rts fastforward <0.05-100|off|pause|resume|step <seconds>>");
        }
        FastForward.setPaused(false);
        if (speed < 1) {
            FastForward.setSlow(speed);
            send(sender, "The game runs at " + FastForward.getSlow() + "x of real time");
            return;
        }
        FastForward.setSpeed((int) Math.round(speed));
        send(
            sender,
            speed <= 1 ? "The game runs in real time again"
                : "The game runs up to " + FastForward.getSpeed()
                    + "x faster than real time, as fast as the server can");
        if (speed > 1) {
            CommandRts.broadcast(EnumChatFormatting.GRAY + "The server is fast forwarding a simulated game.");
        }
    }

    /**
     * Gives a team an order the way one of its players would from the web map or the RTS view, through the same
     * commands and with the same rules, as a player of the team's own the server keeps for the purpose. For playing a
     * team by hand from the console, as in a simulated game played one considered move at a time.
     */
    static void as(ICommandSender sender, String[] args) {
        requireOp(sender);
        if (args.length < 2) {
            throw new CommandException(
                "Usage: /rts as <team> <command> [json], such as /rts as red buildings.train "
                    + "{\"building\":1,\"unit\":\"worker\",\"count\":5}");
        }
        Game game = requireGame();
        Team team = requireTeam(game, args[0]);
        UUID hand = UUID.nameUUIDFromBytes(("warofthegods-hand-" + team.getId()).getBytes(StandardCharsets.UTF_8));
        String name = "Commander of " + team.getName();
        if (game.getTeamOf(hand) != team) {
            game.setTeamOf(hand, name, team);
        }
        JsonObject body;
        try {
            String json = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "{}";
            body = new JsonParser().parse(json)
                .getAsJsonObject();
        } catch (RuntimeException e) {
            throw new CommandException("Not a JSON object: " + e.getMessage());
        }
        body.addProperty("type", args[1]);
        WebCommand command = WebCommand.REGISTRY.get(args[1]);
        if (command == null) {
            throw new CommandException("Unknown command " + args[1]);
        }
        WebRequest request = new WebRequest(
            Viewer.player(hand, name),
            reply -> send(sender, team.getName() + ": " + reply),
            args[1],
            body);
        command.run(request);
    }

    /** Writes the game's state, as the web map gets it, to a file beside the world, for reading a game from outside. */
    static void dumpState(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        File file = new File(args.length > 0 ? args[0] : "state.json");
        try (Writer out = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            out.write(
                WebMap.stateMessage(game, DimensionManager.getWorld(GameWorld.dimensionId()))
                    .toString());
        } catch (IOException e) {
            throw new CommandException("Could not write " + file + ": " + e.getMessage());
        }
        send(sender, "Wrote " + file.getAbsolutePath());
    }

    static void commander(ICommandSender sender, String[] args) {
        Game game = requireGame();
        if (args.length == 0) {
            boolean any = false;
            for (Team team : game.getTeams()) {
                String about = SimCommanders.get()
                    .describe(team);
                if (about != null) {
                    send(sender, team.getColoredName() + EnumChatFormatting.RESET + ": " + about);
                    any = true;
                }
            }
            if (!any) {
                send(sender, "No team has a simulated commander. Give one with /rts commander <team> spawn [name]");
            }
            return;
        }
        requireOp(sender);
        if (args.length < 2) {
            throw new CommandException("Usage: /rts commander <team> <" + String.join("|", COMMANDER_ACTIONS) + ">");
        }
        Team team = requireTeam(game, args[0]);
        String action = args[1].toLowerCase();
        SimCommanders commanders = SimCommanders.get();
        switch (action) {
            case "spawn": {
                String name = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length))
                    : "Commander " + team.getName();
                if (!commanders.spawn(team, name)) {
                    throw new CommandException("Team " + team.getName() + " has no town center to stand at yet");
                }
                send(sender, "Team " + team.getColoredName() + EnumChatFormatting.RESET + " has a commander: " + name);
                return;
            }
            case "remove":
                if (!commanders.remove(team)) {
                    throw new CommandException("Team " + team.getName() + " has no simulated commander");
                }
                send(sender, "Removed the commander of " + team.getName());
                return;
            case "follow":
            case "hold":
                order(
                    sender,
                    team,
                    action.equals("follow") ? EntitySimCommander.Mode.FOLLOW : EntitySimCommander.Mode.HOLD,
                    0,
                    0);
                return;
            case "move":
            case "attack": {
                if (args.length < 4) {
                    throw new CommandException("Usage: /rts commander <team> " + action + " <x> <z>");
                }
                double x = CommandRts.coordinate(sender, args[2], true);
                double z = CommandRts.coordinate(sender, args[3], false);
                order(
                    sender,
                    team,
                    action.equals("move") ? EntitySimCommander.Mode.MOVE : EntitySimCommander.Mode.ATTACK,
                    x,
                    z);
                return;
            }
            default:
                throw new CommandException(
                    "Usage: /rts commander <team> <" + String.join("|", COMMANDER_ACTIONS) + ">");
        }
    }

    private static void order(ICommandSender sender, Team team, EntitySimCommander.Mode mode, double x, double z) {
        if (!SimCommanders.get()
            .order(team, mode, x, z)) {
            throw new CommandException("Team " + team.getName() + " has no simulated commander");
        }
        send(
            sender,
            SimCommanders.get()
                .describe(team));
    }
}
