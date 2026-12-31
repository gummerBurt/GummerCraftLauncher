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
            nullEntries(instance.getContentDir());
            List<Fix> fixes = repair(instance, findFast(instance));
            for (Fix f : fixes) {
                log.info("Empty config " + f.path + (f.restored ? " restored from the modpack" : " moved to .gummer/broken-config"));
            }
            return fixes;
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Empty config check failed", e);
            return Collections.emptyList();
        }
    }

    /** Рядок JSON цілком (його не чіпаємо) або зайва кома чи null у списку. */
    private static final java.util.regex.Pattern NULL_ENTRY = java.util.regex.Pattern.compile(
            "\"[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+\"|(?:,\\s*null\\b)+|(?<=\\[)\\s*null\\s*,?|,(?=\\s*(?:,|\\]))");

    /**
     * 15.12.2026 (тікет #440): «FPS Modpack» (1.21.4) несе config/entityculling.json із зайвою комою в списку
     * ({@code "minecraft:beacon",]}), а самого EntityCulling не має. Його ставить наш набір «ФПС», мод читає зайву кому як
     * null і падає на першому кадрі. Прибираємо лише такі порожні елементи, решта налаштувань лишається; копія старого
     * файлу в {@code .gummer/config-backup}.
     */
    static boolean nullEntries(File root) {
        File f = new File(root, "config/entityculling.json");
        if (!f.isFile() || f.length() > SMALL) return false;
        try {
            String was = new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            String now = withoutNullEntries(was);
            if (now.equals(was)) return false;
            File dir = new File(new File(root, ".gummer"), "config-backup");
            Files.createDirectories(dir.toPath());
            Files.copy(f.toPath(), new File(dir, System.currentTimeMillis() + "-" + f.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.write(f.toPath(), now.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log.info("Removed empty list entries from config/" + f.getName());
            return true;
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not check " + f, e);
            return false;
        }
    }

    static String withoutNullEntries(String json) {
        for (int i = 0; i < 4; i++) { // після вилучення null може лишитись кома перед дужкою
            java.util.regex.Matcher m = NULL_ENTRY.matcher(json);
            StringBuffer sb = new StringBuffer();
            while (m.find()) m.appendReplacement(sb, m.group().startsWith("\"") ? java.util.regex.Matcher.quoteReplacement(m.group()) : "");
            String next = m.appendTail(sb).toString();
            if (next.equals(json)) break;
            json = next;
        }
        return json;
    }

    /** Порожні конфіги збірки (шляхи від теки гри), без змін. */
    public static List<String> find(Instance instance) {
        return find(instance, null);
    }

    /**
     * 15.12.2026 (гравець з 300+ модами: ~15 с від «Запуску» до вибору акаунта, а вдруге одразу): те саме, що
     * {@link #find}, але конфіг, уже перевірений з тим самим розміром і часом зміни, не відкривається. Раніше кожен
     * запуск відкривав усі малі конфіги збірки (їх тисячі), і на холодному диску з антивірусом це секунди. Розмір і час
     * беруться з переліку теки, без окремого звернення до файлу. Для перевірки перед запуском; розбір вильоту, «Помічник»
     * і підтримка читають файли насправді ({@link #find}).
     */
    public static List<String> findFast(Instance instance) {
        Seen seen = new Seen(instance.getContentDir());
        List<String> out = find(instance, seen);
        seen.save();
        return out;
    }

    private static List<String> find(Instance instance, Seen known) {
        File root = instance.getContentDir();
        List<String> out = new ArrayList<String>();
        scan(root, new File(root, "config"), known, out);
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
        return repair(instance, find(instance));
    }

    private static List<Fix> repair(Instance instance, List<String> empty) {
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

    private static void scan(final File root, File dir, final Seen known, final List<String> out) {
        if (!dir.isDirectory()) return;
        final int[] seen = {0};
        try {
            // FOLLOW_LINKS: тека config, яку гравець переніс посиланням, перевіряється, як і раніше
            Files.walkFileTree(dir.toPath(), java.util.EnumSet.of(java.nio.file.FileVisitOption.FOLLOW_LINKS), MAX_DEPTH + 1,
                    new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(java.nio.file.Path p, java.nio.file.attribute.BasicFileAttributes a) {
                    if (++seen[0] > MAX_FILES) return java.nio.file.FileVisitResult.TERMINATE;
                    if (!com.gummer.launcher.util.CloudFiles.isFile(p, a) || !EXT.contains(ext(p.getFileName().toString()))) return java.nio.file.FileVisitResult.CONTINUE;
                    File f = p.toFile();
                    String path = relative(root, f);
                    if (known != null && known.good(path, a.size(), a.lastModifiedTime().toMillis())) return java.nio.file.FileVisitResult.CONTINUE;
                    if (blank(f)) out.add(path);
                    else if (known != null) known.add(path, a.size(), a.lastModifiedTime().toMillis());
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult visitFileFailed(java.nio.file.Path p, IOException e) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult postVisitDirectory(java.nio.file.Path p, IOException e) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.log(Level.FINE, "Could not walk " + dir, e);
        }
    }

    /**
     * 15.12.2026: конфіги збірки, які вже прочитано і вони не порожні: шлях, розмір, час зміни. Лежить у
     * {@code .gummer/config-seen.txt}. Щойно записані файли (до {@link #FRESH_MS}) не запам'ятовуються: якщо комп'ютер
     * вимкнеться, поки Windows не дописала дані на диск, у такому файлі лишаться нулі з тим самим розміром і часом.
     */
    static final class Seen {
        static final String NAME = "config-seen.txt";
        private static final String HEADER = "gummer-config-seen 1";
        private static final long FRESH_MS = 2 * 60 * 1000;

        private final File file;
        private final Map<String, String> before = new HashMap<String, String>();
        private final Map<String, String> now = new java.util.TreeMap<String, String>();
        private final long start = System.currentTimeMillis();
        int read;

        Seen(File root) {
            file = new File(new File(root, ".gummer"), NAME);
            if (!file.isFile()) return;
            try {
                List<String> lines = Files.readAllLines(file.toPath(), java.nio.charset.StandardCharsets.UTF_8);
                if (lines.isEmpty() || !HEADER.equals(lines.get(0))) return;
                for (String line : lines.subList(1, lines.size())) {
                    int tab = line.indexOf('\t');
                    if (tab > 0) before.put(line.substring(tab + 1), line.substring(0, tab));
                }
            } catch (IOException | RuntimeException e) {
                before.clear(); // битий файл: просто перечитати конфіги
            }
        }

        boolean good(String path, long size, long time) {
            String mark = size + ":" + time;
            if (!mark.equals(before.get(path))) {
                read++;
                return false;
            }
            now.put(path, mark);
            return true;
        }

        void add(String path, long size, long time) {
            if (time <= start - FRESH_MS) now.put(path, size + ":" + time);
        }

        /** Записати, якщо щось змінилось. Не вдалось: наступного разу конфіги просто прочитаються ще раз. */
        void save() {
            if (now.equals(before)) return;
            File tmp = null;
            try {
                File dir = file.getParentFile();
                if (!dir.isDirectory() && !dir.mkdirs()) return;
                List<String> lines = new ArrayList<String>(now.size() + 1);
                lines.add(HEADER);
                for (Map.Entry<String, String> e : now.entrySet()) lines.add(e.getValue() + "\t" + e.getKey());
                // своя назва: список збірок і «Запуск» можуть перевіряти ту саму збірку одночасно
                tmp = File.createTempFile("config-seen", ".tmp", dir);
                Files.write(tmp.toPath(), lines, java.nio.charset.StandardCharsets.UTF_8);
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Could not save " + file, e);
                if (tmp != null) tmp.delete();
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
