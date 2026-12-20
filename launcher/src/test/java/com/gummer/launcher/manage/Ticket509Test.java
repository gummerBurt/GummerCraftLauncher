package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.crash.CrashAnalyzer;
import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 19.12.2026, тікет #509: Forge 26.4.1, Mouse Tweaks падає на завантаженні, мінімапу з набору відкинуто помилково. */
public class Ticket509Test {

    private static final String JAR = "MouseTweaks-forge-mc26.4-2.32.jar";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static File mod(File mods, String name, String id, String title) throws Exception {
        File jar = new File(mods, name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader=\"javafml\"\nloaderVersion=\"[67,)\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"2.32\"\ndisplayName=\"" + title + "\"\n")
                    .getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return jar;
    }

    private static String failed(String id, String title, String jar) {
        return "-- MOD " + id + " --\nDetails:\n\tMod File: /C:/Games/GummerCraft/instances/forge-26.4.1/minecraft/mods/" + jar + "\n"
                + "\tFailure message: " + title + " (" + id + ") has failed to load correctly\n"
                + "\t\tjava.lang.NoSuchMethodError: 'void net.minecraftforge.common.MinecraftForge.registerConfigScreen(java.util.function.Function)'\n";
    }

    private Instance build(String more) throws Exception {
        File dir = tmp.newFolder(), game = new File(dir, "minecraft");
        File mods = new File(game, "mods");
        assertTrue(mods.mkdirs() && new File(game, "crash-reports").mkdirs() && new File(game, ".gummer").mkdirs());
        mod(mods, JAR, "mousetweaks", "Mouse Tweaks");
        long now = System.currentTimeMillis();
        File crash = new File(game, "crash-reports/crash-2026-12-19_18.57.48-fml.txt");
        Files.write(crash.toPath(), ("---- Minecraft Crash Report ----\n\nTime: 2026-12-19 18:57:48\nDescription: Mod loading error has occurred\n\n"
                + "java.lang.Exception: Mod Loading has failed\n\nSuspected Mod: \n\tMouse Tweaks (mousetweaks), Version: 2.32\n"
                + failed("mousetweaks", "Mouse Tweaks", JAR) + more).getBytes(StandardCharsets.UTF_8));
        assertTrue(crash.setLastModified(now - 20_000));
        Files.write(new File(game, BuildDoctor.LAST_CRASH).toPath(),
                ("{\"started\":" + (now - 60_000) + ",\"ended\":" + (now - 10_000) + ",\"exit\":1}").getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("forge-26.4.1");
        i.setDir(dir);
        return i;
    }

    private static File mods(Instance i) {
        return InstanceMods.modsDir(i);
    }

    @Test
    public void enabledCulpritIsNamedWithButton() throws Exception {
        CrashAnalyzer.Diagnosis d = BuildDoctor.lastCrash(build(""));
        assertNotNull(d);
        assertEquals(JAR, d.modFile.getName());
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
    }

    @Test
    public void disabledOrRemovedCulpritIsNotRepeated() throws Exception {
        Instance i = build("");
        File jar = new File(mods(i), JAR), off = new File(mods(i), JAR + InstanceMods.DISABLED);
        assertTrue(jar.renameTo(off));
        assertNull(BuildDoctor.lastCrash(i));
        assertTrue(off.renameTo(new File(tmp.getRoot(), "gone.jar")));
        assertNull(BuildDoctor.lastCrash(i));
    }

    /** У звіті два моди, вимкнено лише один: другий ще зупинить гру, тож про виліт нагадуємо. */
    @Test
    public void secondCulpritStillOn() throws Exception {
        String other = "InventoryProfilesNext-forge-26.4-2.3.9.jar";
        Instance i = build(failed("inventoryprofilesnext", "Inventory Profiles Next", other));
        mod(mods(i), other, "inventoryprofilesnext", "Inventory Profiles Next");
        assertTrue(new File(mods(i), JAR).renameTo(new File(mods(i), JAR + InstanceMods.DISABLED)));
        assertNotNull(BuildDoctor.lastCrash(i));
    }

    @Test
    public void forgeVersionWithoutGame() {
        assertEquals("68.0.1", LoaderVersion.plain("forge", "26.4.1-68.0.1", null));
        assertEquals("47.2.0", LoaderVersion.plain("forge", "1.20.1-47.2.0", null));
        assertEquals("10.13.4.1614-1.7.10", LoaderVersion.plain("forge", "10.13.4.1614-1.7.10", null));
        assertEquals("26.0.63", LoaderVersion.plain("forge", "26.0.63", null));
        assertEquals("26.4.0.33-beta", LoaderVersion.plain("neoforge", "26.4.0.33-beta", null));
    }

    /** Xaero's Minimap вимагає Forge 67.0.6, у збірці 68.0.1. */
    @Test
    public void minimapFitsNewForge() throws Exception {
        File dir = tmp.newFolder(), mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(dir, "forge-loader.txt").toPath(), "26.4.1-68.0.1".getBytes(StandardCharsets.UTF_8));
        LoaderVersion have = LoaderVersion.ofModsDir(mods);
        assertNotNull(have);
        assertTrue(have.satisfies("67.0.6"));
        assertFalse(have.satisfies("68.0.2"));
    }

    @Test
    public void planSkipsFilesKnownToCrash() throws Exception {
        ObjectMapper m = new ObjectMapper();
        String bad = "{\"files\":[{\"filename\":\"" + JAR + "\",\"primary\":true}]}", good = "{\"files\":[{\"filename\":\"MouseTweaks-forge-mc26.4-2.33.jar\"}]}";
        assertTrue(ModSources.allBad(m.readTree("[" + bad + "]"), "26.4.1"));
        assertTrue(ModSources.allBad(m.readTree("[" + bad + "]"), "26.4"));
        assertFalse(ModSources.allBad(m.readTree("[" + good + "," + bad + "]"), "26.4.1"));
        assertFalse(ModSources.allBad(m.readTree("[" + bad + "]"), "1.21.1"));
        assertFalse(ModSources.allBad(m.readTree("[]"), "26.4.1"));
    }
}
