package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.coordinate;
import static com.warofthegods.command.CommandRts.requireArgs;
import static com.warofthegods.command.CommandRts.requireGame;
import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.requireTeam;
import static com.warofthegods.command.CommandRts.send;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.building.BridgePlanner;
import com.warofthegods.building.Buildings;
import com.warofthegods.building.Harvests;
import com.warofthegods.building.Research;
import com.warofthegods.building.Walls;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Market;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;
import com.warofthegods.game.Upgrade;
import com.warofthegods.game.WallLine;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

/**
 * /rts buildings, build, damage, upgrade, research, trade, explode, finish, wall, bridge and gate: buildings and what
 * goes on in them.
 */
final class RtsBuildingCommands {

    private RtsBuildingCommands() {}

    static void buildings(ICommandSender sender, String[] args) {
        Game game = requireGame();
        Team only = args.length > 0 ? requireTeam(game, args[0]) : null;
        int count = 0;
        for (Building building : game.getBuildings()) {
            if (only != null && !building.team.equals(only.getId())) {
                continue;
            }
            count++;
            StringBuilder line = new StringBuilder(building.describe(game));
            if (!building.getQueue()
                .isEmpty()) {
                line.append(", training ")
                    .append(
                        building.getQueue()
                            .size());
            }
            line.append(", health ")
                .append(building.getHealth())
                .append("/")
                .append(building.getMaxHealth());
            if (!building.isComplete()) {
                line.append(", ")
                    .append((int) Math.floor(building.getBuildProgress() * 100))
                    .append("% built by ")
                    .append(Buildings.countBuilders(building))
                    .append(" workers");
            }
            if (building.type.isWorkplace() && building.isComplete()) {
                line.append(", ")
                    .append(Harvests.countWorkers(building))
                    .append(" working");
            }
            send(sender, line.toString());
        }
        if (count == 0) {
            send(sender, "Buildings: none");
        }
    }

