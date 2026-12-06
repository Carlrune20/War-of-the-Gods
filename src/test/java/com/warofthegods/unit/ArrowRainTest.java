package com.warofthegods.unit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ArrowRainTest {

    @Test
    void aVolleyReachesAboutAsFarAsAPlayersBowAtItsSteepAngle() {
        double reach = ArrowArc.flatReach();
        assertTrue(reach > 80 && reach < 100, "reach " + reach);
        assertNull(ArrowArc.solve(reach + 5, 0, 0));
        assertNotNull(ArrowArc.solve(reach - 5, 0, 0));
    }

    @Test
    void highGroundReachesFarther() {
        double reach = ArrowArc.flatReach();
        assertNotNull(ArrowArc.solve(reach + 3, -15, 0));
        assertNull(ArrowArc.solve(reach - 3, 15, 0));
    }

    @Test
    void theArcLandsWhereItWasAimed() {
        List<double[]> path = ArrowArc.path(0, 65, 0, 30, 64, 40, 1);
        assertTrue(path.size() > 10);
        double[] last = path.get(path.size() - 1);
        assertEquals(30, last[0], 1e-6);
        assertEquals(40, last[2], 1e-6);
        // Flown tick by tick, the second to last point is no more than one tick of flight short of the spot.
        double[] before = path.get(path.size() - 2);
        assertTrue(Math.hypot(30 - before[0], 40 - before[2]) < 3.5);
        // It goes well up first.
        double top = 0;
        for (double[] point : path) {
            top = Math.max(top, point[1]);
        }
        assertTrue(top > 75, "top " + top);
    }

    @Test
    void nearerVolleysAreLoosedSofterAndLandSooner() {
        double[] near = ArrowArc.solve(20, 0, 0);
        double[] far = ArrowArc.solve(80, 0, 0);
        assertTrue(near[0] < far[0]);
        assertTrue(near[1] < far[1]);
        assertTrue(far[0] <= ArrowArc.MAX_SPEED);
    }

    @Test
    void arrowsLandInTheShapeTheArchersStandIn() {
        double[][] from = { { 0, 0 }, { 2, 0 }, { 4, 0 }, { 0, 2 }, { 2, 2 }, { 4, 2 } };
        double[][] places = ArrowRain.layout(from, 2, 50, Units.Formation.LINE, false);
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        for (double[] place : places) {
            assertNotNull(place);
            // They form up round where they stand, and aim round the spot.
            assertTrue(Math.abs(place[1] - 1) < 4, "spot z " + place[1]);
            assertTrue(Math.abs(place[3] - 50) < 4, "aim z " + place[3]);
            minX = Math.min(minX, place[2]);
            maxX = Math.max(maxX, place[2]);
        }
        // A line six wide lands as a line across, a little closer together.
        assertTrue(maxX - minX > 5 && maxX - minX < 8.5, "width " + (maxX - minX));
    }

    @Test
    void tooNearAndTheyStepBack() {
        double[][] places = ArrowRain.layout(new double[][] { { 0, 0 } }, 0, 2, Units.Formation.BOX, false);
        assertEquals(2 - ArrowRain.MIN_RANGE, places[0][1], 1e-6);
    }

    @Test
    void fartherVolleysScatterMoreAndSteadyAimLess() {
        assertTrue(ArrowRain.scatter(80, false) > ArrowRain.scatter(20, false));
        assertTrue(ArrowRain.scatter(80, true) < ArrowRain.scatter(80, false));
    }
}
