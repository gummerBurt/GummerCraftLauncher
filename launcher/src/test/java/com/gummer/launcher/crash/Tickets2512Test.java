package com.gummer.launcher.crash;

import com.gummer.launcher.install.SystemDlls;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 25.12.2026: #663 (Jurassic Saga і Biomes O' Plenty), #661 (Horizon на GeForce 710M), #659 (360 Total Security). */
public class Tickets2512Test {

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-663").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("forge-1.20.1");
        i.setDir(dir);
        return i;
    }

    /** @param files шлях, вміст, шлях, вміст ... */
    private static File mod(Instance i, String id, String name, String... files) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + id + ".jar");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            put(z, "META-INF/mods.toml", "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id
                    + "\"\nversion=\"1\"\ndisplayName=\"" + name + "\"\n");
            for (int n = 0; n < files.length; n += 2) put(z, files[n], files[n + 1]);
        }
        return f;
    }

    private static void put(ZipOutputStream z, String name, String text) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(text.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }

    private static String adds(String biomes, String feature) {
        return "{\"type\":\"forge:add_features\",\"biomes\":" + biomes + ",\"features\":\"" + feature + "\",\"step\":\"vegetal_decoration\"}";
    }

    private static final String REPORT = "---- Minecraft Crash Report ----\n// Uh... Did I do that?\n\nDescription: Exception generating new chunk\n\n"
            + "java.lang.IllegalStateException: Feature order cycle found, involved sources: [Reference{ResourceKey[minecraft:worldgen/biome / "
            + "biomesoplenty:orchard]=net.minecraft.world.level.biome.Biome@1f2e}]\n"
            + "\tat net.minecraft.world.level.biome.FeatureSorter.m_220603_(FeatureSorter.java:103) ~[client-1.20.1-srg.jar%23298!/:?] {re:classloading}\n\n"
            + "A detailed walkthrough of the error, its code path and all known details is as follows:\n";

    private static final String M = "data/jurassicsaga/forge/biome_modifier/";

    private static File saga(Instance i, String secondFeature) throws Exception {
        return mod(i, "jurassicsaga", "Jurassic Saga",
                M + "beans_forest.json", adds("\"#minecraft:is_forest\"", "jurassicsaga:beans"),
                M + "beans_plains.json", adds("[\"#forge:is_plains\"]", secondFeature));
    }

    private static File bop(Instance i) throws Exception {
        return mod(i, "biomesoplenty", "Biomes O' Plenty",
                "data/minecraft/tags/worldgen/biome/is_forest.json", "{\"values\":[\"#biomesoplenty:woods\"]}",
                "data/biomesoplenty/tags/worldgen/biome/woods.json", "{\"values\":[{\"id\":\"biomesoplenty:orchard\",\"required\":false}]}",
                "data/forge/tags/worldgen/biome/is_plains.json", "{\"values\":[\"biomesoplenty:orchard\"]}");
    }

    @Test
    public void namesBothMods() throws Exception {
        Instance i = build();
        File saga = saga(i, "jurassicsaga:beans");
        bop(i);
        CrashAnalyzer.Diagnosis d = FeatureCycle.find(i, REPORT, null);
        assertEquals("featureCycleTwo", d.key);
        assertEquals("Jurassic Saga", d.modName);
        assertEquals("Biomes O' Plenty", d.depName);
        assertEquals(saga, d.modFile);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
    }

    /** Різні рослини в тому ж біомі це звичайна річ: винного не вигадуємо. */
    @Test
    public void nobodyBlamedWithoutProof() throws Exception {
        Instance i = build();
        saga(i, "jurassicsaga:reeds");
        bop(i);
        CrashAnalyzer.Diagnosis d = FeatureCycle.find(i, REPORT, null);
        assertEquals("featureCycleUnknown", d.key);
        assertNull(d.modFile);
        assertNull(FeatureCycle.find(i, REPORT.replace("Feature order cycle found", "Something else"), null));
        assertNull(FeatureCycle.find(i, null, null));
    }

    /** Теги, що посилаються один на одного, не зациклюють пошук. */
    @Test(timeout = 10000)
    public void tagLoopEnds() throws Exception {
        Instance i = build();
        saga(i, "jurassicsaga:beans");
        mod(i, "loop", "Loop", "data/minecraft/tags/worldgen/biome/is_forest.json", "{\"values\":[\"#a:b\"]}",
                "data/a/tags/worldgen/biome/b.json", "{\"values\":[\"#minecraft:is_forest\"]}");
        assertEquals("featureCycleUnknown", FeatureCycle.find(i, REPORT, null).key);
    }

    @Test
    public void horizonOnOldCard() {
        String console = "Horizon renderer: trying OpenGL\nGeForce 710M/PCIe/SSE2 (Gl, Other)\n";
        assertTrue(CrashAnalyzer.horizonGlDriver(console, -1073740791));
        assertTrue(CrashAnalyzer.horizonGlDriver(console, -1073741819));
        assertFalse(CrashAnalyzer.horizonGlDriver(console, 1));
        assertFalse("Vulkan працює", CrashAnalyzer.horizonGlDriver("GeForce RTX 3060 (Vulkan, DiscreteGpu)", -1073740791));
    }

    @Test
    public void systemDllsNotInstalledOnWindows10() {
        File bin = new File("runtime/21/bin");
        assertEquals(SystemDlls.windows10Plus(), SystemDlls.unneeded(new File(bin, "ucrtbase.dll")));
        assertEquals(SystemDlls.windows10Plus(), SystemDlls.unneeded(new File(bin, "api-ms-win-crt-heap-l1-1-0.dll")));
        assertFalse("потрібна Java", SystemDlls.unneeded(new File(bin, "vcruntime140.dll")));
        assertFalse(SystemDlls.unneeded(new File(bin, "server/jvm.dll")));
        assertFalse("ліцензії качаються як раніше", SystemDlls.unneeded(new File("runtime/21/legal/java.base/LICENSE")));
    }
}
