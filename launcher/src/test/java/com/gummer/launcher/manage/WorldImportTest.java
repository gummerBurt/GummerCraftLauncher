package com.gummer.launcher.manage;

import com.gummer.launcher.util.LevelDat;
import com.gummer.launcher.util.OfflineUuid;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 15.12.2026: перенос окремого світу з іншого лаунчера, теки чи zip. */
public class WorldImportTest {

    private static final UUID ANN = UUID.fromString("7944bbbe-601a-47fc-a3f0-d63bb789aa36");
    private static final UUID BOB = UUID.fromString("11111111-2222-3333-4444-555555555555");

    // ---- level.dat як у справжніх світах

    private static void name(DataOutputStream o, int type, String n) throws IOException {
        o.writeByte(type);
        o.writeUTF(n);
    }

    private static void str(DataOutputStream o, String n, String v) throws IOException {
        name(o, 8, n);
        o.writeUTF(v);
    }

    private static void uuid(DataOutputStream o, String n, UUID u) throws IOException {
        name(o, 11, n);
        o.writeInt(4);
        o.writeLong(u.getMostSignificantBits());
        o.writeLong(u.getLeastSignificantBits());
    }

    static byte[] level(String version, String brand, UUID owner, boolean modern, String... mods) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(raw);
        name(o, 10, "");
        if (mods.length > 0) {
            name(o, 10, "fml");
            name(o, 9, "LoadingModList");
            o.writeByte(10);
            o.writeInt(mods.length);
            for (String m : mods) {
                str(o, "ModId", m);
                o.writeByte(0);
            }
            o.writeByte(0);
        }
        name(o, 10, "Data");
        str(o, "LevelName", "Світ");
        if (version != null) {
            name(o, 10, "Version");
            str(o, "Name", version);
            o.writeByte(0);
        }
        if (brand != null) {
            name(o, 9, "ServerBrands");
            o.writeByte(8);
            o.writeInt(1);
            o.writeUTF(brand);
        }
        if (owner != null && modern) {
            uuid(o, "singleplayer_uuid", owner);
        } else if (owner != null) {
            name(o, 10, "Player");
            uuid(o, "UUID", owner);
            name(o, 5, "Health");
            o.writeFloat(20);
            o.writeByte(0);
        }
        o.writeByte(0);
        o.writeByte(0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(out)) {
            z.write(raw.toByteArray());
        }
        return out.toByteArray();
    }

    private static File put(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
        return f;
    }

    private static File tmp() throws IOException {
        return Files.createTempDirectory("gc-world").toFile();
    }

    private static File world(File saves, String n, byte[] level) throws IOException {
        File w = new File(saves, n);
        put(new File(w, "level.dat"), level);
        put(new File(w, "region/r.0.0.mca"), new byte[]{1, 2, 3});
        put(new File(w, "session.lock"), new byte[]{1});
        return w;
    }

    @Test
    public void readsLevel() throws Exception {
        File d = tmp();
        LevelDat l = LevelDat.read(put(new File(d, "a"), level("1.20.1", "forge", ANN, false, "minecraft", "forge", "create")));
        assertEquals("1.20.1", l.version);
        assertEquals("forge", l.loader);
        assertEquals("[create]", l.mods.toString());
        assertEquals(ANN, l.owner);
        l = LevelDat.read(put(new File(d, "b"), level("26.3", "fabric", ANN, true)));
        assertEquals("fabric", l.loader);
        assertEquals(ANN, l.owner);
        assertEquals("vanilla", LevelDat.read(put(new File(d, "c"), level("1.21.1", "vanilla", null, false))).loader);
        l = LevelDat.read(put(new File(d, "e"), level(null, null, null, false)));
        assertNull(l.version);
        assertNull(l.loader);
        for (byte[] bad : new byte[][]{new byte[64], {10, 0, 0, 0}, {}, Arrays.copyOf(level("1.20.1", "forge", ANN, false), 40)}) {
            try {
                LevelDat.read(put(new File(d, "bad"), bad));
                fail();
            } catch (IOException expected) {
                // так і має бути
            }
        }
    }

    /** Інший UUID у цій збірці: прогрес власника переходить до гравця, оригінал не змінюється. */
    @Test
    public void progressFollowsPlayer() throws Exception {
        for (boolean modern : new boolean[]{false, true}) {
            File d = tmp();
            String players = modern ? "players/data/" : "playerdata/";
            File w = world(new File(d, "from"), "Мій світ", level("1.20.1", "forge", ANN, modern));
            put(new File(w, players + ANN + ".dat"), new byte[]{7});
            put(new File(w, players + BOB + ".dat"), new byte[]{9});
            put(new File(w, "ftbquests/" + ANN + ".snbt"), new byte[]{8});
            byte[] before = Files.readAllBytes(new File(w, "level.dat").toPath());
            UUID me = UUID.fromString(OfflineUuid.standard("Gummer"));
            WorldImport.Found f = WorldImport.fromFolder(w).get(0);
            File to = WorldImport.importTo(f, new File(d, "build"), me, "Gummer");
            assertEquals("Мій світ", to.getName());
            assertArrayEquals(new byte[]{7}, Files.readAllBytes(new File(to, players + me + ".dat").toPath()));
            assertTrue(new File(to, "ftbquests/" + me + ".snbt").isFile());
            assertTrue(new File(to, players + BOB + ".dat").isFile());
            assertFalse(new File(to, players + ANN + ".dat").exists());
            assertFalse(new File(to, "session.lock").exists());
            assertEquals(me, LevelDat.read(new File(to, "level.dat")).owner);
            assertEquals("1.20.1", LevelDat.read(new File(to, "level.dat")).version);
            assertEquals(me.toString(), OfflineUuid.forBuild(new File(d, "build"), "Gummer"));
            // оригінал
            assertArrayEquals(before, Files.readAllBytes(new File(w, "level.dat").toPath()));
            assertTrue(new File(w, players + ANN + ".dat").isFile());
            // удруге: новий номер, без перезапису
            assertEquals("Мій світ 2", WorldImport.importTo(f, new File(d, "build"), me, "Gummer").getName());
        }
    }

    /** Збірка грає зі старим UUID лаунчера, а світ зі стандартним: інші світи збірки не втрачають гравця. */
    @Test
    public void doesNotFlipBuildUuid() throws Exception {
        File d = tmp();
        String std = OfflineUuid.standard("Gummer"), old = OfflineUuid.legacy("Gummer");
        File build = new File(d, "build");
        put(new File(build, "saves/Старий/playerdata/" + old + ".dat"), new byte[]{1});
        File w = world(new File(d, "from"), "W", level("1.20.1", "vanilla", UUID.fromString(std), false));
        put(new File(w, "playerdata/" + std + ".dat"), new byte[]{7});
        assertEquals(old, OfflineUuid.forBuild(build, "Gummer"));
        File to = WorldImport.importTo(WorldImport.fromFolder(w).get(0), build, UUID.fromString(old), "Gummer");
        assertTrue(new File(to, "playerdata/" + old + ".dat").isFile());
        assertEquals(old, OfflineUuid.forBuild(build, "Gummer"));
    }

    /** Світ сервера Paper: Незер і Енд окремими теками стають частиною світу; гравець за ніком. */
    @Test
    public void serverWorld() throws Exception {
        File d = tmp();
        byte[] l = level("1.20.1", "Paper", null, false);
        File w = world(d, "world", l);
        put(new File(d, "world_nether/level.dat"), l);
        put(new File(d, "world_nether/DIM-1/region/r.0.0.mca"), new byte[]{5});
        put(new File(d, "world_the_end/level.dat"), l);
        put(new File(d, "world_the_end/DIM1/region/r.0.0.mca"), new byte[]{6});
        put(new File(w, "playerdata/" + OfflineUuid.standard("Gummer") + ".dat"), new byte[]{7});
        List<WorldImport.Found> found = WorldImport.fromFolder(d);
        assertEquals(1, found.size());
        File to = WorldImport.importTo(found.get(0), new File(d, "b"), BOB, "Gummer");
        assertTrue(new File(to, "DIM-1/region/r.0.0.mca").isFile());
        assertTrue(new File(to, "DIM1/region/r.0.0.mca").isFile());
        assertTrue(new File(to, "playerdata/" + BOB + ".dat").isFile());
    }

    @Test
    public void zips() throws Exception {
        File d = tmp();
        for (String cs : new String[]{"UTF-8", "IBM866"}) {
            File zip = new File(d, cs + ".zip");
            try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip.toPath()), Charset.forName(cs))) {
                for (String n : new String[]{"бекап/Новий свiт/", "бекап/World/"}) {
                    z.putNextEntry(new ZipEntry(n + "level.dat"));
                    z.write(level("26.3", "fabric", ANN, true));
                    z.putNextEntry(new ZipEntry(n + "dimensions/minecraft/overworld/region/r.0.0.mca"));
                    z.write(1);
                }
            }
            List<WorldImport.Found> l = WorldImport.fromZip(zip);
            assertEquals(2, l.size());
            boolean named = false;
            for (WorldImport.Found f : l) {
                named |= f.title.equals("Новий свiт");
                File to = WorldImport.importTo(f, new File(d, "b" + cs), null, null);
                assertTrue(new File(to, "dimensions/minecraft/overworld/region/r.0.0.mca").isFile());
            }
            assertTrue(cs, named);
        }
    }

    @Test
    public void zipCannotEscape() throws Exception {
        File d = tmp(), zip = new File(d, "x.zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip.toPath()))) {
            z.putNextEntry(new ZipEntry("w/level.dat"));
            z.write(level("26.3", "fabric", null, true));
            z.putNextEntry(new ZipEntry("w/../../../evil.txt"));
            z.write(1);
        }
        try {
            WorldImport.importTo(WorldImport.fromZip(zip).get(0), new File(d, "b"), null, null);
            fail();
        } catch (IOException expected) {
            assertEquals(0, new File(d, "b/saves").list().length);
            assertFalse(new File(d, "evil.txt").exists());
        }
    }

    @Test
    public void refusesBedrockAndBroken() throws Exception {
        File d = tmp();
        File b = world(d, "bed", new byte[]{10, 0, 0, 0});
        put(new File(b, "db/CURRENT"), new byte[]{1});
        assertEquals("bedrock", WorldImport.fromFolder(b).get(0).problem);
        assertEquals("broken", WorldImport.fromFolder(world(d, "zeros", new byte[512])).get(0).problem);
    }

    @Test
    public void openWorld() throws Exception {
        File w = world(tmp(), "w", level("26.3", "vanilla", null, true));
        assertFalse(WorldImport.isOpen(w));
        try (RandomAccessFile r = new RandomAccessFile(new File(w, "session.lock"), "rw"); FileLock l = r.getChannel().lock()) {
            assertTrue(WorldImport.isOpen(w));
        }
        assertFalse(WorldImport.isOpen(w));
        assertEquals(1, Files.readAllBytes(new File(w, "session.lock").toPath()).length);
    }

    private static void chunk(ByteArrayOutputStream to, String... blocks) throws IOException {
        DataOutputStream o = new DataOutputStream(to);
        name(o, 10, "");
        name(o, 9, "palette");
        o.writeByte(10);
        o.writeInt(blocks.length);
        for (String b : blocks) {
            str(o, "Name", b);
            o.writeByte(0);
        }
        str(o, "note", "see https://example.com: it is not a mod");
        name(o, 7, "light"); // байти, схожі на рядок «33:33»
        o.writeInt(7);
        o.write(new byte[]{0, 5, '3', '3', ':', '3', '3'});
        name(o, 10, "Attributes");
        str(o, "Name", "pehkui:height");
        o.writeByte(0);
        o.writeByte(0);
    }

    /** Називаються лише моди, чий вміст є у світі, а не весь список модів з level.dat. */
    @Test
    public void missingContent() throws Exception {
        File d = tmp(), mods = new File(d, "mods");
        mods.mkdirs();
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(mods, "create.jar").toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write("modLoader=\"javafml\"\n[[mods]]\nmodId=\"create\"\nversion=\"1\"\n".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("assets/othername/lang/en_us.json"));
            z.write('{');
        }
        File w = world(d, "w", level("1.20.1", "forge", ANN, false, "create", "botania", "sodium"));
        ByteArrayOutputStream raw = new ByteArrayOutputStream(), packed = new ByteArrayOutputStream();
        chunk(raw, "minecraft:stone", "create:cogwheel", "botania:altar", "othername:block", "a-mod_with.all:" + new String(new char[30]).replace('\0', 'x'));
        try (java.util.zip.DeflaterOutputStream z = new java.util.zip.DeflaterOutputStream(packed)) {
            z.write(raw.toByteArray());
        }
        java.nio.ByteBuffer r = java.nio.ByteBuffer.allocate(12288);
        r.putInt(0, 2 << 8 | 1);
        r.position(8192);
        r.putInt(packed.size() + 1).put((byte) 2).put(packed.toByteArray());
        put(new File(w, "region/r.0.0.mca"), r.array());
        WorldImport.Missing m = WorldImport.missing(WorldImport.fromFolder(w).get(0), mods);
        assertTrue(m.sure);
        assertEquals(new java.util.HashSet<String>(Arrays.asList("botania", "a-mod_with.all")), new java.util.HashSet<String>(m.mods));
    }

    /** Перенесення: копія звірена, оригінал у кошику; копія інша чи світ відкрито: оригінал лишається. */
    @Test
    public void movesWorld() throws Exception {
        File d = Files.createTempDirectory("gwm").toFile();
        File w = new File(d, "from/W");
        Files.createDirectories(new File(w, "region").toPath());
        Files.write(new File(w, "level.dat").toPath(), level("26.3", "fabric", null, true));
        Files.write(new File(w, "region/r.0.0.mca").toPath(), new byte[]{1, 2, 3});
        Files.write(new File(w, "session.lock").toPath(), new byte[]{1});
        WorldImport.Found f = WorldImport.fromFolder(w).get(0);
        assertTrue(WorldImport.movable(f));
        File copy = WorldImport.importTo(f, new File(d, "a"), null, null);
        assertFalse(WorldImport.gone(f));
        assertTrue(Worlds.same(w, copy));
        Files.write(new File(copy, "region/r.0.0.mca").toPath(), new byte[]{1, 2, 4});
        assertFalse(Worlds.same(w, copy));
        Files.delete(new File(copy, "region/r.0.0.mca").toPath());
        assertFalse(Worlds.same(w, copy));
        try (java.nio.channels.FileChannel c = java.nio.channels.FileChannel.open(new File(w, "session.lock").toPath(), java.nio.file.StandardOpenOption.WRITE);
             java.nio.channels.FileLock l = c.lock()) {
            WorldImport.importTo(f, new File(d, "open"), null, null, true);
            assertFalse(WorldImport.gone(f));
        }
        File to = WorldImport.importTo(f, new File(d, "b"), null, null, true);
        assertTrue(new File(to, "region/r.0.0.mca").isFile());
        // Java 8 кошика не вміє: тоді оригінал має лишитись цілим
        if (System.getProperty("java.version").startsWith("1.8")) assertTrue(new File(w, "region/r.0.0.mca").isFile());
        else if (com.sun.jna.Platform.isWindows()) assertTrue(WorldImport.gone(f));
        new File(d, "s/world_nether").mkdirs();
        Files.createDirectories(new File(d, "s/world").toPath());
        Files.write(new File(d, "s/world/level.dat").toPath(), level("26.3", null, null, false));
        for (WorldImport.Found x : WorldImport.fromFolder(new File(d, "s/world"))) assertFalse(WorldImport.movable(x));
    }

    /**
     * 16.12.2026 (гаммер: SKlauncher, GummerVibe на Forge 1.16.5 і «latest release» 26.4 в одній .minecraft): профіль
     * «останній реліз» без версії знаходиться (26.4 з versions/), невикористаний «останній снапшот» ні; кожна збірка
     * бере лише свої світи, а ванільна не бере mods збірки з Forge.
     */
    @Test
    public void sharedDotMinecraft() throws IOException {
        File dot = tmp();
        Files.write(new File(dot, "launcher_profiles.json").toPath(), ("{\"profiles\":{"
                + "\"a\":{\"name\":\"\",\"type\":\"latest-release\",\"lastUsed\":\"2026-12-16T03:10:34+01:00\",\"created\":\"2026-09-07T21:00:02+02:00\"},"
                + "\"b\":{\"name\":\"\",\"type\":\"latest-snapshot\",\"lastUsed\":\"2026-09-07T21:00:02+02:00\",\"created\":\"2026-09-07T21:00:02+02:00\"},"
                + "\"c\":{\"name\":\"GummerVibe\",\"type\":\"custom\",\"lastVersionId\":\"1.16.5-forge-36.2.42\"}}}").getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(new File(dot, "versions/26.4").toPath());
        Files.write(new File(dot, "versions/26.4/26.4.json").toPath(),
                "{\"id\":\"26.4\",\"type\":\"release\",\"releaseTime\":\"2026-12-01T10:00:00+00:00\"}".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(new File(dot, "versions/1.16.5").toPath());
        Files.write(new File(dot, "versions/1.16.5/1.16.5.json").toPath(),
                "{\"id\":\"1.16.5\",\"type\":\"release\",\"releaseTime\":\"2021-01-14T16:05:32+00:00\"}".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(new File(dot, "versions/1.16.5-forge-36.2.42").toPath());
        Files.write(new File(dot, "versions/1.16.5-forge-36.2.42/1.16.5-forge-36.2.42.json").toPath(),
                "{\"id\":\"1.16.5-forge-36.2.42\",\"inheritsFrom\":\"1.16.5\",\"libraries\":[{\"name\":\"net.minecraftforge:forge:1.16.5-36.2.42\"}]}".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(new File(dot, "mods").toPath());
        Files.write(new File(dot, "mods/gummervibe.jar").toPath(), new byte[]{1});
        // 17.12.2026: теки модів і спільні скріншоти (з них фон збірки) не для ванільної збірки
        Files.createDirectories(new File(dot, "customnpcs").toPath());
        Files.createDirectories(new File(dot, "config").toPath());
        Files.createDirectories(new File(dot, "screenshots").toPath());
        Files.createDirectories(new File(dot, "resourcepacks").toPath());
        Files.write(new File(dot, "servers.dat").toPath(), new byte[]{1});
        for (String[] w : new String[][]{{"New World", "1.16.5"}, {"Новий світ", "26.4"}}) {
            Files.createDirectories(new File(dot, "saves/" + w[0]).toPath());
            Files.write(new File(dot, "saves/" + w[0] + "/level.dat").toPath(), level(w[1], null, null, false));
        }
        List<LauncherImport.Found> found = new java.util.ArrayList<LauncherImport.Found>();
        LauncherImport.scanDotMinecraft(dot, found);
        assertEquals(2, found.size());
        LauncherImport.Found latest = null, forge = null;
        for (LauncherImport.Found f : found) {
            if ("vanilla".equals(f.loader)) latest = f;
            else forge = f;
        }
        assertEquals("26.4", latest.mc);
        assertEquals("1.16.5", forge.mc);
        assertEquals("forge", forge.loader);
        assertEquals(1, WorldImport.ofBuild(latest).size());
        assertEquals("Новий світ", WorldImport.ofBuild(latest).get(0).title);
        assertEquals("New World", WorldImport.ofBuild(forge).get(0).title);
        StringBuilder van = new StringBuilder(), frg = new StringBuilder();
        for (File k : LauncherImport.sources(latest, true)) van.append(k.getName()).append(';');
        for (File k : LauncherImport.sources(forge, true)) frg.append(k.getName()).append(';');
        assertFalse(van.toString(), van.toString().contains("mods;") || van.toString().contains("New World;"));
        assertTrue(van.toString(), van.toString().contains("Новий світ;"));
        assertTrue(frg.toString(), frg.toString().contains("mods;") && frg.toString().contains("New World;") && !frg.toString().contains("Новий світ;"));
        assertFalse(van.toString(), van.toString().contains("customnpcs;") || van.toString().contains("config;") || van.toString().contains("screenshots;"));
        assertTrue(van.toString(), van.toString().contains("resourcepacks;") && van.toString().contains("servers.dat;"));
        assertTrue(frg.toString(), frg.toString().contains("customnpcs;") && frg.toString().contains("config;") && !frg.toString().contains("screenshots;"));

        // 16.12.2026: перенесено лише «Останній реліз»: позначка лише на ньому, хоч тека гри в обох та сама
        File inst = tmp();
        Files.write(new File(inst, "mrpack.json").toPath(), ("{\"name\":\"Мій реліз\",\"mc\":\"26.4\",\"loader\":\"vanilla\",\"importedPath\":"
                + com.fasterxml.jackson.databind.node.TextNode.valueOf(dot.getAbsolutePath()) + "}").getBytes(StandardCharsets.UTF_8));
        com.skcraft.launcher.Instance i = new com.skcraft.launcher.Instance();
        i.setName("mrpack-test");
        i.setTitle("Мій реліз");
        i.setDir(inst);
        LauncherImport.markImported(found, Arrays.asList(i));
        assertEquals("Мій реліз", latest.importedAs);
        assertNull(forge.importedAs);

        // 16.12.2026: відбиток для кешу розмірів однаковий, поки збірку не чіпали, і інший після гри (новий файл, світ)
        String s1 = LauncherImport.stamp(latest);
        assertEquals(s1, LauncherImport.stamp(latest));
        assertFalse(s1.equals(LauncherImport.stamp(forge)));
        Files.write(new File(dot, "options.txt").toPath(), new byte[]{1});
        String s2 = LauncherImport.stamp(latest);
        assertFalse(s1.equals(s2));
        Files.createDirectories(new File(dot, "saves/Третій").toPath());
        assertFalse(s2.equals(LauncherImport.stamp(latest)));
    }

    /** 16.12.2026: м'якше попередження лише в межах річної лінійки 26.x; 1.x і перескок між лінійками суворі. */
    @Test
    public void sameLine() {
        assertTrue(Worlds.sameLine("26.1", "26.4"));
        assertTrue(Worlds.sameLine("26.3", "26.3.1"));
        assertFalse(Worlds.sameLine("1.18.2", "26.3"));
        assertFalse(Worlds.sameLine("1.21.1", "1.21.11"));
        assertFalse(Worlds.sameLine("26.4", "27.1"));
        assertFalse(Worlds.sameLine(null, "26.1"));
    }
}
