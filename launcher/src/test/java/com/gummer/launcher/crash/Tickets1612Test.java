package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 16.12.2026: тікети #445 (ClassCastException у Player Emotes) і #450 (незаповнений шаблон у Glow Trims). */
public class Tickets1612Test {

    private static Instance instance() throws Exception {
        File dir = Files.createTempDirectory("gc-1612").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        assertTrue(new File(dir, "minecraft/logs").mkdirs());
        Instance i = new Instance();
        i.setName("t");
        i.setDir(dir);
        return i;
    }

    private static File jar(Instance i, String name, String entry, String text) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(text.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return f;
    }

    private static String cast(String mod, String other) {
        return "---- Minecraft Crash Report ----\n\nDescription: Initializing game\n\n"
                + "java.lang.ClassCastException: class com.a.P$Renderer cannot be cast to class net.b.Registration (com.a.P$Renderer is in module "
                + mod + " of loader 'TRANSFORMER' @2c1dc8e; net.b.Registration is in module " + other + " of loader 'TRANSFORMER' @2c1dc8e)\n"
                + "\tat TRANSFORMER/neoforge@26.3.1/net.neoforged.neoforge.client.gui.Pool.createPools(Pool.java:92)\n"
                + "\tat TRANSFORMER/minecraft@26.3/net.minecraft.client.main.Main.main(Main.java:282)\n\n"
                + "A detailed walkthrough of the error, its code path and all known details is as follows:\n";
    }

    @Test
    public void ticket445() throws Exception {
        Instance i = instance();
        File mod = jar(i, "player-emotes.jar", "META-INF/neoforge.mods.toml",
                "modLoader=\"javafml\"\n[[mods]]\nmodId=\"playeremotes\"\nversion=\"2.0.3\"\ndisplayName=\"Player Emotes\"\n");
        File report = new File(i.getDir(), "minecraft/crash-reports/crash.txt");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.topFrameMod(i, cast("playeremotes@2.0.3", "neoforge@26.3.1"), report);
        assertNotNull(d);
        assertEquals("modStack", d.key);
        assertEquals("Player Emotes", d.modName);
        assertEquals(mod, d.modFile);
        // тип чекав інший мод: хто винен, невідомо
        assertNull(CrashAnalyzer.topFrameMod(i, cast("playeremotes@2.0.3", "othermod@1.0"), report));
    }

