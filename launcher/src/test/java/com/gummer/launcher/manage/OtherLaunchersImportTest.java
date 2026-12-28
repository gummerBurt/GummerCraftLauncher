/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 28.12.2026 (гаммер про імпорт: «чудово, а інші лаунчери?»). Формати з відкритого коду лаунчерів; бази Modrinth App у
 * ресурсах створено справжніми міграціями з modrinth/code (стара: до червня 2026 року, нова: на 28.12.2026, з журналом).
 */
public class OtherLaunchersImportTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void text(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private static String line(LauncherImport.Found f) {
        return f.source + "/" + f.title + "/" + f.mc + "/" + f.loader + "/" + f.loaderVersion + (f.problem == null ? "" : " [" + f.problem + "]");
    }

    private static List<String> names(List<LauncherImport.Found> l) {
        List<String> out = new ArrayList<String>();
        for (LauncherImport.Found f : l) out.add(line(f));
        Collections.sort(out);
        return out;
    }

    private void db(String which, File app) throws IOException {
        for (String n : new String[]{"app.db", "app.db-wal"}) {
            try (InputStream in = getClass().getResourceAsStream("/modrinth/" + which + "/" + n)) {
                if (in != null) Files.copy(in, new File(app, n).toPath());
            }
        }
    }

    @Test
    public void modrinthNew() throws IOException {
        File app = tmp.newFolder("ModrinthApp");
        db("new", app);
        for (String n : new String[]{"Neo", "Long", "З журналу", "Pack 60"}) text(new File(app, "profiles/" + n + "/options.txt"), "x");
        List<LauncherImport.Found> l = new ArrayList<LauncherImport.Found>();
        LauncherImport.scanModrinth(app, l);
        assertEquals(4, l.size());
        for (LauncherImport.Found f : l) if (f.title.startsWith("Дуже")) {
            assertEquals("Дуже довга назва ".length() * 120 - 1, f.title.length());
            assertEquals("1.16.5-36.2.39", f.loaderVersion);
            f.title = "Long";
        }
        assertEquals(Arrays.asList("Modrinth App/Long/1.16.5/forge/1.16.5-36.2.39", "Modrinth App/Neo/1.21.4/neoforge/21.4.10",
                "Modrinth App/З журналу/26.3/quilt/0.30.0", "Modrinth App/Збірка 60/1.20.1/forge/1.20.1-47.4.10"), names(l));
        for (LauncherImport.Found f : l) assertTrue(f.title, f.played > 1766000000000L);
        assertArrayEquals(new String[]{"modrinth", "PROJECT1", "VERSION1", null}, LauncherImport.packRef(new File(app, "profiles/Neo")));
        assertNull(LauncherImport.packRef(new File(app, "profiles/Pack 60")));
        // вибір руками: тека програми, тека profiles, одна збірка
        assertEquals(4, LauncherImport.detect(app).size());
        assertEquals(4, LauncherImport.detect(new File(app, "profiles")).size());
        assertEquals("Modrinth App/Neo/1.21.4/neoforge/21.4.10", line(LauncherImport.detect(new File(app, "profiles/Neo")).get(0)));
    }

    @Test
    public void modrinthOldTableAndBrokenDatabase() throws IOException {
        File app = tmp.newFolder("ModrinthApp");
        db("old", app);
        text(new File(app, "profiles/Old Fabric/options.txt"), "x");
        text(new File(app, "profiles/Old Vanilla/options.txt"), "x");
        List<String> want = Arrays.asList("Modrinth App/Old Vanilla/1.21.4/vanilla/null", "Modrinth App/Стара на Fabric/1.20.1/fabric/0.15.7");
        assertEquals(want, names(LauncherImport.detect(app)));
        assertArrayEquals(new String[]{"modrinth", "AABBCCDD", "v1234567", null}, LauncherImport.packRef(new File(app, "profiles/Old Fabric")));
        // зіпсована база: без вильоту, і порада експортувати, коли версію не видно і з модів
        byte[] raw = Files.readAllBytes(new File(app, "app.db").toPath());
        for (int i = 1024; i < raw.length; i++) raw[i] = (byte) (i * 31);
        Files.write(new File(app, "app.db").toPath(), raw);
        new File(app, "profiles/Old Vanilla/saves").mkdirs();
        assertEquals(Collections.singletonList("Modrinth App/Old Vanilla/null/vanilla/null [modrinthDb]"), names(LauncherImport.detect(app)));
    }

    @Test
    public void gdLauncher() throws IOException {
        File app = tmp.newFolder("gdlauncher_carbon"), far = tmp.newFolder("Far");
        text(new File(app, "data/instances/a/instance.json"), "{\"name\":\"Моя\",\"game_configuration\":{\"version\":{\"release\":\"1.20.1\","
                + "\"modloaders\":[{\"type\":\"Forge\",\"version\":\"1.20.1-47.4.10\"}]}},\"modpack\":{\"platform\":\"Curseforge\",\"project_id\":12,\"file_id\":34}}");
        new File(app, "data/instances/a/instance/mods").mkdirs();
        text(new File(app, "data/instances/c/instance.json"), "{\"name\":\"Своя\",\"game_configuration\":{\"version\":\"my-version\"}}");
        new File(app, "data/instances/c/instance").mkdirs();
        text(new File(far, "instances/b/instance.json"), "{\"name\":\"Neo\",\"game_configuration\":{\"version\":{\"release\":\"1.21.1\","
                + "\"modloaders\":[{\"type\":\"Neoforge\",\"version\":\"21.1.77\"}]}}}");
        new File(far, "instances/b/instance").mkdirs();
        text(new File(app, "runtime_path_override"), far.getPath());
        List<String> want = Arrays.asList("GDLauncher/Neo/1.21.1/neoforge/21.1.77", "GDLauncher/Моя/1.20.1/forge/1.20.1-47.4.10",
                "GDLauncher/Своя/null/vanilla/null [noVersion]");
        assertEquals(want, names(LauncherImport.detect(app)));
        assertArrayEquals(new String[]{"curseforge", "cf-12", "34", null}, LauncherImport.packRef(new File(app, "data/instances/a/instance")));

        File old = tmp.newFolder("gdlauncher_next");
        text(new File(old, "instances/Pack/config.json"), "{\"loader\":{\"loaderType\":\"fabric\",\"loaderVersion\":\"0.11.3\",\"mcVersion\":\"1.16.5\"}}");
        List<LauncherImport.Found> l = new ArrayList<LauncherImport.Found>();
        LauncherImport.scanGdl(old, l);
        assertEquals(Collections.singletonList("GDLauncher/Pack/1.16.5/fabric/0.11.3"), names(l));
    }

    @Test
    public void ftbApp() throws IOException {
        File app = tmp.newFolder(".ftba"), far = tmp.newFolder("FtbFar");
        String[][] all = {{"A", "1.20.1", "fabric-1.20.1-0.15.7"}, {"B", "1.20.1", "1.20.1-forge-47.2.0"},
                {"C", "1.12.2", "1.12.2-forge1.12.2-14.23.5.2860"}, {"D", "1.21.1", "neoforge-21.1.77"}, {"E", "1.21.4", "1.21.4"}, {"F", "1.20.1", "strange-loader"}};
        for (String[] x : all) {
            text(new File(x[0].equals("D") ? far : new File(app, "instances"), x[0] + "/instance.json"), "{\"uuid\":\"" + x[0] + "\",\"id\":126,\"versionId\":7,\"packType\":"
                    + (x[0].equals("A") ? 1 : 0) + ",\"name\":\"" + x[0] + "\",\"mcVersion\":\"" + x[1] + "\",\"modLoader\":\"" + x[2] + "\"}");
        }
        text(new File(app, "storage/settings.json"), "{\"instanceLocation\":\"" + far.getPath().replace('\\', '/') + "\"}");
        assertEquals(Arrays.asList("FTB App/A/1.20.1/fabric/0.15.7", "FTB App/B/1.20.1/forge/1.20.1-47.2.0", "FTB App/C/1.12.2/forge/1.12.2-14.23.5.2860",
                "FTB App/D/1.21.1/neoforge/21.1.77", "FTB App/E/1.21.4/vanilla/null", "FTB App/F/1.20.1/vanilla/null [noVersion]"), names(LauncherImport.detect(app)));
        assertArrayEquals(new String[]{"curseforge", "cf-126", "7", null}, LauncherImport.packRef(new File(app, "instances/A")));
        assertNull(LauncherImport.packRef(new File(app, "instances/B")));
    }

    @Test
    public void technic() throws IOException {
        File app = tmp.newFolder(".technic");
        text(new File(app, "modpacks/tekxit/bin/version.json"), "{\"id\":\"1.12.2-forge1.12.2-14.23.5.2847\",\"inheritsFrom\":\"1.12.2\","
                + "\"libraries\":[{\"name\":\"net.minecraftforge:forge:1.12.2-14.23.5.2847\"}]}");
        text(new File(app, "modpacks/tekxit/mods/x.jar"), "x");
        File jar = new File(app, "modpacks/old/bin/modpack.jar");
        jar.getParentFile().mkdirs();
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            z.putNextEntry(new ZipEntry("version.json"));
            z.write("{\"id\":\"1.7.10-Forge10.13.4.1614\",\"libraries\":[{\"name\":\"net.minecraftforge:forge:1.7.10-10.13.4.1614-1.7.10\"}]}".getBytes(StandardCharsets.UTF_8));
        }
        // 1.4.7: Forge всередині modpack.jar без опису; ванільною таку збірку не записуємо
        text(new File(app, "modpacks/tekkit/bin/version.json"), "{\"id\":\"1.4.7\",\"libraries\":[]}");
        text(new File(app, "modpacks/tekkit/mods/y.jar"), "y");
        assertEquals(Arrays.asList("Technic/old/1.7.10/forge/1.7.10-10.13.4.1614-1.7.10", "Technic/tekkit/1.4.7/vanilla/null [noVersion]",
                "Technic/tekxit/1.12.2/forge/1.12.2-14.23.5.2847"), names(LauncherImport.detect(app)));
    }

    @Test
    public void xmcl() throws IOException {
        File app = tmp.newFolder("xmcl"), root = tmp.newFolder(".minecraftx"), far = tmp.newFolder("Elsewhere");
        text(new File(app, "root"), root.getPath() + "\n");
        String none = "\"forge\":\"\",\"neoForged\":\"\",\"quiltLoader\":\"\"";
        text(new File(root, "instances/one/instance.json"), "{\"name\":\"Один\",\"runtime\":{\"minecraft\":\"1.20.1\",\"fabricLoader\":\"0.15.7\"," + none + "}}");
        text(new File(far, "instance.json"), "{\"name\":\"Два\",\"runtime\":{\"minecraft\":\"1.21.1\",\"fabricLoader\":\"\",\"forge\":\"\",\"neoForged\":\"21.1.77\"}}");
        text(new File(root, "instances.json"), "{\"instances\":[\"one\",\"" + far.getPath().replace('\\', '/') + "\"]}");
        List<String> want = Arrays.asList("X Minecraft Launcher/Два/1.21.1/neoforge/21.1.77", "X Minecraft Launcher/Один/1.20.1/fabric/0.15.7");
        assertEquals(want, names(LauncherImport.detect(app)));
        assertEquals(want, names(LauncherImport.detect(root)));
    }

    /** instance.json ATLauncher, як і раніше: у нього теж є id і uuid, але версія гри саме в id. */
    @Test
    public void atLauncherStaysItself() throws IOException {
        File dir = new File(tmp.newFolder("ATLauncher"), "instances/P");
        text(new File(dir, "instance.json"), "{\"id\":\"1.20.1\",\"uuid\":\"x\",\"launcher\":{\"name\":\"Пак\",\"loaderVersion\":{\"type\":\"Forge\",\"version\":\"47.4.10\"}}}");
        assertEquals("ATLauncher/Пак/1.20.1/forge/1.20.1-47.4.10", line(LauncherImport.detectOne(dir)));
    }

    /** TLauncher: своя тека гри з налаштувань; HMCL: версія з назвою модпака і моди в теці версії (тека вибрана руками). */
    @Test
    public void ownGameFolderAndHmcl() throws IOException {
        File app = tmp.newFolder(".tlauncher"), game = tmp.newFolder("MyGame");
        text(new File(game, "versions/1.20.1/1.20.1.json"), "{\"id\":\"1.20.1\"}");
        text(new File(game, "TlauncherProfiles.json"), "{\"profiles\":{}}");
        text(new File(app, "tlauncher-2.0.properties"), "minecraft.gamedir=" + game.getPath().replace("\\", "\\\\").replace(":", "\\:") + "\n");
        assertEquals(Collections.singletonList("TLauncher/1.20.1/1.20.1/vanilla/null"), names(LauncherImport.detect(app)));

        File hmcl = tmp.newFolder("hmcl", ".minecraft");
        text(new File(hmcl, "launcher_profiles.json"), "{\"selectedProfile\":\"(Default)\",\"profiles\":{\"(Default)\":{\"name\":\"(Default)\"}}}");
        text(new File(hmcl, "versions/Мій пак/Мій пак.json"), "{\"id\":\"Мій пак\",\"libraries\":[{\"name\":\"net.fabricmc:fabric-loader:0.15.7\"},"
                + "{\"name\":\"net.fabricmc:intermediary:1.20.1\"}]}");
        new File(hmcl, "versions/Мій пак/mods").mkdirs();
        List<LauncherImport.Found> l = LauncherImport.detect(hmcl);
        assertEquals(Collections.singletonList("Minecraft Launcher/Мій пак/1.20.1/fabric/0.15.7"), names(l));
        assertEquals("Мій пак", l.get(0).gameDir.getName());
        assertFalse(l.get(0).dotMinecraft);
    }

    /** Мод-посилання на файл зі сховища лаунчера копіюється як звичайний файл, а не зникає. */
    @Test
    public void linkedModIsCopied() throws Exception {
        File dir = tmp.newFolder("Linked"), store = tmp.newFile("store.bin");
        Files.write(store.toPath(), "мод".getBytes(StandardCharsets.UTF_8));
        text(new File(dir, "instance.json"), "{\"name\":\"L\",\"runtime\":{\"minecraft\":\"1.20.1\",\"fabricLoader\":\"0.15.7\"}}");
        new File(dir, "mods").mkdirs();
        try {
            Files.createSymbolicLink(new File(dir, "mods/a.jar").toPath(), store.toPath());
        } catch (IOException | UnsupportedOperationException e) {
            org.junit.Assume.assumeNoException("Windows без права на symlink", e);
        }
        File to = tmp.newFolder("instances");
        String name = new LauncherImport().importInto(to, LauncherImport.detectOne(dir), true);
        File jar = new File(to, name + "/minecraft/mods/a.jar");
        assertFalse(Files.isSymbolicLink(jar.toPath()));
        assertEquals("мод", new String(Files.readAllBytes(jar.toPath()), StandardCharsets.UTF_8));
    }
}
