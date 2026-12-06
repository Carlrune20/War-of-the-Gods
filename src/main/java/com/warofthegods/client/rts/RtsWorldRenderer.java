package com.warofthegods.client.rts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import com.warofthegods.building.Schematic;
import com.warofthegods.unit.ArrowArc;
import com.warofthegods.unit.ArrowRain;
import com.warofthegods.unit.Units;

/**
 * What the RTS view draws into the world, after Minecraft has drawn it: building outlines in their team's colour,
 * a see-through copy of the building being placed, rings in their team's colour under selected units with a yellow
 * line to where each is headed, the last order's marker and the edge of the map; while picking where archers rain
 * arrows, the arcs the arrows would fly, and where an arrow rain of another team is about to come down, flashing red.
 * Lines show faintly through what is in front of them, so selected units stay visible behind a hill.
 */
public final class RtsWorldRenderer {

    private static final float[] SELECTED = { 0.45F, 1, 0.5F };
    /** Where selected units, and new units from a selected building, are headed. */
    private static final float[] ROUTE = { 1, 0.9F, 0.2F };
    private static final float[] ATTACK = { 1, 0.3F, 0.25F };
    private static final float[] RANGE = { 1, 0.85F, 0.35F };
    private static final float[] BORDER = { 1, 0.32F, 0.24F };
    private static final float[] GHOST = { 0.93F, 0.91F, 0.86F };
    /** Where another team's arrow rain is about to come down. */
    private static final float[] DANGER = { 1, 0.12F, 0.08F };
    /** Most archers whose arcs are drawn while picking where they rain arrows. */
    private static final int MAX_ARCS = 40;
    /** How solid the building being placed looks. */
    private static final float GHOST_ALPHA = 0.55F;

    private final RtsClient client;
    private Tessellator tessellator;

    /** The building being placed, as blocks, and what it was made for, so it is only made again on a change. */
    private GhostBlocks ghostBlocks;
    private String ghostKey;
    private final Map<String, Schematic> looks = new HashMap<>();

    RtsWorldRenderer(RtsClient client) {
        this.client = client;
    }

    /**
     * Draws the building being placed block by block, as it will look at the team's age, see-through; false when its
     * look cannot be had, to draw boxes instead.
     */
    private boolean blockGhost(RtsState.BuildingTypeInfo type, int rotation, RtsClient.Footprint spot,
        float partialTicks) {
        RtsState.TeamInfo team = client.state.myTeam();
        if (type == null || team == null) {
            return false;
        }
        String faction = team.faction == null || team.faction.isEmpty() ? "saradomin" : team.faction;
        String look = faction + "/" + type.id + "_l" + Math.max(1, Math.min(type.levels, team.age));
        String key = look + "@" + rotation + "," + spot.x + "," + spot.z + "," + spot.y;
        if (!key.equals(ghostKey)) {
            Schematic schematic = looks.get(look);
            if (schematic == null && !looks.containsKey(look)) {
                try {
                    schematic = Schematic.load(look);
                } catch (RuntimeException e) {
                    schematic = null;
                }
                looks.put(look, schematic);
            }
            ghostKey = key;
            ghostBlocks = schematic == null ? null : new GhostBlocks(schematic, rotation, spot.x, spot.z, spot.y);
        }
        if (ghostBlocks == null) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        mc.entityRenderer.enableLightmap(partialTicks);
        mc.getTextureManager()
            .bindTexture(TextureMap.locationBlocksTexture);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        // Blocks draw themselves opaque; the blend makes the whole building see-through alike.
        GL14.glBlendColor(1, 1, 1, GHOST_ALPHA);
        GL11.glBlendFunc(GL11.GL_CONSTANT_ALPHA, GL11.GL_ONE_MINUS_CONSTANT_ALPHA);
        RenderBlocks renderer = new RenderBlocks(ghostBlocks);
        tessellator.startDrawingQuads();
        for (int[] at : ghostBlocks.positions()) {
            Block block = ghostBlocks.getBlock(at[0], at[1], at[2]);
            try {
                renderer.renderBlockByRenderType(block, at[0], at[1], at[2]);
            } catch (RuntimeException e) {
                // A block that needs more of a world than this to draw is left out.
            }
        }
        tessellator.draw();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        mc.entityRenderer.disableLightmap(partialTicks);
        return true;
    }

