/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.InstanceList;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

/** 17.12.2026: баги з тесту 1.46 гаммера (сценарії 1, 3, 4, 6, 12). */
public class Test1712FixesTest {

    private static File temp() throws Exception {
        return Files.createTempDirectory("gc-1712").toFile();
    }

    /** Старий об'єкт збірки після зміни версії не відтворює свою теку (порожня «збірка» copy-mxrthjul). */
    @Test
    public void movedInstanceDoesNotRecreateDir() throws Exception {
        File root = temp();
        Instance i = new Instance();
        i.setName("copy-old");
        i.setDir(new File(root, "copy-old"));
        i.markDirGone("copy-new");
        i.getDir();
        i.getContentDir();
        assertFalse(new File(root, "copy-old").exists());

        Instance fresh = new Instance();
        fresh.setName("copy-fresh");
        fresh.setDir(new File(root, "copy-fresh"));
        assertTrue(fresh.getContentDir().isDirectory()); // звичайна збірка, як і раніше, теку створює
    }

    /** Тека лише з кешем хешів модів не збірка. */
    @Test
    public void hashCacheIsPhantom() throws Exception {
        File dir = new File(temp(), "copy-mxrthjul");
        File mc = new File(dir, "minecraft");
        assertTrue(mc.mkdirs());
        Files.write(new File(mc, ModSides.HASH_FILE).toPath(), "{}".getBytes("UTF-8"));
        assertTrue(InstanceList.isPhantom(dir));
        Files.write(new File(mc, "options.txt").toPath(), "guiScale:3".getBytes("UTF-8"));
        assertFalse(InstanceList.isPhantom(dir));
    }

    /** Між BuildFolders.renamed і перечитуванням списку стара збірка лишається у своїй папці. */
    @Test
    public void staleInstanceStaysInFolder() {
        LauncherPrefs.set("buildFolders", "");
        String id = BuildFolders.create("Тестова папка", Arrays.asList("copy-a", "copy-b"));
        Instance old = new Instance();
        old.setName("copy-a");
        BuildFolders.renamed("copy-a", "copy-c");
        assertNull(BuildFolders.folderOf(old)); // так було: збірка «з'їжджала вниз»
        old.markDirGone("copy-c");
        assertNotNull(BuildFolders.folderOf(old));
        assertEquals(id, BuildFolders.folderOf(old).id);
        LauncherPrefs.set("buildFolders", "");
    }

    /** Копія, що чекає першого запуску, для гравця вже готова. */
    @Test
    public void copyAwaitsFirstLaunch() {
        Instance c = new Instance();
        c.setName("copy-x");
        c.setLocal(true);
        c.setInstalled(false);
        assertFalse(InstanceCopies.awaitsFirstLaunch(c)); // не копія: справді не встановлено
        c.setCopyOf("fabric-26.4");
        assertTrue(InstanceCopies.awaitsFirstLaunch(c));
        c.setInstalled(true);
        assertFalse(InstanceCopies.awaitsFirstLaunch(c));
    }
}
