/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: Sodium 0.9.4 несе частини Fabric API, яким потрібен Fabric Loader 0.20.0, а сам про це не пише. */
public class NestedLoaderTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] zip(String... namesAndTexts) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < namesAndTexts.length; i += 2) {
                z.putNextEntry(new ZipEntry(namesAndTexts[i]));
                z.write(namesAndTexts[i + 1].getBytes(StandardCharsets.ISO_8859_1));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static String part(String id, String loader) {
        return "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"2.0.15\",\"depends\":{\"minecraft\":\">=26\""
                + (loader == null ? "" : ",\"fabricloader\":\">=" + loader + "\"") + "}}";
    }

    private File mod(String file, String id, String depends, String nestedId, String nestedLoader) throws Exception {
        String inner = new String(zip("fabric.mod.json", part(nestedId, nestedLoader)), StandardCharsets.ISO_8859_1);
        File f = new File(tmp.getRoot(), "build/minecraft/mods/" + file);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), zip("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\",\"depends\":{\"" + depends
                + "\":\"*\"},\"jars\":[{\"file\":\"META-INF/jars/in.jar\"}]}", "META-INF/jars/in.jar", inner));
        return f;
    }

    @Test
    public void nestedModNeedsNewerLoader() throws Exception {
        File sodium = mod("sodium.jar", "sodium", "fabric-block-getter-api-v2", "fabric-block-getter-api-v2", "0.20.0");
        File dir = sodium.getParentFile();
        Files.write(new File(dir.getParentFile().getParentFile(), "fabric-loader.txt").toPath(), "0.19.3".getBytes(StandardCharsets.UTF_8));
        LoaderVersion lv = LoaderVersion.ofModsDir(dir);
        ModInfo mi = ModInfo.of(sodium);
        assertNull(lv.needOf(mi));
        assertEquals("0.20.0", lv.needOf(mi, dir));
        assertFalse(lv.fits(mi, dir));
        assertTrue(lv.withVersion("0.20.0").fits(mi, dir));

        // ту саму частину дає окремий Fabric API під старіший модлоадер: гра бере його, вимоги немає
        File api = mod("fabric-api.jar", "fabric-api", "minecraft", "fabric-block-getter-api-v2", "0.19.0");
        assertTrue(lv.fits(mi, dir));
        assertTrue(api.renameTo(new File(dir, "fabric-api.jar.disabled")));
        assertFalse(lv.fits(mi, dir));
    }

    /** Entity Culling для 1.12.2 несе і mods.toml («forge [35,)»), якого Forge 1.12.2 не читає. */
    @Test
    public void oldForgeIgnoresModsToml() throws Exception {
        String nl = String.valueOf((char) 10);
        String toml = "modLoader='javafml'" + nl + "[[mods]]" + nl + "modId='entityculling'" + nl + "version='1.6.3'" + nl
                + "[[dependencies.entityculling]]" + nl + "modId='forge'" + nl + "mandatory=true" + nl + "versionRange='[35,)'" + nl;
        File f = new File(tmp.getRoot(), "old/minecraft/mods/entityculling.jar");
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), zip("META-INF/mods.toml", toml, "mcmod.info", "[{'modid':'entityculling','name':'EntityCulling','version':'1.6.3'}]".replace((char) 39, '"')));
        File dir = f.getParentFile(), txt = new File(tmp.getRoot(), "old/forge-loader.txt");
        Files.write(txt.toPath(), "1.12.2-14.23.5.2859".getBytes(StandardCharsets.UTF_8));
        LoaderVersion lv = LoaderVersion.ofModsDir(dir);
        assertEquals("1.12.2", lv.game);
        assertEquals("14.23.5.2859", lv.version);
        assertTrue(lv.fits(ModInfo.of(f), dir));
        Files.write(txt.toPath(), "1.16.5-34.1.0".getBytes(StandardCharsets.UTF_8));
        assertFalse(LoaderVersion.ofModsDir(dir).fits(ModInfo.of(f), dir));
    }

    @Test
    public void optionalNestedModIsNotARequirement() throws Exception {
        File m = mod("other.jar", "other", "something-else", "fabric-block-getter-api-v2", "0.20.0");
        assertTrue(ModInfo.of(m).nestedLoader.isEmpty());
        assertTrue(ModInfo.of(mod("plain.jar", "plain", "lib", "lib", null)).nestedLoader.isEmpty());
    }
}
