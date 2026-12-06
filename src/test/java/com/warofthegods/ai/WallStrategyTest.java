package com.warofthegods.ai;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class WallStrategyTest {

    /** A square ring round 0, 0: side 0 faces north (-z), 1 east (+x), 2 south (+z), 3 west (-x). */
    private static final int[][] RING = { { -20, -20 }, { 20, -20 }, { 20, 20 }, { -20, 20 } };

    @Test
    void wallsOnlyTheSideFacingTheEnemy() {
        double[][] threats = { { 200, 0, 3 } };

        assertEquals(Arrays.asList(1), WallStrategy.sidesToWall(RING, 0, 0, threats));
    }

    @Test
    void anEnemyOnTheDiagonalGetsBothSidesFacingIt() {
        double[][] threats = { { 200, -200, 3 } };

        List<Integer> sides = WallStrategy.sidesToWall(RING, 0, 0, threats);
        assertEquals(2, sides.size());
        assertTrue(sides.containsAll(Arrays.asList(0, 1)));
    }

    @Test
    void attacksFromBehindWallTheBackToo() {
        double[][] threats = { { 200, 0, 3 }, { -60, 0, 1 }, { -60, 5, 1 } };

        List<Integer> sides = WallStrategy.sidesToWall(RING, 0, 0, threats);
        assertEquals(1, (int) sides.get(0));
        assertTrue(sides.contains(3));
    }

    @Test
    void wallsNothingWithNoThreat() {
        assertTrue(
            WallStrategy.sidesToWall(RING, 0, 0, new double[0][])
                .isEmpty());
    }

    @Test
    void aScreenLiesAcrossTheWayToTheEnemy() {
        int[] ends = WallStrategy.screen(0, 0, 100, 0, 10, 8);

        assertArrayEquals(new int[] { 10, 8, 10, -8 }, ends);
    }
}
