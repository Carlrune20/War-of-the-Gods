package com.warofthegods.client.rts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import com.google.gson.JsonObject;

/**
 * Drawing the RTS view's panels: the resource bar, the selection, the command card, the minimap frame and the
 * markers over the world.
 */
final class RtsPanels {

    final GuiRts gui;

    RtsPanels(GuiRts gui) {
        this.gui = gui;
    }

    int mouseX = -1;

    int mouseY = -1;

    /** Names and bars over buildings, and health bars over hurt or selected units and hurt mobs. */
    void drawLabels(float partialTicks) {
        RtsState state = state();
        for (RtsState.BuildingInfo b : state.buildings.values()) {
            RtsState.BuildingTypeInfo type = state.buildingType(b.type);
            RtsState.TeamInfo team = state.teamsById.get(b.team);
            boolean hurt = b.complete && b.health < b.maxHealth;
            // F1 hides buildings' names and bars, as it hides their outlines.
            if (type == null || team == null
                || gui.mc.gameSettings.hideGUI
                || !gui.orders.seen(b)
                || (!"town_hall".equals(b.type) && !gui.client.selectedBuildings.contains(b.id)
                    && b.complete
                    && b.queue.isEmpty()
                    && b.research == null
                    && !hurt)) {
                continue;
            }
            int top = b.y + RtsState.tallest(RtsState.turnedShape(type, b.rotation)) + 1;
            double[] p = gui.orders.project(b.x + b.sizeX / 2.0, top, b.z + b.sizeZ / 2.0);
            if (p == null) {
                continue;
            }
            int x = guiX(p[0]);
            int y = guiY(p[1]);
            String text = team.name + " "
                + type.name.toLowerCase()
                + (b.complete ? b.level > 1 ? " " + roman(b.level) : "" : " (site)");
            gui.font()
                .drawStringWithShadow(
                    text,
                    x - gui.font()
                        .getStringWidth(text) / 2,
                    y - 12,
                    team.color);
            int row = 0;
            if (!b.complete) {
                bar(x, y + row++ * 5, 40, b.built, GuiRts.AMBER);
            } else if (!b.queue.isEmpty()) {
                bar(x, y + row++ * 5, 40, b.progress, GuiRts.GREEN);
            }
            if (b.research != null) {
                bar(x, y + row++ * 5, 40, b.researched, 0xFF6FA8FF);
            }
            if (hurt) {
                bar(x, y + row * 5, 40, b.health / (double) b.maxHealth, 0xFF000000 | team.color);
            }
        }
        for (RtsState.TreeInfo tree : state.trees) {
            if (tree.wood >= tree.maxWood) {
                continue;
            }
            double[] p = gui.orders.project(tree.x + 0.5, tree.top + 2, tree.z + 0.5);
            if (p != null) {
                bar(guiX(p[0]), guiY(p[1]), 20, tree.wood / (double) Math.max(1, tree.maxWood), 0xFFC8963C);
            }
        }
        // Units too far off for Minecraft to draw show as dots in their team's colour.
        for (RtsState.UnitInfo unit : state.units.values()) {
            if (gui.client.isDrawn(unit) || !gui.orders.seen(unit, partialTicks)) {
                continue;
            }
            double[] p = gui.orders.project(unit.x, unit.y + 0.5, unit.z);
            if (p != null) {
                int x = guiX(p[0]);
                int y = guiY(p[1]);
                Gui.drawRect(x - 2, y - 2, x + 2, y + 2, 0xC0000000);
                Gui.drawRect(
                    x - 1,
                    y - 1,
                    x + 1,
                    y + 1,
                    gui.client.selected.contains(unit.id) ? 0xFF73FF80 : teamColor(unit.team));
            }
        }
        for (RtsState.UnitInfo unit : state.units.values()) {
            boolean selected = gui.client.selected.contains(unit.id);
            if (!selected && unit.health >= unit.maxHealth || !gui.orders.seen(unit, partialTicks)) {
                continue;
            }
            double[] at = gui.client.positionOf(unit, partialTicks);
            double[] p = gui.orders.project(at[0], at[1] + at[3] + 0.4, at[2]);
            if (p != null) {
                bar(guiX(p[0]), guiY(p[1]), 16, unit.health / Math.max(1, unit.maxHealth), teamColor(unit.team));
            }
        }
        for (RtsState.MobInfo mob : state.mobs.values()) {
            if (mob.health >= mob.maxHealth || !gui.orders.seen(mob, partialTicks)) {
                continue;
            }
            double[] at = gui.client.positionOf(mob, partialTicks);
            double[] p = gui.orders.project(at[0], at[1] + at[3] + 0.4, at[2]);
            if (p != null) {
                bar(guiX(p[0]), guiY(p[1]), 14, mob.health / Math.max(1, mob.maxHealth), GuiRts.RED);
            }
        }
        for (RtsState.PlayerInfo player : state.players.values()) {
            if (!gui.orders.seen(player, partialTicks)) {
                continue;
            }
            double[] at = gui.client.positionOf(player, partialTicks);
            double[] p = gui.orders.project(at[0], at[1] + 2.2, at[2]);
            // Anyone hurt shows it, the viewer's own body too; commanders' bodies carry their own names.
            if (p != null && player.health < player.maxHealth) {
                bar(
                    guiX(p[0]),
                    guiY(p[1]) + 2,
                    16,
                    player.health / Math.max(1, player.maxHealth),
                    teamColor(player.team));
            }
            if (player.commanding || player.id.equals(state.me)) {
                continue;
            }
            if (p != null) {
                gui.font()
                    .drawStringWithShadow(
                        player.name,
                        guiX(p[0]) - gui.font()
                            .getStringWidth(player.name) / 2,
                        guiY(p[1]) - 8,
                        0xFFFFFF);
            }
        }
    }

    void drawOutline(int x0, int y0, int x1, int y1, int color) {
        Gui.drawRect(x0, y0, x1, y0 + 1, color);
        Gui.drawRect(x0, y1 - 1, x1, y1, color);
        Gui.drawRect(x0, y0, x0 + 1, y1, color);
        Gui.drawRect(x1 - 1, y0, x1, y1, color);
    }

