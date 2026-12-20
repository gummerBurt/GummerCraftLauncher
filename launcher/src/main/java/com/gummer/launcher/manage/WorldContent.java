/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.google.common.io.ByteStreams;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 15.12.2026 (тест 1.46): чиї блоки, предмети та істоти справді є у світі. Список модів у {@code level.dat} для цього не
 * годиться: там усі моди збірки, і клієнтські теж (зі світу NeoForge 1.21.1 вийшло 25 назв, а вміст додавав один), а Fabric
 * його не пише зовсім. Тут читаються самі дані: level.dat, дані гравців і чанки.
 * Великий світ читається частково (до {@link #LIMIT_MS}), тоді {@link #complete} false.
 */
final class WorldContent {

    private static final long LIMIT_MS = 4000;
    private static final int MAX_FILE = 64 * 1024 * 1024;
    /** Не моди: гра, модлоадери, спільні теги. */
    private static final Set<String> NOT_MODS = new HashSet<String>(Arrays.asList("minecraft", "forge", "neoforge", "fabric", "quilt", "c", "brigadier", "realms"));

    /** Простори назв (id мода) і скільки разів трапились. */
    final TreeMap<String, Integer> names = new TreeMap<String, Integer>();
    /** Світ прочитано весь. */
    boolean complete = true;
    private final long until = System.currentTimeMillis() + LIMIT_MS;

    static WorldContent of(WorldImport.Found f) throws IOException {
        WorldContent w = new WorldContent();
        // до 1.13 блоки в чанках записано числами, без назв: видно лише предмети
        if (f.mc() == null || f.mc().startsWith("1.") && Worlds.compareGame(f.mc(), "1.13") < 0) w.complete = false;
        if (f.dir != null) {
            List<File> files = new ArrayList<File>();
            collect(f.dir, "", files, 0);
            // спершу малі дані гравців і level.dat, тоді чанки
            files.sort((a, b) -> Boolean.compare(a.getName().endsWith(".mca"), b.getName().endsWith(".mca")));
            for (File x : files) {
                if (w.late()) break;
                if (x.length() <= MAX_FILE) w.file(x.getName(), Files.readAllBytes(x.toPath()));
            }
            return w;
        }
        try (ZipFile z = WorldImport.open(f.zip)) {
            List<ZipEntry> files = new ArrayList<ZipEntry>();
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                String n = WorldImport.norm(e.getName());
                if (!e.isDirectory() && n.startsWith(f.root) && wanted(n.substring(f.root.length()))) files.add(e);
            }
            files.sort((a, b) -> Boolean.compare(a.getName().endsWith(".mca"), b.getName().endsWith(".mca")));
            for (ZipEntry e : files) {
                if (w.late()) break;
                if (e.getSize() > MAX_FILE) continue;
                try (InputStream in = z.getInputStream(e)) {
                    w.file(e.getName(), ByteStreams.toByteArray(in));
                }
            }
        }
        return w;
    }

    private static void collect(File d, String path, List<File> out, int depth) {
        File[] kids = depth > 6 ? null : d.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) collect(k, path + k.getName() + "/", out, depth + 1);
            else if (wanted(path + k.getName())) out.add(k);
        }
    }

    /** level.dat, дані гравців (старі й з 26.1), чанки та істоти. */
    private static boolean wanted(String path) {
        String p = "/" + path;
        return p.equals("/level.dat") || p.endsWith(".dat") && (p.contains("/playerdata/") || p.contains("/players/data/"))
                || p.endsWith(".mca") && (p.contains("/region/") || p.contains("/entities/"));
    }

    private boolean late() {
        if (System.currentTimeMillis() < until) return false;
        complete = false;
        return true;
    }

    private void file(String name, byte[] b) {
        if (!name.endsWith(".mca")) {
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(b))) {
                scan(ByteStreams.toByteArray(in));
            } catch (IOException e) {
                complete = false;
            }
            return;
        }
        ByteBuffer h = ByteBuffer.wrap(b);
        for (int i = 0; i < 1024 && b.length >= 8192; i++) {
            if (late()) return;
            int at = (h.getInt(i * 4) >>> 8) * 4096;
            if (at < 8192 || at + 5 > b.length) continue;
            int len = h.getInt(at) - 1, type = b[at + 4];
            if (len <= 0 || len > b.length - at - 5) continue;
            try {
                InputStream raw = new ByteArrayInputStream(b, at + 5, len);
                InputStream in = type == 1 ? new GZIPInputStream(raw) : type == 2 ? new InflaterInputStream(raw) : type == 3 ? raw : null;
                if (in == null) complete = false; // LZ4 чи чанк окремим файлом
                else scan(ByteStreams.toByteArray(in));
            } catch (IOException e) {
                complete = false;
            }
        }
    }

    /** Назви блоків ({@code Name} палітри) та {@code id} предметів, істот і механізмів. */
    void scan(byte[] b) throws IOException {
        try {
            ByteBuffer n = ByteBuffer.wrap(b);
            if (n.get() != 10) throw new IOException("no root");
            skip(n, n.getShort() & 0xffff);
            value(n, 10, "", 0);
        } catch (java.nio.BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException("damaged NBT", e);
        }
    }

    private void value(ByteBuffer b, int type, String name, int depth) throws IOException {
        if (depth > 512) throw new IOException("too deep");
        switch (type) {
            case 1:
                skip(b, 1);
                return;
            case 2:
                skip(b, 2);
                return;
            case 3:
            case 5:
                skip(b, 4);
                return;
            case 4:
            case 6:
                skip(b, 8);
                return;
            case 7:
                skip(b, b.getInt());
                return;
            case 8: {
                int len = b.getShort() & 0xffff;
                if (name.equals("id") || name.equals("Name")) id(text(b, len));
                else skip(b, len);
                return;
            }
            case 9: {
                int t = b.get(), n = b.getInt();
                if (n > 0 && t == 0) throw new IOException("bad list");
                for (int i = 0; i < n; i++) value(b, t, "", depth + 1);
                return;
            }
            case 10:
                for (int t; (t = b.get()) != 0; ) {
                    String k = text(b, b.getShort() & 0xffff);
                    // характеристики істот теж мають id і Name, але світ без них нічого не втрачає; fml: список модів
                    boolean no = k.equalsIgnoreCase("attributes") || depth == 0 && k.equalsIgnoreCase("fml");
                    if (no) quiet++;
                    value(b, t, k, depth + 1);
                    if (no) quiet--;
                }
                return;
            case 11:
                skip(b, 4L * b.getInt());
                return;
            case 12:
                skip(b, 8L * b.getInt());
                return;
            default:
                throw new IOException("unknown tag " + type);
        }
    }

    private int quiet;

    private void id(String v) {
        int c = v.indexOf(':');
        if (quiet > 0 || c <= 0 || !v.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return;
        String ns = v.substring(0, c);
        if (!NOT_MODS.contains(ns) && !ns.startsWith("fabric-") && !ns.startsWith("fabric_")) names.merge(ns, 1, Integer::sum);
    }

    private static String text(ByteBuffer b, int len) {
        byte[] s = new byte[Math.min(len, b.remaining())];
        b.get(s);
        return new String(s, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void skip(ByteBuffer b, long n) throws IOException {
        if (n < 0 || n > b.remaining()) throw new IOException("bad length");
        b.position(b.position() + (int) n);
    }

    /** Чиїх блоків, предметів чи істот бракуватиме в збірці з увімкненими модами {@code modsDir}; від найчастішого. */
    List<String> missing(File modsDir) {
        Set<String> left = new HashSet<String>(names.keySet());
        File[] jars = modsDir == null ? null : modsDir.listFiles();
        if (jars != null) {
            for (File j : jars) {
                if (left.isEmpty()) break;
                if (!j.isFile() || !j.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
                left.removeAll(ModInfo.of(j).provides);
                // простір назв буває не такий, як id мода: тоді його видно з тек assets і data
                try (ZipFile z = new ZipFile(j)) {
                    for (Enumeration<? extends ZipEntry> en = z.entries(); !left.isEmpty() && en.hasMoreElements(); ) {
                        String[] p = en.nextElement().getName().split("/", 3);
                        if (p.length == 3 && (p[0].equals("assets") || p[0].equals("data"))) left.remove(p[1]);
                    }
                } catch (IOException ignored) {
                    // битий jar: його видно в «Моїх модах»
                }
            }
        }
        List<String> out = new ArrayList<String>(left);
        out.sort((a, b) -> names.get(b) - names.get(a));
        return out;
    }
}
