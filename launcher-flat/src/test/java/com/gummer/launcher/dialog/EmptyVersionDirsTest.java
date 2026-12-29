package com.gummer.launcher.dialog;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.InstanceList;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 29.12.2026: пошук скріншотів і логів створював порожню теку кожній версії каталогу, понад тисячу за раз. */
public class EmptyVersionDirsTest {
    private static final long DAY = 24L * 3600 * 1000;

    private static Instance build(File root, String name) {
        Instance in = new Instance();
        in.setName(name);
        in.setDir(new File(root, name));
        return in;
    }

    @Test
    public void readingTheCatalogCreatesNothing() throws Exception {
        File root = Files.createTempDirectory("gc-dirs").toFile();
        List<Instance> all = new ArrayList<Instance>();
        for (int i = 0; i < 300; i++) all.add(build(root, "vanilla-1." + i));
        Instance mine = build(root, "fabric-1.21.1");
        assertTrue(new File(mine.peekDir(), "minecraft/screenshots").mkdirs());
        all.add(mine);

        List<Instance> found = GameFiles.onDisk(all);
        assertEquals(1, found.size());
        assertEquals("fabric-1.21.1", found.get(0).getName());
        for (Instance in : all) in.peekContentDir();
        assertEquals("нових тек немає", 1, root.list().length);
    }

    @Test
    public void onlyOldEmptyDirsAreRemoved() throws Exception {
        File root = Files.createTempDirectory("gc-sweep").toFile();
        long later = System.currentTimeMillis() + DAY;

        File ghost = new File(root, "vanilla-1.8");
        assertTrue(new File(ghost, "minecraft").mkdirs());
        assertFalse("щойно створена: може, це йде встановлення", InstanceList.dropEmpty(ghost, System.currentTimeMillis()));
        assertTrue(InstanceList.dropEmpty(ghost, later));
        assertFalse(ghost.exists());

        File world = new File(root, "vanilla-1.9");
        assertTrue(new File(world, "minecraft/saves").mkdirs());
        assertFalse("навіть порожня saves", InstanceList.dropEmpty(world, later));
        assertTrue(new File(world, "minecraft/saves").isDirectory());

        File file = new File(root, "vanilla-1.10");
        assertTrue(new File(file, "minecraft").mkdirs());
        Files.write(new File(file, "minecraft/options.txt").toPath(), new byte[]{1});
        assertFalse(InstanceList.dropEmpty(file, later));

        File installed = new File(root, "vanilla-1.11");
        assertTrue(new File(installed, "minecraft").mkdirs());
        Files.write(new File(installed, "instance.json").toPath(), new byte[]{1});
        assertFalse(InstanceList.dropEmpty(installed, later));

        File own = new File(root, "мої файли");
        assertTrue(new File(own, "інше").mkdirs());
        assertFalse(InstanceList.dropEmpty(own, later));
        assertEquals(4, root.list().length);
    }
}
