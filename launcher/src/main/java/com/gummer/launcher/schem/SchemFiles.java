/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 22.12.2026 (гаммер: «Гравець тисне "опублікувати схематику" і лаунчер шукає схематики у всіх збірках»): де лежать
 * схематики гравця. Litematica, Forgematica і Create тримають їх у {@code schematics}, WorldEdit у
 * {@code config/worldedit/schematics}, структурний блок у {@code generated} світу.
 */
public final class SchemFiles {

    /** Скільки файлів показувати щонайбільше: список лише для вибору, решту можна обрати з диска. */
    private static final int MAX = 400;
    private static final int DEPTH = 6;

    /** Схематика на диску; {@link #in} null: файл обрано не зі збірки. */
    public static final class Found {
        public final File file;
        public final Instance in;

        public Found(File file, Instance in) {
            this.file = file;
            this.in = in;
        }

        /** Назва файлу без розширення. */
        public String name() {
            String n = file.getName();
            int p = n.lastIndexOf('.');
            return p > 0 ? n.substring(0, p) : n;
        }
    }

    private SchemFiles() {
    }

    /** Усі схематики збірок, нові перші, без доданих зі «Спільноти» (вони чужі). Не в потоці інтерфейсу. */
    public static List<Found> all(Launcher l) {
        List<Found> out = new ArrayList<Found>();
        Set<File> seen = new HashSet<File>();
        List<Instance> from = new ArrayList<Instance>(l.getInstances().getInstances());
        for (Instance in : from) {
            if (!in.isLocal()) continue;
            Set<String> foreign = new HashSet<String>(added(in).values());
            for (File f : in(in.getContentDir())) if (!foreign.contains(f.getName()) && seen.add(f)) out.add(new Found(f, in));
        }
        final Map<File, Long> at = new java.util.HashMap<File, Long>();
        for (Found f : out) at.put(f.file, f.file.lastModified());
        Collections.sort(out, (a, b) -> Long.compare(at.get(b.file), at.get(a.file)));
        return out.size() > MAX ? new ArrayList<Found>(out.subList(0, MAX)) : out;
    }

    /** Схематики однієї теки гри. */
    static List<File> in(File game) {
        List<File> out = new ArrayList<File>();
        walk(new File(game, "schematics"), DEPTH, out);
        walk(new File(game, "config/worldedit/schematics"), DEPTH, out);
        File[] worlds = new File(game, "saves").listFiles(File::isDirectory);
        if (worlds != null) for (File w : worlds) {
            File[] spaces = new File(w, "generated").listFiles(File::isDirectory);
            if (spaces != null) for (File s : spaces) {
                walk(new File(s, "structures"), DEPTH, out);
                walk(new File(s, "structure"), DEPTH, out); // з 1.21
            }
        }
        return out;
    }

