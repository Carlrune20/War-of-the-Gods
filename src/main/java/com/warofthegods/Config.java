package com.warofthegods;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;

import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Resource;
import com.warofthegods.game.UnitKind;

public class Config {

    public static int defaultMapSize = 1000;
    public static int defaultTeamCount = 2;
    public static boolean allowSelfJoin = true;
    public static int gameDimensionId = 77;
    /** Biome id of Forinthry's Wilderness, which tints its water. */
    public static int wildernessBiomeId = 120;
    /** Whether the client puts the mod's shader pack in its shaderpacks folder when OptiFine is installed. */
    public static boolean installShaderPack = true;
    /** Milliseconds of each frame the client may spend building chunks waiting to be drawn, under OptiFine. */
    public static int chunkUpdateMillis = 4;
    public static int mapMargin = 48;
    public static final long[] startingResources = { 200, 200, 100 };

    /** Food, Wood and Gold each kind of unit costs to train. Warriors and knights cost gold, archers wood. */
    public static final EnumMap<UnitKind, long[]> unitCosts = new EnumMap<>(UnitKind.class);

    static {
        unitCosts.put(UnitKind.SOLDIER, new long[] { 50, 0, 20 });
        unitCosts.put(UnitKind.WORKER, new long[] { 50, 0, 0 });
        unitCosts.put(UnitKind.ARCHER, new long[] { 40, 40, 0 });
        unitCosts.put(UnitKind.WHITE_KNIGHT, new long[] { 60, 0, 75 });
        unitCosts.put(UnitKind.BLACK_KNIGHT, new long[] { 60, 0, 75 });
        unitCosts.put(UnitKind.SAGITTARE, new long[] { 200, 0, 350 });
        unitCosts.put(UnitKind.TRADIGEE, new long[] { 200, 0, 350 });
        unitCosts.put(UnitKind.CAVALRY, new long[] { 80, 0, 60 });
        unitCosts.put(UnitKind.HORSE, new long[] { 60, 0, 20 });
        unitCosts.put(UnitKind.CHAOS_PRIEST, new long[] { 50, 0, 30, 0 });
        unitCosts.put(UnitKind.MONK, new long[] { 60, 0, 20, 0 });
        unitCosts.put(UnitKind.DARK_WIZARD, new long[] { 60, 0, 50, 0 });
        unitCosts.put(UnitKind.ZAMORAK_MAGE, new long[] { 80, 0, 120, 0 });
        unitCosts.put(UnitKind.BLUE_WIZARD, new long[] { 60, 0, 50, 0 });
        unitCosts.put(UnitKind.LESSER_DEMON, new long[] { 300, 0, 300, 7 });
        unitCosts.put(UnitKind.CENTAUR, new long[] { 150, 150, 0, 5 });
        unitCosts.put(UnitKind.SLAVE, new long[] { 40, 0, 0, 0 });
        unitCosts.put(UnitKind.GOBLIN, new long[] { 25, 0, 10, 0 });
        unitCosts.put(UnitKind.GOBLIN_THROWER, new long[] { 25, 20, 0, 0 });
        unitCosts.put(UnitKind.HOBGOBLIN, new long[] { 50, 0, 30, 0 });
        unitCosts.put(UnitKind.ORK, new long[] { 90, 0, 60, 0 });
        unitCosts.put(UnitKind.OGRE, new long[] { 150, 0, 100, 0 });
        unitCosts.put(UnitKind.GOBLIN_PRIEST, new long[] { 50, 0, 30, 0 });
        unitCosts.put(UnitKind.SPIRITUAL_WARRIOR, new long[] { 80, 0, 60, 4 });
        unitCosts.put(UnitKind.SPIRITUAL_RANGER, new long[] { 70, 60, 0, 4 });
        unitCosts.put(UnitKind.SPIRITUAL_MAGE, new long[] { 70, 0, 80, 5 });
        unitCosts.put(UnitKind.STRONGSTACK, new long[] { 200, 0, 300, 0 });
        unitCosts.put(UnitKind.STEELWILL, new long[] { 200, 0, 300, 0 });
        unitCosts.put(UnitKind.GRIMSPIKE, new long[] { 200, 0, 300, 0 });
        unitCosts.put(UnitKind.GRAARDOR, new long[] { 400, 0, 600, 20 });
        unitCosts.put(UnitKind.TREBUCHET, new long[] { 0, 400, 0, 0 });
        unitCosts.put(UnitKind.ARMADYL_PRIEST, new long[] { 50, 0, 30, 0 });
        unitCosts.put(UnitKind.AVIANSIE_RANGER, new long[] { 60, 0, 80, 3 });
        unitCosts.put(UnitKind.AVIANSIE_WARRIOR, new long[] { 80, 0, 100, 4 });
        unitCosts.put(UnitKind.AVIANSIE_MAGE, new long[] { 80, 0, 120, 5 });
        unitCosts.put(UnitKind.GUARDIAN, new long[] { 60, 0, 75, 0 });
        unitCosts.put(UnitKind.KILISA, new long[] { 250, 0, 350, 0 });
        unitCosts.put(UnitKind.GEERIN, new long[] { 250, 0, 350, 0 });
        unitCosts.put(UnitKind.SKREE, new long[] { 250, 0, 350, 0 });
        unitCosts.put(UnitKind.KREEARRA, new long[] { 400, 0, 600, 30 });
    }

    public static int unitsPerTeam = 100;
    public static int unitHealth = 20;
    public static int trainSeconds = 5;
    /**
     * Seconds summoning a lesser demon takes at a chaos temple, at home and with no dark wizards needed, and at a stone
     * circle with four dark wizards standing in it, which can be raised anywhere, even by the enemy's walls.
     */
    public static int demonTempleSeconds = 30;
    public static int demonCircleSeconds = 20;

    /** Food, Wood and Gold each kind of building costs. */
    public static final EnumMap<BuildingType, long[]> buildingCost = new EnumMap<>(BuildingType.class);
    public static final EnumMap<BuildingType, Integer> buildingHealth = new EnumMap<>(BuildingType.class);
    /** Seconds one worker takes to build each kind of building. */
    public static final EnumMap<BuildingType, Integer> buildSeconds = new EnumMap<>(BuildingType.class);

