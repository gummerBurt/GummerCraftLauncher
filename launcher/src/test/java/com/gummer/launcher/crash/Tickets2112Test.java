package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 21.12.2026, тікет #557: Prominence II без FTB Quests падає на Create Questing, а вікно казало «Файли гри пошкоджені». */
public class Tickets2112Test {
    private static final String CRASH = "---- Minecraft Crash Report ----\n\nTime: 2026-12-21 06:25:43\nDescription: Initializing game\n\n"
            + "java.lang.RuntimeException: Could not execute entrypoint stage 'main' due to errors, provided by '%s' at 'a.b.C'!\n"
            + "\tat app//net.fabricmc.loader.impl.FabricLoaderImpl.lambda$invokeEntrypoints$0(FabricLoaderImpl.java:413)\n"
            + "Caused by: java.lang.NoClassDefFoundError: %s\n"
            + "\tat java.base/java.lang.ClassLoader.defineClass1(Native Method)\n"
            + "Caused by: java.lang.ClassNotFoundException: %s\n";

    private static CrashAnalyzer.Diagnosis run(String mod, String cls) throws Exception {
        File dir = Files.createTempDirectory("gc-2112").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        Instance i = new Instance();
        i.setName("mrpack-prominence-ii-hasturian-era");
        i.setDir(dir);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(dir, "minecraft/mods/Create_Questing-FABRIC-1.20.1-1.0.0.jar")))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write("{\"schemaVersion\":1,\"id\":\"create_questing\",\"name\":\"Create Questing\",\"version\":\"1.0.0\",\"depends\":{\"ftbquests\":\"*\"}}".getBytes("UTF-8"));
            z.closeEntry();
        }
        long at = System.currentTimeMillis() - 1000;
        Files.write(new File(dir, "minecraft/crash-reports/crash-2026-12-21_06.25.43-client.txt").toPath(),
                String.format(CRASH, mod, cls, cls.replace('/', '.')).getBytes("UTF-8"));
        return CrashAnalyzer.analyze(i, at, "", -1);
    }

    @Test
    public void createQuestingNeedsFtbQuests() throws Exception {
        CrashAnalyzer.Diagnosis d = run("create_questing", "dev/ftb/mods/ftblibrary/ui/Theme");
        assertNotNull(d);
        assertEquals("missingDep", d.key);
        assertTrue(d.detail, d.detail.contains("Create Questing") && d.detail.contains("ftbquests"));
    }

    @Test
    public void otherModsNameTheFtbMod() throws Exception {
        CrashAnalyzer.Diagnosis d = run("some_mod", "dev/ftb/mods/ftbteams/api/Team");
        assertNotNull(d);
        assertEquals("missingDep", d.key);
        assertTrue(d.detail, d.detail.contains("ftbteams"));
    }

    @Test
    public void otherClassesAsBefore() throws Exception {
        CrashAnalyzer.Diagnosis d = run("some_mod", "com/example/Thing");
        assertNotNull(d);
        assertNotEquals("missingDep", d.key);
    }
}
