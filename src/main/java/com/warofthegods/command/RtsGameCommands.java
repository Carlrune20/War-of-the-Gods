package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.announceTeams;
import static com.warofthegods.command.CommandRts.broadcast;
import static com.warofthegods.command.CommandRts.requireGame;
import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.requireTeam;
import static com.warofthegods.command.CommandRts.send;
import static com.warofthegods.command.CommandRts.teamList;
import static com.warofthegods.command.CommandRts.unitSummary;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.EnumChatFormatting;

import com.warofthegods.Config;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.GameMap;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Settlement;
import com.warofthegods.game.Team;
import com.warofthegods.game.WinConditions;
import com.warofthegods.world.GameWorld;

/**
 * /rts info, newgame and lobby, quickgame, endgame, deathmatch, spawn and surrender: starting, ending and looking at
 * games.
 */
final class RtsGameCommands {

    private RtsGameCommands() {}

    static void info(ICommandSender sender) {
        Game game = requireGame();
        send(sender, EnumChatFormatting.GOLD + "Game #" + game.getNumber());
        send(
            sender,
            "Map: " + game.getSize()
                + "x"
                + game.getSize()
                + " from "
                + game.getMinX()
                + ","
                + game.getMinZ()
                + " to "
                + game.getMaxX()
                + ","
                + game.getMaxZ()
                + (game.getMap() == GameMap.MISTHALIN ? "" : ", " + game.getMap().displayName));
        send(sender, "World: dimension " + GameWorld.dimensionId() + ", seed " + game.getSeed());
        int[] spawn = GameWorld.findSpawn(GameWorld.getWorld(), game);
        send(sender, "Spawn: " + spawn[0] + "," + spawn[1] + "," + spawn[2]);
        if (game.isInfiniteResources()) {
            send(sender, "Deathmatch: every team has infinite resources");
        }
        teamList(sender);
        for (Team team : game.getTeams()) {
            if (team.isDefeated()) {
                send(sender, "Team " + team.getColoredName() + " has been defeated");
            } else if (team.getDefeatTicks() >= 0) {
                send(
                    sender,
                    "Team " + team.getColoredName()
                        + " has "
                        + WinConditions.clock((team.getDefeatTicks() + 19) / 20)
                        + " left to raise a new town center");
            }
        }
        int free = 0;
        for (Settlement settlement : game.getSettlements()) {
            free += game.townCenterOn(settlement) == null ? 1 : 0;
        }
        long gold = 0;
        for (GoldMine mine : game.getMines()) {
            gold += mine.getGold();
        }
        send(
            sender,
            "Settlements: " + game.getSettlements()
                .size()
                + ", "
                + free
                + " unclaimed; gold mines: "
                + game.getMines()
                    .size()
                + " with "
                + gold
                + " gold; ruins found so far: "
                + game.getRuins()
                    .size());
        if (game.isOver()) {
            List<String> winners = new ArrayList<>();
            for (Team team : game.getWinners()) {
                winners.add(team.getColoredName());
            }
            send(
                sender,
                "The game is over. " + (winners.isEmpty() ? "Nobody won" : "Won: " + String.join(", ", winners)));
        }
        unitSummary(sender, game);
        List<Team[]> alliances = game.getAlliances();
        if (alliances.isEmpty()) {
            send(sender, "Alliances: none");
        } else {
            for (Team[] pair : alliances) {
                send(sender, "Alliance: " + pair[0].getColoredName() + " + " + pair[1].getColoredName());
            }
        }
    }

    /**
     * Opens the new game lobby, ending the running game; with close, closes it without a game; with start, starts the
     * game at once without waiting for everyone to be ready.
     */
    static void lobby(ICommandSender sender, String[] args) {
        requireOp(sender);
        String action = args.length > 0 ? args[0].toLowerCase() : "open";
        switch (action) {
            case "open":
                if (Lobby.isOpen()) {
                    throw new CommandException("The lobby is open already");
                }
                Lobby.open(sender.getCommandSenderName());
                break;
            case "close":
                if (!Lobby.isOpen()) {
                    throw new CommandException("The lobby is not open");
                }
                Lobby.close();
                broadcast(sender.getCommandSenderName() + " closed the lobby. No game is running.");
                break;
            case "start":
                if (Lobby.startNow() == null) {
                    throw new CommandException("The lobby is not open");
                }
                break;
            default:
                throw new WrongUsageException("/rts newgame [open|close|start]");
        }
    }

