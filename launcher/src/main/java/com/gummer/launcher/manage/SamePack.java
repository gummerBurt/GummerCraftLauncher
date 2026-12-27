/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.account.BuildId;
import com.gummer.launcher.modrinth.MrpackExport;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 27.12.2026 (відгук у TikTok: «модпаки збірки заново вантажиться, навіть якщо вже скачалася, іноді такого немає»): чи є в
 * гравця збірка, з якою він зайде у світ друга, за самими модами з файлу друга, а не за номером збірки ({@link BuildId}).
 *
 * <p>Номер і точний набір файлів збігаються не завжди: той самий модпак кожен поставив сам з Modrinth; лаунчер додав
 * одному з друзів мод для гри з другом, мінімапу чи обов'язкову бібліотеку; гравець додав собі Sodium. Такі відмінності
 * входу у світ не заважають, тож друга копія на пів гігабайта не потрібна.</p>
 *
 * <p>Збірка підходить: та сама версія гри й завантажувач, а кожен мод, якого немає в одного з двох, працює лише в грі
 * самого гравця (Modrinth, {@code environment} у файлі мода) або його додає сам лаунчер ({@link ModSets}, гра з другом,
 * голосовий чат). Невідомий мод рахується важливим: краще завантажити ще раз, ніж не зайти.</p>
 */
public final class SamePack {

