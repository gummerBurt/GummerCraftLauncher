package com.gummer.launcher.modrinth;

import com.gummer.launcher.manage.BuildDoctor;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 26.12.2026, тікети #696 і #699 (Better MC [FORGE] BMC4): вікно «Missing Mods» замість гри. */
public class PackExtrasTest {
    private static final String CF = "https://www.curseforge.com/minecraft/mc-mods/";

    private static String row(String file, String url, String dest) {
        return "{\"displayName\":\"n " + file + "\",\"pattern\":\"" + file + "\",\"url\":\"" + url + "\"" + (dest == null ? "" : ",\"destination\":\"" + dest + "\"") + "}";
    }

    private static List<PackExtras.Want> read(String json) {
        return PackExtras.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void onlyCurseForgeFilesInKnownFolders() {
        List<PackExtras.Want> w = read("[" + String.join(",",
                row("FallingTree-1.20.1-4.3.4.jar", CF + "falling-tree/download/5010620", "mods"),
                row("a.zip", "https://www.curseforge.com/minecraft/texture-packs/a/files/77", "resourcepacks"),
                row("b.jar", CF + "b/download/78", null),
                row("c.jar", "https://example.com/c/download/79", "mods"),
                row("../d.jar", CF + "d/download/80", "mods"),
                row("e.jar", CF + "e/download/81", "../../x"),
                row("f.jar", CF + "falling-tree/download/5010620", "mods")) + "]");
        assertEquals(4, w.size());
        assertEquals("resourcepacks", w.get(1).folder);
        assertEquals("mods", w.get(2).folder);
        assertEquals(Arrays.asList(5010620, 77, 78), PackExtras.ids(w));
        assertTrue(read("не json").isEmpty());
        assertTrue(read("{}").isEmpty());
    }

    private static void checker(File mods, String name) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, name)))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write("modLoader = \"javafml\"\nloaderVersion = \"*\"\nlicense = \"MIT\"\n[[mods]]\nmodId = \"missingmodschecker\"\nversion = \"1.0.2\"\n".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    @Test
    public void helperSeesThemWhileTheCheckerIsOn() throws Exception {
        File dir = Files.createTempDirectory("gc-696").toFile(), game = new File(dir, "minecraft"), mods = new File(game, "mods");
        assertTrue(mods.mkdirs() && new File(game, "config").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(), "{\"loader\":\"forge\",\"loaderVersion\":\"1.20.1-47.4.0\",\"mc\":\"1.20.1\"}".getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-better-mc-forge-bmc4");
        i.setLocal(true);
        i.setInstalled(true);
        i.setDir(dir);
        Files.write(new File(game, PackExtras.FILE).toPath(), ("[" + row("a.jar", CF + "a/download/1", "mods") + ","
                + row("b.jar", CF + "b/download/2", "mods") + "," + row("c.jar", CF + "c/download/3", "mods") + "]").getBytes(StandardCharsets.UTF_8));
        Files.write(new File(mods, "a.jar").toPath(), new byte[]{1});
        Files.write(new File(mods, "b.jar.disabled").toPath(), new byte[]{1});
        assertEquals("a.jar вже є", 2, PackExtras.missing(game).size());
        assertTrue("мода перевірки немає", PackExtras.missing(i).isEmpty());
        checker(mods, "missingmodschecker.jar");
        List<PackExtras.Want> w = PackExtras.missing(i);
        assertEquals("вимкнений гравцем не повертаємо", 1, w.size());
        assertEquals("c.jar", w.get(0).file);
        boolean found = false;
        for (BuildDoctor.Finding f : BuildDoctor.scan(null, i).findings) found |= f.kind == BuildDoctor.Kind.PACK_FILE && f.fixable;
        assertTrue(found);
    }
}
