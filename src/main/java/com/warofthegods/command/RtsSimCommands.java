package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.requireGame;
import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.requireTeam;
import static com.warofthegods.command.CommandRts.send;

import java.util.Arrays;
import java.util.List;

import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.EnumChatFormatting;

import com.warofthegods.game.FastForward;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.rts.EntitySimCommander;
import com.warofthegods.rts.SimCommanders;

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
                "Fast forward is at " + FastForward.getSpeed()
                    + "x, reaching "
                    + FastForward.getReached()
                    + "x of real time");
            return;
        }
        requireOp(sender);
        int speed;
        try {
            speed = args[0].equalsIgnoreCase("off") ? 1 : Integer.parseInt(args[0].replace("x", ""));
        } catch (NumberFormatException e) {
            throw new CommandException("Usage: /rts fastforward <1-100|off>");
        }
        FastForward.setSpeed(speed);
        send(
            sender,
            speed <= 1 ? "The game runs in real time again"
                : "The game runs up to " + FastForward.getSpeed()
                    + "x faster than real time, as fast as the server can");
        if (speed > 1) {
            CommandRts.broadcast(EnumChatFormatting.GRAY + "The server is fast forwarding a simulated game.");
        }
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
