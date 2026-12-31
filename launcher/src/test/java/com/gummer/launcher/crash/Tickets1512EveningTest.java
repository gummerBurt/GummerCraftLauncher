package com.gummer.launcher.crash;

import com.gummer.launcher.manage.PreLaunchCheck;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 15.12.2026, вечір: тікети #439 (дві мінікарти Xaero), #440 (null у конфігу EntityCulling), #442 (RTM, MixinBooter). */
public class Tickets1512EveningTest {

    private static Instance instance(String name) throws Exception {
        File dir = Files.createTempDirectory("gc-1512").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName(name);
        i.setDir(dir);
        return i;
    }

    private static File jar(Instance i, String name, String... entries) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (int k = 0; k < entries.length; k += 2) {
                z.putNextEntry(new ZipEntry(entries[k]));
                z.write(entries[k + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return f;
    }

    private static String toml(String id, String version) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[33,)\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"" + version
                + "\"\ndisplayName=\"Xaero's Minimap\"\n";
    }

    @Test
    public void ticket439() throws Exception {
        Instance i = instance("forge-1.16.5");
        jar(i, "xaerominimap-forge-1.16.5-26.6.0.jar", "META-INF/mods.toml", toml("xaerominimap", "26.6.0"));
        File fair = jar(i, "Xaeros_Minimap_FP24.2.1_Forge_1.16.5.jar", "META-INF/mods.toml", toml("xaerominimapfair", "24.2.1"));
        List<PreLaunchCheck.Issue> l = PreLaunchCheck.find(i);
        assertEquals(1, l.size());
        assertEquals(PreLaunchCheck.Kind.DUPLICATE, l.get(0).kind);
        assertEquals(fair.getName(), l.get(0).disable.get(0).file.getName());
    }

    @Test
    public void ticket440() {
        assertEquals("{\"a\": [\n \"minecraft:beacon\"\n ], \"b\": [\"\"]}",
                ConfigRepair.withoutNullEntries("{\"a\": [\n \"minecraft:beacon\",\n ], \"b\": [\"\"]}"));
        assertEquals("[\"x\"]", ConfigRepair.withoutNullEntries("[\"x\", null]"));
        assertEquals("[ \"x\"]", ConfigRepair.withoutNullEntries("[null, \"x\"]"));
        assertEquals("[]", ConfigRepair.withoutNullEntries("[null]"));
        String good = "{\"a\": [\"x,]\", \"q\\\",null\"], \"n\": null, \"k\": [1, 2]}";
        assertEquals(good, ConfigRepair.withoutNullEntries(good));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 20000; i++) big.append("a\\n");
        assertEquals("довгий рядок не переповнює стек", "[\"" + big + "\"]", ConfigRepair.withoutNullEntries("[\"" + big + "\",]"));
    }

