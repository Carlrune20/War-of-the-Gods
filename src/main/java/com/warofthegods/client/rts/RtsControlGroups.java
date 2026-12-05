package com.warofthegods.client.rts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.util.MathHelper;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Control groups and rally points in the RTS view: groups kept on the number keys, and where a building sends the
 * units it trains.
 */
final class RtsControlGroups {

    final GuiRts gui;

    RtsControlGroups(GuiRts gui) {
        this.gui = gui;
    }

    // ---------------------------------------------------------------- control groups and rally points

    void setGroup(int number, boolean add) {
        if (gui.client.selected.isEmpty() && gui.client.selectedBuildings.isEmpty()) {
            return;
        }
        RtsClient.Group group = gui.client.groups.computeIfAbsent(number, n -> new RtsClient.Group());
        if (!add) {
            group.units.clear();
            group.buildings.clear();
        }
        group.units.addAll(gui.client.selected);
        group.buildings.addAll(gui.client.selectedBuildings);
        gui.client.showToast((add ? "Added to group " : "Made group ") + number, false);
    }

    void recallGroup(int number) {
        RtsClient.Group group = gui.client.groups.get(number);
        if (group == null || group.isEmpty()) {
            return;
        }
        if (gui.client.selected.equals(group.units) && gui.client.selectedBuildings.equals(group.buildings)) {
            focusGroup(group);
            return;
        }
        gui.client.selected.clear();
        gui.client.selected.addAll(group.units);
        gui.client.selectBuildings(new ArrayList<>(group.buildings), 0);
        if (!group.units.isEmpty()) {
            gui.client.changedSelection();
        }
    }

    private void focusGroup(RtsClient.Group group) {
        double x = 0;
        double z = 0;
        int count = 0;
        for (String id : group.units) {
            RtsState.UnitInfo unit = gui.panels.state().units.get(id);
            if (unit != null) {
                x += unit.x;
                z += unit.z;
                count++;
            }
        }
        for (int id : group.buildings) {
            RtsState.BuildingInfo building = gui.panels.state().buildings.get(id);
            if (building != null) {
                x += building.x + building.sizeX / 2.0;
                z += building.z + building.sizeZ / 2.0;
                count++;
            }
        }
        if (count > 0) {
            gui.client.focusOn(x / count, z / count);
        }
    }

    /** The selected buildings that train units. */
    List<RtsState.BuildingInfo> selectedTrainers() {
        List<RtsState.BuildingInfo> trainers = new ArrayList<>();
        for (RtsState.BuildingInfo building : gui.client.selectedBuildingList()) {
            RtsState.BuildingTypeInfo type = gui.panels.state()
                .buildingType(building.type);
            if (type != null && !type.trains.isEmpty()) {
                trainers.add(building);
            }
        }
        return trainers;
    }

    static JsonObject buildingsBody(List<RtsState.BuildingInfo> buildings) {
        JsonArray ids = new JsonArray();
        for (RtsState.BuildingInfo building : buildings) {
            ids.add(new JsonPrimitive(building.id));
        }
        JsonObject body = new JsonObject();
        body.add("buildings", ids);
        return body;
    }

    /** A selected finished observatory of a team that has Armadyl's eye, or null. */
    private RtsState.BuildingInfo eyeObservatory() {
        RtsState.TeamInfo team = gui.panels.state()
            .myTeam();
        if (team == null || !team.upgrades.contains("armadyls_eye")) {
            return null;
        }
        for (RtsState.BuildingInfo building : gui.client.selectedBuildingList()) {
            if ("observatory".equals(building.type) && building.complete && team.id.equals(building.team)) {
                return building;
            }
        }
        return null;
    }

    /** Right-click with an observatory selected, once the team has Armadyl's eye: it looks there. */
    boolean openEye(int px, int py, GuiRts.Hit hit) {
        RtsState.BuildingInfo observatory = eyeObservatory();
        if (observatory == null) {
            return false;
        }
        double[] ground = hit != null ? hit.position : gui.orders.groundUnder(px, py);
        if (ground == null) {
            return true;
        }
        gui.client.mark(ground[0], ground[1], ground[2], false);
        JsonObject body = new JsonObject();
        body.addProperty("building", observatory.id);
        body.addProperty("x", ground[0]);
        body.addProperty("z", ground[2]);
        gui.client.command("buildings.eye", body, reply -> gui.client.showToast("Armadyl's eye opens", false));
        return true;
    }

