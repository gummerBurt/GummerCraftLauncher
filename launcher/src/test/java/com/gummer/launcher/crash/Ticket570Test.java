package com.gummer.launcher.crash;

import com.gummer.launcher.manage.LoaderVersion;
import com.gummer.launcher.manage.ModInfo;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 21.12.2026, тікет #570: Embeddium для 1.19.2 потребує Forge 43.1.24, а в збірці 43.0.11. */
public class Ticket570Test {
    private static File build(String forge, String version) throws Exception {
        File dir = Files.createTempDirectory("gc-570").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                ("{\"loader\":\"forge\",\"loaderVersion\":\"" + forge + "\",\"mc\":\"1.19.2\"}").getBytes("UTF-8"));
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, "embeddium-" + version + ".jar")))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader=\"javafml\"\nloaderVersion=\"[39,)\"\nlicense=\"LGPL-3.0-only\"\n[[mods]]\nmodId=\"embeddium\"\nversion=\"" + version
                    + "\"\ndisplayName=\"Embeddium\"\n").getBytes("UTF-8"));
            z.closeEntry();
        }
        return dir;
    }

    private static boolean fits(String forge, String version) throws Exception {
        File dir = build(forge, version);
        File mods = new File(dir, "minecraft/mods");
        LoaderVersion lv = LoaderVersion.ofModsDir(mods);
        assertNotNull(lv);
        return lv.fits(ModInfo.of(mods.listFiles()[0]), mods);
    }

    @Test
    public void embeddiumNeedsNewerForge() throws Exception {
        assertFalse(fits("1.19.2-43.0.11", "0.3.18.1+mc1.19.2"));
        assertFalse(fits("1.19.2-43.1.23", "0.3.0+mc1.19.2"));
        assertTrue(fits("1.19.2-43.1.24", "0.3.18.1+mc1.19.2"));
        assertTrue(fits("1.19.2-43.5.0", "0.3.18.1+mc1.19.2"));
        assertTrue(fits("1.19.2-43.0.11", "0.3.31+mc1.20.1"));
    }

    @Test
    public void crashNamesForge() throws Exception {
        File dir = build("1.19.2-43.0.11", "0.3.18.1+mc1.19.2");
        Instance i = new Instance();
        i.setName("mrpack-the-notjen-pack");
        i.setDir(dir);
        long at = System.currentTimeMillis() - 1000;
        Files.write(new File(dir, "minecraft/crash-reports/crash-2026-12-21_19.59.22-client.txt").toPath(),
                ("---- Minecraft Crash Report ----\n\nTime: 2026-12-21 19:59:22\nDescription: Encountered exception while building chunk meshes\n\n"
                        + "java.lang.NoSuchMethodError: 'boolean net.minecraft.client.renderer.block.model.BakedQuad.hasAmbientOcclusion()'\n"
                        + "\tat me.jellysquid.mods.sodium.client.render.pipeline.BlockRenderer.renderQuadList(BlockRenderer.java:154) ~[embeddium-0.3.18.1+mc1.19.2.jar%23176!/:?] {re:classloading}\n"
                        + "\nMinecraft Version: 1.19.2\n").getBytes("UTF-8"));
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, at, "", -1);
        assertNotNull(d);
        assertEquals("loaderTooOld", d.key);
        assertEquals("forge", d.loader);
        assertEquals("43.1.24", d.loaderNeed);
    }
}
