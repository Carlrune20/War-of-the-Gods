package com.warofthegods.client.rts;

import net.minecraft.client.gui.Gui;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import com.warofthegods.Config;
import com.warofthegods.unit.Trees;

/**
 * The tooltips of the RTS view: what a button, unit or building does, costs and needs, shown on hover.
 */
final class RtsTooltips {

    final GuiRts gui;

    RtsTooltips(GuiRts gui) {
        this.gui = gui;
    }

    // ---------------------------------------------------------------- tooltips

    /** What a unit is doing, in a few words. */
    String doingText(RtsState.UnitInfo unit) {
        RtsState.BuildingInfo building = gui.panels.state().buildings.get(unit.building);
        RtsState.BuildingTypeInfo type = building == null ? null
            : gui.panels.state()
                .buildingType(building.type);
        String where = type == null ? "" : type.name.toLowerCase();
        boolean headed = !Double.isNaN(unit.toX);
        switch (unit.order) {
            case "move":
                return "walking";
            case "attack":
                return "fighting";
            case "attack_building":
                return "attacking " + (building != null ? buildingName(building) : "a building");
            case "build":
                return (headed ? "on the way to build " + where : "building " + where)
                    + (unit.queued > 0 ? ", " + unit.queued + " more queued" : "");
            case "work":
                if (unit.delivering) {
                    return "taking " + RtsState.amountsText(unit.carrying) + " to store";
                }
                return headed ? "on the way to " + where : "working at " + where;
            case "chop":
                if (unit.delivering) {
                    return "taking " + RtsState.amountsText(unit.carrying) + " to store";
                }
                return unit.chopping ? "chopping a tree" : "on the way to a tree";
            case "mine":
                if (unit.delivering) {
                    return "taking " + RtsState.amountsText(unit.carrying) + " to store";
                }
                return unit.mining ? "mining gold" : "on the way to a gold mine";
            case "light":
                return "putting up torches, " + unit.torches + " to go";
            case "follow": {
                RtsState.PlayerInfo leader = unit.target == null ? null : gui.panels.state().players.get(unit.target);
                return "following " + (leader != null ? leader.name : "a player");
            }
            case "hunt":
                if (unit.delivering) {
                    return "taking " + RtsState.amountsText(unit.carrying) + " to store";
                }
                return unit.carving ? "carving a carcass" : unit.target != null ? "hunting" : "on the way to a carcass";
            default:
                return unit.isWorker() ? "idle" : "on guard";
        }
    }

    String unitName(RtsState.UnitInfo unit) {
        RtsState.TeamInfo team = gui.panels.state().teamsById.get(unit.team);
        RtsState.UnitKindInfo kind = gui.panels.state()
            .unitKind(unit.kind);
        // A hero goes by his own name.
        if (kind != null && kind.hero) {
            return kind.name + (team != null ? " (" + team.name + ")" : "");
        }
        return (team != null ? team.name + " " : "") + (kind != null ? kind.name.toLowerCase() : unit.kind)
            + " "
            + unit.number;
    }

    String buildingName(RtsState.BuildingInfo building) {
        RtsState.TeamInfo team = gui.panels.state().teamsById.get(building.team);
        RtsState.BuildingTypeInfo type = gui.panels.state()
            .buildingType(building.type);
        return (team != null ? team.name + " " : "") + (type != null ? type.name.toLowerCase() : building.type)
            + (building.level > 1 ? " (level " + building.level + ")" : "");
    }

    static String healthText(double health, double max) {
        return (int) Math.ceil(health) + "/" + (int) Math.ceil(max);
    }

    /** The tool workers use at a building: a hoe at a farm, a pickaxe at a quarry, else an axe. */
    static String toolFor(String buildingType) {
        return "farm".equals(buildingType) ? "hoe" : "quarry".equals(buildingType) ? "pickaxe" : "axe";
    }

    /** A tooltip by the mouse; a line break in the text starts a new line, the lines after the first in grey. */
    void drawTip(Object icon, String text, int gx, int gy, int color) {
        String[] lines = text.split("\n");
        int iconWidth = icon == null ? 0 : 18;
        int textWidth = 0;
        for (String line : lines) {
            textWidth = Math.max(
                textWidth,
                gui.font()
                    .getStringWidth(line));
        }
        int w = textWidth + 8 + iconWidth;
        int h = Math.max(icon == null ? 14 : 20, lines.length * 10 + 4);
        int x = Math.min(gx + 10, gui.width - w - 2);
        int y = gy + 14 + h > gui.height ? gy - h - 4 : gy + 14;
        Gui.drawRect(x, y, x + w, y + h, 0xE0000000);
        if (icon instanceof ItemStack) {
            gui.panels.drawItem((ItemStack) icon, x + 3, y + 2);
        } else if (icon instanceof String) {
            gui.panels.drawIcon((String) icon, x + 3, y + 2, 16);
        }
        int textY = y + (h - lines.length * 10 + 2) / 2;
        for (int i = 0; i < lines.length; i++) {
            gui.font()
                .drawStringWithShadow(lines[i], x + 4 + iconWidth, textY + i * 10, i == 0 ? color : 0xB4B4B4);
        }
    }