    static {
        defaults(BuildingType.TOWN_HALL, new long[] { 0, 300, 200 }, 1500, 60);
        defaults(BuildingType.FARM, new long[] { 0, 75, 0 }, 120, 15);
        defaults(BuildingType.BARRACKS, new long[] { 0, 150, 50 }, 800, 25);
        defaults(BuildingType.STOREHOUSE, new long[] { 0, 100, 0 }, 600, 20);
        defaults(BuildingType.HOUSE, new long[] { 0, 60, 0 }, 300, 12);
        defaults(BuildingType.ARMORY, new long[] { 0, 120, 60 }, 700, 25);
        defaults(BuildingType.TOWER, new long[] { 0, 50, 100 }, 900, 25);
        // Walls cost gold for every piece, post or segment.
        defaults(BuildingType.WALL, new long[] { 0, 0, 10 }, 600, 10);
        defaults(BuildingType.WALL_POST, new long[] { 0, 0, 10 }, 800, 10);
        defaults(BuildingType.GATE, new long[] { 0, 0, 40 }, 600, 10);
        defaults(BuildingType.WHITE_KNIGHTS_FORTRESS, new long[] { 0, 300, 400 }, 4000, 90);
        defaults(BuildingType.BLACK_KNIGHTS_FORTRESS, new long[] { 0, 300, 400 }, 4000, 90);
        defaults(BuildingType.ARCHERY_RANGE, new long[] { 0, 150, 0 }, 700, 25);
        defaults(BuildingType.STABLES, new long[] { 0, 175, 50 }, 800, 30);
        defaults(BuildingType.CHAOS_TEMPLE, new long[] { 0, 150, 100 }, 900, 30);
        defaults(BuildingType.MONASTERY, new long[] { 0, 150, 75 }, 800, 30);
        defaults(BuildingType.WIZARDS_TOWER, new long[] { 0, 100, 150 }, 900, 30);
        defaults(BuildingType.STONE_CIRCLE, new long[] { 0, 0, 100 }, 600, 20);
        // Bridges cost wood for every block of their length.
        defaults(BuildingType.BRIDGE, new long[] { 0, 6, 0 }, 150, 3);
        defaults(BuildingType.QUARRY, new long[] { 0, 500, 0 }, 500, 20);
        // A goblin cave is free, but slow to dig and easy to knock down.
        defaults(BuildingType.GOBLIN_CAVE, new long[] { 0, 0, 0 }, 150, 40);
        defaults(BuildingType.WAR_PIT, new long[] { 0, 150, 50 }, 800, 25);
        defaults(BuildingType.BANDOS_TEMPLE, new long[] { 0, 150, 100 }, 900, 30);
        defaults(BuildingType.BANDOS_BASTION, new long[] { 0, 300, 400 }, 4500, 90);
        defaults(BuildingType.TOWER_HOUSE, new long[] { 0, 60, 0 }, 300, 14);
        defaults(BuildingType.ARMADYL_TEMPLE, new long[] { 0, 150, 100 }, 900, 30);
        defaults(BuildingType.OBSERVATORY, new long[] { 0, 120, 100 }, 700, 30);
        defaults(BuildingType.ROOST, new long[] { 0, 175, 75 }, 700, 30);
        defaults(BuildingType.ARMADYL_EYRIE, new long[] { 0, 300, 400 }, 4000, 90);
        defaults(BuildingType.MARKET, new long[] { 0, 175, 0 }, 800, 30);
    }

    /**
     * Food, Wood and Gold the town center costs to go up to level 2, and to level 3: Age of Mythology's Classical and
     * Heroic ages, whose villager costs 50 food as a worker does here.
     */
    public static final long[] townCenterLevel2Cost = { 400, 0, 0 };
    public static final long[] townCenterLevel3Cost = { 800, 0, 500 };
    /** Seconds the town center takes to go up to level 2, and to level 3, as Age of Mythology's ages take. */
    public static int townCenterLevel2Seconds = 60;
    public static int townCenterLevel3Seconds = 75;
    /** Seconds going up from level 1 to 2 takes; from 2 to 3 takes twice as long. */
    public static int upgradeSeconds = 30;
    /** How many times as long repairing a building's whole health takes as building it. */
    public static int repairTimeMultiplier = 3;
    public static int townCenterPopulation = 10;
    public static int housePopulation = 5;
    public static int towerRange = 16;
    public static int towerDamage = 6;
    /** Damage of an archer's arrow before upgrades; a crit adds up to half again, as for a player's full draw. */
    public static int archerDamage = 6;
    public static int towerShotTicks = 20;
    /**
     * Farthest archers loose arrow rain, in blocks over flat ground; it can be no farther than a player's fully drawn
     * bow carries arrows up at the steep angle a volley goes at, about 90.
     */
    public static int arrowRainRange = 90;
    /** Arrows a knights' fortress shoots at once, each at another enemy, and how far it shoots. */
    public static int fortressArrows = 4;
    public static int fortressRange = 20;
    /** Blocks guard towers see and shoot farther than watch towers. */
    public static int guardTowerRange = 8;
    /**
     * Seconds a chaos priest praying at a chaos temple takes to earn a favor, and a monk just living. Favor is meant to
     * be scarce: a full temple earns about seven a minute.
     */
    public static int priestFavorSeconds = 45;
    public static int monkFavorSeconds = 90;
    /** Seconds a goblin priest praying at a Bandos temple takes to earn a favor: Bandos grants most of his for war. */
    public static int goblinPriestFavorSeconds = 90;
    /**
     * Seconds a priest of Armadyl praying at his temple takes to earn a favor, and at a temple standing high on a hill
     * (see armadylHighGround).
     */
    public static int armadylPriestFavorSeconds = 60;
    public static int armadylPriestHighFavorSeconds = 40;
    /**
     * Armadyl's justice: favor his teams earn for each enemy they kill who attacked them first within this many
     * seconds, or justiceSecondsDivineLaw once they have divine law.
     */
    public static int justiceFavor = 1;
    public static int justiceSeconds = 30;
    public static int justiceSecondsDivineLaw = 60;
    /**
     * Blocks above the ground round it one of Armadyl's buildings has to stand to count as on high ground, where his
     * towers shoot farther and his temple prays faster; and how much farther the towers shoot there.
     */
    public static int armadylHighGround = 8;
    public static int highTowerRange = 4;
    /**
     * Bandos's favor for war: a favor for every so many enemy units, or wild mobs, his teams kill within
     * warFavorRange blocks of one of their goblin priests, and favor for every enemy building they raze.
     */
    public static int killsPerFavor = 3;
    public static int mobKillsPerFavor = 6;
    public static int razeFavor = 3;
    public static int warFavorRange = 16;
    /** The most favor a team can hold; what the gods grant beyond it is lost. */
    public static int maxFavor = 100;
    /** Wood one log of a tree holds; a tree holds between treeWoodMin and treeWoodMax in all. */
    public static int woodPerLog = 25;
    public static int treeWoodMin = 100;
    public static int treeWoodMax = 200;
    /** Food in one of Forinthry's mushrooms, which workers harvest with hoes as they chop trees. */
    public static int mushroomFood = 50;
    /** Wood a worker chops per chopSeconds. */
    public static int chopWood = 4;
    public static int chopSeconds = 3;

    private static void defaults(BuildingType type, long[] cost, int health, int seconds) {
        buildingCost.put(type, cost);
        buildingHealth.put(type, health);
        buildSeconds.put(type, seconds);
    }

