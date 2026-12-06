package com.warofthegods.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;

/** The /rts command: game setup, teams, alliances, resources and units. */
public class CommandRts extends CommandBase {

    /** Section sign color codes; the vanilla stripping helper only exists on the client. */
    private static final Pattern FORMATTING_CODE = Pattern.compile("\u00a7.");
    private static final List<String> SUBCOMMANDS = Arrays.asList(
        "help",
        "info",
        "newgame",
        "quickgame",
        "endgame",
        "deathmatch",
        "spawn",
        "surrender",
        "team",
        "ally",
        "unally",
        "resources",
        "units",
        "buildings",
        "build",
        "wall",
        "bridge",
        "gate",
        "train",
        "damage",
        "upgrade",
        "research",
        "trade",
        "chop",
        "mine",
        "deplete",
        "light",
        "route",
        "explode",
        "finish",
        "ai",
        "reveal",
        "seeall",
        "memory",
        "perf",
        "web",
        "replay",
        "commander",
        "fastforward",
        "as",
        "dumpstate");
    private static final List<String> TEAM_SUBCOMMANDS = Arrays
        .asList("list", "create", "remove", "color", "faction", "join", "leave", "auto", "base");
    static final List<String> UNIT_ACTIONS = Arrays
        .asList("spawn", "move", "attackmove", "march", "attack", "repair", "stop", "stance", "kill");
    static final List<String> RESOURCE_ACTIONS = Arrays.asList("give", "take", "set");

    @Override
    public String getCommandName() {
        return "rts";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/rts <help|info|newgame|quickgame|endgame|deathmatch|spawn|surrender|team|ally|unally|resources|units|buildings|build|wall|bridge|gate|train|damage"
            + "|upgrade|research|trade|chop|mine|finish|ai|reveal|seeall|memory|perf|web|replay|commander|fastforward>";
    }

