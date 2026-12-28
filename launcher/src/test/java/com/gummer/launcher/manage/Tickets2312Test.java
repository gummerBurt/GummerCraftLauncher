package com.gummer.launcher.manage;

import com.gummer.launcher.util.CloudFiles;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: тікети #597, #598 (версії з літерою), #603 (файли OneDrive), #604 (NeoForge 26.x в імпорті). */
public class Tickets2312Test {

    /** Знаки звірено з org.apache.maven ComparableVersion 3.6.3: так порівнює сам Forge. */
    @Test
    public void letterAfterReleaseLikeMaven() {
        String[][] later = {{"1.0.12a", "1.0.12"}, {"1.6.9a", "1.6.9"}, {"1.0a", "1.0"}, {"1.0-a", "1.0"}, {"1.0m", "1.0"},
                {"2.2b", "2.2"}, {"1.0", "1.0b2"}, {"1.0", "1.0a1"}, {"0.7.1", "0.7a"}, {"1.0.13", "1.0.12a"},
                {"1.0.12b", "1.0.12a"}, {"1.0", "1.0rc"}, {"1.0", "1.0-alpha"}, {"1.0.12.1", "1.0.12a"}};
        for (String[] p : later) {
            assertTrue(p[0] + " > " + p[1], ModVersionFix.compare(p[0], p[1], true) > 0);
            assertTrue(p[1] + " < " + p[0], ModVersionFix.compare(p[1], p[0], true) < 0);
        }
        assertFalse(ModVersionFix.older("1.6.9a", "1.6.9", "1.19.2", "forge"));
        assertTrue(ModVersionFix.older("1.6.8a", "1.6.9", "1.19.2", "forge"));
    }

    /** Fabric: літера одразу за цифрою теж не передреліз, а «-a» і «-beta» за semver передрелізи. */
    @Test
    public void letterInSemver() {
        assertTrue(ModVersionFix.compare("1.6.9a", "1.6.9") > 0);
        assertTrue(ModVersionFix.compare("1.0.0-a", "1.0.0") < 0);
        assertTrue(ModVersionFix.compare("1.0b2", "1.0") < 0);
        assertTrue(ModVersionFix.compare("1.0-beta", "1.0") < 0);
        assertEquals(0, ModVersionFix.compare("1.6.9a", "1.6.9a"));
    }

    @Test
    public void neoForgeGameVersion() {
        assertEquals("26.3", LauncherImport.neoMc("26.3.0.119"));
        assertEquals("26.1.2", LauncherImport.neoMc("26.1.2.126"));
        assertEquals("1.21.1", LauncherImport.neoMc("21.1.268"));
        assertEquals("1.21", LauncherImport.neoMc("21.0.5"));
        assertEquals("1.20.4", LauncherImport.neoMc("20.4.237"));
    }

