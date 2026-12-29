package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 18.12.2026: тікети #478 (відеокарта без OpenGL 3.2), #481 (битий конфіг у теці світу) і #484 (Forge не називає мод,
 * чий міксин звалив гру).
 */
public class Tickets1812Test {

    private static Instance instance() throws Exception {
        File dir = Files.createTempDirectory("gc-1812").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        assertTrue(new File(dir, "minecraft/logs").mkdirs());
        Instance i = new Instance();
        i.setName("t");
        i.setDir(dir);
        return i;
    }

    private static File write(Instance i, String path, String text) throws Exception {
        File f = new File(i.getContentDir(), path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    @Test
    public void ticket478() throws Exception {
        String log = "[10:30:20] [Render thread/WARN]: Failed to create window: \n"
                + "net.minecraft.client.util.Window$GlErroredException: GLFW error 65543: WGL: OpenGL profile requested but WGL_ARB_create_context_profile is unavailable\n"
                + "\tat knot//MC/net.minecraft.client.util.Window.throwGlError(Window.java:221)\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(instance(), System.currentTimeMillis() - 1000, log, 1);
        assertEquals("driver", d.key);
        assertTrue(d.noGl32);
        assertFalse(d.noGl);
        // драйвера немає зовсім (65542): стара порада про перезавантаження
        d = CrashAnalyzer.analyze(instance(), System.currentTimeMillis() - 1000, "GLFW error 65542: WGL: The driver does not appear to support OpenGL\n", 1);
        assertEquals("driver", d.key);
        assertFalse(d.noGl32);
    }

    private static final String JEI = "[13:58:14] [Server thread/ERROR] [minecraft/MinecraftServer]: Encountered an unexpected exception\n"
            + "net.minecraftforge.fml.config.ConfigFileTypeHandler$ConfigLoadingException: Failed loading config file jei-server.toml of type SERVER for modid jei\n"
            + "Caused by: com.electronwill.nightconfig.core.io.ParsingException: Not enough data available\n";

    /** Звичайний вихід, а код 0xC0000409: не виліт. З помилкою після «Stopping!» чи без нього: виліт, як і раніше. */
    @Test
    public void ticket485() throws Exception {
        Instance i = instance();
        String log = "logs/latest.log";
        String quit = "[17:00:04] [Render thread/INFO]: Stopping worker threads\n[17:00:06] [Render thread/INFO]: Stopping!\n";
        String cull = "[17:00:07] [CullThread/INFO]: [STDOUT]: Shutting down culling task!\n";
        long start = System.currentTimeMillis() - 1000;
        write(i, log, (quit + cull));
        assertTrue(CrashAnalyzer.diedAfterQuit(i, start, "", -1073740791));
        assertTrue(CrashAnalyzer.diedAfterQuit(i, start, "", -1073741819));
        assertFalse(CrashAnalyzer.diedAfterQuit(i, start, "", 1));
        // тікет #760: після виходу голосовий чат пише одне й те саме десятки разів
        StringBuilder flood = new StringBuilder(quit);
        for (int k = 0; k < 90; k++) flood.append("[17:00:").append(10 + k % 50).append("] [MicrophoneThread/INFO]: [voicechat] Connection timeout\n");
        write(i, log, flood.toString());
        assertTrue(CrashAnalyzer.diedAfterQuit(i, start, "", -1073740791));
        StringBuilder alive = new StringBuilder(quit);
        for (int k = 0; k < 90; k++) alive.append("[17:01:10] [Render thread/INFO]: step ").append(k).append("\n");
        write(i, log, alive.toString());
        assertFalse(CrashAnalyzer.diedAfterQuit(i, start, "", -1073740791));
        write(i, log, (quit + "Exception in thread \"main\" java.lang.Error\n"));
        assertFalse(CrashAnalyzer.diedAfterQuit(i, start, "", -1073740791));
        write(i, log, cull);
        assertFalse(CrashAnalyzer.diedAfterQuit(i, start, "", -1073740791));
    }

    @Test
    public void ticket481() throws Exception {
        long t0 = System.currentTimeMillis() - 1000;
        Instance i = instance();
        write(i, "saves/старий/serverconfig/jei-server.toml", "a = 1\n");
        assertTrue(write(i, "saves/старий/session.lock", "x").setLastModified(t0 - 86400000L));
        File broken = write(i, "saves/мій світ/serverconfig/jei-server.toml", "");
        write(i, "saves/мій світ/session.lock", "x");
        write(i, "saves/без конфігу/session.lock", "x");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, t0, JEI, 1);
        assertEquals("brokenConfig", d.key);
        assertEquals(broken, d.configFile);
        // у config збірки такий файл є: як раніше, він
        File own = write(i, "config/jei-server.toml", "a = ");
        assertEquals(own, CrashAnalyzer.analyze(i, t0, JEI, 1).configFile);
        // світів немає: лише порада
        assertNull(CrashAnalyzer.analyze(instance(), t0, JEI, 1).configFile);
    }

    private static void jar(Instance i, String name, String id, String title, String config) throws Exception {
        File f = new File(i.getContentDir(), "mods/" + name);
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new java.util.zip.ZipEntry(config));
            z.write("{}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new java.util.zip.ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"x\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1\"\ndisplayName=\"" + title + "\"\n")
                    .getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    @Test
    public void ticket484() throws Exception {
        long t0 = System.currentTimeMillis() - 1000;
        String log = "[14:54:42] [modloading-worker-0/FATAL] [mixin/]: Mixin apply failed other.mixins.json:Harmless -> net.minecraft.X: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: x\n"
                + "[14:54:42] [modloading-worker-0/FATAL] [mixin/]: Mixin apply failed oculus-batched-entity-rendering.mixins.json:MixinLevelRenderer_EntityListSorting -> "
                + "net.minecraft.client.renderer.LevelRenderer: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: Implicit variable modifier injection failed\n";
        Instance i = instance();
        jar(i, "oculus-mc1.20.1-1.8.0.jar", "oculus", "Oculus", "oculus-batched-entity-rendering.mixins.json");
        jar(i, "other.jar", "other", "Other", "other.mixins.json");
        write(i, "crash-reports/crash-2026-12-18_14.54.49-client.txt", "---- Minecraft Crash Report ----\nDescription: Initializing game\n\n"
                + "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered\n"
                + "Caused by: org.spongepowered.asm.mixin.throwables.MixinApplyError: Mixin [oculus-batched-entity-rendering.mixins.json:MixinLevelRenderer_EntityListSorting] "
                + "from phase [DEFAULT] in config [oculus-batched-entity-rendering.mixins.json] FAILED during APPLY\n");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, t0, log, -1);
        assertEquals("mixin", d.key);
        assertEquals("Oculus", d.detail);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
        assertEquals("oculus-mc1.20.1-1.8.0.jar", d.modFile.getName());
        // мода з таким конфігом у збірці немає: назва з конфігу, без кнопки
        d = CrashAnalyzer.analyze(instance(), t0, log.substring(log.indexOf('\n') + 1), -1);
        assertEquals("mixin", d.key);
        assertNull(d.modFile);
        // Fabric пише мод сам: як раніше
        d = CrashAnalyzer.analyze(instance(), t0, "[main/ERROR]: Mixin apply for mod abc failed abc.mixins.json:X -> y\n", 1);
        assertEquals("abc", d.detail);
    }
}
