package com.warofthegods.client.rts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * The screen of the RTS view: it frees the mouse over the world the camera shows and draws the panels on top, like
 * the web map. Click one of your units to select it (shift-click adds, double-click selects all of them in view),
 * drag a box around several, and right-click the ground to send them there, an enemy or a mob to attack it, or one of
 * your building sites or farms, a gold mine or a tree to send workers to it. Click a building to see what it trains.
 * WASD or the
 * arrow keys (or the mouse at the window's edge) move the camera, Q and E turn it a quarter round, the wheel zooms,
 * the middle button dragged tilts and turns it, or with shift drags it along. The right button only ever gives orders,
 * however the mouse moves while it is down. V or Esc leaves.
 *
 * <p>
 * The world and the mouse are in window pixels; the panels in the scaled units Minecraft draws its screens in.
 */
public final class GuiRts extends GuiScreen {

    static final int PANEL = 0xC0101418;
    /** The size of a square icon button. */
    static final int SQUARE = 20;
    static final int GREEN = 0xFF5FDC6A;
    static final int AMBER = 0xFFF0B43C;
    static final int RED = 0xFFE8493F;
    /** Pixels around a unit, player or mob as drawn that still count as pointing at it. */
    static final double PICK_SLACK = 3;
    static final double PICK_MIN = 4;
    /** The building, unit and resource icons, one 16 pixel square each, in the order of {@link #ICON_NAMES}. */
    static final ResourceLocation ICONS = new ResourceLocation("warofthegods", "textures/gui/icons.png");
    static final List<String> ICON_NAMES = Arrays.asList(
        "town_hall",
        "house",
        "barracks",
        "storehouse",
        // No longer a building, but still a picture in icons.png.
        "quarry",
        "farm",
        "armory",
        "tower",
        "worker",
        "soldier",
        "archer",
        "tree",
        "upgrade",
        "level",
        "food",
        "wood",
        "gold",
        "sword",
        "axe",
        "pickaxe",
        "hoe",
        "wall",
        "gate",
        "white_knights_fortress",
        "black_knights_fortress",
        "white_knight",
        "black_knight",
        "tradigee",
        "sagittare",
        "archery_range",
        "stables",
        "cavalry",
        "horse",
        "favor",
        "chaos_temple",
        "monastery",
        "wizards_tower",
        "stone_circle",
        "chaos_priest",
        "monk",
        "dark_wizard",
        "zamorak_mage",
        "blue_wizard",
        "lesser_demon",
        "centaur");

    /** Icons drawn as Minecraft items in the view; icons.png has the same pictures for the web map. */
    static final Map<String, ItemStack> VANILLA_ICONS = new HashMap<>();
    /** What a market trades for gold. */
    static final String[] MARKET_GOODS = { "food", "wood" };

    static {
        VANILLA_ICONS.put("food", new ItemStack(Items.beef));
        VANILLA_ICONS.put("wood", new ItemStack(Blocks.log));
        VANILLA_ICONS.put("gold", new ItemStack(Items.gold_ingot));
        VANILLA_ICONS.put("favor", new ItemStack(Items.nether_star));
        VANILLA_ICONS.put("sword", new ItemStack(Items.iron_sword));
        VANILLA_ICONS.put("axe", new ItemStack(Items.iron_axe));
        VANILLA_ICONS.put("pickaxe", new ItemStack(Items.iron_pickaxe));
        VANILLA_ICONS.put("hoe", new ItemStack(Items.iron_hoe));
        VANILLA_ICONS.put("bridge", new ItemStack(Blocks.planks));
    }

    final RtsClient client;
    final List<Widget> widgets = new ArrayList<>();

    private int downX;
    private int downY;
    private int lastX;
    private int lastY;
    private boolean moved;
    private boolean box;
    /** Whether a right drag draws a box of enemies to attack, as it does with warriors or archers selected. */
    private boolean attackBox;
    private Widget pressedWidget;
    /** Whether the left button went down on the minimap, which then pans the camera while held. */
    private boolean minimapDrag;
    /** How far between ticks the frame being drawn is, so picking matches what is on screen. */
    float partialTicks = 1;

    /** Something on a panel: a button when it has an action, else a label or a progress bar. */
    static final class Widget {

        int x;
        int y;
        int w;
        int h;
        String text;
        String tip;
        int color = 0xFFFFFFFF;
        boolean enabled = true;
        Consumer<Boolean> action;
        /** An icon drawn before the text, or null. */
        String icon;
        /** For a progress bar, how full it is; NaN otherwise. */
        double fill = Double.NaN;
        int fillColor = GREEN;
        /** For a square button, the icon from {@link ActionIcons} it shows instead of text, else null. */
        String square;
        /** For a square button, a bar along its bottom showing how far along it is, or NaN. */
        double bar = Double.NaN;
        /** For a square button, a number in its corner, such as how many are waiting to train, or null. */
        String badge;
        /** For a square button, whether what it turns on is on, such as a prayer that is up. */
        boolean lit;
        /** The top and bottom of the panel row it is on, for telling whether the mouse is over the panel. */
        int rowTop;
        int rowBottom;

        boolean contains(int gx, int gy) {
            return gx >= x && gx < x + w && gy >= y && gy < y + h;
        }
    }

    /** What is under the mouse: a unit, a player or a mob. */
    static final class Hit {

        final String kind;
        final RtsState.Thing thing;
        final double[] position;

        Hit(String kind, RtsState.Thing thing, double[] position) {
            this.kind = kind;
            this.thing = thing;
            this.position = position;
        }
    }

    final RtsOrders orders = new RtsOrders(this);
    final RtsControlGroups groups = new RtsControlGroups(this);
    final RtsTooltips tooltips = new RtsTooltips(this);
    final RtsPanels panels = new RtsPanels(this);

    /** The font, for the parts that draw this screen. */
    FontRenderer font() {
        return fontRendererObj;
    }

    /** The item renderer, for the parts that draw this screen. */
    RenderItem items() {
        return itemRender;
    }

    GuiRts(RtsClient client) {
        this.client = client;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    // ---------------------------------------------------------------- input

    @Override
    public void handleMouseInput() {
        if (panels.camera() == null) {
            return;
        }
        int px = Mouse.getEventX();
        int py = mc.displayHeight - Mouse.getEventY() - 1;
        int button = Mouse.getEventButton();
        int wheel = Mouse.getEventDWheel();
        panels.mouseX = px;
        panels.mouseY = py;
        if (wheel != 0) {
            scroll(wheel);
        }
        if (button >= 0 && Mouse.getEventButtonState()) {
            press(px, py, button);
        } else if (button >= 0) {
            release(px, py, button);
        } else {
            drag(px, py);
        }
    }

    private void scroll(int wheel) {
        RtsCamera camera = panels.camera();
        if (isCtrlKeyDown()) {
            camera.pitch = RtsPanels.clamp(camera.pitch + (wheel > 0 ? 4 : -4), 25, 88);
        } else {
            camera.distance = Math
                .max(10, Math.min(client.maxDistance(), camera.distance * Math.pow(0.88, wheel / 120.0)));
        }
    }

    private void press(int px, int py, int button) {
        int gx = panels.guiX(px);
        int gy = panels.guiY(py);
        if (button == 0) {
            for (Widget widget : widgets) {
                if (widget.action != null && widget.contains(gx, gy)) {
                    pressedWidget = widget;
                    if (widget.enabled) {
                        mc.getSoundHandler()
                            .playSound(
                                net.minecraft.client.audio.PositionedSoundRecord
                                    .func_147674_a(new net.minecraft.util.ResourceLocation("gui.button.press"), 1.0F));
                        widget.action.accept(isShiftKeyDown());
                    }
                    return;
                }
            }
        }
        double[] onMap = panels.minimapAt(gx, gy);
        if (onMap != null && panels.downButton < 0) {
            if (button == 0) {
                minimapDrag = true;
                client.focusOn(onMap[0], onMap[1]);
            } else if (button == 1 && !client.selected.isEmpty()
                && panels.state()
                    .myTeam() != null) {
                        double y = mc.theWorld.getHeightValue((int) Math.floor(onMap[0]), (int) Math.floor(onMap[1]));
                        client.mark(onMap[0], y, onMap[1], false);
                        JsonObject body = RtsControlGroups.unitsBody(client.selected);
                        body.addProperty("x", onMap[0]);
                        body.addProperty("z", onMap[1]);
                        body.addProperty("formation", client.formation);
                        body.addProperty("queue", isShiftKeyDown());
                        client.command("units.move", body, null);
                    }
            return;
        }
        if (panels.downButton >= 0 || panels.overPanel(gx, gy)) {
            return;
        }
        panels.downButton = button;
        downX = lastX = px;
        downY = lastY = py;
        moved = false;
        box = button == 0 && client.placing == null
            && !client.lighting
            && !client.raining
            && panels.state()
                .myTeam() != null;
        attackBox = button == 1 && client.placing == null
            && !client.lighting
            && !client.raining
            && !client.selectedFighters()
                .isEmpty();
    }

    private void drag(int px, int py) {
        if (client.placing != null) {
            groups.movePlacing(px, py);
        }
        if (minimapDrag) {
            double[] onMap = panels.minimapAt(panels.guiX(px), panels.guiY(py));
            if (onMap != null) {
                client.focusOn(onMap[0], onMap[1]);
            }
            return;
        }
        if (panels.downButton < 0) {
            return;
        }
        int dx = px - lastX;
        int dy = py - lastY;
        lastX = px;
        lastY = py;
        moved = moved || Math.hypot(px - downX, py - downY) > 6;
        RtsCamera camera = panels.camera();
        if (panels.downButton == 2 && isShiftKeyDown()) {
            double blocksPerPixel = 2 * camera.distance * Math.tan(Math.toRadians(camera.fov) / 2) / mc.displayHeight;
            camera
                .pan(-dx * blocksPerPixel, dy * blocksPerPixel / Math.max(0.3, Math.sin(Math.toRadians(camera.pitch))));
            client.clampFocus();
        } else if (panels.downButton == 2 && moved) {
            camera.yaw += dx * 0.3F;
            camera.yawGoal = camera.yaw;
            camera.pitch = RtsPanels.clamp(camera.pitch + dy * 0.2F, 25, 88);
        }
    }

    private void release(int px, int py, int button) {
        if (pressedWidget != null && button == 0) {
            pressedWidget = null;
            return;
        }
        if (minimapDrag && button == 0) {
            minimapDrag = false;
            return;
        }
        if (button != panels.downButton) {
            return;
        }
        panels.downButton = -1;
        if (box && moved) {
            groups.selectIn(downX, downY, px, py, isShiftKeyDown());
        } else if (attackBox && moved && attackIn(downX, downY, px, py, isShiftKeyDown())) {
            // Done: the fighters go at the enemies in the box.
        } else if (!moved || button == 1) {
            // A right click orders the units even if the mouse slipped while it was down.
            orders.click(px, py, button, isShiftKeyDown());
        }
        box = false;
        attackBox = false;
    }

    /**
     * Sends the selected warriors and archers at the enemies drawn inside a screen rectangle, shared out among them,
     * after the enemies they were already ordered at with add. With no enemy units or players in it, at the hostile
     * mobs in it. Returns whether there was anything to attack.
     */
    private boolean attackIn(int x0, int y0, int x1, int y1, boolean add) {
        int left = Math.min(x0, x1);
        int right = Math.max(x0, x1);
        int top = Math.min(y0, y1);
        int bottom = Math.max(y0, y1);
        List<RtsState.Thing> enemies = new ArrayList<>();
        List<RtsState.Thing> mobs = new ArrayList<>();
        List<RtsState.Thing> things = new ArrayList<>(panels.state().units.values());
        things.addAll(panels.state().players.values());
        things.addAll(panels.state().mobs.values());
        for (RtsState.Thing thing : things) {
            boolean enemy = thing instanceof RtsState.UnitInfo ? panels.state()
                .isEnemyTeam(((RtsState.UnitInfo) thing).team)
                : thing instanceof RtsState.PlayerInfo && panels.state()
                    .isEnemyTeam(((RtsState.PlayerInfo) thing).team);
            boolean mob = thing instanceof RtsState.MobInfo && ((RtsState.MobInfo) thing).hostile
                && !((RtsState.MobInfo) thing).carcass;
            if (!enemy && !mob) {
                continue;
            }
            double[] at = client.positionOf(thing, 1);
            if (!client.fog.isVisible(at[0], at[2])) {
                continue;
            }
            double[] p = orders.project(at[0], at[1] + at[3] / 2, at[2]);
            if (p != null && p[0] >= left && p[0] <= right && p[1] >= top && p[1] <= bottom) {
                (enemy ? enemies : mobs).add(thing);
            }
        }
        List<RtsState.Thing> targets = enemies.isEmpty() ? mobs : enemies;
        if (targets.isEmpty()) {
            return false;
        }
        JsonObject body = RtsControlGroups.unitsBody(client.selectedFighters());
        JsonArray ids = new JsonArray();
        double x = 0;
        double y = 0;
        double z = 0;
        for (RtsState.Thing target : targets) {
            ids.add(new JsonPrimitive(target.id));
            double[] at = client.positionOf(target, 1);
            x += at[0] / targets.size();
            y += at[1] / targets.size();
            z += at[2] / targets.size();
        }
        body.add("targets", ids);
        body.addProperty("queue", add);
        client.mark(x, y, z, true);
        int count = targets.size();
        client.command(
            "units.attack",
            body,
            reply -> client.showToast("Attacking " + count + (count == 1 ? " enemy" : " enemies"), false));
        return true;
    }

    /** Starts an attack move: the next click sends the selected warriors and archers there. */
    void startAttackMove() {
        client.stopPlacing();
        client.stopLighting();
        client.attackMoving = true;
        client.raining = false;
        client.showToast("Attack move: click where to go", false);
    }

    /**
     * Starts picking where the selected archers rain arrows: the next left click, on ground the team can see and in
     * their reach; a right click starts a sustained rain instead. Escape calls it off.
     */
    void startArrowRain() {
        if (client.selectedRainers()
            .isEmpty()) {
            RtsState.TeamInfo team = panels.state()
                .myTeam();
            client.showToast(
                team != null && team.upgrades.contains("arrow_rain") ? "Select archers or Sagittare first"
                    : "Research arrow rain at the archery range first",
                true);
            return;
        }
        client.stopPlacing();
        client.stopLighting();
        client.attackMoving = false;
        client.raining = true;
        client.showToast("Arrow rain: left-click for one volley, right-click to keep it raining", false);
    }

    @Override
    protected void keyTyped(char typedChar, int key) {
        RtsCamera camera = panels.camera();
        if (camera == null) {
            return;
        }
        if (replayKey(key)) {
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            if (client.attackMoving) {
                client.attackMoving = false;
            } else if (client.raining) {
                client.raining = false;
            } else if (client.placing != null) {
                client.stopPlacing();
            } else if (client.lighting) {
                client.stopLighting();
            } else if (!client.selected.isEmpty() || client.selectedBuilding != 0) {
                client.selected.clear();
                client.selectBuildings(new ArrayList<>(), 0);
                client.changedSelection();
            } else {
                client.leave();
            }
        } else if (key >= Keyboard.KEY_1 && key <= Keyboard.KEY_0
            && panels.state()
                .myTeam() != null) {
                    // Ctrl and a number makes the selection that control group, shift and the number adds to it, and
                    // the
                    // number alone selects it, or goes to it when it is already selected.
                    int number = key == Keyboard.KEY_0 ? 0 : key - Keyboard.KEY_1 + 1;
                    if (isCtrlKeyDown()) {
                        groups.setGroup(number, false);
                    } else if (isShiftKeyDown()) {
                        groups.setGroup(number, true);
                    } else {
                        groups.recallGroup(number);
                    }
                } else
            if (key == client.toggleKey.getKeyCode()) {
                client.leave();
            } else if (key == client.teamsKey.getKeyCode()) {
                mc.displayGuiScreen(client.getLobby() != null ? new GuiLobby(client) : new GuiTeams(client));
            } else if (key == Keyboard.KEY_SPACE && !client.selectedFighters()
                .isEmpty()) {
                    startAttackMove();
                } else if (key == Keyboard.KEY_X) {
                    startArrowRain();
                } else if (key == Keyboard.KEY_Q) {
                    camera.turn(-1);
                } else if (key == Keyboard.KEY_E) {
                    camera.turn(1);
                } else if (key == Keyboard.KEY_R && client.placing != null) {
                    client.placing.rotation = (client.placing.rotation + 1) % 4;
                } else if (key == Keyboard.KEY_H) {
                    goToTownHall();
                } else if (key == Keyboard.KEY_DELETE) {
                    deleteSelection();
                } else if (key == Keyboard.KEY_SPACE) {
                    focusSelection();
                } else if (key == mc.gameSettings.keyBindChat.getKeyCode()) {
                    client.openChat("");
                } else if (key == mc.gameSettings.keyBindCommand.getKeyCode()) {
                    client.openChat("/");
                } else if (key == Keyboard.KEY_F1) {
                    mc.gameSettings.hideGUI = !mc.gameSettings.hideGUI;
                }
    }

    /** Kills the selected units of your own and destroys your selected buildings, as Delete does. */
    private void deleteSelection() {
        RtsState state = panels.state();
        List<String> units = new ArrayList<>();
        for (String id : client.selected) {
            RtsState.UnitInfo unit = state.units.get(id);
            if (unit != null && state.isMine(unit)) {
                units.add(id);
            }
        }
        RtsState.TeamInfo team = state.myTeam();
        List<RtsState.BuildingInfo> buildings = new ArrayList<>();
        for (RtsState.BuildingInfo building : client.selectedBuildingList()) {
            if (team != null && building.team.equals(team.id)) {
                buildings.add(building);
            }
        }
        if (!units.isEmpty()) {
            int count = units.size();
            client.command(
                "units.kill",
                RtsControlGroups.unitsBody(units),
                reply -> client.showToast(count == 1 ? "Unit killed" : count + " units killed", false));
            client.selected.removeAll(units);
            client.changedSelection();
        }
        if (!buildings.isEmpty()) {
            int count = buildings.size();
            client.command(
                "buildings.destroy",
                RtsControlGroups.buildingsBody(buildings),
                reply -> client.showToast(count == 1 ? "Building destroyed" : count + " buildings destroyed", false));
            client.selectBuildings(new ArrayList<>(), 0);
            client.changedSelection();
        }
    }

    void goToTownHall() {
        RtsState.TeamInfo team = panels.state()
            .myTeam();
        RtsState.BuildingInfo hall = team == null ? null
            : panels.state()
                .townHallOf(team.id);
        if (hall != null) {
            client.selectBuilding(hall.id);
            client.focusOn(hall.x + hall.sizeX / 2.0, hall.z + hall.sizeZ / 2.0);
        }
    }

    private void focusSelection() {
        double x = 0;
        double z = 0;
        int count = 0;
        for (String id : client.selected) {
            RtsState.UnitInfo unit = panels.state().units.get(id);
            if (unit != null) {
                double[] at = client.positionOf(unit, 1);
                x += at[0];
                z += at[2];
                count++;
            }
        }
        if (count > 0) {
            client.focusOn(x / count, z / count);
        }
    }

    // ---------------------------------------------------------------- drawing

    /** The keys that work a replay while watching one; whether the key was one. */
    private boolean replayKey(int key) {
        RtsState state = panels.state();
        RtsState.ReplayInfo replay = state.replay;
        if (replay == null) {
            return false;
        }
        String command;
        if (key == Keyboard.KEY_P) {
            command = replay.paused ? "/rts replay resume" : "/rts replay pause";
        } else if (key == Keyboard.KEY_LBRACKET) {
            command = "/rts replay speed " + Math.max(0.25, replay.speed / 2);
        } else if (key == Keyboard.KEY_RBRACKET) {
            command = "/rts replay speed " + Math.min(16, replay.speed * 2);
        } else if (key == Keyboard.KEY_COMMA) {
            command = "/rts replay seek -30";
        } else if (key == Keyboard.KEY_PERIOD) {
            command = "/rts replay seek +30";
        } else if (key == Keyboard.KEY_F) {
            command = "/rts seeall";
        } else if (key == Keyboard.KEY_G && !state.teams.isEmpty()) {
            int index = 0;
            for (int i = 0; i < state.teams.size(); i++) {
                if (state.teams.get(i).id.equals(replay.view)) {
                    index = i + 1;
                }
            }
            command = "/rts replay view " + state.teams.get(index % state.teams.size()).id;
        } else {
            return false;
        }
        mc.thePlayer.sendChatMessage(command);
        return true;
    }

    @Override
    public void drawScreen(int unusedX, int unusedY, float partialTicks) {
        if (panels.camera() == null) {
            return;
        }
        this.partialTicks = partialTicks;
        if (panels.mouseX < 0) {
            panels.mouseX = Mouse.getX();
            panels.mouseY = mc.displayHeight - Mouse.getY() - 1;
        }
        widgets.clear();
        // Where an arrow rain would come down, for its arcs to be drawn there.
        client.rainAim = client.raining && !panels.overPanel(panels.guiX(panels.mouseX), panels.guiY(panels.mouseY))
            ? orders.groundUnder(panels.mouseX, panels.mouseY)
            : null;
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        panels.drawLabels(partialTicks);
        if (box && moved && panels.downButton == 0) {
            int x0 = panels.guiX(Math.min(downX, panels.mouseX));
            int y0 = panels.guiY(Math.min(downY, panels.mouseY));
            int x1 = panels.guiX(Math.max(downX, panels.mouseX));
            int y1 = panels.guiY(Math.max(downY, panels.mouseY));
            drawRect(x0, y0, x1, y1, 0x2073FF80);
            panels.drawOutline(x0, y0, x1, y1, 0xE073FF80);
        }
        if (attackBox && moved && panels.downButton == 1) {
            int x0 = panels.guiX(Math.min(downX, panels.mouseX));
            int y0 = panels.guiY(Math.min(downY, panels.mouseY));
            int x1 = panels.guiX(Math.max(downX, panels.mouseX));
            int y1 = panels.guiY(Math.max(downY, panels.mouseY));
            drawRect(x0, y0, x1, y1, 0x20FF4040);
            panels.drawOutline(x0, y0, x1, y1, 0xE0FF4040);
        }
        if (mc.gameSettings.hideGUI) {
            return;
        }
        panels.drawLightArea();
        panels.drawBanner();
        panels.drawTeamPanel();
        panels.drawBar();
        panels.drawHelp();
        panels.drawMinimap();
        for (Widget widget : widgets) {
            panels.drawWidget(widget);
        }
        String toast = client.getToast();
        if (toast != null) {
            int w = fontRendererObj.getStringWidth(toast) + 12;
            int x = (width - w) / 2;
            int y = panels.barTop - 24;
            drawRect(x, y, x + w, y + 14, client.isToastBad() ? 0xD0801818 : 0xD0185028);
            fontRendererObj.drawStringWithShadow(toast, x + 6, y + 3, 0xFFFFFF);
        }
        panels.drawTips();
    }

    @Override
    public void onGuiClosed() {
        panels.downButton = -1;
    }
}