    /** The area workers are about to light, from its first corner to the ground under the mouse. */
    void drawLightArea() {
        if (!gui.client.lighting || gui.client.lightCorner == null) {
            return;
        }
        double[] other = gui.orders.groundUnder(mouseX, mouseY);
        if (other == null) {
            return;
        }
        double[] a = gui.client.lightCorner;
        double x0 = Math.floor(Math.min(a[0], other[0]));
        double x1 = Math.floor(Math.max(a[0], other[0])) + 1;
        double z0 = Math.floor(Math.min(a[2], other[2]));
        double z1 = Math.floor(Math.max(a[2], other[2])) + 1;
        double y = Math.max(a[1], other[1]) + 0.05;
        double[][] corners = { { x0, z0 }, { x1, z0 }, { x1, z1 }, { x0, z1 } };
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glColor4f(1F, 0.85F, 0.3F, 0.9F);
        GL11.glLineWidth(2F);
        net.minecraft.client.renderer.Tessellator tessellator = net.minecraft.client.renderer.Tessellator.instance;
        tessellator.startDrawing(GL11.GL_LINE_LOOP);
        for (double[] corner : corners) {
            double[] p = gui.orders.project(corner[0], y, corner[1]);
            if (p == null) {
                tessellator.draw();
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glColor4f(1, 1, 1, 1);
                return;
            }
            tessellator.addVertex(guiX(p[0]), guiY(p[1]), 0);
        }
        tessellator.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1, 1, 1, 1);
        String size = (int) (x1 - x0) + " × " + (int) (z1 - z0);
        gui.font()
            .drawStringWithShadow(size, guiX(mouseX) + 12, guiY(mouseY) - 12, 0xFFE9A8);
    }

    /**
     * Across the top: who won once the game is over, otherwise how long each team that lost its last town center has
     * left to raise a new one.
     */
    void drawBanner() {
        RtsState state = state();
        List<String> lines = new ArrayList<>();
        if (state.winners != null) {
            List<String> names = new ArrayList<>();
            for (String id : state.winners) {
                RtsState.TeamInfo team = state.teamsById.get(id);
                names.add(team == null ? id : team.name);
            }
            lines.add(
                names.isEmpty() ? "Game over: nobody won"
                    : "Game over: " + String.join(" and ", names) + (names.size() == 1 ? " wins!" : " win!"));
        } else {
            for (RtsState.TeamInfo team : state.teams) {
                if (team.countdown >= 0) {
                    lines.add(
                        team.name + " lost its last town center: "
                            + team.countdown / 60
                            + ":"
                            + String.format("%02d", team.countdown % 60)
                            + " to raise a new one");
                }
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int w = gui.font()
                .getStringWidth(line) + 16;
            int x = (gui.width - w) / 2;
            int y = 6 + i * 16;
            Gui.drawRect(x, y, x + w, y + 14, 0xD0401008);
            gui.font()
                .drawStringWithShadow(line, x + 8, y + 3, 0xFFD27A);
        }
    }

    void drawTeamPanel() {
        RtsState state = state();
        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        // Where on the resources line each resource's icon goes, left blank in the text.
        int resourceLine = -1;
        List<Integer> iconAt = new ArrayList<>();
        RtsState.TeamInfo team = state.myTeam();
        if (state.game == null) {
            lines.add("No game is running");
            colors.add(0xFFFFFF);
        } else if (team == null) {
            lines.add("Watching: join a team to command" + (state.elapsed >= 0 ? " · " + clock(state.elapsed) : ""));
            colors.add(0xFFFFFF);
        } else {
            lines.add(
                "Team " + team.name
                    + " · "
                    + ageName(team.age)
                    + (state.elapsed >= 0 ? " · " + clock(state.elapsed) : ""));
            colors.add(team.color);
            if (team.ai != null) {
                lines.add(
                    "economy".equals(team.ai) ? "The computer runs your workers; your orders come first (B to change)"
                        : "The computer plays alongside you; your orders come first (B to change)");
                colors.add(0x9ACBFF);
            }
            if (team.defeated) {
                lines.add("Your team has been defeated");
                colors.add(0xFF6A5A);
            }
            StringBuilder resources = new StringBuilder();
            for (String resource : RtsState.RESOURCES) {
                Long amount = team.resources.get(resource);
                if (resources.length() > 0) {
                    resources.append("    ");
                }
                iconAt.add(
                    gui.font()
                        .getStringWidth(resources.toString()));
                resources.append("   ")
                    .append(amount == null ? 0 : amount);
                // Favor is granted by the gods, not gathered, so it shows no workers.
                if (!"favor".equals(resource)) {
                    resources.append(" (")
                        .append(state.gatherers(resource))
                        .append(')');
                }
            }
            resourceLine = lines.size();
            lines.add(resources.toString());
            colors.add(0xFFE9A8);
            lines.add(
                "Units " + team.units
                    + " of "
                    + team.population
                    + (team.population < state.game.unitsPerTeam ? " · build houses for more" : ""));
            colors.add(0xC8C8C8);
        }
        // The body left standing can be attacked while commanding.
        if (gui.mc.thePlayer != null && state.game != null) {
            float health = gui.mc.thePlayer.getHealth();
            float max = gui.mc.thePlayer.getMaxHealth();
            lines.add(String.format("Your health %.0f of %.0f", Math.ceil(health), max));
            colors.add(health >= max ? 0xC8C8C8 : health > max / 2 ? 0xFFE9A8 : 0xFF6A5A);
        }
        int w = 0;
        for (String line : lines) {
            w = Math.max(
                w,
                gui.font()
                    .getStringWidth(line));
        }
        Gui.drawRect(4, 4, 4 + w + 8, 4 + lines.size() * 11 + 5, GuiRts.PANEL);
        for (int i = 0; i < lines.size(); i++) {
            gui.font()
                .drawStringWithShadow(lines.get(i), 8, 8 + i * 11, colors.get(i));
        }
        for (int i = 0; i < iconAt.size(); i++) {
            drawIcon(RtsState.RESOURCES[i], 8 + iconAt.get(i), 7 + resourceLine * 11, 9);
        }
    }

    /**
     * The bar along the bottom, as on the web map. Its upper row changes with what is going on: placing a building,
     * a building selected, workers selected, or nothing in particular; the lower row tells what is selected.
     */
    void drawBar() {
        RtsState state = state();
        RtsState.TeamInfo team = state.myTeam();
        if (team == null || state.game == null) {
            List<GuiRts.Widget> row = new ArrayList<>();
            row.add(button("Leave (V)", "Back to playing in person", shift -> gui.client.leave(), true));
            barTop = layoutRows(row, gui.height - 22);
            return;
        }
        List<GuiRts.Widget> actions = new ArrayList<>();
        RtsState.BuildingInfo building = state.buildings.get(gui.client.selectedBuilding);
        if (gui.client.placing != null) {
            RtsState.BuildingTypeInfo type = state.buildingType(gui.client.placing.type);
            if (RtsClient.BRIDGE.equals(gui.client.placing.type)) {
                RtsClient.WallSpot bridge = gui.client.wallSpot();
                int pieces = bridge == null ? 0 : bridge.pieces.size();
                actions.add(
                    label(
                        gui.client.placing.start == null ? "Bridge: click the bank it starts from"
                            : "Bridge: click the far bank; " + pieces
                                + (pieces == 1 ? " block, " : " blocks, ")
                                + RtsState.costText(RtsControlGroups.wallCost(type, pieces))
                                + "; shift to go on",
                        0xC8C8C8));
                actions.add(button("Cancel", "Esc or right-click", shift -> gui.client.stopPlacing(), true));
            } else if (RtsClient.isWall(gui.client.placing.type)) {
                RtsClient.WallSpot wall = gui.client.wallSpot();
                int pieces = wall == null ? 0 : wall.pieces.size();
                actions.add(
                    label(
                        gui.client.placing.start == null ? "Wall: click where it starts, or on one of your towers"
                            : "Wall: click where it ends; " + pieces
                                + (pieces == 1 ? " piece, " : " pieces, ")
                                + RtsState.costText(RtsControlGroups.wallCost(type, pieces))
                                + "; shift to go on",
                        0xC8C8C8));
                actions.add(button("Cancel", "Esc or right-click", shift -> gui.client.stopPlacing(), true));
            } else {
                actions.add(label("Place " + type.name.toLowerCase() + ": click to place, R to rotate", 0xC8C8C8));
                actions.add(
                    button(
                        "Rotate",
                        "Turn it a quarter round (R)",
                        shift -> { gui.client.placing.rotation = (gui.client.placing.rotation + 1) % 4; },
                        true));
                actions.add(button("Cancel", "Esc or right-click", shift -> gui.client.stopPlacing(), true));
            }
        } else if (gui.client.lighting) {
            actions.add(
                label(
                    gui.client.lightCorner == null ? "Torches: click one corner of the area to light"
                        : "Torches: now click the opposite corner",
                    0xC8C8C8));
            actions.add(button("Cancel", "Esc or right-click", shift -> gui.client.stopLighting(), true));
        } else if (building != null) {
            buildingActions(actions, team, building);
        } else if (!gui.client.selectedBuilders()
            .isEmpty()) {
                // Workers build all but the stone circle, which only dark wizards raise.
                boolean wizards = gui.client.selectedConstructors()
                    .isEmpty();
                for (Map.Entry<String, RtsState.BuildingTypeInfo> entry : state.game.buildingTypes.entrySet()) {
                    RtsState.BuildingTypeInfo type = entry.getValue();
                    // Each god's buildings belong to its own teams.
                    if (!type.buildable || type.wizards != wizards
                        || (type.faction != null && !type.faction.equals(team.faction))
                        || type.shunnedBy.contains(team.faction)) {
                        continue;
                    }
                    String id = entry.getKey();
                    boolean aged = team.age >= type.age;
                    RtsState.UpgradeInfo needed = type.requires == null || team.upgrades.contains(type.requires) ? null
                        : state.game.upgrades.get(type.requires);
                    actions.add(
                        square(
                            ActionIcons.building(team.faction, id),
                            id,
                            type.name + " ("
                                + RtsState.costText(type.cost)
                                + (RtsClient.BRIDGE.equals(id) ? " a block)" : RtsClient.isWall(id) ? " a piece)" : ")")
                                + "\n"
                                + (!aged ? "Needs " + ageName(type.age) + ": take your town center up a level"
                                    : needed != null ? "Needs " + needed.name + ": research it first"
                                        : RtsClient.BRIDGE.equals(id)
                                            ? "Build a wooden bridge: click one bank, then the other"
                                            : RtsClient.isWall(id)
                                                ? "Build a wall: click where it starts, or a tower, then where it ends"
                                                : "Build a " + type.name.toLowerCase() + ", then click where it goes"),
                            shift -> gui.client.startPlacing(id),
                            aged && needed == null && RtsState.canAfford(team, type.cost)));
                }
                if (!wizards) {
                    actions.add(
                        square(
                            "torches",
                            "wood",
                            "Torches\nLight up an area so no mobs spawn there: click two corners. Each torch costs wood",
                            shift -> gui.client.startLighting(),
                            true));
                }
            } else {
                RtsState.BuildingInfo hall = state.townHallOf(team.id);
                if (hall != null) {
                    actions.add(
                        square(
                            ActionIcons.building(team.faction, "town_hall"),
                            "town_hall",
                            "Town center\nSelect your town center to train workers (H)",
                            shift -> gui.goToTownHall(),
                            true));
                }
            }

        if (gui.client.placing == null && !gui.client.lighting && building == null) {
            fighterActions(actions);
        }
        int count = gui.client.selected.size();
        List<GuiRts.Widget> controls = new ArrayList<>();
        for (int number = 0; number <= 9; number++) {
            RtsClient.Group group = gui.client.groups.get(number);
            if (group != null && !group.isEmpty()) {
                int recalled = number;
                controls.add(
                    button(
                        number + "·" + (group.units.size() + group.buildings.size()),
                        "Control group " + number + ": press " + number + " to select it, again to go to it",
                        shift -> gui.groups.recallGroup(recalled),
                        true));
            }
        }
        int idle = gui.groups.idleWorkers()
            .size();
        if (idle > 0) {
            GuiRts.Widget idleButton = button(
                idle + " idle",
                "Go to the next idle worker; shift-click selects every idle worker",
                gui.groups::selectIdleWorkers,
                true);
            idleButton.color = 0xFFD76A;
            controls.add(withIcon(idleButton, "worker"));
        }
        if (count > 0) {
            // How many of each kind are selected; clicking one narrows the selection, as in Age of Mythology.
            Map<String, Integer> kinds = new LinkedHashMap<>();
            for (String id : gui.client.selected) {
                RtsState.UnitInfo unit = state.units.get(id);
                if (unit != null) {
                    kinds.merge(unit.kind, 1, Integer::sum);
                }
            }
            for (Map.Entry<String, Integer> entry : kinds.entrySet()) {
                String kind = entry.getKey();
                RtsState.UnitKindInfo info = state.unitKind(kind);
                String name = info != null ? info.name.toLowerCase() + "s" : kind;
                boolean mixed = kinds.size() > 1;
                controls.add(
                    withIcon(
                        button(
                            String.valueOf(entry.getValue()),
                            mixed ? "Click or ctrl-click: keep only the " + name + "; shift-click: drop the " + name
                                : entry.getValue() + " " + name,
                            shift -> {
                                if (mixed) {
                                    filterSelection(kind, shift);
                                }
                            },
                            true),
                        kind));
            }
        } else if (building != null && gui.client.selectedBuildings.size() > 1) {
            controls.add(label(gui.client.selectedBuildings.size() + " buildings selected", 0xFFFFFF));
        } else {
            controls.add(label(team.units > 0 ? "None selected" : "No units yet", 0xFFFFFF));
        }
        controls.add(button("All", "Select all your units", shift -> {
            gui.client.selected.clear();
            for (RtsState.UnitInfo unit : state.units.values()) {
                if (state.isMine(unit)) {
                    gui.client.selected.add(unit.id);
                }
            }
            gui.client.changedSelection();
        }, true));
        controls.add(button("Stop", "Stop and guard where they stand", shift -> {
            if (!gui.client.selected.isEmpty()) {
                gui.client.command("units.stop", RtsControlGroups.unitsBody(gui.client.selected), null);
            }
        }, count > 0));
        controls.add(button("Clear", "Deselect (Esc)", shift -> {
            gui.client.selected.clear();
            gui.client.selectBuildings(new ArrayList<>(), 0);
            gui.client.changedSelection();
        }, count > 0 || building != null));
        controls.add(button("Leave (V)", "Back to playing in person", shift -> gui.client.leave(), true));

        barTop = layoutRows(controls, gui.height - 22);
        if (!actions.isEmpty()) {
            barTop = layoutRows(actions, barTop - 18);
        }
    }

    void drawHelp() {
        RtsState state = state();
        if (state.replay != null) {
            drawReplayHelp(state);
            return;
        }
        String help = "V leave · WASD move · Q/E turn · wheel zoom · H town center · B teams";
        int w = gui.font()
            .getStringWidth(help);
        Gui.drawRect(gui.width - w - 12, 4, gui.width - 4, 17, GuiRts.PANEL);
        gui.font()
            .drawStringWithShadow(help, gui.width - w - 8, 7, 0xB0B0B0);
    }

    /** Watching a replay: where it is and how fast it goes, whose eyes it is seen through, and the keys to work it. */
    private void drawReplayHelp(RtsState state) {
        RtsState.ReplayInfo replay = state.replay;
        RtsState.TeamInfo seen = state.teamsById.get(replay.view);
        String speed = replay.speed == Math.floor(replay.speed) ? (int) replay.speed + "x" : replay.speed + "x";
        String status = "Replay " + clock(replay.at / 20)
            + " / "
            + clock(replay.length / 20)
            + " · "
            + (replay.paused ? "paused" : speed)
            + " · "
            + (seen == null ? "seeing everything" : "seeing as " + seen.name);
        String keys = "P pause · [ ] speed · , . skip · F see all · G team";
        int w = Math.max(
            gui.font()
                .getStringWidth(status),
            gui.font()
                .getStringWidth(keys));
        Gui.drawRect(gui.width - w - 12, 4, gui.width - 4, 30, GuiRts.PANEL);
        gui.font()
            .drawStringWithShadow(status, gui.width - w - 8, 7, 0xFFD27A);
        gui.font()
            .drawStringWithShadow(keys, gui.width - w - 8, 19, 0xB0B0B0);
    }

    void drawMinimap() {
        if (state().game == null) {
            return;
        }
        int size = minimapSize();
        gui.client.minimap.update(state().game, gui.client.terrain);
        gui.client.minimap.draw(gui.client, gui.width - size - 6, gui.height - size - 6, size, viewFrame());
        GL11.glColor4f(1, 1, 1, 1);
    }

    void drawWidget(GuiRts.Widget widget) {
        int gx = guiX(mouseX);
        int gy = guiY(mouseY);
        if (!Double.isNaN(widget.fill)) {
            int y = widget.y + 5;
            Gui.drawRect(widget.x, y, widget.x + widget.w, y + 4, 0xFF000000);
            Gui.drawRect(
                widget.x,
                y,
                widget.x + (int) Math.round(widget.w * Math.max(0, Math.min(1, widget.fill))),
                y + 4,
                widget.fillColor);
            return;
        }
        if (widget.action != null && (widget.square != null || widget.text == null)) {
            drawSquare(widget, gx, gy);
            return;
        }
        int textX = widget.x + (widget.action == null ? 2 : 5);
        if (widget.icon != null) {
            drawIcon(widget.icon, widget.x + (widget.action == null ? 1 : 3), widget.y + 1, 12);
            textX += 13;
        }
        if (widget.action == null) {
            gui.font()
                .drawStringWithShadow(widget.text, textX, widget.y + 3, widget.color);
            return;
        }
        boolean hover = widget.enabled && widget.contains(gx, gy);
        int background = !widget.enabled ? 0xC0303030 : hover ? 0xE0506070 : 0xE0384450;
        Gui.drawRect(widget.x, widget.y, widget.x + widget.w, widget.y + widget.h, background);
        drawOutline(widget.x, widget.y, widget.x + widget.w, widget.y + widget.h, hover ? 0xFFA0B4C8 : 0xFF5A6A78);
        if (widget.icon != null) {
            drawIcon(widget.icon, widget.x + 3, widget.y + 1, 12);
        }
        gui.font()
            .drawStringWithShadow(
                widget.text,
                textX,
                widget.y + 3,
                widget.enabled ? widget.color & 0xFFFFFF : 0x808080);
    }

    void drawTips() {
        int gx = guiX(mouseX);
        int gy = guiY(mouseY);
        gui.client.hoverBuilding = 0;
        for (GuiRts.Widget widget : gui.widgets) {
            if (widget.tip != null && widget.contains(gx, gy)) {
                gui.tooltips.drawTip(null, widget.tip, gx, gy, 0xFFFFFF);
                return;
            }
        }
        if (overPanel(gx, gy) || downButton >= 0) {
            return;
        }
        // A tower under the mouse shows how far it shoots.
        RtsState.BuildingInfo over = gui.client.placing == null ? gui.orders.buildingAt(mouseX, mouseY) : null;
        if (over != null && over.range > 0) {
            gui.client.hoverBuilding = over.id;
        }
        Object[] hint = gui.tooltips.hint(mouseX, mouseY);
        if (hint != null) {
            int color = "attack".equals(hint[2]) ? 0xFF8A80 : "act".equals(hint[2]) ? 0xA8FFB0 : 0xFFFFFF;
            gui.tooltips.drawTip(hint[0], (String) hint[1], gx, gy, color);
        }
    }

    private int minimapSize() {
        return Math.max(64, Math.min(120, gui.height / 3));
    }

    /** The world x, z under a point on the minimap, or null if the point is not on it. */
    double[] minimapAt(int gx, int gy) {
        if (state().game == null || gui.mc.gameSettings.hideGUI) {
            return null;
        }
        int size = minimapSize();
        return gui.client.minimap.worldAt(gx, gy, gui.width - size - 6, gui.height - size - 6, size);
    }

    /** Where the corners of the screen meet the ground around what the camera looks at, as x, z. */
    private double[][] viewFrame() {
        RtsCamera camera = camera();
        int[][] corners = { { 0, 0 }, { gui.mc.displayWidth, 0 }, { gui.mc.displayWidth, gui.mc.displayHeight },
            { 0, gui.mc.displayHeight } };
        double[][] frame = new double[4][];
        for (int i = 0; i < 4; i++) {
            double[] ray = camera.ray(corners[i][0], corners[i][1], gui.mc.displayWidth, gui.mc.displayHeight);
            // Rays that miss the ground, toward the horizon, are cut off a few camera distances out.
            double t = ray[4] < -0.05 ? (camera.focusY - ray[1]) / ray[4] : camera.distance * 4;
            t = Math.min(t, camera.distance * 4);
            frame[i] = new double[] { ray[0] + ray[3] * t, ray[2] + ray[5] * t };
        }
        return frame;
    }

    RtsCamera camera() {
        return gui.client.getCamera();
    }

    void drawItem(ItemStack stack, int x, int y) {
        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        RenderHelper.enableGUIStandardItemLighting();
        gui.items()
            .renderItemAndEffectIntoGUI(gui.font(), gui.mc.getTextureManager(), stack, x, y);
        RenderHelper.disableStandardItemLighting();
        GL11.glDisable(GL12.GL_RESCALE_NORMAL);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glPopMatrix();
    }

    /** Draws one of the icons, 16 pixels square, scaled to size. */
    void drawIcon(String name, int x, int y, int size) {
        ItemStack item = GuiRts.VANILLA_ICONS.get(name);
        if (item != null) {
            // The resources and tools are Minecraft's own items, drawn as the inventory draws them.
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0);
            GL11.glScalef(size / 16F, size / 16F, 1);
            drawItem(item, 0, 0);
            GL11.glPopMatrix();
            return;
        }
        int index = GuiRts.ICON_NAMES.indexOf(name);
        if (index < 0) {
            return;
        }
        gui.mc.getTextureManager()
            .bindTexture(GuiRts.ICONS);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glEnable(GL11.GL_BLEND);
        gui.func_152125_a(x, y, index * 16, 0, 16, 16, size, size, GuiRts.ICON_NAMES.size() * 16, 16);
    }

    RtsState state() {
        return gui.client.state;
    }

    private void bar(int cx, int y, int w, double fraction, int color) {
        int x = cx - w / 2;
        Gui.drawRect(x - 1, y - 1, x + w + 1, y + 3, 0xC0000000);
        Gui.drawRect(x, y, x + (int) Math.round(w * Math.max(0, Math.min(1, fraction))), y + 2, color);
    }

    int guiX(double px) {
        return (int) (px * gui.width / gui.mc.displayWidth);
    }

    int guiY(double py) {
        return (int) (py * gui.height / gui.mc.displayHeight);
    }

    /** A team's colour for its health bars, whatever health is left; white for no team. */
    private int teamColor(String id) {
        RtsState.TeamInfo team = id == null ? null : state().teamsById.get(id);
        return 0xFF000000 | (team == null ? 0xFFFFFF : team.color);
    }

    static String ageName(int age) {
        return "Tier " + roman(age);
    }

    private static String roman(int level) {
        return level == 1 ? "I" : level == 2 ? "II" : level == 3 ? "III" : String.valueOf(level);
    }

    /** Seconds as m:ss, or h:mm:ss from an hour on. */
    private static String clock(long seconds) {
        long h = seconds / 3600;
        long m = seconds / 60 % 60;
        long sec = seconds % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }

    /** The y of the bar's top row, for what goes just above it. */
    int barTop;

    private GuiRts.Widget label(String text, int color) {
        GuiRts.Widget widget = new GuiRts.Widget();
        widget.text = text;
        widget.color = color;
        widget.w = gui.font()
            .getStringWidth(text) + 4;
        widget.h = 14;
        return widget;
    }

    GuiRts.Widget button(String text, String tip, Consumer<Boolean> action, boolean enabled) {
        GuiRts.Widget widget = new GuiRts.Widget();
        widget.text = text;
        widget.tip = tip;
        widget.action = action;
        widget.enabled = enabled;
        widget.w = gui.font()
            .getStringWidth(text) + 10;
        widget.h = 14;
        return widget;
    }

    private void buildingActions(List<GuiRts.Widget> actions, RtsState.TeamInfo team, RtsState.BuildingInfo building) {
        RtsState state = state();
        RtsState.BuildingTypeInfo type = state.buildingType(building.type);
        if (type == null) {
            return;
        }
        if (!building.complete) {
            int coming = -building.builders;
            for (RtsState.UnitInfo unit : state.units.values()) {
                if (unit.building == building.id && "build".equals(unit.order)) {
                    coming++;
                }
            }
            actions.add(label(type.name + " site", 0xFFFFFF));
            actions.add(progress(building.built, GuiRts.AMBER));
            String note = (int) Math.floor(100 * building.built) + "% built";
            if (building.builders > 0) {
                note += ", " + building.builders + (building.builders == 1 ? " worker building" : " workers building");
            }
            if (coming > 0) {
                note += ", " + coming + " on the way";
            }
            if (building.builders == 0 && coming <= 0) {
                note += ": select a worker and right-click it to build";
            }
            actions.add(label(note, 0xC8C8C8));
            return;
        }
        int alike = 0;
        for (RtsState.BuildingInfo other : gui.client.selectedBuildingList()) {
            if (other.type.equals(building.type)) {
                alike++;
            }
        }
        actions.add(
            withIcon(
                label(
                    type.name + (building.level > 1 ? " " + roman(building.level) : "")
                        + (alike > 1 ? " \u00D7" + alike : ""),
                    0xFFFFFF),
                building.type));
        actions.add(label("Health " + building.health + "/" + building.maxHealth, 0xC8C8C8));
        if (type.workers > 0) {
            actions.add(label(building.workers + " of " + type.workers + " workers", 0xC8C8C8));
        }
        RtsState.BuildingTypeInfo gate = state.buildingType("gate");
        if ("wall".equals(building.type) && building.team.equals(team.id) && gate != null) {
            int wallId = building.id;
            actions.add(
                square(
                    "gate",
                    "gate",
                    "Make gate (" + RtsState.costText(gate.cost)
                        + ")\nTurn gui wall segment into a gate your units can walk through",
                    shift -> {
                        JsonObject body = new JsonObject();
                        body.addProperty("building", wallId);
                        gui.client.command("buildings.gate", body, reply -> gui.client.showToast("Gate made", false));
                    },
                    RtsState.canAfford(team, gate.cost)));
        }
        boolean teamFull = state.teamUnitCount(team) >= team.population;
        // Each click queues one more (shift-click five), up to ten waiting; training goes on one at a time. With
        // several buildings selected it is shared out among those that train that kind.
        for (String kindId : type.trains) {
            RtsState.UnitKindInfo kind = state.unitKind(kindId);
            if (kind == null || !kind.trainableBy(team.faction)) {
                continue;
            }
            List<RtsState.BuildingInfo> trainers = new ArrayList<>();
            boolean room = false;
            for (RtsState.BuildingInfo other : gui.client.selectedBuildingList()) {
                RtsState.BuildingTypeInfo otherType = state.buildingType(other.type);
                if (other.complete && otherType != null && otherType.trains.contains(kindId)) {
                    trainers.add(other);
                    room |= other.queue.size() < 10;
                }
            }
            // A team has one of each hero at a time, and may train him again once he falls.
            boolean heroTaken = kind.hero && state.hasUnitOf(team, kindId);
            // A horse is no unit, and needs no room.
            boolean full = !kind.animal && teamFull;
            RtsState.UpgradeInfo needed = kind.requires == null || team.upgrades.contains(kind.requires) ? null
                : state.game.upgrades.get(kind.requires);
            boolean tooEarly = kind.age > team.age;
            int waiting = 0;
            for (RtsState.BuildingInfo trainer : trainers) {
                for (String queued : trainer.queue) {
                    if (queued.equals(kindId)) {
                        waiting++;
                    }
                }
            }
            GuiRts.Widget train = square(
                ActionIcons.face(team.faction, kindId),
                kindId,
                kind.name + " ("
                    + RtsState.costText(kind.cost)
                    + ")\n"
                    + (needed != null ? "Needs " + needed.name + ": research it first"
                        : tooEarly ? "Needs Age " + (kind.age >= 3 ? "III" : "II") + " first"
                            : heroTaken ? kind.name + " is already with your team; train him again once he falls"
                                : full
                                    ? (team.population < state.game.unitsPerTeam ? "Build houses to house more units"
                                        : "Your team has the most units it can have")
                                    : kind.hero ? "Train " + kind.name + ", a hero; your team has one at a time"
                                        : "Train a " + kind.name.toLowerCase()
                                            + "; shift-click for 5"
                                            + (trainers.size() > 1
                                                ? ", shared out over the " + trainers.size() + " selected"
                                                : "")),
                shift -> gui.groups.trainSpread(
                    trainers,
                    kindId,
                    kind.hero ? kind.name : kind.name.toLowerCase(),
                    kind.hero ? 1 : shift ? 5 : 1),
                needed == null && !tooEarly && !heroTaken && !full && RtsState.canAfford(team, kind.cost) && room);
            train.badge = waiting > 0 ? String.valueOf(waiting) : null;
            actions.add(train);
        }
        if ("observatory".equals(building.type) && building.complete && team.upgrades.contains("armadyls_eye")) {
            actions.add(label("Right-click to open Armadyl's eye there (3 favor)", 0x9FE8F0));
        }
        if (type.trades && building.team.equals(team.id)) {
            addMarket(actions, team, building);
        }
        if (!type.trains.isEmpty()) {
            Integer number = gui.client.rallyGroups.get(building.id);
            boolean rallied = number != null || !Double.isNaN(building.rallyX);
            actions.add(
                label(
                    number != null ? "New units join group " + number
                        : rallied ? "Rally point set" : "Right-click to set a rally point",
                    0xC8C8C8));
            // Training over and over: off, then each kind it trains in turn, then off again.
            List<String> repeatable = new ArrayList<>();
            for (String kindId : type.trains) {
                RtsState.UnitKindInfo kind = state.unitKind(kindId);
                if (kind != null && !kind.hero && kind.trainableBy(team.faction)) {
                    repeatable.add(kindId);
                }
            }
            if (!repeatable.isEmpty()) {
                int at = building.autoTrain == null ? -1 : repeatable.indexOf(building.autoTrain);
                String next = at + 1 < repeatable.size() ? repeatable.get(at + 1) : null;
                RtsState.UnitKindInfo current = building.autoTrain == null ? null : state.unitKind(building.autoTrain);
                RtsState.UnitKindInfo following = next == null ? null : state.unitKind(next);
                actions.add(
                    button(
                        "Auto: " + (current == null ? "off" : current.name.toLowerCase()),
                        "Keeps training one more whenever the queue runs empty, while your team can pay\nClick for "
                            + (following == null ? "off" : following.name.toLowerCase()),
                        shift -> {
                            List<RtsState.BuildingInfo> trainers = new ArrayList<>();
                            for (RtsState.BuildingInfo trainer : gui.groups.selectedTrainers()) {
                                RtsState.BuildingTypeInfo trainerType = state.buildingType(trainer.type);
                                if (next == null || trainerType != null && trainerType.trains.contains(next)) {
                                    trainers.add(trainer);
                                }
                            }
                            JsonObject body = RtsControlGroups.buildingsBody(trainers);
                            if (next != null) {
                                body.addProperty("unit", next);
                            }
                            gui.client.command(
                                "buildings.auto",
                                body,
                                reply -> gui.client.showToast(
                                    following == null ? "Stopped training over and over"
                                        : "Training " + following.name.toLowerCase() + "s over and over",
                                    false));
                        },
                        true));
            }
            if (rallied) {
                actions.add(button("Clear rally", "New units stay at the door", shift -> {
                    List<RtsState.BuildingInfo> trainers = gui.groups.selectedTrainers();
                    for (RtsState.BuildingInfo trainer : trainers) {
                        gui.client.rallyGroups.remove(trainer.id);
                    }
                    gui.client.command("buildings.rally", RtsControlGroups.buildingsBody(trainers), null);
                }, true));
            }
        }
        if (!building.queue.isEmpty()) {
            // The queue, the one in training first; clicking one takes it off and gives back what it cost.
            actions.add(label("Training", 0xC8C8C8));
            for (int i = 0; i < building.queue.size(); i++) {
                String kindId = building.queue.get(i);
                RtsState.UnitKindInfo kind = state.unitKind(kindId);
                String name = kind == null ? kindId : kind.hero ? kind.name : kind.name.toLowerCase();
                int index = i;
                GuiRts.Widget queued = square(
                    ActionIcons.face(team.faction, kindId),
                    kindId,
                    (i == 0 ? "Training " + name + ", " + (int) Math.floor(100 * building.progress) + "%"
                        : "Waiting to train " + name) + "\nClick to cancel and get back what it cost",
                    shift -> cancel(building, index),
                    true);
                queued.w = queued.h = 16;
                if (i == 0) {
                    queued.bar = building.progress;
                }
                actions.add(queued);
            }
        }
        if (building.research != null) {
            String research = building.research;
            GuiRts.Widget researching = square(
                researchIcon(research),
                "level".equals(research) ? "level" : "upgrade",
                gui.tooltips.researchName(research) + ", "
                    + (int) Math.floor(100 * building.researched)
                    + "%\nClick to cancel and get back what it cost",
                shift -> cancel(building, -1),
                true);
            researching.bar = building.researched;
            actions.add(label("Researching", 0xC8C8C8));
            actions.add(researching);
            return;
        }
        RtsState.LevelInfo next = type.levelUps.get(building.level + 1);
        if (next != null) {
            boolean center = "town_hall".equals(building.type);
            boolean centerReady = center || team.age > building.level;
            actions.add(
                square(
                    "level",
                    "level",
                    (center ? "Advance to " + ageName(building.level + 1) : "Level " + (building.level + 1)) + " ("
                        + RtsState.costText(next.cost)
                        + ")\n"
                        + (centerReady ? "Takes " + next.seconds + "s; every building takes on the new tier's look"
                            : "Your town has to reach " + ageName(building.level + 1) + " first"),
                    shift -> {
                        JsonObject body = new JsonObject();
                        body.addProperty("building", building.id);
                        gui.client.command(
                            "buildings.upgrade",
                            body,
                            reply -> gui.client.showToast("Going up a level", false));
                    },
                    centerReady && RtsState.canAfford(team, next.cost)));
        }
        for (String upgradeId : type.researches) {
            RtsState.UpgradeInfo upgrade = state.upgrade(upgradeId);
            // Ones that need another upgrade first only show up once the team has it.
            if (upgrade == null || team.upgrades.contains(upgradeId)
                || upgrade.faction != null && !upgrade.faction.equals(team.faction)
                || !upgrade.requires.isEmpty() && !team.upgrades.contains(upgrade.requires)) {
                continue;
            }
            boolean busy = state.isResearching(team, upgradeId);
            boolean levelOk = team.age >= upgrade.level;
            actions.add(
                square(
                    ActionIcons.upgrade(upgradeId),
                    "upgrade",
                    upgrade.name + " ("
                        + RtsState.costText(upgrade.cost)
                        + ")\n"
                        + (!levelOk ? "Needs " + ageName(upgrade.level)
                            : busy ? "Being researched" : upgrade.description + "; takes " + upgrade.seconds + "s"),
                    shift -> {
                        JsonObject body = new JsonObject();
                        body.addProperty("building", building.id);
                        body.addProperty("upgrade", upgradeId);
                        gui.client.command(
                            "buildings.research",
                            body,
                            reply -> gui.client.showToast("Researching " + upgrade.name.toLowerCase(), false));
                    },
                    levelOk && !busy && RtsState.canAfford(team, upgrade.cost)));
        }
    }

    /**
     * A square button showing an icon, with what it does in its tooltip. The fallback is one of the small icons, for
     * when actions.png has no icon of that name.
     */
    private GuiRts.Widget square(String icon, String fallback, String tip, Consumer<Boolean> action, boolean enabled) {
        GuiRts.Widget widget = new GuiRts.Widget();
        widget.square = ActionIcons.has(icon) ? icon : null;
        widget.icon = fallback;
        widget.tip = tip;
        widget.action = action;
        widget.enabled = enabled;
        widget.w = GuiRts.SQUARE;
        widget.h = GuiRts.SQUARE;
        return widget;
    }

    /** With warriors or archers selected: how they line up when sent somewhere, and how they fight. */
    private void fighterActions(List<GuiRts.Widget> actions) {
        List<String> fighters = new ArrayList<>();
        String common = null;
        boolean mixed = false;
        for (String id : gui.client.selected) {
            RtsState.UnitInfo unit = state().units.get(id);
            if (unit != null && !unit.isWorker()) {
                fighters.add(id);
                if (common == null) {
                    common = unit.stance;
                } else if (!common.equals(unit.stance)) {
                    mixed = true;
                }
            }
        }
        if (fighters.isEmpty()) {
            return;
        }
        actions.add(label("Formation", 0xC8C8C8));
        for (String[] formation : FORMATIONS) {
            boolean on = formation[0].equals(gui.client.formation);
            actions.add(
                button(
                    (on ? "» " : "") + formation[1],
                    formation[2] + ", where you send them",
                    shift -> gui.client.formation = formation[0],
                    true));
        }
        actions.add(
            button(
                (gui.client.spread ? "» " : "") + "Spread",
                "Toggle: they stand twice as far apart in their box, line or wedge",
                shift -> gui.client.spread = !gui.client.spread,
                true));
        actions.add(
            button(
                (gui.client.attackMoving ? "» " : "") + "Attack move (Space)",
                "Then click where to go: they fight any enemy they meet on the way",
                shift -> gui.startAttackMove(),
                true));
        rainAction(actions);
        actions.add(label("Stance", 0xC8C8C8));
        for (String[] stance : STANCES) {
            boolean on = !mixed && stance[0].equals(common);
            actions.add(button((on ? "» " : "") + stance[1], stance[2], shift -> {
                JsonObject body = RtsControlGroups.unitsBody(fighters);
                body.addProperty("stance", stance[0]);
                gui.client.command("units.stance", body, reply -> gui.client.showToast(stance[1] + " stance", false));
            }, true));
        }
        prayerActions(actions);
    }

    /**
     * With archers of a team that has arrow rain, or Sagittare, selected: the button to pick where they rain arrows,
     * showing how long until they can again.
     */
    private void rainAction(List<GuiRts.Widget> actions) {
        RtsState state = state();
        RtsState.TeamInfo team = state.myTeam();
        int ready = 0;
        int resting = 0;
        int longest = 0;
        for (String id : gui.client.selected) {
            RtsState.UnitInfo unit = state.units.get(id);
            if (unit == null || !state.isMine(unit) || !unit.rains(team)) {
                continue;
            }
            if (unit.rainCooldown > 0) {
                resting++;
                longest = Math.max(longest, unit.rainCooldown);
            } else {
                ready++;
            }
        }
        if (ready + resting == 0) {
            return;
        }
        String tip = "Then click a spot you can see, up to " + (int) state.rainRange
            + " blocks off: they form up, draw for 2 seconds and rain arrows on it, landing roughly in their shape."
            + "\nRight-click instead to keep it raining: each looses again whenever ready, until you give them another"
            + " order or lose sight of the spot."
            + "\nEvery other team sees the spot flash red while they draw."
            + (resting > 0 ? "\n" + resting + " not ready for " + longest + "s" : "");
        actions.add(
            button(
                (gui.client.raining ? "» " : "") + "Arrow rain (X)" + (ready == 0 ? " " + longest + "s" : ""),
                tip,
                shift -> gui.startArrowRain(),
                ready > 0));
    }

    private GuiRts.Widget withIcon(GuiRts.Widget widget, String icon) {
        widget.icon = icon;
        widget.w += 13;
        return widget;
    }

    /** Narrows the selection by kind: keeps only that kind, or with drop set, every other kind. */
    void filterSelection(String kind, boolean drop) {
        gui.client.selected.removeIf(id -> {
            RtsState.UnitInfo unit = state().units.get(id);
            return unit == null || kind.equals(unit.kind) == drop;
        });
        gui.client.changedSelection();
    }

    private static final String[][] FORMATIONS = { { "box", "Box", "A square block" },
        { "line", "Line", "A wide line, two or three deep" },
        { "wedge", "Wedge", "A wedge pointing the way they go" } };

    private static final String[][] STANCES = {
        { "aggressive", "Aggressive", "Look further for enemies and chase them far" },
        { "defensive", "Defensive", "Fight what comes near, then go back" },
        { "hold", "Hold", "Never leave the spot: fight only what is in reach" },
        { "passive", "Passive", "Never fight unless ordered, not even back" } };

    /**
     * With Sir Tradigee or Sagittare of one's own selected: their protection prayers, which take three quarters of the
     * damage and all the knockback of the attack style they protect from. Sir Tradigee switches between them at a
     * click, and clicking the one that is up puts it down; Sagittare always protects from missiles.
     */
    private void prayerActions(List<GuiRts.Widget> actions) {
        RtsState state = state();
        List<String> praying = new ArrayList<>();
        boolean sagittare = false;
        String common = null;
        boolean mixed = false;
        for (String id : gui.client.selected) {
            RtsState.UnitInfo unit = state.units.get(id);
            if (unit == null || !state.isMine(unit)) {
                continue;
            }
            if ("tradigee".equals(unit.kind)) {
                praying.add(id);
                if (common == null) {
                    common = unit.prayer;
                } else if (!common.equals(unit.prayer)) {
                    mixed = true;
                }
            } else if ("sagittare".equals(unit.kind)) {
                sagittare = true;
            }
        }
        if (praying.isEmpty() && !sagittare) {
            return;
        }
        actions.add(label("Prayer", 0xC8C8C8));
        for (String[] prayer : PRAYERS) {
            boolean missiles = "missiles".equals(prayer[0]);
            boolean on = praying.isEmpty() ? missiles : !mixed && prayer[0].equals(common);
            String tip;
            if (praying.isEmpty()) {
                tip = prayer[1] + "\n"
                    + (missiles ? "Sagittare always protects from missiles"
                        : "Sagittare cannot protect from " + ("melee".equals(prayer[0]) ? "melee" : "magic"));
            } else {
                tip = prayer[1] + "\nTakes 75% less damage and no knockback from "
                    + prayer[2]
                    + (on ? "; click to stop" : "");
            }
            GuiRts.Widget button = square(ActionIcons.prayer(prayer[0]), "hero", tip, shift -> {
                JsonObject body = RtsControlGroups.unitsBody(praying);
                body.addProperty("prayer", on ? "none" : prayer[0]);
                gui.client.command(
                    "units.prayer",
                    body,
                    reply -> gui.client.showToast(on ? prayer[1] + " off" : prayer[1], false));
            }, !praying.isEmpty());
            button.lit = on;
            actions.add(button);
        }
    }

    private static final String[][] PRAYERS = { { "melee", "Protect from Melee", "melee attacks" },
        { "missiles", "Protect from Missiles", "arrows and other missiles" },
        { "magic", "Protect from Magic", "wizards' spells" } };

    /**
     * A market's buttons: buying a lot of food or wood with gold, and selling one for gold, at the team's prices now;
     * shift-click trades five lots.
     */
    private void addMarket(List<GuiRts.Widget> actions, RtsState.TeamInfo team, RtsState.BuildingInfo building) {
        int lot = state().game.marketLot;
        for (boolean buy : new boolean[] { true, false }) {
            actions.add(label(buy ? "Buy" : "Sell", 0xC8C8C8));
            for (String good : GuiRts.MARKET_GOODS) {
                long gold = (buy ? team.marketBuy : team.marketSell).getOrDefault(good, 0L);
                boolean enabled = buy ? team.resources.getOrDefault("gold", 0L) >= gold
                    : team.resources.getOrDefault(good, 0L) >= lot;
                actions.add(
                    square(
                        "market/" + (buy ? "buy_" : "sell_") + good,
                        good,
                        (buy ? "Buy " + lot + " " + good + " for " + gold + " gold"
                            : "Sell " + lot + " " + good + " for " + gold + " gold") + "\nEach lot "
                            + (buy ? "bought puts the price up" : "sold brings the price down")
                            + "; prices drift back while you leave them. Shift-click for 5",
                        shift -> {
                            JsonObject body = new JsonObject();
                            body.addProperty("building", building.id);
                            body.addProperty("resource", good);
                            body.addProperty("buy", buy);
                            body.addProperty("lots", shift ? 5 : 1);
                            gui.client.command(
                                "buildings.trade",
                                body,
                                reply -> gui.client.showToast(
                                    (buy ? "Bought " : "Sold ") + (reply.has("amount") ? reply.get("amount")
                                        .getAsLong() : lot)
                                        + " "
                                        + good
                                        + " for "
                                        + (reply.has("gold") ? reply.get("gold")
                                            .getAsLong() : gold)
                                        + " gold",
                                    false));
                        },
                        enabled));
            }
        }
    }

    private static String researchIcon(String research) {
        return "level".equals(research) ? "level" : ActionIcons.upgrade(research);
    }

    /** Takes a unit off a building's training queue, or with index -1 stops its research, getting the cost back. */
    private void cancel(RtsState.BuildingInfo building, int index) {
        JsonObject body = new JsonObject();
        body.addProperty("building", building.id);
        if (index < 0) {
            body.addProperty("research", true);
        } else {
            body.addProperty("index", index);
        }
        gui.client.command("buildings.cancel", body, reply -> gui.client.showToast("Cancelled", false));
    }

    private GuiRts.Widget progress(double fill, int color) {
        GuiRts.Widget widget = new GuiRts.Widget();
        widget.fill = fill;
        widget.fillColor = color;
        widget.w = 50;
        widget.h = 14;
        return widget;
    }

    /**
     * Lays out widgets from the left in rows on panels, wrapping where the window is too narrow, with the last row at
     * y; adds them to the widgets and returns the y of the first row. Rows grow to the right, so a button does not
     * move when a note after it changes.
     */
    private int layoutRows(List<GuiRts.Widget> items, int y) {
        int gap = 4;
        int left = 8;
        List<List<GuiRts.Widget>> rows = new ArrayList<>();
        List<GuiRts.Widget> row = new ArrayList<>();
        int x = left;
        for (GuiRts.Widget widget : items) {
            if (!row.isEmpty() && x + widget.w > gui.width - left - minimapSize() - 10) {
                rows.add(row);
                row = new ArrayList<>();
                x = left;
            }
            row.add(widget);
            x += widget.w + gap;
        }
        rows.add(row);
        // Each row is as tall as its tallest widget, the rest centred on it; the last row's bottom is where a row of
        // ordinary buttons at y would end.
        int[] heights = new int[rows.size()];
        int total = 0;
        for (int i = 0; i < rows.size(); i++) {
            heights[i] = 14;
            for (GuiRts.Widget widget : rows.get(i)) {
                heights[i] = Math.max(heights[i], widget.h);
            }
            total += heights[i] + (i > 0 ? 4 : 0);
        }
        int top = y + 14 - total;
        int rowY = top;
        for (int i = 0; i < rows.size(); i++) {
            x = left;
            for (GuiRts.Widget widget : rows.get(i)) {
                widget.x = x;
                widget.y = rowY + (heights[i] - widget.h) / 2;
                widget.rowTop = rowY - 3;
                widget.rowBottom = rowY + heights[i] + 3;
                x += widget.w + gap;
                gui.widgets.add(widget);
            }
            Gui.drawRect(left - 4, rowY - 3, x - gap + 4, rowY + heights[i] + 3, GuiRts.PANEL);
            rowY += heights[i] + 4;
        }
        return top;
    }

    private void drawSquare(GuiRts.Widget widget, int gx, int gy) {
        boolean hover = widget.contains(gx, gy);
        int x0 = widget.x;
        int y0 = widget.y;
        int x1 = widget.x + widget.w;
        int y1 = widget.y + widget.h;
        Gui.drawRect(x0, y0, x1, y1, 0xFF000000);
        if (widget.square == null || !ActionIcons.draw(widget.square, x0 + 1, y0 + 1, widget.w - 2)) {
            drawIcon(widget.icon, x0 + 2, y0 + 2, widget.w - 4);
        }
        if (!widget.enabled) {
            Gui.drawRect(x0 + 1, y0 + 1, x1 - 1, y1 - 1, 0xA0000000);
        } else if (hover) {
            Gui.drawRect(x0 + 1, y0 + 1, x1 - 1, y1 - 1, 0x30FFFFFF);
        }
        if (!Double.isNaN(widget.bar)) {
            Gui.drawRect(x0 + 1, y1 - 3, x1 - 1, y1 - 1, 0xC0000000);
            Gui.drawRect(
                x0 + 1,
                y1 - 3,
                x0 + 1 + (int) Math.round((widget.w - 2) * Math.max(0, Math.min(1, widget.bar))),
                y1 - 1,
                GuiRts.GREEN);
        }
        if (widget.lit) {
            Gui.drawRect(x0 + 1, y0 + 1, x1 - 1, y1 - 1, 0x40FFE080);
            drawOutline(x0 - 1, y0 - 1, x1 + 1, y1 + 1, 0xFFFFD040);
        }
        drawOutline(
            x0,
            y0,
            x1,
            y1,
            widget.lit ? 0xFFFFD040 : hover && widget.enabled ? 0xFFE0E8F0 : widget.enabled ? 0xFF7A8A98 : 0xFF404850);
        if (widget.badge != null) {
            gui.font()
                .drawStringWithShadow(
                    widget.badge,
                    x1 - 1
                        - gui.font()
                            .getStringWidth(widget.badge),
                    y1 - 9,
                    0xFFFFFF);
        }
    }

    /** Whether a point is on a panel rather than over the world. */
    boolean overPanel(int gx, int gy) {
        int size = minimapSize();
        if (state().game != null && gx >= gui.width - size - 8 && gy >= gui.height - size - 8) {
            return true;
        }
        if (gy >= barTop - 3 && !gui.widgets.isEmpty()) {
            for (GuiRts.Widget widget : gui.widgets) {
                if (gy >= widget.rowTop && gy < widget.rowBottom && gx >= 0 && gx < gui.width) {
                    int left = Integer.MAX_VALUE;
                    int right = Integer.MIN_VALUE;
                    for (GuiRts.Widget other : gui.widgets) {
                        if (other.rowTop == widget.rowTop) {
                            left = Math.min(left, other.x);
                            right = Math.max(right, other.x + other.w);
                        }
                    }
                    if (gx >= left - 4 && gx < right + 4) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    // The mouse button held over the world, where it went down, and whether it has been dragged.
    int downButton = -1;
}
