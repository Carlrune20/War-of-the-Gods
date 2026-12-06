package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

import com.warofthegods.Config;
import com.warofthegods.building.Buildings;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.rts.Commanders;

/**
 * Arrow rain: archers sent to loose a volley high over a far spot form up facing it, draw and hold for two seconds,
 * then let fly an arrow each, harder hitting than their own, not all at once. The arrows come down round the spot in
 * roughly the shape the archers stood in, scattered more the farther it is. From the moment they draw, every other
 * team sees the spot flash red, and has those seconds and the arrows' flight to get out from under it. Each archer
 * then rests a while before it can loose another. Archers need the arrow rain upgrade from the archery range;
 * Sagittare looses one by himself, nine arrows.
 *
 * <p>
 * A sustained arrow rain keeps going instead: the archers stay where they formed up, fighting nothing, and each looses
 * again whenever it is ready, their arrows spread over the wait so it falls as a steady rain rather than in waves. It
 * stops when they are given any other order, or when their team no longer sees the spot.
 *
 * <p>
 * Each unit has one of these for its part in a volley; the volley the group shares is a {@link Volley}.
 */
public final class ArrowRain {

    /**
     * Most ticks the archers take to form up; then they draw, those still on their way where they stand, if the spot is
     * in their reach from there.
     */
    static final int FORM_TICKS = 60;

    /** Share of the archers that have to be in place for all of them to draw, without waiting for the rest. */
    static final double FORMED = 0.8;

    /** Ticks they draw and hold before the first arrow goes. */
    public static final int CHARGE_TICKS = 40;

    /** Arrows each archer looses, and Sagittare. */
    static final int ARROWS = 1;

    static final int SAGITTARE_ARROWS = 9;

    /** How much harder an arrow rain's arrows hit than the archers' own. */
    static final double DAMAGE_FACTOR = 1.5;

    /** Most ticks after the charge before an archer's first arrow, and the least and most between its arrows. */
    static final int FIRST_DELAY = 24;

    static final int GAP_MIN = 6;

    static final int GAP_MAX = 16;

    /** Sagittare's arrows come quicker, one after another. */
    static final int SAGITTARE_GAP_MIN = 3;

    static final int SAGITTARE_GAP_MAX = 6;

    /** Ticks after its last arrow before a unit can be sent on another arrow rain. */
    public static final int COOLDOWN_TICKS = 10 * 20;

    /** Nearest a volley may be sent, from where the archers stand. */
    public static final double MIN_RANGE = 6;

    /** How much of the formation's shape the arrows keep where they land. */
    static final double PATTERN = 0.9;

    /**
     * How far arrows stray from where they were meant to land, as the spread of a bell curve in blocks: a little
     * however near, and more the farther, less with steady aim.
     */
    static final double SCATTER = 1.2;

    static final double SCATTER_PER_BLOCK = 0.045;

    static final double STEADY_SCATTER = 0.8;

    static final double STEADY_SCATTER_PER_BLOCK = 0.03;

    /**
     * Damage an arrow rain's arrow does to an enemy building it comes down on, and with fire arrows: little each, but
     * a big volley drops a lot of them.
     */
    static final int BUILDING_DAMAGE = 2;

    static final int FIRE_BUILDING_DAMAGE = 3;

    /** How far round them the team's units, players and buildings see, as the RTS view's fog has it. */
    static final double UNIT_SIGHT = 36;

    static final double FLIER_SIGHT = 48;

    static final double PLAYER_SIGHT = 48;

    static final double BUILDING_SIGHT = 40;

    static final double LOOKOUT_SIGHT = 60;

    static final double OBSERVATORY_SIGHT = 120;

    /** Ticks a sustained arrow rain's archer draws before each arrow. */
    private static final int DRAW_AHEAD = 20;

    /** Ticks between looks whether the team still sees where a sustained arrow rain falls. */
    private static final int SIGHT_CHECK_TICKS = 20;

    /** Most ticks a sustained arrow rain's archer looses early or late, each time round. */
    private static final int SUSTAINED_JITTER = 10;

    /** Blocks between archers formed up for a volley. */
    private static final double SPACING = 1.6;

    private static final double ARRIVED = 1.5;

    private static int nextId = 1;

    /** Volleys being formed up for, drawn or loosed, by id. */
    private static final Map<Integer, Volley> ACTIVE = new LinkedHashMap<>();

    final EntityUnit unit;

    Volley volley;

