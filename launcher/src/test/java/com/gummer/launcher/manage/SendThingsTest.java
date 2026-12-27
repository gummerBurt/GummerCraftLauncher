package com.gummer.launcher.manage;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Drops;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.manage.ModrinthBrowse.Kind;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

/** 27.12.2026: моди, шейдери, ресурспаки, мапи, скіни, схематики і світи в повідомленнях. */
public class SendThingsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static ProjectLink one(String text) {
        List<ProjectLink> l = ProjectLink.in(text);
        assertEquals(text, 1, l.size());
        return l.get(0);
    }

    @Test
    public void readsBothSites() {
        ProjectLink m = one("https://modrinth.com/mod/sodium");
        assertFalse(m.curse);
        assertEquals(Kind.MOD, m.kind);
        assertEquals("sodium", m.slug);
        assertEquals(Kind.SHADER, one("https://modrinth.com/shader/bsl-shaders").kind);
        assertEquals(Kind.RESOURCEPACK, one("http://www.modrinth.com/resourcepack/faithful-32x/").kind);
        ProjectLink c = one("глянь https://www.curseforge.com/minecraft/mc-mods/jei#238222");
        assertTrue(c.curse);
        assertEquals("jei", c.slug);
        assertEquals(238222, c.id);
        assertEquals(Kind.WORLD, one("https://www.curseforge.com/minecraft/worlds/skyblock").kind);
        assertEquals(Kind.RESOURCEPACK, one("https://www.curseforge.com/minecraft/texture-packs/faithful").kind);
    }

    @Test
    public void otherPagesStayLinks() {
        for (String s : new String[]{"https://modrinth.com/user/jellysquid3", "https://modrinth.com/mod/sodium/version/abc", "https://modrinth.com/mod/sodium?x=1",
                "https://evil.com/modrinth.com/mod/sodium", "https://modrinth.com.evil.com/mod/sodium", "modrinth.com/mod/sodium", "https://www.curseforge.com/minecraft/mc-mods/jei/files/1",
                "https://www.curseforge.com/wow/addons/jei", "", null}) {
            assertFalse(String.valueOf(s), ProjectLink.has(s));
        }
    }

    @Test
    public void endOfSentenceIsNotPartOfTheName() {
        assertEquals("sodium", one("Став https://modrinth.com/mod/sodium.").slug);
        assertEquals("sodium", one("(https://modrinth.com/mod/sodium)").slug);
        assertEquals(2, ProjectLink.in("https://modrinth.com/mod/sodium https://modrinth.com/mod/iris https://modrinth.com/mod/Sodium").size());
    }

    @Test
    public void onlyALinkOnItsOwnLineIsHidden() {
        assertEquals("", ProjectLink.strip("https://modrinth.com/mod/sodium"));
        assertEquals("ось мод", ProjectLink.strip("ось мод\nhttps://modrinth.com/mod/sodium"));
        assertEquals("ось https://modrinth.com/mod/sodium дивись", ProjectLink.strip("ось https://modrinth.com/mod/sodium дивись"));
        assertEquals("слова", ProjectLink.strip("слова"));
    }

    @Test
    public void curseLinkCarriesItsNumber() {
        ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
        h.id = CurseBrowse.ID_PREFIX + "238222";
        h.slug = "jei";
        h.pageUrl = "https://www.curseforge.com/minecraft/mc-mods/jei";
        String url = ProjectLink.of(Kind.MOD, h);
        assertTrue(url, url.endsWith("#238222"));
        assertEquals(238222, one(url).id);
        assertTrue(one(url).curse);
    }

    @Test
    public void fileMark() {
        String id = "0123456789abcdef01234567", t = Drops.tag(Drops.SKIN, id);
        Matcher m = Community.MARK.matcher("дивись " + t);
        assertTrue(m.find());
        assertEquals("file", m.group(1));
        assertEquals("skin", Drops.kindOf(m.group(2)));
        assertEquals(id, Drops.idOf(m.group(2)));
        assertEquals("", Drops.kindOf("future_" + id));
    }

    private void put(File dir, String name, int size) throws Exception {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), new byte[size]);
    }

    @Test
    public void worldGoesWithoutProgramsAndCaches() throws Exception {
        File w = tmp.newFolder("Мій світ");
        put(w, "level.dat", 40);
        put(w, "region/r.0.0.mca", 9000);
        put(w, "datapacks/моє.zip", 30);
        put(w, "resources.zip", 30);
        put(w, "session.lock", 3);
        put(w, "DistantHorizons.sqlite", 5000);
        put(w, "DistantHorizons.sqlite-wal", 50);
        put(w, "DIM1/data/DistantHorizons.sqlite", 50);
        put(w, "voxy/storage/000.sst", 5000);
        put(w, "щось.jar", 10);
        put(w, "run.BAT", 10);
        File zip = Worlds.pack(w, tmp.newFolder("t"));
        Set<String> in = new TreeSet<String>();
        try (ZipFile z = new ZipFile(zip)) {
            for (ZipEntry e : java.util.Collections.list(z.entries())) in.add(e.getName());
        }
        Set<String> want = new TreeSet<String>(java.util.Arrays.asList("Мій світ/level.dat", "Мій світ/region/r.0.0.mca", "Мій світ/datapacks/моє.zip", "Мій світ/resources.zip"));
        assertEquals(want, in);
        assertTrue("сам світ не змінюється", new File(w, "щось.jar").isFile() && new File(w, "session.lock").isFile());
        assertEquals(1, WorldImport.fromZip(zip).size());
    }
}
