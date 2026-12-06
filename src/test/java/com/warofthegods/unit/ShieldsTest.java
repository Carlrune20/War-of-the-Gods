package com.warofthegods.unit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.warofthegods.game.BuildingType;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;

class ShieldsTest {

    @Test
    void warriorsAndKnightsCarryShieldsAndKnightsWearPlate() {
        assertTrue(Shields.carries(UnitKind.SOLDIER));
        assertTrue(Shields.carries(UnitKind.WHITE_KNIGHT));
        assertTrue(Shields.carries(UnitKind.BLACK_KNIGHT));
        assertFalse(Shields.carries(UnitKind.ARCHER));
        assertFalse(Shields.carries(UnitKind.WORKER));
        assertEquals(2, Shields.armorTier(UnitKind.BLACK_KNIGHT, null));
        assertEquals(0, Shields.armorTier(UnitKind.SOLDIER, null));
        assertEquals(0, Shields.armorTier(UnitKind.WORKER, null));
        assertEquals(0, Shields.shieldTier(null));
    }

    @Test
    void shieldsNeverStopEverything() {
        for (float share : Shields.ARROW_BLOCK) {
            assertTrue(share > 0 && share < 1);
        }
        for (float share : Shields.MELEE_BLOCK) {
            assertTrue(share >= 0 && share < 0.5F);
        }
    }

    @Test
    void kiteshieldsAtTheArmoryAndRuniteOnesAfterThemInTierThree() {
        assertSame(BuildingType.ARMORY, Upgrade.KITESHIELDS.at);
        assertNull(Upgrade.KITESHIELDS.requires());
        assertSame(Upgrade.KITESHIELDS, Upgrade.RUNITE_KITESHIELDS.requires());
        assertEquals(3, Upgrade.RUNITE_KITESHIELDS.level);
        assertSame(Upgrade.RUNITE_KITESHIELDS, Upgrade.byId("runite_kiteshields"));
    }
}
