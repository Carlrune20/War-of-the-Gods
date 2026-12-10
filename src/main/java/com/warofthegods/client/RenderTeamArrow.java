package com.warofthegods.client;

import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderArrow;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.util.IIcon;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import com.warofthegods.unit.EntityTeamArrow;

/**
 * Draws a unit's arrow as an arrow, and an axe a goblin threw as an axe turning end over end as it flies. A fire arrow
 * flies in flames drawn at full brightness; under shaders they go through the pack's glow, so they bloom, and light
 * what they pass as a fire block would ({@link FireLights}).
 */
public class RenderTeamArrow extends RenderArrow {

    /** Degrees the axe turns each tick. */
    private static final float SPIN = 40;
    private static final float AXE_SIZE = 0.7F;
    /** Under this far a tick, squared, an arrow counts as stuck in the ground. */
    private static final double STUCK_SPEED_SQ = 0.01;

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partialTicks) {
        EntityTeamArrow arrow = (EntityTeamArrow) entity;
        if (!arrow.isAxe()) {
            super.doRender(entity, x, y, z, yaw, partialTicks);
            if (arrow.isFlaming()) {
                renderFlames(arrow, x, y, z, partialTicks);
            }
            return;
        }
        IIcon icon = Items.iron_axe.getIconFromDamage(0);
        if (icon == null) {
            return;
        }
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        // Turned to face along its flight, as an arrow is, then end over end in the upright plane it flies in.
        GL11.glRotatef(
            arrow.prevRotationYaw + (arrow.rotationYaw - arrow.prevRotationYaw) * partialTicks - 90,
            0,
            1,
            0);
        GL11.glRotatef(-(arrow.ticksExisted + partialTicks) * SPIN, 0, 0, 1);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glScalef(AXE_SIZE, AXE_SIZE, AXE_SIZE);
        GL11.glTranslatef(-0.5F, -0.5F, 0.03125F);
        bindTexture(TextureMap.locationItemsTexture);
        ItemRenderer.renderItemIn2D(
            Tessellator.instance,
            icon.getMaxU(),
            icon.getMinV(),
            icon.getMinU(),
            icon.getMaxV(),
            icon.getIconWidth(),
            icon.getIconHeight(),
            0.0625F);
        GL11.glDisable(GL12.GL_RESCALE_NORMAL);
        GL11.glPopMatrix();
    }

    /**
     * The flames round a fire arrow, as Minecraft draws a burning entity's, but at full brightness: the entities'
     * program under shaders lights them by the dark around them. Under shaders they are drawn as a glow, as a demon's
     * eyes are, so the pack makes them shine and bloom.
     */
    private void renderFlames(EntityTeamArrow arrow, double x, double y, double z, float partialTicks) {
        double dx = arrow.posX - arrow.lastTickPosX;
        double dy = arrow.posY - arrow.lastTickPosY;
        double dz = arrow.posZ - arrow.lastTickPosZ;
        FireLights.add(
            arrow.lastTickPosX + dx * partialTicks,
            arrow.lastTickPosY + dy * partialTicks,
            arrow.lastTickPosZ + dz * partialTicks,
            x * x + y * y + z * z,
            dx * dx + dy * dy + dz * dz < STUCK_SPEED_SQ,
            FireLights.FIRE);
        boolean glow = ShaderPack.programInUse();
        float lastX = OpenGlHelper.lastBrightnessX;
        float lastY = OpenGlHelper.lastBrightnessY;
        if (glow) {
            Glow.begin(true);
        } else {
            GL11.glDisable(GL11.GL_LIGHTING);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
        }
        bindTexture(TextureMap.locationBlocksTexture);
        IIcon first = Blocks.fire.getFireIcon(0);
        IIcon second = Blocks.fire.getFireIcon(1);
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        float size = arrow.width * 1.4F;
        GL11.glScalef(size, size, size);
        float halfWidth = 0.5F;
        float height = arrow.height / size;
        float below = (float) (arrow.posY - arrow.boundingBox.minY);
        GL11.glRotatef(-renderManager.playerViewY, 0, 1, 0);
        GL11.glTranslatef(0, 0, -0.3F + (int) height * 0.02F);
        GL11.glColor4f(1, 1, 1, 1);
        float depth = 0;
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        for (int i = 0; height > 0; i++) {
            IIcon icon = i % 2 == 0 ? first : second;
            float minU = icon.getMinU();
            float maxU = icon.getMaxU();
            if (i / 2 % 2 == 0) {
                float swap = maxU;
                maxU = minU;
                minU = swap;
            }
            tessellator.addVertexWithUV(halfWidth, -below, depth, maxU, icon.getMaxV());
            tessellator.addVertexWithUV(-halfWidth, -below, depth, minU, icon.getMaxV());
            tessellator.addVertexWithUV(-halfWidth, 1.4F - below, depth, minU, icon.getMinV());
            tessellator.addVertexWithUV(halfWidth, 1.4F - below, depth, maxU, icon.getMinV());
            height -= 0.45F;
            below -= 0.45F;
            halfWidth *= 0.9F;
            depth += 0.03F;
        }
        tessellator.draw();
        GL11.glPopMatrix();
        if (glow) {
            Glow.end();
        } else {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lastX, lastY);
            GL11.glEnable(GL11.GL_LIGHTING);
        }
    }
}
