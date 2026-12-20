package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 18.12.2026 вечір: тікет #492 (Mouse Tweaks 2.32 з набору «Зручність» на Forge 68 для 26.4.1 падає з
 * {@code NoSuchMethodError: MinecraftForge.registerConfigScreen}). Вікно вильоту має назвати Mouse Tweaks, а не радити
 * міняти Java чи пам'ять.
 */
public class Tickets1812EveningTest {

    @Test
    public void ticket492() throws Exception {
        File dir = Files.createTempDirectory("gc-1812e").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("forge-26.4.1");
        i.setDir(dir);
        Files.write(new File(dir, "minecraft/mods/MouseTweaks-forge-mc26.4-2.32.jar").toPath(), new byte[0]);
        String log = "[18груд.2026 21:12:57.986] [modloading-worker-0/INFO] [net.minecraftforge.common.ForgeMod/FORGEMOD]: Forge mod loading, version 68.0.0, for MC 26.4.1 with MCP 20261217.124356\n"
                + "[18груд.2026 21:12:57.992] [modloading-worker-0/ERROR] [net.minecraftforge.fml.javafmlmod.FMLModContainer/LOADING]: Failed to create mod instance. ModID: mousetweaks, class yalter.mousetweaks.forge.MouseTweaksForge\n"
                + "java.lang.NoSuchMethodError: 'void net.minecraftforge.common.MinecraftForge.registerConfigScreen(java.util.function.Function)'\n"
                + "\tat TRANSFORMER/mousetweaks@2.32/yalter.mousetweaks.forge.MouseTweaksForge.<init>(MouseTweaksForge.java:30) ~[MouseTweaks-forge-mc26.4-2.32.jar!/:?]\n"
                + "\tat LAYER PLUGIN/net.minecraftforge.javafmlmod@26.4.1-68.0.0/net.minecraftforge.fml.javafmlmod.FMLModContainer.constructMod(FMLModContainer.java:138) [javafmllanguage-26.4.1-68.0.0.jar!/:68.0.0]\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, -1);
        assertNotNull(d);
        System.out.println("ticket492: key=" + d.key + " detail=" + d.detail + " mod=" + d.modName + " file=" + d.modFile + " loader=" + d.loader + " need=" + d.loaderNeed);
        assertEquals("modLoaderApi", d.key);
        assertTrue("key " + d.key, d.modName != null && d.modName.toLowerCase(java.util.Locale.ROOT).contains("mouse")
                || d.modFile != null && d.modFile.getName().startsWith("MouseTweaks"));
    }
}
