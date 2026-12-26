package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 24.12.2026, тікети #635 (Kerria і OpenGL 4.5), #638 (у друга немає мода), #640 (драйвер не відповів Horizon). */
public class Tickets2412Test {

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-2412").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("mrpack-2412");
        i.setDir(dir);
        return i;
    }

    private static File mod(Instance i, String id, String name, String cls) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + id + ".jar");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\",\"name\":\"" + name + "\"}").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(cls));
            z.write(1);
            z.closeEntry();
        }
        return f;
    }

    private static final String ATLAS = "[15:11:04] [Render thread/INFO] [minecraft/TextureAtlas]: Created: 4096x2048x4 minecraft:textures/atlas/blocks.png-atlas\n";
    private static final String FATAL = "FATAL ERROR in native method: Thread[#47,Render thread,5,main]: No context is current or a function that is not available in the current context was called. The JVM will abort execution.\n"
            + "\tat org.lwjgl.opengl.GL45C.nglCreateTextures(org.lwjgl.opengl@3.3.3+5/Native Method)\n"
            + "\tat org.lwjgl.opengl.GL45C.glCreateTextures(org.lwjgl.opengl@3.3.3+5/GL45C.java:1901)\n";
    private static final String KERRIA = "\tat me.decce.kerria.CachedNativeImage.<init>(kerria@1.3.0+1.21.1-neoforge/CachedNativeImage.java:15)\n";
    private static final String GAME = "\tat com.mojang.blaze3d.platform.NativeImage.upload(minecraft@1.21.1/NativeImage.java:411)\n"
            + "\tat net.minecraft.client.renderer.texture.SpriteContents.upload(minecraft@1.21.1/SpriteContents.java:132)\n";

    private static CrashAnalyzer.Diagnosis gl(Instance i, String console) {
        return CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, console, -1073740791);
    }

    @Test
    public void modCallsNewerOpenGl() throws Exception {
        Instance i = build();
        File kerria = mod(i, "kerria", "Kerria", "me/decce/kerria/CachedNativeImage.class");
        CrashAnalyzer.Diagnosis d = gl(i, ATLAS + FATAL + KERRIA + GAME);
        assertEquals("modStack", d.key);
        assertEquals("Kerria", d.modName);
        assertEquals(kerria, d.modFile);
    }

    /** Вікна ще не було, або функцію викликала сама гра: драйвер, як і раніше. */
    @Test
    public void driverStaysDriver() throws Exception {
        Instance i = build();
        mod(i, "kerria", "Kerria", "me/decce/kerria/CachedNativeImage.class");
        assertEquals("driver", gl(i, FATAL + KERRIA + GAME).key);
        assertEquals("driver", gl(i, ATLAS + FATAL + GAME).key);
    }

    private static String payload(String error) {
        return "---- Minecraft Crash Report ----\n\nDescription: Ticking entity\n\n" + error + "\n"
                + "\tat TRANSFORMER/neoforge@21.1.265/net.neoforged.neoforge.network.registration.NetworkRegistry.checkPacket(NetworkRegistry.java:451) ~[neoforge-21.1.265-universal.jar%23416!/:?] {re:mixin}\n"
                + "\tat TRANSFORMER/enhancedvisuals@1.8.34/team.creative.enhancedvisuals.common.event.EVEvents.damage(EVEvents.java:64) ~[EnhancedVisuals.jar%23495!/:1.8.34] {re:mixin}\n\n"
                + "A detailed walkthrough of the error, its code path and all known details is as follows:\n\n"
                + "-- Entity being ticked --\n\tEntity's Exact location: 18.33, -11.00, -69.50\n";
    }

    private static CrashAnalyzer.Diagnosis crash(Instance i, String report) throws Exception {
        File dir = new File(i.getDir(), "minecraft/crash-reports");
        assertTrue(dir.mkdirs());
        Files.write(new File(dir, "crash-2026-12-24_15.09.50-server.txt").toPath(), report.getBytes(StandardCharsets.UTF_8));
        return CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, "", -1);
    }

    @Test
    public void friendWithoutTheMod() throws Exception {
        Instance i = build();
        File ev = mod(i, "enhancedvisuals", "EnhancedVisuals", "team/creative/enhancedvisuals/X.class");
        CrashAnalyzer.Diagnosis d = crash(i, payload("java.lang.UnsupportedOperationException: Payload enhancedvisuals:1s may not be sent to the client!"));
        assertEquals("friendLacksMod", d.key);
        assertEquals("EnhancedVisuals", d.modName);
        assertEquals(ev, d.modFile);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
    }

    @Test
    public void otherTickingEntityIsNotIt() throws Exception {
        assertNotEquals("friendLacksMod", crash(build(), payload("java.lang.NullPointerException: x")).key);
    }

    @Test
    public void horizonDriverDidNotAnswer() {
        String line = "Horizon could not get a graphics device: the graphics driver stopped answering while the game was picking a GPU (30s). Update your GPU driver";
        assertTrue(CrashAnalyzer.horizonNoAnswer("Horizon renderer: asking Vulkan for a graphics device\n" + line + "\n"));
        assertFalse(CrashAnalyzer.horizonNoAnswer("Horizon renderer: asking Vulkan for a graphics device\n"));
        assertFalse(CrashAnalyzer.horizonNoAnswer(null));
    }

    /** 25.12.2026, тікет #668: драйвер скинув відеокарту посеред гри. */
    @Test
    public void horizonLostTheGraphicsCard() {
        String lost = "Horizon: first frame after 59 ms%nHorizon renderer: the graphics device was lost (Unknown: Unexpected error variant (driver implementation is at fault))%n"
                .replace("%n", "@").replace('@', (char) 10);
        String rebuilt = lost + "Horizon: rebuilding the renderer after graphics device loss" + (char) 10 + "Horizon renderer: device ready; configuring the surface";
        assertTrue(CrashAnalyzer.horizonDeviceLost(rebuilt));
        assertFalse("гра пішла далі", CrashAnalyzer.horizonDeviceLost(rebuilt + (char) 10 + "Horizon: first frame after 40 ms"));
        assertFalse(CrashAnalyzer.horizonDeviceLost("Horizon: first frame after 59 ms"));
        assertFalse(CrashAnalyzer.horizonDeviceLost(null));
    }
}
