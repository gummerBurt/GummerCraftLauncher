package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 18.12.2026 (тікет #493): «Повернути як було» з текою в OneDrive. */
public class SnapshotMoveTest {

    /** Тека призначення вже є (лишилась порожньою після збою): вміст переноситься в неї по файлах. */
    @Test
    public void moveIntoExisting() throws Exception {
        File root = Files.createTempDirectory("gc-1812m").toFile();
        File from = new File(root, "mods"), to = new File(root, "after/mods");
        assertTrue(new File(from, "sub").mkdirs());
        assertTrue(to.mkdirs());
        Files.write(new File(from, "a.jar").toPath(), "a".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(from, "sub/b.toml").toPath(), "b".getBytes(StandardCharsets.UTF_8));
        BuildDoctor.Snapshot.moveDir(from.toPath(), to.toPath());
        assertEquals("a", new String(Files.readAllBytes(new File(to, "a.jar").toPath()), StandardCharsets.UTF_8));
        assertEquals("b", new String(Files.readAllBytes(new File(to, "sub/b.toml").toPath()), StandardCharsets.UTF_8));
        assertFalse(from.exists());
    }

    /** Звичайний випадок: тека переноситься цілою. */
    @Test
    public void moveWhole() throws Exception {
        File root = Files.createTempDirectory("gc-1812w").toFile();
        File from = new File(root, "mods"), to = new File(root, "after/mods");
        assertTrue(from.mkdirs());
        assertTrue(to.getParentFile().mkdirs());
        Files.write(new File(from, "a.jar").toPath(), "a".getBytes(StandardCharsets.UTF_8));
        BuildDoctor.Snapshot.moveDir(from.toPath(), to.toPath());
        assertTrue(new File(to, "a.jar").isFile());
        assertFalse(from.exists());
    }
}
