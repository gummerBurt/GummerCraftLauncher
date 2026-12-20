package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 15.12.2026 (тікет #442): MixinBooter 12.7 поруч з UniversalModCore 1.3.1 на Forge 1.12.2. */
public class LegacyDepsTest {

    private static final String GAME = "1.12.2";
    private static final String[] FORGE = {"forge"};

    private static File jar(File dir, String file, String id, String version, String deps) throws Exception {
        File f = new File(dir, file);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new ZipEntry("mcmod.info"));
            z.write(("[{\"modid\": \"" + id + "\", \"name\": \"" + id + "\", \"version\": \"" + version + "\"}]").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("a/Main.class"));
            z.write(("\u0001Lnet/minecraftforge/fml/common/Mod;\u0001\u0000" + (deps == null ? "" : "2" + deps) + "\u0001\u0000x")
                    .getBytes(StandardCharsets.ISO_8859_1));
            z.closeEntry();
        }
        return f;
    }

    private static File dir() throws Exception {
        return Files.createTempDirectory("gc-legacy").toFile();
    }

    private static final String UMC = "required-after:mixinbooter@[10.7,11.0),[11.5,12.0)";

    @Test
    public void readsRanges() throws Exception {
        List<DepRanges.Cond> l = LegacyDeps.of(jar(dir(), "umc.jar", "universalmodcore", "1.3.1",
                "required-after:forge@[14.23,);" + UMC + ";after:jei@[4.0,);required-after:trackapi"));
        assertEquals(1, l.size());
        assertEquals("mixinbooter", l.get(0).id);
        assertEquals("[10.7,11.0),[11.5,12.0)", l.get(0).maven);
    }

    @Test
    public void ticket442() throws Exception {
        File d = dir();
        File mb = jar(d, "!mixinbooter-10.7.jar", "mixinbooter", "10.7", null);
        File umc = jar(d, "UniversalModCore-1.12.2-forge-1.3.1.jar", "universalmodcore", "1.3.1", UMC);
        assertNotNull(LegacyDeps.rejects(mb, "12.7", GAME));
        assertNotNull(LegacyDeps.rejects(mb, "11.2", GAME));
        assertNull(LegacyDeps.rejects(mb, "11.18", GAME));
        assertNull(LegacyDeps.rejects(mb, null, GAME));
        // вимкнений мод нічого не вимагає
        assertTrue(umc.renameTo(new File(umc.getPath() + ".disabled")));
        assertNull(LegacyDeps.rejects(mb, "12.7", GAME));
    }

    @Test
    public void installForBuildSeesRanges() throws Exception {
        File d = dir();
        jar(d, "umc.jar", "universalmodcore", "1.3.1", UMC);
        assertEquals(1, DepRanges.forSlug(d, "mixinbooter", "forge", GAME).size());
        assertTrue(DepRanges.forSlug(d, "mixinbooter", "forge", "1.20.1").isEmpty());
    }

    /** Версія гри замість версії мода: не відкидаємо нічого. */
    @Test
    public void gameVersionInRange() throws Exception {
        File d = dir();
        File lib = jar(d, "lib.jar", "somelib", "1.0.3", null);
        jar(d, "a.jar", "a", "1", "required-after:somelib@[1.12.2,)");
        jar(d, "b.jar", "b", "1", "required-after:somelib@[1.12.2-4.0,)");
        assertNull(LegacyDeps.rejects(lib, "1.0.4", GAME));
    }

    @Test
    public void tooNewInstalled() throws Exception {
        File d = dir();
        File part = jar(d, ".umc.jar.part", "universalmodcore", "1.3.1", UMC);
        File mb = jar(d, "mb.jar", "mixinbooter", "12.7", null);
        assertNotNull(LegacyDeps.tooNewFor(part, d, GAME));
        Files.delete(mb.toPath());
        jar(d, "mb2.jar", "mixinbooter", "9.1", null); // застаріла: її оновить те саме «Оновити все»
        assertNull(LegacyDeps.tooNewFor(part, d, GAME));
        assertFalse(LegacyDeps.above("5.0", "[1.2,)"));
        assertTrue(LegacyDeps.above("5.0", "[1.2,5.0)"));
    }

    @Test
    public void librariesAfterMods() throws Exception {
        File d = dir();
        File mb = jar(d, "mb.jar", "mixinbooter", "10.7", null);
        File umc = jar(d, "umc.jar", "universalmodcore", "1.3.0", "required-after:mixinbooter@[10.7,)");
        File ir = jar(d, "ir.jar", "immersiverailroading", "1.11.0", "required-after:universalmodcore@[1.3,1.4)");
        ModUpdates.Update a = update(mb), b = update(umc), c = update(ir);
        assertEquals(Arrays.asList(c, b, a), LegacyDeps.order(Arrays.asList(a, b, c), GAME, FORGE));
        assertEquals(Arrays.asList(a, b, c), LegacyDeps.order(Arrays.asList(a, b, c), "1.20.1", FORGE));
    }

    private static ModUpdates.Update update(File f) {
        return new ModUpdates.Update(f, "x", "1", null, null, "0", "");
    }

    @Test
    public void versions() {
        assertEquals("12.7", LegacyDeps.version("12.7", null, GAME));
        assertEquals("12.7", LegacyDeps.version(null, "!mixinbooter-12.7.jar", GAME));
        assertNull(LegacyDeps.version(null, "SomeMod-1.12.2.jar", GAME));
    }

    /** Наживо з Modrinth, лише з -Dgummer.live=true: справжні jar, «Оновити все» і заміна 12.7. */
    @Test
    public void live() throws Exception {
        org.junit.Assume.assumeTrue(Boolean.getBoolean("gummer.live") || "1".equals(System.getenv("GUMMER_LIVE")));
        File root = dir(), mods = new File(root, "mods");
        assertTrue(mods.mkdirs());
        File mb = get(mods, "PZYBy1vc"), umc = get(mods, "BLvDSJB3");
        java.util.Map<File, ModUpdates.Update> found = ModUpdates.check(Arrays.asList(mb, umc), GAME, FORGE);
        System.out.println("offered: " + found.get(mb).versionNumber + ", " + found.get(umc).versionNumber);
        for (ModUpdates.Update u : LegacyDeps.order(Arrays.asList(found.get(mb), found.get(umc)), GAME, FORGE)) {
            System.out.println("updated: " + ModUpdates.apply(u, GAME, FORGE, new java.util.ArrayList<String>(), new java.util.ArrayList<String>()).getName());
        }
        String names = Arrays.toString(mods.list());
        System.out.println("mods: " + names);
        assertTrue(names, names.contains("mixinbooter-11.") && names.contains("1.3.1"));
        java.util.List<File> now = new java.util.ArrayList<File>();
        for (File f : mods.listFiles()) if (f.getName().endsWith(".jar")) now.add(f);
        assertTrue(ModUpdates.check(now, GAME, FORGE).isEmpty());
        // стан гравця #442: MixinBooter 12.7 поруч з UniversalModCore 1.3.1
        for (File f : mods.listFiles()) if (f.getName().contains("mixinbooter")) Files.delete(f.toPath());
        File bad = get(mods, "Z9bBl3lE");
        System.out.println("refit: " + LegacyDeps.refit(bad, GAME, FORGE) + " " + Arrays.toString(mods.list()));
        assertFalse(bad.exists());
        assertTrue(Arrays.toString(mods.list()).contains("mixinbooter-11."));
    }

    private static File get(File dir, String version) throws Exception {
        com.fasterxml.jackson.databind.JsonNode p = ModUpdates.primaryFile(ModrinthBrowse.getJson(ModUpdates.API + "version/" + version));
        File part = ModUpdates.fetch(p, dir), f = new File(dir, p.path("filename").asText());
        assertTrue(part.renameTo(f));
        return f;
    }
}
