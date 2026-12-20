package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.fabric.FabricVersions;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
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
import static org.junit.Assert.assertTrue;

/** 15.12.2026: перехід збірки на іншу версію Minecraft з тим самим модлоадером. */
public class GameMigrateTest {

    private static final String[] FABRIC = {"fabric"};

    private static File tmp() throws Exception {
        return Files.createTempDirectory("gc-migrate").toFile();
    }

    private static Instance fabric(File root, String mc) {
        Instance i = new Instance();
        i.setName(FabricVersions.nameOf(mc));
        i.setVersion(mc);
        i.setDir(new File(root, i.getName()));
        new File(i.getDir(), "minecraft/mods").mkdirs();
        return i;
    }

    private static File jar(File mods, String name, String json) throws Exception {
        File f = new File(mods, name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(json.replace('`', '"').getBytes(StandardCharsets.UTF_8));
        }
        return f;
    }

    private static GameMigrate.Item item(File jar, GameMigrate.State s) {
        GameMigrate.Item i = new GameMigrate.Item(jar);
        i.state = s;
        return i;
    }

    @Test
    public void titles() throws Exception {
        File d = tmp();
        Instance a = fabric(d, "26.3"), b = fabric(d, "26.4");
        assertEquals("Fabric 26.4", GameMigrate.titleFor(a, b));
        a.setCustomTitle("Моя 26.3 збірка");
        assertEquals("Моя 26.4 збірка", GameMigrate.titleFor(a, b));
        a.setCustomTitle("Виживання");
        assertEquals("Виживання", GameMigrate.titleFor(a, b));
    }

    /** Мод без нової версії лягає вимкненим, і за ним вимикаються ті, кому він потрібен, по ланцюжку. */
    @Test
    public void holdsDependents() throws Exception {
        File d = tmp();
        Instance from = fabric(d, "26.3"), to = fabric(d, "26.4");
        File old = new File(from.getDir(), "minecraft/mods"), mods = new File(to.getDir(), "minecraft/mods");
        GameMigrate.Plan p = new GameMigrate.Plan(from, to, "26.3", "26.4", FABRIC);
        p.items.add(item(jar(old, "lib.jar", "{`schemaVersion`:1,`id`:`lib`,`name`:`Lib`,`version`:`1`}"), GameMigrate.State.NONE));
        p.items.add(item(jar(old, "mid.jar", "{`schemaVersion`:1,`id`:`mid`,`name`:`Mid`,`version`:`1`,`depends`:{`lib`:`*`}}"), GameMigrate.State.SAME));
        p.items.add(item(jar(old, "top.jar", "{`schemaVersion`:1,`id`:`top`,`name`:`Top`,`version`:`1`,`depends`:{`mid`:`*`,`minecraft`:`*`}}"), GameMigrate.State.SAME));
        p.items.add(item(jar(old, "solo.jar", "{`schemaVersion`:1,`id`:`solo`,`name`:`Solo`,`version`:`1`}"), GameMigrate.State.SAME));
        p.items.add(item(jar(old, "off.jar.disabled", "{`schemaVersion`:1,`id`:`off`,`name`:`Off`,`version`:`1`}"), GameMigrate.State.SAME));
        GameMigrate m = new GameMigrate(null, p);
        m.fill(mods);
        assertEquals("[Lib]", m.held.toString());
        assertEquals(2, m.waiting.size());
        String[] names = mods.list();
        Arrays.sort(names);
        assertEquals("[lib.jar.disabled, mid.jar.disabled, off.jar.disabled, solo.jar, top.jar.disabled]", Arrays.toString(names));
        assertEquals(5, old.list().length);
        assertTrue(new File(old, "lib.jar").isFile());
    }