    /** Right-click with buildings selected: their new units go there, or join the control group of the unit. */
    void setRally(int px, int py, GuiRts.Hit hit) {
        List<RtsState.BuildingInfo> trainers = selectedTrainers();
        if (trainers.isEmpty()) {
            return;
        }
        Integer number = hit != null && hit.thing instanceof RtsState.UnitInfo
            && gui.panels.state()
                .isMine((RtsState.UnitInfo) hit.thing) ? gui.client.groupOf(hit.thing.id) : null;
        if (number != null) {
            for (RtsState.BuildingInfo building : trainers) {
                gui.client.rallyGroups.put(building.id, number);
            }
            gui.client.command("buildings.rally", buildingsBody(trainers), null);
            gui.client.showToast("New units join group " + number, false);
            return;
        }
        double[] ground = hit != null ? hit.position : gui.orders.groundUnder(px, py);
        if (ground == null) {
            return;
        }
        for (RtsState.BuildingInfo building : trainers) {
            gui.client.rallyGroups.remove(building.id);
        }
        gui.client.mark(ground[0], ground[1], ground[2], false);
        JsonObject body = buildingsBody(trainers);
        body.addProperty("x", ground[0]);
        body.addProperty("z", ground[2]);
        gui.client.command("buildings.rally", body, reply -> gui.client.showToast("Rally point set", false));
    }

    static JsonObject unitsBody(Iterable<String> ids) {
        JsonArray units = new JsonArray();
        for (String id : ids) {
            units.add(new JsonPrimitive(id));
        }
        JsonObject body = new JsonObject();
        body.add("units", units);
        return body;
    }

    /** Selects the viewer's units drawn inside a screen rectangle; adds to the selection if asked. */
    void selectIn(int x0, int y0, int x1, int y1, boolean add) {
        int left = Math.min(x0, x1);
        int right = Math.max(x0, x1);
        int top = Math.min(y0, y1);
        int bottom = Math.max(y0, y1);
        if (!add) {
            gui.client.selected.clear();
        }
        for (RtsState.UnitInfo unit : gui.panels.state().units.values()) {
            if (!gui.panels.state()
                .isMine(unit)) {
                continue;
            }
            double[] at = gui.client.positionOf(unit, 1);
            double[] p = gui.orders.project(at[0], at[1] + at[3] / 2, at[2]);
            if (p != null && p[0] >= left && p[0] <= right && p[1] >= top && p[1] <= bottom) {
                gui.client.selected.add(unit.id);
            }
        }
        // With no units in it, the box picks the viewer's buildings in it instead.
        if (gui.client.selected.isEmpty() && selectBuildingsIn(left, top, right, bottom, null)) {
            return;
        }
        gui.client.changedSelection();
    }

    /**
     * Selects the viewer's buildings drawn inside a screen rectangle, only those of like's kind if like is given,
     * like itself among them. Returns whether it found any.
     */
    boolean selectBuildingsIn(int left, int top, int right, int bottom, RtsState.BuildingInfo like) {
        RtsState.TeamInfo team = gui.panels.state()
            .myTeam();
        if (team == null) {
            return false;
        }
        List<Integer> ids = new ArrayList<>();
        if (like != null) {
            ids.add(like.id);
        }
        for (RtsState.BuildingInfo b : gui.panels.state().buildings.values()) {
            if (!b.team.equals(team.id) || ids.contains(b.id)
                || like != null && (!like.type.equals(b.type) || !b.complete)) {
                continue;
            }
            double[] p = gui.orders.project(b.x + b.sizeX / 2.0, b.y + 1, b.z + b.sizeZ / 2.0);
            if (p != null && p[0] >= left && p[0] <= right && p[1] >= top && p[1] <= bottom) {
                ids.add(b.id);
            }
        }
        if (ids.isEmpty()) {
            return false;
        }
        gui.client.selectBuildings(ids, like != null ? like.id : gui.client.selectedBuilding);
        gui.client.selected.clear();
        return true;
    }

    /** The viewer's workers with nothing to do, by number. */
    List<RtsState.UnitInfo> idleWorkers() {
        List<RtsState.UnitInfo> idle = new ArrayList<>();
        for (RtsState.UnitInfo unit : gui.panels.state().units.values()) {
            if (gui.panels.state()
                .isMine(unit) && unit.isWorker() && "idle".equals(gui.tooltips.doingText(unit))) {
                idle.add(unit);
            }
        }
        idle.sort((a, b) -> Integer.compare(a.number, b.number));
        return idle;
    }

    /** Selects and goes to the next idle worker, or with all every idle worker. */
    void selectIdleWorkers(boolean all) {
        List<RtsState.UnitInfo> idle = idleWorkers();
        if (idle.isEmpty()) {
            return;
        }
        RtsState.UnitInfo next = idle.get(0);
        for (RtsState.UnitInfo unit : idle) {
            if (unit.number > lastIdle) {
                next = unit;
                break;
            }
        }
        gui.client.selected.clear();
        if (all) {
            for (RtsState.UnitInfo unit : idle) {
                gui.client.selected.add(unit.id);
            }
        } else {
            gui.client.selected.add(next.id);
        }
        lastIdle = next.number;
        gui.client.focusOn(next.x, next.z);
        gui.client.changedSelection();
    }

    /** Number of the idle worker the idle button last went to. */
    private int lastIdle;

