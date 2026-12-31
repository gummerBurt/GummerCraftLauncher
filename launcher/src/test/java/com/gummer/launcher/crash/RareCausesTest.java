/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 28.12.2026: вильоти, які лаунчер називав «невідомо», і хибні «Файли гри пошкоджені» (тікети #136, #553, #612, #729, #468). */
public class RareCausesTest {

    private static final String SWITCH = "---- Minecraft Crash Report ----\n\nDescription: Unexpected error\n\n"
            + "java.lang.NullPointerException: Cannot invoke \"net.minecraft.client.multiplayer.MultiPlayerGameMode.tick()\" because \"this.gameMode\" is null\n"
            + "\tat knot//net.minecraft.client.Minecraft.tick(Minecraft.java:1892)\n"
            + "\tat knot//net.minecraft.client.Minecraft.runTick(Minecraft.java:1255)\n"
            + "\tat net.fabricmc.loader.impl.launch.knot.KnotClient.main(KnotClient.java:23)\n";
    /** Як у #729: Cloth Config немає, а LibertyVillagers без нього не вантажиться. */
    private static final String NO_CLOTH = "Exception in thread \"main\" java.lang.RuntimeException: java.lang.reflect.InvocationTargetException\n"
            + "\tat MC-BOOTSTRAP/cpw.mods.modlauncher@10.0.9/cpw.mods.modlauncher.Launcher.main(Launcher.java:78)\n"
            + "Caused by: java.lang.NoClassDefFoundError: me/shedaniel/autoconfig/ConfigData\n"
            + "\tat java.base/java.lang.ClassLoader.defineClass1(Native Method)\n"
            + "\tat java.base/java.lang.ClassLoader.defineClass(Unknown Source)\n"
            + "\tat cpw.mods.securejarhandler/cpw.mods.cl.ModuleClassLoader.readerToClass(ModuleClassLoader.java:119)\n"
            + "\tat java.base/java.lang.ClassLoader.loadClass(Unknown Source)\n"
            + "\tat TRANSFORMER/libertyvillagers@2.0.0+forge+1.20.1/com.gitsh01.libertyvillagers.LibertyVillagersMod.<clinit>(LibertyVillagersMod.java:24)\n"
            + "\tat TRANSFORMER/minecraft@1.20.1/net.minecraft.world.entity.ai.village.poi.PoiTypes.m_218082_(PoiTypes.java:82)\n"
            + "Caused by: java.lang.ClassNotFoundException: me.shedaniel.autoconfig.ConfigData\n"
            + "\tat java.base/jdk.internal.loader.BuiltinClassLoader.loadClass(Unknown Source)\n";

    private static Instance instance() throws Exception {
        File dir = Files.createTempDirectory("gc-rare").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("fabric-1.20.1");
        i.setLocal(true);
        i.setInstalled(true);
        i.setDir(dir);
        return i;
    }

    private static File jar(Instance i, String name, String... parts) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int k = 0; k < parts.length; k += 2) {
                z.putNextEntry(new ZipEntry(parts[k]));
                z.write(parts[k + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        File f = new File(i.getDir(), "minecraft/mods/" + name + ".jar");
        Files.write(f.toPath(), out.toByteArray());
        return f;
    }

    private static String fabric(String id, String name) {
        return "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\",\"name\":\"" + name + "\"}";
    }

    private static CrashAnalyzer.Diagnosis run(Instance i, String console) {
        return CrashAnalyzer.analyze(i, System.currentTimeMillis() - 60000, console, 1);
    }

    @Test
    public void serverSwitchNamesTheMod() throws Exception {
        Instance i = instance();
        jar(i, "other", "fabric.mod.json", fabric("other", "Other"));
        File crash = new File(i.getDir(), "minecraft/crash-reports/crash-2026-12-28_10.00.00-client.txt");
        assertTrue(crash.getParentFile().mkdirs());
        Files.write(crash.toPath(), SWITCH.getBytes(StandardCharsets.UTF_8));
        CrashAnalyzer.Diagnosis d = run(i, "");
        assertEquals("worldSwitch", d.key);
        assertNull(d.modName);
        File gui = jar(i, "spatial", "fabric.mod.json", fabric("spatial_gui", "Spatial GUI"));
        d = run(i, "");
        assertEquals("worldSwitch", d.key);
        assertEquals("Spatial GUI", d.modName);
        assertEquals(gui, d.modFile);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
    }

    /** Тікет #737: два різні AutoTotem з файлом autototem.mixins.json, гра не доходить до старту. */
    @Test
    public void sameMixinConfigNamesBothMods() throws Exception {
        String console = "[20:54:53] [main/ERROR]: Uncaught exception in thread \"main\"\n"
                + "java.lang.RuntimeException: Non-unique Mixin config name autototem.mixins.json used by the mods autototem and peek\n"
                + "\tat net.fabricmc.loader.impl.launch.FabricMixinBootstrap.init(FabricMixinBootstrap.java:90)\n"
                + "\tat net.fabricmc.loader.impl.launch.knot.KnotClient.main(KnotClient.java:23)\n";
        Instance i = instance();
        File one = jar(i, "autototem-1.1.0", "fabric.mod.json", fabric("autototem", "Autototem"));
        File two = jar(i, "autototem-1.0.0", "fabric.mod.json", fabric("peek", "AutoTotem"));
        CrashAnalyzer.Diagnosis d = run(i, console);
        assertEquals("optionClash", d.key);
        assertEquals(CrashAnalyzer.MIXIN_CONFIG, d.depId);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
        assertEquals(two, d.modFile);
        assertEquals(one, d.depFile);
        assertEquals("AutoTotem (autototem-1.0.0.jar)", d.modName);
        assertEquals("Autototem (autototem-1.1.0.jar)", d.depName);
    }

    /** #787: Java впала в драйвері Intel, а малювала гра через Vulkan (стек зі справжнього звіту). */
    @Test
    public void vulkanDriver() throws Exception {
        String head = "#\n# A fatal error has been detected by the Java Runtime Environment:\n#\n#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x1, pid=6064\n#\n# Problematic frame:\n";
        String stack = "#\n\nJava frames: (J=compiled Java code, j=interpreted, Vv=VM code)\nv  ~RuntimeStub::nep_invoker_blob 0x0000020f877e31e8\n"
                + "J 46886 c2 com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder.createRenderPass(Lcom/mojang/X;)Lcom/mojang/Y; (775 bytes) @ 0x1 [0x1+0x2]\n"
                + "j  dev.orbital.client.StrikeDraw.drawStages(Lcom/mojang/Z;)V+126\n\n";
        String rest = "---------------  P R O C E S S  ---------------\n";
        for (String lib : new String[]{"igvk64.dll", "amdvlk64.dll", "nvoglv64.dll", "libvulkan_radeon.so"}) {
            Instance i = instance();
            Files.write(new File(i.getDir(), "minecraft/hs_err_pid6064.log").toPath(), (head + "# C  [" + lib + "+0x5cfab2]\n" + stack + rest).getBytes(StandardCharsets.UTF_8));
            CrashAnalyzer.Diagnosis d = run(i, "");
            assertEquals(lib, "vulkan", d.key);
            assertEquals(CrashAnalyzer.Action.USE_OPENGL, d.action);
        }
        // програма поверх гри впала у власному файлі, OpenGL того ж драйвера NVIDIA, Vulkan лише в чужому потоці
        assertNull(RareCauses.vulkanNative(head + "# C  [medal-hook64.dll+0x1]\n" + stack + rest, null));
        assertNull(RareCauses.vulkanNative(head + "# C  [nvoglv64.dll+0x1]\n#\n\n" + rest + stack, null));
        assertNull(RareCauses.vulkanNative(head + "# V  [jvm.dll+0x1]\n" + stack + rest, null));
    }

    @Test
    public void javaReport() throws Exception {
        String head = "#\n# A fatal error has been detected by the Java Runtime Environment:\n#\n#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x1, pid=2\n#\n# Problematic frame:\n";
        assertEquals("jvmCrash", RareCauses.nativeReport(head + "# V  [jvm.dll+0x48e913]\n#\n", null).key);
        assertEquals("jvmCrash", RareCauses.nativeReport(head + "# J 1234 c2 net.minecraft.X.y()V (10 bytes) @ 0x1 [0x1+0x2]\n#\n", null).key);
        assertEquals("jvmCrash", RareCauses.nativeReport(head + "# C  0x000002c82dfdfa9a\n#\n", null).key);
        CrashAnalyzer.Diagnosis d = RareCauses.nativeReport(head + "# C  [RTSSHooks64.dll+0x1a2b]\n#\n", null);
        assertEquals("dllCrash", d.key);
        assertEquals("RTSSHooks64.dll", d.detail);
        assertNull(RareCauses.nativeReport("nothing", null));

        Instance i = instance();
        Files.write(new File(i.getDir(), "minecraft/hs_err_pid20652.log").toPath(), (head + "# V  [jvm.dll+0x48e913]\n#\n").getBytes(StandardCharsets.UTF_8));
        assertEquals("jvmCrash", run(i, "").key);
    }

    @Test
    public void missingClothConfig() throws Exception {
        Instance i = instance();
        File liberty = jar(i, "libertyvillagers", "fabric.mod.json", fabric("libertyvillagers", "LibertyVillagers"),
                "com/gitsh01/libertyvillagers/LibertyVillagersMod.class", "x");
        CrashAnalyzer.Diagnosis d = run(i, NO_CLOTH);
        assertEquals("modClassMissing", d.key);
        assertEquals("LibertyVillagers → Cloth Config", d.detail);
        assertEquals("cloth-config", d.depId);
        assertEquals(liberty, d.modFile);
        assertTrue(d.depAbsent); // Cloth Config у збірці немає: «бракує мода»

        // старий Cloth Config без цього класу: мод є, тож це справді «версії не підходять»
        jar(i, "cloth-config-4", "fabric.mod.json", fabric("cloth-config", "Cloth Config v4"), "me/shedaniel/other/A.class", "x");
        d = run(i, NO_CLOTH);
        assertEquals("modClassMissing", d.key);
        assertFalse(d.depAbsent);
    }

    @Test
    public void corruptNeedsProof() throws Exception {
        String text = "java.lang.NoClassDefFoundError: some/mod/Thing\n\tat java.base/java.lang.Class.forName0(Native Method)\n\nend\n";
        Instance i = instance();
        assertEquals("corrupt", run(i, text).key); // модів немає, перевірити нічого
        jar(i, "a", "fabric.mod.json", fabric("a", "Mod A"));
        assertEquals("codeMissing", run(i, text).key);
        jar(i, "thing", "fabric.mod.json", fabric("thing", "Thing Mod"), "some/mod/Thing.class", "x");
        CrashAnalyzer.Diagnosis d = run(i, text);
        assertEquals("jarClosed", d.key);
        assertEquals("Thing Mod", d.detail);
        Files.write(new File(i.getDir(), "minecraft/mods/broken.jar").toPath(), new byte[2000]);
        d = run(i, text);
        assertEquals("corrupt", d.key);
        assertEquals("broken.jar", d.modName);
    }

    /** Бракує коду самої гри: це справді її файли. */
    @Test
    public void gameFilesStayCorrupt() throws Exception {
        Instance i = instance();
        jar(i, "a", "fabric.mod.json", fabric("a", "Mod A"));
        CrashAnalyzer.Diagnosis d = run(i, "Exception in thread \"main\" java.lang.ClassNotFoundException: net.minecraft.client.main.Main\n\tat java.base/x.Y.z(Unknown Source)\n");
        assertEquals("corrupt", d.key);
        assertNull(d.modName);
        assertEquals("corrupt", run(i, "Error: Invalid or corrupt jarfile C:/x/y.jar\n").key);
        assertEquals("corrupt", run(i, "java.util.zip.ZipException: invalid CEN header (bad signature)\n").key);
        assertNotEquals("corrupt", run(i, "java.util.zip.ZipException: ZipFile closed\n\tat java.base/java.util.zip.ZipFile.x(Unknown Source)\n").key);
    }
}
