package com.gummer.launcher.manage;

import com.gummer.launcher.install.PreparedLoader;
import com.gummer.launcher.lan.TlSkins;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 01.01.2027: тікети #802 (два MixinBooter), #808 (битий файл Forge), #809 (мод на скіни), #815 (Papyrus Config Library). */
public class Tickets0101Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Instance build(String name) throws Exception {
        LauncherPrefs.init(tmp.getRoot());
        Instance i = new Instance();
        i.setName(name);
        i.setTitle(name);
        i.setInstalled(true);
        i.setDir(Files.createTempDirectory(tmp.getRoot().toPath(), "b").toFile());
        assertTrue(InstanceMods.modsDir(i).isDirectory() || InstanceMods.modsDir(i).mkdirs());
        return i;
    }

    private static byte[] zip(Object... entries) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int k = 0; k < entries.length; k += 2) {
                z.putNextEntry(new ZipEntry((String) entries[k]));
                z.write(entries[k + 1] instanceof byte[] ? (byte[]) entries[k + 1] : ((String) entries[k + 1]).getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static File mod(Instance i, String name, long time, Object... entries) throws Exception {
        File f = new File(InstanceMods.modsDir(i), name);
        Files.write(f.toPath(), zip(entries));
        assertTrue(f.setLastModified(time));
        return f;
    }

    @Test
    public void oldMixinBooterIsSeen() throws Exception {
        Instance i = build("forge-1.12.2");
        long t = System.currentTimeMillis() - 100_000;
        File pack = mod(i, "!mixinbooter-5.0.jar", t, "zone/rong/mixinbooter/IEarlyMixinLoader.class", "x"); // без mcmod.info, як справжній
        assertTrue("лаунчер не докачає другий", DepFetch.provided(InstanceMods.modsDir(i), "mixinbooter"));
        assertTrue("і за назвою з CurseForge", ModrinthBrowse.looksInstalled(InstanceMods.modsDir(i), "cf-1", "mixin-booter"));
        assertTrue(PreLaunchCheck.find(i).isEmpty());

        File ours = mod(i, "!mixinbooter-12.8.jar", t + 50_000, "zone/rong/mixinbooter/IEarlyMixinLoader.class", "x",
                "mcmod.info", "[{\"modid\": \"mixinbooter\", \"name\": \"MixinBooter\", \"version\": \"12.8\"}]");
        List<PreLaunchCheck.Issue> l = PreLaunchCheck.find(i);
        assertEquals(1, l.size());
        assertEquals(PreLaunchCheck.Kind.DUPLICATE, l.get(0).kind);
        assertEquals("вимикається докачаний, а той, що клав автор, залишається", ours.getName(), l.get(0).disable.get(0).file.getName());
        assertTrue(pack.isFile());
    }

    @Test
    public void brokenLoaderFileIsMadeAgain() throws Exception {
        File libs = tmp.newFolder("libraries"), temp = tmp.newFolder("temp");
        byte[] text = new byte[200_000];
        new java.util.Random(1).nextBytes(text);
        for (int k = 0; k < text.length; k++) text[k] = (byte) ('a' + (text[k] & 7));
        byte[] good = zip("net/minecraft/A.class", text), bad = good.clone();
        for (int k = bad.length / 2; k < bad.length / 2 + 400; k++) bad[k] ^= 0x5A; // зміст архіву цілий, дані ні
        File in = new File(libs, "slim.jar"), srg = new File(libs, "client-srg.jar"), out = new File(libs, "forge-client.jar");
        Files.write(in.toPath(), good);
        Files.write(srg.toPath(), bad);

        PreparedLoader rename = new PreparedLoader(libs, temp, "renamer:1", Arrays.asList(in.getPath(), srg.getPath()));
        rename.save();
        assertFalse("битий файл не запам'ятовується як готовий", rename.ready());

        PreparedLoader patcher = new PreparedLoader(libs, temp, "patcher:1", Arrays.asList("--clean", srg.getPath(), "--output", out.getPath()));
        assertEquals(Collections.singletonList("client-srg.jar"), patcher.dropBroken());
        assertFalse(srg.exists());
        assertTrue(in.isFile());

        Files.write(srg.toPath(), good);
        rename.save();
        assertTrue(rename.ready());
        assertTrue("цілі файли не чіпає", patcher.dropBroken().isEmpty());
        assertTrue(srg.isFile());
    }

    @Test
    public void asksAboutOtherSkinMod() throws Exception {
        Instance i = build("copy-skins");
        mod(i, "CustomSkinLoader_Universal-15.2.jar", 1_000_000, "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"customskinloader\",\"version\":\"15.2\",\"name\":\"CustomSkinLoader\"}");
        mod(i, "skinlayers3d-1.7.4.jar", 1_000_000, "a", "b");
        assertFalse(TlSkins.asks(i));
        assertEquals("CustomSkinLoader", TlSkins.asksOther(i));
        TlSkins.disableOther(i);
        assertNull(TlSkins.asksOther(i));
        assertTrue(new File(InstanceMods.modsDir(i), "CustomSkinLoader_Universal-15.2.jar.disabled").isFile());
        assertTrue(new File(InstanceMods.modsDir(i), "skinlayers3d-1.7.4.jar").isFile());

        Instance keep = build("copy-keep");
        mod(keep, "CustomSkinLoader_Fabric-14.21.jar", 1_000_000, "a", "b");
        TlSkins.keepOther(keep);
        assertNull(TlSkins.asksOther(keep));
    }

    private static String toml(String id, String version, String dep) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"" + version + "\"\ndisplayName=\"" + id + "\"\n" + dep;
    }

    @Test
    public void oldCopyOfBundledLibraryIsTurnedOff() throws Exception {
        Instance i = build("copy-papyrus");
        i.setTitle("x");
        i.setName("neoforge-1.21.1");
        String lib = "supermartijn642configlib";
        mod(i, lib + "-1.1.8-neoforge-mc1.21.jar", 1_000_000, "META-INF/neoforge.mods.toml", toml(lib, "1.1.8", ""));
        mod(i, "papyrus-1.1.0-neoforge-mc1.21.jar", 1_000_000,
                "META-INF/neoforge.mods.toml", toml("papyrus", "1.1.0", "[[dependencies.papyrus]]\nmodId=\"" + lib + "\"\ntype=\"required\"\nversionRange=\"[1.2.0,)\"\nordering=\"NONE\"\nside=\"BOTH\"\n"),
                "META-INF/jarjar/metadata.json", "{\"jars\":[{\"identifier\":{\"group\":\"com.supermartijn642\",\"artifact\":\"" + lib + "\"},\"version\":{\"range\":\"[1.2.0,)\",\"artifactVersion\":\"1.2.0\"},\"path\":\"META-INF/jarjar/lib.jar\"}]}",
                "META-INF/jarjar/lib.jar", zip("META-INF/neoforge.mods.toml", toml(lib, "1.2.0", "")));
        List<ModVersionFix.Problem> l = ModVersionFix.find(i);
        assertEquals(1, l.size());
        assertTrue(l.get(0).bundled);
        assertEquals(Collections.singletonList(lib + " 1.1.8 → 1.2.0"), ModVersionFix.fix(i, true)); // без мережі
        assertTrue(new File(InstanceMods.modsDir(i), lib + "-1.1.8-neoforge-mc1.21.jar.disabled").isFile());
        assertTrue(ModVersionFix.find(i).isEmpty());
    }

    @Test
    public void disablesEvenWhenSuchDisabledFileExists() throws Exception {
        Instance i = build("copy-same");
        mod(i, "papyrus-1.1.0.jar", 1_000_000, "a", "b");
        File was = mod(i, "papyrus-1.1.0.jar.disabled", 1_000_000, "a", "c");
        for (InstanceMods.Mod m : InstanceMods.list(i)) {
            if (m.enabled) assertEquals("papyrus-1.1.0-2.jar.disabled", InstanceMods.setEnabled(i, m, false).getName());
        }
        assertTrue(was.isFile());
        assertFalse(new File(InstanceMods.modsDir(i), "papyrus-1.1.0.jar").exists());
    }
}