    /** What the mouse is over, as {icon item, text, "attack" or "act" or null}, or null for nothing. */
    Object[] hint(int px, int py) {
        if (gui.panels.state().game == null || gui.client.placing != null) {
            return null;
        }
        if (gui.client.lighting) {
            return new Object[] { new ItemStack(Blocks.torch),
                gui.client.lightCorner == null ? "Click one corner of the area to light" : "Click the opposite corner",
                "act" };
        }
        RtsState.TeamInfo team = gui.panels.state()
            .myTeam();
        int fighters = 0;
        int workers = 0;
        for (String id : gui.client.selected) {
            RtsState.UnitInfo unit = gui.panels.state().units.get(id);
            if (unit != null) {
                if (unit.isWorker()) {
                    workers++;
                } else {
                    fighters++;
                }
            }
        }
        GuiRts.Hit hit = gui.orders.entityAt(px, py);
        if (hit != null && workers + fighters > 0
            && hit.thing instanceof RtsState.PlayerInfo
            && team != null
            && team.id.equals(((RtsState.PlayerInfo) hit.thing).team)) {
            return new Object[] { "soldier", "Follow " + ((RtsState.PlayerInfo) hit.thing).name + " in formation",
                "act" };
        }
        if (workers + fighters == 0 && !gui.groups.selectedTrainers()
            .isEmpty()) {
            Integer number = hit != null && hit.thing instanceof RtsState.UnitInfo
                && gui.panels.state()
                    .isMine((RtsState.UnitInfo) hit.thing) ? gui.client.groupOf(hit.thing.id) : null;
            return new Object[] { "level", number != null ? "New units join group " + number : "Set rally point",
                "act" };
        }
        if (hit != null) {
            if (hit.thing instanceof RtsState.MobInfo && ((RtsState.MobInfo) hit.thing).carcass) {
                RtsState.MobInfo carcass = (RtsState.MobInfo) hit.thing;
                return new Object[] { "food",
                    (workers > 0 ? "Carve " + carcass.name.toLowerCase() : carcass.name) + " · "
                        + carcass.food
                        + " food",
                    workers > 0 ? "act" : null };
            }
            if (workers > 0 && fighters == 0
                && hit.thing instanceof RtsState.MobInfo
                && ((RtsState.MobInfo) hit.thing).food > 0) {
                RtsState.MobInfo mob = (RtsState.MobInfo) hit.thing;
                return new Object[] { "sword", "Hunt " + mob.name + " · " + mob.food + " food", "attack" };
            }
            if (fighters > 0 && gui.orders.isEnemy(hit)) {
                String name = hit.thing instanceof RtsState.UnitInfo
                    ? gui.tooltips.unitName((RtsState.UnitInfo) hit.thing)
                    : hit.thing instanceof RtsState.PlayerInfo ? ((RtsState.PlayerInfo) hit.thing).name
                        : ((RtsState.MobInfo) hit.thing).name + " · "
                            + RtsTooltips.healthText(hit.thing.health, hit.thing.maxHealth);
                return new Object[] { "sword", "Attack " + name, "attack" };
            }
            if (hit.thing instanceof RtsState.MobInfo) {
                RtsState.MobInfo mob = (RtsState.MobInfo) hit.thing;
                return new Object[] { new ItemStack(mob.hostile ? Items.rotten_flesh : Items.leather),
                    mob.name + (mob.hostile ? "" : " (passive)")
                        + " · "
                        + RtsTooltips.healthText(mob.health, mob.maxHealth),
                    null };
            }
            if (hit.thing instanceof RtsState.PlayerInfo) {
                RtsState.PlayerInfo player = (RtsState.PlayerInfo) hit.thing;
                RtsState.TeamInfo playerTeam = gui.panels.state().teamsById.get(player.team);
                return new Object[] { new ItemStack(Items.skull, 1, 3),
                    player.name + (playerTeam != null ? " (" + playerTeam.name + ")" : ""), null };
            }
            RtsState.UnitInfo unit = (RtsState.UnitInfo) hit.thing;
            String text = gui.tooltips.unitName(unit) + " · " + gui.tooltips.doingText(unit);
            if (!unit.carrying.isEmpty() && !unit.delivering) {
                text += " · carrying " + RtsState.amountsText(unit.carrying);
            }
            return new Object[] { unit.kind, text + " · " + RtsTooltips.healthText(unit.health, unit.maxHealth), null };
        }
        RtsState.BuildingInfo b = gui.orders.buildingAt(px, py);
        if (b == null) {
            RtsState.FeatureInfo goldMine = gui.orders.mineUnder(px, py);
            if (goldMine != null) {
                String gold = goldMine.gold + "/" + goldMine.maxGold + " gold";
                if (goldMine.gold <= 0) {
                    return new Object[] { "gold", "Mined out " + goldMine.name.toLowerCase()
                        + (team != null && goldMine.free ? " · workers can dig a quarry here" : ""), null };
                }
                if (workers > 0) {
                    return new Object[] { "pickaxe", "Mine gold · " + goldMine.name + " · " + gold, "act" };
                }
                return new Object[] { "gold",
                    goldMine.name + " · " + gold + (team != null ? " · select workers to mine it" : ""), null };
            }
            double[] ground = gui.orders.groundUnder(px, py);
            RtsState.FeatureInfo settlement = ground == null ? null
                : gui.panels.state()
                    .freeSettlementNear(ground[0], ground[2], 0);
            if (settlement != null) {
                return new Object[] { "town_hall", "Settlement · workers can raise a town center here", null };
            }
            int[] block = gui.orders.treeUnder(px, py);
            if (block == null) {
                return null;
            }
            RtsState.TreeInfo tree = gui.orders.trackedTreeNear(block);
            if (Trees.isMushroom(gui.mc.theWorld.getBlock(block[0], block[1], block[2]))) {
                // Forinthry's mushrooms are harvested for food, as trees are chopped for wood.
                String food = " · " + (tree == null ? Config.mushroomFood : tree.wood)
                    + "/"
                    + (tree == null ? Config.mushroomFood : tree.maxWood)
                    + " food";
                if (workers > 0) {
                    return new Object[] { "hoe", "Harvest mushroom" + food, "act" };
                }
                return new Object[] { "food",
                    "Giant mushroom" + food + (team != null ? " · select workers to harvest it" : ""), null };
            }
            String wood = tree == null ? "" : " · " + tree.wood + "/" + tree.maxWood + " wood";
            if (workers > 0) {
                return new Object[] { "axe", "Chop tree" + wood, "act" };
            }
            return new Object[] { "tree", "Tree" + wood + (team != null ? " · select workers to chop it" : ""), null };
        }
        RtsState.BuildingTypeInfo type = gui.panels.state()
            .buildingType(b.type);
        if (type == null) {
            return null;
        }
        boolean mine = team != null && b.team.equals(team.id);
        if (fighters > 0 && gui.panels.state()
            .isEnemyTeam(b.team)) {
            return new Object[] { "sword",
                "Attack " + gui.tooltips.buildingName(b) + " · " + b.health + "/" + b.maxHealth, "attack" };
        }
        if (mine && workers > 0 && !b.complete) {
            return new Object[] { "axe",
                "Build " + type.name.toLowerCase() + " · " + (int) Math.floor(100 * b.built) + "% built", "act" };
        }
        if (mine && workers > 0 && type.workers > 0) {
            return new Object[] { RtsTooltips.toolFor(b.type),
                "Work at " + type.name.toLowerCase() + " (" + b.workers + " of " + type.workers + " workers)", "act" };
        }
        String text = gui.tooltips.buildingName(b);
        if (!b.complete) {
            text += " · building site, " + (int) Math.floor(100 * b.built) + "% built";
        } else if (!b.queue.isEmpty()) {
            text += " · training " + b.queue.size();
        } else if (b.research != null) {
            text += " · " + researchName(b.research).toLowerCase() + " " + (int) Math.floor(100 * b.researched) + "%";
        } else if (type.workers > 0) {
            text += " · " + b.workers + " working";
        }
        text += " · " + b.health + "/" + b.maxHealth;
        return new Object[] { b.complete ? b.type : new ItemStack(Blocks.fence), text, null };
    }

    /** What a building researches, by name: an upgrade, or going up a level. */
    String researchName(String research) {
        if ("level".equals(research)) {
            return "Going up a level";
        }
        RtsState.UpgradeInfo upgrade = gui.panels.state()
            .upgrade(research);
        return upgrade == null ? research : upgrade.name;
    }
}