    public static int farmWorkers = 1;
    public static int farmYieldSeconds = 5;
    public static int farmFood = 5;
    /** Most workers at one quarry, and the gold each gets out of it per harvest, which comes as often as a farm's. */
    public static int quarryWorkers = 3;
    public static int quarryGold = 2;
    /**
     * The market: food and wood change hands for gold a lot at a time. Each team has its own prices, starting at
     * marketBasePrice gold a lot; buying a lot pays marketFee percent over the price and selling one gets that much
     * under it, and each lot bought puts the price up by marketPriceStep, each sold down, between marketMinPrice and
     * marketMaxPrice. Left alone, prices drift back to marketBasePrice by marketRecoveryPerMinute a minute.
     */
    public static int marketLot = 100;
    public static int marketBasePrice = 100;
    public static int marketFee = 30;
    public static int marketPriceStep = 8;
    public static int marketMinPrice = 20;
    public static int marketMaxPrice = 400;
    public static int marketRecoveryPerMinute = 10;
    /** Gold a gold mine holds when the game starts. */
    public static int goldMineGold = 2000;
    /** Gold every mining site holds on top of its share of goldMineGold, whatever its ore. */
    public static int mineExtraGold = 600;
    /** Gold a worker mines per mineSeconds. */
    public static int mineGold = 4;
    public static int mineSeconds = 3;
    /**
     * Blocks of map width for each settlement no team starts on, laid out for each team the same way round every
     * team's town center: a 1000 block map has 4 more for each team, a 256 block one 1. At least one each.
     */
    public static int settlementEvery = 250;
    /** Gold mines away from any settlement, laid out on each new map for each team. */
    public static int extraGoldMines = 1;
    /** Blocks of map width for each wild gold mine laid out for each team: a 1000 block map has 7 for each team. */
    public static int goldMineEvery = 150;
    /** Animals that graze near each team's first town center: a flock of chickens and a herd of pigs, cows or sheep. */
    public static int startingChickens = 8;
    public static int startingLivestock = 6;
    /** Blocks of map width for each wild herd laid out for each team: a 1000 block map has 8 for each team. */
    public static int herdEvery = 125;
    /** One ruin site for every so many blocks square of map: a 1000 block map has about 250; 0 for none. */
    public static int ruinEvery = 64;
    /** Most a worker carries before taking it to the town center or a storehouse. */
    public static int carryCapacity = 20;
    /** Health a building loses to one hit of a warrior. */
    public static int unitBuildingDamage = 10;
    /** Health a building loses when an enemy player breaks one of its blocks. */
    public static int blockBreakDamage = 5;
    /** Health a building loses to a creeper going off right next to it; less the further away it goes off. */
    public static int explosionBuildingDamage = 120;
    /** Blocks around a building that explosions leave standing. */
    public static int explosionProtection = 2;
    /**
     * Health an enemy building loses to a trebuchet's stone bursting on it, and damage an enemy unit takes from one
     * bursting at its feet, enough to kill a warrior it lands on; both less toward the edge of the burst, which reaches
     * trebuchetBlast blocks, so spread-out units lose far less to it than packed ones.
     */
    public static int trebuchetBuildingDamage = 250;
    public static int trebuchetUnitDamage = 28;
    public static int trebuchetBlast = 3;
    /**
     * Whether a trebuchet's stone blows a crater in the ground as TNT does. Off by default: craters by rivers fill with
     * water and trap the units that walk into them.
     */
    public static boolean trebuchetCraters = false;
    /** Wood each torch a worker puts up costs. */
    public static int torchWood = 1;
    /** Food a cow, pig, sheep or chicken leaves for workers to carve off once killed. */
    public static int cowFood = 300;
    public static int pigFood = 250;
    public static int sheepFood = 200;
    public static int chickenFood = 100;
    /** Food a worker carves off a carcass per huntSeconds. */
    public static int huntFood = 6;
    public static int huntSeconds = 3;

    public static boolean webEnabled = true;
    public static String webBindAddress = "0.0.0.0";
    public static int webPort = 8124;
    public static String webPublicUrl = "";
    public static int webLinkMinutes = 10;
    public static int webSessionHours = 72;
    public static int webRenderBudgetMs = 10;
    public static int webStateTicks = 1;

    public static boolean autoAssignTeams = true;
    public static boolean rain = false;
    public static int startTime = 0;
    /** Seconds a team that lost its last town center, but still has workers, has to raise a new one. */
    public static int defeatCountdownSeconds = 120;

    /** Seconds between tries at spawning a group of zombies or skeletons somewhere in the wilderness. */
    public static int mobSpawnSeconds = 30;
    /** Most zombies and skeletons on the whole map at once. */
    public static int maxMobs = 24;
    /** Fewest and most zombies or skeletons in a group. */
    public static int mobGroupMin = 2;
    public static int mobGroupMax = 3;
    /** Chance a spawn spot out in the open is used; spots among trees always are. */
    public static double openGroundChance = 0.35;
    /** Blocks a zombie or skeleton notices enemies from, and how far it chases one once it has. */
    public static int mobDetectRange = 10;
    public static int mobChaseRange = 32;
    /** No hostile mob spawns this close to a town center. */
    public static int townSafeRadius = 40;
    /** Out to this far from a town center, fewer hostile mobs spawn the closer they are; past it is wilderness. */
    public static int townRadius = 96;
    public static double mobArmorChance = 0.45;
    public static double skeletonSwordChance = 0.3;

    public static int rtsStateTicks = 2;

    public static boolean replayRecording = true;
    public static int replayStateTicks = 10;
    public static String replayFolder = "replays";
    public static int replayKeep = 100;
    public static int replayDimensionId = 78;

    public static boolean safeModeEnabled = true;
    /** Average milliseconds a tick takes over which, kept up for safeModeEnterSeconds, safe mode comes on. */
    public static int safeModeEnterMs = 45;
    public static int safeModeEnterSeconds = 10;
    /** Average milliseconds a tick takes under which, kept up for safeModeExitSeconds, safe mode goes off. */
    public static int safeModeExitMs = 35;
    public static int safeModeExitSeconds = 30;
    public static int rtsCameraFov = 40;
    public static boolean rtsEdgeScroll = true;
    public static boolean rtsFarTerrain = true;
    public static int rtsFarTerrainKbPerSecond = 256;
    public static int rtsMaxZoomOut = 1000;
    public static int rtsFarTerrainCellPixels = 6;

    /** Bumped when defaults change in a way that should replace what older config files hold. */
    private static final int CONFIG_VERSION = 15;

