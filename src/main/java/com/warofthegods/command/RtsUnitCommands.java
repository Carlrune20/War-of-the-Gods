package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.coordinate;
import static com.warofthegods.command.CommandRts.requireArgs;
import static com.warofthegods.command.CommandRts.requireGame;
import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.requireTeam;
import static com.warofthegods.command.CommandRts.send;
import static com.warofthegods.command.CommandRts.unitSummary;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import com.warofthegods.building.Buildings;
import com.warofthegods.building.Training;
import com.warofthegods.game.Building;
import com.warofthegods.game.Game;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Team;
import com.warofthegods.game.Tree;
import com.warofthegods.game.UnitKind;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Routes;
import com.warofthegods.unit.Torches;
import com.warofthegods.unit.Trees;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

/**
 * /rts units, train, chop, mine, deplete, light and route: spawning, ordering and training units, and their work.
 */
final class RtsUnitCommands {

    private RtsUnitCommands() {}

    /** Units /rts units spawn makes at most at once. */
    private static final int MAX_SPAWN = 50;

    static void units(ICommandSender sender, String[] args) {
        Game game = requireGame();
        String action = args.length > 0 ? args[0].toLowerCase() : "";
        if (!CommandRts.UNIT_ACTIONS.contains(action)) {
            Team own = sender instanceof EntityPlayer ? game.getTeamOf(((EntityPlayer) sender).getUniqueID()) : null;
            if (args.length > 0) {
                unitList(sender, game, requireTeam(game, args[0]));
            } else if (own != null) {
                unitList(sender, game, own);
            } else {
                unitSummary(sender, game);
            }
            return;
        }
        requireOp(sender);
        switch (action) {
            case "spawn": {
                requireArgs(args, 2, "/rts units spawn <team> [count] [warrior|archer|worker]");
                Team team = requireTeam(game, args[1]);
                int count = args.length > 2 ? CommandBase.parseIntBounded(sender, args[2], 1, MAX_SPAWN) : 1;
                UnitKind kind = args.length > 3 ? requireKind(args[3]) : UnitKind.SOLDIER;
                if (kind.isAnimal()) {
                    throw new CommandException("A horse is no unit; train one at the stables");
                }
                List<EntityUnit> spawned = Units.get()
                    .spawn(game, team, kind, count);
                if (spawned.isEmpty()) {
                    throw new CommandException(
                        "Team %s has the most units it can have (%d)",
                        team.getName(),
                        game.getUnitsPerTeam());
                }
                EntityUnit first = spawned.get(0);
                send(
                    sender,
                    "Spawned " + spawned.size()
                        + " units for "
                        + team.getColoredName()
                        + " at "
                        + MathHelper.floor_double(first.posX)
                        + ","
                        + MathHelper.floor_double(first.posZ));
                break;
            }
            case "move": {
                requireArgs(args, 4, "/rts units move <team> <x> <z> [box|line|wedge]");
                Team team = requireTeam(game, args[1]);
                double x = coordinate(sender, args[2], true);
                double z = coordinate(sender, args[3], false);
                Units.Formation formation = args.length > 4 ? Units.Formation.byId(args[4]) : Units.Formation.BOX;
                if (formation == null) {
                    throw new CommandException("Unknown formation '%s': box, line or wedge", args[4]);
                }
                List<EntityUnit> units = requireUnits(team);
                Units.get()
                    .orderMove(units, x, z, formation);
                send(
                    sender,
                    "Sent " + units.size()
                        + " units of "
                        + team.getColoredName()
                        + " to "
                        + MathHelper.floor_double(x)
                        + ","
                        + MathHelper.floor_double(z));
                break;
            }
            case "attackmove": {
                requireArgs(args, 4, "/rts units attackmove <team> <x> <z> [box|line|wedge]");
                Team team = requireTeam(game, args[1]);
                double x = coordinate(sender, args[2], true);
                double z = coordinate(sender, args[3], false);
                Units.Formation formation = args.length > 4 ? Units.Formation.byId(args[4]) : Units.Formation.BOX;
                if (formation == null) {
                    throw new CommandException("Unknown formation '%s': box, line or wedge", args[4]);
                }
                List<EntityUnit> units = requireUnits(team);
                Units.get()
                    .orderAttackMove(units, x, z, formation);
                send(
                    sender,
                    "Sent " + units.size()
                        + " units of "
                        + team.getColoredName()
                        + " on an attack move to "
                        + MathHelper.floor_double(x)
                        + ","
                        + MathHelper.floor_double(z));
                break;
            }
            case "march": {
                requireArgs(args, 4, "/rts units march <team> <x> <z> [box|line|wedge]");
                Team team = requireTeam(game, args[1]);
                double x = coordinate(sender, args[2], true);
                double z = coordinate(sender, args[3], false);
                Units.Formation formation = args.length > 4 ? Units.Formation.byId(args[4]) : Units.Formation.BOX;
                if (formation == null) {
                    throw new CommandException("Unknown formation '%s': box, line or wedge", args[4]);
                }
                List<EntityUnit> units = requireUnits(team);
                Units.get()
                    .orderMarch(units, x, z, formation, true);
                send(
                    sender,
                    "Sent " + units.size()
                        + " units of "
                        + team.getColoredName()
                        + " marching in formation to "
                        + MathHelper.floor_double(x)
                        + ","
                        + MathHelper.floor_double(z));
                break;
            }
            case "attack": {
                requireArgs(args, 3, "/rts units attack <team> <enemy team>");
                Team team = requireTeam(game, args[1]);
                Team enemy = requireTeam(game, args[2]);
                List<EntityUnit> fighters = new ArrayList<>(requireUnits(team));
                fighters.removeIf(EntityUnit::isWorker);
                List<EntityLivingBase> targets = new ArrayList<>(
                    Units.get()
                        .getUnits(enemy));
                if (fighters.isEmpty() || targets.isEmpty()) {
                    throw new CommandException("There is no one to fight");
                }
                Units.get()
                    .orderAttackAll(fighters, targets, false);
                send(
                    sender,
                    "Sent " + fighters.size()
                        + " units of "
                        + team.getColoredName()
                        + " at "
                        + targets.size()
                        + " units of "
                        + enemy.getColoredName());
                break;
            }
            case "repair": {
                requireArgs(args, 3, "/rts units repair <team> <building id>");
                Team team = requireTeam(game, args[1]);
                Building building = game.getBuilding(CommandBase.parseInt(sender, args[2]));
                if (building == null || !building.team.equals(team.getId()) || !building.isDamaged()) {
                    throw new CommandException("Team %s has no damaged building #%s", team.getName(), args[2]);
                }
                List<EntityUnit> workers = new ArrayList<>();
                for (EntityUnit unit : requireUnits(team)) {
                    if (unit.canRaise(building.type)
                        && (building.type.raisedByWizards() || unit.getOrder() == EntityUnit.Order.IDLE)) {
                        workers.add(unit);
                    }
                }
                if (workers.isEmpty()) {
                    throw new CommandException("Team %s has no idle workers", team.getName());
                }
                Units.get()
                    .orderBuild(workers, building);
                send(
                    sender,
                    "Sent " + workers
                        .size() + " workers of " + team.getColoredName() + " to repair " + building.describe(game));
                break;
            }
            case "stance": {
                requireArgs(args, 3, "/rts units stance <team> <aggressive|defensive|hold|passive>");
                Team team = requireTeam(game, args[1]);
                EntityUnit.Stance stance = EntityUnit.Stance.byId(args[2]);
                if (stance == null) {
                    throw new CommandException("Unknown stance '%s': aggressive, defensive, hold or passive", args[2]);
                }
                List<EntityUnit> units = requireUnits(team);
                Units.get()
                    .orderStance(units, stance);
                send(
                    sender,
                    "Set " + units
                        .size() + " units of " + team.getColoredName() + " to " + stance.displayName.toLowerCase());
                break;
            }
            case "stop": {
                requireArgs(args, 2, "/rts units stop <team>");
                Team team = requireTeam(game, args[1]);
                List<EntityUnit> units = requireUnits(team);
                Units.get()
                    .orderStop(units);
                send(sender, "Stopped " + units.size() + " units of " + team.getColoredName());
                break;
            }
            default: {
                requireArgs(args, 2, "/rts units kill <team|all>");
                List<EntityUnit> units;
                if (args[1].equalsIgnoreCase("all")) {
                    units = new ArrayList<>(
                        Units.get()
                            .getLoaded());
                } else {
                    units = Units.get()
                        .getUnits(requireTeam(game, args[1]));
                }
                Units.get()
                    .kill(units);
                send(sender, "Removed " + units.size() + " units");
                break;
            }
        }
    }