    /** Everyone may run /rts; subcommands that change the game check for op themselves. */
    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            help(sender);
            return;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (args[0].toLowerCase()) {
            case "help":
                help(sender);
                break;
            case "info":
                RtsGameCommands.info(sender);
                break;
            case "newgame":
            case "lobby":
                RtsGameCommands.lobby(sender, rest);
                break;
            case "quickgame":
                RtsGameCommands.quickGame(sender, rest);
                break;
            case "endgame":
                RtsGameCommands.endGame(sender);
                break;
            case "spawn":
                RtsGameCommands.spawn(sender, rest);
                break;
            case "surrender":
                RtsGameCommands.surrender(sender, rest);
                break;
            case "team":
                RtsTeamCommands.team(sender, rest);
                break;
            case "ally":
                RtsTeamCommands.ally(sender, rest, true);
                break;
            case "unally":
                RtsTeamCommands.ally(sender, rest, false);
                break;
            case "resources":
            case "res":
                RtsTeamCommands.resources(sender, rest);
                break;
            case "units":
                RtsUnitCommands.units(sender, rest);
                break;
            case "buildings":
                RtsBuildingCommands.buildings(sender, rest);
                break;
            case "build":
                RtsBuildingCommands.build(sender, rest);
                break;
            case "train":
                RtsUnitCommands.train(sender, rest);
                break;
            case "damage":
                RtsBuildingCommands.damage(sender, rest);
                break;
            case "upgrade":
                RtsBuildingCommands.upgrade(sender, rest);
                break;
            case "research":
                RtsBuildingCommands.research(sender, rest);
                break;
            case "trade":
                RtsBuildingCommands.trade(sender, rest);
                break;
            case "chop":
                RtsUnitCommands.chop(sender, rest);
                break;
            case "mine":
                RtsUnitCommands.mine(sender, rest);
                break;
            case "deplete":
                RtsUnitCommands.deplete(sender, rest);
                break;
            case "light":
                RtsUnitCommands.light(sender, rest);
                break;
            case "route":
                RtsUnitCommands.route(sender, rest);
                break;
            case "explode":
                RtsBuildingCommands.explode(sender, rest);
                break;
            case "finish":
                RtsBuildingCommands.finish(sender, rest);
                break;
            case "wall":
                RtsBuildingCommands.wall(sender, rest);
                break;
            case "bridge":
                RtsBuildingCommands.bridge(sender, rest);
                break;
            case "gate":
                RtsBuildingCommands.gate(sender, rest);
                break;
            case "ai":
                RtsTeamCommands.ai(sender, rest);
                break;
            case "reveal":
                RtsTeamCommands.reveal(sender, rest);
                break;
            case "seeall":
                RtsTeamCommands.seeAll(sender, rest);
                break;
            case "deathmatch":
            case "infinite":
                RtsGameCommands.deathmatch(sender, rest);
                break;
            case "memory":
                RtsServerCommands.memory(sender);
                break;
            case "perf":
                RtsServerCommands.perf(sender, rest);
                break;
            case "web":
                RtsServerCommands.web(sender, rest);
                break;
            case "replay":
            case "replays":
                RtsReplayCommands.replay(sender, rest);
                break;
            case "commander":
                RtsSimCommands.commander(sender, rest);
                break;
            case "fastforward":
            case "ff":
                RtsSimCommands.fastForward(sender, rest);
                break;
            case "as":
                RtsSimCommands.as(sender, rest);
                break;
            case "dumpstate":
                RtsSimCommands.dumpState(sender, rest);
                break;
            default:
                throw new WrongUsageException(getCommandUsage(sender));
        }
    }

    private void help(ICommandSender sender) {
        send(sender, EnumChatFormatting.GOLD + "War of the Gods commands:");
        send(sender, "/rts info - show the current game");
        send(sender, "/rts newgame [close|start] - open the new game lobby, close it, or start without waiting (op)");
        send(
            sender,
            "/rts quickgame [teams] [mapSize] [seed] [misthalin|forinthry] - start a new game at once, players shuffled"
                + " (op)");
        send(sender, "/rts endgame - end the current game (op)");
        send(sender, "/rts spawn [player] - go to the game map");
        send(sender, "/rts surrender - give up: your team is defeated");
        send(sender, "/rts surrender <team> - make a team give up (op)");
        send(sender, "/rts team list");
        send(sender, "/rts team create <name> [color] (op)");
        send(sender, "/rts team remove <name> (op)");
        send(sender, "/rts team color <name> <color> (op)");
        send(
            sender,
            "/rts team faction <name> <saradomin|zamorak|bandos> - how the team's buildings and units look (op)");
        send(sender, "/rts team join <team> [player]");
        send(sender, "/rts team leave [player]");
        send(sender, "/rts team base <team> [x z] - move a team's base and raise a new town center there (op)");
        send(sender, "/rts ally <team> <team> (op)");
        send(sender, "/rts unally <team> <team> (op)");
        send(sender, "/rts resources [team]");
        send(sender, "/rts resources <give|take|set> <team> <resource> <amount> (op)");
        send(sender, "/rts units [team] - list units");
        send(
            sender,
            "/rts units spawn <team> [count] [warrior|archer|worker] - spawn units for free at the town center (op)");
        send(
            sender,
            "/rts units move <team> <x> <z> [box|line|wedge] - send all of a team's units somewhere in formation (op)");
        send(
            sender,
            "/rts units stance <team> <aggressive|defensive|hold|passive> - set how a team's units fight (op)");
        send(sender, "/rts route <x1> <z1> <x2> <z2> - plan the way a unit would walk between two points (op)");
        send(sender, "/rts units stop <team> - make a team's units stop and guard (op)");
        send(sender, "/rts units kill <team|all> - remove units (op)");
        send(sender, "/rts buildings [team] - list buildings and building sites");
        send(
            sender,
            "/rts build <team> <farm|house|barracks|archery_range|stables|storehouse|armory|tower|town_center"
                + "|white_knights_castle"
                + "|kinshra_fortress> [x z] [rotation] - lay out a site for the team's workers (op)");
        send(
            sender,
            "/rts train <team> <worker|warrior|archer|cavalry|horse|white_knight|black_knight|tradigee|sagittare>"
                + " [count] - queue"
                + " units for free at a building (op)");
        send(sender, "/rts upgrade <building id> - take a town center, and its town, into the next tier at once (op)");
        send(sender, "/rts research <team> <upgrade> - give a team an upgrade at once (op)");
        send(sender, "/rts trade <team> <buy|sell> <food|wood> [lots] - trade at the team's market (op)");
        send(sender, "/rts chop <team> - send a team's idle workers to chop the tree nearest its town center (op)");
        send(
            sender,
            "/rts light <team> [x1 z1 x2 z2] - send a team's idle workers to light up an area, or around their town"
                + " center (op)");
        send(
            sender,
            "/rts explode <building id> - set off a creeper-sized explosion beside a building that hurts no one (op)");
        send(sender, "/rts finish [team] - finish every building site at once (op)");
        send(
            sender,
            "/rts wall <team> <x1> <z1> <x2> <z2> - lay out a wall for free and send the team's idle workers to build"
                + " it (op)");
        send(
            sender,
            "/rts bridge <team> <x1> <z1> <x2> <z2> - lay out a wooden bridge across water for free and send the"
                + " team's idle workers to build it (op)");
        send(sender, "/rts gate <building id> - make a finished wall segment a gate, for free (op)");
        send(sender, "/rts mine <team> - send a team's idle workers to the nearest gold mine (op)");
        send(
            sender,
            "/rts deplete <team> - mine out the gold mine nearest a team's town center at once, so a quarry can go on"
                + " it (op)");
        send(sender, "/rts damage <building id> <amount> - take health off a building; at 0 it is gone (op)");
        send(sender, "/rts ai - list the teams the computer plays");
        send(sender, "/rts ai <team> [on|off|economy] - have the computer play a team, or just its workers (op)");
        send(
            sender,
            "/rts reveal [team|all] [off] - show a team the whole map, as though explored, or black it out again"
                + " (op)");
        send(sender, "/rts seeall [on|off] - lift the fog of war for everyone, so all of the map shows always (op)");
        send(
            sender,
            "/rts deathmatch [on|off] - give every team, the computer's too, infinite resources, or take them away"
                + " (op)");
        send(sender, "/rts web - get a link to the live web map");
        send(sender, "/rts web <player> - send a player a web map link (op)");
        send(sender, "/rts web observer - get a link that views the map without a team (op)");
        send(sender, "/rts replay [list] - list the replays every game is recorded to");
        send(sender, "/rts replay status - where the playing replay is, with its buttons");
        send(sender, "/rts replay info [name] [recount] - sum up a game: who won, units, resources and buildings");
        send(sender, "/rts replay play [name] - watch a replay in game, in a world rebuilt from it (op)");
        send(sender, "/rts replay watch - join the replay that is playing");
        send(sender, "/rts replay <pause|resume|stop> - control the replay");
        send(sender, "/rts replay speed <0.25-16> - play slower or faster");
        send(sender, "/rts replay seek <m:ss|+seconds|-seconds> - skip to a time, or forward or back");
        send(sender, "/rts replay web [name] - get a link that plays a replay on the web map");
        send(sender, "/rts replay record [on|off] - whether games are recorded (op)");
        send(
            sender,
            "/rts fastforward <0.05-100|off|pause|resume|step <seconds>> - run a simulated game faster or slower than real time, or pause and step it (op)");
        send(sender, "/rts commander - list the commanders the server plays");
        send(sender, "/rts as <team> <command> [json] - give a team an order as its player would on the web map (op)");
        send(sender, "/rts dumpstate [file] - write the game's state, as the web map gets it, to a file (op)");
        send(
            sender,
            "/rts commander <team> <spawn [name]|move x z|attack x z|follow|hold|remove> - a commander the server"
                + " plays for a team, and its orders (op)");
    }

    /** Tells everyone who is on which team. */
    static void announceTeams(Game game) {
        for (Team team : game.getTeams()) {
            if (!team.getMembers()
                .isEmpty()) {
                broadcast(
                    "Team " + team.getColoredName()
                        + EnumChatFormatting.GOLD
                        + ": "
                        + String.join(
                            ", ",
                            team.getMembers()
                                .values()));
            }
        }
    }

    /** An x or z coordinate; ~ means relative to the sender's position. */
    static double coordinate(ICommandSender sender, String text, boolean isX) {
        double base = 0;
        if (sender instanceof EntityPlayer) {
            base = isX ? ((EntityPlayer) sender).posX : ((EntityPlayer) sender).posZ;
        }
        return func_110666_a(sender, base, text);
    }

    /** One line with every team's unit count. */
    static void unitSummary(ICommandSender sender, Game game) {
        if (game.getTeams()
            .isEmpty()) {
            return;
        }
        StringBuilder line = new StringBuilder("Units:");
        boolean first = true;
        for (Team team : game.getTeams()) {
            line.append(first ? " " : ", ")
                .append(team.getColoredName())
                .append(" ")
                .append(game.countUnits(team));
            first = false;
        }
        send(sender, line.toString());
    }

    static void teamList(ICommandSender sender) {
        Game game = requireGame();
        if (game.getTeams()
            .isEmpty()) {
            send(sender, "Teams: none");
            return;
        }
        for (Team team : game.getTeams()) {
            List<String> names = new ArrayList<>(
                team.getMembers()
                    .values());
            Collections.sort(names);
            send(
                sender,
                "Team " + team.getColoredName()
                    + (team.isAiEconomy() ? " (AI workers)" : team.isAi() ? " (AI)" : "")
                    + " ["
                    + resourceSummary(team)
                    + "] members: "
                    + (names.isEmpty() ? "none" : String.join(", ", names)));
        }
    }

    static String resourceSummary(Team team) {
        StringBuilder summary = new StringBuilder();
        for (Resource resource : Resource.values()) {
            if (summary.length() > 0) {
                summary.append(", ");
            }
            summary.append(resource.color)
                .append(resource.displayName)
                .append(" ")
                .append(team.getResource(resource))
                .append(EnumChatFormatting.RESET);
        }
        return summary.toString();
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return getListOfStringsFromIterableMatchingLastWord(args, SUBCOMMANDS);
        }
        Game game = GameManager.getGame();
        List<String> teams = new ArrayList<>();
        if (game != null) {
            for (Team team : game.getTeams()) {
                teams.add(team.getName());
            }
        }
        List<String> colors = new ArrayList<>();
        for (EnumChatFormatting color : Team.COLORS) {
            colors.add(
                color.name()
                    .toLowerCase());
        }
        List<String> resources = new ArrayList<>();
        for (Resource resource : Resource.values()) {
            resources.add(resource.id);
        }
        String[] players = MinecraftServer.getServer()
            .getAllUsernames();

        switch (args[0].toLowerCase()) {
            case "spawn":
                return args.length == 2 ? getListOfStringsMatchingLastWord(args, players) : null;
            case "replay":
                if (args.length == 2) {
                    return getListOfStringsFromIterableMatchingLastWord(args, RtsReplayCommands.ACTIONS);
                }
                if (args.length == 3 && Arrays.asList("info", "play", "web")
                    .contains(args[1].toLowerCase())) {
                    return getListOfStringsFromIterableMatchingLastWord(args, RtsReplayCommands.names());
                }
                return null;
            case "web": {
                if (args.length != 2) {
                    return null;
                }
                List<String> options = new ArrayList<>(Arrays.asList(players));
                options.add("observer");
                return getListOfStringsFromIterableMatchingLastWord(args, options);
            }
            case "team":
                if (args.length == 2) {
                    return getListOfStringsFromIterableMatchingLastWord(args, TEAM_SUBCOMMANDS);
                }
                String action = args[1].toLowerCase();
                if (args.length == 3 && !action.equals("create") && !action.equals("list")) {
                    return action.equals("leave") ? getListOfStringsMatchingLastWord(args, players)
                        : getListOfStringsFromIterableMatchingLastWord(args, teams);
                }
                if (args.length == 4 && (action.equals("create") || action.equals("color"))) {
                    return getListOfStringsFromIterableMatchingLastWord(args, colors);
                }
                if (args.length == 4 && action.equals("join")) {
                    return getListOfStringsMatchingLastWord(args, players);
                }
                return null;
            case "units":
                if (args.length == 2) {
                    List<String> options = new ArrayList<>(UNIT_ACTIONS);
                    options.addAll(teams);
                    return getListOfStringsFromIterableMatchingLastWord(args, options);
                }
                if (args.length == 3 && UNIT_ACTIONS.contains(args[1].toLowerCase())) {
                    if (args[1].equalsIgnoreCase("kill")) {
                        teams.add("all");
                    }
                    return getListOfStringsFromIterableMatchingLastWord(args, teams);
                }
                return null;
            case "newgame":
            case "lobby":
                return args.length == 2 ? getListOfStringsMatchingLastWord(args, "open", "close", "start") : null;
            case "ai":
                if (args.length == 2) {
                    return getListOfStringsFromIterableMatchingLastWord(args, teams);
                }
                return args.length == 3 ? getListOfStringsMatchingLastWord(args, "on", "off", "economy") : null;
            case "reveal":
                if (args.length == 2) {
                    List<String> options = new ArrayList<>(teams);
                    options.add("all");
                    options.add("off");
                    return getListOfStringsFromIterableMatchingLastWord(args, options);
                }
                return args.length == 3 ? getListOfStringsMatchingLastWord(args, "off") : null;
            case "seeall":
            case "deathmatch":
            case "infinite":
                return args.length == 2 ? getListOfStringsMatchingLastWord(args, "on", "off") : null;
            case "ally":
            case "unally":
                return args.length <= 3 ? getListOfStringsFromIterableMatchingLastWord(args, teams) : null;
            case "resources":
            case "res":
                if (args.length == 2) {
                    List<String> options = new ArrayList<>(RESOURCE_ACTIONS);
                    options.addAll(teams);
                    return getListOfStringsFromIterableMatchingLastWord(args, options);
                }
                if (args.length == 3) {
                    return getListOfStringsFromIterableMatchingLastWord(args, teams);
                }
                if (args.length == 4) {
                    return getListOfStringsFromIterableMatchingLastWord(args, resources);
                }
                return null;
            default:
                return null;
        }
    }

    static Game requireGame() {
        Game game = GameManager.getGame();
        if (game == null) {
            throw new CommandException("No game is running. An op can start one with /rts newgame or /rts quickgame");
        }
        return game;
    }

    static Team requireTeam(Game game, String name) {
        Team team = game.getTeam(name);
        if (team == null) {
            throw new CommandException("Unknown team '%s'", name);
        }
        return team;
    }

    static void requireOp(ICommandSender sender) {
        if (!isOp(sender)) {
            throw new CommandException("Only ops can do that");
        }
    }

    private static boolean isOp(ICommandSender sender) {
        return sender.canCommandSenderUseCommand(2, "rts");
    }

    static void requireArgs(String[] args, int count, String usage) {
        if (args.length < count) {
            throw new WrongUsageException(usage);
        }
    }

    /** Sends a message, without color codes for the server console so its log stays readable. */
    static void send(ICommandSender sender, String message) {
        String text = sender instanceof EntityPlayer ? message : stripFormatting(message);
        sender.addChatMessage(new ChatComponentText(text));
    }

    private static String stripFormatting(String message) {
        return FORMATTING_CODE.matcher(message)
            .replaceAll("");
    }

    /** Tells every player and the server console. */
    public static void broadcast(String message) {
        MinecraftServer server = MinecraftServer.getServer();
        String text = EnumChatFormatting.GOLD + message;
        for (Object player : server.getConfigurationManager().playerEntityList) {
            ((EntityPlayer) player).addChatMessage(new ChatComponentText(text));
        }
        send(server, text);
    }
}
