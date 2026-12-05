package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A group of units marching somewhere together in formation. Only the leader finds the way there: it walks to its
 * own place in the formation at the goal, by the long route if it needs one. The others keep their places around it
 * as it goes, each a short walk from where it stands, so the group finds one route rather than one each. The leader
 * walks at the pace of the slowest of them, a little under, and waits now and then for those who fell behind. When
 * the leader falls, the member nearest it leads on; once the leader gets there, each walks the last bit to its own
 * place.
 *
 * <p>
 * Kept only in the units, so it is gone after a restart; each then walks to its place at the goal by itself.
 */
final class March {

    /** Blocks from its place in the formation past which a member has fallen behind. */
    static final double BEHIND = 6;
    /** Blocks from its place past which a member leaves the march and goes to the goal by itself. */
    static final double LOST = 32;
    /** Ticks the leader waits at most for those behind, and walks at least before it waits again. */
    private static final int MAX_WAIT_TICKS = 60;
    private static final int MIN_WALK_TICKS = 60;
    /** Ticks between the leader's looks at who fell behind. */
    private static final int CHECK_TICKS = 10;
    /** Blocks the leader goes before the formation turns to the way it goes. */
    private static final double TURN_AFTER = 2;

    /** Each member's place, as {blocks to the right, blocks ahead} of the formation's middle. */
    private final Map<EntityUnit, double[]> places = new IdentityHashMap<>();
    private EntityUnit leader;
    /** How fast the slowest member walks, as a share of a man's pace. */
    private final double slowest;
    /** Which way the formation faces, as x, z of a unit vector, and where the leader was when it last turned. */
    private double headingX;
    private double headingZ;
    private double turnedX;
    private double turnedZ;
    private boolean finished;
    private boolean waiting;
    private int waitTicks;
    private int walkTicks;
    private int checkTicks;

    March(double headingX, double headingZ, double slowest) {
        this.headingX = headingX;
        this.headingZ = headingZ;
        this.slowest = slowest;
    }

    void add(EntityUnit unit, double right, double ahead) {
        places.put(unit, new double[] { right, ahead });
    }

    /** Makes the unit lead, and sets its pace to the slowest member's, a little under so the others keep up. */
    void lead(EntityUnit unit) {
        leader = unit;
        turnedX = unit.posX;
        turnedZ = unit.posZ;
        unit.setMarchPace(
            Math.min(
                1,
                0.9 * slowest
                    / unit.getKind()
                        .speedFactor()));
    }

    boolean isLeader(EntityUnit unit) {
        return unit == leader;
    }

    /** Whether the unit still marches in it: alive, in it, and walking with it rather than fighting or gone off. */
    private boolean marching(EntityUnit unit) {
        return unit.isEntityAlive() && unit.getMarch() == this && places.containsKey(unit);
    }

    /** The leader got there: the rest walk to their places by themselves. */
    void finish() {
        finished = true;
        places.clear();
    }

    void leave(EntityUnit unit) {
        places.remove(unit);
    }

    /**
     * The leader, after making the member nearest it the new one if it fell or was ordered elsewhere; null once the
     * march is over.
     */
    EntityUnit leader() {
        if (finished) {
            return null;
        }
        if (leader != null && marching(leader)) {
            return leader;
        }
        EntityUnit fallen = leader;
        if (fallen != null) {
            places.remove(fallen);
        }
        EntityUnit next = null;
        double best = Double.MAX_VALUE;
        List<EntityUnit> gone = new ArrayList<>();
        for (EntityUnit unit : places.keySet()) {
            if (!marching(unit)) {
                gone.add(unit);
                continue;
            }
            double distance = fallen == null ? 0 : unit.getDistanceSqToEntity(fallen);
            // Fliers lead only fliers, as the others could not follow them over what they fly over.
            if (unit.getKind()
                .flies()) {
                distance += 1e9;
            }
            if (distance < best) {
                best = distance;
                next = unit;
            }
        }
        for (EntityUnit unit : gone) {
            places.remove(unit);
        }
        if (next == null) {
            finished = true;
            return null;
        }
        lead(next);
        return next;
    }

    /**
     * Where the member should stand now, as x, z: its place in the formation around the leader, facing the way the
     * leader goes. Null when the march is over or the member is no longer in it.
     */
    double[] placeOf(EntityUnit unit) {
        EntityUnit head = leader();
        double[] place = places.get(unit);
        if (head == null || place == null) {
            return null;
        }
        double[] at = places.get(head);
        turn(head);
        double rightX = -headingZ;
        double rightZ = headingX;
        double across = place[0] - at[0];
        double ahead = place[1] - at[1];
        return new double[] { head.posX + rightX * across + headingX * ahead,
            head.posZ + rightZ * across + headingZ * ahead };
    }

    /** Turns the formation to the way the leader has gone, once it has gone a couple of blocks. */
    private void turn(EntityUnit head) {
        double dx = head.posX - turnedX;
        double dz = head.posZ - turnedZ;
        double moved = Math.sqrt(dx * dx + dz * dz);
        if (moved < TURN_AFTER) {
            return;
        }
        // Half way to the new heading each time, so a zig in the path does not swing the whole formation about.
        double hx = headingX + dx / moved;
        double hz = headingZ + dz / moved;
        double length = Math.sqrt(hx * hx + hz * hz);
        if (length > 0.01) {
            headingX = hx / length;
            headingZ = hz / length;
        }
        turnedX = head.posX;
        turnedZ = head.posZ;
    }

    /**
     * Whether the leader should stand and wait this tick: when a third or more of those marching with it are behind
     * their places, for a few seconds at most before it walks on again.
     */
    boolean leaderWaits() {
        if (waiting) {
            if (++waitTicks >= MAX_WAIT_TICKS) {
                waiting = false;
                walkTicks = 0;
            }
        } else {
            walkTicks++;
        }
        if (--checkTicks > 0) {
            return waiting;
        }
        checkTicks = CHECK_TICKS;
        int members = 0;
        int behind = 0;
        for (Map.Entry<EntityUnit, double[]> entry : places.entrySet()) {
            EntityUnit unit = entry.getKey();
            if (unit == leader || !marching(unit) || unit.getOrder() != EntityUnit.Order.MOVE) {
                continue;
            }
            members++;
            double[] place = placeOf(unit);
            if (place != null) {
                double dx = place[0] - unit.posX;
                double dz = place[1] - unit.posZ;
                behind += dx * dx + dz * dz > BEHIND * BEHIND ? 1 : 0;
            }
        }
        boolean wait = members > 0 && behind * 3 >= members;
        if (wait && !waiting && walkTicks >= MIN_WALK_TICKS) {
            waiting = true;
            waitTicks = 0;
        } else if (!wait && waiting) {
            waiting = false;
            walkTicks = 0;
        }
        return waiting;
    }
}