    /** Окрема копія: стара збірка на місці, нова звичайна копія без «попередньої версії», назва не повторюється. */
    @Test
    public void separateCopy() throws Exception {
        File root = tmp(), props = new File(root, "x.properties");
        Files.write(props.toPath(), Arrays.asList("selfUpdateUrl=http://127.0.0.1:9/x", "selfUpdateUrlFallback=http://127.0.0.1:9/x"));
        String was = System.getProperty("com.skcraft.launcher.propertiesFile");
        System.setProperty("com.skcraft.launcher.propertiesFile", props.getPath());
        try {
            Launcher launcher = new Launcher(root);
            Instance from = fabric(launcher.getInstancesDir(), "26.3"), to = fabric(launcher.getInstancesDir(), "26.4");
            from.setLocal(true);
            from.setInstalled(true);
            from.setCustomTitle("Виживання");
            from.setPlaySeconds(500);
            File world = new File(from.getDir(), "minecraft/saves/W/level.dat");
            Files.createDirectories(world.getParentFile().toPath());
            Files.write(world.toPath(), WorldImportTest.level("26.3", "fabric", null, true));
            com.skcraft.launcher.persistence.Persistence.bind(from, com.google.common.io.Files.asByteSink(new File(from.getDir(), "instance.json")));
            com.skcraft.launcher.persistence.Persistence.commit(from);
            GameMigrate m = new GameMigrate(launcher, new GameMigrate.Plan(from, to, "26.3", "26.4", FABRIC), false, true);
            assertEquals("Виживання 26.4", m.title);
            File made = new File(launcher.getInstancesDir(), m.call());
            assertTrue(world.isFile());
            assertTrue(new File(made, "minecraft/saves/W/level.dat").isFile());
            assertFalse(new File(made, "previous").exists());
            assertTrue(GamePrevious.read(made) == null);
            Instance copy = com.skcraft.launcher.persistence.Persistence.load(new File(made, "instance.json"), Instance.class);
            assertFalse(copy.isMoved());
            assertTrue(copy.isCopy());
            assertEquals(0, copy.getPlaySeconds());
            assertEquals("Виживання 26.4", copy.getCustomTitle());
        } finally {
            if (was == null) System.clearProperty("com.skcraft.launcher.propertiesFile");
            else System.setProperty("com.skcraft.launcher.propertiesFile", was);
        }
    }

    /** Старіша гра: без перемикача світи лишаються в попередній версії, з ним ідуть копією, а цілі лишаються там само. */
    @Test
    public void worldsToOlder() throws Exception {
        for (boolean risk : new boolean[]{false, true}) {
            File root = tmp(), props = new File(root, "x.properties");
            Files.write(props.toPath(), Arrays.asList("selfUpdateUrl=http://127.0.0.1:9/x", "selfUpdateUrlFallback=http://127.0.0.1:9/x"));
            String was = System.getProperty("com.skcraft.launcher.propertiesFile");
            System.setProperty("com.skcraft.launcher.propertiesFile", props.getPath());
            try {
                Launcher launcher = new Launcher(root);
                Instance from = fabric(launcher.getInstancesDir(), "26.4"), to = fabric(launcher.getInstancesDir(), "26.3");
                from.setLocal(true);
                from.setInstalled(true);
                Files.createDirectories(new File(from.getDir(), "minecraft/saves/W").toPath());
                Files.write(new File(from.getDir(), "minecraft/saves/W/level.dat").toPath(), WorldImportTest.level("26.4", "fabric", null, true));
                com.skcraft.launcher.persistence.Persistence.bind(from, com.google.common.io.Files.asByteSink(new File(from.getDir(), "instance.json")));
                com.skcraft.launcher.persistence.Persistence.commit(from);
                GameMigrate.Plan p = new GameMigrate.Plan(from, to, "26.4", "26.3", FABRIC);
                assertTrue(p.older());
                GameMigrate m = new GameMigrate(launcher, p, risk);
                File made = new File(launcher.getInstancesDir(), m.call());
                assertEquals(risk, m.risky);
                assertEquals(risk, new File(made, "minecraft/saves/W/level.dat").isFile());
                assertTrue(new File(made, "previous/minecraft/saves/W/level.dat").isFile());
                assertFalse(GamePrevious.read(made).spare); // сама не прибирається
            } finally {
                if (was == null) System.clearProperty("com.skcraft.launcher.propertiesFile");
                else System.setProperty("com.skcraft.launcher.propertiesFile", was);
            }
        }
    }

