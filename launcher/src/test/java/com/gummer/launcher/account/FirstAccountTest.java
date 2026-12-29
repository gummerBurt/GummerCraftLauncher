/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.PlayTime;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.persistence.Persistence;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 29.12.2026: старі години отримує найстаріший акаунт цього ПК, а не той, який відкрито під час оновлення. */
public class FirstAccountTest {

    private static final String KNOWN = "serverAccountKnown";

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();
    private String was;

    @Before
    public void two() {
        was = LauncherPrefs.getString(KNOWN, "[]");
        known("sparky", "Vemchik"); // останній використаний перший
        FirstAccount.since("vemchik", "");
        FirstAccount.since("sparky", "");
    }

    @After
    public void back() {
        LauncherPrefs.set(KNOWN, was);
    }

    private static void known(String... nicks) {
        StringBuilder b = new StringBuilder("[");
        for (String n : nicks) b.append(b.length() == 1 ? "" : ",").append("{\"nick\":\"").append(n).append("\",\"uuid\":\"\",\"token\":\"\",\"expires\":0}");
        LauncherPrefs.set(KNOWN, b.append("]").toString());
    }

    private static void dates() {
        FirstAccount.since("Vemchik", "1664124871");
        FirstAccount.since("Sparky", "1798549165");
    }

    private Instance build(long sec) throws IOException {
        File dir = tmp.newFolder();
        Instance i = Persistence.load(new File(dir, "instance.json"), Instance.class);
        i.setDir(dir);
        i.setName(dir.getName());
        i.setTitle("Проба");
        i.setInstalled(true);
        i.setPlaySeconds(sec);
        return i;
    }

    @Test
    public void oldTimeGoesToTheOldestNotTheOpenOne() throws IOException {
        dates();
        Instance i = build(504_000);
        assertEquals("новому акаунту ніде не показуємо чуже", 0, PlayTime.of(i, "Sparky"));
        PlayTime.claim(i, "Sparky");
        assertEquals("vemchik", i.getPlayOwner());
        assertEquals(504_000, PlayTime.of(i, "Vemchik"));
        assertEquals(0, PlayTime.of(i, "Sparky"));
        assertTrue(FirstAccount.chosen("Sparky"));
    }

    /** Без мережі дат немає: ніхто нічого не отримує, а нове награне не губиться. */
    @Test
    public void waitsForTheDates() throws IOException {
        Instance i = build(504_000);
        PlayTime.claim(i, "Sparky");
        assertNull(i.getPlayOwner());
        assertEquals(0, PlayTime.of(i, "Sparky"));
        assertEquals(0, PlayTime.of(i, "Vemchik"));
        PlayTime.add(i, 600_000, "Sparky");
        PlayTime.add(i, 300_000, "Vemchik");
        assertNull(i.getPlayOwner());
        assertEquals(600, PlayTime.of(i, "Sparky"));

        dates();
        PlayTime.claim(i, "Sparky");
        assertEquals("vemchik", i.getPlayOwner());
        assertEquals(504_300, PlayTime.of(i, "Vemchik"));
        assertEquals(600, PlayTime.of(i, "Sparky"));
        assertEquals(504_900, PlayTime.of(i, ""));
    }

    @Test
    public void newBuildBelongsToTheOneWhoPlays() throws IOException {
        dates();
        Instance i = build(0);
        PlayTime.add(i, 600_000, "Sparky");
        assertEquals("sparky", i.getPlayOwner());
        assertEquals(0, PlayTime.of(i, "Vemchik"));
    }

    @Test
    public void deletedAccountAndSingleAccount() {
        FirstAccount.since("vemchik", "gone");
        FirstAccount.since("sparky", "1798549165");
        assertEquals("sparky", FirstAccount.of("Sparky"));
        known("Sparky");
        FirstAccount.since("sparky", "");
        assertEquals("один акаунт: дата не потрібна", "sparky", FirstAccount.of("Sparky"));
        assertFalse(FirstAccount.chosen("Sparky"));
        known();
        assertEquals("guest", FirstAccount.of("Guest"));
    }
}