    @Test
    public void ticket450() throws Exception {
        Instance i = instance();
        File mod = jar(i, "glow_trims.jar", "fabric.mod.json",
                "{\"schemaVersion\":1,\"id\":\"glow_trims\",\"version\":\"${version}\",\"name\":\"Glow Trims\"}");
        String log = "net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible with the game or each other!\n"
                + "Incompatible mods found!\n"
                + "\t - Mod 'Glow Trims' (glow_trims) ${version} requires version ${loader_version} of mod 'Fabric Loader' (fabricloader), but only the wrong version is present: 0.20.1!\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertEquals("modBadFile", d.key);
        assertEquals(mod, d.modFile);
        // справжня несумісність лишається собою
        d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log.replace("${version}", "1.1").replace("${loader_version}", "0.21.0 or later"), 1);
        assertTrue(d.key, !"modBadFile".equals(d.key));
    }

    /** 23.12.2026 (тест 1.47): новішого Fabric Loader хоче мод, вкладений у Sodium; словами Fabric цього не пише. */
    @Test
    public void nestedModNeedsLoader() throws Exception {
        Instance i = instance();
        String log = "[05:03:25] [main/INFO]: Loading Minecraft 26.4.1 with Fabric Loader 0.19.3\n"
                + "[05:03:25] [main/WARN]: Mod resolution failed\n"
                + "[05:03:25] [main/INFO]: Immediate reason: [HARD_DEP sodium 0.9.4+mc26.4 {depends fabric-block-getter-api-v2 @ [*]}, "
                + "HARD_DEP_NO_CANDIDATE fabric-block-getter-api-v2 2.0.15+42ae23a1a2 {depends fabricloader @ [>=0.20.0]}]\n"
                + "net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible with the game or each other!\n"
                + "A potential solution has been determined, this may resolve your problem:\n"
                + " - Replace mod 'Sodium' (sodium) 0.9.4+mc26.4 with any version that is compatible with:\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertEquals("loaderTooOld", d.key);
        assertEquals("fabric", d.loader);
        assertEquals("0.20.0", d.loaderNeed);
        // модлоадер уже новий: причина інша
        d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log.replace("Loader 0.19.3", "Loader 0.20.1"), 1);
        assertTrue(d.key, !"loaderTooOld".equals(d.key));
    }

    /** #453: Horizon без потрібного мода не запускається зовсім, рядок з game-console.log. */
    @Test
    public void ticket453() throws Exception {
        String console = "wasm mod zoom refused: imports `ClientHost::clipboard_text`, which wasm mods may no longer use\n"
                + "Horizon: mod load refused: oceansdelight requires missing mod farmersdelight (Ocean's Delight's recipes run on it.)\n";
        java.util.Map<String, com.fasterxml.jackson.databind.JsonNode> none = java.util.Collections.emptyMap();
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.horizonRefused(console, none);
        assertEquals("horizonModNeeds", d.key);
        assertEquals("oceansdelight", d.modName);
        assertEquals("farmersdelight", d.depName);
        assertEquals(CrashAnalyzer.Action.NONE, d.action);
        d = CrashAnalyzer.horizonRefused(console, java.util.Collections.<String, com.fasterxml.jackson.databind.JsonNode>singletonMap("oceansdelight",
                new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"name\":\"Ocean's Delight\"}")));
        assertEquals("Ocean's Delight", d.modName);
        assertEquals("oceansdelight", d.detail);
        assertEquals(CrashAnalyzer.Action.REMOVE_HORIZON_MOD, d.action);
        com.skcraft.launcher.util.SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher", java.util.Locale.US);
        assertTrue(CrashDialog.titleOf(d).contains("Ocean's Delight"));
        assertTrue(CrashDialog.titleOf(d).contains("farmersdelight"));
        assertEquals("horizonModClash", CrashAnalyzer.horizonRefused("Horizon: mod load refused: a requires b ^2, but installed version is 1.0.0", none).key);
        assertEquals("horizonModClash", CrashAnalyzer.horizonRefused("Horizon: mod load refused: a is incompatible with b 1.0.0", none).key);
        assertNull(CrashAnalyzer.horizonRefused("wasm mod zoom refused: imports `x`", none));
        assertNull(CrashAnalyzer.horizonRefused(null, none));
    }

    /** #452: TaCZ Tactical Breaching: усе з mods.toml вже в теці, хай CurseForge і називає ще порт під NeoForge. */
    @Test
    public void ticket452() throws Exception {
        Instance i = instance();
        File dir = new File(i.getDir(), "minecraft/mods");
        File mod = jar(i, "tactical.jar", "META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"tacz_tactical_breaching\"\nversion=\"1.0.7\"\n"
                + "[[dependencies.tacz_tactical_breaching]]\nmodId=\"forge\"\nmandatory=true\nversionRange=\"[47,)\"\n"
                + "[[dependencies.tacz_tactical_breaching]]\nmodId=\"tacz\"\nmandatory=true\nversionRange=\"*\"\n");
        String[] forge = {"forge"};
        org.junit.Assert.assertFalse(com.gummer.launcher.manage.DepFetch.satisfied(mod, dir, forge, "1.20.1"));
        jar(i, "tacz.jar.disabled", "META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"tacz\"\nversion=\"1.2.0\"\n");
        org.junit.Assert.assertFalse(com.gummer.launcher.manage.DepFetch.satisfied(mod, dir, forge, "1.20.1"));
        jar(i, "tacz.jar", "META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"tacz\"\nversion=\"1.2.0\"\n");
        assertTrue(com.gummer.launcher.manage.DepFetch.satisfied(mod, dir, forge, "1.20.1"));
        File plain = jar(i, "plain.jar", "META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"plain\"\nversion=\"1\"\n");
        org.junit.Assert.assertFalse(com.gummer.launcher.manage.DepFetch.satisfied(plain, dir, forge, "1.20.1"));
    }
}