    void render(float partialTicks) {
        RtsState state = client.state;
        if (state.game == null) {
            return;
        }
        tessellator = Tessellator.instance;
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glTranslated(-RenderManager.renderPosX, -RenderManager.renderPosY, -RenderManager.renderPosZ);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_ALPHA_TEST);

        // The see-through building being placed first, without writing depth, so lines show through it: as it will
        // look where it fits, red where it does not. Building sites need no copy: their scaffolding stands in the
        // world.
        GL11.glDepthMask(false);
        RtsClient.Footprint spot = client.footprint();
        RtsState.BuildingTypeInfo placingType = spot == null ? null : state.buildingType(client.placing.type);
        if (spot != null && (!spot.ok || !blockGhost(placingType, spot.rotation, spot, partialTicks))) {
            tessellator.startDrawingQuads();
            ghost(
                placingType,
                spot.rotation,
                spot.x,
                spot.z,
                spot.sizeX,
                spot.sizeZ,
                spot.y,
                spot.ok ? GHOST : ATTACK,
                0.4F);
            tessellator.draw();
        }
        RtsClient.WallSpot wall = client.wallSpot();
        if (wall != null) {
            tessellator.startDrawingQuads();
            for (int i = 0; i < wall.pieces.size(); i++) {
                RtsClient.Footprint piece = wall.pieces.get(i);
                RtsState.BuildingTypeInfo pieceType = state.buildingType(wall.types.get(i));
                if (pieceType != null) {
                    ghost(
                        pieceType,
                        piece.rotation,
                        piece.x,
                        piece.z,
                        piece.sizeX,
                        piece.sizeZ,
                        piece.y,
                        piece.ok ? GHOST : ATTACK,
                        0.4F);
                }
            }
            tessellator.draw();
        }
        // Where other teams' arrow rains will come down, flashing red, seen through hills.
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        tessellator.startDrawingQuads();
        for (RtsState.VolleyInfo volley : state.volleys) {
            if (warns(volley)) {
                disc(volley.x, volley.z, volley.radius, DANGER, 0.12F + 0.22F * flash());
            }
        }
        tessellator.draw();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);

        GL11.glLineWidth(2.5F);
        // Twice: faintly through anything in front, then fully where nothing is.
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        lines(partialTicks, 0.3F);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        lines(partialTicks, 1);

        GL11.glPopAttrib();
        GL11.glPopMatrix();
        GL11.glColor4f(1, 1, 1, 1);
    }

    private void lines(float partialTicks, float alpha) {
        RtsState state = client.state;
        tessellator.startDrawing(GL11.GL_LINES);
        // F1 hides buildings' outlines, as it hides their names.
        boolean hideBuildings = Minecraft.getMinecraft().gameSettings.hideGUI;
        for (RtsState.BuildingInfo b : state.buildings.values()) {
            if (hideBuildings || state.isEnemyTeam(b.team) && !client.fog.isExplored(b.x, b.z, b.sizeX, b.sizeZ)) {
                continue;
            }
            RtsState.TeamInfo team = state.teamsById.get(b.team);
            boolean chosen = client.selectedBuildings.contains(b.id);
            float[] color = chosen ? SELECTED : team == null ? new float[] { 0.8F, 0.8F, 0.8F } : rgb(team.color);
            rect(b.x - 0.5, b.z - 0.5, b.x + b.sizeX + 0.5, b.z + b.sizeZ + 0.5, b.y + 1.1, color, alpha);
            // How far towers shoot, for the ones selected and the one under the mouse.
            if (b.range > 0 && (chosen || b.id == client.hoverBuilding)) {
                rangeRing(b.x + b.sizeX / 2.0, b.z + b.sizeZ / 2.0, b.range, alpha);
            }
            // Where the new units of a selected building go.
            if (chosen && !Double.isNaN(b.rallyX)) {
                double rallyY = client.groundHeight(b.rallyX, b.rallyZ) + 0.15;
                line(b.x + b.sizeX / 2.0, b.y + 1.1, b.z + b.sizeZ / 2.0, b.rallyX, rallyY, b.rallyZ, ROUTE, alpha);
                ring(b.rallyX, rallyY, b.rallyZ, 0.6, ROUTE, alpha);
            }
        }
        RtsClient.Footprint spot = client.footprint();
        if (spot != null) {
            rect(
                spot.x,
                spot.z,
                spot.x + spot.sizeX,
                spot.z + spot.sizeZ,
                spot.y + 1.1,
                spot.ok ? SELECTED : ATTACK,
                alpha);
        }
        RtsClient.WallSpot wall = client.wallSpot();
        if (wall != null) {
            for (RtsClient.Footprint piece : wall.pieces) {
                rect(
                    piece.x,
                    piece.z,
                    piece.x + piece.sizeX,
                    piece.z + piece.sizeZ,
                    piece.y + 1.1,
                    piece.ok ? SELECTED : ATTACK,
                    alpha);
            }
        }
        for (String id : client.selected) {
            RtsState.UnitInfo unit = state.units.get(id);
            if (unit == null) {
                continue;
            }
            double[] at = client.positionOf(unit, partialTicks);
            RtsState.TeamInfo team = state.teamsById.get(unit.team);
            ring(at[0], at[1] + 0.05, at[2], 0.7, team == null ? SELECTED : rgb(team.color), alpha);
            RtsState.Thing target = unit.target == null ? null
                : state.units.containsKey(unit.target) ? state.units.get(unit.target)
                    : state.players.containsKey(unit.target) ? state.players.get(unit.target)
                        : state.mobs.get(unit.target);
            double[] to = target == null ? null : client.positionOf(target, partialTicks);
            if (to != null && !client.fog.isVisible(to[0], to[2])) {
                to = null;
            }
            if ("attack".equals(unit.order) && to != null) {
                line(at[0], at[1] + 0.1, at[2], to[0], to[1] + 0.1, to[2], ATTACK, alpha);
            } else if (!"attack".equals(unit.order) && !"idle".equals(unit.order) && !Double.isNaN(unit.toX)) {
                double y = client.groundHeight(unit.toX, unit.toZ);
                line(at[0], at[1] + 0.1, at[2], unit.toX, y + 0.1, unit.toZ, ROUTE, alpha);
            }
            // On from there to each queued waypoint.
            double fromX = unit.toX;
            double fromZ = unit.toZ;
            for (int i = 0; i + 1 < unit.waypoints.length && !Double.isNaN(fromX); i += 2) {
                double x = unit.waypoints[i];
                double z = unit.waypoints[i + 1];
                line(
                    fromX,
                    client.groundHeight(fromX, fromZ) + 0.1,
                    fromZ,
                    x,
                    client.groundHeight(x, z) + 0.1,
                    z,
                    ROUTE,
                    alpha * 0.6F);
                fromX = x;
                fromZ = z;
            }
        }
        double[] mark = client.orderMark;
        if (mark != null) {
            double age = (System.currentTimeMillis() - client.orderMarkTime) / 1000.0;
            if (age > 1) {
                client.orderMark = null;
            } else {
                ring(
                    mark[0],
                    mark[1] + 0.1,
                    mark[2],
                    0.5 + 1.5 * age,
                    new float[] { (float) mark[3], (float) mark[4], (float) mark[5] },
                    alpha * (float) (1 - age));
            }
        }
        volleys(alpha);
        rainPreview(alpha);
        border(alpha);
        tessellator.draw();
    }

    /**
     * Whether the viewer is warned of an arrow rain: from the moment the archers draw, everyone but the team loosing
     * it, watchers and replays included.
     */
    private boolean warns(RtsState.VolleyInfo volley) {
        RtsState.TeamInfo mine = client.state.myTeam();
        return volley.charging && (mine == null || !mine.id.equals(volley.team));
    }

    /** From 0 to 1 and back, about three times a second, faster as the arrows are about to go. */
    private static float flash() {
        double t = System.currentTimeMillis() / 1000.0;
        return (float) (0.5 + 0.5 * Math.sin(t * Math.PI * 2 * 3));
    }

    /** Rings round where arrow rains come down: flashing red for other teams', the team's own colour for its own. */
    private void volleys(float alpha) {
        RtsState state = client.state;
        float flash = flash();
        for (RtsState.VolleyInfo volley : state.volleys) {
            if (warns(volley)) {
                groundRing(volley.x, volley.z, volley.radius, DANGER, alpha * (0.45F + 0.55F * flash));
                groundRing(volley.x, volley.z, volley.radius * 0.5, DANGER, alpha * (0.3F + 0.5F * flash));
            } else if (state.myTeam() != null && state.myTeam().id.equals(volley.team)) {
                RtsState.TeamInfo team = state.teamsById.get(volley.team);
                groundRing(volley.x, volley.z, volley.radius, team == null ? ATTACK : rgb(team.color), alpha * 0.8F);
            }
        }
    }

    /**
     * While picking where the selected archers rain arrows: how far they reach, the arcs their arrows would fly from
     * where they would form up to where they would come down, and about how far round those land. Green in reach and
     * where the team sees, red otherwise.
     */
    private void rainPreview(float alpha) {
        double[] aim = client.rainAim;
        if (!client.raining || aim == null) {
            return;
        }
        RtsState state = client.state;
        List<RtsState.UnitInfo> rainers = new ArrayList<>();
        for (String id : client.selectedRainers()) {
            RtsState.UnitInfo unit = state.units.get(id);
            if (unit.rainCooldown <= 0) {
                rainers.add(unit);
            }
        }
        if (rainers.isEmpty()) {
            return;
        }
        double[][] from = new double[rainers.size()][];
        for (int i = 0; i < rainers.size(); i++) {
            from[i] = new double[] { rainers.get(i).x, rainers.get(i).z };
        }
        double[] center = ArrowRain.center(from);
        double distance = Math.hypot(aim[0] - center[0], aim[2] - center[1]);
        boolean ok = distance <= state.rainRange && client.fog.isVisible(aim[0], aim[2]);
        float[] color = ok ? SELECTED : ATTACK;
        rangeRing(center[0], center[1], state.rainRange, alpha * 0.6F);
        double[][] places = ArrowRain
            .layout(from, aim[0], aim[2], Units.Formation.byId(client.formation), client.spread);
        RtsState.TeamInfo team = state.myTeam();
        double scatter = ArrowRain.scatter(
            Math.max(ArrowRain.MIN_RANGE, distance),
            team != null && team.upgrades.contains("steady_aim"));
        double farthest = 0;
        int step = Math.max(1, (rainers.size() + MAX_ARCS - 1) / MAX_ARCS);
        for (int i = 0; i < places.length; i++) {
            double[] place = places[i];
            farthest = Math.max(farthest, Math.hypot(place[2] - aim[0], place[3] - aim[2]));
            double fromY = client.groundHeight(place[0], place[1]) + 1.5;
            double toY = client.groundHeight(place[2], place[3]) + 0.1;
            if (i % step != 0) {
                continue;
            }
            ring(place[0], fromY - 1.4, place[1], 0.45, color, alpha * 0.8F);
            List<double[]> arc = ArrowArc.path(place[0], fromY, place[1], place[2], toY, place[3], 3);
            if (arc.isEmpty()) {
                line(place[0], fromY, place[1], place[2], toY, place[3], ATTACK, alpha * 0.5F);
                continue;
            }
            for (int p = 1; p < arc.size(); p++) {
                double[] a = arc.get(p - 1);
                double[] b = arc.get(p);
                line(a[0], a[1], a[2], b[0], b[1], b[2], color, alpha * 0.7F);
            }
        }
        groundRing(aim[0], aim[2], farthest + scatter * 2, color, alpha);
    }

    /** A ring following the ground. */
    private void groundRing(double x, double z, double radius, float[] color, float alpha) {
        int segments = Math.max(24, Math.min(96, (int) (radius * 4)));
        double lastX = x + radius;
        double lastZ = z;
        double lastY = client.groundHeight(lastX, lastZ) + 0.2;
        for (int i = 1; i <= segments; i++) {
            double a = 2 * Math.PI * i / segments;
            double nextX = x + Math.cos(a) * radius;
            double nextZ = z + Math.sin(a) * radius;
            double nextY = client.groundHeight(nextX, nextZ) + 0.2;
            line(lastX, lastY, lastZ, nextX, nextY, nextZ, color, alpha);
            lastX = nextX;
            lastY = nextY;
            lastZ = nextZ;
        }
    }

    /** A filled disc following the ground, as quads. */
    private void disc(double x, double z, double radius, float[] color, float alpha) {
        int segments = 32;
        int rings = Math.max(2, Math.min(8, (int) (radius / 2)));
        tessellator.setColorRGBA_F(color[0], color[1], color[2], alpha);
        for (int r = 0; r < rings; r++) {
            double r0 = radius * r / rings;
            double r1 = radius * (r + 1) / rings;
            for (int i = 0; i < segments; i++) {
                double a = 2 * Math.PI * i / segments;
                double b = 2 * Math.PI * (i + 1) / segments;
                vertex(x + Math.cos(a) * r0, z + Math.sin(a) * r0);
                vertex(x + Math.cos(a) * r1, z + Math.sin(a) * r1);
                vertex(x + Math.cos(b) * r1, z + Math.sin(b) * r1);
                vertex(x + Math.cos(b) * r0, z + Math.sin(b) * r0);
            }
        }
    }

    private void vertex(double x, double z) {
        tessellator.addVertex(x, client.groundHeight(x, z) + 0.15, z);
    }

    /** The edge of the map near the camera, along the ground. */
    private void border(float alpha) {
        RtsState.GameInfo game = client.state.game;
        RtsCamera camera = client.getCamera();
        int reach = 96;
        int fromX = Math.max(game.minX, (int) camera.focusX - reach);
        int toX = Math.min(game.maxX + 1, (int) camera.focusX + reach);
        int fromZ = Math.max(game.minZ, (int) camera.focusZ - reach);
        int toZ = Math.min(game.maxZ + 1, (int) camera.focusZ + reach);
        for (int edge = 0; edge < 2; edge++) {
            double z = edge == 0 ? game.minZ : game.maxZ + 1;
            if (Math.abs(z - camera.focusZ) < reach) {
                for (int x = fromX; x < toX; x++) {
                    line(x, edgeY(x, z), z, x + 1, edgeY(x + 1, z), z, BORDER, alpha);
                }
            }
            double x = edge == 0 ? game.minX : game.maxX + 1;
            if (Math.abs(x - camera.focusX) < reach) {
                for (int zz = fromZ; zz < toZ; zz++) {
                    line(x, edgeY(x, zz), zz, x, edgeY(x, zz + 1), zz + 1, BORDER, alpha);
                }
            }
        }
    }

    private double edgeY(double x, double z) {
        return Math.max(client.groundHeight(x - 0.5, z - 0.5), client.groundHeight(x + 0.5, z + 0.5)) + 0.15;
    }

    /** See-through boxes in the shape of a building: one per run of equal-height columns along x. */
    private void ghost(RtsState.BuildingTypeInfo type, int rotation, int minX, int minZ, int footX, int footZ,
        int groundY, float[] color, float alpha) {
        int[] shape = RtsState.turnedShape(type, rotation);
        int sizeX = shape[0];
        // Cut to the footprint, for a short segment of wall.
        int endX = Math.min(sizeX, footX);
        int endZ = Math.min(shape[1], footZ);
        tessellator.setColorRGBA_F(color[0], color[1], color[2], alpha);
        for (int z = 0; z < endZ; z++) {
            int x = 0;
            while (x < endX) {
                int h = shape[2 + x + z * sizeX];
                int run = 1;
                while (x + run < endX && shape[2 + x + run + z * sizeX] == h) {
                    run++;
                }
                if (h > 0) {
                    box(minX + x, groundY + 1, minZ + z, run, Math.max(0.2, h - 1), 1);
                }
                x += run;
            }
        }
    }

    private void box(double x, double y, double z, double sx, double sy, double sz) {
        double x1 = x + sx;
        double y1 = y + sy;
        double z1 = z + sz;
        // Bottom, top, then the four sides.
        quad(x, y, z, x1, y, z, x1, y, z1, x, y, z1);
        quad(x, y1, z, x, y1, z1, x1, y1, z1, x1, y1, z);
        quad(x, y, z, x, y1, z, x1, y1, z, x1, y, z);
        quad(x, y, z1, x1, y, z1, x1, y1, z1, x, y1, z1);
        quad(x, y, z, x, y, z1, x, y1, z1, x, y1, z);
        quad(x1, y, z, x1, y1, z, x1, y1, z1, x1, y, z1);
    }

    private void quad(double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz,
        double dx, double dy, double dz) {
        tessellator.addVertex(ax, ay, az);
        tessellator.addVertex(bx, by, bz);
        tessellator.addVertex(cx, cy, cz);
        tessellator.addVertex(dx, dy, dz);
    }

    private void line(double ax, double ay, double az, double bx, double by, double bz, float[] color, float alpha) {
        tessellator.setColorRGBA_F(color[0], color[1], color[2], alpha);
        tessellator.addVertex(ax, ay, az);
        tessellator.addVertex(bx, by, bz);
    }

    private void rect(double x0, double z0, double x1, double z1, double y, float[] color, float alpha) {
        line(x0, y, z0, x1, y, z0, color, alpha);
        line(x1, y, z0, x1, y, z1, color, alpha);
        line(x1, y, z1, x0, y, z1, color, alpha);
        line(x0, y, z1, x0, y, z0, color, alpha);
    }

    /** A ring along the ground around x, z, rising and falling with it. */
    private void rangeRing(double x, double z, double radius, float alpha) {
        int segments = 72;
        double lastX = x + radius;
        double lastZ = z;
        double lastY = client.groundHeight(lastX, lastZ) + 0.15;
        for (int i = 1; i <= segments; i++) {
            double a = 2 * Math.PI * i / segments;
            double nextX = x + Math.cos(a) * radius;
            double nextZ = z + Math.sin(a) * radius;
            double nextY = client.groundHeight(nextX, nextZ) + 0.15;
            line(lastX, lastY, lastZ, nextX, nextY, nextZ, RANGE, alpha);
            lastX = nextX;
            lastY = nextY;
            lastZ = nextZ;
        }
    }

    private void ring(double x, double y, double z, double radius, float[] color, float alpha) {
        int segments = 20;
        for (int i = 0; i < segments; i++) {
            double a = 2 * Math.PI * i / segments;
            double b = 2 * Math.PI * (i + 1) / segments;
            line(
                x + Math.cos(a) * radius,
                y,
                z + Math.sin(a) * radius,
                x + Math.cos(b) * radius,
                y,
                z + Math.sin(b) * radius,
                color,
                alpha);
        }
    }

    private static float[] rgb(int color) {
        return new float[] { (color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F };
    }
}