    public static void synchronizeConfiguration(File configFile) {
        Configuration configuration = new Configuration(configFile);
        Property version = configuration.get(
            Configuration.CATEGORY_GENERAL,
            "configVersion",
            0,
            "Which defaults this file was written with. Leave it alone.");
        int oldVersion = version.getInt();
        if (oldVersion < 2) {
            // These defaults changed; the old values make way for the new ones, and settings that are gone are
            // dropped.
            forget(configuration, "units", "perTeam");
            forget(configuration, "buildings", "farmWorkers");
            forget(configuration, "buildings", "towerDamage");
            forget(configuration, "mobs", "groupExtra");
            forget(configuration, "mobs", "creeperChance");
            forget(configuration, "mobs", "endermen");
        }
        if (oldVersion < 3) {
            // Stone and Metal became Gold; their settings go, and costs come back as Gold.
            for (String category : new String[] { "startingResources", "units", "buildings" }) {
                forgetStoneAndMetal(configuration, category);
            }
        }
        if (oldVersion < 4) {
            // Watch towers shoot as often as archers.
            forget(configuration, "buildings", "towerShotTicks");
        }
        if (oldVersion < 5) {
            // More settlements, animals and mobs; settlements scale with the map.
            forget(configuration, "buildings", "extraSettlements");
            forget(configuration, "buildings", "startingChickens");
            forget(configuration, "buildings", "startingLivestock");
            forget(configuration, "mobs", "spawnSeconds");
            forget(configuration, "mobs", "maxMobs");
            forget(configuration, "mobs", "openGroundChance");
            // Walls became 5 by 5 pieces, bigger, dearer and stronger.
            for (BuildingType type : new BuildingType[] { BuildingType.WALL, BuildingType.WALL_POST,
                BuildingType.GATE }) {
                forget(configuration, "buildings", type.configName + "CostGold");
                forget(configuration, "buildings", type.configName + "Health");
                forget(configuration, "buildings", type.configName + "BuildSeconds");
            }
        }
        if (oldVersion < 6) {
            // Warriors cost gold instead of wood.
            forget(configuration, "units", "costWood");
            forget(configuration, "units", "costGold");
        }
        if (oldVersion < 7) {
            // Ruins became several times as common.
            forget(configuration, "buildings", "ruinEvery");
        }
        if (oldVersion < 8) {
            // Farms soaked up too much damage.
            forget(configuration, "buildings", "farmHealth");
        }
        if (oldVersion < 9) {
            // Favor became scarce and a lesser demon cheap in it, and it no longer costs wood.
            forget(configuration, "units", "priestFavorSeconds");
            forget(configuration, "units", "monkFavorSeconds");
            forget(configuration, "units", "lesserDemonCostWood");
            forget(configuration, "units", "lesserDemonCostFavor");
        }
        if (oldVersion < 10) {
            // Wild gold mines were a little too many.
            forget(configuration, "buildings", "goldMineEvery");
        }
        if (oldVersion < 11) {
            // Quarries became a late, costly building.
            forget(configuration, "buildings", "quarryCostWood");
        }
        if (oldVersion < 13) {
            // Goblins and their axe-throwers became cheaper.
            for (String resource : new String[] { "Food", "Wood", "Gold" }) {
                forget(configuration, "units", "goblinCost" + resource);
                forget(configuration, "units", "goblinThrowerCost" + resource);
            }
        }
        if (oldVersion < 14) {
            // Centaurs cost more favor.
            forget(configuration, "units", "centaurCostFavor");
        }
        if (oldVersion < 15) {
            // Going up a tier became as dear as Age of Mythology's ages.
            for (String resource : new String[] { "Food", "Wood", "Gold" }) {
                forget(configuration, "buildings", "townCenterLevel2Cost" + resource);
                forget(configuration, "buildings", "townCenterLevel3Cost" + resource);
            }
        }
        version.set(CONFIG_VERSION);

        defaultMapSize = configuration.getInt(
            "defaultMapSize",
            Configuration.CATEGORY_GENERAL,
            defaultMapSize,
            64,
            100000,
            "Side length in blocks of the square map a new game is played on.");
        defaultTeamCount = configuration.getInt(
            "defaultTeamCount",
            Configuration.CATEGORY_GENERAL,
            defaultTeamCount,
            0,
            16,
            "Teams in a new lobby, and made by /rts quickgame when no team count is given.");
        allowSelfJoin = configuration.getBoolean(
            "allowSelfJoin",
            Configuration.CATEGORY_GENERAL,
            allowSelfJoin,
            "Whether players who are not ops may join and leave teams themselves.");

        gameDimensionId = configuration.getInt(
            "gameDimensionId",
            Configuration.CATEGORY_GENERAL,
            gameDimensionId,
            2,
            100000,
            "Dimension id of the world games are played in. Change it if another mod uses the same id.");
        wildernessBiomeId = configuration.getInt(
            "wildernessBiomeId",
            Configuration.CATEGORY_GENERAL,
            wildernessBiomeId,
            40,
            255,
            "Biome id of Forinthry's Wilderness. Change it if another mod uses the same id.");
        installShaderPack = configuration.getBoolean(
            "installShaderPack",
            Configuration.CATEGORY_GENERAL,
            installShaderPack,
            "Whether the client puts the War of the Gods shader pack, with a look of its own for each map, in its"
                + " shaderpacks folder when OptiFine is installed, keeping it up to date with the mod. Pick it in"
                + " Video Settings > Shaders. Set on the client.");
        chunkUpdateMillis = configuration.getInt(
            "chunkUpdateMillis",
            Configuration.CATEGORY_GENERAL,
            chunkUpdateMillis,
            0,
            20,
            "Milliseconds of each frame the client may spend building chunks still waiting to be drawn, on top of"
                + " OptiFine's Chunk Updates, so the world fills in quickly under shaders. Only with OptiFine's"
                + " default Chunk Loading; 0 leaves chunks to OptiFine alone. Set on the client.");
        mapMargin = configuration.getInt(
            "mapMargin",
            Configuration.CATEGORY_GENERAL,
            mapMargin,
            0,
            512,
            "Blocks of terrain generated beyond the map edge, sloping down into the sea around the map.");

        for (Resource resource : Resource.GATHERED) {
            startingResources[resource.ordinal()] = configuration.getInt(
                resource.id,
                "startingResources",
                (int) startingResources[resource.ordinal()],
                0,
                Integer.MAX_VALUE,
                "Amount of " + resource.displayName + " each team starts a game with.");
        }

        String units = "units";
        configuration.setCategoryComment(
            units,
            "Units teams train and command: warriors and archers at a barracks, workers at the town center, knights and"
                + " heroes at the knights' fortresses.");
        for (UnitKind kind : UnitKind.values()) {
            long[] cost = unitCosts.get(kind);
            String name = kind == UnitKind.SOLDIER ? "warrior" : kind.displayName.toLowerCase();
            for (Resource resource : Resource.values()) {
                // Costs from before favor have none.
                if (resource.ordinal() >= cost.length) {
                    continue;
                }
                cost[resource.ordinal()] = configuration.getInt(
                    kind.configName.isEmpty() ? "cost" + resource.displayName
                        : kind.configName + "Cost" + resource.displayName,
                    units,
                    (int) cost[resource.ordinal()],
                    0,
                    Integer.MAX_VALUE,
                    resource.displayName + " " + (kind.hero ? name : "a " + name) + " costs to train.");
            }
        }
        unitsPerTeam = configuration.getInt(
            "perTeam",
            units,
            unitsPerTeam,
            0,
            1000,
            "Most units a team can have at once, however many houses it builds.");
        unitHealth = configuration.getInt("health", units, unitHealth, 1, 1000, "Health of a unit; 20 is a player's.");
        archerDamage = configuration.getInt(
            "archerDamage",
            units,
            archerDamage,
            0,
            1000,
            "Damage of an archer's arrow, before upgrades; a crit adds up to half again, as for a player's full draw.");
        arrowRainRange = configuration.getInt(
            "arrowRainRange",
            units,
            arrowRainRange,
            8,
            200,
            "Farthest archers loose arrow rain, in blocks over flat ground. It can be no farther than a player's fully "
                + "drawn bow carries arrows up at the steep angle a volley goes at, about 90.");
        trainSeconds = configuration.getInt(
            "trainSeconds",
            units,
            trainSeconds,
            0,
            3600,
            "Seconds it takes to train one warrior, archer or worker; a knight takes twice as long, a hero four times.");
        demonTempleSeconds = configuration.getInt(
            "demonTempleSeconds",
            units,
            demonTempleSeconds,
            0,
            3600,
            "Seconds summoning a lesser demon takes at a chaos temple.");
        demonCircleSeconds = configuration.getInt(
            "demonCircleSeconds",
            units,
            demonCircleSeconds,
            0,
            3600,
            "Seconds summoning a lesser demon takes at a stone circle, with four dark wizards standing in it.");

        String buildings = "buildings";
        configuration.setCategoryComment(
            buildings,
            "Buildings: the town center every team starts with, the farms, barracks, storehouses, houses, armories,"
                + " towers, walls and town centers workers build, and the settlements and gold mines on the map. Each"
                + " piece of wall, segment or post, costs what a wall does.");
        for (BuildingType type : BuildingType.values()) {
            String name = type.displayName.toLowerCase();
            if (type.buildable || type == BuildingType.GATE) {
                // A gate is made from a wall segment at once, for its cost.
                long[] cost = buildingCost.get(type);
                for (Resource resource : Resource.values()) {
                    if (resource.ordinal() >= cost.length) {
                        continue;
                    }
                    cost[resource.ordinal()] = configuration.getInt(
                        type.configName + "Cost" + resource.displayName,
                        buildings,
                        (int) cost[resource.ordinal()],
                        0,
                        Integer.MAX_VALUE,
                        resource.displayName + " a " + name + " costs.");
                }
            }
            if (type.buildable) {
                buildSeconds.put(
                    type,
                    configuration.getInt(
                        type.configName + "BuildSeconds",
                        buildings,
                        buildSeconds.get(type),
                        0,
                        3600,
                        "Seconds one worker takes to build a " + name + "; more workers build faster."));
            }
            buildingHealth.put(
                type,
                configuration.getInt(
                    type.configName + "Health",
                    buildings,
                    buildingHealth.get(type),
                    1,
                    1000000,
                    "Health of a " + name + ". It is gone when enemies bring it to 0."));
        }
        farmWorkers = configuration
            .getInt("farmWorkers", buildings, farmWorkers, 1, 64, "Most workers that can work one farm at a time.");
        farmYieldSeconds = configuration
            .getInt("farmYieldSeconds", buildings, farmYieldSeconds, 1, 3600, "Seconds between a farm's harvests.");
        farmFood = configuration
            .getInt("farmFood", buildings, farmFood, 0, 100000, "Food each worker at a farm gathers per harvest.");
        quarryWorkers = configuration.getInt(
            "quarryWorkers",
            buildings,
            quarryWorkers,
            1,
            64,
            "Most workers that can work one quarry at a time. A quarry can only be dug into a mined out gold mine.");
        quarryGold = configuration.getInt(
            "quarryGold",
            buildings,
            quarryGold,
            0,
            100000,
            "Gold each worker at a quarry gathers per harvest, for ever; harvests come as often as a farm's.");
        marketLot = configuration
            .getInt("marketLot", buildings, marketLot, 1, 100000, "Food or wood bought or sold at a market at a time.");
        marketBasePrice = configuration.getInt(
            "marketBasePrice",
            buildings,
            marketBasePrice,
            1,
            100000,
            "Gold a lot of food or wood is worth at the market at first, and what prices drift back to.");
        marketFee = configuration.getInt(
            "marketFee",
            buildings,
            marketFee,
            0,
            99,
            "Percent over the price a team pays to buy a lot at the market, and under it a team gets to sell one.");
        marketPriceStep = configuration.getInt(
            "marketPriceStep",
            buildings,
            marketPriceStep,
            0,
            100000,
            "Gold the price of food or wood goes up for each lot a team buys, and down for each it sells.");
        marketMinPrice = configuration.getInt(
            "marketMinPrice",
            buildings,
            marketMinPrice,
            1,
            100000,
            "Lowest a market price falls, however much is sold.");
        marketMaxPrice = configuration.getInt(
            "marketMaxPrice",
            buildings,
            marketMaxPrice,
            1,
            1000000,
            "Highest a market price climbs, however much is bought.");
        marketRecoveryPerMinute = configuration.getInt(
            "marketRecoveryPerMinute",
            buildings,
            marketRecoveryPerMinute,
            0,
            100000,
            "Gold a minute market prices drift back towards the starting price while nobody trades.");
        townCenterPopulation = configuration.getInt(
            "townCenterPopulation",
            buildings,
            townCenterPopulation,
            0,
            1000,
            "Units a town center houses; each level above the first houses half as many again.");
        housePopulation = configuration.getInt(
            "housePopulation",
            buildings,
            housePopulation,
            0,
            1000,
            "Units a house houses; its second level houses half as many again.");
        upgradeSeconds = configuration.getInt(
            "upgradeSeconds",
            buildings,
            upgradeSeconds,
            0,
            3600,
            "Seconds a building takes to go up to level 2; level 3 takes twice as long. The town center has its own.");
        townCenterLevel2Seconds = configuration.getInt(
            "townCenterLevel2Seconds",
            buildings,
            townCenterLevel2Seconds,
            0,
            3600,
            "Seconds the town center takes to go up to level 2, taking its team into Tier II.");
        townCenterLevel3Seconds = configuration.getInt(
            "townCenterLevel3Seconds",
            buildings,
            townCenterLevel3Seconds,
            0,
            3600,
            "Seconds the town center takes to go up to level 3, taking its team into Tier III.");
        repairTimeMultiplier = configuration.getInt(
            "repairTimeMultiplier",
            buildings,
            repairTimeMultiplier,
            1,
            100,
            "How many times as long workers take to repair a building's whole health as to build it.");
        for (Resource resource : Resource.GATHERED) {
            townCenterLevel2Cost[resource.ordinal()] = configuration.getInt(
                "townCenterLevel2Cost" + resource.displayName,
                buildings,
                (int) townCenterLevel2Cost[resource.ordinal()],
                0,
                Integer.MAX_VALUE,
                resource.displayName + " the town center costs to go up to level 2.");
            townCenterLevel3Cost[resource.ordinal()] = configuration.getInt(
                "townCenterLevel3Cost" + resource.displayName,
                buildings,
                (int) townCenterLevel3Cost[resource.ordinal()],
                0,
                Integer.MAX_VALUE,
                resource.displayName + " the town center costs to go up to level 3.");
        }
        towerRange = configuration.getInt(
            "towerRange",
            buildings,
            towerRange,
            1,
            64,
            "Blocks a watch tower or a town center sees and shoots enemies at.");
        towerDamage = configuration.getInt(
            "towerDamage",
            buildings,
            towerDamage,
            0,
            1000,
            "Damage of a tower's arrow, before upgrades. Arrows fly as a player's fully drawn bow shoots them, and a"
                + " crit adds up to half again.");
        towerShotTicks = configuration.getInt(
            "towerShotTicks",
            buildings,
            towerShotTicks,
            5,
            1200,
            "Ticks between the shots of a watch tower or a town center.");
        priestFavorSeconds = configuration.getInt(
            "priestFavorSeconds",
            units,
            priestFavorSeconds,
            1,
            3600,
            "Seconds a chaos priest praying at a chaos temple takes to earn its team a favor; a temple has room for 5.");
        monkFavorSeconds = configuration.getInt(
            "monkFavorSeconds",
            units,
            monkFavorSeconds,
            1,
            3600,
            "Seconds a monk takes to earn its team a favor, wherever it is.");
        goblinPriestFavorSeconds = configuration.getInt(
            "goblinPriestFavorSeconds",
            units,
            goblinPriestFavorSeconds,
            1,
            3600,
            "Seconds a goblin priest praying at a Bandos temple takes to earn its team a favor; a temple has room for 5.");
        armadylPriestFavorSeconds = configuration.getInt(
            "armadylPriestFavorSeconds",
            units,
            armadylPriestFavorSeconds,
            1,
            3600,
            "Seconds a priest of Armadyl praying at his temple takes to earn its team a favor; a temple has room for 5.");
        armadylPriestHighFavorSeconds = configuration.getInt(
            "armadylPriestHighFavorSeconds",
            units,
            armadylPriestHighFavorSeconds,
            1,
            3600,
            "Seconds a priest of Armadyl takes to earn a favor at a temple of his standing on high ground.");
        justiceFavor = configuration.getInt(
            "justiceFavor",
            units,
            justiceFavor,
            0,
            100,
            "Favor Armadyl grants a team for each enemy it kills who attacked it first; 0 for none.");
        justiceSeconds = configuration.getInt(
            "justiceSeconds",
            units,
            justiceSeconds,
            1,
            3600,
            "Seconds after an enemy attacks an Armadyl team within which killing it earns Armadyl's favor.");
        justiceSecondsDivineLaw = configuration.getInt(
            "justiceSecondsDivineLaw",
            units,
            justiceSecondsDivineLaw,
            1,
            3600,
            "As justiceSeconds, once the team has researched divine law.");
        armadylHighGround = configuration.getInt(
            "armadylHighGround",
            buildings,
            armadylHighGround,
            0,
            256,
            "Blocks above the ground round it one of Armadyl's buildings has to stand for its towers to shoot farther"
                + " and its temple to pray faster.");
        highTowerRange = configuration.getInt(
            "highTowerRange",
            buildings,
            highTowerRange,
            0,
            64,
            "Blocks farther one of Armadyl's towers shoots on high ground.");
        killsPerFavor = configuration.getInt(
            "killsPerFavor",
            units,
            killsPerFavor,
            1,
            1000,
            "Enemy units a Bandos team kills near one of its goblin priests for each favor Bandos grants.");
        mobKillsPerFavor = configuration.getInt(
            "mobKillsPerFavor",
            units,
            mobKillsPerFavor,
            1,
            1000,
            "Wild mobs a Bandos team kills near one of its goblin priests for each favor Bandos grants.");
        razeFavor = configuration.getInt(
            "razeFavor",
            units,
            razeFavor,
            0,
            100,
            "Favor Bandos grants a team for each enemy building its units destroy.");
        warFavorRange = configuration.getInt(
            "warFavorRange",
            units,
            warFavorRange,
            1,
            128,
            "Blocks from one of its goblin priests within which a Bandos team's kills earn favor.");
        maxFavor = configuration.getInt(
            "maxFavor",
            units,
            maxFavor,
            0,
            100000,
            "The most favor a team can hold; what its priests and monks earn beyond it is lost.");
        guardTowerRange = configuration.getInt(
            "guardTowerRange",
            buildings,
            guardTowerRange,
            0,
            64,
            "Blocks guard towers see and shoot farther than watch towers.");
        fortressArrows = configuration.getInt(
            "fortressArrows",
            buildings,
            fortressArrows,
            1,
            32,
            "Arrows a knights' fortress shoots at once, each at another of the nearest enemies.");
        fortressRange = configuration.getInt(
            "fortressRange",
            buildings,
            fortressRange,
            1,
            64,
            "Blocks a knights' fortress sees and shoots enemies at.");
        woodPerLog = configuration
            .getInt("woodPerLog", buildings, woodPerLog, 1, 10000, "Wood each log of a tree is worth.");
        treeWoodMin = configuration
            .getInt("treeWoodMin", buildings, treeWoodMin, 1, 100000, "Least wood a tree holds.");
        treeWoodMax = configuration.getInt("treeWoodMax", buildings, treeWoodMax, 1, 100000, "Most wood a tree holds.");
        mushroomFood = configuration
            .getInt("mushroomFood", buildings, mushroomFood, 1, 100000, "Food in a mushroom of Forinthry.");
        chopWood = configuration
            .getInt("chopWood", buildings, chopWood, 1, 10000, "Wood a worker chops off a tree at a time.");
        chopSeconds = configuration
            .getInt("chopSeconds", buildings, chopSeconds, 1, 3600, "Seconds a worker takes to chop that much.");
        goldMineGold = configuration.getInt(
            "goldMineGold",
            buildings,
            goldMineGold,
            1,
            1000000,
            "Gold a gold mine holds when a game starts. Coal mines hold 0.6 times as much, iron 0.8, adamantite 1.3"
                + " and runite 1.6, and every mine mineExtraGold on top.");
        mineExtraGold = configuration.getInt(
            "mineExtraGold",
            buildings,
            mineExtraGold,
            0,
            1000000,
            "Gold every mining site holds on top of its share of goldMineGold, whatever its ore.");
        mineGold = configuration.getInt(
            "mineGold",
            buildings,
            mineGold,
            1,
            100000,
            "Gold a worker mines from a gold mine per mineSeconds.");
        mineSeconds = configuration
            .getInt("mineSeconds", buildings, mineSeconds, 1, 3600, "Seconds a worker takes to mine mineGold gold.");
        settlementEvery = configuration.getInt(
            "settlementEvery",
            buildings,
            settlementEvery,
            32,
            100000,
            "Blocks of map width for each settlement laid out for each team on a new map, besides the ones the teams"
                + " start on: 250 gives a 1000 block map 4 more for each team. Each team gets at least one. Workers"
                + " can raise a town center on any settlement nobody holds.");
        extraGoldMines = configuration.getInt(
            "extraGoldMines",
            buildings,
            extraGoldMines,
            0,
            64,
            "Gold mines laid out on each new map for each team between its town center and the middle, besides the"
                + " one by each settlement and the wild ones.");
        goldMineEvery = configuration.getInt(
            "goldMineEvery",
            buildings,
            goldMineEvery,
            0,
            100000,
            "Blocks of map width for each wild gold mine laid out for each team on a new map, spread over its side of"
                + " the map away from any settlement: 150 gives a 1000 block map 7 for each team. 0 for none.");
        startingChickens = configuration.getInt(
            "startingChickens",
            buildings,
            startingChickens,
            0,
            32,
            "Chickens that graze near each team's first town center on a new map.");
        startingLivestock = configuration.getInt(
            "startingLivestock",
            buildings,
            startingLivestock,
            0,
            32,
            "Pigs, cows or sheep (the same for every team) that graze near each team's first town center on a new map.");
        herdEvery = configuration.getInt(
            "herdEvery",
            buildings,
            herdEvery,
            16,
            100000,
            "Blocks of map width for each wild herd of chickens, pigs, cows or sheep laid out for each team on a new"
                + " map, spread over its side of the map.");
        ruinEvery = configuration.getInt(
            "ruinEvery",
            buildings,
            ruinEvery,
            0,
            100000,
            "One site of old ruins (crumbled walls, broken towers, chapels, huts, graveyards and more, sometimes a few"
                + " small ones together) for every so many blocks square of a new map, scattered at random away from"
                + " where teams start, settlements and the river: 64 gives a 1000 block map about 250. Some are haunted"
                + " by spiders or the undead. 0 for none.");
        carryCapacity = configuration.getInt(
            "carryCapacity",
            buildings,
            carryCapacity,
            1,
            100000,
            "Resources a worker carries before taking them to the town center or a storehouse.");
        unitBuildingDamage = configuration.getInt(
            "unitDamage",
            buildings,
            unitBuildingDamage,
            0,
            100000,
            "Health a building loses to one hit of an enemy warrior; an archer's arrow does half.");
        blockBreakDamage = configuration.getInt(
            "blockBreakDamage",
            buildings,
            blockBreakDamage,
            0,
            100000,
            "Health a building loses when an enemy player breaks one of its blocks. The block comes back.");

        explosionBuildingDamage = configuration.getInt(
            "explosionDamage",
            buildings,
            explosionBuildingDamage,
            0,
            100000,
            "Health a building loses to a creeper exploding right next to it; less the further off it goes off.");
        explosionProtection = configuration.getInt(
            "explosionProtection",
            buildings,
            explosionProtection,
            0,
            16,
            "Blocks around a building where explosions break nothing; the building only loses health.");
        trebuchetBuildingDamage = configuration.getInt(
            "trebuchetDamage",
            buildings,
            trebuchetBuildingDamage,
            0,
            100000,
            "Health an enemy building loses to a trebuchet's stone bursting on it; less toward the edge of the burst.");
        trebuchetCraters = configuration.getBoolean(
            "trebuchetCraters",
            buildings,
            trebuchetCraters,
            "Whether a trebuchet's stone blows a crater in the ground as TNT does. Craters by water can trap units.");
        torchWood = configuration
            .getInt("torchWood", buildings, torchWood, 0, 100000, "Wood each torch a worker puts up costs.");

        String hunting = "hunting";
        configuration.setCategoryComment(
            hunting,
            "Workers hunt cows, pigs, sheep and chickens, then carve food off the carcass and carry it home.");
        cowFood = configuration.getInt("cowFood", hunting, cowFood, 0, 100000, "Food a cow leaves.");
        pigFood = configuration.getInt("pigFood", hunting, pigFood, 0, 100000, "Food a pig leaves.");
        sheepFood = configuration.getInt("sheepFood", hunting, sheepFood, 0, 100000, "Food a sheep leaves.");
        chickenFood = configuration.getInt("chickenFood", hunting, chickenFood, 0, 100000, "Food a chicken leaves.");
        huntFood = configuration
            .getInt("carveFood", hunting, huntFood, 1, 10000, "Food a worker carves off a carcass at a time.");
        huntSeconds = configuration
            .getInt("carveSeconds", hunting, huntSeconds, 1, 3600, "Seconds a worker takes to carve that much.");

        String games = "games";
        configuration.setCategoryComment(games, "What happens when a new game starts.");
        autoAssignTeams = configuration.getBoolean(
            "autoAssignTeams",
            games,
            autoAssignTeams,
            "Whether players are put on the smallest team when a game starts, and when they join without a team.");
        rain = configuration.getBoolean("rain", games, rain, "Whether it ever rains on the game map.");
        startTime = configuration.getInt(
            "startTime",
            games,
            startTime,
            0,
            23999,
            "Time of day each new game starts at, in ticks: 0 is sunrise, 6000 noon, 13000 nightfall.");
        defeatCountdownSeconds = configuration.getInt(
            "defeatCountdownSeconds",
            games,
            defeatCountdownSeconds,
            10,
            3600,
            "Seconds a team that lost its last town center has to raise a new one before it is defeated. A team with"
                + " no town center and no workers is defeated at once.");

        String mobs = "mobs";
        configuration.setCategoryComment(mobs, "Hostile mobs on the game map.");
        townSafeRadius = configuration.getInt(
            "townSafeRadius",
            mobs,
            townSafeRadius,
            0,
            1000,
            "No zombies or skeletons spawn this close to a town center.");
        townRadius = configuration.getInt(
            "townRadius",
            mobs,
            townRadius,
            0,
            2000,
            "Between townSafeRadius and this far from a town center, fewer zombies and skeletons spawn the closer"
                + " it is. Further out is wilderness.");
        mobSpawnSeconds = configuration.getInt(
            "spawnSeconds",
            mobs,
            mobSpawnSeconds,
            1,
            3600,
            "Seconds between tries at spawning a group of zombies or skeletons in the wilderness, day or night."
                + " Nothing else hostile spawns.");
        maxMobs = configuration
            .getInt("maxMobs", mobs, maxMobs, 0, 1000, "Most zombies and skeletons on the whole map at once.");
        mobGroupMin = configuration
            .getInt("groupMin", mobs, mobGroupMin, 1, 16, "Fewest zombies or skeletons in a group.");
        mobGroupMax = configuration
            .getInt("groupMax", mobs, mobGroupMax, 1, 16, "Most zombies or skeletons in a group.");
        openGroundChance = configuration
            .get(
                mobs,
                "openGroundChance",
                openGroundChance,
                "Chance a group may spawn out in the open, 0 to 1; among trees they always may.")
            .getDouble();
        mobDetectRange = configuration.getInt(
            "detectRange",
            mobs,
            mobDetectRange,
            1,
            128,
            "Blocks a zombie or skeleton notices players and units from.");
        mobChaseRange = configuration.getInt(
            "chaseRange",
            mobs,
            mobChaseRange,
            1,
            128,
            "Blocks a zombie or skeleton follows an enemy once it has noticed one.");
        mobArmorChance = configuration
            .get(mobs, "armorChance", mobArmorChance, "Chance a zombie or skeleton spawns wearing armor, 0 to 1.")
            .getDouble();
        skeletonSwordChance = configuration
            .get(
                mobs,
                "skeletonSwordChance",
                skeletonSwordChance,
                "Chance a skeleton carries a sword instead of a bow.")
            .getDouble();

        String web = "web";
        configuration.setCategoryComment(web, "The web map players open in a browser with a link from /rts web.");
        webEnabled = configuration.getBoolean("enabled", web, webEnabled, "Whether to run the web map server.");
        webBindAddress = configuration.getString(
            "bindAddress",
            web,
            webBindAddress,
            "Address the web server listens on. 0.0.0.0 listens on every network interface.");
        webPort = configuration
            .getInt("port", web, webPort, 1, 65535, "TCP port of the web server. Open or publish it next to 25565.");
        webPublicUrl = configuration.getString(
            "publicUrl",
            web,
            webPublicUrl,
            "Address players' browsers reach the web server on, used in /rts web links, such as"
                + " http://play.example.com:8124. Empty means http://localhost:<port>, which only works on the"
                + " server machine itself.");
        webLinkMinutes = configuration.getInt(
            "linkMinutes",
            web,
            webLinkMinutes,
            1,
            1440,
            "Minutes a /rts web link stays valid. Links work once.");
        webSessionHours = configuration.getInt(
            "sessionHours",
            web,
            webSessionHours,
            1,
            8760,
            "Hours a browser stays logged in after opening a link. Restarting the server logs everyone out.");
        webRenderBudgetMs = configuration.getInt(
            "renderBudgetMs",
            web,
            webRenderBudgetMs,
            1,
            40,
            "Milliseconds per server tick spent drawing the map. A new map fills in faster with more, at some cost"
                + " to tick rate.");

        webStateTicks = configuration.getInt(
            "stateTicks",
            web,
            webStateTicks,
            1,
            100,
            "Server ticks between live updates of units, players and buildings sent to browsers. 1 is every tick,"
                + " 20 times a second, the fastest the game itself changes.");

        String rts = "rts";
        configuration.addCustomCategoryComment(
            rts,
            "The in-game RTS view, which players open with V (rebindable under Controls). The camera settings only"
                + " matter in a player's own client config.");
        rtsStateTicks = configuration.getInt(
            "stateTicks",
            rts,
            rtsStateTicks,
            1,
            100,
            "Server ticks between live updates of units, players and buildings sent to players in the RTS view.");
        rtsCameraFov = configuration.getInt(
            "cameraFov",
            rts,
            rtsCameraFov,
            20,
            90,
            "Field of view of the RTS camera, in degrees. Lower looks flatter, more like the web map.");
        rtsEdgeScroll = configuration.getBoolean(
            "edgeScroll",
            rts,
            rtsEdgeScroll,
            "Whether the RTS camera moves when the mouse touches the edge of the window.");
        rtsFarTerrain = configuration.getBoolean(
            "farTerrain",
            rts,
            rtsFarTerrain,
            "Whether players in the RTS view are sent the surface of the whole map, so they see it all, in less detail"
                + " the farther it is, beyond the chunks their client has. Set on the server.");
        rtsFarTerrainKbPerSecond = configuration.getInt(
            "farTerrainKbPerSecond",
            rts,
            rtsFarTerrainKbPerSecond,
            16,
            65536,
            "Most kilobytes a second of map surface the server sends each player in the RTS view. The whole map goes"
                + " once, nearest first, then only what changes.");
        rtsMaxZoomOut = configuration.getInt(
            "maxZoomOut",
            rts,
            rtsMaxZoomOut,
            64,
            4000,
            "Farthest the RTS camera stands back, in blocks, once the server sends the map's surface. Without it the"
                + " camera stays within the client's render distance.");
        rtsFarTerrainCellPixels = configuration.getInt(
            "farTerrainCellPixels",
            rts,
            rtsFarTerrainCellPixels,
            2,
            32,
            "How coarse the map's surface beyond the loaded chunks is drawn: about this many pixels across each of its"
                + " squares. Lower is finer and slower.");

        String performance = "performance";
        configuration.addCustomCategoryComment(
            performance,
            "Safe mode, which eases the server's load while its ticks run long: units not fighting look for work and"
                + " plan their way half as often, AI players think half as often, live updates go out half as often"
                + " and no wilderness mobs spawn. A tick should take 50 milliseconds at most, for 20 ticks a second.");
        safeModeEnabled = configuration.getBoolean(
            "safeMode",
            performance,
            safeModeEnabled,
            "Whether safe mode comes on by itself when the server falls behind.");
        safeModeEnterMs = configuration.getInt(
            "safeModeEnterMs",
            performance,
            safeModeEnterMs,
            10,
            1000,
            "Average milliseconds per tick over which safe mode comes on, once kept up for safeModeEnterSeconds.");
        safeModeEnterSeconds = configuration.getInt(
            "safeModeEnterSeconds",
            performance,
            safeModeEnterSeconds,
            1,
            600,
            "Seconds ticks must run long before safe mode comes on.");
        safeModeExitMs = configuration.getInt(
            "safeModeExitMs",
            performance,
            safeModeExitMs,
            5,
            1000,
            "Average milliseconds per tick under which safe mode goes off, once kept up for safeModeExitSeconds. Keep"
                + " it below safeModeEnterMs.");
        safeModeExitSeconds = configuration.getInt(
            "safeModeExitSeconds",
            performance,
            safeModeExitSeconds,
            1,
            600,
            "Seconds ticks must run quick before safe mode goes off.");

        String replays = "replays";
        configuration.addCustomCategoryComment(
            replays,
            "Every game is recorded to a replay that can be watched again afterwards, on the web map or in game"
                + " (/rts replay), with a summary of the game beside it for balancing.");
        replayRecording = configuration
            .getBoolean("record", replays, replayRecording, "Whether to record every game to a replay.");
        replayStateTicks = configuration.getInt(
            "stateTicks",
            replays,
            replayStateTicks,
            2,
            40,
            "Server ticks between the states a replay records. 10 is twice a second; fewer makes smoother replays and"
                + " bigger files.");
        replayFolder = configuration.getString(
            "folder",
            replays,
            replayFolder,
            "Folder replays are saved in and played from, relative to the game's folder unless absolute: the server's"
                + " folder on a dedicated server, the client's game folder in singleplayer. Kept outside the world"
                + " folder, as each new game's world replaces the last.");
        replayKeep = configuration.getInt(
            "keep",
            replays,
            replayKeep,
            0,
            100000,
            "How many replays to keep; the oldest are deleted beyond that. 0 keeps every one.");
        replayDimensionId = configuration.getInt(
            "dimensionId",
            replays,
            replayDimensionId,
            2,
            Integer.MAX_VALUE,
            "Dimension id of the world replays are watched in. Change it only if another mod uses it.");

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }

    private static void forgetStoneAndMetal(Configuration configuration, String category) {
        if (!configuration.hasCategory(category)) {
            return;
        }
        ConfigCategory settings = configuration.getCategory(category);
        for (String key : new ArrayList<>(settings.keySet())) {
            String name = key.toLowerCase();
            if (name.endsWith("stone") || name.endsWith("metal")) {
                settings.remove(key);
            }
        }
    }

    private static void forget(Configuration configuration, String category, String key) {
        if (configuration.hasCategory(category)) {
            configuration.getCategory(category)
                .remove(key);
        }
    }
}
