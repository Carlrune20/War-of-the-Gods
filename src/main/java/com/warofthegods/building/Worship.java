package com.warofthegods.building;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.world.WorldServer;

import com.warofthegods.Config;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Game;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Units;

/**
 * Worship: priests and monks praying at their god's temples earn the team favor, dark wizards stand at the stone
 * circle, and the eyes of the gods' buildings glow.
 */
public final class Worship {

    /** Blocks from a chaos temple a chaos priest prays at, and most priests one temple has room for. */
    public static final double TEMPLE_RANGE = 8;

    public static final int PRIESTS_PER_TEMPLE = 5;

    /** How near a stone circle's stones dark wizards stand, or inside it, to summon, and how many it takes. */
    public static final double CIRCLE_REACH = 3;

    public static final int SUMMONERS = 4;

    /** Favor each team has earned towards its next whole one, by team id. */
    private final Map<String, Double> favorDue = new HashMap<>();

    /**
     * The gods grant favor: Zamorak for each chaos priest standing praying by one of its team's chaos temples, up to
     * five a temple, and Saradomin for each monk alive.
     */
    void tick(Game game, WorldServer world) {
        Map<Integer, Integer> praying = new HashMap<>();
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            double seconds;
            if (unit.getKind() == UnitKind.MONK) {
                seconds = Config.monkFavorSeconds;
            } else if (unit.getKind()
                .praysAtTemple()) {
                    Building temple = templeOf(game, unit);
                    if (temple == null || praying.merge(temple.id, 1, Integer::sum) > PRIESTS_PER_TEMPLE) {
                        continue;
                    }
                    unit.pray(temple);
                    if (unit.getKind() == UnitKind.ARMADYL_PRIEST) {
                        seconds = Heights.isHigh(world, temple) ? Config.armadylPriestHighFavorSeconds
                            : Config.armadylPriestFavorSeconds;
                    } else {
                        seconds = unit.getKind() == UnitKind.GOBLIN_PRIEST ? Config.goblinPriestFavorSeconds
                            : Config.priestFavorSeconds;
                    }
                } else {
                    continue;
                }
            favorDue.merge(unit.getTeamId(), Buildings.INTERVAL / (seconds * 20), Double::sum);
        }
        for (Map.Entry<String, Double> due : favorDue.entrySet()) {
            int whole = (int) Math.floor(due.getValue());
            if (whole > 0) {
                Team team = game.getTeam(due.getKey());
                if (team != null) {
                    team.addResource(Resource.FAVOR, whole);
                }
                due.setValue(due.getValue() - whole);
            }
        }
    }

    /** A glowing eye over each spot Armadyl's eye watches, so the team watched can see it is being scouted. */
    static void glowEyes(Game game, WorldServer world) {
        long now = world.getTotalWorldTime();
        for (Team team : game.getTeams()) {
            double[] eye = team.getEye(now);
            if (eye == null) {
                continue;
            }
            double y = world.getHeightValue((int) Math.floor(eye[0]), (int) Math.floor(eye[1])) + 8;
            for (int i = 0; i < 16; i++) {
                double angle = 2 * Math.PI * i / 16;
                world.func_147487_a(
                    "magicCrit",
                    eye[0] + Math.cos(angle) * 2,
                    y + Math.sin(angle),
                    eye[1],
                    1,
                    0,
                    0,
                    0,
                    0);
            }
            world.func_147487_a("enchantmenttable", eye[0], y, eye[1], 12, 0.3, 0.3, 0.3, 0.5);
        }
    }

    /** The finished temple of its team and god a priest stands idle by, chaos, Bandos or Armadyl, or null. */
    private static Building templeOf(Game game, EntityUnit priest) {
        if (priest.getOrder() != EntityUnit.Order.IDLE) {
            return null;
        }
        BuildingType temple = priest.getKind() == UnitKind.GOBLIN_PRIEST ? BuildingType.BANDOS_TEMPLE
            : priest.getKind() == UnitKind.ARMADYL_PRIEST ? BuildingType.ARMADYL_TEMPLE : BuildingType.CHAOS_TEMPLE;
        for (Building building : game.getBuildings()) {
            if (building.type == temple && building.isComplete()
                && building.team.equals(priest.getTeamId())
                && building.distanceTo(priest.posX, priest.posZ) <= TEMPLE_RANGE) {
                return building;
            }
        }
        return null;
    }

    /** Dark wizards of the stone circle's team standing at it, to summon a lesser demon. */
    public static int countSummoners(Game game, Building circle) {
        int count = 0;
        for (EntityUnit unit : Units.get()
            .getLoaded()) {
            if (unit.getKind() == UnitKind.DARK_WIZARD && unit.getTeamId()
                .equals(circle.team) && circle.distanceTo(unit.posX, unit.posZ) <= CIRCLE_REACH) {
                count++;
            }
        }
        return count;
    }
}