    /**
     * Starts a new game at once, skipping the lobby: the gods are shared out evenly over the teams and everyone online
     * is shuffled onto them.
     */
    static void quickGame(ICommandSender sender, String[] args) {
        requireOp(sender);
        int teamCount = args.length > 0 ? CommandBase.parseIntBounded(sender, args[0], 0, Team.COLORS.length)
            : Config.defaultTeamCount;
        int size = args.length > 1 ? CommandBase.parseIntBounded(sender, args[1], 64, 100000) : Config.defaultMapSize;
        long seed = args.length > 2 ? parseSeed(args[2]) : new Random().nextLong();
        GameMap map = args.length > 3 ? GameMap.byId(args[3]) : GameMap.MISTHALIN;
        if (map == null) {
            throw new CommandException("Unknown map %s; the maps are misthalin and forinthry", args[3]);
        }

        Lobby.close();
        Game previous = GameManager.getGame();
        if (previous != null) {
            broadcast("Game #" + previous.getNumber() + " has ended. Building a new map...");
        }
        Game game = GameManager.newGame(size, teamCount, seed, map);
        broadcast(
            "Game #" + game.getNumber()
                + " has started on a "
                + size
                + "x"
                + size
                + (map == GameMap.MISTHALIN ? "" : " " + map.displayName)
                + " map with "
                + teamCount
                + " teams.");
        GameManager.autoAssign(game);
        announceTeams(game);
        GameWorld.sendAllToGame(game);
    }

    /**
     * Turns deathmatch on or off, or flips it with no argument: while it is on every team, the computer's too, has
     * infinite resources, so nothing costs anything.
     */
    static void deathmatch(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        boolean on;
        if (args.length == 0) {
            on = !game.isInfiniteResources();
        } else if ("on".equalsIgnoreCase(args[0])) {
            on = true;
        } else if ("off".equalsIgnoreCase(args[0])) {
            on = false;
        } else {
            throw new WrongUsageException("/rts deathmatch [on|off]");
        }
        if (on == game.isInfiniteResources()) {
            send(sender, "Deathmatch is " + (on ? "on" : "off") + " already");
            return;
        }
        game.setInfiniteResources(on);
        broadcast(
            on ? "Deathmatch! Every team now has infinite resources."
                : "Deathmatch is over: every team is back to the resources it had.");
    }

    static void endGame(ICommandSender sender) {
        requireOp(sender);
        Game game = requireGame();
        GameManager.endGame();
        broadcast("Game #" + game.getNumber() + " has ended.");
    }

    static void spawn(ICommandSender sender, String[] args) {
        Game game = requireGame();
        EntityPlayerMP player;
        if (args.length > 0) {
            player = CommandBase.getPlayer(sender, args[0]);
            if (player != sender) {
                requireOp(sender);
            }
        } else {
            player = CommandBase.getCommandSenderAsPlayer(sender);
        }
        GameWorld.sendToGame(player, game);
        send(sender, "Sent " + player.getCommandSenderName() + " to the game map");
    }

    /**
     * Your team gives up and is defeated, after you confirm; an op can make any team give up at once. Its units die
     * and its buildings fall to ruins.
     */
    static void surrender(ICommandSender sender, String[] args) {
        Game game = requireGame();
        if (game.isOver()) {
            throw new CommandException("Game #%d is already over", game.getNumber());
        }
        Team team;
        if (args.length > 0 && !args[0].equalsIgnoreCase("confirm")) {
            requireOp(sender);
            team = requireTeam(game, args[0]);
        } else {
            team = sender instanceof EntityPlayer ? game.getTeamOf(((EntityPlayer) sender).getUniqueID()) : null;
            if (team == null) {
                throw new CommandException("You are on no team");
            }
            if (args.length == 0) {
                send(
                    sender,
                    EnumChatFormatting.RED + "This defeats team "
                        + team.getColoredName()
                        + EnumChatFormatting.RED
                        + " for everyone on it. Type /rts surrender confirm to give up.");
                return;
            }
        }
        if (team.isDefeated()) {
            throw new CommandException("Team %s has already been defeated", team.getName());
        }
        WinConditions.defeat(game, team, "surrendered");
    }

    /** A number is used as is; any other text is turned into a seed the way vanilla does for world seeds. */
    static long parseSeed(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return text.hashCode();
        }
    }
}