    /** Its place in the formation, and where its arrows are meant to land. */
    double spotX;

    double spotZ;

    double aimX;

    double aimZ;

    boolean ready;

    int arrowsLeft;

    long nextShot;

    /** World tick from which it may loose another. */
    long readyAt;

    /** Arrows it has loosed in arrow rains, which replays count to show them. */
    int shots;

    ArrowRain(EntityUnit unit) {
        this.unit = unit;
    }

    /** Whether units of the kind can loose arrow rain, for a team that has the upgrade where it needs one. */
    public static boolean canRain(UnitKind kind, Team team) {
        if (kind == UnitKind.SAGITTARE) {
            return true;
        }
        return kind == UnitKind.ARCHER && team != null && team.has(Upgrade.ARROW_RAIN);
    }

    /** How far a volley reaches over flat ground, at most. */
    public static double reach() {
        return Math.min(Config.arrowRainRange, Reach.FLAT);
    }

    /** Seconds until it can loose another, or 0. */
    public int cooldownSeconds() {
        long left = readyAt - unit.worldObj.getTotalWorldTime();
        return left <= 0 ? 0 : (int) ((left + 19) / 20);
    }

    /** The spread of where arrows land round where they were meant to, sent a distance. */
    public static double scatter(double distance, boolean steady) {
        return steady ? STEADY_SCATTER + STEADY_SCATTER_PER_BLOCK * distance : SCATTER + SCATTER_PER_BLOCK * distance;
    }

    private static final class Reach {

        static final double FLAT = ArrowArc.flatReach();
    }

    // ---------------------------------------------------------------- ordering

    /**
     * Sends the units that can to loose an arrow rain on x, y, z: they form up where they stand, facing it, in the
     * formation given. Returns how many went; 0 when none can, or the spot is out of their reach.
     */
    static int order(List<EntityUnit> units, double x, double y, double z, Units.Formation formation, boolean spread,
        boolean sustained) {
        List<EntityUnit> archers = new ArrayList<>();
        long now = 0;
        for (EntityUnit unit : units) {
            now = unit.worldObj.getTotalWorldTime();
            if (canRain(unit.getKind(), unit.team()) && unit.isEntityAlive() && unit.rain.readyAt <= now) {
                archers.add(unit);
            }
        }
        if (archers.isEmpty()) {
            return 0;
        }
        double[][] from = new double[archers.size()][];
        for (int i = 0; i < archers.size(); i++) {
            from[i] = new double[] { archers.get(i).posX, archers.get(i).posZ };
        }
        double[] center = center(from);
        double distance = Math.max(MIN_RANGE, Math.hypot(x - center[0], z - center[1]));
        if (Math.hypot(x - center[0], z - center[1]) > reach() + 1) {
            return 0;
        }
        Team team = archers.get(0)
            .team();
        Volley volley = new Volley(
            nextId++,
            archers.get(0)
                .getTeamId(),
            x,
            y,
            z,
            now,
            scatter(distance, team != null && team.has(Upgrade.STEADY_AIM)),
            sustained);
        double[][] places = layout(from, x, z, formation, spread);
        double farthest = 0;
        for (int i = 0; i < archers.size(); i++) {
            EntityUnit unit = archers.get(i);
            ArrowRain part = unit.rain;
            part.spotX = places[i][0];
            part.spotZ = places[i][1];
            part.aimX = places[i][2];
            part.aimZ = places[i][3];
            part.ready = false;
            part.arrowsLeft = 0;
            farthest = Math.max(farthest, Math.hypot(part.aimX - x, part.aimZ - z));
            unit.orderVolley(volley);
            volley.members.add(unit);
        }
        volley.radius = farthest + volley.scatter * 2;
        synchronized (ACTIVE) {
            ACTIVE.put(volley.id, volley);
        }
        return archers.size();
    }

    /** The middle of where units stand, given as {x, z} each. */
    public static double[] center(double[][] from) {
        double cx = 0;
        double cz = 0;
        for (double[] at : from) {
            cx += at[0] / from.length;
            cz += at[1] / from.length;
        }
        return new double[] { cx, cz };
    }