    @Test
    public void ticket440File() throws Exception {
        Instance i = instance("fabric-1.21.4");
        File root = new File(i.getDir(), "minecraft");
        File f = new File(root, "config/entityculling.json");
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), "{\"blockEntityWhitelist\": [\"minecraft:beacon\",], \"sleepDelay\": 125}".getBytes(StandardCharsets.UTF_8));
        assertTrue(ConfigRepair.nullEntries(root));
        assertEquals("{\"blockEntityWhitelist\": [\"minecraft:beacon\"], \"sleepDelay\": 125}",
                new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        assertEquals(1, new File(root, ".gummer/config-backup").list().length);
        assertFalse(ConfigRepair.nullEntries(root));
    }

    @Test
    public void ticket442Rtm() throws Exception {
        Instance i = instance("forge-1.12.2");
        jar(i, "RTM2.4.24-43_forge-1.12.2-14.23.2.2611.jar", "mcmod.info", "[\n]", "jp/ngt/rtm/RTMCore.class", "x");
        List<PreLaunchCheck.Issue> l = PreLaunchCheck.find(i);
        assertEquals(1, l.size());
        assertEquals(PreLaunchCheck.Kind.MISSING, l.get(0).kind);
        assertEquals("ngtlib", l.get(0).detail);
        File lib = jar(i, "NGTLib2.4.21-38_forge-1.12.2-14.23.2.2611.jar", "mcmod.info", "[\n]", "jp/ngt/ngtlib/NGTCore.class", "x");
        assertTrue(PreLaunchCheck.find(i).isEmpty());
        assertTrue(lib.renameTo(new File(lib.getPath() + ".disabled")));
        l = PreLaunchCheck.find(i);
        assertEquals(1, l.size());
        assertEquals(1, l.get(0).enable.size());
    }

    @Test
    public void ticket442Mixin() throws Exception {
        Instance i = instance("forge-1.12.2");
        String umc = "UniversalModCore-1.12.2-forge-1.3.1.jar";
        jar(i, umc, "mcmod.info", "[{\"modid\": \"universalmodcore\", \"name\": \"UniversalModCore\"}]");
        String log = "[main/INFO] [FML]: Loading tweaker org.spongepowered.asm.launch.MixinTweaker from " + umc + "\n"
                + "java.lang.ClassNotFoundException: org.spongepowered.asm.launch.MixinTweaker\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.mixinTweakerMissing(i, log, null);
        assertNotNull(d);
        assertEquals("missingDep", d.key);
        assertEquals("mixinbooter", d.depId);
        assertEquals("UniversalModCore", d.modName);
        assertEquals(umc, d.modFile.getName());
        File off = jar(i, "!mixinbooter-12.7.jar.disabled", "mcmod.info", "[]");
        d = CrashAnalyzer.mixinTweakerMissing(i, log, null);
        assertEquals("depDisabled", d.key);
        assertEquals(CrashAnalyzer.Action.ENABLE_MOD, d.action);
        assertEquals(off.getName(), d.depFile.getName());
        assertNull(CrashAnalyzer.mixinTweakerMissing(i, "java.lang.ClassNotFoundException: a.B", null));
    }

    /** 29.12.2026, тікет #753: Entity Culling 1.6.3 для 1.12.2 без MixinBooter. */
    @Test
    public void ticket753MixinBooter() throws Exception {
        Instance i = instance("forge-1.12.2");
        String name = "entityculling-1.12.2-1.6.3.jar";
        coremod(i, name, "zone/rong/mixinbooter/IEarlyMixinLoader");
        coremod(i, "other-1.0.jar", "net/minecraftforge/fml/relauncher/IFMLLoadingPlugin");
        String log = "Caused by: java.lang.NoClassDefFoundError: zone/rong/mixinbooter/IEarlyMixinLoader\n"
                + "Caused by: java.lang.ClassNotFoundException: zone.rong.mixinbooter.IEarlyMixinLoader\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.mixinTweakerMissing(i, log, null);
        assertNotNull(d);
        assertEquals("missingDep", d.key);
        assertEquals("mixinbooter", d.depId);
        assertEquals("EntityCulling", d.modName);
        assertEquals(name, d.modFile.getName());
        List<PreLaunchCheck.Issue> l = PreLaunchCheck.find(i); // і ще до запуску
        assertEquals(1, l.size());
        assertEquals(PreLaunchCheck.Kind.MISSING, l.get(0).kind);
        assertEquals(name, l.get(0).disable.get(0).file.getName());
        jar(i, "!mixinbooter-10.6.jar", "zone/rong/mixinbooter/IEarlyMixinLoader.class", "x", "mcmod.info", "[{\"modid\": \"mixinbooter\"}]");
        assertNull(CrashAnalyzer.mixinTweakerMissing(i, log, null));
        assertTrue(PreLaunchCheck.find(i).isEmpty());
    }

    /** Coremod, чий клас реалізує {@code iface}. */
    private void coremod(Instance i, String name, String iface) throws Exception {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream c = new java.io.DataOutputStream(b);
        c.writeInt(0xCAFEBABE);
        c.writeInt(52);
        c.writeShort(7);
        for (String s : new String[]{"a/Core", "java/lang/Object", iface}) {
            c.writeByte(1);
            c.writeUTF(s);
        }
        for (int k = 1; k <= 3; k++) {
            c.writeByte(7);
            c.writeShort(k);
        }
        for (int v : new int[]{1, 4, 5, 1, 6, 0, 0, 0}) c.writeShort(v);
        File f = new File(jar(i, name, "mcmod.info", "[]").getPath());
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(f))) {
            z.putNextEntry(new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"));
            z.write("Manifest-Version: 1.0\r\nFMLCorePlugin: a.Core\r\n\r\n".getBytes("UTF-8"));
            z.putNextEntry(new java.util.zip.ZipEntry("mcmod.info"));
            z.write(("[{\"modid\": \"" + name.split("-")[0] + "\", \"name\": \"" + (name.startsWith("entity") ? "EntityCulling" : "Other") + "\"}]").getBytes("UTF-8"));
            z.putNextEntry(new java.util.zip.ZipEntry("a/Core.class"));
            z.write(b.toByteArray());
        }
    }
}
