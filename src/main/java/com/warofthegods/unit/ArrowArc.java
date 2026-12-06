package com.warofthegods.unit;

import java.util.ArrayList;
import java.util.List;

/**
 * The high arc of an arrow loosed in an arrow rain, worked out the way Minecraft flies arrows: each tick it moves by
 * its motion, then slows by a hundredth and drops 0.05 blocks a tick faster. Arrows go up at one steep angle and only
 * how hard they are loosed changes with the distance, so near and far volleys have the same shape; the hardest is a
 * player's fully drawn bow, which sets how far a volley reaches, farther from high ground. The server aims with it
 * and the RTS view draws the same arcs while picking where to send a volley.
 */
public final class ArrowArc {

    private ArrowArc() {}

    /** How steeply the arrows go up, in degrees. */
    public static final double PITCH = 60;

    /** The fastest an arrow is loosed: that of a player's fully drawn bow. */
    public static final double MAX_SPEED = 3.0;

    private static final double DRAG = 0.99;

    private static final double GRAVITY = 0.05;

    /** Longest flight looked at, in ticks. */
    private static final int MAX_TICKS = 400;

    /**
     * The arc from a spot to another, dx, dy and dz away: {speed, ticks, speed it lands at}; null when even a fully
     * drawn bow cannot reach it.
     */
    public static double[] solve(double dx, double dy, double dz) {
        double flat = Math.sqrt(dx * dx + dz * dz);
        double[] hardest = fly(MAX_SPEED, flat, dy);
        if (hardest == null) {
            return null;
        }
        double low = 0.05;
        double high = MAX_SPEED;
        double[] best = hardest;
        // How far it carries grows with how hard it is loosed, so halve the gap until it lands on the spot.
        for (int i = 0; i < 30; i++) {
            double mid = (low + high) / 2;
            double[] flight = fly(mid, flat, dy);
            if (flight == null) {
                low = mid;
            } else {
                high = mid;
                best = flight;
            }
        }
        return new double[] { high, best[0], best[1] };
    }

    /**
     * Flies an arrow loosed at speed: {ticks, speed} when it comes down through height dy at the distance flat; null
     * when it falls below dy short of that.
     */
    private static double[] fly(double speed, double flat, double dy) {
        double pitch = Math.toRadians(PITCH);
        double vx = speed * Math.cos(pitch);
        double vy = speed * Math.sin(pitch);
        double x = 0;
        double y = 0;
        for (int tick = 1; tick <= MAX_TICKS; tick++) {
            double lastX = x;
            double lastY = y;
            x += vx;
            y += vy;
            vx *= DRAG;
            vy = vy * DRAG - GRAVITY;
            if (x >= flat) {
                // Past it: still above, or just come down through it this tick?
                double t = (flat - lastX) / Math.max(1e-9, x - lastX);
                double at = lastY + (y - lastY) * t;
                return at >= dy ? new double[] { tick, Math.sqrt(vx * vx + vy * vy) } : null;
            }
            if (y < dy && vy < 0 && y < lastY) {
                return null;
            }
        }
        return null;
    }

    /**
     * The motion to loose an arrow with from x, y, z to land at tx, ty, tz: {mx, my, mz, ticks, landing speed}; null
     * when out of reach.
     */
    public static double[] launch(double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x;
        double dz = tz - z;
        double[] arc = solve(dx, ty - y, dz);
        if (arc == null) {
            return null;
        }
        double flat = Math.max(1e-6, Math.sqrt(dx * dx + dz * dz));
        double pitch = Math.toRadians(PITCH);
        double across = arc[0] * Math.cos(pitch);
        return new double[] { dx / flat * across, arc[0] * Math.sin(pitch), dz / flat * across, arc[1], arc[2] };
    }

    /**
     * Points along the arc from x, y, z to tx, ty, tz, every few ticks of its flight, ending where it lands; empty when
     * out of reach.
     */
    public static List<double[]> path(double x, double y, double z, double tx, double ty, double tz, int every) {
        List<double[]> points = new ArrayList<>();
        double[] go = launch(x, y, z, tx, ty, tz);
        if (go == null) {
            return points;
        }
        double vx = go[0];
        double vy = go[1];
        double vz = go[2];
        int ticks = (int) go[3];
        points.add(new double[] { x, y, z });
        for (int tick = 1; tick < ticks; tick++) {
            x += vx;
            y += vy;
            z += vz;
            vx *= DRAG;
            vy = vy * DRAG - GRAVITY;
            vz *= DRAG;
            if (tick % Math.max(1, every) == 0) {
                points.add(new double[] { x, y, z });
            }
        }
        points.add(new double[] { tx, ty, tz });
        return points;
    }

    /** How far a volley reaches over flat ground. */
    public static double flatReach() {
        double low = 0;
        double high = 200;
        for (int i = 0; i < 30; i++) {
            double mid = (low + high) / 2;
            if (solve(mid, 0, 0) != null) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return low;
    }
}