    /**
     * Where archers standing at from, each {x, z}, form up to rain arrows on x, z, and where each one's arrows are
     * meant to land: {spot x, spot z, aim x, aim z} for each, in the same order. They form up round where they stand,
     * facing the spot, stepping back first if it is nearer than {@link #MIN_RANGE}; their arrows land in the shape they
     * stand in, a little closer together. The RTS view draws the arcs from the same places.
     */
    public static double[][] layout(double[][] from, double x, double z, Units.Formation formation, boolean spread) {
        double[][] places = new double[from.length][];
        if (from.length == 0) {
            return places;
        }
        double[] center = center(from);
        double fx = x - center[0];
        double fz = z - center[1];
        double distance = Math.sqrt(fx * fx + fz * fz);
        if (distance < 1e-3) {
            fx = 0;
            fz = 1;
        } else {
            fx /= distance;
            fz /= distance;
        }
        double rx = -fz;
        double rz = fx;
        double centerX = center[0];
        double centerZ = center[1];
        if (distance < MIN_RANGE) {
            centerX = x - fx * MIN_RANGE;
            centerZ = z - fz * MIN_RANGE;
        }
        double spacing = spread ? SPACING * 2 : SPACING;
        List<List<double[]>> rows = Units.rows(formation == null ? Units.Formation.BOX : formation, from.length);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < from.length; i++) {
            order.add(i);
        }
        int next = 0;
        for (int r = 0; r < rows.size() && next < from.length; r++) {
            List<double[]> slots = rows.get(r);
            List<Integer> row = new ArrayList<>(order.subList(next, Math.min(from.length, next + slots.size())));
            next += row.size();
            // Within a row each takes the slot on its own side, so they do not cross over each other.
            row.sort(Comparator.comparingDouble(i -> from[i][0] * rx + from[i][1] * rz));
            int offset = (slots.size() - row.size()) / 2;
            for (int i = 0; i < row.size(); i++) {
                double[] slot = slots.get(offset + i);
                double side = slot[0] * spacing;
                double ahead = slot[1] * spacing;
                places[row.get(i)] = new double[] { centerX + rx * side + fx * ahead, centerZ + rz * side + fz * ahead,
                    x + (rx * side + fx * ahead) * PATTERN, z + (rz * side + fz * ahead) * PATTERN };
            }
        }
        return places;
    }

    // ---------------------------------------------------------------- volleys

    /** A volley a group looses together, at one spot. */
    public static final class Volley {

        public final int id;

        public final String teamId;

        public final double x;

        public final double y;

        public final double z;

        final long started;

        /** The spread of where its arrows land round where each was meant to. */
        public final double scatter;

        /** Whether it keeps going, each archer loosing whenever it is ready, until called off. */
        public final boolean sustained;

        /** How far round the spot its arrows may come down, about. */
        public double radius;

        final List<EntityUnit> members = new ArrayList<>();

        /** World tick the archers drew, or -1 while they form up. */
        long chargeFrom = -1;

        private long updated = -1;

        Volley(int id, String teamId, double x, double y, double z, long started, double scatter, boolean sustained) {
            this.id = id;
            this.teamId = teamId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.started = started;
            this.scatter = scatter;
            this.sustained = sustained;
        }

        /** Whether the archers have drawn: from then on everyone sees where it will come down. */
        public boolean isCharging() {
            return chargeFrom >= 0;
        }

        /** Ticks from now until the first arrows go; 0 once they are going. */
        public int ticksToLoose(long now) {
            return chargeFrom < 0 ? CHARGE_TICKS : (int) Math.max(0, chargeFrom + CHARGE_TICKS - now);
        }

        /** Whether a unit is still on this volley. */
        boolean has(EntityUnit unit) {
            return unit.isEntityAlive() && !unit.isDead
                && unit.getOrder() == EntityUnit.Order.VOLLEY
                && unit.rain.volley == this;
        }

        /** Moves the volley on once a tick, however many of its archers ask. */
        void update(long now) {
            if (updated == now) {
                return;
            }
            updated = now;
            members.removeIf(unit -> !has(unit));
            if (members.isEmpty()) {
                synchronized (ACTIVE) {
                    ACTIVE.remove(id);
                }
                return;
            }
            if (chargeFrom >= 0) {
                // A sustained rain stops once the team no longer sees where it falls.
                if (sustained && (now - chargeFrom) % SIGHT_CHECK_TICKS == 0 && !seen(now)) {
                    for (EntityUnit unit : new ArrayList<>(members)) {
                        unit.rain.endPart(now);
                    }
                    members.clear();
                    synchronized (ACTIVE) {
                        ACTIVE.remove(id);
                    }
                }
                return;
            }
            int inPlace = 0;
            for (EntityUnit unit : members) {
                inPlace += unit.rain.ready ? 1 : 0;
            }
            if (inPlace < Math.ceil(members.size() * FORMED) && now - started < FORM_TICKS) {
                return;
            }
            chargeFrom = now;
            for (EntityUnit unit : new ArrayList<>(members)) {
                ArrowRain part = unit.rain;
                double[] go = ArrowArc
                    .launch(unit.posX, unit.posY + unit.getEyeHeight(), unit.posZ, part.aimX, y, part.aimZ);
                if (go == null) {
                    // Still on its way, and out of reach from there: it leaves the volley.
                    members.remove(unit);
                    unit.guardHere();
                    continue;
                }
                Random random = unit.getRNG();
                boolean sagittare = unit.getKind() == UnitKind.SAGITTARE;
                part.arrowsLeft = sagittare ? SAGITTARE_ARROWS : ARROWS;
                // A sustained rain's first arrows are spread over a whole wait, so it falls steadily from the start.
                part.nextShot = now + CHARGE_TICKS + random.nextInt((sustained ? COOLDOWN_TICKS : FIRST_DELAY) + 1);
                part.ready = true;
            }
        }

        /**
         * Whether the team, or an ally, still sees the spot: one of their units, players or buildings is near enough,
         * or Armadyl's eye watches there, as the RTS view's fog has it.
         */
        private boolean seen(long now) {
            Game game = GameManager.getGame();
            Team team = game == null ? null : game.getTeam(teamId);
            if (team == null) {
                return false;
            }
            for (EntityUnit unit : Units.get()
                .getLoaded()) {
                Team owner = unit.team();
                double sight = unit.getKind()
                    .flies() ? FLIER_SIGHT : UNIT_SIGHT;
                if (owner != null && game.areAllied(team, owner) && unit.distanceTo(x, z) <= sight) {
                    return true;
                }
            }
            for (Building building : game.getBuildings()) {
                Team owner = game.getTeam(building.team);
                if (owner == null || !game.areAllied(team, owner)) {
                    continue;
                }
                boolean lookout = building.isComplete() && (building.type == BuildingType.TOWER
                    || building.type == BuildingType.TOWN_HALL);
                double sight = building.isComplete() && building.type == BuildingType.OBSERVATORY
                    ? OBSERVATORY_SIGHT
                    : lookout ? LOOKOUT_SIGHT : BUILDING_SIGHT;
                if (building.distanceTo(x, z) <= sight) {
                    return true;
                }
            }
            if (!members.isEmpty()) {
                for (Object entity : members.get(0).worldObj.playerEntities) {
                    EntityPlayer player = (EntityPlayer) entity;
                    Team owner = game.getTeamOf(player.getUniqueID());
                    // A commanding player sees from where their body stands, not where they hover.
                    Entity body = Commanders.get()
                        .lastBodyOf(player.getUniqueID());
                    Entity at = body == null ? player : body;
                    if (owner != null && game.areAllied(team, owner)
                        && Math.hypot(at.posX - x, at.posZ - z) <= PLAYER_SIGHT) {
                        return true;
                    }
                }
            }
            double[] eye = team.getEye(now);
            return eye != null && Math.hypot(eye[0] - x, eye[1] - z) <= Buildings.EYE_RADIUS;
        }
    }

    /** The volleys under way, to show where they will come down. */
    public static List<Volley> active() {
        synchronized (ACTIVE) {
            List<Volley> list = new ArrayList<>();
            for (Volley volley : new ArrayList<>(ACTIVE.values())) {
                volley.members.removeIf(unit -> !volley.has(unit));
                if (volley.members.isEmpty()) {
                    ACTIVE.remove(volley.id);
                } else {
                    list.add(volley);
                }
            }
            return list;
        }
    }

    // ---------------------------------------------------------------- each archer

    /** A unit's part in its volley: forming up, drawing and holding, then loosing its arrows. */
    void tick() {
        Volley v = volley;
        long now = unit.worldObj.getTotalWorldTime();
        if (v == null) {
            unit.guardHere();
            return;
        }
        v.update(now);
        if (!v.has(unit)) {
            return;
        }
        if (!v.isCharging()) {
            if (unit.distanceTo(spotX, spotZ) > ARRIVED) {
                ready = false;
                if (unit.getNavigator()
                    .noPath() && --unit.planTicks <= 0) {
                    unit.planTicks = 20;
                    unit.navigation.walkToward(spotX, spotZ);
                }
                return;
            }
            ready = true;
            unit.getNavigator()
                .clearPathEntity();
            unit.getLookHelper()
                .setLookPosition(v.x, v.y, v.z, 30, 30);
            return;
        }
        unit.getNavigator()
            .clearPathEntity();
        unit.progressTicks = 0;
        // Bow drawn and held high toward the spot; between a sustained rain's arrows only for a second before each.
        unit.getLookHelper()
            .setLookPosition(v.x, unit.posY + unit.distanceTo(v.x, v.z) * 0.6, v.z, 30, 30);
        if (!v.sustained || now < v.chargeFrom + CHARGE_TICKS || nextShot - now <= DRAW_AHEAD) {
            unit.drewThisTick = true;
            unit.drawTicks = Math.max(1, unit.drawTicks);
            unit.setDrawing(true);
        }
        if (now < nextShot) {
            return;
        }
        loose(v);
        Random random = unit.getRNG();
        boolean sagittare = unit.getKind() == UnitKind.SAGITTARE;
        int min = sagittare ? SAGITTARE_GAP_MIN : GAP_MIN;
        int max = sagittare ? SAGITTARE_GAP_MAX : GAP_MAX;
        nextShot = now + min + random.nextInt(max - min + 1);
        if (--arrowsLeft > 0) {
            return;
        }
        readyAt = now + COOLDOWN_TICKS;
        unit.drewThisTick = false;
        unit.setDrawing(false);
        if (!v.sustained) {
            unit.guardHere();
            return;
        }
        // Again as soon as it is ready, give or take a little, so the rain keeps falling steadily.
        arrowsLeft = sagittare ? SAGITTARE_ARROWS : ARROWS;
        nextShot = readyAt + random.nextInt(SUSTAINED_JITTER * 2 + 1) - SUSTAINED_JITTER;
    }

    /** Its part in a sustained arrow rain is over, as the team lost sight of the spot: it guards where it stands. */
    void endPart(long now) {
        unit.drewThisTick = false;
        unit.setDrawing(false);
        unit.guardHere();
    }

    /** An arrow of an arrow rain came down in a block: if on an enemy building, it takes a little off it. */
    static void landed(EntityTeamArrow arrow) {
        Game game = GameManager.getGame();
        if (game == null) {
            return;
        }
        // Stuck in a wall it may sit just outside the footprint, so look a little on into the wall too.
        Building building = game.getBuildingAt(arrow.posX, arrow.posZ);
        if (building == null) {
            building = game.getBuildingAt(arrow.posX + arrow.motionX * 0.5, arrow.posZ + arrow.motionZ * 0.5);
        }
        Team shooter = game.getTeam(arrow.getTeamId());
        Team owner = building == null ? null : game.getTeam(building.team);
        if (building == null || shooter == null || owner == null || game.areAllied(shooter, owner)) {
            return;
        }
        String cause = arrow.shootingEntity instanceof EntityUnit ? ((EntityUnit) arrow.shootingEntity).getLabel()
            : "arrow rain";
        int damage = arrow.isFlaming() ? FIRE_BUILDING_DAMAGE : BUILDING_DAMAGE;
        Buildings.get()
            .damage(building, damage, cause, arrow.shootingEntity);
    }

    /** Looses one arrow high, to come down near where it was meant to. */
    private void loose(Volley v) {
        Random random = unit.getRNG();
        double tx = aimX + random.nextGaussian() * v.scatter;
        double tz = aimZ + random.nextGaussian() * v.scatter;
        int ground = unit.worldObj.getTopSolidOrLiquidBlock(MathHelper.floor_double(tx), MathHelper.floor_double(tz));
        double ty = ground > 0 ? ground : v.y;
        EntityTeamArrow arrow = new EntityTeamArrow(unit.worldObj, unit);
        double[] go = ArrowArc.launch(arrow.posX, arrow.posY, arrow.posZ, tx, ty + 0.5, tz);
        if (go == null) {
            go = ArrowArc.launch(arrow.posX, arrow.posY, arrow.posZ, aimX, v.y + 0.5, aimZ);
        }
        if (go == null) {
            return;
        }
        Team team = unit.team();
        arrow.rain(go[0], go[1], go[2], unit.fighting.arrowDamage() * DAMAGE_FACTOR, go[4]);
        arrow.setFlaming(team != null && team.has(Upgrade.FIRE_ARROWS));
        unit.worldObj.spawnEntityInWorld(arrow);
        shots++;
        unit.playSound("random.bow", 1.0F, 0.6F + random.nextFloat() * 0.3F);
    }
}
