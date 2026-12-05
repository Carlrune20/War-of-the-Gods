package com.warofthegods.building;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLog;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.Explosion;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;

import com.warofthegods.Config;
import com.warofthegods.WarOfTheGods;
import com.warofthegods.block.BlockBanner;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Ruin;
import com.warofthegods.game.Settlement;
import com.warofthegods.game.Team;
import com.warofthegods.rts.AttackAlerts;
import com.warofthegods.shop.Shop;
import com.warofthegods.unit.EntityTrebuchetStone;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Justice;
import com.warofthegods.unit.Units;
import com.warofthegods.web.WebMap;
import com.warofthegods.world.GameWorld;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Runs the buildings of the running game on the server thread: puts a town hall at every team's base, checks where
 * new buildings may go, raises them once workers have built the site, trains units, hands out harvests to the
 * workers at farms, and takes buildings down when enemies destroy them.
 *
 * <p>
 * Enemy players cannot break a building's blocks: the block stays and the building loses health instead.
 */
public final class Buildings {

    /** Ticks between looking over all buildings. */
    static final int INTERVAL = 10;
    /** Armadyl's eye: what each look costs in favor, how far round its spot it sees, for how long, how often. */
    public static final int EYE_FAVOR = 3;
    public static final double EYE_RADIUS = 24;
    public static final int EYE_TICKS = 200;
    public static final int EYE_COOLDOWN = 6000;
    /** Blocks kept free between buildings. */
    public static final int GAP = 2;
    /** Most of a footprint that may be water. */
    private static final double MAX_WATER = 0.25;
    /** Most the ground may rise and fall under a footprint. */
    private static final int MAX_SLOPE = 12;
    /** Units one building may have waiting to train. */
    public static final int MAX_QUEUE = 10;
    /** How close a worker has to come to a site to build it, to a farm to work it, or a soldier to hit a building. */
    public static final double REACH = 2.5;

    private static Buildings instance;

    /** Structures put into the world per interval, as big ones take a while. */
    private static final int PASTES_PER_INTERVAL = 2;

    private final EnumMap<BuildingType, Schematic> schematics = new EnumMap<>(BuildingType.class);
    /** Every look of every building, by faction folder and name, such as zamorak/house_l2_d1. */
    private final Map<String, Schematic> variants = new HashMap<>();
    /** Looks cut short, by the look they were cut from and how long they are. */
    private final Map<Schematic, Schematic[]> shortCuts = new IdentityHashMap<>();
    private final MapFeatures features = new MapFeatures();
    int ticks;

    private final Training training = new Training();
    private final Worship worship = new Worship();
    private final Harvests harvests = new Harvests();
    private final Research research = new Research();
    private final Walls walls = new Walls(this);
    private final BridgePlanner bridges = new BridgePlanner(this);
    private final Towers towers = new Towers(this);

    public Buildings() {
        instance = this;
        for (BuildingType type : BuildingType.values()) {
            // Every faction's look of a type has the same size; the first level stands for them all. A piece of
            // bridge is laid by Bridges, and its structure only gives its size.
            schematics.put(
                type,
                type == BuildingType.BRIDGE ? Schematic.load("neutral/bridge_piece")
                    : variant(Faction.SARADOMIN, type.id + "_l1"));
        }
    }

    public static Buildings get() {
        return instance;
    }

    /** Training units at buildings. */
    public Training training() {
        return training;
    }

    /** Priests and monks at temples, and the stone circle. */
    public Worship worship() {
        return worship;
    }

    /** What workers at farms, mines and the like bring in. */
    public Harvests harvests() {
        return harvests;
    }

    /** Levels, ages and upgrades researched at buildings. */
    public Research research() {
        return research;
    }

    /** Walls and their gates. */
    public Walls walls() {
        return walls;
    }

    /** Bridges workers build. */
    public BridgePlanner bridges() {
        return bridges;
    }

    /** Towers and fortresses shooting at enemies. */
    public Towers towers() {
        return towers;
    }

    /** The settlements and gold mines of the map. */
    public MapFeatures features() {
        return features;
    }

    /** The structure of the type at its first level, which has the size and shape every look of it shares. */
    public Schematic schematic(BuildingType type) {
        return schematics.get(type);
    }

    /** One look of a building, such as house_l2_d1 for a damaged level 2 house; loaded the first time. */
    public Schematic variant(Faction faction, String name) {
        String key = faction.id + "/" + name;
        Schematic schematic = variants.get(key);
        if (schematic == null) {
            schematic = Schematic.load(key);
            variants.put(key, schematic);
        }
        return schematic;
    }

    /**
     * A look cut to the building's footprint: a short segment of wall, closing a gap, is the first blocks of a full
     * one. Any other building keeps the look as it is.
     */
    private Schematic fitted(Schematic schematic, Building building) {
        if (building.type != BuildingType.WALL) {
            return schematic;
        }
        boolean alongX = (building.rotation & 1) == 0;
        int along = alongX ? building.sizeX : building.sizeZ;
        int across = alongX ? building.sizeZ : building.sizeX;
        if (across != schematic.length || along < 1 || along >= schematic.width) {
            return schematic;
        }
        Schematic[] cuts = shortCuts.computeIfAbsent(schematic, whole -> new Schematic[whole.width]);
        if (cuts[along] == null) {
            cuts[along] = schematic.cropped(along);
        }
        return cuts[along];
    }

