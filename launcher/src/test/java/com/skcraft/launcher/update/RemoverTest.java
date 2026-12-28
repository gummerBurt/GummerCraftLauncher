/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.skcraft.launcher.update;

import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 28.12.2026: видалена копія не лишає порожньої теки, коли хтось ще питає її шлях, а звичайну збірку можна встановити знову. */
public class RemoverTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Instance removed(String name) throws Exception {
        File dir = tmp.newFolder(name);
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(mods, "a.jar").toPath(), new byte[]{1});
        Instance i = new Instance();
        i.setName(name);
        i.setDir(dir);
        new Remover(i).call();
        assertFalse(dir.exists());
        return i;
    }

    @Test
    public void deletedCopyStaysDeleted() throws Exception {
        Instance i = removed("copy-abc");
        i.getContentDir();
        assertFalse(i.getDir().exists());
    }

    @Test
    public void ordinaryBuildCanBeInstalledAgain() throws Exception {
        Instance i = removed("fabric-1.21.11");
        assertTrue(i.getContentDir().isDirectory());
    }
}
