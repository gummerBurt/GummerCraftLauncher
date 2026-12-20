/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

/** 17.12.2026, перепрохід тесту 1.46 (сценарії 68-74). */
public class Test1712RetestTest {

    /** Копія на іншій версії стає в папку оригіналу, одразу за ним. */
    @Test
    public void copyGoesBesideOriginal() {
        LauncherPrefs.set("buildFolders", "");
        String id = BuildFolders.create("Нова", Arrays.asList("copy-a", "copy-b"));
        BuildFolders.besides("copy-a", "copy-new");
        assertEquals(Arrays.asList("copy-a", "copy-new", "copy-b"), BuildFolders.byId(id).builds);
        BuildFolders.besides("not-in-folder", "copy-x");
        assertNull(BuildFolders.folderOf("copy-x"));
        LauncherPrefs.set("buildFolders", "");
    }

    /** Повернення на попередню версію: оформлення поточної збірки йде з нею, старе лишається в копії. */
    @Test
    public void artFollowsTheBuild() throws Exception {
        File root = Files.createTempDirectory("gc-art").toFile();
        File was = new File(root, "was"), now = new File(root, "now");
        assertTrue(was.mkdirs() && now.mkdirs());
        // поточна збірка: стандартна іконка (файлу немає), свій фон; попередня копія: своя іконка
        Files.write(new File(was, InstanceArt.BACKGROUND).toPath(), "bg-current".getBytes("UTF-8"));
        Files.write(new File(now, InstanceArt.ICON).toPath(), "icon-old".getBytes("UTF-8"));
        GamePrevious.swapArt(was, now);
        assertFalse(new File(now, InstanceArt.ICON).exists()); // стандартна іконка лишилась стандартною
        assertEquals("bg-current", new String(Files.readAllBytes(new File(now, InstanceArt.BACKGROUND).toPath()), "UTF-8"));
        assertEquals("icon-old", new String(Files.readAllBytes(new File(was, InstanceArt.ICON).toPath()), "UTF-8"));
        assertFalse(new File(was, InstanceArt.BACKGROUND).exists());
    }
}
