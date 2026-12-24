package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 24.12.2026, тікет #626: mcwifipnp для 26.3 у грі 26.4.1, світ «завантажувався» без кінця, а гра закрилась з кодом 0. */
public class Ticket626Test {
    private static final String TRACE = "[20:20:16] [Render thread/ERROR]: Error executing task on Client\n"
            + "net.minecraft.ReportedException: mouseClicked event handler\n"
            + "\tat knot//net.minecraft.client.MouseHandler.onButton(MouseHandler.java:129)\n"
            + "\tat knot//net.minecraft.util.thread.BlockableEventLoop.doRunTask(BlockableEventLoop.java:174)\n"
            + "\tat knot//net.minecraft.client.Minecraft.run(Minecraft.java:982)\n"
            + "Caused by: java.lang.NoSuchFieldError: Class net.minecraft.commands.Commands does not have member field "
            + "'net.minecraft.server.permissions.PermissionCheck LEVEL_OWNERS'\n"
            + "\tat knot//io.github.satxm.mcwifipnp.commands.UUIDFixerCommand.register(UUIDFixerCommand.java:48)\n"
            + "\tat knot//io.github.satxm.mcwifipnp.MCWiFiPnPUnit.registerCommands(MCWiFiPnPUnit.java:37)\n"
            + "\tat knot//net.minecraft.commands.Commands.<init>(Commands.java:171)\n"
            + "\tat knot//net.minecraft.server.ReloadableServerResources.<init>(ReloadableServerResources.java:45)\n"
            + "\tat java.base/java.lang.Thread.run(Unknown Source)\n";
    private static final String BEFORE = "[20:20:02] [Render thread/INFO]: Created: 2048x2048x4 minecraft:textures/atlas/blocks.png-atlas\n";
    private static final String AFTER = "[ALSOFT] (EE) WaitForSingleObjectEx error: 0x102\n[09:20:13] [Render thread/INFO]: Stopping!\n";

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-626").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(), "{\"loader\":\"fabric\",\"loaderVersion\":\"0.18.4\",\"mc\":\"26.4.1\"}".getBytes("UTF-8"));
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, "mcwifipnp-2.1.4-26.3-fabric.jar")))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"mcwifipnp\",\"version\":\"2.1.4\",\"name\":\"LAN World Plug-n-Play\","
                    + "\"depends\":{\"minecraft\":\">=26.3-alpha.1 <27\"}}").getBytes("UTF-8"));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("io/github/satxm/mcwifipnp/commands/UUIDFixerCommand.class"));
            z.closeEntry();
        }
        Instance i = new Instance();
        i.setName("mrpack-626");
        i.setDir(dir);
        return i;
    }

    @Test
    public void namesTheMod() throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.worldStuck(build(), BEFORE + TRACE + AFTER, null);
        assertNotNull(d);
        assertEquals("worldStuck", d.key);
        assertEquals("LAN World Plug-n-Play", d.modName);
        assertEquals("mcwifipnp-2.1.4-26.3-fabric.jar", d.modFile.getName());
        assertEquals("26.3", d.modFor);
        assertEquals("26.4.1", d.gameVersion);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
    }

    /** Гравець зняв гру через диспетчер (код 1): та сама причина, а не «визначити не вдалось». */
    @Test
    public void killedGame() throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(build(), System.currentTimeMillis() - 1000, BEFORE + TRACE, 1);
        assertNotNull(d);
        assertEquals("worldStuck", d.key);
    }

    @Test
    public void worldThatLoadedIsFine() throws Exception {
        Instance i = build();
        assertNull(CrashAnalyzer.worldStuck(i, BEFORE + TRACE + "[20:20:40] [Server thread/INFO]: Starting integrated minecraft server version 26.4.1\n", null));
        // помилка кліку не під час завантаження світу
        assertNull(CrashAnalyzer.worldStuck(i, BEFORE + TRACE.replace("ReloadableServerResources", "Other"), null));
        assertNull(CrashAnalyzer.worldStuck(i, BEFORE + AFTER, null));
        assertNull(CrashAnalyzer.worldStuck(i, null, null));
    }

    @Test
    public void unknownModStillExplained() throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.worldStuck(build(), TRACE.replace("io.github.satxm.mcwifipnp", "org.nobody.thing"), null);
        assertNotNull(d);
        assertEquals("worldStuck", d.key);
        assertNull(d.modFile);
        assertEquals(CrashAnalyzer.Action.NONE, d.action);
    }
}
