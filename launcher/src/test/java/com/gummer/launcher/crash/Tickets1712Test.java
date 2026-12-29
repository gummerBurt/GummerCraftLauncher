package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 17.12.2026: тікети #467 (Forge 1.20.1, стек вильоту через STDERR з номерами рядків -1) і #468 (мод прибив себе до
 * однієї версії NeoForge, а в збірці новіша).
 */
public class Tickets1712Test {

    private static Instance instance() throws Exception {
        File dir = Files.createTempDirectory("gc-1712").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        assertTrue(new File(dir, "minecraft/logs").mkdirs());
        Instance i = new Instance();
        i.setName("t");
        i.setDir(dir);
        return i;
    }

    private static final String P = "[12:34:33] [main/INFO] [STDERR/]: ";

    @Test
    public void ticket467() throws Exception {
        String log = "[12:34:29] [main/WARN] [mixin/]: Error loading class: dev/emi/emi/screen/StackBatcher (java.lang.ClassNotFoundException: dev.emi.emi.screen.StackBatcher)\n"
                + P + "[java.lang.ThreadGroup:uncaughtException:-1]: java.lang.RuntimeException: java.lang.reflect.InvocationTargetException\n"
                + P + "[java.lang.ThreadGroup:uncaughtException:-1]: \tat MC-BOOTSTRAP/cpw.mods.modlauncher@10.0.9/cpw.mods.modlauncher.LaunchServiceHandler.launch(LaunchServiceHandler.java:30)\n"
                + P + "[java.lang.Throwable:printStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered\n"
                + P + "[java.lang.Throwable:printStackTrace:-1]: \tat MC-BOOTSTRAP/org.spongepowered.mixin/org.spongepowered.asm.mixin.transformer.MixinProcessor.applyMixins(MixinProcessor.java:392)\n"
                + P + "[java.lang.Throwable:printEnclosedStackTrace:-1]: Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: "
                + "Callback method postRegisterEvents(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V in supermartijn642corelib.mixins.json:GameDataMixin "
                + "failed injection check, (0/1) succeeded. Scanned 1 target(s). Using refmap supermartijn642corelib.mixins.refmap.json\n"
                + P + "[java.lang.Throwable:printEnclosedStackTrace:-1]: \tat MC-BOOTSTRAP/org.spongepowered.mixin/org.spongepowered.asm.mixin.injection.struct.InjectionInfo.postInject(InjectionInfo.java:468)\n";
        // раніше «unknown»: рядки «:-1» і printEnclosedStackTrace ішли в шум
        assertTrue(CrashAnalyzer.withoutQuietLines(log).contains("Critical injection failure"));
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(instance(), System.currentTimeMillis() - 1000, log, 1);
        assertEquals("mixin", d.key);
        assertEquals("supermartijn642corelib", d.detail);
    }

