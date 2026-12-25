package com.gummer.launcher.manage;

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
import static org.junit.Assert.assertTrue;

/** 24.12.2026 увечері: #651 (версія гри двічі у версії мода), #654 (вимоги мода для Fabric у збірці Forge). */
public class Tickets2412EveningTest {

    @Test
    public void gameVersionTwice() {
        assertFalse(ModVersionFix.older("1.18.2-1.18.2-3.0.3", "1.18-3.0", "1.18.2", "forge"));
        assertTrue(ModVersionFix.older("1.18.2-1.18.2-2.9.1", "1.18-3.0", "1.18.2", "forge"));
        assertEquals("3.0.3", ModVersionFix.strip("1.18.2-1.18.2-3.0.3", "1.18.2"));
        // інша версія після версії гри: це вже версія мода
        assertEquals("1.8.2-5", ModVersionFix.strip("1.20.1-1.8.2-5", "1.20.1"));
        assertEquals("1.3.1", ModVersionFix.strip("1.20.1-1.3.1", "1.20.1"));
    }

    private static void jar(File mods, String name, String entry, String text) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(mods, name).toPath()))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(text.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-654").toFile();
        Instance in = new Instance();
        in.setName("forge-1.20.1");
        in.setDir(dir);
        File mods = InstanceMods.modsDir(in);
        assertTrue(mods.isDirectory() || mods.mkdirs());
        jar(mods, "FarmersDelight-1.20.1-1.3.1.jar", "META-INF/mods.toml", "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\n[[mods]]\n"
                + "modId=\"farmersdelight\"\nversion=\"1.20.1-1.3.1\"\ndisplayName=\"Farmer's Delight\"\n");
        return in;
    }

    @Test
    public void fabricModInForgeBuildHasNoSay() throws Exception {
        Instance in = build();
        File mods = InstanceMods.modsDir(in);
        jar(mods, "handson_delight-fabric-1.20.1-1.3.0.jar", "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"handson_delight\",\"version\":\"1.3.0\","
                + "\"name\":\"Hands-On Delight\",\"depends\":{\"farmersdelight\":\">=1.20.1-2.5.0\"}}");
        assertEquals("forge", PreLaunchCheck.loaderOf(in));
        assertTrue(ModVersionFix.find(in).isEmpty());
    }

    /** Той самий мод для Forge: вимога справжня. */
    @Test
    public void forgeModStillCounts() throws Exception {
        Instance in = build();
        jar(InstanceMods.modsDir(in), "handson_delight-forge.jar", "META-INF/mods.toml", "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\n[[mods]]\n"
                + "modId=\"handson_delight\"\nversion=\"1.9.2\"\ndisplayName=\"Hands-On Delight\"\n[[dependencies.handson_delight]]\n"
                + "modId=\"farmersdelight\"\nmandatory=true\nversionRange=\"[1.20.1-1.3.4,)\"\nordering=\"AFTER\"\nside=\"BOTH\"\n");
        List<ModVersionFix.Problem> found = ModVersionFix.find(in);
        assertEquals(1, found.size());
        assertEquals("farmersdelight", found.get(0).dep);
    }
}