    static void train(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 2, "/rts train <team> <unit> [count]");
        Team team = requireTeam(game, args[0]);
        UnitKind kind = requireKind(args[1]);
        int count = args.length > 2 ? CommandBase.parseIntBounded(sender, args[2], 1, Buildings.MAX_QUEUE) : 1;
        if (game.heroRoom(team, kind) <= 0) {
            throw new CommandException("Team %s already has %s", team.getName(), kind.displayName);
        }
        count = Math.min(count, game.heroRoom(team, kind));
        // At the building that trains it fastest, such as a lesser demon at a stone circle rather than a temple.
        Building at = null;
        for (Building building : game.getBuildings(team)) {
            if (building.type.trainsFor(team.getFaction())
                .contains(kind) && building.isComplete()
                && (at == null || kind.trainTicks(building.type) < kind.trainTicks(at.type))) {
                at = building;
            }
        }
        if (at != null) {
            if (!kind.isAnimal()) {
                count = Math.min(count, Training.room(game, team));
            }
            for (int i = 0; i < count; i++) {
                at.enqueue(kind);
            }
            send(sender, "Queued " + count + " " + kind.plural() + " at " + at.describe(game));
            return;
        }
        throw new CommandException(
            "Team %s has no building that trains %ss",
            team.getName(),
            kind.displayName.toLowerCase());
    }

    static void chop(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts chop <team>");
        Team team = requireTeam(game, args[0]);
        Building hall = game.getTownHall(team);
        if (hall == null) {
            throw new CommandException("Team %s has no town center", team.getName());
        }
        WorldServer world = GameWorld.getWorld();
        int[] tree = Trees.nearest(world, game, hall.getCenterX(), hall.getCenterZ(), 48);
        if (tree == null) {
            throw new CommandException("Found no tree near the town center of %s", team.getName());
        }
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.isWorker() && unit.getOrder() == EntityUnit.Order.IDLE) {
                idle.add(unit);
            }
        }
        int sent = Units.get()
            .orderChop(idle, tree[0], tree[1], tree[2]);
        Tree tracked = Trees.track(world, game, tree[0], tree[1], tree[2]);
        send(
            sender,
            "Sent " + sent
                + " workers of "
                + team.getColoredName()
                + " to chop the tree at "
                + tree[0]
                + ","
                + tree[1]
                + ","
                + tree[2]
                + " with "
                + tracked.getWood()
                + " wood");
    }

    /** Sends a team's idle workers to the gold mine nearest its town center that still has gold. */
    static void mine(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts mine <team>");
        Team team = requireTeam(game, args[0]);
        Building hall = game.getTownHall(team);
        if (hall == null) {
            throw new CommandException("Team %s has no town center", team.getName());
        }
        GoldMine mine = Units.nearestMine(game, hall.getCenterX(), hall.getCenterZ(), Double.MAX_VALUE);
        if (mine == null) {
            throw new CommandException("There is no gold mine with gold left");
        }
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.isWorker() && unit.getOrder() == EntityUnit.Order.IDLE) {
                idle.add(unit);
            }
        }
        int sent = Units.get()
            .orderMine(idle, mine);
        send(
            sender,
            "Sent " + sent
                + " workers of "
                + team.getColoredName()
                + " to the gold mine at "
                + (int) mine.getCenterX()
                + ","
                + (int) mine.getCenterZ()
                + " with "
                + mine.getGold()
                + " gold");
    }

    /** Mines out the gold mine nearest a team's town center that still has gold, at once. */
    static void deplete(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts deplete <team>");
        Team team = requireTeam(game, args[0]);
        Building hall = game.getTownHall(team);
        if (hall == null) {
            throw new CommandException("Team %s has no town center", team.getName());
        }
        GoldMine mine = Units.nearestMine(game, hall.getCenterX(), hall.getCenterZ(), Double.MAX_VALUE);
        if (mine == null) {
            throw new CommandException("There is no gold mine with gold left");
        }
        game.mine(mine, mine.getGold());
        Buildings.get()
            .features()
            .deplete(GameWorld.getWorld(), game, mine);
        send(
            sender,
            "Mined out the " + mine.getName()
                .toLowerCase() + " at " + (int) mine.getCenterX() + "," + (int) mine.getCenterZ());
    }

    static void light(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts light <team> [x1 z1 x2 z2]");
        Team team = requireTeam(game, args[0]);
        int x1;
        int z1;
        int x2;
        int z2;
        if (args.length >= 5) {
            x1 = MathHelper.floor_double(coordinate(sender, args[1], true));
            z1 = MathHelper.floor_double(coordinate(sender, args[2], false));
            x2 = MathHelper.floor_double(coordinate(sender, args[3], true));
            z2 = MathHelper.floor_double(coordinate(sender, args[4], false));
        } else {
            Building hall = game.getTownHall(team);
            if (hall == null) {
                throw new CommandException("Team %s has no town center", team.getName());
            }
            x1 = hall.minX - 12;
            z1 = hall.minZ - 12;
            x2 = hall.getMaxX() + 12;
            z2 = hall.getMaxZ() + 12;
        }
        List<int[]> spots = Torches.plan(GameWorld.getWorld(), game, x1, z1, x2, z2);
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.isWorker() && unit.getOrder() == EntityUnit.Order.IDLE) {
                idle.add(unit);
            }
        }
        int sent = Units.get()
            .orderLight(idle, spots);
        send(
            sender,
            "Sent " + sent + " workers of " + team.getColoredName() + " to put up " + spots.size() + " torches");
    }

    static void route(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 4, "/rts route <x1> <z1> <x2> <z2>");
        int x1 = MathHelper.floor_double(coordinate(sender, args[0], true));
        int z1 = MathHelper.floor_double(coordinate(sender, args[1], false));
        int x2 = MathHelper.floor_double(coordinate(sender, args[2], true));
        int z2 = MathHelper.floor_double(coordinate(sender, args[3], false));
        List<double[]> route = Routes.find(GameWorld.getWorld(), game, x1 + 0.5, z1 + 0.5, x2 + 0.5, z2 + 0.5);
        if (route == null) {
            send(sender, "Found no way from " + x1 + "," + z1 + " to " + x2 + "," + z2);
            return;
        }
        StringBuilder points = new StringBuilder();
        for (double[] point : route) {
            points.append(' ')
                .append((int) Math.floor(point[0]))
                .append(',')
                .append((int) Math.floor(point[1]));
        }
        send(
            sender,
            "Route from " + x1 + "," + z1 + " to " + x2 + "," + z2 + ": " + route.size() + " waypoints:" + points);
    }

    private static void unitList(ICommandSender sender, Game game, Team team) {
        List<EntityUnit> units = Units.get()
            .getUnits(team);
        units.sort((a, b) -> Integer.compare(a.getNumber(), b.getNumber()));
        send(
            sender,
            "Team " + team.getColoredName()
                + " has "
                + game.countUnits(team)
                + " units, room for "
                + game.getPopulationCap(team));
        for (EntityUnit unit : units) {
            send(
                sender,
                unit.getLabel() + " at "
                    + MathHelper.floor_double(unit.posX)
                    + ","
                    + MathHelper.floor_double(unit.posY)
                    + ","
                    + MathHelper.floor_double(unit.posZ)
                    + " "
                    + unit.getOrder()
                        .name()
                        .toLowerCase()
                    + unitActivity(unit)
                    + (unit.isWorker() ? "" : ", " + unit.getStance().id));
        }
    }

    private static UnitKind requireKind(String text) {
        UnitKind kind = UnitKind.byId(text);
        if (kind == null) {
            throw new CommandException(
                "Unknown unit kind %s; use warrior, archer, worker, cavalry, horse, white_knight, black_knight, tradigee"
                    + " or sagittare",
                text);
        }
        return kind;
    }

    private static String unitActivity(EntityUnit unit) {
        if (!unit.isWorker()) {
            int queued = unit.getQueuedAttacks();
            return (unit.isAttackMoving() ? " (attack move)" : "")
                + (queued > 0 ? " (" + queued + " more to attack)" : "");
        }
        String queued = unit.getQueuedBuilds() > 0 ? " (" + unit.getQueuedBuilds() + " more queued)" : "";
        String carrying = unit.getCarried() > 0 ? " carrying " + unit.getCarried() : "";
        if (unit.isDelivering()) {
            return " (delivering" + carrying + ")" + queued;
        }
        if (unit.isBuildingAt(unit.getBuildingId())) {
            return " (building)" + queued;
        }
        if (unit.isWorkingAt(unit.getBuildingId())) {
            return " (working" + carrying + ")" + queued;
        }
        return (carrying.isEmpty() ? "" : " (" + carrying.trim() + ")") + queued;
    }

    private static List<EntityUnit> requireUnits(Team team) {
        List<EntityUnit> units = Units.get()
            .getUnits(team);
        if (units.isEmpty()) {
            throw new CommandException("Team %s has no units on loaded ground", team.getName());
        }
        return units;
    }
}
