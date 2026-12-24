package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 24.12.2026, тікет #627: Radeon HD 7600M + Intel HD 3000, гра двічі закрилась з кодом 1114 на створенні вікна. */
public class Ticket627Test {
    private static final String LOG = "[11:45:54] [Render thread/INFO]: Loading Xaero's World Map - Stage 1/2\n"
            + "[11:45:58] [Render thread/INFO]: Backend library: LWJGL version 3.3.3-snapshot\n"
            + "[11:45:59] [Render thread/INFO]: Modifying process environment to apply workarounds for the AMD graphics driver...\n";

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-627").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("mrpack-627");
        i.setDir(dir);
        return i;
    }

    @Test
    public void driverDidNotStart() throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(build(), System.currentTimeMillis() - 1000, LOG, 1114);
        assertEquals("driver", d.key);
        assertTrue(d.dllInit);
        assertEquals(CrashAnalyzer.Action.NONE, d.action);
    }

    @Test
    public void otherCodesAndLaterCrashesAreNotIt() throws Exception {
        assertFalse(CrashAnalyzer.analyze(build(), System.currentTimeMillis() - 1000, LOG, 1).dllInit);
        assertFalse(CrashAnalyzer.analyze(build(), System.currentTimeMillis() - 1000,
                LOG + "[11:46:20] [Render thread/INFO]: Reloading ResourceManager: vanilla, fabric\n", 1114).dllInit);
    }
}
