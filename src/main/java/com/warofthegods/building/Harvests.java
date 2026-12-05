package com.warofthegods.building;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.warofthegods.Config;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.game.Upgrade;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;

/**
 * Harvests: what the workers at farms and other workplaces bring in, and when.
 */
public final class Harvests {

    /** Workers working at a farm, up to how many it has work for. */
    public static int countWorkers(Building workplace) {
        return Math.min(workersAt(workplace).size(), workplace.type.maxWorkers());
    }

    private static List<EntityUnit> workersAt(Building workplace) {
        List<EntityUnit> workers = new ArrayList<>();
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            if (unit.isWorkingAt(workplace.id)) {
                workers.add(unit);
            }
        }
        // The first to come keep their place when more come than there is work for.
        workers.sort((a, b) -> Integer.compare(a.getEntityId(), b.getEntityId()));
        return workers;
    }

    /** Hands each harvest to the workers at farms and quarries, who carry it to a town hall or storehouse. */
    void tick(Game game) {
        int ticksPerHarvest = Config.farmYieldSeconds * 20;
        for (Building workplace : game.getBuildings()) {
            if (!workplace.type.isWorkplace() || !workplace.isComplete()) {
                continue;
            }
            List<EntityUnit> workers = workersAt(workplace);
            if (workers.isEmpty()) {
                harvestTicks.remove(workplace.id);
                continue;
            }
            int elapsed = harvestTicks.getOrDefault(workplace.id, 0) + Buildings.INTERVAL;
            if (elapsed < ticksPerHarvest) {
                harvestTicks.put(workplace.id, elapsed);
                continue;
            }
            harvestTicks.put(workplace.id, 0);
            long[] yield = harvestOf(game, workplace);
            for (EntityUnit worker : workers.subList(0, Math.min(workers.size(), workplace.type.maxWorkers()))) {
                worker.gather(yield);
            }
        }
    }

    /** What one worker gathers at a workplace per harvest, with its level and the team's upgrades. */
    public static long[] harvestOf(Game game, Building workplace) {
        long[] yield = workplace.type.yield(workplace.getLevel());
        Team team = game.getTeam(workplace.team);
        // Iron tools yield half again as much, diamond ones twice as much.
        int halves = 2;
        if (team != null && workplace.type == BuildingType.FARM) {
            halves = team.has(Upgrade.DIAMOND_HOES) ? 4 : team.has(Upgrade.PLOUGHS) ? 3 : 2;
        } else if (team != null && workplace.type == BuildingType.QUARRY) {
            halves = team.has(Upgrade.DIAMOND_PICKAXES) ? 4 : team.has(Upgrade.PICKAXES) ? 3 : 2;
        }
        for (int i = 0; i < yield.length; i++) {
            yield[i] = yield[i] * halves / 2;
        }
        return yield;
    }

    private final Map<Integer, Integer> harvestTicks = new HashMap<>();

    /** Forgets every workplace's time since its last harvest, as when the game ends. */
    void clear() {
        harvestTicks.clear();
    }

    /** Forgets a building that is gone. */
    void forget(Building building) {
        harvestTicks.remove(building.id);
    }

}
