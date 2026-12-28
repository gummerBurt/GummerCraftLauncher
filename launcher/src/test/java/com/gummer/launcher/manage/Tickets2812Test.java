package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 28.12.2026, 1.48.6: «Лагодити» і версія модлоадера автора, яка не підходить модам (49 збоїв з 58 ігор за журналом). */
public class Tickets2812Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void jar(File mods, String name, String entry, String text) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(mods, name).toPath()))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(text.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    private static void fabricMod(File mods, String id, String loader) throws Exception {
        jar(mods, id + ".jar", "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\",\"name\":\"" + id
                + "\",\"depends\":{\"fabricloader\":\">=" + loader + "\"}}");
    }

    /** Модпак: зараз {@code now}, автор обрав {@code author}, остання гра вилетіла. */
    private Instance pack(String loader, String game, String author, String now, boolean crashed) throws Exception {
        File dir = tmp.newFolder(), content = new File(dir, "minecraft");
        assertTrue(new File(content, "mods").mkdirs() && new File(content, ".gummer").mkdirs() && new File(content, "crash-reports").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(), ("{\"loader\":\"" + loader + "\",\"loaderVersion\":\"" + now
                + "\",\"loaderVersionAuthor\":\"" + author + "\",\"mc\":\"" + game + "\"}").getBytes(StandardCharsets.UTF_8));
        if (crashed) {
            long at = System.currentTimeMillis();
            File crash = new File(content, "crash-reports/crash-2026-12-28_10.00.00-client.txt");
            Files.write(crash.toPath(), ("---- Minecraft Crash Report ----\n\nTime: 2026-12-28 10:00:00\nDescription: Unexpected error\n\n"
                    + "java.lang.IllegalStateException: x\n\tat a.b.C.d(C.java:1)\n\nMinecraft Version: " + game + "\n").getBytes(StandardCharsets.UTF_8));
            assertTrue(crash.setLastModified(at - 20_000));
            Files.write(new File(content, BuildDoctor.LAST_CRASH).toPath(),
                    ("{\"started\":" + (at - 60_000) + ",\"ended\":" + (at - 10_000) + ",\"exit\":1}").getBytes(StandardCharsets.UTF_8));
        }
        Instance i = new Instance();
        i.setName("mrpack-test-2812");
        i.setDir(dir);
        i.setLocal(true);
        i.setInstalled(true);
        return i;
    }

    private static boolean has(BuildDoctor.Report r, BuildDoctor.Kind k) {
        for (BuildDoctor.Finding f : r.findings) if (f.kind == k) return true;
        return false;
    }

    @Test
    public void authorLoaderTooOldForModsIsNotRestored() throws Exception {
        Instance i = pack("fabric", "1.21.1", "0.16.0", "0.17.2", true);
        fabricMod(InstanceMods.modsDir(i), "needsnew", "0.17.0");
        BuildDoctor.Report r = BuildDoctor.scan(null, i);
        assertTrue(r.findings.toString(), has(r, BuildDoctor.Kind.LAST_CRASH));
        r.loaderAuthor = "0.16.0"; // так само, коли звіт застарів: мод додано, поки вікно Помічника було відкрите
        BuildDoctor.fix(null, i, r, null);
        assertEquals("0.17.2", LoaderVersion.of(i).version);
        assertFalse(r.findings.toString(), has(r, BuildDoctor.Kind.LOADER_CHANGED));
    }

    @Test
    public void authorLoaderThatFitsIsRestored() throws Exception {
        Instance i = pack("fabric", "1.21.1", "0.16.0", "0.17.2", true);
        fabricMod(InstanceMods.modsDir(i), "fine", "0.15.0");
        BuildDoctor.Report r = BuildDoctor.scan(null, i);
        assertTrue(r.findings.toString(), has(r, BuildDoctor.Kind.LOADER_CHANGED));
        BuildDoctor.fix(null, i, r, null);
        assertEquals("0.16.0", LoaderVersion.of(i).version);
    }

    /** Без вильоту порада «поверни версію автора» теж шкодила б, якщо моди вже хочуть новішу. */
    @Test
    public void noAdviceToGoBackWhenModsNeedNewer() throws Exception {
        Instance i = pack("fabric", "1.21.1", "0.16.0", "0.17.2", false);
        assertTrue(has(BuildDoctor.scan(null, i), BuildDoctor.Kind.LOADER_CHANGED));
        fabricMod(InstanceMods.modsDir(i), "needsnew", "0.17.0");
        assertFalse(has(BuildDoctor.scan(null, i), BuildDoctor.Kind.LOADER_CHANGED));
    }

    private static void chain(File mods, String id, String needs, boolean on) throws Exception {
        jar(mods, id + ".jar" + (on ? "" : InstanceMods.DISABLED), "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"" + id
                + "\",\"version\":\"1.0.0\",\"name\":\"" + id + "\",\"depends\":{" + needs + "}}");
    }

    /** Кожен увімкнений мод відкриває наступну проблему, а останній хоче новіший модлоадер: полагодити за одне натискання. */
    @Test
    public void fixGoesOnUntilNothingIsFound() throws Exception {
        Instance i = pack("fabric", "1.21.1", "0.16.0", "0.16.0", false);
        File mods = InstanceMods.modsDir(i);
        chain(mods, "one", "\"two\":\"*\"", true);
        chain(mods, "two", "\"three\":\"*\"", false);
        chain(mods, "three", "\"four\":\"*\"", false);
        chain(mods, "four", "\"fabricloader\":\">=0.17.0\"", false);
        BuildDoctor.Report r = BuildDoctor.scan(null, i);
        assertEquals(r.findings.toString(), 1, r.findings.size());
        BuildDoctor.Result res = BuildDoctor.fix(null, i, r, null);
        assertEquals(res.after.findings.toString(), 0, res.after.problems());
        assertEquals("0.17.0", LoaderVersion.of(i).version);
        assertEquals(res.fixed.toString(), 4, res.fixed.size());
        assertTrue(res.failed.toString(), res.failed.isEmpty());
    }

    /** Те саме вдруге не лагодиться: інакше вікно «Скачай з CurseForge» відкривалось би знову. */
    @Test
    public void sameProblemIsTriedOnce() throws Exception {
        Instance i = pack("fabric", "1.21.1", "0.16.0", "0.16.0", false);
        chain(InstanceMods.modsDir(i), "one", "\"two\":\"*\",\"three\":\"*\"", true);
        java.util.Set<String> tried = new java.util.HashSet<String>();
        assertTrue(BuildDoctor.untried(BuildDoctor.scan(null, i), tried));
        assertFalse(BuildDoctor.untried(BuildDoctor.scan(null, i), tried));
        fabricMod(InstanceMods.modsDir(i), "newer", "0.17.0");
        BuildDoctor.Report r = BuildDoctor.scan(null, i);
        assertTrue(BuildDoctor.untried(r, tried));
        assertTrue(r.issues.isEmpty());
        assertEquals("0.17.0", r.loaderNeed);
    }

    /** Крок 4: порожній options.txt полагоджено, а минулий виліт це лише попередження. */
    @Test
    public void onlyRealFixesAreCounted() throws Exception {
        Instance i = pack("fabric", "1.21.1", "0.16.0", "0.16.0", true);
        assertTrue(new File(i.getContentDir(), "options.txt").createNewFile());
        BuildDoctor.Report r = BuildDoctor.scan(null, i);
        assertTrue(r.findings.toString(), has(r, BuildDoctor.Kind.LAST_CRASH) && has(r, BuildDoctor.Kind.OPTIONS));
        BuildDoctor.Result res = BuildDoctor.fix(null, i, r, null);
        assertEquals(res.fixed.toString(), 1, res.fixed.size());
        assertEquals(BuildDoctor.Kind.OPTIONS, res.fixed.get(0).kind);
    }

    /** Споріднене: у збірці NeoForge іншої гри, а версія автора під цю гру старша, ніж хоче мод. */
    @Test
    public void wrongLoaderIsReplacedByOneTheModsAccept() throws Exception {
        Instance i = pack("neoforge", "1.21.1", "21.1.100", "26.3.0.5", false);
        jar(InstanceMods.modsDir(i), "x.jar", "META-INF/neoforge.mods.toml", "modLoader=\"javafml\"\nloaderVersion=\"[4,)\"\n[[mods]]\nmodId=\"x\"\n"
                + "version=\"1.0\"\n[[dependencies.x]]\nmodId=\"neoforge\"\ntype=\"required\"\nversionRange=\"[21.1.200,)\"\n");
        BuildDoctor.Report r = BuildDoctor.scan(null, i);
        assertTrue(r.findings.toString(), r.loaderWrong);
        BuildDoctor.fix(null, i, r, null);
        LoaderVersion lv = LoaderVersion.of(i);
        assertTrue(lv.toString(), lv.forGame(lv.version) && lv.satisfies("21.1.200"));
    }
}
