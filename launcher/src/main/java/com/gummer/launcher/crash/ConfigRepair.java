/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.hash.Hashing;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 29.11.2026 (тікети #164-#166, власник: «щоб лаунчер або міг виправляти такі проблеми, або хоча б правильно визначати»):
 * файли налаштувань модів, які лишились порожніми чи забитими нулями. Так буває, коли диск заповнений (у #164 вільно було
 * 99 МБ) або комп'ютер вимкнувся під час збереження. Мод читає такий файл як «нічого» і гра падає на старті
 * (WTHIT 14: {@code NullPointerException ... "config" is null} у {@code PluginConfig.reload}), а розбір вильоту бачив
 * «причину визначити не вдалося».
 *
 * <p>Перед кожним запуском ({@link #beforeLaunch}) і у вікні вильоту ({@link #repair}): файл, що є в маніфесті збірки
 * GummerCraft ({@code manifest.json} поруч зі збіркою), докачується заново з тим самим sha1 (налаштування модпака
 * повертаються); інший переїжджає в {@code .gummer/broken-config} збірки (не видаляється), і мод створить новий з
 * налаштуваннями за замовчуванням. Лише формати, де порожній файл ніколи не правильний (JSON, TOML, YAML, SNBT).
 */
public final class ConfigRepair {

    private static final Logger log = Logger.getLogger(ConfigRepair.class.getName());

    /** Розширення конфігів, для яких порожній файл означає пошкоджений. */
    private static final Set<String> EXT = new HashSet<String>(Arrays.asList("json", "json5", "jsonc", "toml", "yml", "yaml", "snbt"));
    /** Файл, більший за це, не вважається «порожнім», навіть якщо там лише пробіли і нулі (щоб не читати великі). */
    private static final int SMALL = 64 * 1024;
    private static final int MAX_DEPTH = 6;
    private static final int MAX_FILES = 20000;

    /** Що зроблено з одним файлом. */
    public static final class Fix {
        /** Шлях від теки гри, з прямими слешами: {@code config/waila/waila_plugins.json5}. */
        public final String path;
        /** true: докачано з модпака; false: перенесено в резерв (мод створить новий). */
        public final boolean restored;

        Fix(String path, boolean restored) {
            this.path = path;
            this.restored = restored;
        }

        public String name() {
            return path.substring(path.lastIndexOf('/') + 1);
        }
    }

    private ConfigRepair() {
    }

    /** Перед запуском: полагодити все, що знайдено. Ніколи не кидає (не має заважати запуску). */
    public static List<Fix> beforeLaunch(Instance instance) {
        try {
            List<Fix> fixes = repair(instance);
            for (Fix f : fixes) {
                log.info("Empty config " + f.path + (f.restored ? " restored from the modpack" : " moved to .gummer/broken-config"));
            }
            return fixes;
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Empty config check failed", e);
            return Collections.emptyList();
        }
    }

    /** Порожні конфіги збірки (шляхи від теки гри), без змін. */
    public static List<String> find(Instance instance) {
        File root = instance.getContentDir();
        List<String> out = new ArrayList<String>();
        int[] seen = {0};
        scan(root, new File(root, "config"), 0, seen, out);
        if (out.isEmpty()) return out;
        // 05.12.2026 (тікет #236, Biomes O' Plenty у BMC6): лаунчер уже прибирав цей файл, а мод знову створив його
        // порожнім. Отже, порожній це його нормальний стан, а не пошкодження: не називати причиною вильоту і не прибирати
        // перед кожним запуском (гравець ходив по колу: «Полагодити», той самий виліт, знову той самий конфіг)
        Set<String> moved = movedBefore(root);
        if (moved.isEmpty()) return out;
        List<String> kept = new ArrayList<String>();
        for (String path : out) {
            String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            if (!moved.contains(path.toLowerCase(Locale.ROOT)) && !moved.contains("?/" + name)) kept.add(path);
        }
        return kept;
    }

    /** Список прибраних конфігів: рядок на файл, шлях від теки гри. */
    private static final String MOVED_LIST = "moved.txt";

    /**
     * Шляхи конфігів, які лаунчер уже переносив у {@code .gummer/broken-config} (малими літерами). Перенесені до
     * 1.43.10 записано лише як {@code <час>-<ім'я>}: для них «?/ім'я» (без теки).
     */
    static Set<String> movedBefore(File root) {
        Set<String> out = new HashSet<String>();
        File dir = new File(new File(root, ".gummer"), "broken-config");
        File[] files = dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            String n = f.getName();
            if (n.equals(MOVED_LIST)) {
                try {
                    for (String line : Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                        if (!line.trim().isEmpty()) out.add(line.trim().toLowerCase(Locale.ROOT));
                    }
                } catch (IOException e) {
                    log.log(Level.FINE, "Could not read " + f, e);
                }
                continue;
            }
            int dash = n.indexOf('-');
            if (dash > 0 && n.substring(0, dash).matches("[0-9]+")) out.add("?/" + n.substring(dash + 1).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /** Полагодити всі порожні конфіги збірки. Що не вдалось ні докачати, ні перенести, пропускається з записом у лог. */
    public static List<Fix> repair(Instance instance) {
        List<String> empty = find(instance);
        if (empty.isEmpty()) return Collections.emptyList();
        Map<String, Entry> manifest = manifest(instance);
        File root = instance.getContentDir();
        List<Fix> fixes = new ArrayList<Fix>();
        for (String path : empty) {
            File f = new File(root, path);
            Entry e = manifest.get(path.toLowerCase(Locale.ROOT));
            if (e != null && e.size > 0) {
                try {
                    restore(f, e);
                    fixes.add(new Fix(path, true));
                    continue;
                } catch (Exception ex) {
                    log.log(Level.WARNING, "Could not restore " + path + " from the modpack, moving it aside", ex);
                }
            }
            try {
                File dir = new File(new File(root, ".gummer"), "broken-config");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                Files.move(f.toPath(), new File(dir, System.currentTimeMillis() + "-" + f.getName()).toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                fixes.add(new Fix(path, false));
                try {
                    Files.write(new File(dir, MOVED_LIST).toPath(), (path + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8),
                            java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                } catch (IOException ex) {
                    log.log(Level.FINE, "Could not note moved config " + path, ex);
                }
            } catch (IOException ex) {
                log.log(Level.WARNING, "Could not move empty config " + path, ex);
            }
        }
        return fixes;
    }

    private static void scan(File root, File dir, int depth, int[] seen, List<String> out) {
        File[] files = dir.listFiles();
        if (files == null || depth > MAX_DEPTH) return;
        for (File f : files) {
            if (++seen[0] > MAX_FILES) return;
            if (f.isDirectory()) {
                scan(root, f, depth + 1, seen, out);
            } else if (f.isFile() && EXT.contains(ext(f.getName())) && blank(f)) {
                out.add(relative(root, f));
            }
        }
    }

    private static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Порожній, або лише пробіли, переноси і нульові байти (Windows лишає такі після вимкнення під час запису). */
    static boolean blank(File f) {
        long len = f.length();
        if (len == 0) return true;
        if (len > SMALL) return false;
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) len];
            raf.readFully(b);
            for (byte x : b) {
                if (x != 0 && x != ' ' && x != '\t' && x != '\r' && x != '\n' && x != (byte) 0xEF && x != (byte) 0xBB && x != (byte) 0xBF) return false;
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String relative(File root, File f) {
        String r = root.getAbsoluteFile().toPath().relativize(f.getAbsoluteFile().toPath()).toString();
        return r.replace('\\', '/');
    }

    /** Файл з маніфесту збірки. */
    static final class Entry {
        final String hash;
        final URL url;
        final long size;

        Entry(String hash, URL url, long size) {
            this.hash = hash;
            this.url = url;
            this.size = size;
        }
    }

    /**
     * Файли маніфесту збірки GummerCraft за шляхом (малими літерами). Маніфест лаунчер зберігає при кожному оновленні
     * збірки ({@code BaseUpdater}); у збірок Modrinth, ванілі і розділів Fabric, Forge його немає: тоді порожньо.
     */
    static Map<String, Entry> manifest(Instance instance) {
        Map<String, Entry> out = new HashMap<String, Entry>();
        File mf = instance.getManifestPath();
        URL base = instance.getManifestURL();
        if (!mf.isFile() || base == null) return out;
        try {
            JsonNode m = new ObjectMapper().readTree(mf);
            String objects = m.path("objectsLocation").asText("");
            URL objectsUrl = com.skcraft.launcher.LauncherUtils.concat(base, objects.isEmpty() ? "" : objects + "/");
            for (JsonNode t : m.path("tasks")) {
                if (!"file".equals(t.path("type").asText()) || !t.hasNonNull("to") || !t.hasNonNull("location")) continue;
                String to = t.path("to").asText().replace('\\', '/');
                out.put(to.toLowerCase(Locale.ROOT), new Entry(t.path("hash").asText(null),
                        com.skcraft.launcher.LauncherUtils.concat(objectsUrl, t.path("location").asText()), t.path("size").asLong(0)));
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not read " + mf, e);
        }
        return out;
    }

    /** Докачати файл модпака поверх порожнього: через тимчасовий файл, лише якщо sha1 збігся. */
    private static void restore(File target, Entry e) throws IOException, InterruptedException {
        byte[] data = HttpRequest.get(e.url).execute().expectResponseCode(200).returnContent().asBytes();
        if (data.length == 0) throw new IOException("empty download");
        if (e.hash != null && !e.hash.isEmpty() && !Hashing.sha1().hashBytes(data).toString().equalsIgnoreCase(e.hash)) {
            throw new IOException("sha1 mismatch for " + e.url);
        }
        File tmp = new File(target.getParentFile(), target.getName() + ".gummer-tmp");
        try {
            Files.write(tmp.toPath(), data);
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomic) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            // диск заповнений: недописаний тимчасовий файл не лишаємо (його б наступного разу знайшло як порожній)
            Files.deleteIfExists(tmp.toPath());
        }
    }
}
