package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026, Leonid22: CodeChickenLib не пише класи на диск, чуже значення не міняється. */
public class ChickenDumpTest {

    private static File build(String jar, String cfg) throws Exception {
        File dir = Files.createTempDirectory("gc-ccl").toFile();
        File j = new File(dir, "mods/" + jar);
        assertTrue(j.getParentFile().mkdirs() && j.createNewFile());
        if (cfg != null) {
            assertTrue(new File(dir, "config").mkdirs());
            Files.write(cfg(dir).toPath(), cfg.getBytes(StandardCharsets.UTF_8));
        }
        return dir;
    }

    private static File cfg(File dir) {
        return new File(dir, "config/CodeChickenLib.cfg");
    }

    private static String text(File dir) throws Exception {
        return new String(Files.readAllBytes(cfg(dir).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void turnedOffOnce() throws Exception {
        File d = build("CodeChickenCore-1.7.10-1.0.7.48-universal.jar", null);
        assertTrue(ChickenDump.apply(d, "1.7.10"));
        assertEquals("dump_asm=false\n", text(d));
        assertFalse(ChickenDump.apply(d, "1.7.10"));
        assertTrue(ChickenDump.apply(build("1.7.10/CodeChickenLib-1.7.10-1.1.3.141-universal.jar", null), "1.7.10"));
    }

    @Test
    public void otherSettingsStay() throws Exception {
        File d = build("NotEnoughItems-1.7.10-1.0.5.120-universal.jar", "#comment\n\ntextify=true");
        assertTrue(ChickenDump.apply(d, "1.7.10"));
        assertEquals("#comment\n\ntextify=true\ndump_asm=false\n", text(d));
        File own = build("NotEnoughItems-1.7.10-1.0.5.120-universal.jar", "dump_asm=true\n");
        assertFalse(ChickenDump.apply(own, "1.7.10"));
        assertEquals("dump_asm=true\n", text(own));
    }

    @Test
    public void otherBuildsUntouched() throws Exception {
        File d = build("FiskHeroes-1.7.10-2.3.0.jar", null);
        assertFalse(ChickenDump.apply(d, "1.7.10"));
        assertFalse(cfg(d).exists());
    }
}
