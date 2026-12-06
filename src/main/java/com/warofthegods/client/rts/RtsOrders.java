package com.warofthegods.client.rts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.MathHelper;

import com.google.gson.JsonObject;
import com.warofthegods.unit.ArrowRain;
import com.warofthegods.unit.Trees;

/**
 * Picking and ordering in the RTS view: what is under the mouse, selecting units and buildings, and the orders a
 * right click gives them.
 */
final class RtsOrders {

    final GuiRts gui;

    RtsOrders(GuiRts gui) {
        this.gui = gui;
    }

    // ---------------------------------------------------------------- picking

    /** The unit, player or mob drawn under a screen point, or null. */
    GuiRts.Hit entityAt(int px, int py) {
        GuiRts.Hit best = null;
        double bestDistance = Double.MAX_VALUE;
        List<Object[]> candidates = new ArrayList<>();
        for (RtsState.UnitInfo unit : gui.panels.state().units.values()) {
            candidates.add(new Object[] { "unit", unit });
        }
        for (RtsState.PlayerInfo player : gui.panels.state().players.values()) {
            // A commanding player, the viewer too, is where their body stands, so right-clicking your own body
            // has the selected units follow you.
            candidates.add(new Object[] { "player", player });
        }
        for (RtsState.MobInfo mob : gui.panels.state().mobs.values()) {
            candidates.add(new Object[] { "mob", mob });
        }
        double[] right = gui.panels.camera()
            .right();
        for (Object[] candidate : candidates) {
            RtsState.Thing thing = (RtsState.Thing) candidate[1];
            double[] at = gui.client.positionOf(thing, gui.partialTicks);
            // What moves in the fog is not drawn, so cannot be picked.
            if (!gui.client.fog.isVisible(at[0], at[2])) {
                continue;
            }
            double[] feet = project(at[0], at[1], at[2]);
            double[] head = project(at[0], at[1] + at[3], at[2]);
            // Half the width it is drawn at, measured across the screen.
            double halfWidth = Math.max(0.3, at[4]);
            double[] side = project(at[0] + right[0] * halfWidth, at[1], at[2] + right[2] * halfWidth);
            if (feet == null || head == null || side == null) {
                continue;
            }
            // Only on the figure as drawn, give or take a few pixels: zoomed out a few pixels span blocks.
            double reach = Math
                .max(GuiRts.PICK_MIN, Math.hypot(side[0] - feet[0], side[1] - feet[1]) + GuiRts.PICK_SLACK);
            double distance = distanceToSegment(px, py, feet, head);
            if (distance <= reach && distance < bestDistance) {
                bestDistance = distance;
                best = new GuiRts.Hit((String) candidate[0], thing, at);
            }
        }
        return best;
    }

