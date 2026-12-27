/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 27.12.2026, тікет #719: гра зависла, коли Iris вмикав шейдерпак, а лаунчер радив перенести теку з OneDrive. */
public class Ticket719Test {
    private static final String WORLD = "[19:22:25] [Server thread/INFO]: Preparing spawn area: 16%\n";
    private static final String SHADERS = "[19:28:15] [Render thread/INFO]: Destroying pipeline minecraft:overworld\n"
            + "[19:28:16] [Render thread/INFO]: Using shaderpack: ComplementaryReimagined_r5.10.1.zip\n"
            + "[19:28:16] [Render thread/INFO]: Creating pipeline for dimension minecraft:overworld\n"
            + "[19:28:16] [Render thread/WARN]: Failed to resolve uniform inIceCaves, reason: Unknown variable: BIOME_ICE_CAVES\n"
            + "java.lang.RuntimeException: Unknown variable: BIOME_ICE_CAVES\n"
            + "\tat TRANSFORMER/iris@1.12.3+mc26.3/net.irisshaders.iris.Iris.reload(Iris.java:591)\n";

    private static String exit(String time) {
        return "# GummerCraft Launcher: game console, exit code -805306369, 2026-12-27 " + time + "\n";
    }

    private static Instance build(String iris) throws Exception {
        File dir = Files.createTempDirectory("gc-719").toFile();
        File config = new File(dir, "minecraft/config");
        assertTrue(config.mkdirs());
        if (iris != null) Files.write(new File(config, "iris.properties").toPath(), iris.getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("neoforge-26.3");
        i.setDir(dir);
        return i;
    }

    private static CrashAnalyzer.Diagnosis hang(Instance i, String log, String exit) {
        return CrashAnalyzer.freezeHang(i, log, exit(exit), -805306369, null, null, null);
    }

    @Test
    public void shadersFrozeTheGame() throws Exception {
        Instance i = build("enableShaders=true\nshaderPack=ComplementaryReimagined_r5.10.1.zip\n");
        CrashAnalyzer.Diagnosis d = hang(i, WORLD + SHADERS, "19:28:28");
        assertEquals("playHang", d.key);
        assertEquals(CrashAnalyzer.Action.DISABLE_SHADERS, d.action);
        assertEquals("ComplementaryReimagined_r5.10.1.zip", d.shaderPack);
        CrashAnalyzer.disableShaders(d.shaderConfig);
        assertTrue(new String(Files.readAllBytes(d.shaderConfig.toPath()), StandardCharsets.UTF_8).contains("enableShaders=false"));
    }

    @Test
    public void otherFreezesStayAsTheyWere() throws Exception {
        String on = "enableShaders=true\nshaderPack=x.zip\n";
        StringBuilder play = new StringBuilder(WORLD + SHADERS);
        for (int n = 0; n < 8; n++) play.append("[19:29:0").append(n).append("] [Render thread/INFO]: [CHAT] hi\n");
        assertFalse("гра пішла далі", hang(build(on), play.toString(), "19:29:20").action == CrashAnalyzer.Action.DISABLE_SHADERS);
        assertFalse("закрито через 20 хвилин", hang(build(on), WORLD + SHADERS, "19:48:28").action == CrashAnalyzer.Action.DISABLE_SHADERS);
        assertFalse("шейдери вимкнено", hang(build("enableShaders=false\nshaderPack=x.zip\n"), WORLD + SHADERS, "19:28:28").action
                == CrashAnalyzer.Action.DISABLE_SHADERS);
        assertEquals("playHang", hang(build(null), WORLD, "19:28:28").key);
    }
}
