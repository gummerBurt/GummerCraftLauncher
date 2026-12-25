package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: ресурспаки і шейдери у «Додати +»: які версії показати і в які збірки вони підходять. */
public class PackCatalogTest {

    private static String version(String id, String file, String loader, String... games) {
        return "{\"id\":\"" + id + "\",\"version_number\":\"" + id + "\",\"name\":\"n\",\"version_type\":\"release\",\"loaders\":[\"" + loader
                + "\"],\"game_versions\":[\"" + String.join("\",\"", games) + "\"],\"files\":[{\"filename\":\"" + file + "\"}]}";
    }

    private static List<ModrinthBrowse.PackVersion> read(ModrinthBrowse.Kind kind, String... versions) throws Exception {
        return ModrinthBrowse.fileVersions(kind, new ObjectMapper().readTree("[" + String.join(",", versions) + "]"));
    }

    @Test
    public void shadersOnlyForIrisAndOptifine() throws Exception {
        List<ModrinthBrowse.PackVersion> l = read(ModrinthBrowse.Kind.SHADER,
                version("a", "Pack.zip", "iris", "1.21.1", "1.20.1"),
                version("b", "Pack.zip", "optifine", "1.8.9"),
                version("c", "Core.zip", "vanilla", "26.4"), // ванільні core shaders: у теку шейдерів не йдуть
                version("d", "Pack.jar", "iris", "1.19.2")); // не файл шейдера
        assertEquals(2, l.size());
        assertTrue(PackCatalog.fits(l, "1.20.1"));
        assertTrue(PackCatalog.fits(l, "1.8.9"));
        assertFalse(PackCatalog.fits(l, "26.4"));
        assertFalse(PackCatalog.fits(l, "1.19.2"));
        assertFalse(PackCatalog.fits(l, null));
    }

    @Test
    public void gamesFromNewestWithoutSnapshots() throws Exception {
        List<ModrinthBrowse.PackVersion> l = read(ModrinthBrowse.Kind.RESOURCEPACK,
                version("a", "Pack.zip", "minecraft", "1.9", "1.20.1", "24w14a", "1.21-pre1"),
                version("b", "Pack.zip", "minecraft", "26.4.1", "1.20.1", "1.10.2"));
        assertEquals(Arrays.asList("26.4.1", "1.20.1", "1.10.2", "1.9"), PackCatalog.games(l));
    }

    @Test
    public void resourcePacksSince16() {
        for (String old : new String[]{null, "1.0", "1.2.5", "1.5.2", "b1.7.3", "a1.2.6", "c0.30"}) assertFalse(old, PackCatalog.hasResourcePacks(old));
        for (String g : new String[]{"1.6.4", "1.7.10", "1.10.2", "1.20.1", "26.4.1"}) assertTrue(g, PackCatalog.hasResourcePacks(g));
    }
}
