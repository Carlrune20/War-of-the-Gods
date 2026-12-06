package com.warofthegods.unit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TrebuchetAndRoomTest {

    /** Follows a stone thrown with the launch speed, as it flies, and returns its highest point and where it ends. */
    private static double[] fly(double dx, double dy, int ticks) {
        double[] v = EntityTrebuchetStone.launch(dx, dy, 0, ticks);
        double x = 0;
        double y = 0;
        double top = 0;
        double vx = v[0];
        double vy = v[1];
        for (int i = 0; i < ticks; i++) {
            vy -= 0.04;
            x += vx;
            y += vy;
            vx *= 0.98;
            vy *= 0.98;
            top = Math.max(top, y);
        }
        return new double[] { top, x, y };
    }

    @Test
    void stoneComesDownWhereAimedAtFullReach() {
        int ticks = EntityTrebuchetStone.flightTicks(22);
        double[] end = fly(22, -EntityTrebuchetStone.RELEASE_HEIGHT, ticks);
        assertEquals(22, end[1], 1e-6);
        assertEquals(-EntityTrebuchetStone.RELEASE_HEIGHT, end[2], 1e-6);
    }

    @Test
    void stoneFliesFastAndFlat() {
        for (int distance = 6; distance <= 22; distance++) {
            int ticks = EntityTrebuchetStone.flightTicks(distance);
            assertTrue(ticks <= 26, "flight of " + ticks + " ticks over " + distance + " blocks");
            double[] path = fly(distance, -EntityTrebuchetStone.RELEASE_HEIGHT, ticks);
            assertTrue(path[0] < 0.5, "rose " + path[0] + " over " + distance + " blocks");
        }
    }

    @Test
    void rowsOfMenKeepTheirSpacing() {
        double[][] layout = Units.layout(new double[] { 1.6, 1.6, 1.6 });
        assertEquals(1.6, layout[0][1], 1e-9);
        assertEquals(0, layout[1][1], 1e-9);
        assertEquals(-1.6, layout[2][1], 1e-9);
        assertEquals(1.6, layout[2][0], 1e-9);
    }

    @Test
    void rowsWithBigUnitsStandFurtherApart() {
        double[][] layout = Units.layout(new double[] { 7.0, 1.6 });
        assertEquals((7.0 + 1.6) / 2, layout[0][1] - layout[1][1], 1e-9);
        assertEquals(0, layout[0][1] + layout[1][1], 1e-9);
        assertEquals(7.0, layout[0][0], 1e-9);
    }
}