    private static void walk(File dir, int depth, List<File> out) {
        File[] fs = depth <= 0 ? null : dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (out.size() >= MAX * 4) return;
            if (f.isDirectory()) walk(f, depth - 1, out);
            else if (Schem.isFile(f.getName()) && f.length() > 20 && f.length() <= Schem.MAX_BYTES) out.add(f);
        }
    }

    // ------------------------------------------------------------------ додані зі «Спільноти»

    private static final String INDEX = "hub-schematics.json";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Номер публікації і назва файлу, які лаунчер додав у цю збірку. */
    public static synchronized Map<String, String> added(Instance in) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        File f = new File(in.getDir(), INDEX);
        if (!f.isFile()) return m;
        try {
            JsonNode n = JSON.readTree(f);
            for (java.util.Iterator<Map.Entry<String, JsonNode>> it = n.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                m.put(e.getKey(), e.getValue().asText(""));
            }
        } catch (IOException e) {
            // пошкоджений журнал: файли схематик на місці, просто без позначки
        }
        return m;
    }

    static synchronized void remember(Instance in, String pub, String file) throws IOException {
        ObjectNode n = JSON.createObjectNode();
        for (Map.Entry<String, String> e : added(in).entrySet()) n.put(e.getKey(), e.getValue());
        n.put(pub, file);
        JSON.writeValue(new File(in.getDir(), INDEX), n);
    }

    /** Збірки, у яких ця публікація є і файл на місці. */
    public static Map<String, Instance> where(Launcher l) {
        Map<String, Instance> m = new java.util.HashMap<String, Instance>();
        for (Instance in : new ArrayList<Instance>(l.getInstances().getInstances())) {
            if (!in.isLocal()) continue;
            for (Map.Entry<String, String> e : added(in).entrySet()) if (!m.containsKey(e.getKey()) && at(in, e.getValue()) != null) m.put(e.getKey(), in);
        }
        return m;
    }

    /** Чи додана публікація {@code pub} у цю збірку і файл на місці. */
    public static boolean has(Instance in, String pub) {
        String f = added(in).get(pub);
        return f != null && at(in, f) != null;
    }

    /** Файли схематик цієї збірки (теки модів, без структур у світах). */
    public static List<File> mine(Instance in) {
        List<File> out = new ArrayList<File>();
        walk(new File(in.getContentDir(), "schematics"), DEPTH, out);
        walk(new File(in.getContentDir(), "config/worldedit/schematics"), DEPTH, out);
        Collections.sort(out, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    /** Доданий файл у теці модів схематик, або null, якщо гравець його прибрав. */
    static File at(Instance in, String name) {
        File a = new File(in.getContentDir(), "schematics/" + name), b = new File(in.getContentDir(), "config/worldedit/schematics/" + name);
        return a.isFile() ? a : b.isFile() ? b : null;
    }

    // ------------------------------------------------------------------ зображення

    /**
     * Малюнок схематики текстурами гри, яка вже є на ПК, і модів збірки, чиї блоки в ній стоять. null: малювати нічого
     * чи жодної версії гри ще не встановлено.
     */
    public static BufferedImage picture(Launcher l, Schem s, Instance in) {
        List<File> jars = new ArrayList<File>();
        File game = jar(l, s, in);
        if (game == null) return null;
        jars.add(game);
        if (!s.mods.isEmpty() && in != null) {
            File[] mods = InstanceMods.peekModsDir(in).listFiles((d, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".jar"));
            if (mods != null) Collections.addAll(jars, mods);
        }
        try (SchemShot shot = new SchemShot(jars)) {
            return shot.draw(s);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null; // без малюнка: автор додасть свої скріншоти
        }
    }

    /** jar гри: версії схематики, версії збірки або найновішої, яка є. */
    private static File jar(Launcher l, Schem s, Instance in) {
        Set<String> want = new LinkedHashSet<String>();
        // до 1.13 текстури звались інакше, а назви блоків уже перекладено на сучасні
        if (!s.gameVersion().startsWith("1.12") && !s.gameVersion().isEmpty()) want.add(s.gameVersion());
        String mc = in == null ? null : ModrinthBrowse.gameVersionOf(in);
        if (mc != null && !mc.startsWith("1.12") && !mc.startsWith("1.7") && !mc.startsWith("1.8")) want.add(mc);
        for (String v : want) {
            File f = new File(l.getVersionsDir(), v + "/" + v + ".jar");
            if (f.isFile()) return f;
        }
        File best = null;
        File[] vs = l.getVersionsDir().listFiles(File::isDirectory);
        if (vs != null) for (File v : vs) {
            File f = new File(v, v.getName() + ".jar");
            if (!f.isFile() || !v.getName().matches("[0-9]+([.][0-9]+){1,2}") || v.getName().matches("1[.]([0-9]|1[0-2])([.].*)?")) continue;
            if (best == null || newer(v.getName(), best.getParentFile().getName())) best = f;
        }
        return best;
    }

    /**
     * Блоки схематики, яких немає у версії гри збірки ({@code oak_shelf} у 1.20.1): за переліком блоків у jar гри. Гри ще не
     * завантажено, версія до 1.13 чи схематика надто велика: порожньо, бо сказати нічого.
     */
    static Set<String> absent(Launcher l, Schem s, Instance in) {
        Set<String> out = new java.util.TreeSet<String>();
        String mc = ModrinthBrowse.gameVersionOf(in);
        if (l == null || mc == null || newer("1.13", mc)) return out;
        File jar = new File(l.getVersionsDir(), mc + "/" + mc + ".jar");
        if (!jar.isFile()) return out;
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
            if (z.getEntry("assets/minecraft/blockstates/stone.json") == null) return out;
            for (String b : s.materials.keySet()) {
                if (b.startsWith("minecraft:") && z.getEntry("assets/minecraft/blockstates/" + b.substring(10) + ".json") == null) out.add(b.substring(10));
            }
        } catch (IOException e) {
            return new java.util.TreeSet<String>();
        }
        return out;
    }

    public static boolean newer(String a, String b) {
        String[] x = a.split("[.]"), y = b.split("[.]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? number(x[i]) : 0, q = i < y.length ? number(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int number(String s) {
        return s.matches("[0-9]{1,9}") ? Integer.parseInt(s) : 0;
    }
}
