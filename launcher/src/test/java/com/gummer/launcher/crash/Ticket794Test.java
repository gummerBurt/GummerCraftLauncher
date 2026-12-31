/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 31.12.2026, тікет #794: Fabric 1.21.11, гравець вийшов з меню, а FlexVisuals понад 15 с дописував налаштування. */
public class Ticket794Test {

    private static final String STACK = "\tat java.base@21.0.13.1/java.nio.file.Files.writeString(Unknown Source)\n"
            + "\tat knot//net.flexvisuals.config.ProfileManager.write(ProfileManager.java:216)\n"
            + "\tat knot//net.flexvisuals.config.AutoSaver.shutdown(AutoSaver.java:58)\n"
            + "\tat knot//net.minecraft.class_310.method_1490(class_310.java:1256)\n"
            + "\tat knot//net.minecraft.client.main.Main.main(Main.java:255)\n\n\n"
            + "A detailed walkthrough of the error, its code path and all known details is as follows:\n"
            + "\tFabric Mods: \n\t\tferritecore: FerriteCore 8.2.0\n\t\tflexvisuals: FlexVisuals 1.0.0\n\t\tminecraft: Minecraft 1.21.11\n";
    private static final String HANG = "---- Minecraft Crash Report ----\n\nTime: 2026-12-31 13:27:28\nDescription: Client shutdown\n\njava.lang.Error: Watchdog\n" + STACK;
    private static final String CRASH = "---- Minecraft Crash Report ----\n\nTime: 2026-12-31 13:27:28\nDescription: Unexpected error\n\njava.lang.IllegalStateException: x\n" + STACK;
    private static final String MENU = "[13:25:40] [Render thread/WARN]: Client disconnected with reason: x\n[13:26:21] [Render thread/INFO]: Stopping!\n";
    private static final String OWN = "[13:20:00] [Render thread/INFO]: Starting integrated minecraft server version 1.21.11\n[13:20:09] [Server thread/INFO]: Steve joined the game\n";

    private static Instance build(String... mods) throws Exception {
        File dir = Files.createTempDirectory("gc-794").toFile();
        File m = new File(dir, "minecraft/mods");
        assertTrue(m.mkdirs());
        for (String id : mods) {
            try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(m, id + ".jar").toPath()))) {
                z.putNextEntry(new ZipEntry("fabric.mod.json"));
                z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\",\"name\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8));
                z.putNextEntry(new ZipEntry("net/" + id + "/config/ProfileManager.class"));
                z.write(1);
            }
        }
        Instance i = new Instance();
        i.setName("fabric-1.21.11");
        i.setLocal(true);
        i.setInstalled(true);
        i.setDir(dir);
        return i;
    }

    private static void report(Instance i, String text) throws Exception {
        File f = new File(i.getContentDir(), "crash-reports/crash-2026-12-31_13.27.10-client.txt");
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void slowExitIsNotACrash() {
        assertEquals("exitHang", CrashAnalyzer.exitHang(HANG, null, MENU, 1, null).key);
        assertEquals("exitHang", CrashAnalyzer.exitHang(HANG, MENU, null, 1, null).key);
        assertEquals("exitHang", CrashAnalyzer.exitHang(HANG, null, OWN + "[13:26:00] [Server thread/INFO]: ThreadedAnvilChunkStorage: All dimensions are saved\n" + MENU, 1, null).key);
    }

    /** Чи встиг зберегтись світ, не видно: «Світ збережено» не казати. */
    @Test
    public void unsavedWorldStaysACrash() {
        assertNull(CrashAnalyzer.exitHang(HANG, null, OWN + MENU, 1, null));
        assertNull(CrashAnalyzer.exitHang(HANG, null, "[13:26:00] [Server thread/INFO]: Steve has made the advancement [Diamonds!]\n" + MENU, 1, null));
        assertNull(CrashAnalyzer.exitHang(HANG + "\tServer Running: true\n", null, MENU, 1, null));
        assertNull(CrashAnalyzer.exitHang(HANG, null, "[13:25:40] [Render thread/INFO]: Loading\n", 1, null));
        assertNull(CrashAnalyzer.exitHang(HANG, null, null, 1, null));
        assertNull(CrashAnalyzer.exitHang(CRASH, null, MENU, 1, null));
    }

    /** Винний мод видалено зовсім: старий виліт більше не «Причину визначити не вдалось». */
    @Test
    public void removedModClosesTheOldCrash() throws Exception {
        Instance gone = build("ferritecore");
        report(gone, CRASH);
        assertTrue(CrashAnalyzer.culpritOff(gone, 0));
        Instance there = build("ferritecore", "flexvisuals");
        report(there, CRASH);
        assertFalse(CrashAnalyzer.culpritOff(there, 0));
    }

    /** Зниклий мод, якого в стеку немає, нічого не доводить. */
    @Test
    public void otherRemovedModKeepsTheCrash() throws Exception {
        Instance i = build("flexvisuals");
        report(i, CRASH.replace("net.flexvisuals.config", "net.other.config"));
        assertFalse(CrashAnalyzer.culpritOff(i, 0));
    }
}