    /**
     * Queues count units of a kind over the buildings, each going to whichever has the shortest queue then, and
     * says how many it queued.
     */
    void trainSpread(List<RtsState.BuildingInfo> buildings, String kindId, String kindName, int count) {
        Map<Integer, Integer> queued = new LinkedHashMap<>();
        for (RtsState.BuildingInfo b : buildings) {
            queued.put(b.id, b.queue.size());
        }
        Map<Integer, Integer> plan = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            Integer best = null;
            for (Map.Entry<Integer, Integer> entry : queued.entrySet()) {
                if (entry.getValue() < 10 && (best == null || entry.getValue() < queued.get(best))) {
                    best = entry.getKey();
                }
            }
            if (best == null) {
                break;
            }
            queued.put(best, queued.get(best) + 1);
            plan.merge(best, 1, Integer::sum);
        }
        int[] total = { 0 };
        for (Map.Entry<Integer, Integer> entry : plan.entrySet()) {
            JsonObject body = new JsonObject();
            body.addProperty("building", entry.getKey());
            body.addProperty("unit", kindId);
            body.addProperty("count", entry.getValue());
            int places = plan.size();
            gui.client.command("buildings.train", body, reply -> {
                total[0] += reply.has("count") ? reply.get("count")
                    .getAsInt() : 1;
                gui.client.showToast(
                    (total[0] == 1 ? "Training a " + kindName : "Training " + total[0] + " " + kindName + "s")
                        + (places > 1 ? " at " + places + " buildings" : ""),
                    false);
            });
        }
    }

    void movePlacing(int px, int py) {
        if (gui.panels.overPanel(gui.panels.guiX(px), gui.panels.guiY(py))) {
            return;
        }
        double[] ground = gui.orders.groundUnder(px, py);
        if (ground != null) {
            gui.client.placing.cx = MathHelper.floor_double(ground[0]);
            gui.client.placing.cz = MathHelper.floor_double(ground[2]);
        }
    }

    void place(int px, int py, boolean keep) {
        movePlacing(px, py);
        if (RtsClient.isLine(gui.client.placing.type)) {
            placeWall(keep);
            return;
        }
        RtsClient.Footprint spot = gui.client.footprint();
        if (spot == null) {
            return;
        }
        if (!spot.ok) {
            gui.client.showToast(
                "town_hall".equals(gui.client.placing.type) ? "A town center can only go on a settlement"
                    : "quarry".equals(gui.client.placing.type) ? "A quarry can only go on a mined out gold mine"
                        : "It does not fit there",
                true);
            return;
        }
        Set<String> workers = gui.client.selectedBuilders();
        if (workers.isEmpty()) {
            gui.client.showToast("Select a worker to build with", true);
            gui.client.stopPlacing();
            return;
        }
        RtsClient.Placing placing = gui.client.placing;
        if (!keep) {
            gui.client.stopPlacing();
        }
        JsonObject body = unitsBody(workers);
        body.addProperty("building", placing.type);
        body.addProperty("x", placing.cx);
        body.addProperty("z", placing.cz);
        body.addProperty("rotation", placing.rotation);
        // Shift lays out more sites, which the workers build one after another.
        body.addProperty("queue", keep);
        RtsState.BuildingTypeInfo type = gui.panels.state()
            .buildingType(placing.type);
        gui.client.command("buildings.place", body, reply -> gui.client.showToast(type.name + " site laid out", false));
    }

    /**
     * A click while laying out a wall or bridge: the first sets where it starts, the second where it ends, and sends
     * it. With shift the next one starts where gui one ended.
     */
    void placeWall(boolean keep) {
        RtsClient.Placing placing = gui.client.placing;
        if (placing.start == null) {
            placing.start = new int[] { placing.cx, placing.cz };
            return;
        }
        RtsClient.WallSpot spot = gui.client.wallSpot();
        if (spot == null) {
            return;
        }
        boolean bridge = RtsClient.BRIDGE.equals(placing.type);
        if (!spot.ok) {
            gui.client.showToast(!bridge ? "The wall does not fit there" : "The bridge does not fit there", true);
            return;
        }
        Set<String> workers = gui.client.selectedConstructors();
        if (workers.isEmpty()) {
            gui.client.showToast("Select a worker to build with", true);
            gui.client.stopPlacing();
            return;
        }
        JsonObject body = unitsBody(workers);
        body.addProperty("x1", placing.start[0]);
        body.addProperty("z1", placing.start[1]);
        body.addProperty("x2", placing.cx);
        body.addProperty("z2", placing.cz);
        body.addProperty("queue", keep);
        if (keep) {
            placing.start = new int[] { placing.cx, placing.cz };
        } else {
            gui.client.stopPlacing();
        }
        gui.client.command(
            bridge ? "buildings.bridge" : "buildings.wall",
            body,
            reply -> gui.client.showToast(
                (bridge ? "Bridge of " : "Wall of ") + (reply.has("pieces") ? reply.get("pieces")
                    .getAsInt() : spot.pieces.size()) + (bridge ? " blocks laid out" : " pieces laid out"),
                false));
    }

    /** What a wall of so many pieces costs: a segment's cost for each, as the server charges. */
    static Map<String, Long> wallCost(RtsState.BuildingTypeInfo type, int pieces) {
        Map<String, Long> cost = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : type.cost.entrySet()) {
            cost.put(entry.getKey(), entry.getValue() * pieces);
        }
        return cost;
    }
}
