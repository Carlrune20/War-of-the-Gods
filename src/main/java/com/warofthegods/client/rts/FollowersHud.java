package com.warofthegods.client.rts;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;

/**
 * Commanding the units that follow you while playing in person. A key (Left Alt unless rebound) sends them at the
 * enemy unit or building you look at, and they follow you again once it is down. In the bottom right corner of the
 * screen, an icon for each kind of unit following you shows how many of it there are.
 */
public final class FollowersHud {

    /** Blocks away an enemy can be looked at to send the followers at it. */
    private static final double REACH = 64;
    /** Pixels across each icon, and between icons and the screen's edge. */
    private static final int ICON = 20;
    private static final int GAP = 2;

    public final KeyBinding attackKey = new KeyBinding(
        "key.warofthegods.followersAttack",
        Keyboard.KEY_LMENU,
        "key.categories.warofthegods");

    private final Minecraft mc = Minecraft.getMinecraft();
    private final RtsClient client;
    /** The player's god, for the faces, and the kinds following them with how many of each, as the server last told. */
    private String faction = "saradomin";
    private final List<String> kinds = new ArrayList<>();
    private final List<Integer> counts = new ArrayList<>();

    FollowersHud(RtsClient client) {
        this.client = client;
    }

    void register() {
        ClientRegistry.registerKeyBinding(attackKey);
        FMLCommonHandler.instance()
            .bus()
            .register(this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /** Who follows the player now, from the server's followers message. */
    void receive(JsonObject message) {
        faction = message.has("faction") ? message.get("faction")
            .getAsString() : faction;
        kinds.clear();
        counts.clear();
        for (JsonElement element : message.getAsJsonArray("units")) {
            JsonObject kind = element.getAsJsonObject();
            kinds.add(
                kind.get("kind")
                    .getAsString());
            counts.add(
                kind.get("count")
                    .getAsInt());
        }
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        if (!attackKey.isPressed() || mc.currentScreen != null || mc.thePlayer == null || client.isActive()) {
            return;
        }
        if (kinds.isEmpty()) {
            say("No units are following you");
            return;
        }
        JsonObject body = new JsonObject();
        Entity looked = lookedAtEntity();
        if (looked != null) {
            body.addProperty("entity", looked.getEntityId());
        } else {
            MovingObjectPosition hit = mc.thePlayer.rayTrace(REACH, 1);
            if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
                say("Look at an enemy unit or building");
                return;
            }
            body.addProperty("x", hit.blockX);
            body.addProperty("y", hit.blockY);
            body.addProperty("z", hit.blockZ);
        }
        client.command("followers.attack", body, reply -> {
            int units = reply.has("units") ? reply.get("units")
                .getAsInt() : 0;
            say(units + (units == 1 ? " follower attacking" : " followers attacking"));
        });
    }

    /** The living thing nearest along where the player looks, nearer than any block in the way; or null. */
    private Entity lookedAtEntity() {
        Vec3 eye = mc.thePlayer.getPosition(1);
        Vec3 look = mc.thePlayer.getLook(1);
        Vec3 end = eye.addVector(look.xCoord * REACH, look.yCoord * REACH, look.zCoord * REACH);
        MovingObjectPosition block = mc.theWorld.func_147447_a(
            Vec3.createVectorHelper(eye.xCoord, eye.yCoord, eye.zCoord),
            Vec3.createVectorHelper(end.xCoord, end.yCoord, end.zCoord),
            false,
            true,
            false);
        double reach = block == null ? REACH : block.hitVec.distanceTo(eye);
        AxisAlignedBB along = mc.thePlayer.boundingBox
            .addCoord(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach)
            .expand(1, 1, 1);
        Entity best = null;
        double bestDistance = reach;
        for (Object o : mc.theWorld.getEntitiesWithinAABBExcludingEntity(mc.thePlayer, along)) {
            if (!(o instanceof EntityLivingBase) || o == mc.thePlayer.ridingEntity || !((Entity) o).isEntityAlive()) {
                continue;
            }
            Entity entity = (Entity) o;
            double border = Math.max(0.3, entity.getCollisionBorderSize());
            AxisAlignedBB box = entity.boundingBox.expand(border, border, border);
            MovingObjectPosition hit = box.calculateIntercept(eye, end);
            double distance = box.isVecInside(eye) ? 0 : hit == null ? Double.MAX_VALUE : eye.distanceTo(hit.hitVec);
            if (distance < bestDistance) {
                best = entity;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** A line over the hotbar, where the name of a record playing shows. */
    private void say(String text) {
        mc.ingameGUI.func_110326_a(text, false);
    }

    /** The icons, after the rest of the screen, while playing in person rather than in the RTS view. */
    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL || kinds.isEmpty()
            || client.isActive()
            || mc.gameSettings.hideGUI) {
            return;
        }
        ScaledResolution screen = event.resolution;
        FontRenderer font = mc.fontRenderer;
        int x = screen.getScaledWidth() - GAP - kinds.size() * (ICON + GAP);
        int y = screen.getScaledHeight() - GAP - ICON;
        for (int i = 0; i < kinds.size(); i++) {
            int left = x + i * (ICON + GAP);
            Gui.drawRect(left - 1, y - 1, left + ICON + 1, y + ICON + 1, 0x80000000);
            if (!ActionIcons.draw(ActionIcons.face(faction, kinds.get(i)), left, y, ICON)
                && !ActionIcons.draw(ActionIcons.face("saradomin", kinds.get(i)), left, y, ICON)) {
                String name = kinds.get(i)
                    .substring(
                        0,
                        Math.min(
                            2,
                            kinds.get(i)
                                .length()))
                    .toUpperCase();
                font.drawStringWithShadow(name, left + (ICON - font.getStringWidth(name)) / 2, y + 6, 0xFFFFFF);
            }
            String count = String.valueOf(counts.get(i));
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            font.drawStringWithShadow(count, left + ICON - font.getStringWidth(count), y + ICON - 8, 0xFFFFFF);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
        }
        GL11.glColor4f(1, 1, 1, 1);
    }
}
