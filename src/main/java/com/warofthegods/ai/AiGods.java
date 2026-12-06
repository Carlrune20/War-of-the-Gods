package com.warofthegods.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.WorldServer;

import com.warofthegods.WarOfTheGods;
import com.warofthegods.ai.AiPlayers.State;
import com.warofthegods.building.Buildings;
import com.warofthegods.building.Training;
import com.warofthegods.building.Worship;
import com.warofthegods.game.Building;
import com.warofthegods.game.BuildingType;
import com.warofthegods.game.Faction;
import com.warofthegods.game.Game;
import com.warofthegods.game.Resource;
import com.warofthegods.game.Team;
import com.warofthegods.game.UnitKind;
import com.warofthegods.game.Upgrade;
import com.warofthegods.unit.EntityUnit;
import com.warofthegods.unit.Prayer;
import com.warofthegods.unit.Units;

/**
 * The computer player's dealings with its god: the prayers its heroes put up, the priests and wizards it keeps at its
 * temples and stone circle, and the demons it summons there.
 */
final class AiGods {

    /** Blocks round Sir Tradigee it looks at the enemies of to pick his prayer, and towers shoot about this far. */
    private static final double PRAYER_RANGE = 20;
    private static final double TOWER_REACH = 24;

    /** Lesser demons it keeps at most. */
    private static final int MAX_DEMONS = 2;

    /** Of food and gold, how much more than a lesser demon costs it keeps in hand after summoning one. */
    private static final long DEMON_MARGIN = 100;

    private AiGods() {}

    /**
     * Playing Zamorak, summons lesser demons at a chaos temple until it has dark wizards enough for a circle. Keeps
     * back
     * each dark wizard it trains until it has enough to summon with, raises a stone
     * circle by its town center once it has the first, keeps them standing at it, and summons a lesser demon there
     * whenever it has room, favor and food and gold to spare. Held back as they come, rather than waited for idle all
     * at once, so its attacks do not keep taking them off before there are enough.
     */
    static void summon(Game game, WorldServer world, Team team, State state, Building hall, List<EntityUnit> fighters) {
        state.summoners.retainAll(fighters);
        if (team.getFaction() != Faction.ZAMORAK) {
            return;
        }
        Building circle = null;
        for (Building building : game.getBuildings(team)) {
            if (building.type == BuildingType.STONE_CIRCLE) {
                circle = building;
            }
        }
        List<EntityUnit> wizards = new ArrayList<>();
        for (EntityUnit fighter : fighters) {
            if (fighter.getKind() == UnitKind.DARK_WIZARD && !state.summoners.contains(fighter)
                && fighter.getOrder() == EntityUnit.Order.IDLE
                && !state.march.contains(fighter)
                && !state.scouts.containsKey(fighter)) {
                wizards.add(fighter);
            }
        }
        while (state.summoners.size() < Worship.SUMMONERS && !wizards.isEmpty()) {
            state.summoners.add(wizards.remove(0));
        }
        if (state.summoners.size() < Worship.SUMMONERS) {
            // Too few dark wizards to summon at a circle yet: summon at a temple meanwhile, more slowly.
            summonAtTemple(game, team, fighters);
        }
        if (state.summoners.isEmpty()) {
            return;
        }
        if (circle == null) {
            if (!AiEconomy.affords(team, BuildingType.STONE_CIRCLE.cost(), AiPlayers.RESEARCH_MARGIN)) {
                return;
            }
            Buildings.Plan plan = Buildings.get()
                .findSpot(game, world, team, BuildingType.STONE_CIRCLE);
            if (plan == null || !team.spend(BuildingType.STONE_CIRCLE.cost())) {
                return;
            }
            circle = Buildings.get()
                .startSite(game, team, plan);
            WarOfTheGods.LOG.info("AI {} raised {}", team.getName(), circle.describe(game));
        }
        // Back to the circle, those that wandered off it to fight.
        List<EntityUnit> astray = new ArrayList<>();
        for (EntityUnit summoner : state.summoners) {
            if (summoner.getOrder() == EntityUnit.Order.IDLE
                && circle.distanceTo(summoner.posX, summoner.posZ) > Worship.CIRCLE_REACH) {
                astray.add(summoner);
            }
        }
        if (!astray.isEmpty() && circle.isComplete()) {
            Units.get()
                .orderBuild(astray, circle);
        }
        if (circle.isComplete() && circle.getQueue()
            .isEmpty()
            && demons(game, team, fighters) < MAX_DEMONS
            && state.summoners.size() >= Worship.SUMMONERS
            && Training.room(game, team) > 0
            && affordsDemon(team)
            && team.spend(UnitKind.LESSER_DEMON.cost())) {
            circle.enqueue(UnitKind.LESSER_DEMON, true);
            WarOfTheGods.LOG.info("AI {} is summoning a lesser demon", team.getName());
        }
    }

