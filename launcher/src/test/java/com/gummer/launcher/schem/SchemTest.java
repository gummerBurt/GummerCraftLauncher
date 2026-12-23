package com.gummer.launcher.schem;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.junit.Assert.assertTrue;

/** 22.12.2026: читання схематик чотирьох форматів, пошук у теці гри і вибір мода. */
public class SchemTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private interface Reading {
        Schem get() throws IOException;
    }

    private static void refused(Reading r) {
        try {
            r.get();
        } catch (IOException e) {
            return;
        }
        fail("must not be read");
    }

    // ------------------------------------------------------------------ NBT для тестів

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static int type(Object o) {
        return o instanceof Byte ? 1 : o instanceof Short ? 2 : o instanceof Integer ? 3 : o instanceof byte[] ? 7 : o instanceof String ? 8 : o instanceof List ? 9 : o instanceof Map ? 10
                : o instanceof long[] ? 12 : -1;
    }

    private static void write(DataOutputStream d, Object o) throws IOException {
        if (o instanceof Byte) d.writeByte((Byte) o);
        else if (o instanceof Short) d.writeShort((Short) o);
        else if (o instanceof Integer) d.writeInt((Integer) o);
        else if (o instanceof String) d.writeUTF((String) o);
        else if (o instanceof byte[]) {
            d.writeInt(((byte[]) o).length);
            d.write((byte[]) o);
        } else if (o instanceof long[]) {
            d.writeInt(((long[]) o).length);
            for (long x : (long[]) o) d.writeLong(x);
        } else if (o instanceof List) {
            List<?> l = (List<?>) o;
            d.writeByte(l.isEmpty() ? 0 : type(l.get(0)));
            d.writeInt(l.size());
            for (Object x : l) write(d, x);
        } else {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                d.writeByte(type(e.getValue()));
                d.writeUTF((String) e.getKey());
                write(d, e.getValue());
            }
            d.writeByte(0);
        }
    }

    private static byte[] nbt(Map<String, Object> root, boolean gzip) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (DataOutputStream d = new DataOutputStream(gzip ? new GZIPOutputStream(b) : b)) {
            d.writeByte(10);
            d.writeUTF("");
            write(d, root);
        }
        return b.toByteArray();
    }

    private static Schem read(Map<String, Object> root) throws IOException {
        return Schem.read(new ByteArrayInputStream(nbt(root, true)));
    }

    private static String at(Schem s, int x, int y, int z) {
        return s.palette[s.cells[(y * s.l + z) * s.w + x]];
    }

    // ------------------------------------------------------------------ формати

    static Map<String, Object> litematic() {
        // 5 станів: 3 біти на блок, тож 24-й блок лежить на межі двох long. Область накреслено у від'ємний бік по x
        List<Object> pal = Arrays.<Object>asList(map("Name", "minecraft:air"), map("Name", "minecraft:stone"), map("Name", "minecraft:oak_stairs", "Properties", map("half", "bottom", "facing", "east")),
                map("Name", "create:cogwheel"), map("Name", "minecraft:command_block"));
        int[] v = new int[4 * 3 * 3];
        for (int i = 0; i < v.length; i++) v[i] = i % 5;
        long[] a = new long[(v.length * 3 + 63) / 64];
        for (int i = 0; i < v.length; i++) for (int b = 0; b < 3; b++) if ((v[i] >> b & 1) != 0) a[(i * 3 + b) >> 6] |= 1L << ((i * 3 + b) & 63);
        return map("MinecraftDataVersion", 3955, "Version", 7, "Metadata", map("Name", "Вежа", "Author", "gast", "TotalBlocks", 99),
                "Regions", map("main", map("Position", map("x", 2, "y", 0, "z", 0), "Size", map("x", -4, "y", 3, "z", 3), "BlockStatePalette", pal, "BlockStates", a)));
    }

    @Test
    public void litematicaRegionWithNegativeSizeAndSplitLongs() throws IOException {
        Schem s = read(litematic());
        assertEquals("litematic", s.format);
        assertEquals("Вежа", s.name);
        assertEquals("gast", s.author);
        assertEquals("4x3x3", s.w + "x" + s.h + "x" + s.l);
        assertEquals("1.21.1", s.gameVersion());
        assertEquals(28, s.blocks); // 36 місць, 8 з них повітря
        assertEquals("minecraft:stone", at(s, 1, 0, 0));
        assertEquals("minecraft:oak_stairs[facing=east,half=bottom]", at(s, 2, 0, 0));
        assertEquals("create:cogwheel", at(s, 23 % 4, 1, 23 / 4 - 3)); // блок 23, біти 69-71
        assertEquals("minecraft:stone", at(s, 21 % 4, 1, 21 / 4 - 3)); // блок 21, біти 63-65: на межі
        assertEquals(new HashSet<String>(Collections.singletonList("create")), new HashSet<String>(s.mods));
        assertTrue(s.commands);
    }

    @Test
    public void spongeVersionsTwoAndThree() throws IOException {
        Map<String, Object> pal = map("minecraft:air", 0, "minecraft:dirt", 1, "minecraft:glass", 200);
        byte[] data = {1, 0, (byte) 0xC8, 1, 1}; // 200 двома байтами
        Schem two = read(map("Version", 2, "DataVersion", 2586, "Width", (short) 2, "Height", (short) 2, "Length", (short) 1, "Palette", pal, "BlockData", data));
        Schem three = read(map("Schematic", map("Version", 3, "DataVersion", 3465, "Width", (short) 2, "Height", (short) 2, "Length", (short) 1, "Blocks", map("Palette", pal, "Data", data))));
        for (Schem s : Arrays.asList(two, three)) {
            assertEquals("schem", s.format);
            assertEquals(3, s.blocks);
            assertEquals("minecraft:glass", at(s, 0, 1, 0));
            assertFalse(s.commands);
        }
        assertEquals("1.16.5", two.gameVersion());
        assertEquals("1.20.1", three.gameVersion());
    }

    @Test
    public void oldSchematicAndStructureBlock() throws IOException {
        Schem s = read(map("Width", (short) 2, "Height", (short) 1, "Length", (short) 2, "Materials", "Alpha", "Blocks", new byte[]{1, 0, 5, (byte) 250}, "Data", new byte[4]));
        assertEquals("schematic", s.format);
        assertEquals("1.12.2", s.gameVersion());
        assertEquals("minecraft:oak_planks", at(s, 0, 0, 1));
        assertEquals(3, s.blocks);

        Schem n = read(map("DataVersion", 3955, "size", Arrays.<Object>asList(3, 2, 1), "palette", Arrays.<Object>asList(map("Name", "minecraft:stone"), map("Name", "minecraft:air")),
                "blocks", Arrays.<Object>asList(map("pos", Arrays.<Object>asList(2, 1, 0), "state", 0), map("pos", Arrays.<Object>asList(0, 0, 0), "state", 1), map("pos", Arrays.<Object>asList(9, 9, 9), "state", 0))));
        assertEquals("nbt", n.format);
        assertEquals(1, n.blocks); // за межами розміру не рахується
        assertEquals("minecraft:stone", at(n, 2, 1, 0));
    }

    @Test
    public void uncompressedIsReadAndRubbishIsRefused() throws IOException {
        assertEquals("litematic", Schem.read(new ByteArrayInputStream(nbt(litematic(), false))).format);
        refused(() -> Schem.read(new ByteArrayInputStream("hello, not a schematic".getBytes("UTF-8"))));
        refused(() -> read(map("Data", map("LevelName", "world")))); // level.dat
        byte[] whole = nbt(litematic(), true);
        refused(() -> Schem.read(new ByteArrayInputStream(whole, 0, whole.length / 2)));
        // довжина масиву більша за файл: без спроби виділити гігабайти
        refused(() -> Schem.read(new ByteArrayInputStream(new byte[]{10, 0, 0, 12, 0, 1, 'a', 0x7f, (byte) 0xff, (byte) 0xff, (byte) 0xff})));
        // даних менше, ніж обіцяє розмір
        refused(() -> read(map("Width", (short) 9, "Height", (short) 9, "Length", (short) 9, "Palette", map("minecraft:dirt", 0), "BlockData", new byte[3])));
    }

    // ------------------------------------------------------------------ пошук і мод

    @Test
    public void findsSchematicsWhereModsKeepThem() throws IOException {
        File game = temp.getRoot();
        for (String p : new String[]{"schematics/tower.litematic", "schematics/me/house.nbt", "config/worldedit/schematics/a.schem", "saves/w/generated/minecraft/structures/b.nbt",
                "saves/w/generated/mine/structure/c.nbt", "saves/w/data/map.nbt", "schematics/readme.txt"}) {
            File f = new File(game, p);
            f.getParentFile().mkdirs();
            Files.write(f.toPath(), new byte[64]);
        }
        List<String> names = new java.util.ArrayList<String>();
        for (File f : SchemFiles.in(game)) names.add(f.getName());
        Collections.sort(names);
        assertEquals(Arrays.asList("a.schem", "b.nbt", "c.nbt", "house.nbt", "tower.litematic"), names);
    }

    @Test
    public void picksTheModForTheFormat() {
        HashSet<String> create = new HashSet<String>(Arrays.asList("create", "worldedit"));
        assertEquals("create", SchemInstall.present(create, "nbt"));
        assertEquals("worldedit", SchemInstall.present(create, "schem"));
        assertNull(SchemInstall.present(create, "litematic"));
        assertEquals("litematica", SchemInstall.present(new HashSet<String>(Arrays.asList("litematica", "create")), "nbt"));
        assertNull(SchemInstall.present(new HashSet<String>(Collections.singletonList("litematica-printer")), "litematic"));
        assertEquals(Collections.singletonList("litematica"), SchemInstall.candidates(new String[]{"quilt", "fabric"}));
        assertEquals(Arrays.asList("forgematica", "litematica"), SchemInstall.candidates(new String[]{"forge"}));
        assertTrue(SchemInstall.candidates(null).isEmpty());
    }

    @Test
    public void newFileIsPreparedForAnOlderGame() throws IOException {
        assertEquals("4 5 5 6 6 7 7 7", SchemInstall.accepts("1.12.2") + " " + SchemInstall.accepts("1.16.5") + " " + SchemInstall.accepts("1.17.1") + " " + SchemInstall.accepts("1.18.2")
                + " " + SchemInstall.accepts("1.20.4") + " " + SchemInstall.accepts("1.20.6") + " " + SchemInstall.accepts("1.21.11") + " " + SchemInstall.accepts("26.4"));
        File from = File.createTempFile("schem", ".litematic"), to = File.createTempFile("schem", ".litematic");
        try {
            java.nio.file.Files.write(from.toPath(), nbt(litematic(), true));
            assertTrue(SchemInstall.adapt(from, to, 6));
            Schem a = Schem.read(from), b = Schem.read(to);
            assertEquals(7, a.fileVersion);
            assertEquals(6, b.fileVersion);
            assertEquals(a.materials, b.materials);
            assertEquals(a.dataVersion, b.dataVersion);
            assertEquals(Arrays.toString(a.cells), Arrays.toString(b.cells));
            assertFalse(SchemInstall.adapt(from, to, 7)); // і так підходить
            assertFalse(SchemInstall.adapt(from, to, 4)); // 1.12.2: блоки звались інакше
        } finally {
            from.delete();
            to.delete();
        }
    }

    @Test
    public void fileNameFromTitle() {
        assertEquals("Замок (2) великий", SchemInstall.safe("Замок (2): \"великий\"?"));
        assertEquals("schematic con", SchemInstall.safe("con"));
        assertFalse(SchemInstall.safe("../../x").contains("."));
        assertTrue(SchemInstall.safe("***").startsWith("schematic"));
        assertTrue(SchemFiles.newer("26.2", "1.21.11"));
        assertFalse(SchemFiles.newer("1.20.1", "1.20.1"));
    }
}
