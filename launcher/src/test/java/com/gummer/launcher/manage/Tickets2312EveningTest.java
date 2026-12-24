package com.gummer.launcher.manage;

import com.gummer.launcher.crash.CrashAnalyzer;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: тікети #547 (збірка «d8» з TLauncher на Fabric 26.2) і #560 (комп'ютер вимкнувся посеред гри). */
public class Tickets2312EveningTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void text(File f, String s) throws Exception {
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    /** TLauncher: повний json без inheritsFrom, id це назва збірки, intermediary немає (Minecraft 26.x). */
    private File tlauncher(String gameId) throws Exception {
        File dot = tmp.newFolder(), d8 = new File(dot, "versions/d8");
        text(new File(dot, "TlauncherProfiles.json"), "{\"profiles\":{\"a\":{\"name\":\"d8\",\"lastVersionId\":\"d8\"}}}");
        text(new File(d8, "d8.json"), "{\"id\":\"d8\",\"libraries\":[{\"name\":\"net.fabricmc:fabric-loader:0.19.3\"}]}");
        assertTrue(new File(d8, "mods").mkdirs());
        if (gameId != null) {
            try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(d8, "d8.jar").toPath()))) {
                z.putNextEntry(new ZipEntry("version.json"));
                z.write(("{\"id\":\"" + gameId + "\",\"name\":\"x\"}").getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return dot;
    }

    private static LauncherImport.Found only(File dot) {
        List<LauncherImport.Found> l = new ArrayList<LauncherImport.Found>();
        LauncherImport.scanDotMinecraft(dot, l);
        assertEquals(1, l.size());
        return l.get(0);
    }

    @Test
    public void versionComesFromTheGameJar() throws Exception {
        LauncherImport.Found f = only(tlauncher("26.2"));
        assertEquals("26.2", f.mc);
        assertEquals("fabric", f.loader);
        assertNull(f.problem);
        assertEquals("1.14", only(tlauncher("1.14 / 5dac5567e13e46bdb0c1d90aa8d8b3f7")).mc);
    }

    private Instance imported(File dot, String mc) throws Exception {
        File dir = tmp.newFolder();
        text(new File(dir, MrpackPacks.INFO), "{\"name\":\"d8\",\"mc\":\"" + mc + "\",\"loader\":\"fabric\",\"loaderVersion\":\"0.19.3\",\"importedPath\":\""
                + new File(dot, "versions/d8").getAbsolutePath().replace(File.separatorChar, '/') + "\"}");
        Instance i = new Instance();
        i.setName("mrpack-d8");
        i.setDir(dir);
        return i;
    }

    @Test
    public void importedBuildIsHealed() throws Exception {
        Instance i = imported(tlauncher("26.2"), "d8");
        assertEquals("26.2", LauncherImport.healVersion(i));
        assertEquals("26.2", MrpackPacks.mcOf(i));
        assertEquals("0.19.3", MrpackPacks.info(i).path("loaderVersion").asText());
        assertNull("вдруге лагодити нічого", LauncherImport.healVersion(i));
        assertNull("правильну версію не чіпати", LauncherImport.healVersion(imported(tlauncher("26.2"), "1.21.1")));
        assertNull("гри в оригіналі немає", LauncherImport.healVersion(imported(tlauncher(null), "d8")));
    }

    private Instance ended(int exit) throws Exception {
        File dir = tmp.newFolder();
        text(new File(dir, "minecraft/" + BuildDoctor.LAST_CRASH), "{\"started\":1800000000000,\"ended\":1800000400000,\"exit\":" + exit + ",\"key\":\"unknown\"}");
        Instance i = new Instance();
        i.setName("fabric-1.21.4");
        i.setDir(dir);
        return i;
    }

    @Test
    public void shutdownIsNotACrash() throws Exception {
        assertEquals(1073807364, CrashAnalyzer.WINDOWS_CLOSED);
        assertNull(BuildDoctor.lastCrash(ended(1073807364)));
        assertNotNull(BuildDoctor.lastCrash(ended(1)));
        Instance i = ended(1073807364);
        assertTrue(CrashAnalyzer.closedByWindows(i, 1, 1073807364));
        assertFalse(CrashAnalyzer.closedByWindows(i, 1, 1));
        text(new File(i.getContentDir(), "crash-reports/crash-2026-12-21_11.54.00-client.txt"), "---- Minecraft Crash Report ----");
        assertFalse("є звіт про збій", CrashAnalyzer.closedByWindows(i, 1, 1073807364));
    }
}
