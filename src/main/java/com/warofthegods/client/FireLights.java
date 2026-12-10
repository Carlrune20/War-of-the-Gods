package com.warofthegods.client;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Light that moves, such as a fire arrow's, for the mod's shader pack: under it, the blocks and creatures round a fire
 * arrow are lit as round a fire block. Minecraft's lightmap only knows light from blocks, so each frame the pack's
 * programs are told where the moving lights were drawn the frame before (wotgFireLights in lib/light.glsl), and they
 * light what is near as block light. Only what was drawn gives light, so an arrow hidden in the fog of war lights
 * nothing. They go nearest the camera first, arrows in flight before stuck ones, and the pack takes as many as its
 * FIRE_LIGHTS shader option says. Without the pack, or under another one, it does nothing.
 */
public final class FireLights {

    /**
     * The most lights the pack's programs can take (the top of its FIRE_LIGHTS slider), the most kept to choose them
     * from, and how far one reaches, in blocks: as far as a fire block's.
     */
    static final int MAX = 64;
    private static final int KEPT = 256;
    public static final float FIRE = 15;
    /** Added to a stuck light's distance to put it after every light still moving. */
    private static final double STUCK = 1e9;
    /** The uniforms in lib/light.glsl. */
    private static final String COUNT = "wotgFireLightCount";
    private static final String LIGHTS = "wotgFireLights";
    /** How often the programs are looked for again, as the pack may have been reloaded or changed. */
    private static final long RESCAN_NANOS = 2_000_000_000L;
    /** The highest program name looked at: OptiFine makes some dozens of programs, numbered from 1 up. */
    private static final int HIGHEST_PROGRAM = 1024;

    private static final float[] pending = new float[KEPT * 4];
    private static final double[] order = new double[KEPT];
    private static int pendingCount;
    private static final FloatBuffer upload = BufferUtils.createFloatBuffer(MAX * 4);
    private static int uploadedCount;
    private static IntBuffer programs = BufferUtils.createIntBuffer(64);
    private static long lastScan;
    private static boolean ownPack;

    private FireLights() {}

    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(new FireLights());
    }

    /**
     * A light drawn this frame at x, y, z in the world, distance blocks squared from the camera, reaching strength
     * blocks; given to the programs next frame. A stuck one, such as an arrow in the ground, goes after moving ones.
     */
    public static void add(double x, double y, double z, double distanceSq, boolean stuck, float strength) {
        if (pendingCount >= KEPT) {
            return;
        }
        order[pendingCount] = distanceSq + (stuck ? STUCK : 0);
        int i = pendingCount++ * 4;
        pending[i] = (float) x;
        pending[i + 1] = (float) y;
        pending[i + 2] = (float) z;
        pending[i + 3] = strength;
    }

    /** Puts the first of the pending lights in order, up to MAX of them, and says how many. */
    private static int sort(int count) {
        int taken = Math.min(count, MAX);
        for (int i = 0; i < taken; i++) {
            int best = i;
            for (int j = i + 1; j < count; j++) {
                if (order[j] < order[best]) {
                    best = j;
                }
            }
            if (best != i) {
                double o = order[i];
                order[i] = order[best];
                order[best] = o;
                for (int k = 0; k < 4; k++) {
                    float p = pending[i * 4 + k];
                    pending[i * 4 + k] = pending[best * 4 + k];
                    pending[best * 4 + k] = p;
                }
            }
        }
        return taken;
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        int count = pendingCount;
        pendingCount = 0;
        if (!GLContext.getCapabilities().OpenGL20) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastScan > RESCAN_NANOS) {
            lastScan = now;
            ownPack = ShaderPack.isOwnPackInUse();
            scan();
            // New programs start with no lights; tell them again.
            uploadedCount = -1;
        }
        if (!ownPack || programs.limit() == 0) {
            return;
        }
        if (count == 0 && uploadedCount == 0) {
            return;
        }
        count = sort(count);
        upload.clear();
        upload.put(pending, 0, Math.max(count, 1) * 4);
        upload.flip();
        int current = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        for (int i = 0; i < programs.limit(); i++) {
            int program = programs.get(i);
            if (!GL20.glIsProgram(program)) {
                lastScan = 0;
                continue;
            }
            GL20.glUseProgram(program);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, COUNT), count);
            if (count > 0) {
                GL20.glUniform4(GL20.glGetUniformLocation(program, LIGHTS), upload);
            }
        }
        GL20.glUseProgram(current);
        uploadedCount = count;
    }

    /**
     * Finds the shader programs that take moving lights: every linked program with the count uniform. OptiFine keeps
     * its programs' names to itself, so they are looked for among the names OpenGL hands out, which are small numbers.
     */
    private static void scan() {
        programs.clear();
        if (!ownPack) {
            programs.flip();
            return;
        }
        for (int program = 1; program <= HIGHEST_PROGRAM; program++) {
            if (!GL20.glIsProgram(program)
                || GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE
                || GL20.glGetUniformLocation(program, COUNT) < 0) {
                continue;
            }
            if (!programs.hasRemaining()) {
                IntBuffer bigger = BufferUtils.createIntBuffer(programs.capacity() * 2);
                programs.flip();
                bigger.put(programs);
                programs = bigger;
            }
            programs.put(program);
        }
        programs.flip();
    }
}
