package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 15.12.2026: тікети #418 (MouseTweaks для 1.20.6 у Forge 1.12.2) і #420, #422 (Horizon, os error 448). */
public class Tickets1512Test {

    @Test
    public void untrustedMount() {
        assertTrue(CrashAnalyzer.untrustedMount("Horizon: The path cannot be traversed because it contains an untrusted mount point. (os error 448)"));
        assertFalse(CrashAnalyzer.untrustedMount("Horizon: The system cannot find the path specified. (os error 3)"));
        assertFalse(CrashAnalyzer.untrustedMount(null));
    }

    @Test
    public void ticket433() {
        assertTrue(CrashAnalyzer.horizonGlHang("thread 'main' panicked at gles/device.rs:1740:50:\nCould not lock adapter context. This is most-likely a deadlock."));
        assertFalse(CrashAnalyzer.horizonGlHang("Horizon renderer: trying OpenGL"));
        assertFalse(CrashAnalyzer.horizonGlHang(null));
    }

    @Test
    public void ticket418() throws Exception {
        File dir = Files.createTempDirectory("gc-418").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        File jar = new File(mods, "MouseTweaks-forge-mc1.20.6-2.26.jar");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            z.putNextEntry(new ZipEntry("mousetweaks.mixins.json"));
            z.write("{}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        Instance i = new Instance();
        i.setName("forge-1.12.2");
        i.setDir(dir);
        String log = "org.spongepowered.asm.launch.MixinInitialisationError: Error initialising mixin config mousetweaks.mixins.json\n"
                + "Caused by: java.lang.IllegalArgumentException: The requested compatibility level JAVA_17 could not be set. Level is not supported\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.mixinJavaLevel(i, log, null);
        assertNotNull(d);
        assertEquals("modWrongGame", d.key);
        assertEquals("1.20.6", d.modFor);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
        assertEquals(jar.getName(), d.modFile.getName());
        assertNull(CrashAnalyzer.mixinJavaLevel(i, "Error initialising mixin config mousetweaks.mixins.json", null));
    }
}