    /** Lesser demons it has and has queued. */
    private static int demons(Game game, Team team, List<EntityUnit> fighters) {
        int demons = AiCounts.queued(game, team, UnitKind.LESSER_DEMON);
        for (EntityUnit fighter : fighters) {
            demons += fighter.getKind() == UnitKind.LESSER_DEMON ? 1 : 0;
        }
        return demons;
    }

    /** Summons a lesser demon at an idle chaos temple, when it has room, favor and food and gold to spare. */
    private static void summonAtTemple(Game game, Team team, List<EntityUnit> fighters) {
        if (demons(game, team, fighters) >= MAX_DEMONS || Training.room(game, team) <= 0 || !affordsDemon(team)) {
            return;
        }
        for (Building building : game.getBuildings(team)) {
            if (building.type == BuildingType.CHAOS_TEMPLE && building.isComplete()
                && building.getQueue()
                    .isEmpty()
                && UnitKind.LESSER_DEMON.unlockedFor(team)
                && team.spend(UnitKind.LESSER_DEMON.cost())) {
                building.enqueue(UnitKind.LESSER_DEMON, true);
                WarOfTheGods.LOG
                    .info("AI {} is summoning a lesser demon at {}", team.getName(), building.describe(game));
                return;
            }
        }
    }

    /** Whether it has the favor for a lesser demon, and the food and gold with some to spare. */
    private static boolean affordsDemon(Team team) {
        for (Map.Entry<Resource, Long> entry : UnitKind.LESSER_DEMON.cost()
            .entrySet()) {
            long margin = entry.getKey() == Resource.FAVOR ? 0 : DEMON_MARGIN;
            if (team.getResource(entry.getKey()) < entry.getValue() + margin) {
                return false;
            }
        }
        return true;
    }

    /**
     * Has its Sir Tradigee put up a protection prayer when he has none, against what most of the enemies near him
     * fight with: magic against wizards, missiles against archers and towers, melee against the rest. Once one is up
     * he keeps it until he is hit with another style (see EntityUnit's computerPrays), so a spell's burning or a
     * crowd of swordsmen nearby does not take him off magic.
     */
    static void pray(Game game, WorldServer world, Team team, List<EntityUnit> fighters) {
        for (EntityUnit hero : fighters) {
            if (hero.getKind() != UnitKind.TRADIGEE || hero.getPrayer() != Prayer.NONE) {
                continue;
            }
            int melee = 0;
            int missiles = 0;
            int magic = 0;
            for (EntityLivingBase enemy : Units.get()
                .findEnemiesNear(world, team, hero.posX, hero.posY, hero.posZ, PRAYER_RANGE, 12)) {
                UnitKind kind = enemy instanceof EntityUnit ? ((EntityUnit) enemy).getKind() : null;
                if (kind != null && kind.isCaster()) {
                    magic++;
                } else if (kind != null && kind.ranged) {
                    missiles++;
                } else {
                    melee++;
                }
            }
            for (Building building : game.getBuildings()) {
                Team owner = game.getTeam(building.team);
                if (building.type == BuildingType.TOWER && building.isComplete()
                    && owner != null
                    && game.areEnemies(team, owner)
                    && owner.has(Upgrade.WATCH_TOWER)
                    && building.distanceTo(hero.posX, hero.posZ) <= TOWER_REACH) {
                    missiles += 2;
                }
            }
            Prayer wanted = hero.getPrayer();
            if (magic > missiles && magic > melee) {
                wanted = Prayer.MAGIC;
            } else if (missiles > melee) {
                wanted = Prayer.MISSILES;
            } else if (melee > 0) {
                wanted = Prayer.MELEE;
            }
            if (wanted != hero.getPrayer()) {
                List<EntityUnit> one = new ArrayList<>();
                one.add(hero);
                Units.get()
                    .orderPrayer(one, wanted);
            }
        }
    }
}
