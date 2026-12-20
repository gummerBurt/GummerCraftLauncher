package com.gummer.launcher.manage;

import com.skcraft.launcher.LauncherException;
import org.junit.Test;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 15.12.2026: попередня версія збірки після переходу на іншу версію Minecraft. */
public class GamePreviousTest {

    private static void put(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private static String get(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static File build(File root, String name, String copyOf) throws Exception {
        File d = new File(root, name);
        String json = "{`copyOf`:" + (copyOf == null ? "null" : "`" + copyOf + "`") + ",`playSeconds`:100}";
        put(new File(d, "instance.json"), json.replace('`', '"'));
        put(new File(d, "minecraft/mods/m.jar"), name);
        return d;
    }

    private static boolean json(File build, String part) throws Exception {
        return get(new File(build, "instance.json")).contains(part.replace('`', '"'));
    }

    private static File root() throws Exception {
        return Files.createTempDirectory("gc-previous").toFile();
    }

    @Test
    public void thereAndBackAndForth() throws Exception {
        File r = root(), old = build(r, "fabric-26.3", null), now = build(r, "copy-a", "fabric-26.4");
        put(new File(old, "minecraft/screenshots/1.png"), "1");
        put(new File(old, "minecraft/saves/W/level.dat"), "old");
        GamePrevious.attach(now, old, "26.3", 100, true);
        assertEquals(1, r.list().length);
        assertTrue(new File(now, "minecraft/screenshots/1.png").isFile());
        assertEquals("26.3", GamePrevious.read(now).game);

        // пограв у новій версії: світ і новий скріншот
        put(new File(now, "minecraft/saves/W/level.dat"), "new");
        assertTrue(new File(now, "minecraft/saves/W/level.dat").setLastModified(System.currentTimeMillis() + 5000));
        put(new File(now, "minecraft/screenshots/2.png"), "2");
        // лаунчер міг лишити порожню теку з назвою старої збірки
        put(new File(r, "fabric-26.3/" + UpdateBadges.FILE), "{}");
        assertEquals("fabric-26.3", GamePrevious.back(r, now, "26.4", 400));
        assertEquals(1, r.list().length);
        assertEquals("fabric-26.3", get(new File(old, "minecraft/mods/m.jar")));
        assertEquals("old", get(new File(old, "minecraft/saves/W/level.dat")));
        assertTrue(new File(old, "minecraft/screenshots/2.png").isFile());
        assertTrue(json(old, "`playSeconds`:400"));
        GamePrevious.Info i = GamePrevious.read(old);
        assertEquals("26.4", i.game);
        assertFalse("there is progress in 26.4", i.spare);

        assertEquals("copy-a", GamePrevious.back(r, old, "26.3", 400));
        assertEquals("new", get(new File(now, "minecraft/saves/W/level.dat")));
        assertNull(GamePrevious.read(new File(now, GamePrevious.DIR)));
    }

    /** Тим часом гравець встановив ту саму чисту версію: її не чіпати, збірка стає окремою. */
    @Test
    public void nameTaken() throws Exception {
        File r = root(), old = build(r, "fabric-26.3", null), now = build(r, "copy-a", "fabric-26.4");
        GamePrevious.attach(now, old, "26.3", 100, true);
        build(r, "fabric-26.3", null);
        put(new File(old, "minecraft/mods/m.jar"), "clean");
        String back = GamePrevious.back(r, now, "26.4", 100);
        assertTrue(back, back.startsWith(InstanceCopies.PREFIX));
        assertEquals("clean", get(new File(old, "minecraft/mods/m.jar")));
        assertTrue(json(new File(r, back), "`copyOf`:`fabric-26.3`"));
        assertTrue(GamePrevious.read(new File(r, back)).spare);
    }

    /** Старіша копія, де лишились світи, не зникає від другого переходу, і до неї можна дійти. */
    @Test
    public void keepsWorldsDeeper() throws Exception {
        File r = root(), a = build(r, "copy-a", "fabric-26.4"), b = build(r, "copy-b", "fabric-1.21.1"), c = build(r, "copy-c", "fabric-1.20.1");
        put(new File(a, "minecraft/saves/W/level.dat"), "a");
        GamePrevious.attach(b, a, "26.4", 0, false);
        GamePrevious.attach(c, b, "1.21.1", 0, true);
        assertNotNull(GamePrevious.read(new File(c, GamePrevious.DIR)));
        assertEquals("copy-b", GamePrevious.back(r, c, "1.20.1", 0));
        assertEquals("1.20.1", GamePrevious.read(b).game);
        File mid = new File(b, GamePrevious.DIR);
        assertEquals("26.4", GamePrevious.read(mid).game);
        assertEquals("a", get(new File(mid, "previous/minecraft/saves/W/level.dat")));
        assertEquals("copy-c", GamePrevious.back(r, b, "1.21.1", 0));
        assertEquals("a", get(new File(c, "previous/previous/minecraft/saves/W/level.dat")));
    }

    /** Гра тримає файл збірки (Windows): нічого не змінюється. */
    @Test
    public void busy() throws Exception {
        org.junit.Assume.assumeTrue(File.separatorChar != '/');
        com.skcraft.launcher.util.SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher", java.util.Locale.forLanguageTag("uk-UA"));
        File r = root(), old = build(r, "copy-a", "fabric-26.3"), now = build(r, "copy-b", "fabric-26.4");
        try (RandomAccessFile f = new RandomAccessFile(new File(old, "minecraft/mods/m.jar"), "rw")) {
            try {
                GamePrevious.checkFree(old);
                throw new AssertionError("free");
            } catch (LauncherException e) {
                assertFalse(e.getLocalizedMessage(), e.getLocalizedMessage().contains("migrate."));
            }
            try {
                GamePrevious.attach(now, old, "26.3", 0, true);
                throw new AssertionError("free");
            } catch (LauncherException e) {
                assertTrue(new File(old, "minecraft/mods/m.jar").isFile());
            }
        }
        GamePrevious.attach(now, old, "26.3", 0, true);
        try (RandomAccessFile f = new RandomAccessFile(new File(now, "minecraft/mods/m.jar"), "rw")) {
            try {
                GamePrevious.back(r, now, "26.4", 0);
                throw new AssertionError("free");
            } catch (LauncherException e) {
                assertEquals(1, r.list().length);
                assertEquals("26.3", GamePrevious.read(now).game);
            }
        }
    }

    @Test
    public void expires() {
        GamePrevious.Info i = new GamePrevious.Info();
        i.spare = true;
        i.play = 100;
        long day = 24L * 3600 * 1000;
        assertFalse(GamePrevious.expired(i, 100 + 7200, 29 * day));
        assertFalse(GamePrevious.expired(i, 200, 31 * day));
        assertTrue(GamePrevious.expired(i, 100 + 3600, 31 * day));
        i.spare = false;
        assertFalse(GamePrevious.expired(i, 100 + 7200, 400 * day));
    }
}