    private static final Logger log = Logger.getLogger(SamePack.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();

    private SamePack() {
    }

    /** Що Modrinth каже про файли: sha1 -> {сторона чи порожньо, slug}. У тестах підміняється. */
    interface Facts {
        Map<String, String[]> of(Collection<String> sha1);
    }

    static Facts facts = ModSides::facts;

    /** Моди файлу збірки: sha1 -> розмір (0: невідомий). */
    static final class Theirs {
        String mc = "", loader = "";
        final Map<String, Long> mods = new LinkedHashMap<String, Long>();
    }

    /**
     * Моя збірка, з якою можна зайти до того, хто надіслав {@code pack}, або null. Читає файли модів і питає Modrinth: не
     * з потоку вікна.
     */
    public static Instance find(File pack, Iterable<Instance> all) {
        try {
            Theirs t = read(pack);
            for (Instance in : all) {
                if (!in.isLocal() || !in.isInstalled() || !t.mc.equals(ModrinthBrowse.gameVersionOf(in)) || !t.loader.equals(loaderOf(in))) continue;
                Map<String, File> mine = mine(InstanceMods.peekModsDir(in), t);
                if (mine != null && fits(t.mods.keySet(), mine)) {
                    log.info("Same mods as in " + pack.getName() + ": " + in.getName());
                    return in;
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Could not compare " + pack.getName() + " with the installed builds: " + e);
        }
        return null;
    }

    /** Завантажувач, як його називає запрошення: fabric, quilt, forge, neoforge або порожньо. */
    public static String loaderOf(Instance in) {
        String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
        return l == null || l.length == 0 || l[0] == null || "vanilla".equals(l[0]) ? "" : l[0];
    }

    static Theirs read(File pack) throws IOException {
        Theirs t = new Theirs();
        try (ZipFile zip = WorldImport.open(pack)) {
            ZipEntry ie = zip.getEntry("modrinth.index.json");
            if (ie == null) throw new IOException("no index");
            JsonNode index = json(zip, ie), deps = index.path("dependencies");
            t.mc = deps.path("minecraft").asText("");
            for (String l : new String[]{"fabric-loader", "quilt-loader", "forge", "neoforge"}) if (deps.has(l)) t.loader = l.replace("-loader", "");
            for (JsonNode f : index.path("files")) {
                if ("unsupported".equals(f.path("env").path("client").asText("")) || !mod(f.path("path").asText(""))) continue;
                add(t, f.path("hashes").path("sha1").asText(""), f.path("fileSize").asLong(0));
            }
            ZipEntry ce = zip.getEntry(MrpackExport.CF_FILE);
            if (ce != null) {
                for (JsonNode f : json(zip, ce).path("files")) if (mod(f.path("path").asText(""))) add(t, f.path("sha1").asText(""), 0);
            }
            for (Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                for (String root : new String[]{"overrides/", "client-overrides/"}) {
                    if (e.isDirectory() || !n.startsWith(root) || !mod(n.substring(root.length()))) continue;
                    try (InputStream i = zip.getInputStream(e)) {
                        add(t, sha1(i), e.getSize());
                    }
                }
            }
        }
        return t;
    }

    private static JsonNode json(ZipFile zip, ZipEntry e) throws IOException {
        try (InputStream i = zip.getInputStream(e)) {
            return MAPPER.readTree(i);
        }
    }

    private static void add(Theirs t, String sha1, long size) throws IOException {
        String h = sha1.toLowerCase(Locale.ROOT);
        if (!h.matches("[0-9a-f]{40}")) throw new IOException("a mod without sha1");
        t.mods.put(h, Math.max(0, size));
    }

    /** Увімкнений мод просто в теці mods. */
    private static boolean mod(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.startsWith("mods/") && p.indexOf('/', 5) < 0 && (p.endsWith(".jar") || p.endsWith(".zip") || p.endsWith(".litemod"));
    }

    /**
     * Мої увімкнені моди: sha1 -> файл, або null, якщо збірка явно інша. Спершу лише розміри: хеш сотень файлів кожної
     * збірки з тією самою версією гри був би хвилинами читання диска.
     */
    static Map<String, File> mine(File mods, Theirs t) throws IOException {
        List<File> files = InstanceMods.enabledFiles(mods);
        Set<Long> sizes = new HashSet<Long>();
        for (File f : files) sizes.add(f.length());
        int known = 0, have = 0;
        for (long s : t.mods.values()) {
            if (s == 0) continue;
            known++;
            if (sizes.contains(s)) have++;
        }
        if (have * 10 < known * 7 || files.size() * 7 > t.mods.size() * 10 + 70) return null;
        Map<String, File> out = new LinkedHashMap<String, File>();
        for (File f : files) out.put(ModSides.sha1Cached(f), f);
        return out;
    }

    /** Різниця між модами друга і моїми входу у світ не заважає. */
    static boolean fits(Set<String> theirs, Map<String, File> mine) {
        Set<String> differ = new HashSet<String>(theirs);
        differ.removeAll(mine.keySet());
        for (String h : mine.keySet()) if (!theirs.contains(h)) differ.add(h);
        if (differ.isEmpty()) return true;
        if (differ.size() > 60) return false;
        Map<String, String[]> known = facts.of(differ);
        Set<String> own = null;
        for (String h : differ) {
            String[] k = known.get(h);
            if (k != null && (ModSides.Side.CLIENT.name().equals(k[0]) || ModSides.Side.CLIENT_PLUS.name().equals(k[0]))) continue;
            if (own == null) own = launcherMods();
            if (k != null && own.contains(k[1].toLowerCase(Locale.ROOT))) continue;
            File f = mine.get(h);
            if (f == null) return false;
            ModInfo m = ModInfo.of(f);
            if (ModSides.ofEnvironment(m.environment) == ModSides.Side.CLIENT) continue;
            boolean ours = false;
            for (String id : m.provides) ours |= own.contains(id.toLowerCase(Locale.ROOT));
            if (!ours) return false;
        }
        return true;
    }

    /** Моди, які ставить сам лаунчер (набори, гра з другом, голос): їхні id і slug. Без них і з ними у світ пускає. */
    private static Set<String> launcherMods() {
        Set<String> out = new HashSet<String>(ModSets.ids());
        out.addAll(FriendPlay.ids());
        return out;
    }

    static String sha1(InputStream in) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) != -1; ) md.update(buf, 0, n);
            StringBuilder b = new StringBuilder();
            for (byte x : md.digest()) b.append(String.format("%02x", x & 0xff));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    // ------------------------------------------------------------------ файли, які вже є на диску

    /**
     * Моди, ресурспаки і шейдери всіх збірок гравця за розміром: той самий файл (sha1 збігся) береться звідси, а не
     * качається. Один перелік на встановлення збірки.
     */
    public static final class OnDisk {
        private final Map<Long, List<File>> bySize = new HashMap<Long, List<File>>();

        public OnDisk(File instances) {
            File[] dirs = instances == null ? null : instances.listFiles();
            if (dirs == null) return;
            for (File d : dirs) {
                for (String kind : new String[]{"mods", "resourcepacks", "shaderpacks"}) {
                    File[] files = InstanceMods.listSnapped(new File(new File(d, "minecraft"), kind));
                    if (files == null) continue;
                    for (File f : files) {
                        if (f.length() <= 0) continue;
                        List<File> l = bySize.get(f.length());
                        if (l == null) bySize.put(f.length(), l = new ArrayList<File>(1));
                        l.add(f);
                    }
                }
            }
        }

        /** Вміст файлу з цим розміром і sha1 або null. */
        public byte[] get(long size, String sha1) {
            if (size <= 0 || sha1 == null || !sha1.matches("[0-9A-Fa-f]{40}")) return null;
            List<File> l = bySize.get(size);
            if (l == null) return null;
            for (File f : l) {
                try {
                    String was = ModSides.sha1IfKnown(f);
                    if (was != null && !was.equalsIgnoreCase(sha1)) continue;
                    byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
                    if (sha1.equalsIgnoreCase(sha1(new java.io.ByteArrayInputStream(data)))) return data;
                } catch (IOException e) {
                    // зайнятий чи зниклий файл: наступний або завантаження
                }
            }
            return null;
        }
    }
}
