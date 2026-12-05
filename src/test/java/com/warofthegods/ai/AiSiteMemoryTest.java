package com.warofthegods.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.warofthegods.game.BuildingType;

class AiSiteMemoryTest {

    @Test
    void keepsClearOfWhereASiteWasLostForAWhile() {
        AiSiteMemory.Memory memory = new AiSiteMemory.Memory();
        memory.lost(BuildingType.FARM, 100, 100, 0);

        assertTrue(memory.nearLostSpot(105, 95, 20));
        assertFalse(memory.nearLostSpot(100 + AiSiteMemory.LOST_SPOT_RANGE + 5, 100, 20));
        assertFalse(memory.nearLostSpot(100, 100, AiSiteMemory.LOST_SPOT_TICKS));
    }

    @Test
    void waitsBeforeLayingOutTheSameTypeAgainLongerEachTime() {
        AiSiteMemory.Memory memory = new AiSiteMemory.Memory();
        memory.lost(BuildingType.FARM, 0, 0, 0);

        assertTrue(memory.waiting(BuildingType.FARM, AiSiteMemory.LOST_TYPE_TICKS - 1));
        assertFalse(memory.waiting(BuildingType.FARM, AiSiteMemory.LOST_TYPE_TICKS));
        assertFalse(memory.waiting(BuildingType.HOUSE, 0));

        memory.lost(BuildingType.FARM, 0, 0, 1000);
        assertTrue(memory.waiting(BuildingType.FARM, 1000 + AiSiteMemory.LOST_TYPE_TICKS));
    }

    @Test
    void theWaitDoublesUpToTheMost() {
        assertEquals(AiSiteMemory.LOST_TYPE_TICKS, AiSiteMemory.waitAfter(1));
        assertEquals(2 * AiSiteMemory.LOST_TYPE_TICKS, AiSiteMemory.waitAfter(2));
        assertEquals(AiSiteMemory.LOST_TYPE_MAX_TICKS, AiSiteMemory.waitAfter(50));
    }

    @Test
    void finishingOneStartsTheWaitOverAtTheShortest() {
        AiSiteMemory.Memory memory = new AiSiteMemory.Memory();
        memory.lost(BuildingType.FARM, 0, 0, 0);
        memory.lost(BuildingType.FARM, 0, 0, 0);
        memory.finished(BuildingType.FARM);
        memory.lost(BuildingType.FARM, 0, 0, 0);

        assertFalse(memory.waiting(BuildingType.FARM, AiSiteMemory.LOST_TYPE_TICKS));
    }

    @Test
    void forgetsSpotsOnceTheyExpire() {
        AiSiteMemory.Memory memory = new AiSiteMemory.Memory();
        memory.lost(BuildingType.FARM, 0, 0, 0);
        memory.expire(AiSiteMemory.LOST_SPOT_TICKS);

        assertTrue(memory.lostSpots.isEmpty());
    }
}
