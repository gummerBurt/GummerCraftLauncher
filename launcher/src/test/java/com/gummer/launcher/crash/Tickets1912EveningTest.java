package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 19.12.2026, вечірні тікети: #510 (мод під іншу версію гри) і #513 (останній драйвер GeForce 920M). */
public class Tickets1912EveningTest {

    private static Instance build(String name) throws Exception {
        File dir = Files.createTempDirectory("gc-1912e").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        Instance i = new Instance();
        i.setName(name);
        i.setDir(dir);
        return i;
    }

    @Test
    public void ticket510() throws Exception {
        Instance i = build("fabric-1.21.11");
        File mc = i.getContentDir();
        Tickets1912Test.jar(new File(mc, "mods/AmbientSounds_FABRIC_v6.1.3_mc1.21.4.jar"), "team/creative/ambientsounds/engine/AmbientEngine.class", "x");
        Tickets1912Test.jar(new File(mc, "mods/CreativeCore_FABRIC_v2.12.35_mc1.21.4.jar"), "team/creative/creativecore/CreativeFabricLoader.class", "x");
        String report = "---- Minecraft Crash Report ----\nTime: 2026-12-19 19:56:14\nDescription: Unexpected error\n\n"
                + "java.lang.NoClassDefFoundError: net/minecraft/class_2960$class_2961\n"
                + "\tat knot//team.creative.ambientsounds.engine.AmbientEngine.<clinit>(AmbientEngine.java:56)\n"
                + "\tat knot//team.creative.creativecore.CreativeFabricLoader.lambda$registerClientTick$1(CreativeFabricLoader.java:44)\n"
                + "\tat knot//net.minecraft.class_310.method_1574(class_310.java:1999)\n"
                + "Caused by: java.lang.ClassNotFoundException: net.minecraft.class_2960$class_2961\n\n"
                + "-- System Details --\nDetails:\n\tMinecraft Version: 1.21.11\n";
        Files.write(new File(mc, "crash-reports/crash-2026-12-19_19.56.14-client.txt").toPath(), report.getBytes(StandardCharsets.UTF_8));
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, report, -1);
        assertNotNull(d);
        assertEquals("modWrongGame", d.key);
        assertEquals("1.21.11", d.gameVersion);
        assertEquals("1.21.4", d.modFor);
        assertTrue(d.modFile.getName().startsWith("AmbientSounds"));
    }

    private static final String LOG513 = "[20:40:19] [Render thread/WARN]: Device [GeForce 920M] does not support Vulkan 1.2\n"
            + "[20:40:20] [Render thread/INFO]: Using graphics backend OpenGL, using drivers: 4.6.0 NVIDIA 425.31\n"
            + "[20:43:04] [Render thread/INFO]: Loaded 260 advancements\n";

    @Test
    public void ticket513() throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(build("forge-26.2"), System.currentTimeMillis() - 1000, LOG513, -1073740791);
        assertEquals("driver", d.key);
        assertTrue(d.lastDriver);
        assertEquals(CrashAnalyzer.Action.NONE, d.action);
        // та сама версія драйвера на новішій відеокарті просто стара: порада оновити лишається
        d = CrashAnalyzer.analyze(build("forge-26.2"), System.currentTimeMillis() - 1000, LOG513.replace("920M", "GTX 1050"), -1073740791);
        assertFalse(d.lastDriver);
        assertEquals(CrashAnalyzer.Action.DRIVERS, d.action);
    }
}
