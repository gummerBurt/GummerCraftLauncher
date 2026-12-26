/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.gummer.launcher.util.BundledJava;
import com.gummer.launcher.util.Wine;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 26.12.2026: тікети #683 (неповна Java), #684 (друга копія гри), #688 (Horizon без пам'яті), #689 (Horizon під Wine). */
public class Tickets2612Test {

    private static Instance horizon() throws Exception {
        File dir = Files.createTempDirectory("gc-2612").toFile();
        assertTrue(new File(dir, "minecraft").mkdirs());
        Instance i = new Instance();
        i.setName("horizon");
        i.setDir(dir);
        assertTrue(i.isHorizon());
        return i;
    }

    private static CrashAnalyzer.Diagnosis run(String console, int code) throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(horizon(), System.currentTimeMillis(), console, code);
        assertNotNull(d);
        return d;
    }

    @Test
    public void horizonOutOfMemory() throws Exception {
        assertEquals("horizonMemory", run("Horizon: UI bundle ready after 3683 ms\nmemory allocation of 354477647 bytes failed\n", -1073740791).key);
        assertEquals("horizon", run("Horizon: UI bundle ready after 3683 ms\n", -1073740791).key);
    }

    /** Тема 9 в «Обговоренні» (JudeLov): Windows не дала грі доступу до файлу. */
    @Test
    public void horizonWithoutFileAccess() throws Exception {
        String shown = "[15:56:41] [Render thread/INFO]: Horizon: loading screen shown after 51201 ms\n";
        String denied = "[15:56:53] [Render thread/ERROR]: Horizon: Access is denied. (os error 5)\n";
        String saved = System.getProperty("gummer.test.cfa");
        try {
            System.setProperty("gummer.test.cfa", "0");
            assertEquals("horizonDenied", run(shown + denied, 1).key);
            assertEquals("horizonDenied", run(shown + "Horizon: Отказано в доступе. (os error 5)\n", 1).key);
            assertEquals("помилка була, але гра пішла далі", "horizon", run(denied + shown, 1).key);
            assertEquals("horizon", run(shown + "Horizon: The system cannot find the file specified. (os error 2)\n", 1).key);
            assertEquals(CrashAnalyzer.Action.NONE, run(shown + denied, 1).action);

            File report = File.createTempFile("crash", ".txt");
            String head = "---- Horizon Crash Report ----\n// The game stopped here.\n\nTime: 2026-12-26 15:56:53\nDescription: Fatal error\n\n";
            String tail = "\n\n\nA detailed walkthrough of the error, its code path and all known details is as follows:\n";
            String log = "\n-- Last 28 log lines --\n" + denied;
            Files.write(report.toPath(), (head + "Access is denied. (os error 5)" + tail + log).getBytes("UTF-8"));
            String at = "Horizon: crash report saved to " + report.getPath() + "\n";
            assertEquals("horizonDenied", run(shown + denied + at, 1).key);
            Files.write(report.toPath(), (head + "could not open the world\nCaused by: Access is denied. (os error 5)" + tail).getBytes("UTF-8"));
            assertEquals("horizonDenied", run(shown + at, 1).key);
            Files.write(report.toPath(), (head + "something else" + tail + log).getBytes("UTF-8"));
            assertEquals("у звіті інша причина", "horizon", run(shown + at, 1).key);

            System.setProperty("gummer.test.cfa", "1");
            if (System.getProperty("os.name", "").startsWith("Windows")) {
                assertEquals(CrashAnalyzer.Action.WINDOWS_PROTECTION, run(shown + denied, 1).action);
            }
        } finally {
            if (saved == null) System.clearProperty("gummer.test.cfa");
            else System.setProperty("gummer.test.cfa", saved);
        }
    }

    @Test
    public void horizonUnderWine() throws Exception {
        assertEquals("horizonWine", run("Horizon: worldgen data loaded in 470.6922ms\n", -2147483392).key);
        Map<String, String> env = new HashMap<String, String>();
        Wine.horizon(env, "");
        assertTrue(env.isEmpty());
        Wine.horizon(env, "10.0");
        assertEquals("0", env.get("HORIZON_SERVER_CORE"));
        env.put("HORIZON_SERVER_CORE", "1");
        Wine.horizon(env, "10.0");
        assertEquals("1", env.get("HORIZON_SERVER_CORE"));
    }

    @Test
    public void fileHeldByTheFirstCopy() throws Exception {
        String game = "C:/Users/x/Documents/GummerCraft/instances/copy-mxzuxuxn/minecraft/";
        String dll = (game + ".sable/natives/sable_rapier_x86_64_windows.dll").replace('/', (char) 92);
        assertTrue(CrashAnalyzer.heldByOtherCopy(dll));
        assertFalse(CrashAnalyzer.heldByOtherCopy(game + "mods/sable.jar"));

        Instance i = new Instance();
        i.setName("copy-2612");
        CrashAnalyzer.Diagnosis denied = new CrashAnalyzer.Diagnosis("accessDenied", CrashAnalyzer.Action.WINDOWS_PROTECTION, game + "config/a.toml", null);
        assertNull(CrashAnalyzer.otherCopy(i, denied));
        CrashAnalyzer.secondCopy("copy-2612", true);
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.otherCopy(i, denied);
        assertNotNull(d);
        assertTrue(d.otherCopy);
        assertEquals(CrashAnalyzer.Action.NONE, d.action);
        CrashAnalyzer.secondCopy("copy-2612", false);
        assertNull(CrashAnalyzer.otherCopy(i, denied));
    }

    private static File java(String... files) throws Exception {
        File dir = Files.createTempDirectory("gc-java").toFile();
        for (String f : files) {
            File x = new File(dir, f);
            x.getParentFile().mkdirs();
            Files.write(x.toPath(), new byte[]{1});
        }
        return dir;
    }

    @Test
    public void javaWithoutItsClassLibrary() throws Exception {
        assertTrue(BundledJava.incomplete(java("bin/java.exe", "bin/javaw.exe", "lib/jvm.cfg")));
        assertFalse(BundledJava.usable(java("bin/java.exe")));
        assertTrue(BundledJava.usable(java("bin/java.exe", "lib/modules")));
        assertTrue(BundledJava.usable(java("bin/java", "lib/rt.jar")));
        assertTrue(BundledJava.usable(java("bin/javaw.exe", "jre/lib/rt.jar")));
        assertFalse(BundledJava.incomplete(java("lib/other"))); // Java немає зовсім: це звичайне встановлення
        assertFalse(BundledJava.incomplete(null));
    }
}