    /**
     * The look a building should have now: a building site of three stages as work on it goes on, then the
     * finished building at its level, looking worse at three quarters, half and a quarter of its health.
     */
    public static String lookOf(Building building) {
        String type = building.type.id;
        if (!building.isComplete()) {
            return type + "_stage" + Math.min(3, 1 + (int) (building.getBuildProgress() * 3));
        }
        double health = building.getHealth() / (double) building.getMaxHealth();
        int damage = health < 0.25 ? 3 : health < 0.5 ? 2 : health < 0.75 ? 1 : 0;
        return type + "_l" + building.getLevel() + (damage > 0 ? "_d" + damage : "");
    }

    private static Faction factionOf(Game game, Building building) {
        Team team = game.getTeam(building.team);
        return team == null ? Faction.SARADOMIN : team.getFaction();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        long start = Perf.start();
        tick(event);
        Perf.end(Perf.Section.BUILDINGS, start);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % INTERVAL != 0) {
            return;
        }
        Game game = DimensionManager.getWorld(0) == null ? null : GameManager.getGame();
        WorldServer world = DimensionManager.getWorld(GameWorld.dimensionId());
        if (game == null || world == null) {
            harvests.clear();
            return;
        }
        placeTownHalls(game, world);
        features.placeBridgesIfDue(game, world);
        features.placeIfDue(game, world);
        construct(game, world);
        training.tick(game);
        harvests.tick(game);
        worship.tick(game, world);
        Worship.glowEyes(game, world);
        research.tick(game);
        towers.tick(game, world);
        walls.tickGates(game, world);
        if (ticks % (INTERVAL * 2) == 0) {
            Walls.keepAnimalsOut(game, world);
        }
        Research.keepUpWithAge(game);
        updateLooks(game, world);
        smoulder(game, world);
    }

    /**
     * Badly damaged buildings show it: below half health smoke rises from them, and below a quarter they burn. The
     * fire is only for show and spreads nowhere.
     */
    private void smoulder(Game game, WorldServer world) {
        for (Building building : game.getBuildings()) {
            if (!building.isComplete() || building.getHealth() * 2 >= building.getMaxHealth()) {
                continue;
            }
            Schematic schematic = schematic(building.type);
            double top = building.groundY + schematic.height - schematic.ground;
            boolean burning = building.getHealth() * 4 < building.getMaxHealth();
            for (int i = 0; i < (burning ? 3 : 1); i++) {
                double x = building.minX + world.rand.nextDouble() * building.sizeX;
                double z = building.minZ + world.rand.nextDouble() * building.sizeZ;
                double y = Math
                    .max(building.groundY + 1, world.getHeightValue((int) Math.floor(x), (int) Math.floor(z)));
                y = Math.min(y, top + 1);
                world.func_147487_a("largesmoke", x, y, z, 4, 0.3, 0.2, 0.3, 0.02);
                if (burning) {
                    world.func_147487_a("flame", x, y, z, 6, 0.4, 0.3, 0.4, 0.01);
                    world.func_147487_a("lava", x, y, z, 1, 0.3, 0.1, 0.3, 0);
                }
            }
        }
    }

    // ---------------------------------------------------------------- town halls

    /** Raises a town hall at the base of a team that has a base and no town hall; one per tick, as it is big. */
    private void placeTownHalls(Game game, WorldServer world) {
        for (Team team : game.getTeams()) {
            int[] base = team.getBase();
            if (base == null || !team.isTownHallDue()) {
                continue;
            }
            if (game.getTownHall(team) != null || team.isDefeated()) {
                team.setTownHallDue(false);
                continue;
            }
            // Face the middle of the map.
            int dx = game.getCenterX() - base[0];
            int dz = game.getCenterZ() - base[1];
            int rotation = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? 1 : 3) : (dz > 0 ? 2 : 0);
            Schematic schematic = schematic(BuildingType.TOWN_HALL);
            int sizeX = schematic.sizeX(rotation);
            int sizeZ = schematic.sizeZ(rotation);
            int minX = clamp(base[0] - sizeX / 2, game.getMinX(), game.getMaxX() - sizeX + 1);
            int minZ = clamp(base[1] - sizeZ / 2, game.getMinZ(), game.getMaxZ() - sizeZ + 1);
            Site site = survey(world, minX, minZ, sizeX, sizeZ);
            Building hall = game
                .addBuilding(BuildingType.TOWN_HALL, team, minX, minZ, sizeX, sizeZ, site.groundY, rotation, false);
            hall.setLevel(game.getAge(team));
            if (game.settlementOf(hall) == null) {
                game.addSettlement(minX, minZ, sizeX, sizeZ, site.groundY, rotation);
            }
            clearTrees(game, world, minX, minZ, sizeX, sizeZ, site.groundY);
            raise(world, hall);
            team.setTownHallDue(false);
            return;
        }
    }

    /** How far round a town center or settlement trees are cleared away, so none grows into it or blocks the way. */
    private static final int TREE_MARGIN = 5;

    /**
     * Fells the trees on a town center's or settlement's footprint and a few blocks round it: their logs and leaves,
     * where no building, settlement or gold mine stands. Leaves of trees further off that hang over decay by
     * themselves.
     */
    public static void clearTrees(Game game, WorldServer world, int minX, int minZ, int sizeX, int sizeZ, int groundY) {
        for (int x = minX - TREE_MARGIN; x < minX + sizeX + TREE_MARGIN; x++) {
            for (int z = minZ - TREE_MARGIN; z < minZ + sizeZ + TREE_MARGIN; z++) {
                if (x < game.getMinX() || x > game.getMaxX() || z < game.getMinZ() || z > game.getMaxZ()) {
                    continue;
                }
                boolean taken = false;
                for (Building building : game.getBuildings()) {
                    taken |= building.covers(x + 0.5, z + 0.5, 0);
                }
                for (Settlement settlement : game.getSettlements()) {
                    taken |= settlement.overlaps(x, z, 1, 1, 0);
                }
                for (GoldMine mine : game.getMines()) {
                    taken |= mine.overlaps(x, z, 1, 1, 0);
                }
                for (Ruin ruin : game.getRuins()) {
                    taken |= ruin.overlaps(x, z, 1, 1, 0);
                }
                if (taken) {
                    continue;
                }
                // Top down, so nothing drops.
                for (int y = Math.min(255, groundY + 40); y > Math.max(1, groundY - 4); y--) {
                    Block block = world.getBlock(x, y, z);
                    Material material = block.getMaterial();
                    if (block instanceof BlockLog || material == Material.leaves || material == Material.vine) {
                        world.setBlock(x, y, z, Blocks.air, 0, 2);
                    }
                }
            }
        }
        WebMap.blocksChanged(
            world,
            minX - TREE_MARGIN - 1,
            minZ - TREE_MARGIN - 1,
            minX + sizeX + TREE_MARGIN,
            minZ + sizeZ + TREE_MARGIN);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    // ---------------------------------------------------------------- placing

    /** How the ground under a footprint lies. */
    public static final class Site {

        /** The y the structure's ground layer goes at: the usual height of the ground's top block. */
        public final int groundY;
        public final double water;
        public final int slope;

        Site(int groundY, double water, int slope) {
            this.groundY = groundY;
            this.water = water;
            this.slope = slope;
        }
    }

    /** Looks at the ground under a footprint. */
    public static Site survey(WorldServer world, int minX, int minZ, int sizeX, int sizeZ) {
        int[] heights = new int[sizeX * sizeZ];
        int water = 0;
        int i = 0;
        for (int x = minX; x < minX + sizeX; x++) {
            for (int z = minZ; z < minZ + sizeZ; z++) {
                int top = world.getTopSolidOrLiquidBlock(x, z) - 1;
                heights[i++] = top;
                // Despite its name, getTopSolidOrLiquidBlock passes through water to the bed under it, so look at
                // what lies on top of the ground.
                if (world.getBlock(x, top + 1, z)
                    .getMaterial()
                    .isLiquid()) {
                    water++;
                }
            }
        }
        Arrays.sort(heights);
        // Ignore the highest and lowest few columns: a tree or a pit should not decide.
        int trim = heights.length / 10;
        int slope = heights[heights.length - 1 - trim] - heights[trim];
        return new Site(heights[heights.length / 2], water / (double) heights.length, slope);
    }

    /** A planned building: where its footprint goes, or why it cannot go there. */
    public static final class Plan {

        public final BuildingType type;
        public final int minX;
        public final int minZ;
        public final int sizeX;
        public final int sizeZ;
        public final int rotation;
        public final int groundY;
        /** Why it cannot be built there, or null if it can. */
        public final String problem;

        Plan(BuildingType type, int minX, int minZ, int sizeX, int sizeZ, int rotation, int groundY, String problem) {
            this.type = type;
            this.minX = minX;
            this.minZ = minZ;
            this.sizeX = sizeX;
            this.sizeZ = sizeZ;
            this.rotation = rotation;
            this.groundY = groundY;
            this.problem = problem;
        }
    }

    /**
     * Checks a building of the type centred on x, z: inside the map, clear of other buildings, on ground that is
     * dry and level enough. The web map centres its preview the same way: the footprint's corner is the centre less
     * half the size, rounded down.
     */
    public Plan plan(Game game, WorldServer world, BuildingType type, int centerX, int centerZ, int rotation) {
        return plan(game, world, type, centerX, centerZ, rotation, null);
    }

    /**
     * As {@link #plan(Game, WorldServer, BuildingType, int, int, int)}, for a team of the faction: Armadyl's teams
     * build
     * on ground twice as steep as others, their foundations filling the slope. Null for any god's rules.
     */
    public Plan plan(Game game, WorldServer world, BuildingType type, int centerX, int centerZ, int rotation,
        Faction faction) {
        rotation &= 3;
        Schematic schematic = schematic(type);
        if (type == BuildingType.TOWN_HALL) {
            // Town centers only go on free settlements, which decide where and which way.
            Settlement settlement = game.freeSettlementNear(centerX, centerZ, 4);
            if (settlement == null) {
                int sizeX = schematic.sizeX(rotation);
                int sizeZ = schematic.sizeZ(rotation);
                return new Plan(
                    type,
                    centerX - sizeX / 2,
                    centerZ - sizeZ / 2,
                    sizeX,
                    sizeZ,
                    rotation,
                    0,
                    "A town center can only go on a settlement");
            }
            return new Plan(
                type,
                settlement.minX,
                settlement.minZ,
                settlement.sizeX,
                settlement.sizeZ,
                settlement.rotation,
                settlement.groundY,
                null);
        }
        if (type == BuildingType.QUARRY) {
            return planQuarry(game, schematic, centerX, centerZ, rotation);
        }
        int sizeX = schematic.sizeX(rotation);
        int sizeZ = schematic.sizeZ(rotation);
        int minX = centerX - sizeX / 2;
        int minZ = centerZ - sizeZ / 2;
        if (minX < game.getMinX() || minZ < game.getMinZ()
            || minX + sizeX - 1 > game.getMaxX()
            || minZ + sizeZ - 1 > game.getMaxZ()) {
            return new Plan(type, minX, minZ, sizeX, sizeZ, rotation, 0, "That is outside the map");
        }
        for (Building other : game.getBuildings()) {
            if (other.overlaps(minX, minZ, sizeX, sizeZ, GAP)) {
                return new Plan(type, minX, minZ, sizeX, sizeZ, rotation, 0, "That is too close to another building");
            }
        }
        for (Settlement settlement : game.getSettlements()) {
            if (settlement.overlaps(minX, minZ, sizeX, sizeZ, GAP)) {
                return new Plan(
                    type,
                    minX,
                    minZ,
                    sizeX,
                    sizeZ,
                    rotation,
                    0,
                    "That is too close to a settlement; only a town center can go there");
            }
        }
        for (GoldMine mine : game.getMines()) {
            if (mine.overlaps(minX, minZ, sizeX, sizeZ, GAP)) {
                return new Plan(type, minX, minZ, sizeX, sizeZ, rotation, 0, "That is too close to a gold mine");
            }
        }
        if (MapFeatures.bridgeNear(game, minX, minZ, sizeX, sizeZ, GAP + 4)) {
            return new Plan(type, minX, minZ, sizeX, sizeZ, rotation, 0, "That would block a bridge");
        }
        Site site = survey(world, minX, minZ, sizeX, sizeZ);
        String problem = null;
        if (site.water > MAX_WATER) {
            problem = "That is too wet to build on";
        } else if (site.slope > (faction == Faction.ARMADYL ? MAX_SLOPE * 2 : MAX_SLOPE)) {
            problem = "That ground is too steep";
        } else if (site.groundY - schematic.ground < 1 || site.groundY - schematic.ground + schematic.height > 255) {
            problem = "That is too high or too low";
        } else if (type.minHeight() > 0
            && Heights.at(world, minX + sizeX / 2.0, minZ + sizeZ / 2.0, site.groundY) < type.minHeight()) {
                problem = "A " + type.displayName.toLowerCase() + " has to stand on a hill or a cliff edge";
            }
        return new Plan(type, minX, minZ, sizeX, sizeZ, rotation, site.groundY, problem);
    }

    /** A quarry only goes on a mined out mine with none on it yet, in the middle of the mine, on its ground. */
    private static Plan planQuarry(Game game, Schematic schematic, int centerX, int centerZ, int rotation) {
        int sizeX = schematic.sizeX(rotation);
        int sizeZ = schematic.sizeZ(rotation);
        GoldMine mine = game.freeMinedOutMineNear(centerX + 0.5, centerZ + 0.5, 4);
        if (mine == null) {
            return new Plan(
                BuildingType.QUARRY,
                centerX - sizeX / 2,
                centerZ - sizeZ / 2,
                sizeX,
                sizeZ,
                rotation,
                0,
                "A quarry can only go on a mined out gold mine");
        }
        return new Plan(
            BuildingType.QUARRY,
            mine.minX + (mine.size - sizeX) / 2,
            mine.minZ + (mine.size - sizeZ) / 2,
            sizeX,
            sizeZ,
            rotation,
            mine.groundY,
            null);
    }

    /** Lays out a building site for a plan without a problem; a stone circle stands at once. */
    public Building startSite(Game game, Team team, Plan plan) {
        Building site = game.addBuilding(
            plan.type,
            team,
            plan.minX,
            plan.minZ,
            plan.sizeX,
            plan.sizeZ,
            plan.groundY,
            plan.rotation,
            false);
        WarOfTheGods.LOG.info("Started {}", site.describe(game));
        WorldServer world = GameWorld.getWorld();
        if (world != null) {
            if (site.type == BuildingType.TOWN_HALL) {
                clearTrees(game, world, site.minX, site.minZ, site.sizeX, site.sizeZ, site.groundY);
            }
            if (site.type.buildsInstantly()) {
                raise(world, site);
            } else {
                show(world, game, site);
            }
        }
        return site;
    }

    /** Looks around the team's town hall for a spot a building of the type fits, nearest first; null if none. */
    public Plan findSpot(Game game, WorldServer world, Team team, BuildingType type) {
        return findSpot(game, world, team, type, plan -> true);
    }

    /**
     * As {@link #findSpot(Game, WorldServer, Team, BuildingType)}, passing over spots the filter turns down, such as
     * where the computer player's last site was knocked down.
     */
    public Plan findSpot(Game game, WorldServer world, Team team, BuildingType type, Predicate<Plan> allowed) {
        Building hall = game.getTownHall(team);
        int[] base = team.getBase();
        if (hall == null && base == null) {
            return null;
        }
        int cx = hall != null ? (int) hall.getCenterX() : base[0];
        int cz = hall != null ? (int) hall.getCenterZ() : base[1];
        if (type == BuildingType.TOWN_HALL) {
            // The nearest free settlement.
            Settlement best = null;
            double bestDistance = Double.MAX_VALUE;
            for (Settlement settlement : game.getSettlements()) {
                double dx = settlement.getCenterX() - cx;
                double dz = settlement.getCenterZ() - cz;
                if (game.townCenterOn(settlement) == null && dx * dx + dz * dz < bestDistance) {
                    best = settlement;
                    bestDistance = dx * dx + dz * dz;
                }
            }
            Plan plan = best == null ? null
                : plan(game, world, type, (int) best.getCenterX(), (int) best.getCenterZ(), best.rotation);
            return plan == null || !allowed.test(plan) ? null : plan;
        }
        if (type == BuildingType.QUARRY) {
            // The nearest mined out mine with no quarry on it.
            GoldMine best = null;
            double bestDistance = Double.MAX_VALUE;
            for (GoldMine mine : game.getMines()) {
                double dx = mine.getCenterX() - cx;
                double dz = mine.getCenterZ() - cz;
                if (mine.isDepleted() && game.quarryOn(mine) == null && dx * dx + dz * dz < bestDistance) {
                    best = mine;
                    bestDistance = dx * dx + dz * dz;
                }
            }
            Plan plan = best == null ? null
                : plan(game, world, type, (int) best.getCenterX(), (int) best.getCenterZ(), 0);
            return plan == null || !allowed.test(plan) ? null : plan;
        }
        // Start far enough out that it clears the town hall with room to walk around it.
        Schematic schematic = schematic(type);
        int start = (hall == null ? 0 : Math.max(hall.sizeX, hall.sizeZ) / 2)
            + Math.max(schematic.width, schematic.length) / 2
            + GAP
            + 4;
        for (int ring = start; ring <= start + 72; ring += 6) {
            for (int step = 0; step < 16; step++) {
                double angle = 2 * Math.PI * step / 16;
                int x = cx + (int) Math.round(Math.cos(angle) * ring);
                int z = cz + (int) Math.round(Math.sin(angle) * ring);
                Plan plan = plan(game, world, type, x, z, step / 4, team.getFaction());
                if (plan.problem == null && allowed.test(plan)) {
                    return plan;
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- building

    /** Workers at the building site, building it. */
    public static int countBuilders(Building site) {
        int count = 0;
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            if (unit.isBuildingAt(site.id)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Puts the work of the workers at each building site in, and raises the sites that are done. Workers at a
     * damaged building repair it, a third as fast as they would build it (repairTimeMultiplier).
     */
    private void construct(Game game, WorldServer world) {
        for (Building site : new ArrayList<>(game.getBuildings())) {
            if (site.isComplete()) {
                int repairers = site.isDamaged() ? countBuilders(site) : 0;
                if (repairers > 0) {
                    site.mend(INTERVAL * repairers);
                    if (!site.isDamaged()) {
                        WarOfTheGods.LOG.info("Repaired {}", site.describe(game));
                    }
                }
                continue;
            }
            int builders = countBuilders(site);
            if (builders > 0 && site.build(INTERVAL * builders)) {
                raise(world, site);
            }
        }
    }

    // ---------------------------------------------------------------- raising

    /** Marks the building complete and puts the finished structure into the world. */
    public void raise(WorldServer world, Building building) {
        building.setComplete();
        Game game = GameManager.getGame();
        if (game != null) {
            show(world, game, building);
        }
        WarOfTheGods.LOG.info("Built {}", game == null ? building.type.displayName : building.describe(game));
    }

    /** Puts the building's look into the world where it changed, a few buildings at a time. */
    private void updateLooks(Game game, WorldServer world) {
        int pasted = 0;
        for (Building building : new ArrayList<>(game.getBuildings())) {
            if (pasted >= PASTES_PER_INTERVAL) {
                return;
            }
            if (!lookOf(building).equals(building.getShown())) {
                if (show(world, game, building)) {
                    pasted++;
                }
            }
        }
    }

    /**
     * Puts the building's current look into the world. Anything standing on the footprint is moved off it first,
     * so nobody ends up inside a wall. Returns whether anything was pasted: a building from a save made before its
     * type took its present size keeps the blocks it has.
     */
    public boolean show(WorldServer world, Game game, Building building) {
        String look = lookOf(building);
        if (building.type == BuildingType.BRIDGE) {
            building.setShown(look);
            Bridges.show(world, game, building);
            return true;
        }
        Schematic schematic = fitted(variant(factionOf(game, building), look), building);
        building.setShown(look);
        if (schematic.sizeX(building.rotation) != building.sizeX
            || schematic.sizeZ(building.rotation) != building.sizeZ) {
            return false;
        }
        paste(world, building, schematic);
        placeShopChest(world, game, building);
        return true;
    }

    /**
     * A finished town center or armory keeps its shop chest whatever its look: where the building has its first chest
     * when whole, one is put back if a damaged look left none there.
     */
    private void placeShopChest(WorldServer world, Game game, Building building) {
        if (!building.isComplete() || !Shop.keepsShop(building.type)) {
            return;
        }
        Schematic whole = variant(factionOf(game, building), building.type.id + "_l" + building.getLevel());
        int baseY = building.groundY - whole.ground;
        for (int y = 0; y < whole.height; y++) {
            for (int z = 0; z < whole.length; z++) {
                for (int x = 0; x < whole.width; x++) {
                    if (whole.blockId(x, y, z) != Block.getIdFromBlock(Blocks.chest)) {
                        continue;
                    }
                    int[] at = whole.turned(x, z, building.rotation);
                    int wx = building.minX + at[0];
                    int wz = building.minZ + at[1];
                    if (world.getBlock(wx, baseY + y, wz) != Blocks.chest) {
                        world
                            .setBlock(wx, baseY + y, wz, Blocks.chest, whole.turnedMeta(x, y, z, building.rotation), 2);
                    }
                    return;
                }
            }
        }
    }

    private static void paste(WorldServer world, Building building, Schematic schematic) {
        int baseY = building.groundY - schematic.ground;
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(
            building.minX,
            baseY,
            building.minZ,
            building.minX + building.sizeX,
            baseY + schematic.height + 32,
            building.minZ + building.sizeZ);
        List<?> inside = world.getEntitiesWithinAABB(EntityLivingBase.class, box);
        schematic.paste(world, building.minX, building.minZ, building.groundY, building.rotation);
        for (Object object : inside) {
            EntityLivingBase entity = (EntityLivingBase) object;
            double[] out = building.nearestOutside(entity.posX, entity.posZ);
            int y = world.getTopSolidOrLiquidBlock((int) Math.floor(out[0]), (int) Math.floor(out[1]));
            if (entity instanceof EntityPlayerMP) {
                ((EntityPlayerMP) entity).playerNetServerHandler
                    .setPlayerLocation(out[0], y, out[1], entity.rotationYaw, entity.rotationPitch);
            } else {
                entity.setPositionAndUpdate(out[0], y, out[1]);
            }
        }
        WebMap
            .blocksChanged(world, building.minX - 1, building.minZ - 1, building.getMaxX() + 1, building.getMaxZ() + 1);
    }

    /** The nearest finished town hall or storehouse of the team, or null. */
    public static Building nearestStore(Game game, String team, double x, double z) {
        Building best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Building building : game.getBuildings()) {
            if (building.team.equals(team) && building.type.storesResources && building.isComplete()) {
                double distance = building.distanceTo(x, z);
                if (distance < bestDistance) {
                    best = building;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- damage

    /**
     * Takes health off a building; at 0 it is gone, leaving a ruin, and units training there are lost. A destroyed
     * building site is cleared away.
     */
    public void damage(Building building, int amount, String cause) {
        damage(building, amount, cause, null);
    }

    /**
     * Takes health off a building, as above, hit by the entity when it is known; its team hears of it unless the
     * blow takes it down at once, as when its team is defeated.
     */
    public void damage(Building building, int amount, String cause, Entity attacker) {
        Game game = GameManager.getGame();
        if (game == null || game.getBuilding(building.id) != building) {
            return;
        }
        if (amount > 0 && amount < building.getHealth()) {
            WorldServer world = DimensionManager.getWorld(GameWorld.dimensionId());
            AttackAlerts.get()
                .buildingAttacked(game, building, attacker, world == null ? 0 : world.getTotalWorldTime());
        }
        if (attacker != null && amount > 0) {
            Justice.buildingHit(game, building, attacker);
        }
        if (building.damage(amount)) {
            destroy(game, building, cause);
        }
    }

    /** Takes a building or building site down at once, whatever its health, as when its own team destroys it. */
    public void destroy(Game game, Building building, String cause) {
        if (game.getBuilding(building.id) != building) {
            return;
        }
        WorldServer world = DimensionManager.getWorld(GameWorld.dimensionId());
        if (world != null) {
            if (building.isComplete()) {
                collapse(world, building);
            }
            tearDown(world, game, building);
        }
        game.removeBuilding(building);
        harvests.forget(building);
        towers.forget(building);
        WarOfTheGods.LOG.info("Destroyed {} ({})", building.describe(game), cause);
    }

    /**
     * A building coming down goes with a roar: explosions sound across it and dust and flame burst out of it. Only for
     * show; nothing round it is hurt or broken.
     */
    private static void collapse(WorldServer world, Building building) {
        Schematic schematic = Buildings.get()
            .schematic(building.type);
        double height = schematic.height - schematic.ground;
        double x = building.minX + building.sizeX / 2.0;
        double z = building.minZ + building.sizeZ / 2.0;
        double y = building.groundY + 1 + height / 3;
        int blasts = Math.max(2, Math.min(6, (building.sizeX * building.sizeZ) / 40));
        for (int i = 0; i < blasts; i++) {
            double bx = building.minX + world.rand.nextDouble() * building.sizeX;
            double bz = building.minZ + world.rand.nextDouble() * building.sizeZ;
            double by = building.groundY + 1 + world.rand.nextDouble() * height / 2;
            world.playSoundEffect(bx, by, bz, "random.explode", 4.0F, 0.6F + world.rand.nextFloat() * 0.3F);
            world.func_147487_a("largeexplode", bx, by, bz, 2, 1.0, 1.0, 1.0, 0);
        }
        world.func_147487_a("hugeexplosion", x, y, z, 1, 0, 0, 0, 0);
        world.func_147487_a("largesmoke", x, y, z, 60, building.sizeX / 3.0, height / 3, building.sizeZ / 3.0, 0.05);
        world.func_147487_a("flame", x, y, z, 30, building.sizeX / 3.0, height / 4, building.sizeZ / 3.0, 0.05);
    }

    /**
     * A destroyed building leaves its ruin; a destroyed building site leaves bare ground. A town center or its site
     * leaves its settlement, free for anyone to build on again.
     */
    private void tearDown(WorldServer world, Game game, Building building) {
        if (building.type == BuildingType.BRIDGE) {
            Bridges.tearDown(world, building);
            return;
        }
        Settlement settlement = building.type == BuildingType.TOWN_HALL ? game.settlementOf(building) : null;
        if (settlement != null) {
            Schematic stones = features.schematic("settlement");
            if (stones.sizeX(settlement.rotation) == building.sizeX
                && stones.sizeZ(settlement.rotation) == building.sizeZ) {
                // Clear the town center away first: the settlement leaves air only where it has blocks of its own.
                Schematic schematic = schematic(building.type);
                int top = building.groundY - schematic.ground + schematic.height;
                for (int x = building.minX; x <= building.getMaxX(); x++) {
                    for (int z = building.minZ; z <= building.getMaxZ(); z++) {
                        for (int y = Math.min(255, top); y > building.groundY; y--) {
                            if (!world.isAirBlock(x, y, z)) {
                                world.setBlock(x, y, z, Blocks.air, 0, 2);
                            }
                        }
                    }
                }
                paste(world, building, stones);
                return;
            }
        }
        Schematic ruin = fitted(variant(factionOf(game, building), building.type.id + "_ruin"), building);
        if (building.isComplete() && ruin.sizeX(building.rotation) == building.sizeX
            && ruin.sizeZ(building.rotation) == building.sizeZ) {
            paste(world, building, ruin);
            return;
        }
        Schematic schematic = schematic(building.type);
        int top = building.groundY - schematic.ground + schematic.height;
        for (int x = building.minX; x <= building.getMaxX(); x++) {
            for (int z = building.minZ; z <= building.getMaxZ(); z++) {
                // Top down, so nothing hanging on a wall drops as an item.
                for (int y = Math.min(255, top); y > building.groundY; y--) {
                    if (!world.isAirBlock(x, y, z)) {
                        world.setBlock(x, y, z, Blocks.air, 0, 2);
                    }
                }
                Block ground = Schematic.groundBlock(world);
                if (world.getBlock(x, building.groundY, z) != ground) {
                    world.setBlock(x, building.groundY, z, ground, 0, 2);
                }
            }
        }
        WebMap
            .blocksChanged(world, building.minX - 1, building.minZ - 1, building.getMaxX() + 1, building.getMaxZ() + 1);
    }

    /** The building or building site whose blocks hold x, y, z, or null. */
    public Building buildingWithBlock(Game game, int x, int y, int z) {
        for (Building building : game.getBuildings()) {
            Schematic schematic = schematic(building.type);
            if (building.getShown() != null && building.holds(x, y, z, schematic.height - schematic.ground)) {
                return building;
            }
        }
        return null;
    }

    /**
     * Players cannot break buildings' blocks in the game world. When an enemy tries, the block stays and the
     * building loses health; players in creative mode, such as ops shaping the map, break blocks as usual.
     */
    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.world.isRemote || event.world.provider.dimensionId != GameWorld.dimensionId()
            || event.getPlayer() == null
            || event.getPlayer().capabilities.isCreativeMode) {
            return;
        }
        Game game = GameManager.getGame();
        Building building = game == null ? null : buildingWithBlock(game, event.x, event.y, event.z);
        if (building == null) {
            String feature = game == null ? null : MapFeatures.featureWithBlock(game, event.x, event.y, event.z);
            if (feature != null) {
                // Gold comes out of mines by workers mining them, settlements stay for town centers and bridges
                // stay up.
                event.setCanceled(true);
                event.getPlayer()
                    .addChatMessage(
                        new ChatComponentText(
                            EnumChatFormatting.GRAY + "That is part of " + feature + " and cannot be broken."));
            }
            return;
        }
        event.setCanceled(true);
        Team owner = game.getTeam(building.team);
        Team breaker = game.getTeamOf(
            event.getPlayer()
                .getUniqueID());
        if (isFlimsy(event.block.getBlockHardness(event.world, event.x, event.y, event.z), event.block)) {
            // Torches, glass, beds and the like break in a moment; picking at them would knock a building down for
            // free.
            event.getPlayer()
                .addChatMessage(
                    new ChatComponentText(
                        EnumChatFormatting.GRAY + "That is part of the "
                            + building.describe(game)
                            + "; breaking it does the building no harm."));
        } else if (owner != null && breaker != null && game.areEnemies(breaker, owner)) {
            damage(
                building,
                Config.blockBreakDamage,
                event.getPlayer()
                    .getCommandSenderName() + " broke a block");
        } else {
            event.getPlayer()
                .addChatMessage(
                    new ChatComponentText(
                        EnumChatFormatting.GRAY + "That is part of the "
                            + building.describe(game)
                            + "; only enemies can damage it."));
        }
    }

    /** Set while an explosion that should hurt no one goes off. */
    private boolean harmless;

    /** An explosion that breaks blocks and damages buildings as a creeper's would, but hurts no one: for testing. */
    public void explodeHarmlessly(WorldServer world, double x, double y, double z, float size) {
        harmless = true;
        try {
            world.createExplosion(null, x, y, z, size, true);
        } finally {
            harmless = false;
        }
    }

    /** Blocks so quick to break, such as torches, glass and beds, that breaking one does a building no harm. */
    static boolean isFlimsy(float hardness, Block block) {
        return hardness < 0.5F || block.getMaterial() == Material.glass
            || block == Blocks.bed
            || block == Blocks.ladder
            || block == Blocks.wool
            || block == Blocks.carpet
            || block instanceof BlockBanner;
    }

    /**
     * Explosions near buildings, such as creepers going off, take health off them instead of blowing holes in them:
     * nothing within {@link Config#explosionProtection} blocks of a building or building site breaks. A trebuchet's
     * stone hurts only enemies, units and buildings alike, and does that itself; its blast just breaks blocks.
     */
    @SubscribeEvent
    public void onDetonate(ExplosionEvent.Detonate event) {
        if (event.world.isRemote || !GameWorld.isGameWorld(event.world)) {
            return;
        }
        boolean stone = event.explosion.exploder instanceof EntityTrebuchetStone;
        if (harmless || stone) {
            event.getAffectedEntities()
                .clear();
        }
        Game game = GameManager.getGame();
        if (game == null) {
            return;
        }
        Explosion explosion = event.explosion;
        int pad = Config.explosionProtection;
        Iterator<ChunkPosition> features = event.getAffectedBlocks()
            .iterator();
        while (features.hasNext()) {
            ChunkPosition block = features.next();
            if (MapFeatures.featureWithBlock(game, block.chunkPosX, block.chunkPosY, block.chunkPosZ) != null) {
                features.remove();
            }
        }
        // By now the explosion has doubled its size for working out what it hits; a creeper's is 3 to begin with.
        double size = explosion.explosionSize / 2;
        double reach = size * 2 + 1;
        for (Building building : new ArrayList<>(game.getBuildings())) {
            if (building.getShown() == null) {
                continue;
            }
            Schematic schematic = schematic(building.type);
            int top = building.groundY + schematic.height - schematic.ground;
            Iterator<ChunkPosition> blocks = event.getAffectedBlocks()
                .iterator();
            while (blocks.hasNext()) {
                ChunkPosition block = blocks.next();
                if (building.covers(block.chunkPosX + 0.5, block.chunkPosZ + 0.5, pad)
                    && block.chunkPosY >= building.groundY - pad
                    && block.chunkPosY <= top + pad) {
                    blocks.remove();
                }
            }
            double dx = Math.max(
                0,
                Math.max(building.minX - explosion.explosionX, explosion.explosionX - (building.getMaxX() + 1)));
            double dz = Math.max(
                0,
                Math.max(building.minZ - explosion.explosionZ, explosion.explosionZ - (building.getMaxZ() + 1)));
            double dy = Math.max(0, Math.max(building.groundY - explosion.explosionY, explosion.explosionY - top));
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance < reach && !stone) {
                int amount = (int) Math
                    .round(Config.explosionBuildingDamage * (1 - distance / reach) * Math.min(2, size / 3));
                if (amount > 0) {
                    String cause = explosion.exploder instanceof EntityCreeper ? "a creeper exploded" : "an explosion";
                    damage(building, amount, cause);
                }
            }
        }
    }
}
