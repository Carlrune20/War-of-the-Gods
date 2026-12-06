package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the computer player's wall is worth having: the sides of its ring that face the enemy bases and where it was
 * attacked from, most threatened first, leaving out the sides nobody comes from; and short screens of wall across the
 * way the enemy comes at its outposts.
 */
final class WallStrategy {

    /**
     * How much a side facing square away from a threat still counts against it, so a threat off to one side counts for
     * the sides either side of it too.
     */
    static final double FLANK = 0.3;
    /** Of the most threatened side's threat, how much a side needs before it walls it. */
    static final double WORTH = 0.35;

    private WallStrategy() {}

    /**
     * How threatened the side of a ring from one corner to the next is, round a town center at cx, cz: each threat, as
     * x, z and weight, counts by how squarely the side faces it.
     */
    static double sideThreat(int[] from, int[] to, double cx, double cz, double[][] threats) {
        double ex = to[0] - from[0];
        double ez = to[1] - from[1];
        double length = Math.max(1, Math.sqrt(ex * ex + ez * ez));
        double nx = -ez / length;
        double nz = ex / length;
        double midX = (from[0] + to[0]) / 2.0 - cx;
        double midZ = (from[1] + to[1]) / 2.0 - cz;
        if (midX * nx + midZ * nz < 0) {
            nx = -nx;
            nz = -nz;
        }
        double threat = 0;
        for (double[] spot : threats) {
            double dx = spot[0] - cx;
            double dz = spot[1] - cz;
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance < 1) {
                continue;
            }
            double facing = (dx * nx + dz * nz) / distance;
            threat += spot[2] * Math.max(0, facing + FLANK);
        }
        return threat;
    }

    /** The sides of the ring worth walling, most threatened first; none when nothing threatens it. */
    static List<Integer> sidesToWall(int[][] ring, double cx, double cz, double[][] threats) {
        int sides = ring.length;
        double[] threat = new double[sides];
        double most = 0;
        for (int side = 0; side < sides; side++) {
            threat[side] = sideThreat(ring[side], ring[(side + 1) % sides], cx, cz, threats);
            most = Math.max(most, threat[side]);
        }
        List<Integer> order = new ArrayList<>();
        for (int side = 0; side < sides; side++) {
            if (threat[side] > 0 && threat[side] >= most * WORTH) {
                order.add(side);
            }
        }
        order.sort((a, b) -> Double.compare(threat[b], threat[a]));
        return order;
    }

    /**
     * A straight screen of wall across the way from an outpost at x, z towards a threat at tx, tz: out blocks towards
     * the threat and half blocks to each side; as x1, z1, x2, z2.
     */
    static int[] screen(double x, double z, double tx, double tz, double out, double half) {
        double dx = tx - x;
        double dz = tz - z;
        double length = Math.max(1, Math.sqrt(dx * dx + dz * dz));
        dx /= length;
        dz /= length;
        double mx = x + dx * out;
        double mz = z + dz * out;
        return new int[] { (int) Math.round(mx - dz * half), (int) Math.round(mz + dx * half),
            (int) Math.round(mx + dz * half), (int) Math.round(mz - dx * half) };
    }
}
