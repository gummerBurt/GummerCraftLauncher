package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

/** 25.12.2026: своя збірка e4all там, де на сайтах немає мода для гри через інтернет. */
public class OwnModsTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private static final String[] FORGE = {"forge"}, FABRIC = {"fabric"}, QUILT = {"quilt", "fabric"}, NEO = {"neoforge"};

    private static JsonNode table() throws Exception {
        try (InputStream in = ModSets.class.getResourceAsStream("mod-sets.json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    private static String file(String game, String[] loaders) throws Exception {
        OwnMods.Own o = OwnMods.find(table(), "e4all", game, loaders);
        return o == null ? null : o.file;
    }

    @Test
    public void onlyTheGapIsOurs() throws Exception {
        for (String g : new String[]{"1.21", "1.21.1", "1.21.11", "26.3", "26.4", "26.4.1"}) {
            assertTrue(g, file(g, FORGE).contains("forge-modern"));
        }
        for (String g : new String[]{"26.4", "26.4.1"}) {
            assertTrue(g, file(g, FABRIC).contains("fabric"));
            assertEquals(g, file(g, FABRIC), file(g, QUILT));
            assertTrue(g, file(g, NEO).contains("neoforge"));
        }
        // тут є e4mc
        assertNull(file("1.20.1", FORGE));
        assertNull(file("1.21.1", NEO));
        assertNull(file("26.3", FABRIC));
        assertNull(OwnMods.find(table(), "e4mc", "26.4.1", FORGE));
        assertNull(file(null, FORGE));
        assertNull(file("26.4.1", null));
    }

    @Test
    public void rowsAreComplete() throws Exception {
        for (JsonNode f : table().path("own").path("e4all")) {
            String l = f.path("loaders").get(0).asText(), g = f.path("games").get(0).asText();
            OwnMods.Own o = OwnMods.find(table(), "e4all", g, new String[]{l});
            assertNotNull(l + " " + g, o);
            assertFalse(o.urls.isEmpty());
            for (String u : o.urls) assertTrue(u, u.startsWith("https://cdn.gummer") && u.endsWith("/" + o.file));
        }
    }

    @Test
    public void strangeRowsAreRefused() throws Exception {
        String sha = new String(new char[128]).replace('\0', 'a');
        String row = "{\"own\":{\"e4all\":[{\"loaders\":[\"forge\"],\"games\":[\"1\"],\"file\":\"%s\",\"sha512\":\"%s\",\"urls\":[]}]}}";
        ObjectMapper m = new ObjectMapper();
        assertNotNull(OwnMods.find(m.readTree(String.format(row, "a.jar", sha)), "e4all", "1", FORGE));
        for (String bad : new String[]{"../a.jar", "a/b.jar", ".a.jar", "a.exe", ""}) {
            assertNull(bad, OwnMods.find(m.readTree(String.format(row, bad, sha)), "e4all", "1", FORGE));
        }
        assertNull(OwnMods.find(m.readTree(String.format(row, "a.jar", "aa")), "e4all", "1", FORGE));
    }

    @Test
    public void foreignAddressIsNotDownloaded() throws Exception {
        String sha = new String(new char[128]).replace('\0', 'a');
        OwnMods.Own o = new OwnMods.Own("e4all", "a.jar", sha, Arrays.asList("http://cdn.gummercraft.fun/a.jar", "https://example.invalid/a.jar"));
        assertFalse(OwnMods.install(o, dir.getRoot()));
        assertEquals(0, dir.getRoot().list().length);
        Files.write(new File(dir.getRoot(), "a.jar").toPath(), new byte[]{1});
        assertTrue("вже стоїть", OwnMods.install(o, dir.getRoot()));
    }
}
