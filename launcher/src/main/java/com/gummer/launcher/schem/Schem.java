/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 22.12.2026 (гаммер: «Хочу додати в спільноту схематики»): що лежить у файлі схематики. Чотири формати: Litematica
 * ({@code .litematic}), WorldEdit ({@code .schem} Sponge 1-3 і старий {@code .schematic}) та структурний блок і Create
 * ({@code .nbt}). Формат видно з вмісту, а не з назви.
 */
public final class Schem {

    public static final String LITEMATIC = "litematic", SPONGE = "schem", OLD = "schematic", STRUCTURE = "nbt";
    public static final List<String> FORMATS = Collections.unmodifiableList(Arrays.asList(LITEMATIC, SPONGE, OLD, STRUCTURE));
    /** Більший файл сервер не прийме (LH_SCHEM_MAX). */
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    /** Більший об'єм не розкладаємо на блоки: лише розміри. */
    private static final long MAX_VOLUME = 24_000_000L;

    public String format = "", name = "", author = "";
    public int w, h, l, blocks, dataVersion;
    /** Версія самого формату .litematic ({@code Version} у корені), 0: інший формат. Див. {@link SchemInstall#accepts}. */
    public int fileVersion;
    /** Блоки за кількістю, найчастіші перші, без повітря. */
    public final Map<String, Integer> materials = new LinkedHashMap<String, Integer>();
    /** Моди, чиї блоки є в схематиці (без minecraft). */
    public final Set<String> mods = new TreeSet<String>();
    /** Командні блоки: у творчому режимі після вставки вони можуть виконати команди автора. */
    public boolean commands;

    /** Стани блоків ({@code minecraft:oak_stairs[facing=east]}) і індекс для кожного місця {@code (y * l + z) * w + x}; 0: порожньо. */
    String[] palette = new String[0];
    short[] cells;

    private final List<String> states = new ArrayList<String>();
    private final Map<String, Integer> index = new HashMap<String, Integer>();

    private Schem() {
        states.add("minecraft:air");
        index.put("minecraft:air", 0);
    }

