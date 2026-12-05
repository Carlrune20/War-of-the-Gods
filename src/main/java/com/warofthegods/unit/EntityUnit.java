package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.EntityAISwimming;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.pathfinding.PathNavigate;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.DamageSource;
import net.minecraft.util.IIcon;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.WarOfTheGods;
import com.warofthegods.building.Buildings;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.GoldMine;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Resource;
import com.warofthegods.game.SafeMode;
import com.warofthegods.game.Spell;
import com.warofthegods.game.Team;
import com.warofthegods.game.Tree;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.rts.AttackAlerts;
import com.warofthegods.rts.Commanders;
import com.warofthegods.web.WebMap;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * A unit of a team, with the player model in its team's skin. Soldiers carry a sword or a bow and follow orders from
 * the web map: walk somewhere, attack something, or stand guard, in which case they fight enemies and enemy buildings
 * that come close and walk back to their post afterwards. Workers never fight: they walk, build at building sites,
 * work farms, mine gold, chop trees and hunt animals, carrying what they gather to the nearest town hall or
 * storehouse whenever their hands are full. Swords and tools are stone in Age I, iron in Age II and diamond in Age
 * III; workers hold the tool for the job they are at, and what they carry only on the way to a store.
 *
 * <p>
 * Walking uses vanilla pathfinding in legs of at most {@link #LEG} blocks toward the goal, since vanilla paths only
 * reach a few dozen blocks. Long-range planning comes later.
 */
public class EntityUnit extends EntityCreature {

    public enum Order {
        IDLE,
        MOVE,
        ATTACK,
        /** A worker building at a building site, or on its way there. */
        BUILD,
        /** A worker working at a farm, or carrying what it gathered there to a store. */
        WORK,
        /** A soldier attacking an enemy building. */
        ATTACK_BUILDING,
        /** A worker chopping a tree, or carrying the wood to a store. */
        CHOP,
        /** A worker putting up torches. */
        LIGHT,
        /** A worker hunting an animal, carving food off its carcass, or carrying the food to a store. */
        HUNT,
        /** Keeping its place in formation behind a player. */
        FOLLOW,
        /** A worker mining a gold mine, or carrying the gold to a store. */
        MINE,
        /** A trebuchet rolling in range of a spot to throw a stone at it, once. */
        BOMBARD
    }

    /** How a unit fights when it has no orders to: how far it looks for enemies and how far it chases them. */
    public enum Stance {

        /** Looks further, and chases enemies far from its post. */
        AGGRESSIVE("aggressive", "Aggressive", 1.5, 40),
        /** Fights what comes near, and goes back to its post. */
        DEFENSIVE("defensive", "Defensive", 1, 20),
        /** Never leaves its spot: fights only what it can reach from there. */
        HOLD("hold", "Hold ground", 1, 0),
        /** Never fights unless ordered, not even back. */
        PASSIVE("passive", "Passive", 0, 0);

        public final String id;
        public final String displayName;
        final double rangeFactor;
        final double chaseRange;

        Stance(String id, String displayName, double rangeFactor, double chaseRange) {
            this.id = id;
            this.displayName = displayName;
            this.rangeFactor = rangeFactor;
            this.chaseRange = chaseRange;
        }

        public static Stance byId(String id) {
            for (Stance stance : values()) {
                if (stance.id.equalsIgnoreCase(id) || stance.name()
                    .equalsIgnoreCase(id)) {
                    return stance;
                }
            }
            return null;
        }
    }

    /** Blocks walked per path before planning the next one. */
    private static final double LEG = 24;
    /** How close a unit has to get to where it was sent. */
    private static final double ARRIVED = 1.5;
    /** Range at which guarding units notice enemies. */
    private static final double GUARD_RANGE = 10;
    /** Times in a row a unit may fail to make progress before it gives up on an order. */
    private static final int MAX_STALLS = 6;
    private static final double SPEED = 1.0;
    /**
     * Movement speed: a mob's walking pace goes with the square of it, and at this it walks as fast as a player,
     * about 4.3 blocks a second.
     */
    private static final double MOVEMENT_SPEED = 0.316;
    /** Ticks an archer draws its bow for, as long as a player takes to draw one fully. */
    private static final int DRAW_TICKS = 20;
    /** How much faster than a warrior a rider goes. */
    private static final double MOUNTED_SPEED = 1.5;
    /**
     * How wide a rider and its horse are. Wider than a man, but not so wide that it needs paths two blocks across;
     * the height stays a man's, so it fits under what a man does.
     */
    private static final float MOUNTED_WIDTH = 0.9F;
    /** How tall a centaur stands, to the top of its head. */
    private static final float CENTAUR_HEIGHT = 2.4F;
    /** Ticks a rider has to be on the move before arrows start to miss it, and how often they then miss. */
    private static final int MOUNTED_DODGE_TICKS = 20;
    private static final float MOUNTED_DODGE_CHANCE = 0.5F;
    /** What arrows that hit a rider do, and blows up close, as a share of their damage. */
    private static final float MOUNTED_ARROW_DAMAGE = 0.75F;
    private static final float MOUNTED_MELEE_DAMAGE = 1.25F;
    /** How much harder a Zamorak mage's fire strikes than a dark wizard's. */
    private static final int MAGE_EXTRA_DAMAGE = 4;
    /**
     * A lesser demon hurls a fireball between its blows every so often, at least and at most this many ticks apart:
     * the fireball's damage, how far it throws one and how long it takes to wind up.
     */
    private static final int FIREBALL_MIN_TICKS = 200;
    private static final int FIREBALL_MAX_TICKS = 300;
    private static final float FIREBALL_DAMAGE = 10;
    private static final double FIREBALL_RANGE = 16;
    private static final int FIREBALL_WINDUP = 12;
    /** Ticks an archer waits after a shot before drawing again. */
    private static final int ARCHER_REST = 10;
    /**
     * A trebuchet takes aim for so many ticks, lets the arm swing, lets the stone go so many ticks into the swing, and
     * winds the arm back down for so many ticks after a throw before it can aim again.
     */
    private static final int TREBUCHET_AIM = 30;
    public static final int TREBUCHET_RELEASE = 8;
    public static final int TREBUCHET_RELOAD = 160;
    /**
     * How tall a trebuchet is to bump into and find its way under; it is only as wide as a rider, to fit through the
     * gaps a rider does, though it is drawn much bigger.
     */
    private static final float TREBUCHET_HEIGHT = 4.0F;
    /**
     * How wide and tall a trebuchet is to hit, click on and stop short of, nearer the size it is drawn: its frame is
     * seven blocks by eleven and its towers ten high.
     */
    private static final float TREBUCHET_HIT_WIDTH = 6.0F;
    private static final float TREBUCHET_HIT_HEIGHT = 9.0F;
    /** Damage a worker's hit does to an animal it hunts. */
    private static final float HUNT_DAMAGE = 5;
    /** How far a worker looks for another animal once a carcass is eaten up. */
    private static final double NEXT_PREY_RANGE = 24;
    /** How close a worker has to be to a carcass to carve it. */
    private static final double CARVE_REACH = 1.8;
    /** How far a target may move off before archers stop heading for the spots they were given to shoot from. */
    private static final double SPOT_DRIFT = 6;
    /** How far from its post a guarding unit follows whoever hit it, unless its stance lets it chase further. */
    private static final double PURSUIT_RANGE = 48;

    /** Swords, axes, pickaxes and hoes: stone, then iron and diamond as the team researches them. */
    private static final Item[] SWORDS = { Items.stone_sword, Items.iron_sword, Items.diamond_sword };
    private static final Item[] AXES = { Items.stone_axe, Items.iron_axe, Items.diamond_axe };
    private static final Item[] PICKAXES = { Items.stone_pickaxe, Items.iron_pickaxe, Items.diamond_pickaxe };
    private static final Item[] HOES = { Items.stone_hoe, Items.iron_hoe, Items.diamond_hoe };
    /** How far archers shoot, before upgrades. */
    public static final double ARCHER_RANGE = 14;
    /** How far archers shoot at buildings. */
    private static final double ARCHER_BUILDING_RANGE = 9;
    /** How close a worker has to be to the foot of a tree to chop it: a player's reach. */
    private static final double CHOP_REACH = 4.5;
    /** How close to the foot of a tree a worker touching its leaves can chop it from. */
    private static final double LEAVES_REACH = 8;
    /** How close a worker has to be to where a torch goes. */
    private static final double TORCH_REACH = 2.5;
    /** How close a worker has to be to a gold mine's rock to mine it. */
    private static final double MINE_REACH = 2.5;
    /** How far a worker looks for the next gold mine once one is mined out. */
    private static final int NEXT_MINE_RANGE = 64;
    /** How far round a storehouse it has just put up a worker looks for a tree or gold mine to work. */
    private static final int STORE_GATHER_RANGE = 32;
    /** How far a worker looks for the next tree once one falls. */
    private static final int NEXT_TREE_RANGE = 14;

    private static final int WATCH_COLOR = 20;
    private static final int WATCH_KIND = 21;
    private static final int WATCH_FACTION = 22;
    private static final int WATCH_DRAWING = 23;
    private static final int WATCH_PRAYER = 24;
    /** How many stones a trebuchet has thrown, counting round past 127, so clients see each throw and swing its arm. */
    private static final int WATCH_THROWS = 25;
    /**
     * How far its team has made it elite, for its look: 0 not, 1 elite (an Elite Black Knight, a Justiciar, a greater
     * demon), 2 a black demon; well clear of the ids above for others to add to.
     */
    private static final int WATCH_ELITE = 29;
    /**
     * Which look it wears, picked at random when it is trained, for kinds that come in several (see UnitLooks): a
     * number its kind's count of looks is taken from, so a kind may have more looks later and old units still wear one.
     */
    private static final int WATCH_LOOK = 30;
    /** How many looks it may pick among, as many as a byte holds above 0: any kind's count of looks is fewer. */
    private static final int LOOK_RANGE = 128;
    /** Health and damage an Elite Black Knight or a Justiciar has over a plain knight. */
    private static final int ELITE_HEALTH = 20;
    private static final int ELITE_DAMAGE = 3;
    /** How much tougher Armadyl's armour makes an aviansie. */
    private static final double ARMOUR_HEALTH_FACTOR = 1.5;
    /** How far round where Skree's spells land they hit. */
    private static final double SKREE_SPLASH = 2;
    /** How far below it a target has to be for an archer of Armadyl or an aviansie ranger to shoot it from above. */
    private static final double HIGH_SHOT = 4;
    /** What an unarmed goblin's punch does to a unit, half a warrior's blow before upgrades. */
    private static final double PUNCH_DAMAGE = 0.5;
    /** Times less an unarmed goblin's punch does to a building than an armed goblin's axe. */
    private static final int PUNCH_BUILDING_DIVISOR = 3;
    /** Health and damage a greater demon, then a black demon, has over a lesser demon. */
    private static final int[] DEMON_HEALTH = { 0, 40, 100 };
    private static final int[] DEMON_DAMAGE = { 0, 3, 6 };
    /** How much harder a hero hits a myth unit. */
    private static final float HERO_VS_MYTH_DAMAGE = 2.0F;
    /** How much harder a hobgoblin's spear hits a rider or a centaur. */
    private static final float SPEAR_VS_RIDERS = 2.0F;
    /** Ticks the computer waits after switching a hero's prayer before it switches again. */
    private static final int AI_PRAYER_SWITCH_TICKS = 100;

    private String teamId = "";
    private UnitKind kind = UnitKind.SOLDIER;
    private int number;
    /** Which look it wears, 0 to 127, picked at random when it is trained (see WATCH_LOOK). */
    private int look;
    /** Its name in logs and admin commands, with team and number: Red goblin 82. */
    private String label = "";
    /** The foot of the trunk of the tree a worker chops. */
    private int treeX;
    private int treeY;
    private int treeZ;
    private int chopTicks;
    /** Whether the tree it last chopped was a mushroom, so it looks for another of those next; null if none. */
    private Boolean harvesting;
    /** The gold mine a worker mines. */
    private int mineId;
    private int mineTicks;
    /** Where a worker still has to put torches, in order: x, y, z each. */
    private final List<int[]> torches = new ArrayList<>();
    private Order order = Order.IDLE;
    private Stance stance = Stance.DEFENSIVE;
    /** The protection prayer it has up, if its kind can pray. */
    private Prayer prayer = Prayer.NONE;
    /** Ticks before the computer switches the prayer again. */
    private int prayerSwitchTicks;
    /** The tick a protected hit landed on, during which nothing knocks the unit back. */
    private int steadyTick = -1;
    /** Ticks in a row it has been on the move; a rider that has been for a while is hard to hit with arrows. */
    private int movingTicks;
    private double goalX;
    private double goalZ;
    private double postX;
    private double postZ;
    private boolean hasPost;
    /** The unit or player an attack order is against, kept across restarts. */
    private UUID targetId;
    private EntityLivingBase target;
    /** Whether the target was picked up while guarding rather than ordered. */
    private boolean defending;
    /** Whether the target picked up while guarding is one that hit the unit, which it follows further. */
    private boolean provoked;
    /** Enemies to attack one after another once the target is down, from a shift-click or an attack box. */
    private final List<UUID> attackQueue = new ArrayList<>();
    /** Whether the unit is on an attack move: going to x, z, fighting whatever enemies it meets on the way. */
    private boolean attackMove;
    private double attackMoveX;
    private double attackMoveZ;
    /**
     * Where to walk next, one after another, once at the goal of the move it is on, from shift-clicks: x, z and 1 for
     * an attack move or 0; not saved.
     */
    private final List<double[]> moveQueue = new ArrayList<>();
    /** The building a build, work or attack order is for. */
    private int buildingId;
    /** Building sites a worker builds next, one after another, once done with the one it is on. */
    private final List<Integer> buildQueue = new ArrayList<>();
    /** The building that trained it, or 0. */
    private int trainedAt;
    /** Whether the computer trained it, and so commands it while it plays the team. */
    private boolean aiControlled;
    /**
     * Whether a player has taken it over from the computer playing its team: the computer leaves it be until it
     * stands idle again. Not saved, so the computer has it back after a restart.
     */
    private boolean commanded;
    /** The player it follows, and its place behind them: blocks to their right and behind them. */
    private UUID leaderId;
    private double followAcross;
    private double followBehind;
    /** The march it is on in formation with others, or null; and its pace, a share of its own, while it leads one. */
    private March march;
    private double pace = 1;
    /** While it keeps its place in a march: ticks since and its distance from its place at its last look. */
    private int placeTicks;
    private double placeDistance;
    /** Whether a worker is at the building site or workplace it was sent to, working. */
    private boolean working;
    /** What a worker carries, by resource ordinal. */
    private final long[] carrying = new long[Resource.values().length];
    /** Whether a worker is taking what it carries to a store. */
    private boolean delivering;
    /** The animal a hunting worker is after, and where it was last seen. */
    private UUID preyId;
    private EntityLivingBase prey;
    private double preyX;
    private double preyZ;
    /** The carcass a hunting worker carves, or 0. */
    private int carcassId;
    private int carveTicks;
    /** Ticks an archer has drawn its bow for; 0 when it is not drawing. */
    private int drawTicks;
    /** Whether the archer drew its bow this tick. */
    private boolean drewThisTick;
    /** On a client, ticks the archer has been seen drawing its bow for. */
    private int clientDrawTicks;
    /** Where an archer ordered to attack goes to shoot from, in a line with the others, and where its target was. */
    private boolean hasSpot;
    private double spotX;
    private double spotZ;
    private double anchorX;
    private double anchorZ;

    private int attackCooldown;
    /** Ticks until a lesser demon may hurl its next fireball, and ticks left of the throw it is winding up. */
    private int fireballTicks = FIREBALL_MIN_TICKS;
    private int hurlTicks;
    /** Ticks until a trebuchet's swinging arm lets its stone go, and where the stone is to come down. */
    private int stoneTicks;
    private double stoneX;
    private double stoneY;
    private double stoneZ;
    /** How high the ground is where a trebuchet ordered to throw at a spot is to throw; the spot is its goal. */
    private double bombardY;
    private int planTicks;
    private int scanTicks;
    private int progressTicks;
    private double progressX;
    private double progressZ;
    private int stalls;
    /**
     * A second watch on whether the unit gets anywhere, which no new order starts again: an attack move given every
     * few seconds, a chase that keeps switching targets, or following never let the one above run its course.
     */
    private int stuckTicks;
    private double stuckX;
    private double stuckZ;
    private int stuckChecks;
    /** Whether it set out for somewhere more than a few blocks off since the last look. */
    private boolean triedToMove;
    /** Ticks in a row the unit has been inside a solid block. */
    private int buriedTicks;
    /** Waypoints of the long route being walked, and where it leads; not saved, planned again after a restart. */
    private List<double[]> route;
    private double routeX = Double.NaN;
    private double routeZ = Double.NaN;
    /** The route asked for and being searched, or null. */
    private Routes.Request planning;
    /** The newest building when the route was planned, by id: one laid out since across the route has it plan again. */
    private int routeBuildingId;
    /** The enemy wall the route ends at, to break through, by building id; 0 for none. */
    private int breachId;
    /**
     * The enemy wall it is breaking through, by building id, or 0; and the order it goes back to once the wall is
     * down. Not saved.
     */
    private int breakingId;
    private Order resumeOrder;
    private int resumeBuildingId;
    private EntityLivingBase resumeTarget;
    private UUID resumeTargetId;

    public EntityUnit(World world) {
        super(world);
        setSize(0.6F, 1.8F);
        getNavigator().setCanSwim(true);
        getNavigator().setAvoidsWater(false);
        tasks.addTask(0, new EntityAISwimming(this));
        experienceValue = 0;
        for (int slot = 0; slot < 5; slot++) {
            setEquipmentDropChance(slot, 0);
        }
        planTicks = rand.nextInt(10);
        scanTicks = rand.nextInt(10);
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        dataWatcher.addObject(WATCH_COLOR, 0xFFFFFF);
        dataWatcher.addObject(WATCH_KIND, (byte) 0);
        dataWatcher.addObject(WATCH_FACTION, (byte) 0);
        dataWatcher.addObject(WATCH_DRAWING, (byte) 0);
        dataWatcher.addObject(WATCH_PRAYER, (byte) 0);
        dataWatcher.addObject(WATCH_ELITE, (byte) 0);
        dataWatcher.addObject(WATCH_THROWS, (byte) 0);
        dataWatcher.addObject(WATCH_LOOK, (byte) 0);
    }

    /** On a client, the look it wears, to be taken from its kind's count of looks (see UnitLooks). */
    public int getWatchedLook() {
        return dataWatcher.getWatchableObjectByte(WATCH_LOOK);
    }

    /** On a client, how many stones a trebuchet has thrown, counting round; it changes as each throw begins. */
    public int getWatchedThrows() {
        return dataWatcher.getWatchableObjectByte(WATCH_THROWS);
    }

    /** On a client, whether its team has made it elite: an Elite Black Knight, a Justiciar or a greater demon. */
    public boolean isWatchedElite() {
        return getWatchedEliteTier() != 0;
    }

    /** On a client, how far its team has made it elite: 0 not, 1 elite, 2 a black demon. */
    public int getWatchedEliteTier() {
        return dataWatcher.getWatchableObjectByte(WATCH_ELITE);
    }

    /** How far its team has made its kind elite: 0 not, 1 with its elite upgrade, 2 with its higher one too. */
    private static int eliteTier(UnitKind kind, Team team) {
        if (team == null || kind.eliteUpgrade() == null || !team.has(kind.eliteUpgrade())) {
            return 0;
        }
        return kind.higherUpgrade() != null && team.has(kind.higherUpgrade()) ? 2 : 1;
    }

    /** On a client, the protection prayer it has up, shown above its head. */
    public Prayer getWatchedPrayer() {
        return Prayer.byOrdinal(dataWatcher.getWatchableObjectByte(WATCH_PRAYER));
    }

    public Prayer getPrayer() {
        return prayer;
    }

    /** Puts up a protection prayer, or none; returns false when its kind cannot have that one up. */
    public boolean setPrayer(Prayer prayer) {
        if (!prayer.allowedFor(kind)) {
            return false;
        }
        this.prayer = prayer;
        if (getWatchedPrayer() != prayer) {
            dataWatcher.updateObject(WATCH_PRAYER, (byte) prayer.ordinal());
        }
        // Protecting from magic puts out the fire a spell set him alight with.
        if (prayer == Prayer.MAGIC) {
            extinguish();
        }
        return true;
    }

    /** No fire takes while Protect from Magic is up. */
    @Override
    public void setFire(int seconds) {
        if (prayer != Prayer.MAGIC) {
            super.setFire(seconds);
        }
    }

    /** On a client, how long the archer has been drawing its bow for, in ticks; 0 when it is not drawing. */
    public int getDrawTicks() {
        return clientDrawTicks;
    }

    private void setDrawing(boolean drawing) {
        if ((dataWatcher.getWatchableObjectByte(WATCH_DRAWING) != 0) != drawing) {
            dataWatcher.updateObject(WATCH_DRAWING, (byte) (drawing ? 1 : 0));
        }
    }

    /** The bow in its hand bends as it is drawn, as a player's does. */
    @SideOnly(Side.CLIENT)
    @Override
    public IIcon getItemIcon(ItemStack stack, int pass) {
        if (stack != null && stack.getItem() == Items.bow && clientDrawTicks > 0) {
            return Items.bow.getItemIconForUseDuration(clientDrawTicks >= 18 ? 2 : clientDrawTicks > 13 ? 1 : 0);
        }
        return super.getItemIcon(stack, pass);
    }

    /** The RGB color of its team, for drawing its team sash; known on clients too. */
    public int getTeamColor() {
        return dataWatcher.getWatchableObjectInt(WATCH_COLOR);
    }

    /** Its kind, as clients know it, for picking its skin. */
    public UnitKind getWatchedKind() {
        int ordinal = dataWatcher.getWatchableObjectByte(WATCH_KIND);
        return ordinal >= 0 && ordinal < UnitKind.values().length ? UnitKind.values()[ordinal] : UnitKind.SOLDIER;
    }

    /** Its team's faction, as clients know it, for picking its skin. */
    public Faction getWatchedFaction() {
        int ordinal = dataWatcher.getWatchableObjectByte(WATCH_FACTION);
        return ordinal >= 0 && ordinal < Faction.values().length ? Faction.values()[ordinal] : Faction.SARADOMIN;
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        getEntityAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(Config.unitHealth);
        getEntityAttribute(SharedMonsterAttributes.movementSpeed).setBaseValue(MOVEMENT_SPEED);
        // How far round a path may stray from where it leads. Paths go at most one LEG at a time, longer ways being
        // planned by Routes, and a path that cannot be found searches everything within this of its end, so it is kept
        // to a leg and a bit.
        getEntityAttribute(SharedMonsterAttributes.followRange).setBaseValue(LEG + 8);
        getAttributeMap().registerAttribute(SharedMonsterAttributes.attackDamage)
            .setBaseValue(1);
    }

    /** Makes a new unit a member of the team, with its name, skin and tool. */
    void setTeam(Team team, UnitKind kind, int number) {
        this.teamId = team.getId();
        this.kind = kind;
        this.number = number;
        look = rand.nextInt(LOOK_RANGE);
        updateTeam(team);
        setHealth(getMaxHealth());
    }

    /**
     * What it holds when its hands are free: an archer's bow, a warrior's sword, and for a worker the tool for its
     * job: a hoe at a farm, a pickaxe at a gold mine, a sword for hunting and otherwise an axe. They are stone until
     * the team researches iron and then diamond ones.
     */
    private Item tool() {
        Team team = team();
        // Aviansie and Armadyl's heroes carry the spear, sword or staff their model has in hand; the aviansie warrior's
        // hand is empty in its model, for its team's sword.
        if (kind.flies() && kind != UnitKind.AVIANSIE_WARRIOR) {
            return null;
        }
        // Blue wizards hold a staff, Zamorak mages Zamorak's own and dark wizards nothing, casting from bare hands;
        // priests and monks a holy book; a demon its claws, and a centaur the bow its model has in hand.
        if (kind.isCaster()) {
            // A goblin priest shakes a bone; Steelwill has his clawed staff in his model's hand.
            return kind == UnitKind.ZAMORAK_MAGE ? WarOfTheGods.zamorakStaff
                : kind == UnitKind.DARK_WIZARD || kind == UnitKind.STEELWILL ? null
                    : kind == UnitKind.GOBLIN_PRIEST ? Items.bone : Items.stick;
        }
        if (kind.worships()) {
            return Items.book;
        }
        // Hobgoblins, orks, ogres, Graardor and his sergeants carry the spear, axe, flail or fists their model has.
        if (kind.hasOwnModel() || kind.creatureModel() != null && !"goblin".equals(kind.creatureModel())) {
            return null;
        }
        // Goblins fight with axes, which their axe-throwers throw too; until their team arms them, bare fists.
        if (unarmed(kind, team)) {
            return null;
        }
        if (kind == UnitKind.GOBLIN || kind == UnitKind.GOBLIN_THROWER || kind == UnitKind.SPIRITUAL_WARRIOR) {
            return AXES[tier(team, Upgrade.FORGED_BLADES, Upgrade.TEMPERED_STEEL)];
        }
        if (kind.ranged) {
            // Armadyl's archers shoot his crossbows once their team has them.
            return kind == UnitKind.ARCHER && team != null && team.has(Upgrade.ARMADYL_CROSSBOWS)
                ? WarOfTheGods.armadylCrossbow
                : Items.bow;
        }
        if (kind == UnitKind.TRADIGEE) {
            return Items.diamond_sword;
        }
        if (kind.fights() || order == Order.HUNT) {
            return SWORDS[tier(team, Upgrade.FORGED_BLADES, Upgrade.TEMPERED_STEEL)];
        }
        if (order == Order.MINE) {
            return PICKAXES[tier(team, Upgrade.PICKAXES, Upgrade.DIAMOND_PICKAXES)];
        }
        if (order == Order.CHOP && Trees.isMushroom(worldObj.getBlock(treeX, treeY, treeZ))) {
            return HOES[tier(team, Upgrade.PLOUGHS, Upgrade.DIAMOND_HOES)];
        }
        if (order == Order.WORK) {
            Building workplace = building();
            if (workplace != null && workplace.type == BuildingType.FARM) {
                return HOES[tier(team, Upgrade.PLOUGHS, Upgrade.DIAMOND_HOES)];
            }
            if (workplace != null && workplace.type == BuildingType.QUARRY) {
                return PICKAXES[tier(team, Upgrade.PICKAXES, Upgrade.DIAMOND_PICKAXES)];
            }
        }
        return AXES[tier(team, Upgrade.SHARP_AXES, Upgrade.DIAMOND_AXES)];
    }

    /** Whether it is a goblin whose team has not researched armed goblins yet, and so punches with bare fists. */
    private static boolean unarmed(UnitKind kind, Team team) {
        return kind == UnitKind.GOBLIN && (team == null || !team.has(Upgrade.ARMED_GOBLINS));
    }

    /** 0 for stone, 1 once the team has the iron upgrade and 2 with the diamond one. */
    private static int tier(Team team, Upgrade iron, Upgrade diamond) {
        return team == null ? 0 : team.has(diamond) ? 2 : team.has(iron) ? 1 : 0;
    }

    /** Keeps name, skin and strength in step with the team's name, color, faction and upgrades. */
    void updateTeam(Team team) {
        // Just the unit's name, such as Goblin; the team color on the tag already says whose it is.
        int tier = eliteTier(kind, team);
        String name = team.getColor()
            + (kind.hero ? kind.displayName : tier > 0 ? kind.eliteName(tier) : kind.nameFor(team.getFaction()));
        // Logs and admin commands still tell units apart by team and number, as Red goblin 82.
        label = kind.hero ? kind.displayName
            : team.getName() + " "
                + (eliteTier(kind, team) > 0 ? kind.eliteName(eliteTier(kind, team))
                    .toLowerCase() : kind.lowerName())
                + " "
                + number;
        if (!name.equals(getCustomNameTag())) {
            setCustomNameTag(name);
            setAlwaysRenderNameTag(true);
        }
        if (getTeamColor() != team.getRgb()) {
            dataWatcher.updateObject(WATCH_COLOR, team.getRgb());
        }
        if (getWatchedKind() != kind) {
            dataWatcher.updateObject(WATCH_KIND, (byte) kind.ordinal());
        }
        if (getWatchedLook() != look) {
            dataWatcher.updateObject(WATCH_LOOK, (byte) look);
        }
        if (getWatchedFaction() != team.getFaction()) {
            dataWatcher.updateObject(
                WATCH_FACTION,
                (byte) team.getFaction()
                    .ordinal());
        }
        // Units from before skins wore their team's color as leather armor; applyUpgrades puts on what they wear now.
        applyUpgrades(team);
    }

    /** Sets its health and strength by its kind and the team's upgrades, healing what it gains. */
    public void applyUpgrades(Team team) {
        double health = Config.unitHealth * kind.healthFactor;
        double damage = 1;
        // Armor is for men and beasts; a trebuchet is timber.
        if (kind.fights() && !kind.isSiege()) {
            health += (team.has(Upgrade.PADDED_ARMOR) ? 6 : 0) + (team.has(Upgrade.PLATE_ARMOR) ? 8 : 0);
        }
        if (unarmed(kind, team)) {
            // A goblin's punch, which the swords upgrades do nothing for.
            damage = PUNCH_DAMAGE;
        } else if (kind.fights() && !kind.ranged) {
            damage += kind.extraDamage + (team.has(Upgrade.FORGED_BLADES) ? 2 : 0)
                + (team.has(Upgrade.TEMPERED_STEEL) ? 2 : 0);
            // An axe never hits softer than a fist.
            if (kind == UnitKind.GOBLIN) {
                damage = Math.max(damage, PUNCH_DAMAGE);
            }
        }
        int tier = eliteTier(kind, team);
        if (kind == UnitKind.LESSER_DEMON) {
            health += DEMON_HEALTH[tier];
            damage += DEMON_DAMAGE[tier];
        } else if (tier > 0 && kind.eliteUpgrade() == Upgrade.ARMADYL_ARMOUR) {
            // Armadyl's armour only guards; it does not hit harder.
            health *= ARMOUR_HEALTH_FACTOR;
        } else if (tier > 0) {
            health += ELITE_HEALTH;
            damage += ELITE_DAMAGE;
        }
        if (getWatchedEliteTier() != tier) {
            dataWatcher.updateObject(WATCH_ELITE, (byte) tier);
        }
        IAttributeInstance maxHealth = getEntityAttribute(SharedMonsterAttributes.maxHealth);
        double gained = health - maxHealth.getBaseValue();
        if (gained != 0) {
            maxHealth.setBaseValue(health);
            setHealth((float) Math.max(1, Math.min(health, getHealth() + Math.max(0, gained))));
        }
        IAttributeInstance attack = getEntityAttribute(SharedMonsterAttributes.attackDamage);
        if (attack.getBaseValue() != damage) {
            attack.setBaseValue(damage);
        }
        // Riders and centaurs go faster than men on foot, and their horses make them wider; orks and ogres plod.
        double speed = MOVEMENT_SPEED * kind.speedFactor();
        IAttributeInstance movement = getEntityAttribute(SharedMonsterAttributes.movementSpeed);
        if (movement.getBaseValue() != speed) {
            movement.setBaseValue(speed);
        }
        getEntityAttribute(SharedMonsterAttributes.knockbackResistance).setBaseValue(kind.isUnshakable() ? 1 : 0);
        fitSize(kind, tier);
        wearArmor(team);
        showHeld();
    }

    /**
     * Warriors, archers and cavalry show their team's armor upgrades, boots included: leather in the team's color with
     * padded armor, iron with plate (dark iron for Zamorak's teams). It is only for show; the upgrades' extra health
     * is what protects them. Workers wear none, and knights and heroes keep their own look.
     */
    private void wearArmor(Team team) {
        Item[] armor = new Item[5];
        if (kind.showsArmor() && team.has(Upgrade.PLATE_ARMOR)) {
            boolean dark = team.getFaction() == Faction.ZAMORAK;
            armor[4] = dark ? WarOfTheGods.darkIron[0] : Items.iron_helmet;
            armor[3] = dark ? WarOfTheGods.darkIron[1] : Items.iron_chestplate;
            armor[2] = dark ? WarOfTheGods.darkIron[2] : Items.iron_leggings;
            armor[1] = dark ? WarOfTheGods.darkIron[3] : Items.iron_boots;
        } else if (kind.showsArmor() && team.has(Upgrade.PADDED_ARMOR)) {
            armor[4] = Items.leather_helmet;
            armor[3] = Items.leather_chestplate;
            armor[2] = Items.leather_leggings;
            armor[1] = Items.leather_boots;
        }
        for (int slot = 1; slot < 5; slot++) {
            ItemStack worn = getEquipmentInSlot(slot);
            Item wornItem = worn == null ? null : worn.getItem();
            if (wornItem != armor[slot]) {
                ItemStack stack = armor[slot] == null ? null : new ItemStack(armor[slot]);
                if (stack != null && ((ItemArmor) armor[slot]).getArmorMaterial() == ItemArmor.ArmorMaterial.CLOTH) {
                    ((ItemArmor) armor[slot]).func_82813_b(stack, team.getRgb());
                }
                setCurrentItemOrArmor(slot, stack);
            }
        }
    }

    /** Armor on units is only for show. */
    @Override
    public int getTotalArmorValue() {
        return 0;
    }

    private Team team() {
        Game game = GameManager.getGame();
        return game == null ? null : game.getTeam(teamId);
    }

    /** Most a worker carries before taking it to a store. */
    private int capacity() {
        Team team = team();
        return Config.carryCapacity + (team != null && team.has(Upgrade.BASKETS) ? 10 : 0);
    }

    public String getTeamId() {
        return teamId;
    }

    public int getNumber() {
        return number;
    }

    /** Its name in logs and admin commands, with team and number, such as Red goblin 82. */
    public String getLabel() {
        return label;
    }

    public UnitKind getKind() {
        return kind;
    }

    /** Whether it gathers and carries home what it gathers: a worker, or one of Bandos's slaves. */
    public boolean isWorker() {
        return kind.gathers();
    }

    /** Whether it builds and repairs: workers and slaves, and Bandos's goblins and axe-throwers. */
    public boolean canBuild() {
        return kind.builds();
    }

    /**
     * Whether the unit can raise or repair a building of the type: dark wizards a stone circle, builders the rest.
     */
    public boolean canRaise(BuildingType type) {
        return type.raisedByWizards() ? kind == UnitKind.DARK_WIZARD : canBuild();
    }

    /** The foot of the tree a worker chops, as x, y, z, or null when it chops none. */
    public int[] getTree() {
        return order == Order.CHOP ? new int[] { treeX, treeY, treeZ } : null;
    }

    /** Whether the worker is picking mushrooms, for food, rather than felling trees for wood. */
    public boolean isHarvesting() {
        return order == Order.CHOP
            && (Trees.isMushroom(worldObj.getBlock(treeX, treeY, treeZ)) || Boolean.TRUE.equals(harvesting));
    }

    /** The gold mine a worker mines, or 0. */
    public int getMineId() {
        return order == Order.MINE ? mineId : 0;
    }

    /** Whether the unit is a worker at a gold mine, mining it. */
    public boolean isMining() {
        return order == Order.MINE && working && !delivering;
    }

    /** Whether the unit is a worker at a tree, chopping it. */
    public boolean isChopping() {
        return order == Order.CHOP && working && !delivering;
    }

    /** The building a build, work or attack order is for, or 0. */
    public int getBuildingId() {
        return order == Order.BUILD || order == Order.WORK || order == Order.ATTACK_BUILDING ? buildingId : 0;
    }

    /** Whether the unit is a worker at the building site with that id, building it. */
    public boolean isBuildingAt(int siteId) {
        return order == Order.BUILD && working && buildingId == siteId;
    }

    /** Whether the unit is a worker at the farm with that id, working with room left to carry more. */
    public boolean isWorkingAt(int workplaceId) {
        return order == Order.WORK && working && !delivering && buildingId == workplaceId;
    }

    /** Whether the unit is a worker sent to work the farm with that id: on its way, working it or carrying from it. */
    public boolean isSentToWork(int workplaceId) {
        return order == Order.WORK && buildingId == workplaceId;
    }

    /** Whether a worker is on its way to a store with what it carries. */
    public boolean isDelivering() {
        return (order == Order.WORK || order == Order.CHOP || order == Order.HUNT || order == Order.MINE) && delivering;
    }

    /** Whether the unit is a worker carving a carcass. */
    public boolean isCarving() {
        return order == Order.HUNT && working && !delivering && carcassId != 0;
    }

    /** What the worker carries, in all. */
    public long getCarried() {
        long total = 0;
        for (long amount : carrying) {
            total += amount;
        }
        return total;
    }

    /** What the worker carries of each resource. */
    public long getCarrying(Resource resource) {
        return carrying[resource.ordinal()];
    }

    /** Adds a harvest to what the worker carries; once its hands are full it sets off for a store. */
    public void gather(long[] amounts) {
        for (int i = 0; i < carrying.length; i++) {
            carrying[i] += amounts[i];
        }
        if (getCarried() >= capacity()) {
            delivering = true;
            working = false;
            startOrder();
        }
        showHeld();
    }

    /** Holds the tool for what it is doing, or on the way to a store what it carries most of. */
    private void showHeld() {
        int most = -1;
        if (delivering) {
            for (int i = 0; i < carrying.length; i++) {
                if (carrying[i] > 0 && (most < 0 || carrying[i] > carrying[most])) {
                    most = i;
                }
            }
        }
        Item item = most < 0 ? tool()
            : order == Order.HUNT && most == Resource.FOOD.ordinal() ? Items.beef
                : order == Order.CHOP && most == Resource.FOOD.ordinal() ? Item.getItemFromBlock(Blocks.red_mushroom)
                    : CARRIED_ITEMS[most];
        ItemStack held = getHeldItem();
        if (item == null ? held != null : held == null || held.getItem() != item) {
            setCurrentItemOrArmor(0, item == null ? null : new ItemStack(item));
        }
    }

    private static final Item[] CARRIED_ITEMS = { Items.wheat, Item.getItemFromBlock(Blocks.log), Items.gold_ingot };

    public Order getOrder() {
        return order;
    }

    public Stance getStance() {
        return stance;
    }

    void setStance(Stance stance) {
        this.stance = stance;
        if (defending && stance == Stance.PASSIVE) {
            backToPost();
        }
    }

    /** Where the unit is headed: its goal, its target or its post; null when it stands at its post. */
    public double[] getHeading() {
        switch (order) {
            case MOVE:
                return new double[] { goalX, goalZ };
            case BOMBARD:
                return distanceTo(goalX, goalZ) <= archerRange() ? null : new double[] { goalX, goalZ };
            case ATTACK:
                return target == null ? null : new double[] { target.posX, target.posZ };
            case BUILD:
            case WORK: {
                Building building = delivering ? store() : building();
                return building == null || working ? null : building.nearestOutside(posX, posZ);
            }
            case ATTACK_BUILDING: {
                Building building = targetBuilding();
                return building == null || building.distanceTo(posX, posZ) <= buildingReach() ? null
                    : building.nearestOutside(posX, posZ);
            }
            case LIGHT:
                return torches.isEmpty() ? null : new double[] { torches.get(0)[0] + 0.5, torches.get(0)[2] + 0.5 };
            case HUNT: {
                if (delivering) {
                    Building store = store();
                    return store == null ? null : store.nearestOutside(posX, posZ);
                }
                Hunting.Carcass carcass = Hunting.get(carcassId);
                if (carcass != null) {
                    return working ? null : new double[] { carcass.x, carcass.z };
                }
                return prey == null ? null : new double[] { prey.posX, prey.posZ };
            }
            case CHOP: {
                if (delivering) {
                    Building store = store();
                    return store == null ? null : store.nearestOutside(posX, posZ);
                }
                return working ? null : new double[] { treeX + 0.5, treeZ + 0.5 };
            }
            case MINE: {
                if (delivering) {
                    Building store = store();
                    return store == null ? null : store.nearestOutside(posX, posZ);
                }
                GoldMine mine = mine();
                return working || mine == null ? null : mine.nearestOutside(posX, posZ);
            }
            case FOLLOW: {
                double[] slot = followSlot();
                return slot == null || distanceTo(slot[0], slot[1]) <= ARRIVED ? null : slot;
            }
            default:
                return hasPost && distanceTo(postX, postZ) > 2 ? new double[] { postX, postZ } : null;
        }
    }

    public int getTrainedAt() {
        return trainedAt;
    }

    public void setTrainedAt(int buildingId) {
        trainedAt = buildingId;
    }

    /** Whether the computer trained it, and so commands it while it plays the team. */
    public boolean isAiControlled() {
        return aiControlled;
    }

    public void setAiControlled(boolean aiControlled) {
        this.aiControlled = aiControlled;
    }

    /** Whether a player has taken it over from the computer, which leaves it be until it stands idle again. */
    public boolean isCommanded() {
        return commanded;
    }

    public void setCommanded(boolean commanded) {
        this.commanded = commanded;
    }

    public UUID getTargetId() {
        if (order == Order.FOLLOW) {
            return leaderId;
        }
        if (order == Order.HUNT) {
            return carcassId == 0 && prey != null ? prey.getUniqueID() : null;
        }
        return order == Order.ATTACK && target != null ? target.getUniqueID() : null;
    }

    // ---------------------------------------------------------------- orders

    void orderMove(double x, double z) {
        dropPlans();
        order = Order.MOVE;
        goalX = x;
        goalZ = z;
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** Sends a worker to a building site to build it, to a damaged building to repair it, or to a farm to work it. */
    void orderBuild(Building building) {
        dropPlans();
        order = building.isComplete() && !building.isDamaged() ? Order.WORK : Order.BUILD;
        buildingId = building.id;
        working = false;
        delivering = order == Order.WORK && getCarried() >= capacity();
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /**
     * Has a worker build the site once it has built the one it is on and those queued before; one doing anything else
     * starts on it now.
     */
    void queueBuild(Building building) {
        if (order != Order.BUILD || building.isComplete() && !building.isDamaged()) {
            orderBuild(building);
            return;
        }
        if (building.id != buildingId && !buildQueue.contains(building.id)) {
            buildQueue.add(building.id);
        }
    }

    /** Building sites still queued after the one the worker is on. */
    public int getQueuedBuilds() {
        return order == Order.BUILD ? buildQueue.size() : 0;
    }

    /** Starts on the next queued site that still stands unfinished; false when there is none. */
    private boolean buildNext() {
        Game game = GameManager.getGame();
        while (game != null && !buildQueue.isEmpty()) {
            Building next = game.getBuilding(buildQueue.remove(0));
            if (next != null && next.team.equals(teamId) && (!next.isComplete() || next.isDamaged())) {
                List<Integer> rest = new ArrayList<>(buildQueue);
                orderBuild(next);
                buildQueue.addAll(rest);
                return true;
            }
        }
        return false;
    }

    /**
     * Sends a worker that has just put up a storehouse to the tree or gold mine nearest it, as that is what it was put
     * up for; false when there is neither near it.
     */
    private boolean gatherNear(Game game, Building store) {
        if (game == null || !isWorker()) {
            return false;
        }
        double x = store.getCenterX();
        double z = store.getCenterZ();
        GoldMine mine = Units.nearestMine(game, x, z, STORE_GATHER_RANGE);
        int[] tree = Trees.nearest(worldObj, game, x, z, STORE_GATHER_RANGE);
        double mineDistance = mine == null ? Double.MAX_VALUE : mine.distanceTo(x, z);
        double treeDistance = tree == null ? Double.MAX_VALUE : Math.hypot(tree[0] + 0.5 - x, tree[2] + 0.5 - z);
        if (mine != null && mineDistance <= treeDistance) {
            orderMine(mine);
            return true;
        }
        if (tree != null) {
            orderChop(tree[0], tree[1], tree[2]);
            return true;
        }
        return false;
    }

    /** Sends a worker to chop the tree with its trunk's foot at x, y, z. */
    void orderChop(int x, int y, int z) {
        order = Order.CHOP;
        treeX = x;
        treeY = y;
        treeZ = z;
        working = false;
        chopTicks = 0;
        delivering = getCarried() >= capacity();
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** Sends a worker to mine a gold mine. */
    void orderMine(GoldMine mine) {
        order = Order.MINE;
        mineId = mine.id;
        working = false;
        mineTicks = 0;
        delivering = getCarried() >= capacity();
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** Sends a worker to put torches on the spots, one after another. */
    void orderLight(List<int[]> spots) {
        order = Order.LIGHT;
        torches.clear();
        torches.addAll(spots);
        working = false;
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** How many torches the worker still has to put up. */
    public int getTorchesLeft() {
        return order == Order.LIGHT ? torches.size() : 0;
    }

    /** Sends a trebuchet in range of a spot, to throw a stone at it there and then stand. */
    void orderBombard(double x, double y, double z) {
        if (!kind.isSiege()) {
            return;
        }
        dropPlans();
        order = Order.BOMBARD;
        goalX = x;
        goalZ = z;
        bombardY = y;
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    void orderAttackBuilding(Building building) {
        // Priests and monks do not fight.
        if (!kind.fights() && !isWorker()) {
            return;
        }
        dropPlans();
        order = Order.ATTACK_BUILDING;
        buildingId = building.id;
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    void orderAttack(EntityLivingBase target) {
        if (!kind.fights() && !isWorker()) {
            return;
        }
        dropPlans();
        engage(target);
    }

    /**
     * Makes the move the unit was just ordered on an attack move: it attacks any enemy, or enemy building, it comes
     * across on the way, and goes on once that is down. Workers, who do not fight, just go.
     */
    void makeAttackMove() {
        if (order == Order.MOVE && kind.fights()) {
            attackMove = true;
            attackMoveX = goalX;
            attackMoveZ = goalZ;
        }
    }

    /**
     * Attacks the target once done with the enemies it was already ordered at; a unit doing anything else attacks it
     * now.
     */
    void queueAttack(EntityLivingBase target) {
        if (order != Order.ATTACK || defending || resolveTarget() == null) {
            orderAttack(target);
            return;
        }
        UUID id = target.getUniqueID();
        if (!id.equals(targetId) && !attackQueue.contains(id)) {
            attackQueue.add(id);
        }
    }

    /**
     * Walks to x, z once done with the moves it is on and those queued before, fighting on the way with attack; a
     * unit doing anything else goes now.
     */
    void queueMove(double x, double z, boolean attack) {
        if (order != Order.MOVE && !attackMove || defending) {
            orderMove(x, z);
            if (attack) {
                makeAttackMove();
            }
            return;
        }
        moveQueue.add(new double[] { x, z, attack && kind.fights() ? 1 : 0 });
    }

    /** Where the unit will be once done with the moves it is on and has queued; where it stands if not moving. */
    double[] lastGoal() {
        if (!moveQueue.isEmpty()) {
            double[] last = moveQueue.get(moveQueue.size() - 1);
            return new double[] { last[0], last[1] };
        }
        if (attackMove) {
            return new double[] { attackMoveX, attackMoveZ };
        }
        return order == Order.MOVE ? new double[] { goalX, goalZ } : new double[] { posX, posZ };
    }

    /** The moves queued after the one it is on, as x, z each. */
    public List<double[]> getQueuedMoves() {
        List<double[]> moves = new ArrayList<>();
        for (double[] move : moveQueue) {
            moves.add(new double[] { move[0], move[1] });
        }
        return moves;
    }

    /** On to the next queued move, if there is one. */
    private boolean nextMove() {
        if (moveQueue.isEmpty()) {
            return false;
        }
        double[] next = moveQueue.remove(0);
        order = Order.MOVE;
        goalX = next[0];
        goalZ = next[1];
        attackMove = next[2] > 0;
        attackMoveX = goalX;
        attackMoveZ = goalZ;
        target = null;
        targetId = null;
        defending = false;
        hasSpot = false;
        startOrder();
        return true;
    }

    /** Whether the unit is on an attack move. */
    public boolean isAttackMoving() {
        return attackMove;
    }

    /** Enemies still queued to attack after the one the unit is on. */
    public int getQueuedAttacks() {
        return order == Order.ATTACK ? attackQueue.size() : 0;
    }

    /** Attacks the target, keeping the attack move and the queue it is on. */
    private void engage(EntityLivingBase target) {
        order = Order.ATTACK;
        this.target = target;
        targetId = target.getUniqueID();
        defending = false;
        hasSpot = false;
        startOrder();
    }

    /** Forgets the enemies queued to attack and any attack move, as a new order does. */
    private void dropPlans() {
        attackQueue.clear();
        attackMove = false;
        moveQueue.clear();
        breakingId = 0;
        march = null;
        pace = 1;
    }

    /** The march it is on in formation with others, or null. */
    March getMarch() {
        return march;
    }

    /** Puts it on a march, after it was ordered to its place at the march's goal. */
    void setMarch(March march) {
        this.march = march;
        placeTicks = 0;
        placeDistance = Double.MAX_VALUE;
    }

    /** How fast it walks while it leads a march, as a share of its own pace. */
    void setMarchPace(double pace) {
        this.pace = pace;
    }

    /** Whether it is on a march in formation with others, keeping its place or leading. */
    public boolean isMarching() {
        return march != null;
    }

    /**
     * Done with a target it was ordered at: on to the next queued enemy still alive, else on with the attack move,
     * else guards where it stands. Returns false only when it guards.
     */
    private boolean nextAttack() {
        while (!attackQueue.isEmpty()) {
            EntityLivingBase next = Units.get()
                .findLiving(worldObj, attackQueue.remove(0));
            if (next != null && next.isEntityAlive()) {
                engage(next);
                return true;
            }
        }
        if (attackMove) {
            order = Order.MOVE;
            goalX = attackMoveX;
            goalZ = attackMoveZ;
            target = null;
            targetId = null;
            defending = false;
            hasSpot = false;
            startOrder();
            return true;
        }
        getNavigator().clearPathEntity();
        guardHere();
        return false;
    }

    /** On an attack move: the nearest enemy, or else enemy building, in sight to fight; false when there is none. */
    private boolean attackOnTheWay() {
        if (--scanTicks > 0) {
            return false;
        }
        scanTicks = 10 + rand.nextInt(5);
        double range = Math.max(GUARD_RANGE, guardRange());
        EntityLivingBase enemy = Units.get()
            .findEnemyNear(this, range);
        if (enemy != null) {
            engage(enemy);
            return true;
        }
        Building building = Units.get()
            .findEnemyBuildingNear(this, kind.ranged ? ARCHER_BUILDING_RANGE : GUARD_RANGE, !aiControlled);
        if (building != null) {
            order = Order.ATTACK_BUILDING;
            buildingId = building.id;
            target = null;
            targetId = null;
            defending = false;
            startOrder();
            return true;
        }
        return false;
    }

    /** An archer's attack, shooting from x, z, in a line with the other archers sent along. */
    void orderAttack(EntityLivingBase target, double x, double z) {
        orderAttack(target);
        hasSpot = true;
        spotX = x;
        spotZ = z;
        anchorX = target.posX;
        anchorZ = target.posZ;
    }

    /** Sends a worker to hunt the animal, carve food off its carcass and carry the food home. */
    void orderHunt(EntityLivingBase animal) {
        dropPlans();
        order = Order.HUNT;
        prey = animal;
        preyId = animal.getUniqueID();
        preyX = animal.posX;
        preyZ = animal.posZ;
        carcassId = 0;
        carveTicks = 0;
        working = false;
        delivering = getCarried() >= capacity();
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** Sends a worker to carve food off a carcass and carry it home, then hunt on around there. */
    void orderCarve(Hunting.Carcass carcass) {
        dropPlans();
        order = Order.HUNT;
        prey = null;
        preyId = null;
        preyX = carcass.x;
        preyZ = carcass.z;
        carcassId = carcass.id;
        carveTicks = 0;
        working = false;
        delivering = getCarried() >= capacity();
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** Stops and guards the spot the unit is standing on. */
    void orderStop() {
        buildQueue.clear();
        dropPlans();
        guardHere();
        getNavigator().clearPathEntity();
    }

    private void startOrder() {
        // A new order drops the queued building sites; buildNext puts the rest back.
        buildQueue.clear();
        stalls = 0;
        planTicks = 0;
        progressTicks = 0;
        progressX = posX;
        progressZ = posZ;
        getNavigator().clearPathEntity();
        if (!worldObj.isRemote) {
            showHeld();
        }
    }

    /**
     * Follows a player, keeping a place in formation behind them: across blocks to their right and behind blocks
     * behind them, as they go.
     */
    void orderFollow(Entity leader, double across, double behind) {
        dropPlans();
        order = Order.FOLLOW;
        leaderId = leader.getUniqueID();
        followAcross = across;
        followBehind = behind;
        target = null;
        targetId = null;
        defending = false;
        working = false;
        delivering = false;
        planTicks = 0;
        getNavigator().clearPathEntity();
        showHeld();
    }

    /** Where it stands while following, as x, z; null when the player it follows is gone. */
    private double[] followSlot() {
        Entity leader = Units.leader(worldObj, leaderId);
        if (leader == null) {
            return null;
        }
        double[] heading = Units.followHeading(leader);
        // To the right of the way they go.
        double rx = -heading[1];
        double rz = heading[0];
        return new double[] { leader.posX - heading[0] * followBehind + rx * followAcross,
            leader.posZ - heading[1] * followBehind + rz * followAcross };
    }

    private void tickFollow() {
        double[] slot = followSlot();
        if (slot == null) {
            getNavigator().clearPathEntity();
            guardHere();
            return;
        }
        if (distanceTo(slot[0], slot[1]) < 0.8) {
            getNavigator().clearPathEntity();
            return;
        }
        // The place moves with the player, so the way there is planned often.
        if (--planTicks <= 0 || getNavigator().noPath()) {
            planTicks = 10;
            walkToward(slot[0], slot[1]);
        }
    }

    private void guardHere() {
        dropPlans();
        order = Order.IDLE;
        hasSpot = false;
        working = false;
        delivering = false;
        target = null;
        targetId = null;
        defending = false;
        postX = posX;
        postZ = posZ;
        hasPost = true;
    }

    /** Goes back to guarding its post, if it has one. */
    private void backToPost() {
        order = Order.IDLE;
        hasSpot = false;
        working = false;
        delivering = false;
        target = null;
        targetId = null;
        defending = false;
        stalls = 0;
        planTicks = 0;
        getNavigator().clearPathEntity();
    }

    // ---------------------------------------------------------------- behaviour

    @Override
    protected boolean isAIEnabled() {
        return true;
    }

    @Override
    protected boolean canDespawn() {
        return false;
    }

    /** Creatures leave arm swings to mobs and players; units swing their swords and tools too. */
    @Override
    public void onLivingUpdate() {
        updateArmSwingProgress();
        super.onLivingUpdate();
        // On the move while it covers ground; standing still, or nearly, starts the count again.
        double dx = posX - prevPosX;
        double dz = posZ - prevPosZ;
        movingTicks = dx * dx + dz * dz > 0.0025 ? movingTicks + 1 : 0;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (worldObj.isRemote) {
            clientDrawTicks = dataWatcher.getWatchableObjectByte(WATCH_DRAWING) != 0 ? clientDrawTicks + 1 : 0;
            fitSize(getWatchedKind(), getWatchedEliteTier());
        }
    }

    /**
     * A rider on its horse is wider than a man on foot, a centaur as wide and taller, and a demon taller still, the
     * more so as a greater or black demon. Goblins are shorter than a man, and orks and ogres taller and wider.
     */
    private void fitSize(UnitKind kind, int tier) {
        float scale = kind.scale(tier);
        float wide = kind.isMounted() || kind.hasOwnModel() || kind.isSiege() || scale >= 1.25F ? MOUNTED_WIDTH : 0.6F;
        // Heroes stand taller in look only; goblins stand shorter, and Bandos's brutes taller.
        float tall = kind.isSiege() ? TREBUCHET_HEIGHT
            : kind == UnitKind.CENTAUR ? CENTAUR_HEIGHT
                : 1.8F * (kind == UnitKind.LESSER_DEMON || kind.creatureModel() != null ? scale : 1);
        if (width != wide || height != tall) {
            setSize(wide, tall);
        }
        // Drawn far wider than its box, it is still drawn while its middle is out of view.
        ignoreFrustumCheck = hitWidth(kind, tier) > wide;
    }

    /**
     * How wide it is to hit, click on and stop short of: as wide as it is drawn, wider than it is to bump into, which
     * stays narrow so it fits through the gaps a man or a rider does. A trebuchet is as big as its frame, and a
     * demon, ogre, General Graardor or anything else drawn bigger than a man as broad as its shoulders.
     */
    public static float hitWidth(UnitKind kind, int tier) {
        if (kind.isSiege()) {
            return TREBUCHET_HIT_WIDTH;
        }
        float scale = kind.scale(tier);
        if (kind == UnitKind.CENTAUR || kind.isMounted()) {
            return Math.max(1.4F, scale);
        }
        return scale >= 1.25F || kind.hasOwnModel() ? scale : 0.6F;
    }

    /** How tall it is to hit and click on, as tall as it is drawn. */
    public static float hitHeight(UnitKind kind, int tier) {
        if (kind.isSiege()) {
            return TREBUCHET_HIT_HEIGHT;
        }
        return kind == UnitKind.CENTAUR ? CENTAUR_HEIGHT : 1.8F * Math.max(1, kind.scale(tier));
    }

    /** How much further than its bounding box it reaches out on each side, to be hit as wide as it is drawn. */
    public float hitMargin() {
        return Math.max(0, (hitWidth(getWatchedKind(), getWatchedEliteTier()) - width) / 2);
    }

    /** A player's blows and clicks land anywhere on it as it is drawn, not only on the narrow box it moves in. */
    @Override
    public float getCollisionBorderSize() {
        return Math.max(super.getCollisionBorderSize(), hitMargin());
    }

    /** Seen from as far off as something its drawn size is. */
    @Override
    public boolean isInRangeToRenderDist(double distanceSq) {
        UnitKind watched = getWatchedKind();
        int tier = getWatchedEliteTier();
        double size = (hitWidth(watched, tier) * 2 + hitHeight(watched, tier)) / 3 * 64 * renderDistanceWeight;
        return distanceSq < size * size;
    }

    /**
     * The square of how close it has to be to hit the target with a blow, measured to the target's middle: a
     * man's reach and the target's half breadth as it is drawn, so it stops at the side of a trebuchet or a demon
     * rather than walking into it. Slack is added to the square of a man's reach, as when it only looks whether it
     * could.
     */
    private double meleeReachSq(EntityLivingBase target, double slack) {
        double reach = Math.sqrt(width * 2 * width * 2 + target.width + slack);
        if (target instanceof EntityUnit) {
            reach += ((EntityUnit) target).hitMargin();
        }
        return reach * reach;
    }

    /** A chaos priest praying at a temple faces it and now and then raises its hands, sparks rising round it. */
    public void pray(Building temple) {
        getLookHelper().setLookPosition(temple.getCenterX(), temple.groundY + 2, temple.getCenterZ(), 10, 30);
        if (rand.nextInt(4) == 0) {
            swingItem();
            ((WorldServer) worldObj).func_147487_a("witchMagic", posX, posY + 2.1, posZ, 3, 0.2, 0.2, 0.2, 0.02);
        }
    }

    /** Ticks in a row it has been on the move. */
    public int getMovingTicks() {
        return movingTicks;
    }

    @Override
    protected void updateAITick() {
        long start = Perf.start();
        tickAi();
        Perf.end(Perf.Section.UNIT_AI, start);
    }

    private void tickAi() {
        super.updateAITick();
        if (attackCooldown > 0) {
            attackCooldown--;
        }
        if (prayerSwitchTicks > 0) {
            prayerSwitchTicks--;
        }
        if (fireballTicks > 0) {
            fireballTicks--;
        }
        if (stoneTicks > 0 && --stoneTicks == 0) {
            letStoneGo();
        }
        if (hurlTicks > 0 && order != Order.ATTACK) {
            // Called off before the throw.
            hurlTicks = 0;
            setDrawing(false);
        }
        // Sagittare always protects from missiles; units that cannot pray have none up.
        if (!prayer.allowedFor(kind)) {
            setPrayer(Prayer.always(kind));
        }
        drewThisTick = false;
        landing = false;
        if (diveTicks > 0) {
            diveTicks--;
        }
        if (kind == UnitKind.KREEARRA) {
            tickWingBeat();
        }
        // Wedged in a block, as can happen when a building goes up round a unit or it is pushed into terrain: out
        // to the nearest open ground.
        // Wandering about on top of a tree's leaves, which it can walk on but not find its way down from, is as bad.
        buriedTicks = !kind.flies() && (isEntityInsideOpaqueBlock() || order != Order.CHOP && onLeaves())
            ? buriedTicks + 1
            : 0;
        if (buriedTicks >= 20) {
            buriedTicks = 0;
            rescue();
        }
        takePlannedRoute();
        tickOrder();
        if (!kind.flies()) {
            watchStuck();
        }
        if (!drewThisTick && drawTicks > 0) {
            drawTicks = 0;
            setDrawing(false);
        }
    }

    /**
     * Draws an archer's bow a tick further; returns true once it is fully drawn, when the arrow goes, after which it
     * rests a moment before drawing again.
     */
    private boolean drawBow() {
        if (attackCooldown > 0) {
            return false;
        }
        drewThisTick = true;
        if (drawTicks == 0) {
            setDrawing(true);
        }
        if (++drawTicks < (kind.isSiege() ? TREBUCHET_AIM : DRAW_TICKS)) {
            return false;
        }
        drawTicks = 0;
        drewThisTick = false;
        setDrawing(false);
        attackCooldown = kind.isSiege() ? TREBUCHET_RELOAD : ARCHER_REST;
        return true;
    }

    /**
     * Swings a trebuchet's arm to throw a stone at a spot: clients see the swing begin, and the stone goes a few ticks
     * into it, when the arm comes up over the top.
     */
    private void throwStone(double x, double y, double z) {
        stoneX = x;
        stoneY = y;
        stoneZ = z;
        stoneTicks = TREBUCHET_RELEASE;
        dataWatcher.updateObject(WATCH_THROWS, (byte) ((getWatchedThrows() + 1) & 0x7F));
        playSound("random.door_open", 1.5F, 0.5F);
    }

    /** Lets a trebuchet's stone go from the top of its arm, lobbed high to come down where it was aimed. */
    private void letStoneGo() {
        double dx = stoneX - posX;
        double dz = stoneZ - posZ;
        double distance = Math.max(0.01, Math.hypot(dx, dz));
        // From above the axle, a little forward of it toward the target.
        double fromX = posX + dx / distance;
        double fromZ = posZ + dz / distance;
        double fromY = posY + EntityTrebuchetStone.RELEASE_HEIGHT;
        worldObj.spawnEntityInWorld(
            new EntityTrebuchetStone(worldObj, this, teamId, fromX, fromY, fromZ, stoneX, stoneY, stoneZ));
        playSound("random.bow", 2.0F, 0.4F);
    }

    private void tickOrder() {
        switch (order) {
            case MOVE:
                tickMove();
                break;
            case ATTACK:
                tickAttack();
                break;
            case BUILD:
                tickBuild();
                break;
            case WORK:
                tickWork();
                break;
            case ATTACK_BUILDING:
                tickAttackBuilding();
                break;
            case CHOP:
                tickChop();
                break;
            case MINE:
                tickMine();
                break;
            case LIGHT:
                tickLight();
                break;
            case HUNT:
                tickHunt();
                break;
            case FOLLOW:
                tickFollow();
                break;
            case BOMBARD:
                tickBombard();
                break;
            default:
                tickGuard();
        }
    }

    private void tickMove() {
        if (distanceTo(goalX, goalZ) < ARRIVED) {
            getNavigator().clearPathEntity();
            if (march != null && march.isLeader(this)) {
                march.finish();
            }
            if (nextMove()) {
                return;
            }
            attackMove = false;
            guardHere();
            return;
        }
        if (attackMove && kind.fights() && attackOnTheWay()) {
            return;
        }
        if (march != null && march.leader() == null) {
            // The march is over: on to its place at the goal by itself.
            march = null;
            pace = 1;
            planTicks = 0;
        }
        if (march != null && !march.isLeader(this)) {
            keepPlace();
            return;
        }
        if (march != null && march.leaderWaits()) {
            // Those behind catch up.
            getNavigator().clearPathEntity();
            progressTicks = 0;
            return;
        }
        if (getNavigator().noPath() && --planTicks <= 0) {
            planTicks = SafeMode.stretch(20);
            walkToward(goalX, goalZ);
        }
        if (!madeProgress() && !nextMove()) {
            guardHere();
        }
    }

    /** Blocks from its place in a march within which it steers straight there, without the pathfinder. */
    private static final double STEER_RANGE = 5;

    /**
     * Keeps its place in the formation of the march it is on as the leader goes: close by, it steers straight there,
     * else, or when steering got it nowhere, it finds a short path there. Too far behind, it leaves the march and
     * walks to its place at the goal by itself.
     */
    private void keepPlace() {
        double[] place = march.placeOf(this);
        double distance = place == null ? Double.MAX_VALUE : distanceTo(place[0], place[1]);
        if (distance > March.LOST) {
            march.leave(this);
            march = null;
            planTicks = 0;
            return;
        }
        progressTicks = 0;
        if (distance < 0.8) {
            getNavigator().clearPathEntity();
            placeTicks = 0;
            return;
        }
        // Every two seconds, whether steering straight there got it any closer; if not, it takes a path a while.
        if (++placeTicks >= 40) {
            placeTicks = 0;
            if (distance > placeDistance - 1 && distance > ARRIVED) {
                stalls++;
                planTicks = 0;
            } else {
                stalls = 0;
            }
            placeDistance = distance;
        }
        if (distance < STEER_RANGE && stalls == 0 && !kind.flies()) {
            getNavigator().clearPathEntity();
            int ground = worldObj
                .getTopSolidOrLiquidBlock(MathHelper.floor_double(place[0]), MathHelper.floor_double(place[1]));
            getMoveHelper().setMoveTo(place[0], ground, place[1], SPEED);
            return;
        }
        if (stalls >= MAX_STALLS) {
            march.leave(this);
            march = null;
            stalls = 0;
            planTicks = 0;
            return;
        }
        // The place moves with the leader, so the way there is found again often.
        if (--planTicks <= 0 || getNavigator().noPath()) {
            planTicks = SafeMode.stretch(10);
            walkToward(place[0], place[1]);
        }
    }

    /** Rolls in range of the spot, takes aim and throws, then stands where it threw from. */
    private void tickBombard() {
        if (distanceTo(goalX, goalZ) > archerRange()) {
            if (getNavigator().noPath() && --planTicks <= 0) {
                planTicks = SafeMode.stretch(20);
                walkToward(goalX, goalZ);
            }
            if (!madeProgress()) {
                guardHere();
            }
            return;
        }
        getNavigator().clearPathEntity();
        getLookHelper().setLookPosition(goalX, bombardY, goalZ, 30, 30);
        progressTicks = 0;
        if (drawBow()) {
            throwStone(goalX, bombardY, goalZ);
            guardHere();
        }
    }

    private Building building() {
        Game game = GameManager.getGame();
        Building building = game == null ? null : game.getBuilding(buildingId);
        return building != null && building.team.equals(teamId) ? building : null;
    }

    private void tickBuild() {
        Building site = building();
        if (site == null) {
            if (!buildNext()) {
                getNavigator().clearPathEntity();
                guardHere();
            }
            return;
        }
        if (site.isComplete() && !site.isDamaged()) {
            // Built or repaired, by this worker and others: on to the next queued site, or farmers stay to work it.
            if (buildNext()) {
                return;
            }
            // Only so many work a farm: the rest go to another nearby with room, or stand by.
            Game game = GameManager.getGame();
            Building workplace = game == null || !isWorker() || !Units.takesWorkers(site) ? null
                : Units.workplaceFor(game, this, site);
            if (workplace != null) {
                orderBuild(workplace);
            } else if (site.type != BuildingType.STOREHOUSE || !gatherNear(game, site)) {
                getNavigator().clearPathEntity();
                guardHere();
            }
            return;
        }
        if (site.distanceTo(posX, posZ) <= Buildings.REACH) {
            if (!working) {
                working = true;
                getNavigator().clearPathEntity();
            }
            getLookHelper().setLookPosition(site.getCenterX(), site.groundY + 1, site.getCenterZ(), 10, 30);
            if (ticksExisted % 15 == 0) {
                swingItem();
            }
            progressTicks = 0;
            return;
        }
        working = false;
        walkTo(site);
    }

    private void tickWork() {
        Building workplace = building();
        if (workplace == null || !workplace.type.isWorkplace()) {
            getNavigator().clearPathEntity();
            guardHere();
            return;
        }
        if (!workplace.isComplete()) {
            order = Order.BUILD;
            working = false;
            return;
        }
        if (delivering) {
            deliver();
            return;
        }
        if (workplace.distanceTo(posX, posZ) <= Buildings.REACH) {
            if (!working) {
                working = true;
                getNavigator().clearPathEntity();
            }
            getLookHelper()
                .setLookPosition(workplace.getCenterX(), workplace.groundY + 1, workplace.getCenterZ(), 10, 30);
            // Now and then, as a farmer hoeing.
            if (rand.nextInt(25) == 0) {
                swingItem();
            }
            progressTicks = 0;
            return;
        }
        working = false;
        walkTo(workplace);
    }

    /**
     * Chops the tree, carrying the wood to a store whenever its hands are full. When the tree falls it goes on to
     * the nearest tree around; when there is none, it takes home what it has and waits there.
     */
    private void tickChop() {
        if (delivering) {
            deliver();
            return;
        }
        Game game = GameManager.getGame();
        if (game == null) {
            return;
        }
        if (!Trees.isTrunk(worldObj.getBlock(treeX, treeY, treeZ))) {
            // Felled, by this worker or another: on to the next of the same sort, so a woodcutter does not wander off
            // picking mushrooms nor a picker off felling trees.
            int[] next = harvesting == null ? Trees.nearest(worldObj, game, treeX + 0.5, treeZ + 0.5, NEXT_TREE_RANGE)
                : Trees.nearestOnly(worldObj, game, treeX + 0.5, treeZ + 0.5, NEXT_TREE_RANGE, harvesting);
            if (next != null) {
                orderChop(next[0], next[1], next[2]);
            } else if (getCarried() > 0) {
                delivering = true;
                working = false;
                startOrder();
            } else {
                getNavigator().clearPathEntity();
                guardHere();
            }
            return;
        }
        double dx = treeX + 0.5 - posX;
        double dz = treeZ + 0.5 - posZ;
        double away = Math.sqrt(dx * dx + dz * dz);
        // Leaves often stand in the way of the trunk; a worker in among them can chop it from there.
        if (away > CHOP_REACH && !(away <= LEAVES_REACH && touchingLeaves())) {
            working = false;
            if (getNavigator().noPath() && --planTicks <= 0) {
                planTicks = SafeMode.stretch(20);
                // To the side of the trunk facing the worker; the trunk itself is solid.
                double distance = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
                walkToward(treeX + 0.5 - dx / distance * 1.2, treeZ + 0.5 - dz / distance * 1.2);
            }
            if (!madeProgress()) {
                guardHere();
            }
            return;
        }
        if (!working) {
            working = true;
            getNavigator().clearPathEntity();
        }
        progressTicks = 0;
        getLookHelper().setLookPosition(treeX + 0.5, treeY + 1, treeZ + 0.5, 10, 30);
        boolean mushroom = Trees.isMushroom(worldObj.getBlock(treeX, treeY, treeZ));
        harvesting = mushroom;
        if (ticksExisted % 12 == 0) {
            swingItem();
            worldObj.playSoundAtEntity(this, mushroom ? "dig.cloth" : "dig.wood", 0.5F, 0.8F + rand.nextFloat() * 0.4F);
        }
        Team team = game.getTeam(teamId);
        int needed = Config.chopSeconds * 20;
        if (team != null && team.has(Upgrade.DIAMOND_AXES)) {
            needed = needed / 2;
        } else if (team != null && team.has(Upgrade.SHARP_AXES)) {
            needed = needed * 2 / 3;
        }
        if (++chopTicks < Math.max(1, needed)) {
            return;
        }
        chopTicks = 0;
        Tree tree = Trees.track(worldObj, game, treeX, treeY, treeZ);
        long[] wood = new long[carrying.length];
        // A mushroom gives food, gathered with a hoe; a tree wood.
        Resource gives = mushroom ? Resource.FOOD : Resource.WOOD;
        wood[gives.ordinal()] = game.chopTree(tree, Config.chopWood);
        // Cracks spread up the trunk as it is chopped.
        int stage = (int) (10 * (1 - tree.getWood() / (double) tree.maxWood));
        worldObj.destroyBlockInWorldPartially((int) (tree.key() & 0x7FFFFFFF), treeX, treeY, treeZ, Math.min(9, stage));
        if (tree.getWood() <= 0) {
            worldObj.destroyBlockInWorldPartially((int) (tree.key() & 0x7FFFFFFF), treeX, treeY, treeZ, -1);
            Trees.fell(worldObj, game, tree);
        }
        if (wood[gives.ordinal()] > 0) {
            gather(wood);
        }
    }

    private GoldMine mine() {
        Game game = GameManager.getGame();
        return game == null ? null : game.getMine(mineId);
    }

    /**
     * Mines the gold mine, carrying the gold to a store whenever its hands are full. When the mine is mined out it goes
     * on to the nearest mine around; when there is none, it takes home what it has and waits there.
     */
    private void tickMine() {
        if (delivering) {
            deliver();
            return;
        }
        Game game = GameManager.getGame();
        GoldMine mine = mine();
        if (game == null) {
            return;
        }
        if (mine == null || mine.isDepleted()) {
            GoldMine next = Units.nearestMine(game, posX, posZ, NEXT_MINE_RANGE);
            if (next != null) {
                orderMine(next);
            } else if (getCarried() > 0) {
                delivering = true;
                working = false;
                startOrder();
            } else {
                getNavigator().clearPathEntity();
                guardHere();
            }
            return;
        }
        if (mine.distanceTo(posX, posZ) > MINE_REACH) {
            working = false;
            if (getNavigator().noPath() && --planTicks <= 0) {
                planTicks = SafeMode.stretch(20);
                double[] spot = mine.nearestOutside(posX, posZ);
                walkToward(spot[0], spot[1]);
            }
            if (!madeProgress()) {
                guardHere();
            }
            return;
        }
        if (!working) {
            working = true;
            getNavigator().clearPathEntity();
        }
        progressTicks = 0;
        getLookHelper().setLookPosition(mine.getCenterX(), mine.groundY + 1.5, mine.getCenterZ(), 10, 30);
        if (ticksExisted % 12 == 0) {
            swingItem();
            worldObj.playSoundAtEntity(this, "dig.stone", 0.5F, 0.8F + rand.nextFloat() * 0.4F);
        }
        Team team = game.getTeam(teamId);
        int needed = Config.mineSeconds * 20;
        if (team != null && team.has(Upgrade.DIAMOND_PICKAXES)) {
            needed = needed / 2;
        } else if (team != null && team.has(Upgrade.PICKAXES)) {
            needed = needed * 2 / 3;
        }
        if (++mineTicks < Math.max(1, needed)) {
            return;
        }
        mineTicks = 0;
        long[] gold = new long[carrying.length];
        gold[Resource.GOLD.ordinal()] = game.mine(mine, Config.mineGold);
        if (mine.isDepleted()) {
            Buildings.get()
                .features()
                .deplete((WorldServer) worldObj, game, mine);
        }
        if (gold[Resource.GOLD.ordinal()] > 0) {
            gather(gold);
        }
    }

    /** Whether any leaves are right up against it. */
    private boolean touchingLeaves() {
        AxisAlignedBB box = boundingBox.expand(0.3, 0.1, 0.3);
        for (int x = MathHelper.floor_double(box.minX); x <= MathHelper.floor_double(box.maxX); x++) {
            for (int y = MathHelper.floor_double(box.minY); y <= MathHelper.floor_double(box.maxY); y++) {
                for (int z = MathHelper.floor_double(box.minZ); z <= MathHelper.floor_double(box.maxZ); z++) {
                    if (worldObj.getBlock(x, y, z)
                        .getMaterial() == Material.leaves) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Walks to each spot in turn and puts a torch there, paying for it in wood, unless the spot has been lit or built
     * on meanwhile. Out of wood, or out of spots, it stands guard where it is.
     */
    private void tickLight() {
        if (torches.isEmpty()) {
            getNavigator().clearPathEntity();
            guardHere();
            return;
        }
        int[] spot = torches.get(0);
        if (!Torches.stillDark(worldObj, spot[0], spot[1], spot[2])) {
            torches.remove(0);
            startOrder();
            return;
        }
        if (distanceTo(spot[0] + 0.5, spot[2] + 0.5) > TORCH_REACH || Math.abs(posY - spot[1]) > 3) {
            if (getNavigator().noPath() && --planTicks <= 0) {
                planTicks = SafeMode.stretch(20);
                walkToward(spot[0] + 0.5, spot[2] + 0.5);
            }
            if (!madeProgress()) {
                // Cannot get there: on to the next one.
                torches.remove(0);
                startOrder();
            }
            return;
        }
        Game game = GameManager.getGame();
        Team team = game == null ? null : game.getTeam(teamId);
        if (team == null) {
            return;
        }
        if (Config.torchWood > 0) {
            Map<Resource, Long> cost = new EnumMap<>(Resource.class);
            cost.put(Resource.WOOD, (long) Config.torchWood);
            if (!team.spend(cost)) {
                getNavigator().clearPathEntity();
                guardHere();
                return;
            }
        }
        getLookHelper().setLookPosition(spot[0] + 0.5, spot[1], spot[2] + 0.5, 10, 30);
        swingItem();
        worldObj.setBlock(spot[0], spot[1], spot[2], Blocks.torch, 5, 3);
        worldObj.playSoundEffect(spot[0] + 0.5, spot[1] + 0.5, spot[2] + 0.5, "dig.wood", 0.6F, 1.2F);
        WebMap.blocksChanged(worldObj, spot[0], spot[2], spot[0], spot[2]);
        torches.remove(0);
        startOrder();
    }

    /**
     * Hunts an animal down, then carves food off its carcass, carrying it to a store whenever its hands are full and
     * coming back for more. Once the carcass is eaten up it goes after the nearest animal around; with none left, it
     * takes home what it has and waits there.
     */
    private void tickHunt() {
        if (delivering) {
            deliver();
            return;
        }
        Hunting.Carcass carcass = Hunting.get(carcassId);
        if (carcass == null) {
            carcassId = 0;
            EntityLivingBase animal = resolvePrey();
            if (animal != null) {
                chase(animal);
                return;
            }
            // Down, by this worker or another unit: to its carcass, if it left one, or on to the next.
            Hunting.Carcass left = Hunting.nearest(preyX, preyZ, 4);
            EntityLivingBase next = left == null ? nearestPrey() : null;
            if (left != null) {
                carcassId = left.id;
                working = false;
                startOrder();
            } else if (next != null) {
                orderHunt(next);
            } else if (getCarried() > 0) {
                delivering = true;
                working = false;
                startOrder();
            } else {
                getNavigator().clearPathEntity();
                guardHere();
            }
            return;
        }
        if (distanceTo(carcass.x, carcass.z) > CARVE_REACH) {
            working = false;
            if (getNavigator().noPath() && --planTicks <= 0) {
                planTicks = SafeMode.stretch(20);
                walkToward(carcass.x, carcass.z);
            }
            if (!madeProgress()) {
                guardHere();
            }
            return;
        }
        if (!working) {
            working = true;
            getNavigator().clearPathEntity();
        }
        progressTicks = 0;
        getLookHelper().setLookPosition(carcass.x, carcass.y, carcass.z, 10, 30);
        if (ticksExisted % 15 == 0) {
            swingItem();
        }
        if (++carveTicks < Math.max(1, Config.huntSeconds * 20)) {
            return;
        }
        carveTicks = 0;
        long[] food = new long[carrying.length];
        food[Resource.FOOD.ordinal()] = Hunting.carve(carcass, Config.huntFood);
        if (food[Resource.FOOD.ordinal()] > 0) {
            gather(food);
        }
        if (carcass.getFood() <= 0) {
            carcassId = 0;
            prey = null;
            preyId = null;
            preyX = carcass.x;
            preyZ = carcass.z;
        }
    }

    /** Runs the animal down and hits it until it falls. */
    private void chase(EntityLivingBase animal) {
        working = false;
        preyX = animal.posX;
        preyZ = animal.posZ;
        getLookHelper().setLookPositionWithEntity(animal, 30, 30);
        double distanceSq = getDistanceSq(animal.posX, animal.boundingBox.minY, animal.posZ);
        double reach = width * 2 * width * 2 + animal.width;
        if (distanceSq <= reach + 1) {
            if (attackCooldown <= 0) {
                attackCooldown = 15;
                swingItem();
                animal.attackEntityFrom(DamageSource.causeMobDamage(this), HUNT_DAMAGE);
            }
            progressTicks = 0;
            return;
        }
        if (--planTicks <= 0) {
            planTicks = 10 + rand.nextInt(5);
            if (Math.sqrt(distanceSq) > LEG || !pathTo(animal)) {
                walkToward(animal.posX, animal.posZ);
            }
        }
        if (!madeProgress()) {
            guardHere();
        }
    }

    private EntityLivingBase resolvePrey() {
        if (prey != null && (!prey.isEntityAlive() || prey.worldObj != worldObj)) {
            prey = null;
            preyId = null;
        }
        if (prey == null && preyId != null) {
            prey = Units.get()
                .findLiving(worldObj, preyId);
            if (prey == null || !prey.isEntityAlive()) {
                prey = null;
                preyId = null;
            }
        }
        return prey;
    }

    /** The nearest animal worth hunting around where the last one fell, or null. */
    private EntityLivingBase nearestPrey() {
        EntityLivingBase best = null;
        double bestDistance = NEXT_PREY_RANGE * NEXT_PREY_RANGE;
        for (Object object : worldObj
            .getEntitiesWithinAABB(EntityLivingBase.class, boundingBox.expand(NEXT_PREY_RANGE, 6, NEXT_PREY_RANGE))) {
            EntityLivingBase other = (EntityLivingBase) object;
            if (!other.isEntityAlive() || Hunting.foodOf(other) <= 0) {
                continue;
            }
            double dx = other.posX - preyX;
            double dz = other.posZ - preyZ;
            if (dx * dx + dz * dz < bestDistance) {
                best = other;
                bestDistance = dx * dx + dz * dz;
            }
        }
        return best;
    }

    /** The nearest town hall or storehouse of the unit's team, or null. */
    private Building store() {
        Game game = GameManager.getGame();
        return game == null ? null : Buildings.nearestStore(game, teamId, posX, posZ);
    }

    /** Carries what the worker gathered to the nearest store and hands it to the team, then goes back to work. */
    private void deliver() {
        working = false;
        Building store = store();
        if (store == null) {
            // Nowhere to take it; wait where it is until there is.
            getNavigator().clearPathEntity();
            progressTicks = 0;
            return;
        }
        if (store.distanceTo(posX, posZ) > Buildings.REACH) {
            walkTo(store);
            return;
        }
        Game game = GameManager.getGame();
        Team team = game.getTeam(teamId);
        if (team != null) {
            for (Resource resource : Resource.values()) {
                if (carrying[resource.ordinal()] > 0) {
                    team.addResource(resource, carrying[resource.ordinal()]);
                }
            }
        }
        Arrays.fill(carrying, 0);
        delivering = false;
        startOrder();
    }

    /** The enemy building an attack order is against, or null once it is gone or no longer an enemy's. */
    private Building targetBuilding() {
        Game game = GameManager.getGame();
        Building building = game == null ? null : game.getBuilding(buildingId);
        if (building == null) {
            return null;
        }
        Team team = game.getTeam(teamId);
        Team owner = game.getTeam(building.team);
        return team != null && owner != null && game.areEnemies(team, owner) ? building : null;
    }

    private void tickAttackBuilding() {
        Building building = targetBuilding();
        if (building == null && breakingId != 0 && buildingId == breakingId) {
            // Through the wall: on with what it was doing.
            resumeAfterBreach();
            return;
        }
        if (building == null) {
            if (defending) {
                backToPost();
            } else {
                nextAttack();
            }
            return;
        }
        // Enemies coming at a unit on guard, or on an attack move, come first.
        if ((defending || attackMove) && --scanTicks <= 0) {
            scanTicks = 10 + rand.nextInt(5);
            EntityLivingBase enemy = Units.get()
                .findEnemyNear(this, guardRange());
            if (enemy != null) {
                if (defending) {
                    defend(enemy);
                } else {
                    engage(enemy);
                }
                return;
            }
        }
        if (kind.landsToFight() && building.distanceTo(posX, posZ) <= LAND_RANGE) {
            landing = true;
        }
        if (building.distanceTo(posX, posZ) <= buildingReach()) {
            getNavigator().clearPathEntity();
            getLookHelper().setLookPosition(building.getCenterX(), building.groundY + 1, building.getCenterZ(), 30, 30);
            // Knights hit buildings harder than warriors, and heroes harder still.
            // Orks and ogres smash them harder still.
            int damage = (int) (Config.unitBuildingDamage * (1 + (kind.extraDamage + kind.extraArrowDamage) / 3)
                * kind.buildingDamageFactor());
            // Bare fists barely dent a wall: unarmed goblins hit buildings a third as hard.
            if (unarmed(kind, team())) {
                damage = Math.max(1, damage / PUNCH_BUILDING_DIVISOR);
            }
            if (kind.ranged) {
                if (drawBow()) {
                    // A trebuchet's stone does its damage where it bursts.
                    if (kind.isSiege()) {
                        throwStone(building.getCenterX(), building.groundY + 1, building.getCenterZ());
                        progressTicks = 0;
                        return;
                    }
                    // A wizard's spell, or an archer's arrow; either way the building takes the same.
                    if (kind.isCaster()) {
                        EntitySpell spell = new EntitySpell(worldObj, this, teamId, pickSpell(null), 0);
                        spell.aimAt(building.getCenterX(), building.groundY + 2, building.getCenterZ());
                        worldObj.spawnEntityInWorld(spell);
                    } else {
                        EntityTeamArrow arrow = new EntityTeamArrow(worldObj, this);
                        arrow.aimAt(building.getCenterX(), building.groundY + 2, building.getCenterZ(), 0);
                        worldObj.spawnEntityInWorld(arrow);
                        playSound("random.bow", 1.0F, 1.0F / (rand.nextFloat() * 0.4F + 0.8F));
                    }
                    Buildings.get()
                        .damage(building, damage / 2, getLabel(), this);
                }
            } else if (attackCooldown <= 0) {
                attackCooldown = 20;
                swingItem();
                Buildings.get()
                    .damage(building, damage, getLabel(), this);
            }
            if (GameManager.getGame() != null && GameManager.getGame()
                .getBuilding(building.id) == null) {
                WarFavor.razed(this);
            }
            progressTicks = 0;
            return;
        }
        walkTo(building);
    }

    private double buildingReach() {
        if (kind.isSiege()) {
            return archerRange();
        }
        return kind.ranged ? ARCHER_BUILDING_RANGE : Buildings.REACH;
    }

    /** How far an archer shoots, with its team's upgrades; Armadyl's archers see and shoot farther. */
    double archerRange() {
        Team team = team();
        double range = ARCHER_RANGE + kind.extraRange + (team != null && team.has(Upgrade.FLETCHING) ? 4 : 0);
        if (team != null && team.getFaction() == Faction.ARMADYL && kind == UnitKind.ARCHER) {
            range += 2;
        }
        if (team != null && team.has(Upgrade.KEEN_SIGHT)
            && (kind == UnitKind.ARCHER || kind == UnitKind.AVIANSIE_RANGER)) {
            range += 2;
        }
        return range;
    }

    /** Whether it is an archer of Armadyl or an aviansie ranger well above the target, to shoot farther and harder. */
    private boolean shootsFromAbove(EntityLivingBase target) {
        if (target == null || posY - target.posY < HIGH_SHOT) {
            return false;
        }
        Team team = team();
        return kind == UnitKind.AVIANSIE_RANGER
            || kind == UnitKind.ARCHER && team != null && team.getFaction() == Faction.ARMADYL;
    }

    /** Range at which a guarding unit notices enemies: farther for archers, who shoot from where they stand. */
    private double guardRange() {
        return (kind.ranged ? archerRange() : GUARD_RANGE) * stance.rangeFactor;
    }

    /** Whether the unit can hit the target from where it stands, by sword or by bow. */
    private boolean inReach(EntityLivingBase target) {
        double distanceSq = getDistanceSq(target.posX, target.boundingBox.minY, target.posZ);
        if (kind.ranged) {
            double range = archerRange() + (shootsFromAbove(target) ? 2 : 0);
            return distanceSq <= range * range;
        }
        return distanceSq <= meleeReachSq(target, 1);
    }

    private void shoot(EntityLivingBase victim) {
        if (kind.isSiege()) {
            throwStone(victim.posX, victim.boundingBox.minY, victim.posZ);
            return;
        }
        if (kind.isCaster()) {
            cast(victim);
            return;
        }
        Team team = team();
        EntityTeamArrow arrow = new EntityTeamArrow(worldObj, this);
        arrow.aim(
            victim,
            Config.archerDamage + kind.extraArrowDamage
                + (team != null && team.has(Upgrade.FLETCHING) ? 1 : 0)
                + (kind == UnitKind.ARCHER && team != null && team.has(Upgrade.ARMADYL_CROSSBOWS) ? 2 : 0)
                + (shootsFromAbove(victim) ? 1 : 0)
                + (kind == UnitKind.KREEARRA && lieutenantLives() ? LIEUTENANT_BONUS : 0));
        arrow.setFlaming(team != null && team.has(Upgrade.FIRE_ARROWS));
        if (kind.throwsAxes()) {
            // An axe-thrower throws the axe in its hand, with a swing of its arm.
            arrow.setAxe(true);
            swingItem();
            worldObj.spawnEntityInWorld(arrow);
            playSound("random.bow", 0.8F, 0.5F + rand.nextFloat() * 0.2F);
            return;
        }
        worldObj.spawnEntityInWorld(arrow);
        playSound("random.bow", 1.0F, 1.0F / (rand.nextFloat() * 0.4F + 0.8F));
    }

    /** Casts a spell at the victim: now and then a curse it is not already under, otherwise a strike. */
    private void cast(EntityLivingBase victim) {
        Spell spell = pickSpell(victim);
        float damage = spell.isCurse() ? 0
            : spell.damage + (kind == UnitKind.ZAMORAK_MAGE ? MAGE_EXTRA_DAMAGE : kind.extraArrowDamage);
        EntitySpell bolt = new EntitySpell(worldObj, this, teamId, spell, damage);
        if (kind == UnitKind.SKREE) {
            // Skree's gusts blow over everyone round where they land.
            bolt.setSplash(SKREE_SPLASH);
        }
        bolt.aim(victim);
        worldObj.spawnEntityInWorld(bolt);
        playSound(spell == Spell.FIRE ? "mob.ghast.fireball" : "random.fizz", 0.6F, 1.2F + rand.nextFloat() * 0.3F);
    }

    /**
     * A lesser demon's fireball, between its blows: when it is due and the target is in sight and in range, the demon
     * stops and winds up, its arm raised, and then hurls it. Returns whether it is busy throwing this tick.
     */
    private boolean hurlFireball(EntityLivingBase victim) {
        if (hurlTicks > 0) {
            getNavigator().clearPathEntity();
            if (--hurlTicks > 0) {
                return true;
            }
            setDrawing(false);
            fireballTicks = FIREBALL_MIN_TICKS + rand.nextInt(FIREBALL_MAX_TICKS - FIREBALL_MIN_TICKS + 1);
            EntitySpell ball = new EntitySpell(worldObj, this, teamId, Spell.FIREBALL, FIREBALL_DAMAGE);
            ball.aim(victim);
            worldObj.spawnEntityInWorld(ball);
            swingItem();
            playSound("mob.ghast.fireball", 1.5F, 0.6F + rand.nextFloat() * 0.2F);
            return true;
        }
        if (fireballTicks > 0 || getDistanceSqToEntity(victim) > FIREBALL_RANGE * FIREBALL_RANGE
            || !getEntitySenses().canSee(victim)) {
            return false;
        }
        hurlTicks = FIREBALL_WINDUP;
        setDrawing(true);
        getNavigator().clearPathEntity();
        ((WorldServer) worldObj).func_147487_a("flame", posX, posY + height * 0.8, posZ, 15, 0.4, 0.4, 0.4, 0.02);
        playSound("mob.blaze.breathe", 1.0F, 0.6F);
        return true;
    }

    /** One of the spells it knows: a curse the victim is not under, one time in three, else a strike at random. */
    private Spell pickSpell(EntityLivingBase victim) {
        List<Spell> strikes = new ArrayList<>();
        List<Spell> curses = new ArrayList<>();
        for (Spell spell : kind.spells()) {
            if (!spell.isCurse()) {
                strikes.add(spell);
            } else if (victim != null && !victim.isPotionActive(spell.potion)) {
                curses.add(spell);
            }
        }
        if (!curses.isEmpty() && (strikes.isEmpty() || rand.nextInt(3) == 0)) {
            return curses.get(rand.nextInt(curses.size()));
        }
        return strikes.isEmpty() ? Spell.FIRE : strikes.get(rand.nextInt(strikes.size()));
    }

    /** Walks toward the nearest side of a building; gives up and guards when stuck too long. */
    private void walkTo(Building building) {
        if (getNavigator().noPath() && --planTicks <= 0) {
            planTicks = SafeMode.stretch(20);
            double[] spot = building.nearestOutside(posX, posZ);
            walkToward(spot[0], spot[1]);
        }
        if (!madeProgress()) {
            guardHere();
        }
    }

    private void tickAttack() {
        EntityLivingBase current = resolveTarget();
        boolean tooFar = defending && hasPost
            && current != null
            && (stance == Stance.HOLD ? !inReach(current) : current.getDistance(postX, current.posY, postZ) > leash());
        if (current == null || tooFar) {
            if (defending) {
                backToPost();
            } else {
                nextAttack();
            }
            return;
        }
        getLookHelper().setLookPositionWithEntity(current, 30, 30);
        if (kind == UnitKind.LESSER_DEMON && hurlFireball(current)) {
            progressTicks = 0;
            return;
        }
        double distanceSq = getDistanceSq(current.posX, current.boundingBox.minY, current.posZ);
        if (hasSpot) {
            // First into line with the other archers, unless the target has gone elsewhere meanwhile.
            double drift = Math.hypot(current.posX - anchorX, current.posZ - anchorZ);
            if (drift > SPOT_DRIFT || distanceTo(spotX, spotZ) <= 1.2) {
                hasSpot = false;
                getNavigator().clearPathEntity();
            } else {
                if (getNavigator().noPath() && --planTicks <= 0) {
                    planTicks = SafeMode.stretch(20);
                    walkToward(spotX, spotZ);
                }
                if (!madeProgress()) {
                    hasSpot = false;
                }
                return;
            }
        }
        if (!kind.ranged && current instanceof EntityUnit && ((EntityUnit) current).isAirborne() && !isAirborne()) {
            // Out of reach of its sword: let it go.
            target = null;
            targetId = null;
            if (defending) {
                backToPost();
            } else {
                nextAttack();
            }
            return;
        }
        if (kind.landsToFight() && Math.hypot(current.posX - posX, current.posZ - posZ) <= LAND_RANGE
            && !(current instanceof EntityUnit && ((EntityUnit) current).isAirborne())) {
            landing = true;
        }
        double reach = archerRange() + (shootsFromAbove(current) ? 2 : 0);
        if (kind.ranged && distanceSq <= reach * reach && getEntitySenses().canSee(current)) {
            getNavigator().clearPathEntity();
            if (drawBow()) {
                shoot(current);
            }
            progressTicks = 0;
            return;
        }
        if (!kind.ranged && distanceSq <= meleeReachSq(current, 0)) {
            if (attackCooldown <= 0 && getEntitySenses().canSee(current)) {
                attackCooldown = 20;
                swingItem();
                attackEntityAsMob(current);
            }
            progressTicks = 0;
            return;
        }
        if (--planTicks <= 0) {
            planTicks = 10 + rand.nextInt(5);
            if (Math.sqrt(distanceSq) > 3) {
                triedToMove = true;
            }
            if (Math.sqrt(distanceSq) > LEG || !pathTo(current)) {
                walkToward(current.posX, current.posZ);
            }
        }
        if (!madeProgress()) {
            if (defending) {
                backToPost();
            } else {
                // Out of reach: on to the next enemy queued, if any.
                nextAttack();
            }
        }
    }

    private void tickGuard() {
        if (!hasPost) {
            postX = posX;
            postZ = posZ;
            hasPost = true;
        }
        if (kind.fights() && stance != Stance.PASSIVE && --scanTicks <= 0) {
            scanTicks = SafeMode.stretch(10 + rand.nextInt(5));
            EntityLivingBase enemy = Units.get()
                .findEnemyNear(this, guardRange());
            if (enemy != null && (stance != Stance.HOLD || inReach(enemy))) {
                defend(enemy);
                return;
            }
            double buildingRange = kind.ranged ? ARCHER_BUILDING_RANGE
                : stance == Stance.HOLD ? Buildings.REACH : GUARD_RANGE;
            Building building = Units.get()
                .findEnemyBuildingNear(this, buildingRange, !aiControlled);
            if (building != null) {
                order = Order.ATTACK_BUILDING;
                buildingId = building.id;
                defending = true;
                startOrder();
                return;
            }
        }
        if (distanceTo(postX, postZ) > 2 && getNavigator().noPath() && --planTicks <= 0) {
            planTicks = SafeMode.stretch(40);
            walkToward(postX, postZ);
        }
    }

    private void defend(EntityLivingBase enemy) {
        defend(enemy, false);
    }

    /** Fights the enemy from guard; one that hit the unit it follows further from its post. */
    private void defend(EntityLivingBase enemy, boolean hitBy) {
        order = Order.ATTACK;
        target = enemy;
        targetId = null;
        defending = true;
        startOrder();
        provoked = hitBy;
    }

    /**
     * How far from the unit's post an enemy it picked up on guard may be before it gives up and goes back. An archer
     * shoots from where it stands, so its range adds to how far it walks; whoever hit the unit it follows further.
     */
    private double leash() {
        double chase = provoked ? Math.max(stance.chaseRange, PURSUIT_RANGE) : stance.chaseRange;
        return chase + (kind.ranged ? archerRange() : 0);
    }

    private EntityLivingBase resolveTarget() {
        if (target != null && (!target.isEntityAlive() || target.worldObj != worldObj)) {
            target = null;
        }
        if (target instanceof EntityPlayer && Commanders.get()
            .isCommanding(target.getUniqueID())) {
            // They went up to command; their body stayed here.
            target = Commanders.get()
                .bodyOf(target.getUniqueID());
        }
        if (target == null && targetId != null) {
            target = Units.get()
                .findLiving(worldObj, targetId);
            if (target == null || !target.isEntityAlive()) {
                target = null;
                targetId = null;
            }
        }
        return target;
    }

    /**
     * Plans a path toward x, z: straight at it at most {@link #LEG} blocks, or if that fails a shorter leg off to
     * either side. When nothing works it walks straight ahead and hopes.
     */
    private void walkToward(double x, double z) {
        if (distanceTo(x, z) > 3) {
            triedToMove = true;
        }
        if (kind.flies()) {
            // Straight there, over whatever is in the way.
            getNavigator().tryMoveToXYZ(x, posY, z, SPEED);
            return;
        }
        double[] next = nextWaypoint(x, z);
        if (next == null) {
            return;
        }
        x = next[0];
        z = next[1];
        double dx = x - posX;
        double dz = z - posZ;
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < 0.01) {
            return;
        }
        double side = stalls % 2 == 0 ? 1 : -1;
        double[] angles = stalls == 0 ? new double[] { 0, 35, -35, 70, -70 }
            : new double[] { 35 * side, -35 * side, 70 * side, -70 * side, 0 };
        for (double leg : new double[] { Math.min(distance, LEG), Math.min(distance, LEG / 2) }) {
            for (double degrees : angles) {
                double angle = Math.toRadians(degrees);
                double ux = (dx * Math.cos(angle) - dz * Math.sin(angle)) / distance;
                double uz = (dx * Math.sin(angle) + dz * Math.cos(angle)) / distance;
                double wx = posX + ux * leg;
                double wz = posZ + uz * leg;
                Game game = GameManager.getGame();
                if (game != null) {
                    wx = Math.max(game.getMinX() + 0.5, Math.min(game.getMaxX() + 0.5, wx));
                    wz = Math.max(game.getMinZ() + 0.5, Math.min(game.getMaxZ() + 0.5, wz));
                }
                int wy = worldObj.getTopSolidOrLiquidBlock(MathHelper.floor_double(wx), MathHelper.floor_double(wz));
                if (pathTo(wx, wy, wz)) {
                    return;
                }
            }
        }
        getMoveHelper().setMoveTo(posX + dx / distance * 4, posY, posZ + dz / distance * 4, SPEED);
    }

    /**
     * Where to head for now on the way to x, z: past one leg away, or with a wall in between, the next waypoint of a
     * route planned around what is in the way; close by, or with no route, x, z itself. Null when it got to an enemy
     * wall its route goes through and set about breaking it instead.
     */
    private double[] nextWaypoint(double x, double z) {
        Game game = GameManager.getGame();
        if (distanceTo(x, z) <= LEG && (game == null || !wallBetween(game, x, z))) {
            route = null;
            breachId = 0;
            return new double[] { x, z };
        }
        if (route != null && game != null && game.getLastBuildingId() > routeBuildingId) {
            if (Routes.isCut(game, teamId, posX, posZ, route, routeBuildingId)) {
                // Something went up across the way since it was planned.
                route = null;
            }
            routeBuildingId = game.getLastBuildingId();
        }
        if (route == null || Math.abs(routeX - x) > 3 || Math.abs(routeZ - z) > 3) {
            route = null;
            breachId = 0;
            if (game != null && (planning == null || !planning.leadsTo(x, z))) {
                planning = Routes.request(worldObj, game, teamId, mayBreach(), posX, posZ, x, z);
                routeBuildingId = game.getLastBuildingId();
            }
            // Until the route is ready, or when no way was found, straight at it; with none found, asked again next
            // time.
            return new double[] { x, z };
        }
        while (!route.isEmpty() && distanceTo(route.get(0)[0], route.get(0)[1]) < 3) {
            route.remove(0);
        }
        if (route.isEmpty() && breachId != 0) {
            return breakThrough(game) ? null : new double[] { x, z };
        }
        return route.isEmpty() ? new double[] { x, z } : route.get(0);
    }

    /**
     * Takes the route asked for once its search is done, and has the unit set out on it now rather than at its next
     * look at the way.
     */
    private void takePlannedRoute() {
        if (planning == null || !planning.isDone()) {
            return;
        }
        Routes.Route found = planning.getRoute();
        if (found != null) {
            route = found.waypoints;
            breachId = found.breach;
            routeX = planning.toX;
            routeZ = planning.toZ;
            planTicks = 0;
            getNavigator().clearPathEntity();
        }
        planning = null;
    }

    /**
     * Whether a wall or gate it cannot go through stands on the straight line from the unit to x, z, so that the
     * vanilla pathfinder, which looks only a short way ahead, would walk it into the wall.
     */
    private boolean wallBetween(Game game, double x, double z) {
        Team own = team();
        int minX = MathHelper.floor_double(Math.min(posX, x));
        int minZ = MathHelper.floor_double(Math.min(posZ, z));
        int sizeX = MathHelper.floor_double(Math.max(posX, x)) - minX + 1;
        int sizeZ = MathHelper.floor_double(Math.max(posZ, z)) - minZ + 1;
        double distance = distanceTo(x, z);
        int steps = (int) Math.ceil(distance * 2);
        for (Building building : game.getBuildings()) {
            if (!building.type.isWall() || !building.overlaps(minX, minZ, sizeX, sizeZ, 0)
                || building.covers(posX, posZ, 0)
                || building.covers(x, z, 0)) {
                continue;
            }
            Team owner = game.getTeam(building.team);
            if (building.type == BuildingType.GATE && own != null && owner != null && !game.areEnemies(own, owner)) {
                continue;
            }
            for (int i = 1; i < steps; i++) {
                if (building.covers(posX + (x - posX) * i / steps, posZ + (z - posZ) * i / steps, 0)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether the computer may have it break through an enemy wall in its way: one of its fighters on an attack, but
     * not one on guard, which keeps near its post.
     */
    private boolean mayBreach() {
        return aiControlled && kind.fights()
            && !isWorker()
            && !defending
            && (attackMove || order == Order.ATTACK || order == Order.ATTACK_BUILDING);
    }

    /**
     * At the enemy wall its route goes through: attacks the wall, to go back to what it was doing once it is down.
     * False when the wall is gone meanwhile, and the way is planned again.
     */
    private boolean breakThrough(Game game) {
        Building wall = game == null ? null : game.getBuilding(breachId);
        breachId = 0;
        route = null;
        Team own = team();
        Team owner = wall == null ? null : game.getTeam(wall.team);
        if (wall == null || own == null || owner == null || !game.areEnemies(own, owner)) {
            return false;
        }
        // Already breaking a wall, it goes back to what it was doing before that one.
        if (breakingId == 0 || order != Order.ATTACK_BUILDING || buildingId != breakingId) {
            resumeOrder = order;
            resumeBuildingId = buildingId;
            resumeTarget = target;
            resumeTargetId = targetId;
        }
        breakingId = wall.id;
        order = Order.ATTACK_BUILDING;
        buildingId = wall.id;
        target = null;
        targetId = null;
        startOrder();
        WarOfTheGods.LOG.debug("{} breaks through {} in its way", getLabel(), wall.describe(game));
        return true;
    }

    /** The wall it broke through is down: back to the order it had before. */
    private void resumeAfterBreach() {
        breakingId = 0;
        order = resumeOrder == null ? Order.IDLE : resumeOrder;
        buildingId = resumeBuildingId;
        target = resumeTarget;
        targetId = resumeTargetId;
        resumeOrder = null;
        resumeTarget = null;
        resumeTargetId = null;
        if (order == Order.IDLE) {
            nextAttack();
            return;
        }
        startOrder();
    }

    /**
     * Every two seconds, whether a unit that is trying to get somewhere got anywhere, whatever it has been ordered
     * meanwhile. Stuck in water, as in a river with banks it cannot climb, it is put on dry land; stuck on land, it
     * gets one hop out to open ground, and another only once it has got going again.
     */
    private void watchStuck() {
        if (++stuckTicks < 40) {
            return;
        }
        stuckTicks = 0;
        boolean tried = triedToMove;
        triedToMove = false;
        double moved = distanceTo(stuckX, stuckZ);
        stuckX = posX;
        stuckZ = posZ;
        if (!tried || moved >= 1.5 || order == Order.IDLE) {
            stuckChecks = 0;
            return;
        }
        stuckChecks++;
        if (isInWater() ? stuckChecks % 2 == 0 : stuckChecks == 2) {
            route = null;
            planTicks = 0;
            rescue();
        }
    }

    /** Checks every two seconds that the unit got somewhere; returns false once it has been stuck too long. */
    private boolean madeProgress() {
        if (++progressTicks < 40) {
            return true;
        }
        progressTicks = 0;
        double moved = distanceTo(progressX, progressZ);
        progressX = posX;
        progressZ = posZ;
        if (moved >= 1.5) {
            stalls = 0;
            return true;
        }
        stalls++;
        planTicks = 0;
        route = null;
        getNavigator().clearPathEntity();
        if (stalls == 2 && !kind.flies()) {
            // Stuck in a hole, on a ledge or in a corner of a building: a hop out to open ground, as in Millenaire.
            rescue();
        }
        return stalls < MAX_STALLS;
    }

    /**
     * The emergency way out for a stuck unit: puts it on the nearest open ground two or more blocks away, with room
     * to stand, out of water and off every building's footprint but a bridge's. Returns false if there is none within 8
     * blocks.
     */
    public boolean rescue() {
        int x0 = MathHelper.floor_double(posX);
        int y0 = MathHelper.floor_double(posY);
        int z0 = MathHelper.floor_double(posZ);
        Game game = GameManager.getGame();
        for (int radius = 2; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    int x = x0 + dx;
                    int z = z0 + dz;
                    Building building = game == null ? null : game.getBuildingAt(x + 0.5, z + 0.5);
                    if (building != null && building.type != BuildingType.BRIDGE) {
                        continue;
                    }
                    for (int dy = 3; dy >= -12; dy--) {
                        int y = y0 + dy;
                        if (standable(x, y, z)) {
                            getNavigator().clearPathEntity();
                            setPositionAndUpdate(x + 0.5, y, z + 0.5);
                            stalls = 0;
                            progressX = posX;
                            progressZ = posZ;
                            stuckX = posX;
                            stuckZ = posZ;
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Whether the unit stands on leaves, up a tree. */
    private boolean onLeaves() {
        return onGround && worldObj
            .getBlock(MathHelper.floor_double(posX), MathHelper.floor_double(posY - 0.2), MathHelper.floor_double(posZ))
            .getMaterial() == Material.leaves;
    }

    /**
     * Whether a unit can stand with its feet at x, y, z: solid ground under it that is not leaves, two free blocks,
     * no water.
     */
    private boolean standable(int x, int y, int z) {
        Material ground = worldObj.getBlock(x, y - 1, z)
            .getMaterial();
        Material feet = worldObj.getBlock(x, y, z)
            .getMaterial();
        Material head = worldObj.getBlock(x, y + 1, z)
            .getMaterial();
        return ground.isSolid() && ground != Material.leaves
            && !feet.blocksMovement()
            && !feet.isLiquid()
            && !head.blocksMovement()
            && !head.isLiquid();
    }

    /** A short path to a spot by the vanilla pathfinder, timed for /rts perf; false when none was found. */
    private boolean pathTo(double x, double y, double z) {
        long start = Perf.start();
        boolean found = getNavigator().tryMoveToXYZ(x, y, z, SPEED * pace);
        Perf.end(Perf.Section.SHORT_PATHS, start);
        return found;
    }

    /** A short path to an entity by the vanilla pathfinder, timed for /rts perf; false when none was found. */
    private boolean pathTo(Entity entity) {
        long start = Perf.start();
        boolean found = getNavigator().tryMoveToEntityLiving(entity, SPEED);
        Perf.end(Perf.Section.SHORT_PATHS, start);
        return found;
    }

    private double distanceTo(double x, double z) {
        double dx = x - posX;
        double dz = z - posZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---------------------------------------------------------------- flight

    /** How high over the ground, trees and roofs included, fliers keep, and how fast they fly, in blocks a tick. */
    private static final double FLY_HEIGHT = 5;
    private static final double FLY_SPEED = 0.3;
    /** How much faster updrafts make them. */
    private static final double UPDRAFT_SPEED = 1.25;
    /** How close to what it fights, across the ground, an aviansie warrior comes down to fight it on foot. */
    private static final double LAND_RANGE = 6;
    /** How high over the ground a flier is out of reach of blows. */
    private static final double AIRBORNE = 2.5;
    /** What the first blow after a dive adds, Kilisa's more, and how long after landing it has to land. */
    private static final int DIVE_BONUS = 4;
    private static final int KILISA_DIVE_BONUS = 6;
    private static final int DIVE_TICKS = 60;
    /** How often Kree'arra beats his wings, how far that throws enemies round him, and how hard it hits them. */
    private static final int WING_BEAT_TICKS = 300;
    private static final double WING_BEAT_RANGE = 6;
    private static final double WING_BEAT_PUSH = 1.2;
    private static final float WING_BEAT_DAMAGE = 3;
    /** What Kree'arra's shots add while one of his lieutenants lives. */
    private static final int LIEUTENANT_BONUS = 3;

    /** Where a flier is flying to, made when first asked for. */
    private FlightNavigator flight;
    /** Whether it comes down this tick to fight on foot, decided afresh each tick by what it fights. */
    private boolean landing;
    private boolean wasAirborne;
    private int diveTicks;
    private int wingTicks = WING_BEAT_TICKS;

    /** Whether it is an aviansie or one of Armadyl's heroes, which fly; a client goes by the kind it is watched as. */
    private boolean flying() {
        UnitKind watched = worldObj.isRemote ? getWatchedKind() : kind;
        return watched != null && watched.flies();
    }

    /** Whether it is a flier up in the air, out of reach of swords and spears. */
    public boolean isAirborne() {
        if (!flying() || isInWater()) {
            return false;
        }
        int ground = worldObj.getTopSolidOrLiquidBlock(MathHelper.floor_double(posX), MathHelper.floor_double(posZ));
        return posY - ground > AIRBORNE;
    }

    /** Fliers find their way by a heading straight at where they go, rather than a path over the ground. */
    @Override
    public PathNavigate getNavigator() {
        if (kind != null && kind.flies() && !worldObj.isRemote) {
            if (flight == null) {
                flight = new FlightNavigator(this, worldObj);
            }
            return flight;
        }
        return super.getNavigator();
    }

    /** Fliers fly, without falling; everything else walks. */
    @Override
    public void moveEntityWithHeading(float strafe, float forward) {
        if (!flying()) {
            super.moveEntityWithHeading(strafe, forward);
            return;
        }
        if (worldObj.isRemote) {
            // The server says where it is; in between, it glides on as it was going rather than falling.
            moveEntity(motionX, motionY, motionZ);
            motionX *= 0.91;
            motionY *= 0.91;
            motionZ *= 0.91;
        } else {
            fly();
        }
        fallDistance = 0;
        // Its wings beat as legs would walk.
        prevLimbSwingAmount = limbSwingAmount;
        double dx = posX - prevPosX;
        double dz = posZ - prevPosZ;
        float swing = Math.min(1, MathHelper.sqrt_double(dx * dx + dz * dz) * 4);
        limbSwingAmount += (swing - limbSwingAmount) * 0.4F;
        limbSwing += limbSwingAmount;
    }

    /**
     * A tick of flight: toward where it is going, keeping {@link #FLY_HEIGHT} over the ground under it and just
     * ahead, or down to the ground when it lands to fight; up over anything it flies into.
     */
    private void fly() {
        Team team = team();
        double speed = FLY_SPEED * (team != null && team.has(Upgrade.UPDRAFTS) ? UPDRAFT_SPEED : 1);
        double[] goal = flight == null ? null : flight.goal();
        double wantX = 0;
        double wantZ = 0;
        if (goal != null) {
            Game game = GameManager.getGame();
            if (game != null) {
                goal[0] = Math.max(game.getMinX() + 0.5, Math.min(game.getMaxX() + 0.5, goal[0]));
                goal[1] = Math.max(game.getMinZ() + 0.5, Math.min(game.getMaxZ() + 0.5, goal[1]));
            }
            double dx = goal[0] - posX;
            double dz = goal[1] - posZ;
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance < 0.5) {
                flight.arrived();
            } else {
                double step = Math.min(speed, distance);
                wantX = dx / distance * step;
                wantZ = dz / distance * step;
                rotationYaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90;
                renderYawOffset = rotationYaw;
            }
        }
        // Half its way each tick toward the speed it wants, so knockback and gusts still throw it about.
        motionX = motionX * 0.5 + wantX * 0.5;
        motionZ = motionZ * 0.5 + wantZ * 0.5;
        if (landing) {
            motionY = onGround ? 0 : -FLY_SPEED;
        } else {
            int x = MathHelper.floor_double(posX);
            int z = MathHelper.floor_double(posZ);
            double ground = Math.max(
                worldObj.getHeightValue(x, z),
                worldObj.getHeightValue(
                    MathHelper.floor_double(posX + wantX * 8),
                    MathHelper.floor_double(posZ + wantZ * 8)));
            motionY = Math.max(-FLY_SPEED, Math.min(FLY_SPEED, (ground + FLY_HEIGHT - posY) * 0.2));
            if (isCollidedHorizontally) {
                motionY = FLY_SPEED;
            }
        }
        moveEntity(motionX, motionY, motionZ);
        boolean airborne = isAirborne();
        if (wasAirborne && !airborne && landing) {
            // Down on the enemy from above: the first blow lands harder.
            diveTicks = DIVE_TICKS;
        }
        wasAirborne = airborne;
    }

    /** Whether one of Kree'arra's lieutenants lives on his team: Flight Kilisa, Wingman Skree or Flockleader Geerin. */
    private boolean lieutenantLives() {
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            if (unit.teamId != null && unit.teamId.equals(teamId)
                && (unit.kind == UnitKind.KILISA || unit.kind == UnitKind.SKREE || unit.kind == UnitKind.GEERIN)
                && unit.isEntityAlive()) {
                return true;
            }
        }
        return false;
    }

    /** Every so often Kree'arra beats his wings and throws the enemies round him back, hurting them. */
    private void tickWingBeat() {
        if (--wingTicks > 0) {
            return;
        }
        List<EntityLivingBase> thrown = new ArrayList<>();
        for (Object object : worldObj.getEntitiesWithinAABB(
            EntityLivingBase.class,
            boundingBox.expand(WING_BEAT_RANGE, WING_BEAT_RANGE, WING_BEAT_RANGE))) {
            EntityLivingBase other = (EntityLivingBase) object;
            if (other != this && other.isEntityAlive()
                && getDistanceToEntity(other) <= WING_BEAT_RANGE
                && Units.get()
                    .isEnemy(this, other)) {
                thrown.add(other);
            }
        }
        if (thrown.isEmpty()) {
            // Not yet; he beats them once there is someone to throw.
            wingTicks = 20;
            return;
        }
        wingTicks = WING_BEAT_TICKS;
        swingItem();
        playSound("mob.enderdragon.wings", 1.5F, 0.8F);
        for (EntityLivingBase other : thrown) {
            double dx = other.posX - posX;
            double dz = other.posZ - posZ;
            double distance = Math.max(0.5, Math.sqrt(dx * dx + dz * dz));
            other.attackEntityFrom(DamageSource.causeMobDamage(this), WING_BEAT_DAMAGE);
            other.addVelocity(dx / distance * WING_BEAT_PUSH, 0.4, dz / distance * WING_BEAT_PUSH);
            other.velocityChanged = true;
        }
    }

    // ---------------------------------------------------------------- combat

    @Override
    public boolean attackEntityAsMob(Entity victim) {
        float damage = (float) getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        // A hobgoblin's spear goes into riders and centaurs twice as hard.
        if (kind.isSpearman() && victim instanceof EntityUnit && ((EntityUnit) victim).kind.isFast()) {
            damage *= SPEAR_VS_RIDERS;
        }
        damage += WarFavor.heroBonus(this);
        if (diveTicks > 0) {
            damage += kind == UnitKind.KILISA ? KILISA_DIVE_BONUS : DIVE_BONUS;
            diveTicks = 0;
        }
        return victim.attackEntityFrom(DamageSource.causeMobDamage(this), damage);
    }

    /** A trebuchet creaks as timber when hit and breaks apart when destroyed, rather than crying out. */
    @Override
    protected String getHurtSound() {
        return kind.isSiege() ? "dig.wood" : super.getHurtSound();
    }

    @Override
    protected String getDeathSound() {
        return kind.isSiege() ? "random.break" : super.getDeathSound();
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        // Only the server knows the teams; on a client the hit is just shown, and the server decides.
        if (worldObj.isRemote) {
            return super.attackEntityFrom(source, amount);
        }
        // A friendly arrow flies on past; turned away as a friend's hit, it would bounce off and drop.
        if (Combat.passesFriend(source, this)) {
            return false;
        }
        if (attacker != null && Units.get()
            .isAlly(this, attacker)) {
            return false;
        }
        // Up in the air, a flier is out of reach of blows, but for those of other fliers up there with it.
        if (attacker instanceof EntityLivingBase && source.getSourceOfDamage() == attacker
            && !source.isMagicDamage()
            && isAirborne()
            && !(attacker instanceof EntityUnit && ((EntityUnit) attacker).isAirborne())) {
            return false;
        }
        // Heroes hit myth units, such as lesser demons, twice as hard, blows and arrows alike.
        if (kind.isMyth() && attacker instanceof EntityUnit && ((EntityUnit) attacker).kind.hero) {
            amount *= HERO_VS_MYTH_DAMAGE;
        }
        // Goblins near Sergeant Steelwill take less from spells.
        if (source.isMagicDamage() && kind.isGoblin() && WarFavor.nearHero(this, UnitKind.STEELWILL)) {
            amount *= WarFavor.STEELWILL_SPELL_DAMAGE;
        }
        // Protect from Magic keeps fire off, so nothing burns while it is up.
        if (prayer == Prayer.MAGIC && source.isFireDamage()) {
            extinguish();
            return false;
        }
        // A protection prayer against the hit's style takes most of its damage and all of its knockback.
        Prayer style = Prayer.styleOf(source);
        if (style != Prayer.NONE && style == prayer) {
            amount *= Prayer.DAMAGE_TAKEN;
            steadyTick = ticksExisted;
        }
        // Riders: on the move for over a second, every other arrow misses and flies on past. Those that hit do less,
        // a blow up close more; a blow at the horse is a blow at its rider.
        if (kind.isMounted()) {
            if (source.isProjectile()) {
                if (movingTicks > MOUNTED_DODGE_TICKS && rand.nextFloat() < MOUNTED_DODGE_CHANCE) {
                    Combat.flyPast(source, this);
                    return false;
                }
                amount *= MOUNTED_ARROW_DAMAGE;
            } else if (attacker instanceof EntityLivingBase && source.getSourceOfDamage() == attacker
                && !source.isMagicDamage()) {
                    amount *= MOUNTED_MELEE_DAMAGE;
                }
        }
        boolean hurt = super.attackEntityFrom(source, amount);
        computerPrays(style);
        Game game = GameManager.getGame();
        if (hurt && game != null) {
            AttackAlerts.get()
                .unitAttacked(game, this, attacker, worldObj.getTotalWorldTime());
        }
        // Guarding units hit back; units on the move keep going.
        if (hurt && kind.fights()
            && stance != Stance.PASSIVE
            && attacker instanceof EntityLivingBase
            && attacker != this
            && (order == Order.IDLE || defending)) {
            defend((EntityLivingBase) attacker, true);
        }
        return hurt;
    }

    /**
     * No knockback from a hit a prayer protected against, nor from what the attacker adds to it, as a sprint; and
     * none at all for a lesser demon or a knight, which nothing pushes about.
     */
    @Override
    public void knockBack(Entity attacker, float amount, double dx, double dz) {
        if (steadyTick != ticksExisted && !isUnshakable()) {
            super.knockBack(attacker, amount, dx, dz);
        }
    }

    @Override
    public void addVelocity(double x, double y, double z) {
        if (steadyTick != ticksExisted && !isUnshakable()) {
            super.addVelocity(x, y, z);
        }
    }

    /**
     * Whether nothing pushes it about. A client knows its kind only from what the server watches; were it to go by
     * the kind it was made with, a trebuchet crowded by units would be shoved about there while it stood firm on the
     * server, and jerk back each time its position came in.
     */
    private boolean isUnshakable() {
        return (worldObj.isRemote ? getWatchedKind() : kind).isUnshakable();
    }

    /**
     * When the computer commands a hero who can switch prayers, it puts up the one against the style he was just hit
     * with, then leaves it a few seconds before switching again.
     */
    private void computerPrays(Prayer style) {
        if (kind != UnitKind.TRADIGEE || style == Prayer.NONE || style == prayer || prayerSwitchTicks > 0) {
            return;
        }
        Team team = team();
        if (team == null || !team.isAi() || team.isAiEconomy()) {
            return;
        }
        // Playing alongside people, the computer commands only the units it trained.
        boolean alongsidePlayers = !team.getMembers()
            .isEmpty();
        if (alongsidePlayers && !aiControlled) {
            return;
        }
        setPrayer(style);
        prayerSwitchTicks = AI_PRAYER_SWITCH_TICKS;
    }

    @Override
    public void onDeath(DamageSource source) {
        super.onDeath(source);
        if (!worldObj.isRemote) {
            Units.get()
                .forget(this);
        }
    }

    // ---------------------------------------------------------------- saving

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setString("Team", teamId);
        tag.setString("Kind", kind.id);
        tag.setInteger("Building", buildingId);
        int[] queued = new int[buildQueue.size()];
        for (int i = 0; i < queued.length; i++) {
            queued[i] = buildQueue.get(i);
        }
        tag.setIntArray("BuildQueue", queued);
        int[] carried = new int[carrying.length];
        for (int i = 0; i < carried.length; i++) {
            carried[i] = (int) Math.min(Integer.MAX_VALUE, carrying[i]);
        }
        tag.setIntArray("Carrying", carried);
        tag.setBoolean("Delivering", delivering);
        tag.setInteger("Number", number);
        tag.setByte("Look", (byte) look);
        tag.setIntArray("Tree", new int[] { treeX, treeY, treeZ });
        tag.setInteger("Mine", mineId);
        int[] spots = new int[torches.size() * 3];
        for (int i = 0; i < torches.size(); i++) {
            System.arraycopy(torches.get(i), 0, spots, i * 3, 3);
        }
        tag.setIntArray("Torches", spots);
        // A fight picked up while guarding is not worth keeping; the unit is back on guard after a restart.
        tag.setString("Stance", stance.id);
        tag.setString("Prayer", prayer.id);
        // Nor is following someone, who may not be online when the server starts again.
        // Nor is one throw at a spot.
        tag.setString(
            "Order",
            defending || order == Order.FOLLOW || order == Order.BOMBARD ? Order.IDLE.name() : order.name());
        tag.setInteger("TrainedAt", trainedAt);
        tag.setBoolean("AiControlled", aiControlled);
        tag.setDouble("GoalX", goalX);
        tag.setDouble("GoalZ", goalZ);
        tag.setBoolean("HasPost", hasPost);
        tag.setDouble("PostX", postX);
        tag.setDouble("PostZ", postZ);
        if (targetId != null && !defending) {
            tag.setString("Target", targetId.toString());
        }
        StringBuilder enemies = new StringBuilder();
        for (UUID id : attackQueue) {
            enemies.append(enemies.length() > 0 ? "," : "")
                .append(id);
        }
        tag.setString("AttackQueue", enemies.toString());
        tag.setBoolean("AttackMove", attackMove);
        tag.setDouble("AttackMoveX", attackMoveX);
        tag.setDouble("AttackMoveZ", attackMoveZ);
        if (order == Order.HUNT && preyId != null) {
            tag.setString("Prey", preyId.toString());
        }
        tag.setDouble("PreyX", preyX);
        tag.setDouble("PreyZ", preyZ);
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        teamId = tag.getString("Team");
        UnitKind savedKind = UnitKind.byId(tag.getString("Kind"));
        kind = savedKind == null ? UnitKind.SOLDIER : savedKind;
        buildingId = tag.getInteger("Building");
        buildQueue.clear();
        for (int id : tag.getIntArray("BuildQueue")) {
            buildQueue.add(id);
        }
        trainedAt = tag.getInteger("TrainedAt");
        aiControlled = tag.getBoolean("AiControlled");
        int[] carried = tag.getIntArray("Carrying");
        for (int i = 0; i < carrying.length; i++) {
            carrying[i] = i < carried.length ? carried[i] : 0;
        }
        if (carried.length == 4) {
            // Saved before Stone and Metal became Gold.
            carrying[Resource.GOLD.ordinal()] = carried[2] + carried[3];
        }
        delivering = tag.getBoolean("Delivering");
        number = tag.getInteger("Number");
        // Units saved before they had looks take one now.
        look = tag.hasKey("Look") ? Math.max(0, tag.getByte("Look")) : rand.nextInt(LOOK_RANGE);
        int[] tree = tag.getIntArray("Tree");
        if (tree.length == 3) {
            treeX = tree[0];
            treeY = tree[1];
            treeZ = tree[2];
        }
        mineId = tag.getInteger("Mine");
        torches.clear();
        int[] spots = tag.getIntArray("Torches");
        for (int i = 0; i + 2 < spots.length; i += 3) {
            torches.add(new int[] { spots[i], spots[i + 1], spots[i + 2] });
        }
        Stance savedStance = Stance.byId(tag.getString("Stance"));
        stance = savedStance == null ? Stance.DEFENSIVE : savedStance;
        Prayer savedPrayer = Prayer.byId(tag.getString("Prayer"));
        if (savedPrayer == null || !setPrayer(savedPrayer)) {
            setPrayer(Prayer.always(kind));
        }
        try {
            order = Order.valueOf(tag.getString("Order"));
        } catch (IllegalArgumentException e) {
            order = Order.IDLE;
        }
        goalX = tag.getDouble("GoalX");
        goalZ = tag.getDouble("GoalZ");
        hasPost = tag.getBoolean("HasPost");
        postX = tag.getDouble("PostX");
        postZ = tag.getDouble("PostZ");
        targetId = null;
        if (tag.hasKey("Target")) {
            try {
                targetId = UUID.fromString(tag.getString("Target"));
            } catch (IllegalArgumentException e) {
                order = Order.IDLE;
            }
        }
        attackQueue.clear();
        for (String id : tag.getString("AttackQueue")
            .split(",")) {
            try {
                if (!id.isEmpty()) {
                    attackQueue.add(UUID.fromString(id));
                }
            } catch (IllegalArgumentException e) {
                // Skip it.
            }
        }
        attackMove = tag.getBoolean("AttackMove");
        attackMoveX = tag.getDouble("AttackMoveX");
        attackMoveZ = tag.getDouble("AttackMoveZ");
        if (order == Order.ATTACK && targetId == null) {
            order = Order.IDLE;
        }
        // Carcasses are not kept across restarts; a hunter goes after the next animal where the last one fell.
        preyId = null;
        if (tag.hasKey("Prey")) {
            try {
                preyId = UUID.fromString(tag.getString("Prey"));
            } catch (IllegalArgumentException e) {
                preyId = null;
            }
        }
        preyX = tag.hasKey("PreyX") ? tag.getDouble("PreyX") : posX;
        preyZ = tag.hasKey("PreyZ") ? tag.getDouble("PreyZ") : posZ;
    }
}
