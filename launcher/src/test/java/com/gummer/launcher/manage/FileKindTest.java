/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 29.12.2026: що перетягнули в лаунчер ({@link FileKind}). */
public class FileKindTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private int n;

    /** Архів: «назва» або «назва=вміст». */
    private File zip(String name, String... entries) throws Exception {
        File f = new File(tmp.newFolder("z" + n++), name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (String e : entries) {
                int cut = e.indexOf('=');
                z.putNextEntry(new ZipEntry(cut < 0 ? e : e.substring(0, cut)));
                if (cut >= 0) z.write(e.substring(cut + 1).replace('`', '"').getBytes(StandardCharsets.UTF_8));
            }
        }
        return f;
    }

    @Test
    public void byContent() throws Exception {
        assertEquals(FileKind.PACK, FileKind.of(zip("a.mrpack", "modrinth.index.json")));
        assertEquals(FileKind.PACK, FileKind.of(zip("a.zip", "modrinth.index.json", "overrides/saves/w/level.dat")));
        assertEquals("CurseForge", FileKind.PACK, FileKind.of(zip("a.zip", "manifest.json", "modlist.html", "overrides/config/a.toml")));
        assertEquals("Prism", FileKind.PACK, FileKind.of(zip("a.zip", "My/mmc-pack.json", "My/instance.cfg", "My/.minecraft/mods/a.jar")));
        assertEquals("тека гри зі світом", FileKind.PACK, FileKind.of(zip("a.zip", "mods/a.jar", "saves/w/level.dat")));
        assertEquals(FileKind.WORLD, FileKind.of(zip("a.zip", "World/level.dat", "World/region/r.0.0.mca")));
        assertEquals("світ з датапаком і ресурсами", FileKind.WORLD, FileKind.of(zip("a.zip", "level.dat", "resources.zip", "datapacks/a/pack.mcmeta")));
        assertEquals(FileKind.WORLD, FileKind.of(zip("a.mcworld", "level.dat")));
        assertEquals(FileKind.SHADER, FileKind.of(zip("a.zip", "shaders/final.fsh", "LICENSE")));
        assertEquals("усе в одній теці", FileKind.SHADER, FileKind.of(zip("a.zip", "BSL/shaders/final.fsh", "BSL/x.txt")));
        assertEquals(FileKind.RESOURCEPACK, FileKind.of(zip("a.zip", "pack.mcmeta", "assets/minecraft/a.png")));
        assertEquals("датапак", FileKind.UNKNOWN, FileKind.of(zip("a.zip", "pack.mcmeta", "data/a/b.json")));
        assertEquals(FileKind.MOD, FileKind.of(zip("a.jar", "fabric.mod.json")));
        assertEquals("старий мод у zip", FileKind.MOD, FileKind.of(zip("a.zip", "mcmod.info", "a/B.class", "assets/a/b.png")));
        assertEquals(FileKind.SCHEM, FileKind.of(new File(tmp.getRoot(), "house.litematic")));
        assertEquals(FileKind.UNKNOWN, FileKind.of(zip("a.zip", "photo.jpg")));
        File broken = tmp.newFile("broken.zip");
        Files.write(broken.toPath(), new byte[]{1, 2, 3});
        assertEquals(FileKind.UNKNOWN, FileKind.of(broken));
        File world = tmp.newFolder("world");
        assertEquals(FileKind.UNKNOWN, FileKind.of(world));
        assertTrue(new File(world, "level.dat").createNewFile());
        assertEquals(FileKind.WORLD, FileKind.of(world));
    }

    @Test
    public void onlyFilesTheLauncherKnows() throws Exception {
        assertTrue(FileKind.maybe(new File("a.JAR")));
        assertTrue(FileKind.maybe(new File("a.schem")));
        assertFalse("картинка в чат має дійти до поля чату", FileKind.maybe(new File("a.png")));
        assertFalse(FileKind.maybe(new File("a.txt")));
    }

    @Test
    public void modAndBuild() throws Exception {
        ModInfo fabric = ModInfo.of(zip("f.jar", "fabric.mod.json={`schemaVersion`:1,`id`:`a`,`version`:`1`,`depends`:{`minecraft`:`~1.21`}}"));
        assertEquals(FileKind.Fit.OK, FileKind.fit(fabric, new String[]{"fabric"}, "1.21.1"));
        assertEquals(FileKind.Fit.OK, FileKind.fit(fabric, new String[]{"quilt", "fabric"}, "1.21.1"));
        assertEquals(FileKind.Fit.GAME, FileKind.fit(fabric, new String[]{"fabric"}, "1.20.1"));
        assertEquals(FileKind.Fit.LOADER, FileKind.fit(fabric, new String[]{"forge"}, "1.21.1"));
        ModInfo forge = ModInfo.of(zip("g.jar", "META-INF/mods.toml=modLoader=`javafml`\n[[mods]]\nmodId=`b`\n"));
        assertEquals(FileKind.Fit.OK, FileKind.fit(forge, new String[]{"forge"}, "1.20.1"));
        assertEquals("NeoForge 1.20.1 приймає моди Forge", FileKind.Fit.OK, FileKind.fit(forge, new String[]{"neoforge"}, "1.20.1"));
        assertEquals(FileKind.Fit.LOADER, FileKind.fit(forge, new String[]{"neoforge"}, "1.21.1"));
        ModInfo none = ModInfo.of(zip("n.jar", "a/B.class"));
        assertEquals("невідомому не заважаємо", FileKind.Fit.OK, FileKind.fit(none, new String[]{"fabric"}, "1.21.1"));
    }
}