    public static boolean isFile(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String f : FORMATS) if (n.endsWith("." + f)) return true;
        return false;
    }

    public static Schem read(File f) throws IOException {
        try (InputStream in = Files.newInputStream(f.toPath())) {
            return read(in);
        }
    }

    public static Schem read(InputStream in) throws IOException {
        Schem s = new Schem();
        try {
            Map<String, Object> root = Nbt.read(in);
            if (root.get("Schematic") instanceof Map) s.sponge(Nbt.map(root.get("Schematic"))); // Sponge 3
            else if (root.get("Regions") instanceof Map) s.litematic(root);
            else if (root.get("Palette") instanceof Map && root.get("BlockData") instanceof byte[]) s.sponge(root);
            else if (root.get("Blocks") instanceof byte[]) s.old(root);
            else if (root.get("blocks") instanceof List && root.get("size") instanceof List) s.structure(root);
            else throw new IOException("not a schematic");
            s.count();
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("damaged schematic", e);
        } catch (OutOfMemoryError e) {
            throw new IOException("schematic is too big", e);
        }
        return s;
    }

    /** Чи є що показати на зображенні. */
    public boolean drawable() {
        return cells != null && blocks > 0;
    }

    private void size(int x, int y, int z) throws IOException {
        if (x <= 0 || y <= 0 || z <= 0 || x > 65535 || y > 65535 || z > 65535) throw new IOException("damaged schematic");
        w = x;
        h = y;
        l = z;
        if ((long) x * y * z <= MAX_VOLUME) cells = new short[x * y * z];
    }

    private int state(String s) {
        Integer i = index.get(s);
        if (i != null) return i;
        String b = block(s);
        int n = air(b) ? 0 : states.size();
        if (n > Short.MAX_VALUE) return 0;
        if (n > 0) states.add(s);
        index.put(s, n);
        return n;
    }

    /** Стан без властивостей. */
    static String block(String state) {
        int p = state.indexOf('[');
        return p < 0 ? state : state.substring(0, p);
    }

    private static boolean air(String b) {
        return b.isEmpty() || b.equals("minecraft:air") || b.equals("air") || b.equals("minecraft:cave_air") || b.equals("minecraft:void_air") || b.equals("minecraft:structure_void");
    }

    /** {@code {Name, Properties}} у запис з квадратними дужками. */
    private static String stateOf(Object o) {
        Map<String, Object> m = Nbt.map(o);
        String n = Nbt.str(m.get("Name"));
        Map<String, Object> p = Nbt.map(m.get("Properties"));
        if (p.isEmpty()) return n;
        StringBuilder b = new StringBuilder(n).append('[');
        for (Map.Entry<String, Object> e : new java.util.TreeMap<String, Object>(p).entrySet()) {
            if (b.charAt(b.length() - 1) != '[') b.append(',');
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.append(']').toString();
    }

    private void put(int x, int y, int z, int state) {
        if (state != 0 && x >= 0 && y >= 0 && z >= 0 && x < w && y < h && z < l) cells[(y * l + z) * w + x] = (short) state;
    }

    // ------------------------------------------------------------------ формати

    private void litematic(Map<String, Object> root) throws IOException {
        format = LITEMATIC;
        fileVersion = Nbt.num(root.get("Version"), 0);
        dataVersion = Nbt.num(root.get("MinecraftDataVersion"), 0);
        Map<String, Object> meta = Nbt.map(root.get("Metadata"));
        name = Nbt.str(meta.get("Name"));
        author = Nbt.str(meta.get("Author"));
        List<int[]> boxes = new ArrayList<int[]>();
        List<Map<String, Object>> regions = new ArrayList<Map<String, Object>>();
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (Object o : Nbt.map(root.get("Regions")).values()) {
            Map<String, Object> r = Nbt.map(o);
            int[] box = new int[6];
            String[] ax = {"x", "y", "z"};
            for (int i = 0; i < 3; i++) {
                int at = Nbt.num(Nbt.map(r.get("Position")).get(ax[i]), 0), len = Nbt.num(Nbt.map(r.get("Size")).get(ax[i]), 0);
                if (len == 0 || Math.abs((long) len) > 65535) throw new IOException("damaged schematic");
                box[i] = len < 0 ? at + len + 1 : at; // область, накреслена у від'ємний бік
                box[i + 3] = Math.abs(len);
                lo[i] = Math.min(lo[i], box[i]);
                hi[i] = Math.max(hi[i], box[i] + box[i + 3]);
            }
            boxes.add(box);
            regions.add(r);
        }
        if (regions.isEmpty()) throw new IOException("empty schematic");
        size(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]);
        blocks = Nbt.num(meta.get("TotalBlocks"), 0);
        for (int k = 0; k < regions.size(); k++) {
            Map<String, Object> r = regions.get(k);
            int[] b = boxes.get(k);
            List<Object> pal = Nbt.list(r.get("BlockStatePalette"));
            int[] map = new int[pal.size()];
            for (int i = 0; i < map.length; i++) map[i] = state(stateOf(pal.get(i)));
            if (cells == null || !(r.get("BlockStates") instanceof long[])) continue;
            long[] a = (long[]) r.get("BlockStates");
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, map.length - 1)));
            long mask = (1L << bits) - 1, total = (long) b[3] * b[4] * b[5];
            if (total * bits > a.length * 64L) throw new IOException("damaged schematic");
            long at = 0;
            for (int y = 0; y < b[4]; y++) for (int z = 0; z < b[5]; z++) for (int x = 0; x < b[3]; x++, at += bits) {
                int i = (int) (at >>> 6), off = (int) (at & 63);
                long v = a[i] >>> off;
                if (off + bits > 64) v |= a[i + 1] << 64 - off; // значення може перетинати межу двох long
                put(b[0] - lo[0] + x, b[1] - lo[1] + y, b[2] - lo[2] + z, map[(int) (v & mask)]);
            }
        }
    }

    private void sponge(Map<String, Object> root) throws IOException {
        format = SPONGE;
        dataVersion = Nbt.num(root.get("DataVersion"), 0);
        Map<String, Object> meta = Nbt.map(root.get("Metadata"));
        name = Nbt.str(meta.get("Name"));
        author = Nbt.str(meta.get("Author"));
        size(Nbt.num(root.get("Width"), 0) & 0xFFFF, Nbt.num(root.get("Height"), 0) & 0xFFFF, Nbt.num(root.get("Length"), 0) & 0xFFFF);
        Map<String, Object> v3 = Nbt.map(root.get("Blocks"));
        Map<String, Object> pal = Nbt.map(v3.isEmpty() ? root.get("Palette") : v3.get("Palette"));
        Object data = v3.isEmpty() ? root.get("BlockData") : v3.get("Data");
        Map<Integer, Integer> map = new HashMap<Integer, Integer>();
        for (Map.Entry<String, Object> e : pal.entrySet()) map.put(Nbt.num(e.getValue(), -1), state(e.getKey()));
        if (cells == null) return;
        if (!(data instanceof byte[])) throw new IOException("damaged schematic");
        byte[] d = (byte[]) data;
        for (int i = 0, at = 0; i < cells.length; i++) {
            int v = 0;
            for (int s = 0; ; s += 7) { // varint
                byte x = d[at++];
                v |= (x & 127) << s;
                if (x >= 0) break;
                if (s > 28) throw new IOException("damaged schematic");
            }
            Integer n = map.get(v);
            cells[i] = n == null ? 0 : n.shortValue();
        }
    }

    private void old(Map<String, Object> root) throws IOException {
        format = OLD;
        size(Nbt.num(root.get("Width"), 0) & 0xFFFF, Nbt.num(root.get("Height"), 0) & 0xFFFF, Nbt.num(root.get("Length"), 0) & 0xFFFF);
        byte[] b = (byte[]) root.get("Blocks");
        byte[] more = root.get("AddBlocks") instanceof byte[] ? (byte[]) root.get("AddBlocks") : null;
        Map<Integer, String> names = new HashMap<Integer, String>();
        for (Map.Entry<String, Object> e : Nbt.map(root.get("SchematicaMapping")).entrySet()) names.put(Nbt.num(e.getValue(), -1), e.getKey());
        if (cells == null) return;
        for (int i = 0; i < cells.length; i++) {
            int id = b[i] & 255;
            if (more != null && i >> 1 < more.length) id |= ((i & 1) == 0 ? more[i >> 1] & 15 : more[i >> 1] >> 4 & 15) << 8;
            if (id == 0) continue;
            String n = names.get(id);
            if (n == null && names.isEmpty()) n = OLD_IDS.get(id);
            cells[i] = (short) state(n == null ? "minecraft:stone" : n.indexOf(':') < 0 ? "minecraft:" + n : n);
        }
    }

    private void structure(Map<String, Object> root) throws IOException {
        format = STRUCTURE;
        dataVersion = Nbt.num(root.get("DataVersion"), 0);
        author = Nbt.str(root.get("author"));
        List<Object> s = Nbt.list(root.get("size"));
        size(Nbt.num(s.get(0), 0), Nbt.num(s.get(1), 0), Nbt.num(s.get(2), 0));
        List<Object> pal = Nbt.list(root.get("palette"));
        List<Object> many = Nbt.list(root.get("palettes")); // кілька варіантів тих самих блоків
        if (pal.isEmpty() && !many.isEmpty()) pal = Nbt.list(many.get(0));
        int[] map = new int[pal.size()];
        for (int i = 0; i < map.length; i++) map[i] = state(stateOf(pal.get(i)));
        if (cells == null) return;
        for (Object o : Nbt.list(root.get("blocks"))) {
            Map<String, Object> b = Nbt.map(o);
            List<Object> p = Nbt.list(b.get("pos"));
            int i = Nbt.num(b.get("state"), -1);
            if (p.size() == 3 && i >= 0 && i < map.length) put(Nbt.num(p.get(0), -1), Nbt.num(p.get(1), -1), Nbt.num(p.get(2), -1), map[i]);
        }
    }

    /** Кількість блоків, матеріали і моди. */
    private void count() {
        palette = states.toArray(new String[0]);
        int[] n = new int[palette.length];
        if (cells != null) {
            int all = 0;
            for (short c : cells) if (c != 0) {
                n[c]++;
                all++;
            }
            blocks = all;
        }
        final Map<String, Integer> sum = new HashMap<String, Integer>();
        for (int i = 1; i < palette.length; i++) {
            String b = block(palette[i]);
            if (cells == null || n[i] > 0) sum.merge(b, n[i], Integer::sum);
        }
        List<String> keys = new ArrayList<String>(sum.keySet());
        Collections.sort(keys, (a, b) -> sum.get(a).equals(sum.get(b)) ? a.compareTo(b) : sum.get(b) - sum.get(a));
        for (String k : keys) {
            if (cells != null) materials.put(k, sum.get(k));
            int c = k.indexOf(':');
            if (c > 0 && !k.startsWith("minecraft:")) mods.add(k.substring(0, c));
            if (k.contains("command_block")) commands = true;
        }
    }

    // ------------------------------------------------------------------ версія гри

    /** Перша версія гри з таким номером даних (level.dat, {@code world_version} у version.json гри). */
    private static final Object[][] VERSIONS = {{1343, "1.12.2"}, {1519, "1.13"}, {1631, "1.13.2"}, {1952, "1.14"}, {1976, "1.14.4"}, {2225, "1.15"}, {2230, "1.15.2"},
            {2566, "1.16"}, {2586, "1.16.5"}, {2724, "1.17"}, {2730, "1.17.1"}, {2860, "1.18"}, {2975, "1.18.2"}, {3105, "1.19"}, {3120, "1.19.2"}, {3218, "1.19.3"},
            {3337, "1.19.4"}, {3463, "1.20"}, {3465, "1.20.1"}, {3578, "1.20.2"}, {3698, "1.20.3"}, {3700, "1.20.4"}, {3837, "1.20.5"}, {3839, "1.20.6"}, {3953, "1.21"},
            {3955, "1.21.1"}, {4080, "1.21.2"}, {4082, "1.21.3"}, {4189, "1.21.4"}, {4325, "1.21.5"}, {4435, "1.21.6"}, {4438, "1.21.7"}, {4440, "1.21.8"}, {4554, "1.21.9"},
            {4556, "1.21.10"}, {4671, "1.21.11"}, {4790, "26.1.2"}, {4903, "26.2"}, {5023, "26.3"}, {5136, "26.4"}, {5141, "26.4.1"}};

    /** Версія гри, у якій схематику збережено, або порожньо (файл її не каже чи вона новіша за відомі). */
    public String gameVersion() {
        if (format.equals(OLD)) return "1.12.2";
        String v = "";
        for (Object[] x : VERSIONS) if (dataVersion >= (Integer) x[0]) v = (String) x[1];
        return dataVersion > 5141 ? "" : v;
    }

    private static final Map<Integer, String> OLD_IDS = new HashMap<Integer, String>();

    static {
        String t = "1 stone 2 grass_block 3 dirt 4 cobblestone 5 oak_planks 7 bedrock 8 water 9 water 10 lava 11 lava 12 sand 13 gravel 14 gold_ore 15 iron_ore 16 coal_ore 17 oak_log "
                + "18 oak_leaves 20 glass 22 lapis_block 24 sandstone 35 white_wool 41 gold_block 42 iron_block 43 smooth_stone 44 smooth_stone_slab 45 bricks 47 bookshelf 48 mossy_cobblestone "
                + "49 obsidian 50 torch 53 oak_stairs 54 chest 57 diamond_block 58 crafting_table 60 farmland 61 furnace 65 ladder 67 cobblestone_stairs 78 snow 79 ice 80 snow_block 82 clay "
                + "85 oak_fence 86 carved_pumpkin 87 netherrack 88 soul_sand 89 glowstone 95 white_stained_glass 96 oak_trapdoor 98 stone_bricks 101 iron_bars 102 glass_pane 103 melon "
                + "107 oak_fence_gate 108 brick_stairs 109 stone_brick_stairs 112 nether_bricks 114 nether_brick_stairs 121 end_stone 123 redstone_lamp 125 oak_planks 126 oak_slab 128 sandstone_stairs "
                + "133 emerald_block 134 spruce_stairs 135 birch_stairs 136 jungle_stairs 139 cobblestone_wall 152 redstone_block 155 quartz_block 156 quartz_stairs 159 white_terracotta "
                + "160 white_stained_glass_pane 161 acacia_leaves 162 acacia_log 163 acacia_stairs 164 dark_oak_stairs 168 prismarine 169 sea_lantern 170 hay_block 171 white_carpet 172 terracotta 173 coal_block 174 packed_ice";
        String[] p = t.split(" ");
        for (int i = 0; i + 1 < p.length; i += 2) OLD_IDS.put(Integer.parseInt(p[i]), "minecraft:" + p[i + 1]);
    }
}