    /** #595: Dragon Survival 2.0.78 пише обидва поля, і слухати треба type. */
    @Test
    public void incompatibleIsNotRequired() throws Exception {
        String dep = "[[dependencies.dragonsurvival]]\nmandatory = true\nordering = \"NONE\"\nmodId = ";
        String toml = "modLoader = \"javafml\"\n[[mods]]\nmodId = \"dragonsurvival\"\nversion = \"2.0.78\"\n"
                + dep + "\"geckolib\"\nversionRange = \"[4.7,)\"\n"
                + dep + "\"caelus\"\ntype = \"required\"\n"
                + dep + "\"jei\"\ntype = \"optional\"\nversionRange = \"[19,)\"\n"
                + dep + "\"geckoanimfix\"\ntype = \"incompatible\"\nside = \"CLIENT\"\n"
                + dep + "\"trinketsandbaubles\"\ntype = \"incompatible\"\nversionRange = \"[1,)\"\n";
        File jar = File.createTempFile("gc-595", ".jar");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(jar))) {
            z.putNextEntry(new java.util.zip.ZipEntry("META-INF/neoforge.mods.toml"));
            z.write(toml.getBytes(StandardCharsets.UTF_8));
        }
        ModInfo m = ModInfo.of(jar);
        assertEquals(new java.util.TreeSet<String>(java.util.Arrays.asList("caelus", "geckolib")), new java.util.TreeSet<String>(m.depends));
        assertEquals(new java.util.TreeSet<String>(java.util.Arrays.asList("geckoanimfix", "trinketsandbaubles")), new java.util.TreeSet<String>(m.breaksMaven.keySet()));
        assertFalse(m.minVersions.containsKey("trinketsandbaubles"));
    }

    private static void mod(File jar, String id) throws Exception {
        jar.getParentFile().mkdirs();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(jar))) {
            z.putNextEntry(new java.util.zip.ZipEntry("mcmod.info"));
            z.write(("[{\"modid\":\"" + id + "\",\"name\":\"" + id + "\",\"version\":\"1\"}]").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** #594: bspkrsCore, який Treecapitator сам кладе в mods/1.7.10, не «прибраний мод», і його конфіг не зайвий. */
    @Test
    public void libraryInVersionFolderIsNotRemoved() throws Exception {
        File dir = Files.createTempDirectory("gc-594").toFile();
        com.skcraft.launcher.Instance in = new com.skcraft.launcher.Instance();
        in.setName("forge-1.7.10");
        in.setDir(dir);
        File mods = InstanceMods.modsDir(in), cfg = new File(in.getContentDir(), "config");
        assertTrue(cfg.mkdirs());
        File core = new File(mods, "[1.7.10]bspkrsCore-universal-6.16.jar"), old = new File(mods, "gone.jar");
        mod(new File(mods, "Treecapitator.jar"), "TreeCapitator");
        mod(core, "bspkrsCore");
        mod(old, "GoneMod");
        for (String n : new String[]{"bspkrsCore.cfg", "GoneMod.cfg", "Treecapitator.cfg"}) Files.write(new File(cfg, n).toPath(), new byte[]{1});
        assertEquals(java.util.Collections.emptyList(), BuildDoctor.oldConfigs(in));
        // бібліотека переїхала в підтеку версії, а інший мод прибрано справді
        File sub = new File(mods, "1.7.10");
        assertTrue(sub.mkdirs());
        assertTrue(core.renameTo(new File(sub, core.getName())));
        assertTrue(old.renameTo(new File(dir, "gone.jar")));
        assertEquals("forge", PreLaunchCheck.loaderOf(in));
        assertEquals(1, InstanceMods.versionMods(in).size());
        assertEquals(java.util.Collections.singletonList("config/GoneMod.cfg"), BuildDoctor.oldConfigs(in));
        // Forge з 1.13 підтеки версії не читає
        assertTrue(InstanceMods.versionMods(mods, "forge", "1.20.1").isEmpty());
        assertTrue(InstanceMods.versionMods(mods, "fabric", "1.7.10").isEmpty());
    }

    /** 28.12.2026: Sodium прибрали, а Sodium Extra без нього не працює: конфіги Sodium не зайві, доки він комусь потрібен. */
    @Test
    public void neededModKeepsItsConfigs() throws Exception {
        com.skcraft.launcher.Instance in = new com.skcraft.launcher.Instance();
        in.setName("fabric-1.21.11");
        in.setDir(Files.createTempDirectory("gc-need").toFile());
        File mods = InstanceMods.modsDir(in), cfg = new File(in.getContentDir(), "config");
        assertTrue(cfg.mkdirs());
        File sodium = new File(mods, "sodium.jar"), extra = new File(mods, "sodium-extra.jar");
        mods.mkdirs();
        for (File f : new File[]{sodium, extra}) {
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(f))) {
                z.putNextEntry(new java.util.zip.ZipEntry("fabric.mod.json"));
                String id = f.getName().replace(".jar", "");
                z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\""
                        + (f == extra ? ",\"depends\":{\"sodium\":\"*\"}" : "") + "}").getBytes(StandardCharsets.UTF_8));
            }
        }
        Files.write(new File(cfg, "sodium-options.json").toPath(), new byte[]{1});
        assertEquals(java.util.Collections.emptyList(), BuildDoctor.oldConfigs(in));
        assertTrue(sodium.renameTo(new File(in.getDir(), "sodium.jar")));
        assertEquals(java.util.Collections.emptyList(), BuildDoctor.oldConfigs(in));
        assertTrue(extra.renameTo(new File(in.getDir(), "sodium-extra.jar")));
        assertEquals(java.util.Collections.singletonList("config/sodium-options.json"), BuildDoctor.oldConfigs(in));
    }

    /** Атрибути, які Java дає файлу чи теці OneDrive на Windows 11 (відтворено через Cloud Files API). */
    private static BasicFileAttributes cloud(final boolean dir) {
        return new BasicFileAttributes() {
            private final FileTime t = FileTime.fromMillis(0);
            public FileTime lastModifiedTime() { return t; }
            public FileTime lastAccessTime() { return t; }
            public FileTime creationTime() { return t; }
            public boolean isRegularFile() { return false; }
            public boolean isDirectory() { return dir; }
            public boolean isSymbolicLink() { return false; }
            public boolean isOther() { return true; }
            public long size() { return 1; }
            public Object fileKey() { return null; }
        };
    }

    @Test
    public void oneDriveFilesAreFiles() throws Exception {
        Path root = Files.createTempDirectory("gc-2312");
        Path jar = root.resolve("create.jar"), sub = root.resolve("region");
        Files.write(jar, "x".getBytes(StandardCharsets.UTF_8));
        Files.createDirectory(sub);
        assertTrue(CloudFiles.isFile(jar, cloud(false)));
        assertFalse(CloudFiles.isLink(jar, cloud(false)));
        assertFalse("тека не файл", CloudFiles.isFile(sub, cloud(true)));
        assertFalse("тека OneDrive не посилання", CloudFiles.isLink(sub, cloud(true)));
        assertFalse(CloudFiles.isFile(root.resolve("gone.jar"), cloud(false)));
        assertTrue("чого не видно, те не розгортаємо", CloudFiles.isLink(root.resolve("gone"), cloud(true)));
    }

    /** Справжній junction лишається посиланням: інакше імпорт чи видалення вийшли б за межі теки. */
    @Test
    public void junctionIsStillLink() throws Exception {
        org.junit.Assume.assumeTrue(File.separatorChar == '\\');
        Path root = Files.createTempDirectory("gc-2312j");
        Path target = Files.createDirectory(root.resolve("target")), link = root.resolve("link");
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString()).redirectErrorStream(true).start();
        p.getInputStream().close();
        org.junit.Assume.assumeTrue(p.waitFor() == 0 && Files.exists(link));
        BasicFileAttributes a = Files.readAttributes(link, BasicFileAttributes.class, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        assertTrue(a.isOther());
        assertTrue(CloudFiles.isLink(link, a));
        assertFalse(CloudFiles.isLink(target, Files.readAttributes(target, BasicFileAttributes.class, java.nio.file.LinkOption.NOFOLLOW_LINKS)));
        Files.delete(link); // саме посилання
        assertTrue(Files.isDirectory(target));
    }
}
