package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 24.12.2026, тікет #638: кеш хешів з'являвся всередині шейдерпака, і «Помічник» називав його пошкодженим файлом модпака. */
public class Ticket638Test {

    @Test
    public void cacheOnlyInGameFolder() {
        File game = new File("build/x/minecraft").getAbsoluteFile();
        assertEquals(game, ModSides.gameOf(new File(game, "mods/a.jar")));
        assertEquals(game, ModSides.gameOf(new File(game, "shaderpacks/a.zip")));
        assertEquals(game, ModSides.gameOf(new File(game, "resourcepacks/a.zip")));
        assertNull(ModSides.gameOf(new File(game, "shaderpacks/Pack/shaders/world0/a.csh")));
        assertNull(ModSides.gameOf(new File(game, "shaderpacks/Pack/a.txt")));
        assertNull(ModSides.gameOf(new File(game, "resourcepacks/Pack/mods/a.json")));
    }

    @Test
    public void hashOfShaderFileStillWorks() throws Exception {
        File dir = Files.createTempDirectory("gc-638").toFile();
        File f = new File(dir, "shaderpacks/Pack/shaders/a.csh");
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), "abc".getBytes("UTF-8"));
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", ModSides.sha1Cached(f));
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", ModSides.sha1IfKnown(f));
    }
}