    /**
     * Lays out a building site for a team, for free, and sends its workers that have nothing to do. Without x and z
     * it finds a spot near the team's town hall.
     */
    static void build(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 2, "/rts build <team> <type> [x z] [rotation]");
        Team team = requireTeam(game, args[0]);
        BuildingType type = BuildingType.byId(args[1]);
        if (type == null || !type.buildable) {
            throw new CommandException(
                "Workers can build a farm, quarry, house, barracks, archery range, stables, storehouse, armory, tower,"
                    + " town center, White Knights' castle or Kinshra fortress");
        }
        if (type.shunnedBy(team.getFaction())) {
            throw new CommandException(
                "%s's teams build no %s",
                team.getFaction().displayName,
                type.displayName.toLowerCase());
        }
        if (!type.buildableBy(team.getFaction())) {
            throw new CommandException("Only %s's teams can build a %s", type.faction().displayName, type.displayName);
        }
        if (type == BuildingType.WALL) {
            throw new CommandException("Lay a wall out with /rts wall <team> <x1> <z1> <x2> <z2>");
        }
        if (type == BuildingType.BRIDGE) {
            throw new CommandException("Lay a bridge out with /rts bridge <team> <x1> <z1> <x2> <z2>");
        }
        WorldServer world = GameWorld.getWorld();
        Buildings.Plan plan;
        if (args.length >= 4) {
            int x = MathHelper.floor_double(coordinate(sender, args[2], true));
            int z = MathHelper.floor_double(coordinate(sender, args[3], false));
            int rotation = args.length > 4 ? CommandBase.parseIntBounded(sender, args[4], 0, 3) : 0;
            plan = Buildings.get()
                .plan(game, world, type, x, z, rotation, team.getFaction());
            if (plan.problem != null) {
                throw new CommandException(plan.problem);
            }
        } else {
            plan = Buildings.get()
                .findSpot(game, world, team, type);
            if (plan == null) {
                throw new CommandException(
                    type == BuildingType.TOWN_HALL ? "There is no settlement left to build on"
                        : type == BuildingType.QUARRY ? "There is no mined out gold mine to dig a quarry into"
                            : "Found no room for a " + type.displayName.toLowerCase() + " near the town hall");
            }
        }
        Building site = Buildings.get()
            .startSite(game, team, plan);
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            // Dark wizards stand guard rather than idle, and any of them may go raise a stone circle.
            if (unit.canRaise(type) && (type.raisedByWizards() || unit.getOrder() == EntityUnit.Order.IDLE)) {
                idle.add(unit);
            }
        }
        int sent = Units.get()
            .orderBuild(idle, site);
        send(
            sender,
            "Laid out " + site.describe(
                game) + ", " + sent + (type.raisedByWizards() ? " dark wizards" : " workers") + " on the way");
    }

    static void damage(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 2, "/rts damage <building id> <amount>");
        Building building = game.getBuilding(CommandBase.parseIntBounded(sender, args[0], 1, Integer.MAX_VALUE));
        if (building == null) {
            throw new CommandException("There is no building #%s", args[0]);
        }
        int amount = CommandBase.parseIntBounded(sender, args[1], 1, Integer.MAX_VALUE);
        String name = building.describe(game);
        Buildings.get()
            .damage(building, amount, sender.getCommandSenderName() + " used /rts damage");
        send(
            sender,
            game.getBuilding(building.id) == null ? "Destroyed " + name
                : name + " has " + building.getHealth() + "/" + building.getMaxHealth() + " health");
    }

    static void upgrade(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts upgrade <building id>");
        Building building = game.getBuilding(CommandBase.parseIntBounded(sender, args[0], 1, Integer.MAX_VALUE));
        if (building == null) {
            throw new CommandException("There is no building #%s", args[0]);
        }
        if (building.type != BuildingType.TOWN_HALL) {
            throw new CommandException(
                "Only town centers go up a level; the other buildings follow their town into each new tier");
        }
        Team owner = game.getTeam(building.team);
        if (!building.isComplete() || owner == null || game.getAge(owner) >= building.type.levels) {
            throw new CommandException("%s cannot go up a level", building.describe(game));
        }
        building.cancelResearch();
        Research.advanceAge(game, building);
        send(sender, "Upgraded " + building.describe(game));
    }

    static void research(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 2, "/rts research <team> <upgrade>");
        Team team = requireTeam(game, args[0]);
        Upgrade upgrade = Upgrade.byId(args[1]);
        if (upgrade == null) {
            StringBuilder ids = new StringBuilder();
            for (Upgrade each : Upgrade.values()) {
                ids.append(ids.length() > 0 ? ", " : "")
                    .append(each.id);
            }
            throw new CommandException("Upgrades are %s", ids.toString());
        }
        Map<Building, Integer> before = new HashMap<>();
        for (Building building : game.getBuildings(team)) {
            before.put(building, building.getMaxHealth());
        }
        team.addUpgrade(upgrade);
        for (Map.Entry<Building, Integer> entry : before.entrySet()) {
            entry.getKey()
                .addMaxHealth(entry.getValue());
        }
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            unit.applyUpgrades(team);
        }
        send(sender, "Team " + team.getColoredName() + " has " + upgrade.displayName.toLowerCase());
    }

    /** Trades lots of food or wood for gold at a team's finished market, as its players would. */
    static void trade(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 3, "/rts trade <team> <buy|sell> <food|wood> [lots]");
        Team team = requireTeam(game, args[0]);
        boolean buy = "buy".equalsIgnoreCase(args[1]);
        if (!buy && !"sell".equalsIgnoreCase(args[1])) {
            throw new CommandException("/rts trade <team> <buy|sell> <food|wood> [lots]");
        }
        Resource good = Resource.byId(args[2]);
        if (good == null || !Market.trades(good)) {
            throw new CommandException("A market trades food and wood for gold");
        }
        int lots = args.length > 3 ? CommandBase.parseIntBounded(sender, args[3], 1, 100) : 1;
        boolean market = false;
        for (Building building : game.getBuildings(team)) {
            market |= building.type.trades() && building.isComplete();
        }
        if (!market) {
            throw new CommandException("Team %s has no finished market", team.getName());
        }
        long goldBefore = team.getResource(Resource.GOLD);
        int traded = 0;
        while (traded < lots && (buy ? team.buyFromMarket(good) : team.sellToMarket(good))) {
            traded++;
        }
        send(
            sender,
            "Team " + team.getColoredName()
                + (buy ? " bought " : " sold ")
                + (long) traded * Config.marketLot
                + " "
                + good.id
                + " for "
                + Math.abs(team.getResource(Resource.GOLD) - goldBefore)
                + " gold; "
                + good.id
                + " now costs "
                + team.marketBuyCost(good)
                + " gold and sells for "
                + team.marketSellGain(good));
    }

    /**
     * Sets off an explosion as big as a creeper's two blocks off a building's side, then tells how much health it
     * lost and how many of its blocks broke, which should be none.
     */
    static void explode(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts explode <building id>");
        Building building = game.getBuilding(CommandBase.parseIntBounded(sender, args[0], 1, Integer.MAX_VALUE));
        if (building == null) {
            throw new CommandException("There is no building #%s", args[0]);
        }
        WorldServer world = GameWorld.getWorld();
        int before = solidBlocks(world, building);
        int health = building.getHealth();
        String name = building.describe(game);
        Buildings.get()
            .explodeHarmlessly(world, building.minX - 2.5, building.groundY + 1.5, building.getCenterZ(), 3);
        int broken = before - solidBlocks(world, building);
        send(
            sender,
            game.getBuilding(building.id) == null ? "The explosion destroyed " + name
                : "The explosion took " + (health - building.getHealth())
                    + " health off "
                    + name
                    + " and broke "
                    + broken
                    + " of its blocks");
    }

    static void finish(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        Team only = args.length > 0 ? requireTeam(game, args[0]) : null;
        int count = 0;
        for (Building building : new ArrayList<>(game.getBuildings())) {
            if (!building.isComplete() && (only == null || building.team.equals(only.getId()))) {
                Buildings.get()
                    .raise(GameWorld.getWorld(), building);
                count++;
            }
        }
        send(sender, "Finished " + count + " building sites");
    }

    /** Lays out a wall for a team, for free, and sends its workers that have nothing to do to build it. */
    static void wall(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 5, "/rts wall <team> <x1> <z1> <x2> <z2>");
        Team team = requireTeam(game, args[0]);
        int x1 = MathHelper.floor_double(coordinate(sender, args[1], true));
        int z1 = MathHelper.floor_double(coordinate(sender, args[2], false));
        int x2 = MathHelper.floor_double(coordinate(sender, args[3], true));
        int z2 = MathHelper.floor_double(coordinate(sender, args[4], false));
        Walls.WallPlan plan = Buildings.get()
            .walls()
            .planWall(game, GameWorld.getWorld(), team, x1, z1, x2, z2);
        if (plan.problem != null) {
            throw new CommandException(plan.problem);
        }
        List<Building> sites = Buildings.get()
            .walls()
            .startWall(game, team, plan);
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.isWorker() && unit.getOrder() == EntityUnit.Order.IDLE) {
                idle.add(unit);
            }
        }
        // Sent to the first piece, they go on along the rest of the wall.
        Units.get()
            .orderBuild(idle, sites.get(0), false);
        int posts = 0;
        int shortOnes = 0;
        for (Building site : sites) {
            if (site.type == BuildingType.WALL_POST) {
                posts++;
            }
            if (site.sizeX < WallLine.SIZE || site.sizeZ < WallLine.SIZE) {
                shortOnes++;
            }
        }
        send(
            sender,
            "Laid out a wall of " + sites.size()
                + " pieces for "
                + team.getColoredName()
                + ", "
                + posts
                + " of them posts"
                + (shortOnes > 0 ? " and " + shortOnes + " short" : "")
                + ", from #"
                + sites.get(0).id
                + " to #"
                + sites.get(sites.size() - 1).id
                + ", "
                + idle.size()
                + " workers on the way");
    }

    /** Lays out a bridge for a team, for free, and sends its workers that have nothing to do to build it. */
    static void bridge(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 5, "/rts bridge <team> <x1> <z1> <x2> <z2>");
        Team team = requireTeam(game, args[0]);
        int x1 = MathHelper.floor_double(coordinate(sender, args[1], true));
        int z1 = MathHelper.floor_double(coordinate(sender, args[2], false));
        int x2 = MathHelper.floor_double(coordinate(sender, args[3], true));
        int z2 = MathHelper.floor_double(coordinate(sender, args[4], false));
        BridgePlanner.BridgePlan plan = Buildings.get()
            .bridges()
            .planBridge(game, GameWorld.getWorld(), team, x1, z1, x2, z2);
        if (plan.problem != null) {
            throw new CommandException(plan.problem);
        }
        List<Building> sites = Buildings.get()
            .bridges()
            .startBridge(game, team, plan);
        List<EntityUnit> idle = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getUnits(team)) {
            if (unit.isWorker() && unit.getOrder() == EntityUnit.Order.IDLE) {
                idle.add(unit);
            }
        }
        // Sent to the first piece, they go on along the rest of the bridge.
        Units.get()
            .orderBuild(idle, sites.get(0), false);
        send(
            sender,
            "Laid out a bridge of " + sites.size()
                + " pieces for "
                + team.getColoredName()
                + ", from #"
                + sites.get(0).id
                + " to #"
                + sites.get(sites.size() - 1).id
                + ", "
                + idle.size()
                + " workers on the way");
    }

    /** Makes a finished wall segment a gate, for free. */
    static void gate(ICommandSender sender, String[] args) {
        requireOp(sender);
        Game game = requireGame();
        requireArgs(args, 1, "/rts gate <building id>");
        Building building = game.getBuilding(CommandBase.parseInt(sender, args[0]));
        if (building == null) {
            throw new CommandException("There is no building #%s", args[0]);
        }
        String problem = Walls.gateProblem(building);
        if (problem != null) {
            throw new CommandException(problem);
        }
        Building gate = Buildings.get()
            .walls()
            .makeGate(game, GameWorld.getWorld(), building);
        send(sender, "Made wall #" + building.id + " " + gate.describe(game));
    }

    /** Blocks that are not air on and around a building's footprint, above its ground. */
    private static int solidBlocks(WorldServer world, Building building) {
        int count = 0;
        for (int x = building.minX - 1; x <= building.getMaxX() + 1; x++) {
            for (int z = building.minZ - 1; z <= building.getMaxZ() + 1; z++) {
                for (int y = building.groundY; y < building.groundY + 30; y++) {
                    if (!world.isAirBlock(x, y, z)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }
}