    private static void jar(Instance i, String name, String... entries) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + name);
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (int k = 0; k < entries.length; k += 2) {
                z.putNextEntry(new java.util.zip.ZipEntry(entries[k]));
                z.write(entries[k + 1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
    }

    private static String toml(String id, String name) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1\"\ndisplayName=\"" + name + "\"\n";
    }

    /** #474: Forge 1.20.1 назвав мод («Failed to create mod instance»), а кадр defineClass1: не «файли пошкоджені». */
    @Test
    public void ticket474() throws Exception {
        Instance i = instance();
        jar(i, "dragonrise_reforge-1.5.1-release.jar", "META-INF/mods.toml", toml("dragonrise_reforge", "DragonRise:Reforge"),
                "com/redabysslucia/dragonrise_reforge/Dragonrise_reforge.class", "x");
        jar(i, "superbwarfare-0.8.9-all.jar", "META-INF/mods.toml", toml("superbwarfare", "Superb Warfare"),
                "com/atsuishio/superbwarfare/item/Other.class", "x");
        String log = "[17.12.2026 21:22:08.932] [modloading-worker-0/ERROR] [net.minecraftforge.fml.javafmlmod.FMLModContainer/LOADING]: "
                + "Failed to create mod instance. ModID: dragonrise_reforge, class com.redabysslucia.dragonrise_reforge.Dragonrise_reforge\n"
                + "java.lang.NoClassDefFoundError: com/atsuishio/superbwarfare/item/IDyeableSmokeItem\n"
                + "\tat java.lang.ClassLoader.defineClass1(Native Method) ~[?:?]\n"
                + "\tat java.lang.ClassLoader.defineClass(Unknown Source) ~[?:?]\n"
                + "Caused by: java.lang.ClassNotFoundException: com.atsuishio.superbwarfare.item.IDyeableSmokeItem\n"
                + "\tat cpw.mods.cl.ModuleClassLoader.loadClass(ModuleClassLoader.java:141) ~[securejarhandler-2.1.10.jar:?]\n"
                + "[21:22:09] [main/FATAL] [net.minecraftforge.fml.ModLoader/LOADING]: Failed to complete lifecycle event CONSTRUCT, 1 errors found\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertEquals("modClassMissing", d.key);
        assertTrue(d.detail, d.detail.startsWith("DragonRise:Reforge → Superb Warfare"));
    }

    /** #475: Intel HD 4000 без Vulkan, Horizon перейшов на OpenGL і впав на Surface::configure: не загальне «код 1». */
    @Test
    public void ticket475() throws Exception {
        String console = "Horizon renderer: asking Vulkan for a graphics device\n"
                + "Horizon renderer: trying OpenGL (Vulkan: No suitable graphics adapter found; DirectX 12: only a software adapter (Microsoft Basic Render Driver))\n"
                + "Horizon renderer: Intel(R) HD Graphics 4000 (Gl, IntegratedGpu)\n";
        File report = File.createTempFile("gc-475-", ".txt");
        Files.write(report.toPath(), ("---- Horizon Crash Report ----\nDescription: Fatal error\n\nValidation Error\n\nCaused by:\n"
                + "  In Surface::configure\n    Failed to wait for GPU to come idle before reconfiguring the Surface\n").getBytes("UTF-8"));
        assertTrue(CrashAnalyzer.horizonGlCrash(console, report));
        // без переходу на OpenGL це не про стару відеокарту
        assertTrue(!CrashAnalyzer.horizonGlCrash("Horizon renderer: Intel(R) Arc (Vulkan, IntegratedGpu)\n", report));
        assertTrue(!CrashAnalyzer.horizonGlCrash(console, null));
        assertTrue(!CrashAnalyzer.horizonGlCrash(null, report));
    }

    /** #616: той самий перехід на OpenGL, але драйвер упав без звіту; на Vulkan такий код не про стару відеокарту. */
    @Test
    public void ticket616() {
        com.skcraft.launcher.util.SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher", java.util.Locale.US);
        String gl = "Horizon renderer: trying OpenGL (Vulkan surface: Failed to create surface for any enabled backend: {})"
                + "Horizon renderer: Intel(R) HD Graphics (Gl, IntegratedGpu) Horizon renderer: creating the pipelines";
        assertTrue(CrashAnalyzer.horizonGlDriver(gl, -1073741819));
        assertTrue(!CrashAnalyzer.horizonGlDriver(gl, 0));
        assertTrue(!CrashAnalyzer.horizonGlDriver("Horizon renderer: AMD Radeon RX 6400 (Vulkan, DiscreteGpu)", -1073741819));
        CrashAnalyzer.Diagnosis d = new CrashAnalyzer.Diagnosis("horizon", CrashAnalyzer.Action.NONE, "-5", null);
        assertTrue(CrashDialog.titleOf(d), CrashDialog.titleOf(d).contains(" -5)") && !CrashDialog.titleOf(d).contains("  "));
    }

    /** #766: на OpenGL відеокарта не домалювала кадр за 30 с, рядки з game-console.log гравця. */
    @Test
    public void ticket766() throws Exception {
        String start = "Horizon renderer: asking Vulkan for a graphics device\n";
        String gl = "Horizon renderer: trying OpenGL (Vulkan surface: Failed to create surface for any enabled backend: {}; DirectX 12: only a software adapter (Microsoft Basic Render Driver))\n"
                + "Horizon renderer: Intel(R) HD Graphics 4000 (Gl, IntegratedGpu)\n";
        String panic = "thread 'horizon-worker-fatal' (5260) panicked at crates\\horizon-client-render\\src\\crash.rs:1013:24:\n"
                + "the graphics driver stopped answering: the GPU did not finish its work in 30s. Update your GPU driver and start again\n";
        Instance i = instance();
        i.setName("horizon");
        assertEquals("horizonGl", CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, start + gl + panic, 101).key);
        // те саме на Vulkan: відеокарта не стара, радимо драйвер
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000,
                start + "Horizon renderer: AMD Radeon RX 6400 (Vulkan, DiscreteGpu)\n" + panic, 101);
        assertEquals("horizonLost", d.key);
        assertEquals(CrashAnalyzer.Action.DRIVERS, d.action);
        // паніка не в малюванні: OpenGL тут ні до чого
        assertEquals("horizon", CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000,
                start + gl + "thread 'main' panicked at crates\\horizon-world\\src\\chunk.rs:1:1:\nindex out of bounds\n", 101).key);
    }

    /** #472: «os error 448» дає кнопку «Відкрити лаунчер заново». */
    @Test
    public void ticket472() throws Exception {
        Instance i = instance();
        i.setName("horizon");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000,
                "Horizon: The path cannot be traversed because it contains an untrusted mount point. (os error 448)\n", 1);
        assertEquals("horizonMount", d.key);
        assertEquals(CrashAnalyzer.Action.REOPEN_LAUNCHER, d.action);
    }

    /** #470: збірку запаковано «Стиснутою текою» Windows, кирилиця в назвах у cp866, а не в UTF-8. */
    @Test
    public void ticket470() throws Exception {
        org.junit.Assume.assumeTrue(java.nio.charset.Charset.isSupported("IBM866"));
        File f = File.createTempFile("gc-1712-", ".zip");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(f.toPath()),
                java.nio.charset.Charset.forName("IBM866"))) {
            z.putNextEntry(new java.util.zip.ZipEntry("modrinth.index.json"));
            z.write("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new java.util.zip.ZipEntry("overrides/saves/Мапа/level.dat"));
            z.write(1);
            z.closeEntry();
        }
        try (java.util.zip.ZipFile plain = new java.util.zip.ZipFile(f)) {
            // на старіших Java ZipFile не падає, а дає биті назви: тоді лише друга перевірка
            assertTrue(plain.getEntry("overrides/saves/Мапа/level.dat") == null);
        } catch (java.util.zip.ZipException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("CEN"));
        }
        try (java.util.zip.ZipFile z = com.gummer.launcher.manage.WorldImport.open(f)) {
            assertTrue(z.getEntry("modrinth.index.json") != null);
            assertTrue(z.getEntry("overrides/saves/Мапа/level.dat") != null);
        }
    }

    private static String range(String range, String actual) {
        return "[16:04:39] [ForkJoinPool.commonPool-worker-4/ERROR]: Missing or unsupported mandatory dependencies:\n"
                + "\tMod ID: 'neoforge', Requested by: 'aztec_sorting', Expected range: '" + range + "', Actual version: '" + actual + "'\n"
                + "[16:04:39] [main/ERROR]: Mod aztec_sorting requires neoforge 26.4.0.33-beta\n";
    }

    @Test
    public void ticket468() throws Exception {
        long t0 = System.currentTimeMillis() - 1000;
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(instance(), t0, range("[26.4.0.33-beta,26.4.0.33-beta]", "26.4.0.34-beta"), 1);
        assertEquals("modPinsLoader", d.key);
        assertEquals("aztec_sorting", d.detail);
        assertEquals("NeoForge 26.4.0.33-beta", d.depName);
        assertEquals("26.4.0.34-beta", d.depVersion);
        assertNull(CrashAnalyzer.loaderTooOld(range("[26.4.0.33-beta,26.4.0.33-beta]", "26.4.0.34-beta"), null));
        // верхня межа виключна, стоїть рівно вона: теж прибитий
        d = CrashAnalyzer.analyze(instance(), t0, range("[21.1.0,21.2)", "21.2"), 1);
        assertEquals("modPinsLoader", d.key);
        // справді старий модлоадер лишається loaderTooOld
        d = CrashAnalyzer.analyze(instance(), t0, range("[26.4.0.33-beta,)", "26.4.0.20-beta"), 1);
        assertEquals("loaderTooOld", d.key);
        d = CrashAnalyzer.analyze(instance(), t0, range("[26.4.0.33-beta,26.4.0.33-beta]", "26.4.0.20-beta"), 1);
        assertEquals("loaderTooOld", d.key);
    }
}
