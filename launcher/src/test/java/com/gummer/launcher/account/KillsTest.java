/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.PlayTime;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.persistence.Persistence;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

/** 29.12.2026: «На якому аккаунті вбив дракона - на той аккаунт і значок. Локальні аккаунти ігноруються взагалі». */
public class KillsTest {

    private static final String ME = "11111111222233334444555555555555", FRIEND = "aaaaaaaa222233334444555555555555", OTHER_LOCAL = "bbbbbbbb222233334444555555555555";
    private static final Collection<String> IDS = java.util.Arrays.asList(ME, OTHER_LOCAL);

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Before
    public void clean() {
        LauncherPrefs.set("awards.killsCounted", true);
        for (String n : new String[]{"vemchik", "sparky"}) LauncherPrefs.set("awards.kills." + n, "");
    }

    private Instance build() throws IOException {
        File dir = tmp.newFolder();
        Instance i = Persistence.load(new File(dir, "instance.json"), Instance.class);
        i.setDir(dir);
        i.setName(dir.getName());
        i.setTitle("Проба");
        i.setInstalled(true);
        return i;
    }

    private static void world(Instance i, String name, String uuid, int dragons, int withers) throws IOException {
        File w = new File(new File(i.getContentDir(), "saves"), name);
        Files.createDirectories(new File(w, "stats").toPath());
        new File(w, "level.dat").createNewFile();
        Files.write(new File(w, "stats/" + uuid + ".json").toPath(), ("{\"stats\":{\"minecraft:killed\":{\"minecraft:ender_dragon\":" + dragons
                + ",\"minecraft:wither\":" + withers + "}}}").getBytes(StandardCharsets.UTF_8));
    }

    private static void wait(String nick, int dragons, int withers) {
        assertArrayEquals(nick, new int[]{dragons, withers}, Kills.waiting(nick));
    }

    /** Той самий світ і той самий нік у грі, а Акаунти ГК різні. */
    @Test
    public void killGoesToTheAccountOfTheGame() throws IOException {
        Instance i = build();
        world(i, "A", ME, 1, 0);
        i.setPlayOwner("vemchik");
        Kills.begin(i, IDS);
        world(i, "A", ME, 2, 1);
        Kills.end(i, "Sparky", IDS);
        wait("sparky", 1, 1);
        wait("vemchik", 0, 0);

        Kills.begin(i, IDS);
        world(i, "A", ME, 3, 1);
        Kills.end(i, "Vemchik", IDS);
        wait("sparky", 1, 1);
        wait("vemchik", 1, 0);
        Kills.begin(i, IDS);
        Kills.end(i, "Vemchik", IDS);
        wait("vemchik", 1, 0); // вдруге не рахується
    }

    @Test
    public void localNickDoesNotMatterButFriendsDo() throws IOException {
        Instance i = build();
        world(i, "A", ME, 0, 0);
        Kills.begin(i, IDS);
        world(i, "A", OTHER_LOCAL, 1, 0); // той самий гравець, інший локальний акаунт
        world(i, "A", FRIEND, 5, 5);
        world(i, "B", "cccccccc222233334444555555555555", 0, 1); // новий світ, у ньому лише один гравець
        Kills.end(i, "Sparky", IDS);
        wait("sparky", 1, 1);
    }

    @Test
    public void oldKillsBelongToTheOwnerOfTheBuild() throws IOException {
        LauncherPrefs.set("awards.killsCounted", false);
        Instance i = build();
        world(i, "A", ME, 1, 2);
        world(i, "A", FRIEND, 9, 9);
        Kills.count(Collections.singletonList(i), IDS);
        assertArrayEquals("ще ніхто не входив", new int[2], Kills.old(Collections.singletonList(i), "Vemchik"));
        PlayTime.claim(i, "Vemchik");
        Instance disk = Persistence.load(new File(i.getDir(), "instance.json"), Instance.class);
        assertArrayEquals(new int[]{1, 2}, Kills.old(Collections.singletonList(disk), "VEMCHIK"));
        assertArrayEquals(new int[2], Kills.old(Collections.singletonList(disk), "Sparky"));
    }

    @Test
    public void worldBroughtFromElsewhereIsNobodys() throws IOException {
        Instance i = build();
        world(i, "A", ME, 4, 4);
        Kills.begin(i, IDS);
        assertNull(i.getKillOld());
        Kills.end(i, "Sparky", IDS);
        wait("sparky", 0, 0);
        world(i, "Backup", ME, 7, 0); // додали між іграми
        Kills.begin(i, IDS);
        Kills.end(i, "Sparky", IDS);
        wait("sparky", 0, 0);
    }

    @Test
    public void withoutSignIn() throws IOException {
        Instance i = build();
        world(i, "A", ME, 0, 0);
        Kills.begin(i, IDS);
        world(i, "A", ME, 1, 0);
        Kills.end(i, "", IDS); // збірка ще нічия: перемоги чекають її господаря, як і години
        wait("sparky", 0, 0);
        PlayTime.claim(i, "Vemchik");
        assertArrayEquals(new int[]{1, 0}, Kills.old(Collections.singletonList(i), "Vemchik"));

        world(i, "A", ME, 2, 0);
        Kills.end(i, "", IDS);
        wait("vemchik", 1, 0);
    }

    @Test
    public void killsWhileTheServerAnswers() {
        LauncherPrefs.set("awards.kills.sparky", "2 1");
        Kills.accepted("Sparky", new int[]{1, 1});
        wait("sparky", 1, 0);
    }
}
