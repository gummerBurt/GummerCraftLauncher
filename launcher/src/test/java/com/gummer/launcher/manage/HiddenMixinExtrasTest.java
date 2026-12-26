package com.gummer.launcher.manage;

import com.gummer.launcher.crash.CrashAnalyzer;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/**
 * 25.12.2026, тікети #651 і #675 (The Winter Frontier, Forge 1.18.2): «Гра з другом» встановила e4mc 6.2.3 з MixinExtras
 * 0.5.4 без mods.toml, і гра більше не бачила мода mixinextras, якого вимагає Initial House.
 */
public class HiddenMixinExtrasTest {
    private static byte[] zip(String... nameAndText) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < nameAndText.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameAndText[i]));
                z.write(nameAndText[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    private static String toml(String id, String version, String dep) {
        return "modLoader = \"javafml\"\nloaderVersion = \"*\"\nlicense = \"MIT\"\n[[mods]]\nmodId = \"" + id + "\"\nversion = \"" + version
                + "\"\ndisplayName = \"" + id + "\"\n" + (dep == null ? "" : "[[dependencies." + id + "]]\nmodId = \"" + dep
                + "\"\nmandatory = true\nversionRange = \"[0,)\"\nordering = \"NONE\"\nside = \"BOTH\"\n");
    }

    /** Мод із вкладеним mixinextras-forge версії {@code lib} (до 0.5.0-rc.1 з описом мода, як справжні). */
    private static File mod(File dir, String id, String version, String dep, String lib) throws Exception {
        File f = new File(dir, id + "-" + version + ".jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(toml(id, version, dep).getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            if (lib != null) {
                String path = "META-INF/jarjar/mixinextras-forge-" + lib + ".jar";
                z.putNextEntry(new ZipEntry("META-INF/jarjar/metadata.json"));
                z.write(("{\"jars\":[{\"identifier\":{\"group\":\"io.github.llamalad7\",\"artifact\":\"mixinextras-forge\"},\"version\":{\"range\":\"["
                        + lib + ",)\",\"artifactVersion\":\"" + lib + "\"},\"path\":\"" + path + "\"}]}").getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
                z.putNextEntry(new ZipEntry(path));
                z.write(HiddenMixinExtras.hides(lib) ? zip("a.txt", "a") : zip("META-INF/mods.toml", toml("mixinextras", lib, null)));
                z.closeEntry();
            }
        }
        return f;
    }

    private static Instance build(String loader, String version, String mc) throws Exception {
        File dir = Files.createTempDirectory("gc-675").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                ("{\"loader\":\"" + loader + "\",\"loaderVersion\":\"" + version + "\",\"mc\":\"" + mc + "\"}").getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-the-winter-frontier");
        i.setDir(dir);
        return i;
    }

    private static File mods(Instance i) {
        return new File(i.getDir(), "minecraft/mods");
    }

    @Test
    public void versionsWithoutModEntry() {
        assertFalse(HiddenMixinExtras.hides(null));
        assertFalse(HiddenMixinExtras.hides("0.2.0"));
        assertFalse(HiddenMixinExtras.hides("0.4.1"));
        assertFalse(HiddenMixinExtras.hides("0.5.0-beta.5"));
        assertFalse(HiddenMixinExtras.hides("0.5.0-rc.1"));
        assertTrue(HiddenMixinExtras.hides("0.5.0-rc.2"));
        assertTrue(HiddenMixinExtras.hides("0.5.0"));
        assertTrue(HiddenMixinExtras.hides("0.5.4"));
    }

    @Test
    public void newE4mcHidesTheMod() throws Exception {
        Instance i = build("forge", "1.18.2-40.3.12", "1.18.2");
        File m = mods(i);
        mod(m, "initial_house", "1.2.3", "mixinextras", null);
        mod(m, "other", "1.0", null, "0.3.5");
        assertNull(HiddenMixinExtras.find(i));
        File e4mc = mod(m, "e4mc", "6.2.3", null, "0.5.4");
        HiddenMixinExtras.Found f = HiddenMixinExtras.find(i);
        assertNotNull(f);
        assertEquals("initial_house", f.wantsName);
        assertEquals(java.util.Collections.singletonList(e4mc), f.hiders);
        // «Гра з другом» прибирає такий e4mc, щоб встановити версію, яка підходить
        FriendPlay.Result r = new FriendPlay.Result();
        FriendPlay.dropHider(i, r);
        assertFalse(e4mc.exists());
        assertEquals(1, r.notes.size());
        assertNull(HiddenMixinExtras.find(i));
    }

    @Test
    public void candidateIsCheckedBeforeInstall() throws Exception {
        Instance i = build("forge", "1.18.2-40.3.12", "1.18.2");
        File m = mods(i), out = Files.createTempDirectory("gc-675-new").toFile();
        mod(m, "initial_house", "1.2.3", "mixinextras", null);
        mod(m, "other", "1.0", null, "0.3.5");
        mod(m, "e4mc", "6.0.5", null, null);
        assertNotNull(ModrinthBrowse.installedDepClash(mod(out, "e4mc", "6.2.3", null, "0.5.4"), m, "forge", "1.18.2"));
        assertNull(ModrinthBrowse.installedDepClash(mod(out, "e4mc", "6.0.5", null, null), m, "forge", "1.18.2"));
        assertNull(ModrinthBrowse.installedDepClash(mod(out, "old", "1.0", null, "0.4.1"), m, "forge", "1.18.2"));
        // NeoForge і Fabric MixinExtras мають у собі
        assertNull(HiddenMixinExtras.adding(new File(out, "e4mc-6.2.3.jar"), m, "neoforge", "1.21.1"));
    }

    @Test
    public void noOneNeedsItOrNothingToHide() throws Exception {
        Instance i = build("forge", "1.20.1-47.4.0", "1.20.1");
        File m = mods(i);
        mod(m, "other", "1.0", null, "0.3.5");
        mod(m, "e4mc", "6.2.3", null, "0.5.4");
        assertNull("ніхто не вимагає", HiddenMixinExtras.find(i));
        Instance j = build("forge", "1.20.1-47.4.0", "1.20.1");
        mod(mods(j), "initial_house", "1.2.3", "mixinextras", null);
        mod(mods(j), "e4mc", "6.2.3", null, "0.5.4");
        assertNull("старої копії немає: старша версія e4mc не допоможе", HiddenMixinExtras.find(j));
        mod(mods(j), "mixinextras", "0.4.1", null, null);
        assertNull("окремий мод mixinextras нова копія не замінює", HiddenMixinExtras.find(j));
    }

    private static final String CONSOLE = "[16:57:55] [main/ERROR] [ne.mi.fm.lo.ModSorter/LOADING]: Missing or unsupported mandatory dependencies:\n"
            + "\tMod ID: 'mixinextras', Requested by: 'initial_house', Expected range: '[0,)', Actual version: '[MISSING]'\n"
            + "\tMod ID: 'mixinextras', Requested by: 'misc_twf', Expected range: '[0,)', Actual version: '[MISSING]'\n";

    @Test
    public void crashNamesTheHider() throws Exception {
        Instance i = build("forge", "1.18.2-40.3.12", "1.18.2");
        File m = mods(i);
        mod(m, "initial_house", "1.2.3", "mixinextras", null);
        mod(m, "other", "1.0", null, "0.3.5");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, CONSOLE, 1);
        assertNotNull(d);
        assertEquals("missingDep", d.key);
        File e4mc = mod(m, "e4mc", "6.2.3", null, "0.5.4");
        d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, CONSOLE, 1);
        assertEquals("modHidesLib", d.key);
        assertEquals(e4mc, d.depFile);
        assertEquals(e4mc, d.modFile);
        assertEquals("initial_house", d.depNeed);
    }
}
