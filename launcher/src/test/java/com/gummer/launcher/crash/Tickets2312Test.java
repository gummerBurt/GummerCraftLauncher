package com.gummer.launcher.crash;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: тікети #594 (Forge 1.7.10, хибний «драйвер») і #600 (виліт на закритті вікна). */
public class Tickets2312Test {
    private static final String CRASH = "---- Minecraft Crash Report ----\nDescription: Ticking entity\n\n"
            + "java.lang.NoClassDefFoundError: baubles/api/expanded/BaubleExpandedSlots\n"
            + "\tat com.kentington.thaumichorizons.common.lib.EventHandlerEntity.onPlayerDeath(EventHandlerEntity.java:681)\n"
            + "\tat net.minecraft.server.MinecraftServer.run(MinecraftServer.java:427)\n\n-- System Details --\n"
            + "\tGL info: ~~ERROR~~ RuntimeException: No OpenGL context found in the current thread.\n";

    @Test
    public void serverCrashIsNotTheDriver() {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.match(CRASH, null, CRASH);
        assertEquals("modClassMissing", d.key);
        assertTrue(d.detail, d.detail.contains("thaumichorizons") && d.detail.endsWith("baubles.api.expanded.BaubleExpandedSlots"));
        // справжня відсутність OpenGL і далі «драйвер»
        assertEquals("driver", CrashAnalyzer.match("java.lang.RuntimeException: No OpenGL context found in the current thread.\n", null, null).key);
    }

    private static final String HS = "# EXCEPTION_ACCESS_VIOLATION (0xc0000005)\n# C  [atio6axx.dll+0x356fee]\n"
            + "Current thread:  JavaThread \"Ixeris Event Polling Thread\"\n"
            + "j  org.lwjgl.glfw.GLFW.glfwDestroyWindow(J)V+31 org.lwjgl.glfw@3.3.3+5\n";
    private static final String SAVED = "[23груд.2026 11:16:39.228] [Server thread/INFO] [MinecraftServer/]: ThreadedAnvilChunkStorage: All dimensions are saved\n"
            + "[23груд.2026 11:16:39.296] [Render thread/INFO] [ChunkBuilder/]: Stopping worker threads\n";

    @Test
    public void crashWhileClosingTheWindow() {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.exitCrash(false, HS, SAVED, null, null);
        assertNotNull(d);
        assertEquals("exitCrash", d.key);
        assertEquals("Ixeris", d.detail);
        assertTrue(CrashAnalyzer.onExit(d));
        assertNull(CrashAnalyzer.exitCrash(false, HS.replace("Ixeris Event Polling Thread", "Render thread"), SAVED, null, null).detail);
    }

    @Test
    public void realCrashesStay() {
        assertNull("є звіт про збій", CrashAnalyzer.exitCrash(true, HS, SAVED, null, null));
        assertNull("світ не збережено", CrashAnalyzer.exitCrash(false, HS, "[Render thread/INFO]: Loading\n", null, null));
        assertNull("впало не на закритті вікна", CrashAnalyzer.exitCrash(false, HS.replace("glfwDestroyWindow", "glfwSwapBuffers"), SAVED, null, null));
        StringBuilder played = new StringBuilder(SAVED);
        for (int i = 0; i < 80; i++) played.append("[Render thread/INFO]: playing on\n");
        assertNull("після збереження ще грали", CrashAnalyzer.exitCrash(false, HS, played.toString(), null, null));
        assertFalse(CrashAnalyzer.onExit(null));
    }
}
