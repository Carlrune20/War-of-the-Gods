package com.warofthegods.building;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.world.WorldServer;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;
import com.warofthegods.world.GameWorld;

/**
 * Training at buildings: each building with units queued trains the first once its time is up, and teams that ask for
 * it
 * keep their queues topped up.
 */
public final class Training {

    /** Units the team has room for: what its buildings house, less units it has and has waiting to train. */
    public static int room(Game game, Team team) {
        return game.getPopulationCap(team) - game.countUnits(team) - game.countQueued(team);
    }

    /**
     * Buildings set to train a kind over and over queue one more of it whenever their queue runs empty, paying for it
     * as a click would; one whose team cannot pay or has no room waits until it can.
     */
    private static void autoTrain(Game game) {
        for (Building building : game.getBuildings()) {
            UnitKind kind = building.getAutoTrain();
            if (kind == null || !building.isComplete()
                || !building.getQueue()
                    .isEmpty()) {
                continue;
            }
            Team team = game.getTeam(building.team);
            if (team == null || team.isDefeated()
                || !kind.unlockedFor(team)
                || !kind.isAnimal() && room(game, team) <= 0
                || game.heroRoom(team, kind) <= 0) {
                continue;
            }
            if (team.spend(kind.cost())) {
                building.enqueue(kind);
            }
        }
    }

    void tick(Game game) {
        autoTrain(game);
        for (Building building : new ArrayList<>(game.getBuildings())) {
            if (!building.isComplete() || building.getQueue()
                .isEmpty()) {
                continue;
            }
            Team team = game.getTeam(building.team);
            // A lesser demon is summoned only while enough dark wizards stand at the stone circle.
            if (building.type == BuildingType.STONE_CIRCLE) {
                if (Worship.countSummoners(game, building) < Worship.SUMMONERS) {
                    continue;
                }
                GameWorld.getWorld()
                    .func_147487_a(
                        "portal",
                        building.getCenterX(),
                        building.groundY + 1.5,
                        building.getCenterZ(),
                        20,
                        1.5,
                        0.5,
                        1.5,
                        0.5);
            }
            UnitKind trained = building.train(
                Buildings.INTERVAL,
                building.getQueue()
                    .get(0)
                    .trainTicks(building.type));
            if (team == null || trained == null) {
                continue;
            }
            double[] door = building.getDoorstep();
            if (trained.isAnimal()) {
                // A horse for players to ride, not a unit: out it comes, saddled, whatever the team's room.
                Units.get()
                    .spawnHorse(team, door[0], door[1]);
                WarOfTheGods.LOG.info("{} trained a horse", building.describe(game));
                continue;
            }
            List<EntityUnit> spawned = Units.get()
                .spawn(game, team, trained, 1, door[0], door[1]);
            if (spawned.isEmpty()) {
                // Over the limit after all, such as after an op spawned units; try again later.
                building.requeueFirst(trained, building.wasLastTrainedByAi());
            } else {
                for (EntityUnit unit : spawned) {
                    unit.setTrainedAt(building.id);
                    unit.setAiControlled(building.wasLastTrainedByAi());
                }
                double[] rally = building.getRally();
                if (rally != null) {
                    Units.get()
                        .orderMove(spawned, rally[0], rally[1]);
                }
                if (trained == UnitKind.LESSER_DEMON) {
                    // Summoned in a blast of fire and smoke.
                    WorldServer world = GameWorld.getWorld();
                    world.func_147487_a("lava", door[0], building.groundY + 1, door[1], 30, 1, 1, 1, 0.1);
                    world.func_147487_a("largesmoke", door[0], building.groundY + 1, door[1], 40, 1, 1.5, 1, 0.05);
                    world.playSoundEffect(door[0], building.groundY + 1, door[1], "mob.wither.spawn", 1.0F, 1.2F);
                }
                WarOfTheGods.LOG.info(
                    "{} trained {}",
                    building.describe(game),
                    spawned.get(0)
                        .getLabel());
            }
        }
    }
}