    private static double distanceToSegment(double px, double py, double[] a, double[] b) {
        double dx = b[0] - a[0];
        double dy = b[1] - a[1];
        double length = dx * dx + dy * dy;
        double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((px - a[0]) * dx + (py - a[1]) * dy) / length));
        return Math.hypot(px - (a[0] + t * dx), py - (a[1] + t * dy));
    }

    /**
     * The ground under a screen point: where the ray from the camera through it first meets a solid block or water,
     * walking the blocks the client has, and past them the map's surface the server sent. Past that it meets sea
     * level. As {x, y, z}.
     */
    double[] groundUnder(int px, int py) {
        RtsCamera camera = gui.panels.camera();
        double[] ray = camera.ray(px, py, gui.mc.displayWidth, gui.mc.displayHeight);
        double ox = ray[0];
        double oy = ray[1];
        double oz = ray[2];
        double dx = ray[3];
        double dy = ray[4];
        double dz = ray[5];
        int x = MathHelper.floor_double(ox);
        int y = MathHelper.floor_double(oy);
        int z = MathHelper.floor_double(oz);
        int stepX = dx > 0 ? 1 : -1;
        int stepY = dy > 0 ? 1 : -1;
        int stepZ = dz > 0 ? 1 : -1;
        double tDeltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1 / dx);
        double tDeltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1 / dy);
        double tDeltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double tMaxX = dx == 0 ? Double.MAX_VALUE : ((dx > 0 ? x + 1 - ox : ox - x) * tDeltaX);
        double tMaxY = dy == 0 ? Double.MAX_VALUE : ((dy > 0 ? y + 1 - oy : oy - y) * tDeltaY);
        double tMaxZ = dz == 0 ? Double.MAX_VALUE : ((dz > 0 ? z + 1 - oz : oz - z) * tDeltaZ);
        double t = 0;
        double limit = Math.max(600, camera.distance * 4);
        while (t < limit) {
            if (y >= 0 && y < 256 && isGround(x, y, z)) {
                return new double[] { ox + dx * t, oy + dy * t, oz + dz * t };
            }
            if (y < 0 && dy < 0) {
                break;
            }
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                t = tMaxX;
                tMaxX += tDeltaX;
                x += stepX;
            } else if (tMaxY < tMaxZ) {
                t = tMaxY;
                tMaxY += tDeltaY;
                y += stepY;
            } else {
                t = tMaxZ;
                tMaxZ += tDeltaZ;
                z += stepZ;
            }
        }
        double sea = gui.panels.state().game == null ? 64 : gui.panels.state().game.seaLevel + 1;
        if (dy >= 0) {
            return null;
        }
        double tSea = (sea - oy) / dy;
        return new double[] { ox + dx * tSea, sea, oz + dz * tSea };
    }

    private boolean isGround(int x, int y, int z) {
        if (!gui.client.isLoaded(x, z)) {
            return y < gui.client.surfaceTop(x, z);
        }
        Block block = gui.mc.theWorld.getBlock(x, y, z);
        if (block.getMaterial() == Material.air) {
            return false;
        }
        Material material = block.getMaterial();
        return material.isSolid() || material.isLiquid();
    }

    RtsState.BuildingInfo buildingAt(int px, int py) {
        double[] ground = groundUnder(px, py);
        if (ground == null) {
            return null;
        }
        // A ray that hits a wall stops just outside the footprint; step a little further in.
        double[] ray = gui.panels.camera()
            .ray(px, py, gui.mc.displayWidth, gui.mc.displayHeight);
        RtsState.BuildingInfo building = gui.panels.state()
            .buildingAt(ground[0], ground[2]);
        if (building == null) {
            building = gui.panels.state()
                .buildingAt(ground[0] + ray[3] * 0.3, ground[2] + ray[5] * 0.3);
        }
        return building == null || seen(building) ? building : null;
    }

    /** Whether the viewer's team knows of the building: it stands where they have been, or it is their own. */
    boolean seen(RtsState.BuildingInfo b) {
        return !gui.panels.state()
            .isEnemyTeam(b.team) || gui.client.fog.isExplored(b.x, b.z, b.sizeX, b.sizeZ);
    }

    /** Whether the unit, player or mob is out of the fog. */
    boolean seen(RtsState.Thing thing, float partialTicks) {
        double[] at = gui.client.positionOf(thing, partialTicks);
        return gui.client.fog.isVisible(at[0], at[2]);
    }

    double[] project(double x, double y, double z) {
        return gui.panels.camera()
            .project(x, y, z, gui.mc.displayWidth, gui.mc.displayHeight);
    }

    // ---------------------------------------------------------------- selecting and ordering

    boolean isEnemy(GuiRts.Hit hit) {
        if ("mob".equals(hit.kind)) {
            return !((RtsState.MobInfo) hit.thing).carcass;
        }
        String team = hit.thing instanceof RtsState.UnitInfo ? ((RtsState.UnitInfo) hit.thing).team
            : ((RtsState.PlayerInfo) hit.thing).team;
        return gui.panels.state()
            .isEnemyTeam(team);
    }

    void click(int px, int py, int button, boolean shift) {
        RtsState.TeamInfo team = gui.panels.state()
            .myTeam();
        if (team == null) {
            return;
        }
        if (gui.client.placing != null) {
            if (button == 1) {
                gui.client.stopPlacing();
            } else if (button == 0) {
                gui.groups.place(px, py, shift);
            }
            return;
        }
        if (gui.client.lighting) {
            if (button == 1) {
                gui.client.stopLighting();
            } else if (button == 0) {
                pickLightCorner(px, py);
            }
            return;
        }
        if (gui.client.raining) {
            // Left click: one volley. Right click: a sustained rain, until they are given another order.
            if (button == 0 || button == 1) {
                arrowRain(px, py, button == 1);
            }
            return;
        }
        GuiRts.Hit hit = entityAt(px, py);
        if (gui.client.attackMoving && (button == 0 || button == 1)) {
            gui.client.attackMoving = false;
            attackMove(px, py, hit);
            return;
        }
        if (button == 1 && GuiScreen.isCtrlKeyDown() && bombard(px, py)) {
            return;
        }
        if (button == 1) {
            if (!gui.client.selected.isEmpty()) {
                order(px, py, hit);
            } else if (!gui.client.selectedBuildings.isEmpty() && !gui.groups.openEye(px, py, hit)) {
                gui.groups.setRally(px, py, hit);
            }
            return;
        }
        if (button != 0) {
            return;
        }
        if (hit != null && hit.thing instanceof RtsState.UnitInfo
            && gui.panels.state()
                .isMine((RtsState.UnitInfo) hit.thing)) {
            String id = hit.thing.id;
            long now = System.currentTimeMillis();
            if (id.equals(lastClickId) && now - lastClickTime < 400) {
                gui.groups.selectIn(0, 0, gui.mc.displayWidth, gui.mc.displayHeight, false);
            } else if (shift) {
                if (!gui.client.selected.remove(id)) {
                    gui.client.selected.add(id);
                }
            } else {
                gui.client.selected.clear();
                gui.client.selected.add(id);
            }
            lastClickId = id;
            lastClickTime = now;
            gui.client.changedSelection();
            return;
        }
        RtsState.BuildingInfo building = hit == null ? buildingAt(px, py) : null;
        if (building != null && building.team.equals(team.id)) {
            String key = "building " + building.id;
            long now = System.currentTimeMillis();
            if (key.equals(lastClickId) && now - lastClickTime < 400) {
                // A double click picks every building of that kind in view.
                gui.groups.selectBuildingsIn(0, 0, gui.mc.displayWidth, gui.mc.displayHeight, building);
            } else if (shift) {
                List<Integer> ids = new ArrayList<>(gui.client.selectedBuildings);
                if (!ids.remove((Integer) building.id)) {
                    ids.add(building.id);
                }
                gui.client.selectBuildings(ids, gui.client.selectedBuilding);
                gui.client.selected.clear();
                gui.client.changedSelection();
            } else {
                gui.client.selectBuilding(building.id);
            }
            lastClickId = key;
            lastClickTime = now;
        } else if (!shift && (!gui.client.selected.isEmpty() || gui.client.selectedBuilding != 0)) {
            gui.client.selected.clear();
            gui.client.selectBuildings(new ArrayList<>(), 0);
            gui.client.changedSelection();
        }
    }

    /** The first click picks one corner of the area to light; the second the other, and the workers go. */
    private void pickLightCorner(int px, int py) {
        double[] ground = groundUnder(px, py);
        if (ground == null) {
            return;
        }
        if (gui.client.lightCorner == null) {
            gui.client.lightCorner = ground;
            return;
        }
        double[] first = gui.client.lightCorner;
        gui.client.stopLighting();
        JsonObject body = RtsControlGroups.unitsBody(gui.client.selectedWorkers());
        body.addProperty("x1", first[0]);
        body.addProperty("z1", first[2]);
        body.addProperty("x2", ground[0]);
        body.addProperty("z2", ground[2]);
        gui.client.mark((first[0] + ground[0]) / 2, ground[1], (first[2] + ground[2]) / 2, false);
        gui.client.command("units.light", body, reply -> {
            int torches = reply.has("torches") ? reply.get("torches")
                .getAsInt() : 0;
            gui.client.showToast("Putting up " + torches + (torches == 1 ? " torch" : " torches"), false);
        });
    }

    /**
     * Sends the selected warriors and archers on an attack move to the ground clicked, fighting whatever enemies they
     * meet; an enemy clicked they attack straight away.
     */
    private void attackMove(int px, int py, GuiRts.Hit hit) {
        Set<String> fighters = gui.client.selectedFighters();
        if (fighters.isEmpty()) {
            return;
        }
        if (hit != null && isEnemy(hit)) {
            gui.client.mark(hit.position[0], hit.position[1], hit.position[2], true);
            JsonObject body = RtsControlGroups.unitsBody(fighters);
            body.addProperty("target", hit.thing.id);
            body.addProperty("queue", GuiScreen.isShiftKeyDown());
            gui.client.command("units.attack", body, null);
            return;
        }
        double[] ground = groundUnder(px, py);
        if (ground == null) {
            return;
        }
        gui.client.mark(ground[0], ground[1], ground[2], true);
        JsonObject body = RtsControlGroups.unitsBody(fighters);
        body.addProperty("x", ground[0]);
        body.addProperty("z", ground[2]);
        body.addProperty("formation", gui.client.formation);
        body.addProperty("attack", true);
        body.addProperty("queue", GuiScreen.isShiftKeyDown());
        gui.client.command("units.move", body, reply -> gui.client.showToast("Attack move", false));
    }

    void order(int px, int py, GuiRts.Hit hit) {
        RtsState.TeamInfo team = gui.panels.state()
            .myTeam();
        if (hit != null && hit.thing instanceof RtsState.PlayerInfo
            && team != null
            && team.id.equals(((RtsState.PlayerInfo) hit.thing).team)) {
            // Right-clicking a player of the team, such as yourself, has the units follow them in formation.
            String name = ((RtsState.PlayerInfo) hit.thing).name;
            gui.client.mark(hit.position[0], hit.position[1], hit.position[2], false);
            JsonObject body = RtsControlGroups.unitsBody(gui.client.selected);
            body.addProperty("target", hit.thing.id);
            body.addProperty("formation", gui.client.formation);
            gui.client.command("units.follow", body, reply -> gui.client.showToast("Following " + name, false));
            return;
        }
        if (hit != null && hit.thing instanceof RtsState.MobInfo
            && ((RtsState.MobInfo) hit.thing).carcass
            && !gui.client.selectedWorkers()
                .isEmpty()) {
            // Workers carve a carcass; anyone else just goes there.
            gui.client.mark(hit.position[0], hit.position[1], hit.position[2], false);
            JsonObject body = RtsControlGroups.unitsBody(gui.client.selectedWorkers());
            body.addProperty("target", hit.thing.id);
            gui.client.command("units.attack", body, null);
            return;
        }
        if (hit != null && isEnemy(hit)) {
            gui.client.mark(hit.position[0], hit.position[1], hit.position[2], true);
            JsonObject body = RtsControlGroups.unitsBody(gui.client.selected);
            body.addProperty("target", hit.thing.id);
            // Shift-clicking enemies one after another lines them up to attack in turn.
            body.addProperty("queue", GuiScreen.isShiftKeyDown());
            gui.client.command("units.attack", body, null);
            return;
        }
        if (hit == null
            && (orderBuild(px, py) || orderAttackBuilding(px, py) || orderMine(px, py) || orderChop(px, py))) {
            return;
        }
        double[] ground = groundUnder(px, py);
        if (ground == null) {
            return;
        }
        gui.client.mark(ground[0], ground[1], ground[2], false);
        JsonObject body = RtsControlGroups.unitsBody(gui.client.selected);
        body.addProperty("x", ground[0]);
        body.addProperty("z", ground[2]);
        body.addProperty("formation", gui.client.formation);
        // Shift-clicking ground one spot after another lays out waypoints to walk in turn, as for scouting.
        body.addProperty("queue", GuiScreen.isShiftKeyDown());
        gui.client.command("units.move", body, null);
    }

    private String lastClickId;

    private long lastClickTime;

    /**
     * Has the selected archers rain arrows on the ground clicked, if the team sees it and it is in their reach: once,
     * or sustained, each loosing again whenever ready until given another order or the team loses sight of the spot.
     * With shift held it keeps picking for the next ones.
     */
    private void arrowRain(int px, int py, boolean sustained) {
        double[] ground = groundUnder(px, py);
        if (ground == null) {
            return;
        }
        RtsState state = gui.panels.state();
        List<String> ready = new ArrayList<>();
        List<double[]> from = new ArrayList<>();
        for (String id : gui.client.selectedRainers()) {
            RtsState.UnitInfo unit = state.units.get(id);
            if (unit.rainCooldown <= 0) {
                ready.add(id);
                from.add(new double[] { unit.x, unit.z });
            }
        }
        if (ready.isEmpty()) {
            gui.client.showToast("Arrow rain is not ready again yet", true);
            return;
        }
        if (!gui.client.fog.isVisible(ground[0], ground[2])) {
            gui.client.showToast("Arrow rain only falls where you can see", true);
            return;
        }
        double[] center = ArrowRain.center(from.toArray(new double[0][]));
        if (Math.hypot(ground[0] - center[0], ground[2] - center[1]) > state.rainRange) {
            gui.client.showToast("Too far: arrow rain reaches " + (int) state.rainRange + " blocks", true);
            return;
        }
        gui.client.raining = GuiScreen.isShiftKeyDown();
        gui.client.mark(ground[0], ground[1], ground[2], true);
        JsonObject body = RtsControlGroups.unitsBody(ready);
        body.addProperty("x", ground[0]);
        body.addProperty("y", ground[1]);
        body.addProperty("z", ground[2]);
        body.addProperty("formation", gui.client.formation);
        body.addProperty("spread", gui.client.spread);
        body.addProperty("sustain", sustained);
        String done = (ready.size() == 1 ? "Forming up to rain arrows" : ready.size() + " forming up to rain arrows")
            + (sustained ? " until stopped" : "");
        gui.client.command("units.volley", body, reply -> gui.client.showToast(done, false));
    }

    /** Ctrl and right-click has the selected trebuchets throw a stone at the ground clicked, wherever it is. */
    private boolean bombard(int px, int py) {
        Set<String> trebuchets = gui.client.selectedTrebuchets();
        double[] ground = trebuchets.isEmpty() ? null : groundUnder(px, py);
        if (ground == null) {
            return false;
        }
        gui.client.mark(ground[0], ground[1], ground[2], true);
        JsonObject body = RtsControlGroups.unitsBody(trebuchets);
        body.addProperty("x", ground[0]);
        body.addProperty("y", ground[1]);
        body.addProperty("z", ground[2]);
        int count = trebuchets.size();
        gui.client.command(
            "units.bombard",
            body,
            reply -> gui.client.showToast(count == 1 ? "Throwing a stone there" : "Throwing stones there", false));
        return true;
    }

    /** Right-clicking an enemy building sends the selected soldiers to attack it. */
    private boolean orderAttackBuilding(int px, int py) {
        RtsState.BuildingInfo building = buildingAt(px, py);
        List<String> fighters = new ArrayList<>();
        for (String id : gui.client.selected) {
            RtsState.UnitInfo unit = gui.panels.state().units.get(id);
            if (unit != null && !unit.isWorker()) {
                fighters.add(id);
            }
        }
        if (building == null || fighters.isEmpty()
            || !gui.panels.state()
                .isEnemyTeam(building.team)) {
            return false;
        }
        gui.client.mark(building.x + building.sizeX / 2.0, building.y + 1, building.z + building.sizeZ / 2.0, true);
        JsonObject body = RtsControlGroups.unitsBody(fighters);
        body.addProperty("building", building.id);
        gui.client.command("units.attack", body, null);
        return true;
    }

    /**
     * Right-clicking one of the team's building sites, damaged buildings or farms sends the selected units that can
     * build it there: dark wizards to a stone circle, workers to the rest. Any others selected walk there.
     */
    private boolean orderBuild(int px, int py) {
        RtsState.BuildingInfo building = buildingAt(px, py);
        RtsState.TeamInfo team = gui.panels.state()
            .myTeam();
        RtsState.BuildingTypeInfo type = building == null ? null
            : gui.panels.state()
                .buildingType(building.type);
        if (building == null || team == null || !building.team.equals(team.id)) {
            return false;
        }
        boolean whole = building.complete && building.health >= building.maxHealth;
        boolean wizards = type != null && type.wizards;
        // A whole building needs no building or repair; only workers go to work a farm.
        Set<String> builders = new LinkedHashSet<>();
        if (!whole || (!wizards && type != null && type.workers > 0)) {
            for (String id : gui.client.selected) {
                RtsState.UnitInfo unit = gui.panels.state().units.get(id);
                if (unit != null && (wizards ? unit.isDarkWizard() : whole ? unit.isWorker() : unit.canBuild())) {
                    builders.add(id);
                }
            }
        }
        if (builders.isEmpty()) {
            return false;
        }
        double x = building.x + building.sizeX / 2.0;
        double z = building.z + building.sizeZ / 2.0;
        gui.client.mark(x, building.y + 1, z, false);
        JsonObject body = RtsControlGroups.unitsBody(builders);
        body.addProperty("building", building.id);
        body.addProperty("queue", GuiScreen.isShiftKeyDown());
        gui.client.command("units.build", body, null);
        Set<String> others = new LinkedHashSet<>(gui.client.selected);
        others.removeAll(builders);
        if (!others.isEmpty()) {
            JsonObject move = RtsControlGroups.unitsBody(others);
            move.addProperty("x", x);
            move.addProperty("z", z);
            move.addProperty("formation", gui.client.formation);
            move.addProperty("queue", GuiScreen.isShiftKeyDown());
            gui.client.command("units.move", move, null);
        }
        return true;
    }

    /** Right-clicking a gold mine sends the selected workers to mine it. */
    private boolean orderMine(int px, int py) {
        RtsState.FeatureInfo mine = mineUnder(px, py);
        Set<String> workers = gui.client.selectedWorkers();
        if (mine == null || workers.isEmpty()) {
            return false;
        }
        double x = mine.x + mine.sizeX / 2.0;
        double z = mine.z + mine.sizeZ / 2.0;
        gui.client.mark(x, mine.y + 1, z, false);
        JsonObject body = RtsControlGroups.unitsBody(workers);
        body.addProperty("x", x);
        body.addProperty("y", mine.y);
        body.addProperty("z", z);
        gui.client.command("units.gather", body, null);
        return true;
    }

    /** The gold mine under a screen point, or null. */
    RtsState.FeatureInfo mineUnder(int px, int py) {
        double[] ground = groundUnder(px, py);
        return ground == null ? null
            : gui.panels.state()
                .mineAt(ground[0], ground[2]);
    }

    /** Right-clicking a tree sends the selected workers to chop it. */
    private boolean orderChop(int px, int py) {
        int[] tree = treeUnder(px, py);
        Set<String> workers = gui.client.selectedWorkers();
        if (tree == null || workers.isEmpty()) {
            return false;
        }
        gui.client.mark(tree[0] + 0.5, tree[1] + 0.5, tree[2] + 0.5, false);
        JsonObject body = RtsControlGroups.unitsBody(workers);
        body.addProperty("x", tree[0] + 0.5);
        body.addProperty("y", tree[1]);
        body.addProperty("z", tree[2] + 0.5);
        gui.client.command("units.gather", body, null);
        return true;
    }

    /** The log or leaves under a screen point, off any building, as x, y, z; null if it is no tree. */
    int[] treeUnder(int px, int py) {
        double[] ground = groundUnder(px, py);
        if (ground == null) {
            return null;
        }
        double[] ray = gui.panels.camera()
            .ray(px, py, gui.mc.displayWidth, gui.mc.displayHeight);
        int x = MathHelper.floor_double(ground[0] + ray[3] * 0.05);
        int y = MathHelper.floor_double(ground[1] + ray[4] * 0.05);
        int z = MathHelper.floor_double(ground[2] + ray[5] * 0.05);
        if (gui.panels.state()
            .buildingAt(x + 0.5, z + 0.5) != null) {
            return null;
        }
        // The ground under the pointer may have a mushroom on it, which the pick passes through.
        if (Trees.isMushroom(gui.mc.theWorld.getBlock(x, y + 1, z))) {
            y++;
        }
        long key = ((long) x << 36) ^ ((long) (y & 0xFF) << 28) ^ (z & 0xFFFFFFFL);
        if (key != treeKey || gui.mc.theWorld.getTotalWorldTime() - treeTime > 20) {
            // Only logs and leaves that grew on a tree; those of buildings, walls and ruins are no tree's.
            treeKey = key;
            treeTime = gui.mc.theWorld.getTotalWorldTime();
            treeFound = Trees.treeOf(gui.mc.theWorld, x, y, z) != null;
        }
        return treeFound ? new int[] { x, y, z } : null;
    }

    /**
     * The block treeUnder looked at last, when, and whether it was part of a tree, as working that out takes a while.
     */
    private long treeKey = Long.MIN_VALUE;

    private long treeTime;

    private boolean treeFound;

    /** The tracked tree nearest a block of a tree, within a few blocks across; null if none is tracked. */
    RtsState.TreeInfo trackedTreeNear(int[] block) {
        RtsState.TreeInfo best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (RtsState.TreeInfo tree : gui.panels.state().trees) {
            int dx = tree.x - block[0];
            int dz = tree.z - block[2];
            int distance = dx * dx + dz * dz;
            if (distance <= 9 && block[1] >= tree.y - 1 && block[1] <= tree.top + 4 && distance < bestDistance) {
                best = tree;
                bestDistance = distance;
            }
        }
        return best;
    }
}
