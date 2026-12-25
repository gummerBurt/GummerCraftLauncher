package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 24.12.2026, тікет #642: From The Fog, файл з великою літерою, ModernFix і AAA Particles. */
public class Ticket642Test {

    private static final String FILE = "textures/item/renders/player/8bit_Librarian.png";

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-642").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("forge-1.20.1");
        i.setDir(dir);
        return i;
    }

    private static File mod(Instance i, String id, String name, String entry) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + id + ".jar");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1\"\ndisplayName=\"" + name + "\"\n").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(entry));
            z.write(1);
            z.closeEntry();
        }
        return f;
    }

    private static String report(String frame) {
        return "---- Minecraft Crash Report ----\n\nDescription: Rendering overlay\n\n"
                + "net.minecraft.ResourceLocationException: Non [a-z0-9/._-] character in path of location: watching:" + FILE + ".mcmeta\n"
                + "\tat net.minecraft.resources.ResourceLocation.m_245185_(ResourceLocation.java:242) ~[client-1.20.1-srg.jar%23298!/:?] {re:mixin}\n"
                + "\tat " + frame + " ~[client-1.20.1-srg.jar%23298!/:?] {re:classloading}\n\n"
                + "A detailed walkthrough of the error, its code path and all known details is as follows:\n";
    }

    private static final String LIST = "net.minecraft.server.packs.resources.FallbackResourceManager.m_10624_(FallbackResourceManager.java:150)";

    @Test
    public void turnsOffModernFix() throws Exception {
        Instance i = build();
        mod(i, "watching", "From The Fog", "assets/watching/" + FILE);
        mod(i, "aaa_particles", "AAA Particles", "a.txt");
        File fix = mod(i, "modernfix", "ModernFix", "b.txt");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.badFileName(i, report(LIST), null);
        assertEquals("badFileNameFix", d.key);
        assertEquals("From The Fog", d.detail);
        assertEquals(fix, d.modFile);
        assertEquals("ModernFix", d.modName);
    }

    /** Без ModernFix поруч винен сам файл мода. */
    @Test
    public void turnsOffOwner() throws Exception {
        Instance i = build();
        File fog = mod(i, "watching", "From The Fog", "assets/watching/" + FILE);
        mod(i, "aaa_particles", "AAA Particles", "a.txt");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.badFileName(i, report(LIST), null);
        assertEquals("badFileName", d.key);
        assertEquals(fog, d.modFile);
    }

    @Test
    public void otherCasesUntouched() throws Exception {
        Instance i = build();
        assertNull("файла немає в жодному моді", CrashAnalyzer.badFileName(i, report(LIST), null));
        mod(i, "watching", "From The Fog", "assets/watching/" + FILE);
        assertNull("назву склав код мода", CrashAnalyzer.badFileName(i, report("some.mod.Code.run(Code.java:1)"), null));
        assertNull(CrashAnalyzer.badFileName(i, null, null));
    }
}
