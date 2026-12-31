/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Tickets3012Test {

    private static final int HUNG = -805306369;

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private File log(String first, int lines) throws Exception {
        StringBuilder b = new StringBuilder(first).append('\n');
        for (int i = 0; i < lines; i++) b.append("[20:44:00] [Render thread/INFO]: [KillEffect] onAttack: recorded entity ").append(i).append('\n');
        File f = new File(dir.getRoot(), "latest.log");
        Files.write(f.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        return f;
    }

    /** #771: 50 хвилин гри, вхід у світ далеко за межами останніх 512 КБ лога. */
    @Test
    public void longSessionIsNotLoading() throws Exception {
        File f = log("[20:33:49] [Render thread/INFO]: Connecting to play.example.org, 25565", 20000);
        assertTrue(f.length() > 1024 * 1024);
        assertTrue(CrashAnalyzer.sawWorld(f));
        String tail = "[20:44:00] [Render thread/INFO]: [KillEffect] onAttack";
        assertEquals("playHang", CrashAnalyzer.freezeHang(null, tail, null, HUNG, null, null, f, true).key);
        assertEquals("loadHang", CrashAnalyzer.freezeHang(null, tail, null, HUNG, null, null, f, false).key);
    }

    /** Довгий лог без входу у світ далі рахується завантаженням, короткий читається як раніше. */
    @Test
    public void longLoadingStaysLoading() throws Exception {
        assertFalse(CrashAnalyzer.sawWorld(log("[20:31:40] [main/INFO]: Loading 120 mods:", 20000)));
        assertFalse(CrashAnalyzer.sawWorld(log("[20:33:49] [Render thread/INFO]: Connecting to play.example.org, 25565", 10)));
        assertFalse(CrashAnalyzer.sawWorld(null));
    }

    /** #776: 0x6E76003B, «nv». */
    @Test
    public void nvidiaExitCode() {
        assertTrue(CrashAnalyzer.nativeCrash(1853227067));
        assertFalse(CrashAnalyzer.nativeCrash(1));
        assertFalse(CrashAnalyzer.nativeCrash(HUNG));
        assertFalse(CrashAnalyzer.nativeCrash(0x40010004));
    }
}
