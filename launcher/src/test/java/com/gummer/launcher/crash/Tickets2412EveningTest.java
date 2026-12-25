package com.gummer.launcher.crash;

import com.gummer.launcher.support.DisconnectReport;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 24.12.2026 увечері: #647 (файл із великою літерою без власника), #649 (зайнятий файл, стара Java), #650 (регістр ніка). */
public class Tickets2412EveningTest {

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-2412e").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("mrpack-2412e");
        i.setDir(dir);
        return i;
    }

    private static File mod(Instance i, String id) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + id + ".jar");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1\"\ndisplayName=\"" + id + "\"\n")
                    .getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return f;
    }

    private static String busy(String why) {
        return "java.lang.NoClassDefFoundError: net/minecraft/nbt/NBTTagCompound\n"
                + "\tat net.minecraft.block.Block.func_149671_p(Block.java:355) ~[aji.class:?]\n"
                + "Caused by: java.lang.ClassNotFoundException: net.minecraft.nbt.NBTTagCompound\n"
                + "\tat net.minecraft.launchwrapper.LaunchClassLoader.findClass(LaunchClassLoader.java:191) ~[launchwrapper-1.12.jar:?]\n"
                + "Caused by: java.io.FileNotFoundException: asm\\ccl_modular\\dh.txt (" + why + ")\n"
                + "\tat java.io.FileOutputStream.open0(Native Method) ~[?:1.8.0_442]\n";
    }

    @Test
    public void busyFileOnOldJava() throws Exception {
        for (String why : new String[]{"Процесс не может получить доступ к файлу, так как этот файл занят другим процессом",
                "The process cannot access the file because it is being used by another process"}) {
            CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(build(), System.currentTimeMillis() - 1000, busy(why), 1);
            assertEquals("fileBusy", d.key);
            assertEquals("dh.txt", d.detail);
        }
    }

    /** Файлу справді немає: це не «зайнятий». */
    @Test
    public void missingFileIsNotBusy() throws Exception {
        assertNotEquals("fileBusy", CrashAnalyzer.analyze(build(), System.currentTimeMillis() - 1000,
                busy("The system cannot find the file specified"), 1).key);
    }

    private static final String BAD_NAME = "---- Minecraft Crash Report ----\n\nDescription: mouseClicked event handler\n\n"
            + "net.minecraft.ResourceLocationException: Non [a-z0-9/._-] character in path of location: create:recipes/sequenced_assembly/PCI.json.mcmeta\n"
            + "\tat net.minecraft.resources.ResourceLocation.m_245185_(ResourceLocation.java:242) ~[client-1.20.1-srg.jar:?] {}\n"
            + "\tat net.minecraft.server.packs.resources.FallbackResourceManager.m_10624_(FallbackResourceManager.java:150) ~[client-1.20.1-srg.jar:?] {}\n\n"
            + "A detailed walkthrough of the error, its code path and all known details is as follows:\n";

    @Test
    public void badNameWithoutOwner() throws Exception {
        Instance i = build();
        mod(i, "aaa_particles");
        assertNull(CrashAnalyzer.badFileName(i, BAD_NAME, null));
        File fix = mod(i, "modernfix");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.badFileName(i, BAD_NAME, null);
        assertEquals("badFileNameFix", d.key);
        assertEquals(fix, d.modFile);
        assertEquals("create", d.detail);
    }

    @Test
    public void registeredNickInAnotherCase() {
        String log = "[19:19:22] [Render thread/INFO]: Connecting to play.gummercraft.fun, 25565\n";
        DisconnectReport r = DisconnectReport.savedCaseInLog(log, "tornado_63", "Tornado_63");
        assertNotNull(r);
        assertTrue(r.isOurServer());
        assertArrayEquals(new String[]{"tornado_63", "Tornado_63"}, DisconnectReport.savedCase("play.gummercraft.fun:25565", "tornado_63", "Tornado_63"));
        assertNull(DisconnectReport.savedCaseInLog(log, "tornado_63", "tornado_63"));
        assertNull(DisconnectReport.savedCaseInLog(log, "other", "Tornado_63"));
        assertNull(DisconnectReport.savedCaseInLog(log, null, "Tornado_63"));
        assertNull(DisconnectReport.savedCaseInLog("[19:19:22] [x]: Loaded 16 particles\n", "tornado_63", "Tornado_63"));
        assertNull(DisconnectReport.savedCase("mc.minepix.net", "tornado_63", "Tornado_63"));
        assertNull(DisconnectReport.savedCase("notgummercraft.fun", "tornado_63", "Tornado_63"));
    }
}
