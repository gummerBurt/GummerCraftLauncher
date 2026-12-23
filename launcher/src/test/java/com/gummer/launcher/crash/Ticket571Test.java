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

/**
 * 21.12.2026, тікети #571 і #572: DawnCraft на Forge 1.18.2-40.2.17 падав ще до вікна гри після того, як гра з другом
 * встановила e4mc 6.2.3 з вкладеним mixinextras-forge (Forge до 40.3.10 не бере версію бібліотеки з двох копій).
 */
public class Ticket571Test {
    private static File build(String forge, String mc, String e4mc) throws Exception {
        File dir = Files.createTempDirectory("gc-571").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                ("{\"loader\":\"forge\",\"loaderVersion\":\"" + forge + "\",\"mc\":\"" + mc + "\"}").getBytes("UTF-8"));
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, "e4mc-forge-" + e4mc + ".jar")))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader = \"javafml\"\nloaderVersion = \"*\"\nlicense = \"MIT\"\n[[mods]]\nmodId = \"e4mc\"\nversion = \"" + e4mc
                    + "\"\ndisplayName = \"e4mc\"\n").getBytes("UTF-8"));
            z.closeEntry();
        }
        return dir;
    }

    private static boolean fits(String forge, String mc, String e4mc) throws Exception {
        File mods = new File(build(forge, mc, e4mc), "minecraft/mods");
        LoaderVersion lv = LoaderVersion.ofModsDir(mods);
        assertNotNull(lv);
        return lv.fits(ModInfo.of(mods.listFiles()[0]), mods);
    }

    @Test
    public void newE4mcNeedsForge40310() throws Exception {
        assertFalse(fits("1.18.2-40.2.17", "1.18.2", "6.2.3"));
        assertFalse(fits("1.18.2-40.3.9", "1.18.2", "6.0.6"));
        assertTrue(fits("1.18.2-40.2.17", "1.18.2", "6.0.5"));
        assertTrue(fits("1.18.2-40.3.10", "1.18.2", "6.2.3"));
        assertTrue(fits("1.19.2-43.2.0", "1.19.2", "6.2.3"));
    }

    private static final String CONSOLE = "[22:05:10] [main/INFO] [ne.mi.fm.lo.mo.JarInJarDependencyLocator/]: No dependencies to load found. Skipping!\n"
            + "Exception in thread \"main\" java.lang.IndexOutOfBoundsException: Index: 0\n"
            + "\tat java.base/java.util.Collections$EmptyList.get(Unknown Source)\n"
            + "\tat MC-BOOTSTRAP/fmlloader@1.18.2-40.2.17/net.minecraftforge.fml.loading.UniqueModListBuilder.getVersion(UniqueModListBuilder.java:119)\n"
            + "\tat MC-BOOTSTRAP/fmlloader@1.18.2-40.2.17/net.minecraftforge.fml.loading.UniqueModListBuilder.selectNewestModInfo(UniqueModListBuilder.java:108)\n"
            + "\tat MC-BOOTSTRAP/fmlloader@1.18.2-40.2.17/net.minecraftforge.fml.loading.UniqueModListBuilder.buildUniqueList(UniqueModListBuilder.java:45)\n"
            + "\tat MC-BOOTSTRAP/cpw.mods.modlauncher@9.1.3/cpw.mods.modlauncher.Launcher.main(Launcher.java:77)\n";

    @Test
    public void crashNamesForge() throws Exception {
        File dir = build("1.18.2-40.2.17", "1.18.2", "6.2.3");
        Instance i = new Instance();
        i.setName("mrpack-dawncraft-echoes-of-legends");
        i.setDir(dir);
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, CONSOLE, 1);
        assertNotNull(d);
        assertEquals("loaderTooOld", d.key);
        assertEquals("forge", d.loader);
        assertEquals("40.3.10", d.loaderNeed);
    }

    @Test
    public void fixedForgeIsNotBlamed() {
        assertFalse(CrashAnalyzer.umlbOld(CONSOLE.replace("40.2.17", "40.3.10")));
        assertTrue(CrashAnalyzer.umlbOld(CONSOLE));
    }
}
