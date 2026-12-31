/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.persistence.Persistence;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 27.12.2026: час сеансу не губиться, якщо лаунчер закрили раніше за гру або вимкнувся ПК. */
public class PlaySessionTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    private Instance build(long sec) throws Exception {
        File dir = tmp.newFolder();
        Instance i = Persistence.load(new File(dir, "instance.json"), Instance.class);
        i.setDir(dir);
        i.setName(dir.getName());
        i.setPlaySeconds(sec);
        Persistence.commit(i);
        return i;
    }

    private static long onDisk(Instance i) {
        return ((Instance) Persistence.load(new File(i.getDir(), "instance.json"), Instance.class)).getPlaySeconds();
    }

    @Test
    public void logIsMoreExactThanTheLastTick() {
        long at = 1_800_000_000_000L;
        assertEquals("ПК вимкнувся: лог на 40 с новіший за запис", 640_000, PlaySession.length(at, 600, at + 640_000));
        assertEquals("лаунчер закрили, гра йшла ще годину", 4_200_000, PlaySession.length(at, 600, at + 4_200_000));
        assertEquals("логу немає", 600_000, PlaySession.length(at, 600, 0));
        assertEquals("лог з іншого запуску", 600_000, PlaySession.length(at, 600, at - 5000));
        assertEquals("лог змінили через місяць", 600_000, PlaySession.length(at, 600, at + 30L * 86_400_000));
    }

    @Test
    public void lostSessionIsCountedOnce() throws Exception {
        Instance i = build(1000);
        long at = System.currentTimeMillis() - 7_200_000;
        PlaySession.write(i.getDir(), Collections.singletonList(new PlaySession.Saved(at, 1800, -1, "")));
        PlaySession.recover(i);
        assertEquals(2800, i.getPlaySeconds());
        assertEquals("записано на диск", 2800, onDisk(i));
        assertFalse("рядок прибрано", new File(i.getDir(), PlaySession.FILE).exists());
        PlaySession.recover(i);
        assertEquals("другий раз не додається", 2800, i.getPlaySeconds());
    }

    @Test
    public void twoLostSessionsAndBrokenLines() throws Exception {
        Instance i = build(0);
        long at = System.currentTimeMillis() - 86_400_000;
        Files.write(new File(i.getDir(), PlaySession.FILE).toPath(),
                (at + " 600 -1\n" + (at + 9_000_000) + " 300 -1\nжах\n18000000000").getBytes(StandardCharsets.UTF_8));
        // не ASCII: файл обірвано посеред запису, час втрачено, але лаунчер працює
        PlaySession.recover(i);
        assertEquals(0, i.getPlaySeconds());
        Files.write(new File(i.getDir(), PlaySession.FILE).toPath(),
                (at + " 600 -1\n" + (at + 9_000_000) + " 300 -1\n18000000000").getBytes(StandardCharsets.UTF_8));
        PlaySession.recover(i);
        assertEquals(900, i.getPlaySeconds());
    }

    /** Два відкриті лаунчери: за грою стежить один, другий підхоплює її, коли першого вже немає. */
    @Test
    public void oneLauncherLooksAfterTheGame() throws Exception {
        long pid = 4_000_000_000L + System.nanoTime() % 1000;
        java.nio.file.Path f = new File(System.getProperty("java.io.tmpdir"), "gummer-game-" + pid + ".lock").toPath();
        java.nio.channels.FileChannel first = java.nio.channels.FileChannel.open(f, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
        assertTrue(first.tryLock() != null);
        assertFalse("перший лаунчер живий", PlaySession.own(pid));
        first.close();
        assertTrue("першого закрито", PlaySession.own(pid));
        assertTrue("свою гру видно й удруге", PlaySession.own(pid));
        PlaySession.disown(pid);
        assertFalse("замок прибрано", Files.exists(f));
        assertFalse("немає номера процесу", PlaySession.own(-1));
    }

    @Test
    public void runningGameOfThisLauncherIsNotRecovered() throws Exception {
        Instance i = build(50);
        long at = System.currentTimeMillis() - 120_000;
        Process p = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-version").redirectErrorStream(true).start();
        PlaySession.started(i, p, at);
        assertEquals(1, PlaySession.read(i.getDir()).size());
        PlaySession.recover(i); // список збірок перечитали посеред гри
        assertEquals(50, i.getPlaySeconds());
        PlaySession.ended(i, at);
        assertTrue(i.getPlaySeconds() >= 170);
        assertTrue(PlaySession.read(i.getDir()).isEmpty());
        p.waitFor();
    }

    /** Відкрито два лаунчери: рядок забирає лише один з них, другий часу не додає. */
    @Test
    public void onlyOneLauncherTakesTheSession() throws Exception {
        Instance i = build(10);
        long at = System.currentTimeMillis() - 600_000;
        PlaySession.write(i.getDir(), java.util.Arrays.asList(new PlaySession.Saved(at, 600, 7, ""), new PlaySession.Saved(at + 1, 5, 8, "")));
        assertTrue(PlaySession.close(i, at));
        assertFalse("уже дораховано", PlaySession.close(i, at));
        assertEquals("чужий сеанс лишився", 1, PlaySession.read(i.getDir()).size());
    }

    @Test
    public void counterIdStaysWithTheBuild() throws Exception {
        Instance i = build(5);
        assertNull(i.getPlayId());
        String id = PlayTime.id(i);
        assertTrue(id, id.matches("[0-9a-f]{16}"));
        assertEquals(id, PlayTime.id(i));
        assertEquals(id, ((Instance) Persistence.load(new File(i.getDir(), "instance.json"), Instance.class)).getPlayId());
        PlaySession.write(i.getDir(), new ArrayList<PlaySession.Saved>());
    }
}