    /** Наживо (GUMMER_LIVE=1): справжні моди Fabric 26.3 переїжджають на 26.4 у тимчасовій теці. */
    @Test
    public void live() throws Exception {
        org.junit.Assume.assumeTrue("1".equals(System.getenv("GUMMER_LIVE")));
        File root = tmp(), props = new File(root, "x.properties");
        // тимчасовий лаунчер себе не оновлює
        Files.write(props.toPath(), Arrays.asList("selfUpdateUrl=http://127.0.0.1:9/x", "selfUpdateUrlFallback=http://127.0.0.1:9/x"));
        System.setProperty("com.skcraft.launcher.propertiesFile", props.getPath());
        Launcher launcher = new Launcher(root);
        Instance from = fabric(launcher.getInstancesDir(), "26.3"), to = fabric(launcher.getInstancesDir(), "26.4");
        from.setLocal(true);
        from.setInstalled(true);
        File game = new File(from.getDir(), "minecraft"), old = new File(game, "mods");
        for (String id : new String[]{"sodium", "iris", "fabric-api", "lithium", "modmenu", "xaeros-minimap", "jei"}) {
            List<JsonNode> l = ModUpdates.newerThan(id, "26.3", FABRIC, 0);
            if (l.isEmpty()) {
                System.out.println("plan: no 26.3 version: " + id);
                continue;
            }
            JsonNode f = ModUpdates.primaryFile(l.get(l.size() - 1));
            Files.move(ModUpdates.fetch(f, old).toPath(), new File(old, f.path("filename").asText()).toPath());
        }
        Files.createDirectories(new File(game, "config").toPath());
        Files.write(new File(game, "config/sodium-options.json").toPath(), "{}".getBytes());
        Files.write(new File(game, "options.txt").toPath(), "lang:uk_ua".getBytes());
        Files.createDirectories(new File(game, "saves/W").toPath());
        Files.write(new File(game, "saves/W/level.dat").toPath(), WorldImportTest.level("26.3", "fabric", null, true));
        Files.createDirectories(new File(game, "screenshots").toPath());
        Files.write(new File(game, "screenshots/a.png").toPath(), new byte[]{1});
        com.skcraft.launcher.persistence.Persistence.bind(from, com.google.common.io.Files.asByteSink(new File(from.getDir(), "instance.json")));
        from.setPlaySeconds(500);
        com.skcraft.launcher.persistence.Persistence.commit(from);
        String before = Arrays.toString(old.list());

        GameMigrate.Plan p = GameMigrate.plan(launcher, from, to);
        for (GameMigrate.Item i : p.items) System.out.println("plan: " + i.name + " | " + i.state + " | " + i.number);
        GameMigrate m = new GameMigrate(launcher, p);
        File made = new File(launcher.getInstancesDir(), m.call());
        String[] now = new File(made, "minecraft/mods").list();
        Arrays.sort(now);
        System.out.println("plan: old " + before);
        System.out.println("plan: new " + Arrays.toString(now));
        System.out.println("plan: held " + m.held + " waiting " + m.waiting + " missing " + m.missing);
        // стара збірка переїхала всередину нової, другої поруч немає
        assertFalse(from.peekDir().exists());
        assertEquals(before, Arrays.toString(new File(made, "previous/minecraft/mods").list()));
        assertTrue(new File(made, "minecraft/screenshots/a.png").isFile());
        assertEquals("26.3", GamePrevious.read(made).game);
        assertTrue(new File(made, "minecraft/options.txt").isFile());
        assertTrue(new File(made, "minecraft/config/sodium-options.json").isFile());
        assertTrue(new File(made, "minecraft/saves/W/level.dat").isFile());
        assertFalse(p.of(GameMigrate.State.FOUND).isEmpty());
        String json = new String(Files.readAllBytes(new File(made, "instance.json").toPath()), StandardCharsets.UTF_8);
        System.out.println("plan: " + json.replaceAll("[ \r\n]+", " "));
        assertTrue(json.contains(to.getName()));
        assertTrue(json.contains("500"));
        assertEquals("fabric-26.3", GamePrevious.back(launcher.getInstancesDir(), made, "26.4", 900));
        assertFalse(made.exists());
        assertEquals(before, Arrays.toString(old.list()));
        assertTrue(new File(game, "screenshots/a.png").isFile());
    }
}
