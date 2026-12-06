package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.announceTeams;
import static com.warofthegods.command.CommandRts.broadcast;
import static com.warofthegods.command.CommandRts.coordinate;
import static com.warofthegods.command.CommandRts.requireArgs;
import static com.warofthegods.command.CommandRts.requireGame;
import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.requireTeam;
import static com.warofthegods.command.CommandRts.resourceSummary;
import static com.warofthegods.command.CommandRts.send;
import static com.warofthegods.command.CommandRts.teamList;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.NumberInvalidException;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;

import com.warofthegods.Config;
import com.warofthegods.game.Building;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;
import com.warofthegods.world.GameWorld;

/**
 * /rts team, ally and unally, resources, ai, reveal and seeall: teams, who they are allied with, what they have, and
 * who plays them.
 */
final class RtsTeamCommands {

    private RtsTeamCommands() {}

    private static final Pattern TEAM_NAME = Pattern.compile("[A-Za-z0-9_-]{1,16}");

    static void team(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            throw new WrongUsageException("/rts team <list|create|remove|color|faction|join|leave|auto|base>");
        }
        Game game = requireGame();
        switch (args[0].toLowerCase()) {
            case "list":
                teamList(sender);
                break;
            case "create": {
                requireOp(sender);
                requireArgs(args, 2, "/rts team create <name> [color]");
                String name = args[1];
                if (!TEAM_NAME.matcher(name)
                    .matches()) {
                    throw new CommandException(
                        "Team names are 1 to 16 letters, digits, dashes or underscores: '%s'",
                        name);
                }
                EnumChatFormatting color = args.length > 2 ? parseColor(args[2]) : game.nextFreeColor();
                Team team = game.addTeam(name, color, Config.startingResources);
                if (team == null) {
                    throw new CommandException("Team '%s' already exists", name);
                }
                send(sender, "Created team " + team.getColoredName());
                break;
            }
            case "remove": {
                requireOp(sender);
                requireArgs(args, 2, "/rts team remove <name>");
                Team team = requireTeam(game, args[1]);
                game.removeTeam(team.getName());
                send(sender, "Removed team " + team.getColoredName());
                break;
            }
            case "faction": {
                requireOp(sender);
                requireArgs(args, 3, "/rts team faction <name> <saradomin|zamorak|bandos>");
                Team team = requireTeam(game, args[1]);
                Faction faction = Faction.byId(args[2]);
                if (faction == null) {
                    throw new CommandException("Factions are saradomin, zamorak and bandos");
                }
                team.setFaction(faction);
                // Buildings take on the new look at once.
                for (Building building : game.getBuildings(team)) {
                    building.setShown("");
                }
                send(sender, "Team " + team.getColoredName() + " now follows " + faction.displayName);
                break;
            }
            case "color": {
                requireOp(sender);
                requireArgs(args, 3, "/rts team color <name> <color>");
                Team team = requireTeam(game, args[1]);
                team.setColor(parseColor(args[2]));
                send(sender, "Team " + team.getColoredName() + " has a new color");
                break;
            }
            case "join": {
                requireArgs(args, 2, "/rts team join <team> [player]");
                Team team = requireTeam(game, args[1]);
                EntityPlayerMP player = targetPlayer(sender, args, 2);
                game.setTeamOf(player.getUniqueID(), player.getCommandSenderName(), team);
                GameWorld.setTeamSpawn(player, game);
                broadcast(player.getCommandSenderName() + " joined team " + team.getColoredName());
                break;
            }
            case "leave": {
                EntityPlayerMP player = targetPlayer(sender, args, 1);
                Team team = game.removePlayer(player.getUniqueID());
                if (team == null) {
                    throw new CommandException("%s is not on a team", player.getCommandSenderName());
                }
                GameWorld.setTeamSpawn(player, game);
                broadcast(player.getCommandSenderName() + " left team " + team.getColoredName());
                break;
            }
            case "auto": {
                requireOp(sender);
                if (args.length > 1 && "all".equalsIgnoreCase(args[1])) {
                    // Everyone online is dealt out afresh.
                    for (Object object : MinecraftServer.getServer()
                        .getConfigurationManager().playerEntityList) {
                        game.removePlayer(((EntityPlayer) object).getUniqueID());
                    }
                }
                int placed = GameManager.autoAssign(game);
                send(
                    sender,
                    placed == 0 ? "Everyone online is on a team already" : "Put " + placed + " players on teams");
                if (placed > 0) {
                    announceTeams(game);
                }
                break;
            }
            case "base": {
                requireOp(sender);
                requireArgs(args, 2, "/rts team base <team> [x z]");
                Team team = requireTeam(game, args[1]);
                int x;
                int z;
                if (args.length >= 4) {
                    x = MathHelper.floor_double(coordinate(sender, args[2], true));
                    z = MathHelper.floor_double(coordinate(sender, args[3], false));
                } else {
                    EntityPlayerMP player = CommandBase.getCommandSenderAsPlayer(sender);
                    x = MathHelper.floor_double(player.posX);
                    z = MathHelper.floor_double(player.posZ);
                }
                if (!game.isInside(x, z)) {
                    throw new CommandException("%d,%d is outside the map", x, z);
                }
                team.setBase(x, z);
                // A new town hall goes up there; the old one's blocks stay where they are.
                Building hall = game.getTownHall(team);
                if (hall != null) {
                    game.removeBuilding(hall);
                }
                send(sender, "Team " + team.getColoredName() + " base is now at " + x + "," + z);
                break;
            }
            default:
                throw new WrongUsageException("/rts team <list|create|remove|color|faction|join|leave|auto|base>");
        }
    }

    static void ally(ICommandSender sender, String[] args, boolean allied) {
        requireOp(sender);
        requireArgs(args, 2, allied ? "/rts ally <team> <team>" : "/rts unally <team> <team>");
        Game game = requireGame();
        Team a = requireTeam(game, args[0]);
        Team b = requireTeam(game, args[1]);
        if (a == b) {
            throw new CommandException("A team cannot ally with itself");
        }
        if (!game.setAllied(a, b, allied)) {
            throw new CommandException(
                allied ? "%s and %s are already allied" : "%s and %s are not allied",
                a.getName(),
                b.getName());
        }
        broadcast(
            a.getColoredName() + EnumChatFormatting.GOLD
                + " and "
                + b.getColoredName()
                + EnumChatFormatting.GOLD
                + (allied ? " are now allies." : " are no longer allies."));
    }

    static void resources(ICommandSender sender, String[] args) {
        Game game = requireGame();
        if (args.length >= 1 && CommandRts.RESOURCE_ACTIONS.contains(args[0].toLowerCase())) {
            requireOp(sender);
            requireArgs(args, 4, "/rts resources <give|take|set> <team> <resource> <amount>");
            Team team = requireTeam(game, args[1]);
            Resource resource = Resource.byId(args[2]);
            if (resource == null) {
                throw new CommandException("Unknown resource '%s', use food, wood or gold", args[2]);
            }
            long amount = parseAmount(args[3]);
            switch (args[0].toLowerCase()) {
                case "give":
                    team.addResource(resource, amount);
                    break;
                case "take":
                    team.addResource(resource, -amount);
                    break;
                default:
                    team.setResource(resource, amount);
                    break;
            }
            send(sender, "Team " + team.getColoredName() + " resources: " + resourceSummary(team));
            return;
        }

        Team team;
        if (args.length >= 1) {
            team = requireTeam(game, args[0]);
        } else if (sender instanceof EntityPlayer) {
            team = game.getTeamOf(((EntityPlayer) sender).getUniqueID());
            if (team == null) {
                throw new CommandException("You are not on a team");
            }
        } else {
            throw new WrongUsageException("/rts resources <team>");
        }
        send(sender, "Team " + team.getColoredName() + " resources: " + resourceSummary(team));
    }

    /** Lists the teams the computer plays, or hands a team to the computer or takes it back. */
    static void ai(ICommandSender sender, String[] args) {
        Game game = requireGame();
        if (args.length == 0) {
            List<String> names = new ArrayList<>();
            for (Team team : game.getTeams()) {
                if (team.isAi()) {
                    names.add(team.getColoredName() + (team.isAiEconomy() ? " (workers only)" : ""));
                }
            }
            send(sender, "AI teams: " + (names.isEmpty() ? "none" : String.join(", ", names)));
            return;
        }
        requireOp(sender);
        Team team = requireTeam(game, args[0]);
        String mode;
        if (args.length < 2) {
            mode = team.isAi() ? "off" : "full";
        } else if ("on".equalsIgnoreCase(args[1]) || "full".equalsIgnoreCase(args[1])) {
            mode = "full";
        } else if ("off".equalsIgnoreCase(args[1])) {
            mode = "off";
        } else if ("economy".equalsIgnoreCase(args[1]) || "workers".equalsIgnoreCase(args[1])) {
            mode = "economy";
        } else {
            throw new WrongUsageException("/rts ai <team> [on|off|economy]");
        }
        TeamCommands.setAi(team, mode, null);
    }

    /** For testing: marks the whole map explored for a team, or every team, or takes that back. */
    static void reveal(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        boolean off = args.length > 0 && "off".equalsIgnoreCase(args[args.length - 1]);
        int named = off ? args.length - 1 : args.length;
        if (named > 1) {
            throw new WrongUsageException("/rts reveal [team|all] [off]");
        }
        List<Team> teams = new ArrayList<>();
        if (named == 0 || "all".equalsIgnoreCase(args[0])) {
            teams.addAll(game.getTeams());
        } else {
            teams.add(requireTeam(game, args[0]));
        }
        for (Team team : teams) {
            team.setRevealed(!off);
        }
        String who = named == 0 || "all".equalsIgnoreCase(args[0]) ? "every team"
            : teams.get(0)
                .getColoredName() + EnumChatFormatting.GOLD;
        broadcast(off ? "The map is no longer revealed to " + who : "The whole map is revealed to " + who);
    }

    static void seeAll(ICommandSender sender, String[] args) {
        // Watching a replay, it lifts the fog for the watcher alone; the game is not theirs to change.
        com.warofthegods.replay.ReplayPlayer replay = com.warofthegods.replay.ReplayPlayer.get();
        if (replay != null && sender instanceof EntityPlayerMP && replay.isWatching((EntityPlayerMP) sender)) {
            boolean seeing = replay.viewOf((EntityPlayerMP) sender) == null;
            boolean want = args.length == 0 ? !seeing : "on".equalsIgnoreCase(args[0]);
            if (want) {
                RtsReplayCommands.view(sender, new String[] { "all" });
            } else if (seeing) {
                RtsReplayCommands.view(sender, new String[0]);
            }
            return;
        }
        requireOp(sender);
        Game game = requireGame();
        boolean on;
        if (args.length == 0) {
            on = !game.isSeeAll();
        } else if ("on".equalsIgnoreCase(args[0])) {
            on = true;
        } else if ("off".equalsIgnoreCase(args[0])) {
            on = false;
        } else {
            throw new WrongUsageException("/rts seeall [on|off]");
        }
        game.setSeeAll(on);
        broadcast(on ? "The fog of war is lifted: everyone sees everything" : "The fog of war is back");
    }

    /** The player named at args[index], or the sender if there is none. Moving someone else needs op. */
    private static EntityPlayerMP targetPlayer(ICommandSender sender, String[] args, int index) {
        if (args.length > index) {
            EntityPlayerMP player = CommandBase.getPlayer(sender, args[index]);
            if (player != sender) {
                requireOp(sender);
            }
            if (!Config.allowSelfJoin) {
                requireOp(sender);
            }
            return player;
        }
        if (!Config.allowSelfJoin) {
            requireOp(sender);
        }
        return CommandBase.getCommandSenderAsPlayer(sender);
    }

    private static EnumChatFormatting parseColor(String name) {
        EnumChatFormatting color = Team.colorByName(name);
        if (color == null) {
            throw new CommandException("Unknown color '%s'", name);
        }
        return color;
    }

    private static long parseAmount(String value) {
        try {
            long amount = Long.parseLong(value);
            if (amount < 0) {
                throw new NumberInvalidException("commands.generic.num.tooSmall", amount, 0);
            }
            return amount;
        } catch (NumberFormatException e) {
            throw new NumberInvalidException("commands.generic.num.invalid", value);
        }
    }
}
