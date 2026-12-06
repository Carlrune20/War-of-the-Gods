package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.rts.AttackAlerts;
import com.warofthegods.rts.Commanders;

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
        BOMBARD,
        /** An archer forming up, drawing and loosing its part of an arrow rain. */
        VOLLEY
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
    static final double LEG = 24;
    /** How close a unit has to get to where it was sent. */
    private static final double ARRIVED = 1.5;
    /** Range at which guarding units notice enemies. */
    static final double GUARD_RANGE = 10;
    /**
     * Movement speed: a mob's walking pace goes with the square of it, and at this it walks as fast as a player,
     * about 4.3 blocks a second.
     */
    private static final double MOVEMENT_SPEED = 0.316;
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
    /**
     * Anything drawn wider than the narrow box it moves in, as a trebuchet or a demon, keeps others from standing
     * inside it: units closer, middle to middle, than this share of their two drawn half widths are pushed apart, by
     * this much of the overlap each tick but never faster than the most, so a crowd of demons spreads out instead of
     * standing in one another.
     */
    private static final double ROOM_SHARE = 0.85;
    private static final double ROOM_PUSH = 0.08;
    private static final double ROOM_MOST_PUSH = 0.08;
    /** The widest anything is drawn, to know how far round to look for what it stands in. */
    private static final double WIDEST = TREBUCHET_HIT_WIDTH;

    /** Swords, axes, pickaxes and hoes: stone, then iron and diamond as the team researches them. */
    private static final Item[] SWORDS = { Items.stone_sword, Items.iron_sword, Items.diamond_sword };
    private static final Item[] AXES = { Items.stone_axe, Items.iron_axe, Items.diamond_axe };
    static final Item[] PICKAXES = { Items.stone_pickaxe, Items.iron_pickaxe, Items.diamond_pickaxe };
    private static final Item[] HOES = { Items.stone_hoe, Items.iron_hoe, Items.diamond_hoe };
    /** How far archers shoot, before upgrades. */
    public static final double ARCHER_RANGE = 14;
    /** How far archers shoot at buildings. */
    static final double ARCHER_BUILDING_RANGE = 9;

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
    /** The shield it carries, for its look: 0 none, 1 plain, 2 a kiteshield, 3 a runite kiteshield. */
    private static final int WATCH_SHIELD = 26;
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
    /** What an unarmed goblin's punch does to a unit, half a warrior's blow before upgrades. */
    private static final double PUNCH_DAMAGE = 0.5;
    /** Health and damage a greater demon, then a black demon, has over a lesser demon. */
    private static final int[] DEMON_HEALTH = { 0, 40, 100 };
    private static final int[] DEMON_DAMAGE = { 0, 3, 6 };
    /** How much harder a hero hits a myth unit. */
    private static final float HERO_VS_MYTH_DAMAGE = 2.0F;
    /** Ticks the computer waits after switching a hero's prayer before it switches again. */
    private static final int AI_PRAYER_SWITCH_TICKS = 100;

    String teamId = "";
    UnitKind kind = UnitKind.SOLDIER;
    private int number;
    /** Which look it wears, 0 to 127, picked at random when it is trained (see WATCH_LOOK). */
    private int look;
    /** Its name in logs and admin commands, with team and number: Red goblin 82. */
    private String label = "";
    /** The foot of the trunk of the tree a worker chops. */
    int treeX;
    int treeY;
    int treeZ;
    /** Whether the tree it last chopped was a mushroom, so it looks for another of those next; null if none. */
    Boolean harvesting;
    /** The gold mine a worker mines. */
    private int mineId;
    /** Where a worker still has to put torches, in order: x, y, z each. */
    final List<int[]> torches = new ArrayList<>();
    Order order = Order.IDLE;
    Stance stance = Stance.DEFENSIVE;
    /** The protection prayer it has up, if its kind can pray. */
    private Prayer prayer = Prayer.NONE;
    /** Ticks before the computer switches the prayer again. */
    private int prayerSwitchTicks;
    /** The tick a protected hit landed on, during which nothing knocks the unit back. */
    private int steadyTick = -1;
    /** The tick it last swung at something, after which its shield is down for a moment. */
    private int swungTick = -1000;
    /** How much of the knockback of the hit being taken gets through its shield. */
    private float knockbackShare = 1;
    /** Ticks in a row it has been on the move; a rider that has been for a while is hard to hit with arrows. */
    private int movingTicks;
    double goalX;
    double goalZ;
    double postX;
    double postZ;
    boolean hasPost;
    /** The unit or player an attack order is against, kept across restarts. */
    UUID targetId;
    EntityLivingBase target;
    /** Whether the target was picked up while guarding rather than ordered. */
    boolean defending;
    /** Enemies to attack one after another once the target is down, from a shift-click or an attack box. */
    private final List<UUID> attackQueue = new ArrayList<>();
    /** Whether the unit is on an attack move: going to x, z, fighting whatever enemies it meets on the way. */
    boolean attackMove;
    private double attackMoveX;
    private double attackMoveZ;
    /**
     * Where to walk next, one after another, once at the goal of the move it is on, from shift-clicks: x, z and 1 for
     * an attack move or 0; not saved.
     */
    private final List<double[]> moveQueue = new ArrayList<>();
    /** The building a build, work or attack order is for. */
    int buildingId;
    /** Building sites a worker builds next, one after another, once done with the one it is on. */
    final List<Integer> buildQueue = new ArrayList<>();
    /** The building that trained it, or 0. */
    private int trainedAt;
    /** Whether the computer trained it, and so commands it while it plays the team. */
    boolean aiControlled;
    /**
     * Whether a player has taken it over from the computer playing its team: the computer leaves it be until it
     * stands idle again. Not saved, so the computer has it back after a restart.
     */
    private boolean commanded;
    /** The player it follows, and its place behind them: blocks to their right and behind them. */
    private UUID leaderId;
    /** Whether it left following the player to fight with them, and goes back to following once the fight is done. */
    private boolean followAfter;
    /** Blocks from that player past which it gives up the chase, further for a target the player pointed it at. */
    private double followLeash;
    private double followAcross;
    private double followBehind;
    /** The march it is on in formation with others, or null; and its pace, a share of its own, while it leads one. */
    private March march;
    double pace = 1;
    /** While it keeps its place in a march: ticks since and its distance from its place at its last look. */
    private int placeTicks;
    private double placeDistance;
    /** Whether a worker is at the building site or workplace it was sent to, working. */
    boolean working;
    /** What a worker carries, by resource ordinal. */
    final long[] carrying = new long[Resource.values().length];
    /** Whether a worker is taking what it carries to a store. */
    boolean delivering;
    /** The animal a hunting worker is after, and where it was last seen. */
    UUID preyId;
    EntityLivingBase prey;
    double preyX;
    double preyZ;
    /** The carcass a hunting worker carves, or 0. */
    int carcassId;
    int carveTicks;
    /** Ticks an archer has drawn its bow for; 0 when it is not drawing. */
    int drawTicks;
    /** Whether the archer drew its bow this tick. */
    boolean drewThisTick;
    /** On a client, ticks the archer has been seen drawing its bow for. */
    private int clientDrawTicks;
    /** Where an archer ordered to attack goes to shoot from, in a line with the others, and where its target was. */
    boolean hasSpot;
    double spotX;
    double spotZ;
    double anchorX;
    double anchorZ;

    int attackCooldown;
    /** Ticks until a lesser demon may hurl its next fireball, and ticks left of the throw it is winding up. */
    int fireballTicks = UnitFighting.FIREBALL_MIN_TICKS;
    int hurlTicks;
    /** Ticks until a trebuchet's swinging arm lets its stone go, and where the stone is to come down. */
    private int stoneTicks;
    private double stoneX;
    private double stoneY;
    private double stoneZ;
    /** How high the ground is where a trebuchet ordered to throw at a spot is to throw; the spot is its goal. */
    double bombardY;
    int planTicks;
    int scanTicks;
    int progressTicks;
    double progressX;
    double progressZ;
    int stalls;
    /** Whether it set out for somewhere more than a few blocks off since the last look. */
    boolean triedToMove;
    /** Ticks in a row the unit has been inside a solid block. */
    private int buriedTicks;
    /**
     * The enemy wall it is breaking through, by building id, or 0; and the order it goes back to once the wall is
     * down. Not saved.
     */
    int breakingId;

    final UnitWork work = new UnitWork(this);
    final UnitFighting fighting = new UnitFighting(this);
    final UnitNavigation navigation = new UnitNavigation(this);
    final UnitFlight wings = new UnitFlight(this);
    /** Its part in an arrow rain. */
    final ArrowRain rain = new ArrowRain(this);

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
        dataWatcher.addObject(WATCH_SHIELD, (byte) 0);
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

    /** On a client, the shield it carries: 0 none, 1 plain, 2 a kiteshield, 3 a runite kiteshield. */
    public int getWatchedShield() {
        return dataWatcher.getWatchableObjectByte(WATCH_SHIELD);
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

    void setDrawing(boolean drawing) {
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
    /** Sets how it looks among others of its kind, as replays do to keep each unit looking the same throughout. */
    void setLook(int look) {
        this.look = Math.floorMod(look, LOOK_RANGE);
    }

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
    static boolean unarmed(UnitKind kind, Team team) {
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
        // Armor is for men and beasts; a trebuchet is timber. Most of what it does is take a share off blows.
        health += Shields.armorHealth(kind, team);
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
        int shield = Shields.carries(kind) ? Shields.shieldTier(team) + 1 : 0;
        if (getWatchedShield() != shield) {
            dataWatcher.updateObject(WATCH_SHIELD, (byte) shield);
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
     * padded armor, iron with plate (dark iron for Zamorak's teams). The worn pieces do nothing themselves; Shields
     * works out what the upgrades take off a hit. Workers wear none, and knights and heroes keep their own look.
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

    /** Worn armor does nothing for units; Shields works out what their armor upgrades take off. */
    @Override
    public int getTotalArmorValue() {
        return 0;
    }

    Team team() {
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
            case VOLLEY:
                return rain.volley == null || rain.volley.isCharging() || distanceTo(rain.spotX, rain.spotZ) < 1 ? null
                    : new double[] { rain.spotX, rain.spotZ };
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

    /** Sends a worker to chop the tree with its trunk's foot at x, y, z. */
    void orderChop(int x, int y, int z) {
        order = Order.CHOP;
        treeX = x;
        treeY = y;
        treeZ = z;
        working = false;
        work.chopTicks = 0;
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
        work.mineTicks = 0;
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

    /** Sends it to its place in an arrow rain, there to draw with the others and loose its arrows. */
    void orderVolley(ArrowRain.Volley volley) {
        dropPlans();
        order = Order.VOLLEY;
        rain.volley = volley;
        target = null;
        targetId = null;
        defending = false;
        startOrder();
    }

    /** Seconds until it can loose another arrow rain, or 0. */
    public int getRainCooldown() {
        return rain.cooldownSeconds();
    }

    /** Arrows it has loosed in arrow rains, which replays count to show them flying. */
    public int getRainShots() {
        return rain.shots;
    }

    /** The arrow rain it is on, or null. */
    public ArrowRain.Volley getVolley() {
        return order == Order.VOLLEY ? rain.volley : null;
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
        if (order != Order.ATTACK || defending || fighting.resolveTarget() == null) {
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
    void engage(EntityLivingBase target) {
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
        followAfter = false;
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
    boolean nextAttack() {
        while (!attackQueue.isEmpty()) {
            EntityLivingBase next = Units.get()
                .findLiving(worldObj, attackQueue.remove(0));
            if (next != null && next.isEntityAlive()) {
                engage(next);
                return true;
            }
        }
        if (followAfter && Units.leader(worldObj, leaderId) != null) {
            resumeFollow();
            return true;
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

    void startOrder() {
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

    /** Blocks from the player it follows past which a follower fighting with them gives up the chase. */
    private static final double FOLLOW_CHASE = 24;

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
        if (kind.fights() && --scanTicks <= 0) {
            scanTicks = 5;
            EntityLivingBase enemy = enemyOfLeader();
            if (enemy != null) {
                // Into the fight with the player, and back behind them once it is done.
                engage(enemy);
                followAfter = true;
                followLeash = FOLLOW_CHASE;
                return;
            }
        }
        if (distanceTo(slot[0], slot[1]) < 0.8) {
            getNavigator().clearPathEntity();
            return;
        }
        // The place moves with the player, so the way there is planned often.
        if (--planTicks <= 0 || getNavigator().noPath()) {
            planTicks = 10;
            navigation.walkToward(slot[0], slot[1]);
        }
    }

    /**
     * What the player it follows is fighting, the enemy they hit or that hit them a moment ago, when that is no friend
     * of its team and is near them; else null.
     */
    private EntityLivingBase enemyOfLeader() {
        Entity leader = Units.leader(worldObj, leaderId);
        EntityLivingBase enemy = leader == null ? null : LeaderFights.enemyOf(leader);
        if (enemy == null || enemy == this || enemy.getDistanceSqToEntity(leader) > FOLLOW_CHASE * FOLLOW_CHASE) {
            return null;
        }
        if (enemy instanceof EntityPlayer && (((EntityPlayer) enemy).capabilities.isCreativeMode || Commanders.get()
            .isCommanding(enemy.getUniqueID()))) {
            return null;
        }
        Game game = GameManager.getGame();
        Team own = game == null ? null : game.getTeam(teamId);
        Team other = game == null ? null : Units.teamOf(game, enemy);
        return own != null && other != null && !game.areEnemies(own, other) ? null : enemy;
    }

    /** Whether, fighting alongside the player it follows, it has chased its enemy too far from them. */
    private boolean chasedTooFar() {
        Entity leader = Units.leader(worldObj, leaderId);
        EntityLivingBase current = target;
        return leader == null || current != null && current.getDistanceSqToEntity(leader) > followLeash * followLeash;
    }

    /** Blocks from the player a follower goes after what the player pointed it at. */
    private static final double ORDERED_CHASE = 96;

    /** The player it follows, also while it is off fighting alongside them; null when it follows no one. */
    public UUID getFollowedPlayer() {
        return order == Order.FOLLOW || followAfter ? leaderId : null;
    }

    /** Leaves following the player to attack the enemy they pointed at, and follows them again once it is down. */
    void attackForLeader(EntityLivingBase enemy) {
        engage(enemy);
        followAfter = true;
        followLeash = ORDERED_CHASE;
    }

    /**
     * Leaves following the player to attack the enemy building they pointed at, and follows them again once it is
     * down.
     */
    void attackBuildingForLeader(Building building) {
        order = Order.ATTACK_BUILDING;
        buildingId = building.id;
        target = null;
        targetId = null;
        defending = false;
        startOrder();
        followAfter = true;
        followLeash = ORDERED_CHASE;
    }

    /** Back to following the player in its place, the fight done. */
    private void resumeFollow() {
        order = Order.FOLLOW;
        followAfter = false;
        target = null;
        targetId = null;
        defending = false;
        hasSpot = false;
        planTicks = 0;
        getNavigator().clearPathEntity();
    }

    void guardHere() {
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
    void backToPost() {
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
        if (!worldObj.isRemote) {
            keepRoom();
        }
    }

    /**
     * When drawn wider than its box, pushes apart from the units standing inside where it is drawn. It sees to both
     * itself and the narrow units in it, while one as wide sees to itself. Whatever nothing pushes about, as a
     * trebuchet or a lesser demon, stands firm and the others give way, unless they stand as firm.
     */
    private void keepRoom() {
        if (isDead || ridingEntity != null) {
            return;
        }
        float mine = hitWidth(kind, getWatchedEliteTier());
        if (mine <= width + 0.05F) {
            return;
        }
        boolean firm = kind.isUnshakable();
        double reach = (mine + WIDEST) / 2;
        for (Object object : worldObj.getEntitiesWithinAABB(EntityUnit.class, boundingBox.expand(reach, 0, reach))) {
            EntityUnit other = (EntityUnit) object;
            if (other == this || other.isDead || other.ridingEntity != null) {
                continue;
            }
            float theirs = hitWidth(other.kind, other.getWatchedEliteTier());
            double room = (mine + theirs) / 2 * ROOM_SHARE;
            double dx = other.posX - posX;
            double dz = other.posZ - posZ;
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance >= room) {
                continue;
            }
            if (distance < 0.01) {
                double angle = rand.nextDouble() * Math.PI * 2;
                dx = Math.cos(angle);
                dz = Math.sin(angle);
                distance = 1;
            }
            double push = Math.min(ROOM_MOST_PUSH, (room - distance) * ROOM_PUSH);
            double ux = dx / distance;
            double uz = dz / distance;
            boolean otherFirm = other.kind.isUnshakable();
            boolean wide = theirs > other.width + 0.05F;
            boolean iMove = !firm || otherFirm;
            // One as wide pushes itself off this one in its own turn.
            boolean theyMove = !wide && (!otherFirm || firm);
            double share = iMove && theyMove ? push / 2 : push;
            if (iMove) {
                motionX -= ux * share;
                motionZ -= uz * share;
            }
            if (theyMove) {
                other.motionX += ux * share;
                other.motionZ += uz * share;
            }
        }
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
            wings.tickWingBeat();
        }
        // Wedged in a block, as can happen when a building goes up round a unit or it is pushed into terrain: out
        // to the nearest open ground.
        // Wandering about on top of a tree's leaves, which it can walk on but not find its way down from, is as bad.
        buriedTicks = !kind.flies() && (isEntityInsideOpaqueBlock() || order != Order.CHOP && navigation.onLeaves())
            ? buriedTicks + 1
            : 0;
        if (buriedTicks >= 20) {
            buriedTicks = 0;
            rescue();
        }
        navigation.takePlannedRoute();
        tickOrder();
        if (!kind.flies()) {
            navigation.watchStuck();
        }
        if (!drewThisTick && drawTicks > 0) {
            drawTicks = 0;
            setDrawing(false);
        }
    }

    /**
     * Swings a trebuchet's arm to throw a stone at a spot: clients see the swing begin, and the stone goes a few ticks
     * into it, when the arm comes up over the top.
     */
    void throwStone(double x, double y, double z) {
        stoneX = x;
        stoneY = y;
        stoneZ = z;
        stoneTicks = UnitFighting.TREBUCHET_RELEASE;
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
                if (followAfter && chasedTooFar()) {
                    if (Units.leader(worldObj, leaderId) != null) {
                        resumeFollow();
                    } else {
                        followAfter = false;
                        fighting.tickAttack();
                    }
                    break;
                }
                fighting.tickAttack();
                break;
            case BUILD:
                work.tickBuild();
                break;
            case WORK:
                work.tickWork();
                break;
            case ATTACK_BUILDING:
                fighting.tickAttackBuilding();
                break;
            case CHOP:
                work.tickChop();
                break;
            case MINE:
                work.tickMine();
                break;
            case LIGHT:
                work.tickLight();
                break;
            case HUNT:
                work.tickHunt();
                break;
            case FOLLOW:
                tickFollow();
                break;
            case BOMBARD:
                fighting.tickBombard();
                break;
            case VOLLEY:
                rain.tick();
                break;
            default:
                fighting.tickGuard();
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
            navigation.walkToward(goalX, goalZ);
        }
        if (!navigation.madeProgress() && !nextMove()) {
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
            getMoveHelper().setMoveTo(place[0], ground, place[1], UnitNavigation.SPEED);
            return;
        }
        if (stalls >= UnitNavigation.MAX_STALLS) {
            march.leave(this);
            march = null;
            stalls = 0;
            planTicks = 0;
            return;
        }
        // The place moves with the leader, so the way there is found again often.
        if (--planTicks <= 0 || getNavigator().noPath()) {
            planTicks = SafeMode.stretch(10);
            navigation.walkToward(place[0], place[1]);
        }
    }

    Building building() {
        Game game = GameManager.getGame();
        Building building = game == null ? null : game.getBuilding(buildingId);
        return building != null && building.team.equals(teamId) ? building : null;
    }

    GoldMine mine() {
        Game game = GameManager.getGame();
        return game == null ? null : game.getMine(mineId);
    }

    /** The nearest town hall or storehouse of the unit's team, or null. */
    Building store() {
        Game game = GameManager.getGame();
        return game == null ? null : Buildings.nearestStore(game, teamId, posX, posZ);
    }

    /** The enemy building an attack order is against, or null once it is gone or no longer an enemy's. */
    Building targetBuilding() {
        Game game = GameManager.getGame();
        Building building = game == null ? null : game.getBuilding(buildingId);
        if (building == null) {
            return null;
        }
        Team team = game.getTeam(teamId);
        Team owner = game.getTeam(building.team);
        return team != null && owner != null && game.areEnemies(team, owner) ? building : null;
    }

    double buildingReach() {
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

    /** Range at which a guarding unit notices enemies: farther for archers, who shoot from where they stand. */
    double guardRange() {
        return (kind.ranged ? archerRange() : GUARD_RANGE) * stance.rangeFactor;
    }

    /** Walks toward the nearest side of a building; gives up and guards when stuck too long. */
    void walkTo(Building building) {
        if (getNavigator().noPath() && --planTicks <= 0) {
            planTicks = SafeMode.stretch(20);
            double[] spot = building.nearestOutside(posX, posZ);
            navigation.walkToward(spot[0], spot[1]);
        }
        if (!navigation.madeProgress()) {
            guardHere();
        }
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
                        if (navigation.standable(x, y, z)) {
                            getNavigator().clearPathEntity();
                            setPositionAndUpdate(x + 0.5, y, z + 0.5);
                            stalls = 0;
                            progressX = posX;
                            progressZ = posZ;
                            navigation.stuckX = posX;
                            navigation.stuckZ = posZ;
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    double distanceTo(double x, double z) {
        double dx = x - posX;
        double dz = z - posZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** How high over the ground a flier is out of reach of blows. */
    private static final double AIRBORNE = 2.5;

    /** Where a flier is flying to, made when first asked for. */
    FlightNavigator flight;
    /** Whether it comes down this tick to fight on foot, decided afresh each tick by what it fights. */
    boolean landing;
    int diveTicks;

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
            wings.fly();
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

    // ---------------------------------------------------------------- combat

    @Override
    public boolean attackEntityAsMob(Entity victim) {
        float damage = (float) getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        // A hobgoblin's spear goes into riders and centaurs twice as hard.
        if (kind.isSpearman() && victim instanceof EntityUnit && ((EntityUnit) victim).kind.isFast()) {
            damage *= UnitFighting.SPEAR_VS_RIDERS;
        }
        damage += WarFavor.heroBonus(this);
        if (diveTicks > 0) {
            damage += kind == UnitKind.KILISA ? UnitFighting.KILISA_DIVE_BONUS : UnitFighting.DIVE_BONUS;
            diveTicks = 0;
        }
        swungTick = ticksExisted;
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
        // Armor takes a share off blows, and a shield off arrows from the front, unless it was just swinging.
        float[] guarded = Shields.guard(this, team(), source, amount, ticksExisted - swungTick < Shields.LOWERED_TICKS);
        amount = guarded[0];
        knockbackShare = guarded[1];
        boolean hurt;
        try {
            hurt = super.attackEntityFrom(source, amount);
        } finally {
            knockbackShare = 1;
        }
        computerPrays(style);
        Game game = GameManager.getGame();
        if (hurt && game != null) {
            AttackAlerts.get()
                .unitAttacked(game, this, attacker, worldObj.getTotalWorldTime());
        }
        // Guarding units hit back; units on the move keep going, but those on an attack move go for whoever shoots
        // at them from beyond where they look for enemies, as archers do, rather than walk on under their arrows.
        if (hurt && kind.fights()
            && stance != Stance.PASSIVE
            && attacker instanceof EntityLivingBase
            && attacker != this
            && (order == Order.IDLE || defending)) {
            fighting.defend((EntityLivingBase) attacker, true);
        } else if (hurt && kind.fights()
            && attackMove
            && order == Order.MOVE
            && stance != Stance.PASSIVE
            && attacker instanceof EntityLivingBase
            && attacker != this) {
                engage((EntityLivingBase) attacker);
            }
        return hurt;
    }

    /**
     * No knockback from a hit a prayer protected against, nor from what the attacker adds to it, as a sprint; and
     * none at all for a lesser demon or a knight, which nothing pushes about.
     */
    @Override
    public void knockBack(Entity attacker, float amount, double dx, double dz) {
        if (steadyTick != ticksExisted && !isUnshakable() && knockbackShare > 0) {
            double x = motionX, y = motionY, z = motionZ;
            super.knockBack(attacker, amount, dx, dz);
            // A shield turns part of the push from the front.
            motionX = x + (motionX - x) * knockbackShare;
            motionY = y + (motionY - y) * knockbackShare;
            motionZ = z + (motionZ - z) * knockbackShare;
        }
    }

    @Override
    public void addVelocity(double x, double y, double z) {
        if (steadyTick != ticksExisted && !isUnshakable()) {
            super.addVelocity(x * knockbackShare, y * knockbackShare, z * knockbackShare);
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
            defending || order == Order.FOLLOW || order == Order.BOMBARD || order == Order.VOLLEY ? Order.IDLE.name()
                : order.name());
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
