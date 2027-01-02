/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** 01.01.2027: між якими дисками обирає новачок і що лишається в старій теці після переїзду на ходу. */
public class DisksTest {

    private static final long GB = 1024L * 1024 * 1024;
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private Supplier<File[]> roots;
    private Predicate<File> internal;

    @Before
    public void keep() {
        Assume.assumeTrue(System.getProperty("os.name", "").startsWith("Windows"));
        roots = Disks.roots;
        internal = Disks.internal;
    }

    @After
    public void restore() {
        if (roots != null) Disks.roots = roots;
        if (internal != null) Disks.internal = internal;
    }

    /** «Диск», якого немає на цьому ПК: вільне місце задає тест, а тека для перевірки запису справжня. */
    private File disk(String name, final long free) throws Exception {
        final File d = tmp.newFolder(name);
        return new File(d.getPath()) {
            @Override
            public long getUsableSpace() {
                return free;
            }
        };
    }

    private File here() {
        File r = tmp.getRoot().getAbsoluteFile();
        while (r.getParentFile() != null) r = r.getParentFile();
        return r;
    }

    private List<Disks.Disk> list(File base, File... others) {
        final File[] all = new File[others.length + 1];
        System.arraycopy(others, 0, all, 0, others.length);
        all[others.length] = here();
        Disks.roots = () -> all;
        return Disks.forBuilds(base);
    }

    @Test
    public void oneDiskAsksNothing() {
        assertTrue(list(new File(tmp.getRoot(), "GummerCraft")).isEmpty());
    }

    @Test
    public void secondDiskIsOfferedWithItsOwnFolder() throws Exception {
        Disks.internal = r -> true;
        File d = disk("D", 340 * GB);
        List<Disks.Disk> l = list(new File(tmp.getRoot(), "GummerCraft"), d);
        assertEquals(2, l.size());
        assertTrue("теперішній диск перший, хоч у переліку він останній", l.get(0).current);
        assertEquals(new File(d, "GummerCraft").getAbsolutePath(), l.get(1).dir.getAbsolutePath());
        assertFalse(l.get(1).ours);
    }

    @Test
    public void stickFullAndUnknownDisksAreNotOffered() throws Exception {
        final File stick = disk("E", 60 * GB), full = disk("F", 4 * GB);
        Disks.internal = r -> r != stick;
        assertTrue("флешка і повний диск: наче диск один", list(new File(tmp.getRoot(), "GummerCraft"), stick, full).isEmpty());
        Disks.internal = r -> {
            throw new IllegalStateException("Windows не відповіла");
        };
        assertTrue("не вдалося визначити: не питаємо", list(new File(tmp.getRoot(), "GummerCraft"), disk("G", 60 * GB)).isEmpty());
    }

    @Test
    public void folderFromLastTimeIsRecognised() throws Exception {
        Disks.internal = r -> true;
        File d = disk("D", 340 * GB);
        Files.createDirectories(new File(d, "GummerCraft/instances").toPath());
        Files.write(new File(d, "GummerCraft/config.json").toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        assertTrue(list(new File(tmp.getRoot(), "GummerCraft"), d).get(1).ours);
    }

    private static Disks.Disk of(String root, long free, boolean current) {
        return new Disks.Disk(new File(root), new File(root, "GummerCraft"), free, current, false);
    }

    @Test
    public void tightDiskGivesWayToTheRoomiest() {
        Disks.Disk c = of("C:\\", 280 * GB, true), d = of("D:\\", 600 * GB, false), e = of("E:\\", 90 * GB, false);
        assertSame("на теперішньому місця досить", c, Disks.best(Arrays.asList(c, d)));
        Disks.Disk tight = of("C:\\", 12 * GB, true);
        assertSame(d, Disks.best(Arrays.asList(tight, e, d)));
        Disks.Disk tighter = of("D:\\", 9 * GB, false);
        assertSame("другий ще тісніший", tight, Disks.best(Arrays.asList(tight, tighter)));
        assertEquals("D:", d.letter());
    }

    @Test
    public void realDisksAnswerWithoutErrors() {
        for (Disks.Disk d : Disks.forBuilds(new File(here(), "GummerCraft-disks-test"))) assertTrue(d.letter(), d.free >= 0);
    }

    @Test
    public void leftoversAreOnlyOursAndOnlyWithoutBuilds() throws Exception {
        File old = tmp.newFolder("old", "GummerCraft");
        for (String n : new String[]{"cache/a.json", "account-cache/b", "config.json", "fabric_games.json", "bootstrap.yml", "portable.txt", "мої нотатки.txt"}) {
            File f = new File(old, n);
            Files.createDirectories(f.getParentFile().toPath());
            Files.write(f.toPath(), new byte[]{1});
        }
        List<File> l = DataDirMove.leftovers(old);
        String[] names = l.stream().map(File::getName).sorted().toArray(String[]::new);
        assertEquals("[account-cache, cache, config.json, fabric_games.json]", Arrays.toString(names));
        Files.createDirectories(new File(old, "instances/vanilla-1.21").toPath());
        assertEquals("у старій теці з'явилась збірка: нічого не чіпаємо", Collections.<File>emptyList(), DataDirMove.leftovers(old));
    }

    /** 02.01.2027: новачок вказує теку, а не лише диск. */
    @Test
    public void ownFolderForBuilds() throws Exception {
        File base = tmp.newFolder("base"), empty = tmp.newFolder("games"), busy = tmp.newFolder("busy");
        Assume.assumeTrue(com.gummer.launcher.crash.DiskCheck.free(empty) > Disks.ENOUGH);
        Disks.Disk d = DataDirMoveUi.forBuilds(null, base, empty);
        assertTrue(d.custom);
        assertFalse(d.current);
        assertEquals(DataDirMove.resolve(empty, base).dir, d.dir);
        Files.write(new File(busy, "foto.txt").toPath(), new byte[]{1});
        assertEquals("у теці чужі файли: своя тека всередині", new File(busy, "GummerCraft"), DataDirMoveUi.forBuilds(null, base, busy).dir);
        assertTrue("та сама тека: нічого не переноситься", DataDirMoveUi.forBuilds(null, base, base).current);
    }

    /** 02.01.2027: порожня тека, яку створив майстер, не збірка. */
    @Test
    public void emptyFolderIsNotABuild() throws Exception {
        File base = tmp.newFolder("hollow");
        assertFalse(DataDirLive.hasBuilds(base));
        Files.createDirectories(new File(base, "instances/fabric-1.21.1/minecraft/mods").toPath());
        assertFalse(DataDirLive.hasBuilds(base));
        Files.write(new File(base, "instances/fabric-1.21.1/instance.json").toPath(), new byte[]{1});
        assertTrue(DataDirLive.hasBuilds(base));
    }
}
