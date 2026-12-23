package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 23.12.2026: каталог мап CurseForge: який файл у яку збірку і що лежить в архівах авторів. */
public class MapCatalogTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static ModrinthBrowse.PackVersion file(String type, String... games) {
        ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
        v.type = type;
        v.games.addAll(Arrays.asList(games));
        return v;
    }

    private static byte[] zip(Object... entries) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) entries[i]));
                z.write((byte[]) entries[i + 1]);
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    private static byte[] level(String game) throws IOException {
        return WorldImportTest.level(game, "vanilla", null, false);
    }

    private List<WorldImport.Found> worlds(byte[] archive) throws IOException {
        File f = new File(tmp.newFolder(), "map.zip");
        Files.write(f.toPath(), archive);
        return MapCatalog.worldsIn(f, tmp.newFolder());
    }

    private void refused(String why, byte[] archive) throws IOException {
        try {
            worlds(archive);
            fail("Мало бути: " + why);
        } catch (MapCatalog.MapException e) {
            assertEquals(why, e.getMessage());
        }
    }

    @Test
    public void exactFileThenNearestOlderNeverNewer() {
        ModrinthBrowse.PackVersion n = file("release", "1.21"), m = file("release", "1.19.2", "1.19.4"), o = file("release", "1.12.2");
        List<ModrinthBrowse.PackVersion> all = Arrays.asList(n, m, o);
        assertSame(n, MapCatalog.fileFor(all, "1.21"));
        assertSame(m, MapCatalog.fileFor(all, "1.20.1"));
        assertSame(o, MapCatalog.fileFor(all, "1.16.5"));
        assertNull("мапа новіша за гру: збірку не показувати", MapCatalog.fileFor(all, "1.8.9"));
        assertTrue(MapCatalog.exact(m, "1.19.4"));
        assertFalse(MapCatalog.exact(m, "1.20.1"));
    }

    @Test
    public void newNumberingIsNewer() {
        ModrinthBrowse.PackVersion f = file("release", "1.21.4");
        assertSame(f, MapCatalog.fileFor(Arrays.asList(f), "26.4"));
        assertNull(MapCatalog.fileFor(Arrays.asList(file("release", "26.1")), "1.21.11"));
    }

    @Test
    public void stableBeforeBeta() {
        ModrinthBrowse.PackVersion beta = file("beta", "1.21"), good = file("release", "1.21");
        assertSame(good, MapCatalog.fileFor(Arrays.asList(beta, good), "1.21"));
        assertSame(good, MapCatalog.newest(Arrays.asList(beta, good)));
        assertSame(beta, MapCatalog.newest(Arrays.asList(beta)));
        assertNull(MapCatalog.newest(Arrays.<ModrinthBrowse.PackVersion>asList()));
    }

    @Test
    public void gameOfNewBuild() {
        ModrinthBrowse.PackVersion f = file("release", "1.21.1", "1.20.1", "Java 21");
        assertEquals("до завантаження: найновіша з позначених", "1.21.1", MapCatalog.gameFor(f, null));
        assertEquals("1.20.1", MapCatalog.gameFor(f, "1.20.1"));
        assertEquals("1.20.1", MapCatalog.gameFor(f, "1.19.4"));
        assertEquals("автор позначив старішу за справжню", "1.21.4", MapCatalog.gameFor(f, "1.21.4"));
        assertNull(MapCatalog.gameFor(file("release"), null));
    }

    @Test
    public void worldsOfAuthorsArchives() throws IOException {
        assertEquals(1, worlds(zip("level.dat", level("1.12.2"), "region/r.0.0.mca", new byte[8])).size());
        List<WorldImport.Found> two = worlds(zip("readme.txt", new byte[1], "A/level.dat", level("1.21"), "B/level.dat", level("1.21")));
        assertEquals(2, two.size());
        List<WorldImport.Found> inner = worlds(zip("shot.png", new byte[3], "Map.zip", zip("World/level.dat", level("1.16.5"))));
        assertEquals("архів в архіві", 1, inner.size());
        assertEquals("1.16.5", inner.get(0).mc());
    }

    @Test
    public void refusedArchives() throws IOException {
        refused("none", zip("readme.txt", new byte[1]));
        refused("bedrock", zip("level.dat", level(null), "db/CURRENT", new byte[1]));
        refused("archive", new byte[]{'R', 'a', 'r', '!', 0x1A, 7, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22});
    }

    @Test
    public void vanillaMapSavedWithForgeGoesToVanilla() throws IOException {
        File dir = tmp.newFolder();
        MapCatalog.Ready r = new MapCatalog.Ready(dir);
        File f = new File(dir, "map.zip");
        Files.write(f.toPath(), zip("W/level.dat", WorldImportTest.level("1.20.1", "forge", null, false, "minecraft", "forge", "optifine")));
        r.worlds.addAll(MapCatalog.worldsIn(f, dir));
        r.inspect();
        assertTrue(r.mods.toString(), r.mods.isEmpty());
        assertEquals("1.20.1", r.game());
        r.close();
        assertFalse(dir.exists());
    }

    @Test
    public void innerArchiveCannotEscape() throws IOException {
        List<WorldImport.Found> w = worlds(zip("a/../../evil.zip", zip("World/level.dat", level("1.16.5"))));
        assertEquals(1, w.size());
        assertFalse(new File(tmp.getRoot(), "evil.zip").exists());
    }
}
