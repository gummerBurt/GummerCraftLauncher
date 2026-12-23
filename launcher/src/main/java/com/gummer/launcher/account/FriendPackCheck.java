package com.gummer.launcher.account;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 29.11.2026, друзі етап 3: перевірка збірки, яку надіслав друг, до встановлення (рішення власника 29.11: усе, що
 * передає гравець, перевіряти; jar не з Modrinth і CurseForge показувати з попередженням).
 *
 * <ul>
 * <li>Шляхи: без {@code ..}, абсолютних, з {@code :} (zip slip): така збірка не ставиться зовсім.</li>
 * <li>Лише дозволені типи файлів ({@link #ALLOWED}); exe, bat, ps1, dll і подібні викидаються з копії збірки.</li>
 * <li>Jar з файлу збірки (моди, яких експорт не знайшов на Modrinth і CurseForge) ще раз шукаються там за хешем
 *     ({@code ModPages}); не знайдені йдуть у {@link Report#unknown} для попередження «цей мод надіслав <нік>».</li>
 * <li>Кожен jar (і вкладені jar, один рівень) переглядається на відомі ознаки шкідників ({@link #IOC}: fractureiser
 *     і схожі) і на вкладені програми Windows. Знайдено: збірка не ставиться. Це не антивірус: нові шкідники
 *     ця перевірка не впізнає, тому попередження про невідомі моди лишається.</li>
 * <li>30.11.2026 (аудит безпеки, блокер 2; власник: «тут згоден»): частина шляху з крапкою чи пробілом у кінці
 *     ({@code mods/x.jar.}) це поганий шлях. Windows при записі прибирає їх і з «файлу без розширення», який не
 *     сканувався, робить звичайний {@code x.jar}. Файли {@code .zip} у теці {@code mods} скануються як jar: Forge до
 *     1.12.2 вантажить моди і з zip.</li>
 * <li>30.11.2026 (аудит безпеки, блокер 1; власник: «а якщо буде мод самопис? Або якийсь зовнішній мод?», далі «Ок,
 *     нехай буде»): файли з {@code modrinth.index.json} з посиланнями не на {@link #TRUSTED_HOST} (формат дозволяє
 *     GitHub і GitLab) раніше ставились без жодної перевірки. Тепер лаунчер качає їх ще тут, звіряє з хешем з індексу,
 *     сканує як jar з файлу збірки і кладе в копію збірки файлом ({@code overrides/<шлях>}), а посилання з індексу
 *     прибирає. Зовнішні і самописні моди працюють, а ставиться саме той файл, який перевірено (власник посилання не
 *     підмінить його після перевірки). Посилання на інші сайти чи без https і так не ставились: вони викидаються.
 *     Моди з {@code cdn.modrinth.com} лишаються посиланнями (модерація Modrinth) і тут не скануються.</li>
 * <li>20.12.2026 (Іззя: «захист від модів яких немає на оф ресурсах і хеш яких не співпадає з тим що на оф ресурсах»):
 *     адреса {@code cdn.modrinth.com} нічого не доводить, бо там лежать і файли чернеток, яких ніхто не перевіряв. Тому
 *     sha1 кожного такого файлу звіряється зі списком Modrinth ({@link com.gummer.launcher.manage.ModPages#published});
 *     невідомий качається сюди і проходить той самий шлях, що файл з чужого сайту. Невідомий мод, який називає себе
 *     відомим ({@code ModPages.pretends}), показується окремо як можлива підробка ({@link Unknown#pretends}).</li>
 * </ul>
 */
public final class FriendPackCheck {

    private static final Logger log = Logger.getLogger(FriendPackCheck.class.getName());

    /** Розширення, які можна ставити з файлу збірки (overrides): моди, конфіги, ресурси, скрипти KubeJS і CraftTweaker. */
    static final Set<String> ALLOWED = new HashSet<String>(Arrays.asList(
            "jar", "zip", "toml", "json", "json5", "jsonc", "cfg", "conf", "config", "properties", "txt", "yml", "yaml",
            "snbt", "nbt", "dat", "png", "jpg", "jpeg", "gif", "webp", "ogg", "mcmeta", "js", "zs", "lang", "md", "csv",
            "ini", "xml", "glsl", "fsh", "vsh", "gsh", "vert", "frag", "shader", "bbmodel", "obj", "mtl", "ttf", "otf",
            "schem", "schematic", "litematic", "nbtx", "accesswidener", "mixins", "list", "sk", "hjson", "kts"));
    /** Програми і скрипти Windows/Linux/macOS: ні у файлі збірки, ні всередині jar. */
    static final Set<String> EXECUTABLE = new HashSet<String>(Arrays.asList(
            "exe", "bat", "cmd", "ps1", "psm1", "vbs", "vbe", "jse", "wsf", "wsh", "hta", "scr", "pif", "com", "cpl", "msi",
            "msp", "lnk", "reg", "sh", "command", "app", "dll", "so", "dylib", "jnilib"));
    /** Що всередині jar вважається програмою (бібліотеки .dll/.so моди мають легально: LWJGL, Discord, звук). */
    static final Set<String> EXECUTABLE_IN_JAR = new HashSet<String>(Arrays.asList(
            "exe", "bat", "cmd", "ps1", "psm1", "vbs", "vbe", "jse", "wsf", "hta", "scr", "pif", "msi", "lnk", "reg"));
    /**
     * Ознаки відомого шкідника fractureiser 2023 (сервери стадій, класи nekoclient і skyrage, назва ключа реєстру):
     * збірка не ставиться.
     */
    static final String[] IOC = {
            "85.217.144.130", "107.189.3.101", "files.skyrage.de", "connect.skyrage.de", "jar.skyrage.de",
            "dev/neko/nekoclient", "dev/neko/nekoinjector", "dev/neko/e/", "-Dneko.run", "Microsoft Windows Updater"};
    /**
     * Підозріле, але буває і в чесних модах (Discord-інтеграції, перемикачі акаунтів): не блокує, а показується в
     * попередженні (мод може читати файли входу чи надсилати дані в Discord).
     */
    static final String[] SUSPICIOUS = {
            "discord.com/api/webhooks", "discordapp.com/api/webhooks", "Local Storage\\leveldb", "Local Storage/leveldb",
            "launcher_accounts.json", "launcher_profiles.json", "Login Data", "wallet.dat"};

    /** Посилання з індексу, яким віримо без перевірки (модерація Modrinth). */
    static final String TRUSTED_HOST = "cdn.modrinth.com";
    /** Найбільший зовнішній файл з індексу і всі зовнішні разом. */
    static final long MAX_EXTERNAL_FILE = 64L * 1024 * 1024, MAX_EXTERNAL_TOTAL = 256L * 1024 * 1024;

    /** Завантаження зовнішніх файлів індексу (у пробах підміняється). */
    interface Fetcher {
        byte[] get(java.net.URL url) throws IOException, InterruptedException;
    }

    /** Які sha1 з індексу опубліковано на Modrinth (у пробах підміняється). */
    interface Published {
        Set<String> of(java.util.Collection<String> sha1) throws IOException;
    }

    static Published published = com.gummer.launcher.manage.ModPages::published;

    static Fetcher fetcher = url -> com.gummer.launcher.modrinth.MrpackPacks.fetch(url, null);

    public static final class Unknown {
        public final String path;
        public final String name;
        /** Назва відомого мода, яким цей файл себе називає, хоча на сайтах такого файлу немає, або null. */
        public final String pretends;

        Unknown(String path, String name, String pretends) {
            this.path = path;
            this.name = name;
            this.pretends = pretends;
        }
    }

    public static final class Report {
        /** zip slip чи зламаний файл: не ставити зовсім */
        public final List<String> badPaths = new ArrayList<String>();
        /** знайдено ознаки шкідника: не ставити зовсім */
        public final List<String> malware = new ArrayList<String>();
        /** викинуто з копії (не дозволений тип файлу) */
        public final List<String> removed = new ArrayList<String>();
        /** моди з файлу збірки, яких немає на Modrinth і CurseForge */
        public final List<Unknown> unknown = new ArrayList<Unknown>();
        /** підозріле в класах (див. {@link #SUSPICIOUS}): «шлях jar: що знайдено», для попередження */
        public final List<String> suspicious = new ArrayList<String>();
        /** моди з файлу збірки, знайдені на Modrinth чи CurseForge */
        public int known;
        /** 30.11.2026: файли індексу з посиланнями не на Modrinth, завантажені і перевірені тут (шляхи в збірці) */
        public final List<String> external = new ArrayList<String>();
        /** очищена копія для встановлення (без викинутого), або null, якщо ставити не можна */
        public File clean;

        public boolean blocked() {
            return !badPaths.isEmpty() || !malware.isEmpty() || clean == null;
        }

        /** Є моди, яким лаунчер не може довіряти без гравця. */
        public boolean doubtful() {
            return !unknown.isEmpty() || !suspicious.isEmpty();
        }

        public boolean fakes() {
            for (Unknown u : unknown) if (u.pretends != null) return true;
            return false;
        }

        /** Копія {@link #clean} без невідомих і підозрілих модів. */
        public File withoutUnknown() throws IOException {
            return withoutUnknown(new File(clean.getPath() + ".safe.mrpack"));
        }

        /**
         * 23.12.2026: те саме для файлу, який гравець обрав на своєму ПК ({@link #look}): копія не поруч з його файлом, а
         * моди за посиланнями прибираються ще й з індексу.
         */
        public File withoutUnknown(File out) throws IOException {
            Set<String> skip = new HashSet<String>();
            for (Unknown u : unknown) skip.add(u.path);
            for (String s : suspicious) skip.add(s.substring(0, Math.max(0, s.indexOf(": "))));
            try (ZipFile in = com.gummer.launcher.manage.WorldImport.open(clean); ZipOutputStream o = new ZipOutputStream(new FileOutputStream(out))) {
                Enumeration<? extends ZipEntry> en = in.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (skip.contains(e.getName())) continue;
                    o.putNextEntry(new ZipEntry(e.getName()));
                    byte[] data;
                    try (InputStream i = in.getInputStream(e)) {
                        data = readAll(i, FriendTransfer.MAX_SIZE);
                    }
                    o.write(e.getName().equals("modrinth.index.json") ? withoutLinks(data, skip) : data);
                    o.closeEntry();
                }
            }
            return out;
        }
    }

    private FriendPackCheck() {
    }

    /** Індекс без файлів з цими шляхами; якщо таких немає, байти ті самі. */
    private static byte[] withoutLinks(byte[] index, Set<String> skip) throws IOException {
        com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.JsonNode root;
        try {
            root = m.readTree(index);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return index; // зламаний індекс: про це скаже сам імпорт
        }
        if (root == null || !root.isObject()) return index;
        com.fasterxml.jackson.databind.node.ArrayNode keep = m.createArrayNode();
        for (com.fasterxml.jackson.databind.JsonNode f : root.path("files")) if (!skip.contains(f.path("path").asText(""))) keep.add(f);
        if (keep.size() == root.path("files").size()) return index;
        ((com.fasterxml.jackson.databind.node.ObjectNode) root).set("files", keep);
        return m.writeValueAsBytes(root);
    }

    static String ext(String name) {
        int slash = name.lastIndexOf('/');
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int dot = base.lastIndexOf('.');
        return dot <= 0 ? "" : base.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean badPath(String name) {
        String n = name.replace('\\', '/');
        if (n.isEmpty() || n.startsWith("/") || n.contains(":") || n.indexOf('\0') >= 0) return true;
        for (String part : n.split("/")) {
            if (part.equals("..")) return true;
            // 30.11.2026: Windows прибирає крапки і пробіли в кінці імені: «x.jar.» записався б як «x.jar» без перевірки
            if (part.endsWith(".") || part.endsWith(" ")) return true;
        }
        return false;
    }

    /** Код, який гра може завантажити: jar будь-де і zip у теці {@code mods} (Forge до 1.12.2 вантажить і їх). */
    static boolean isCode(String name) {
        String x = ext(name);
        if (x.equals("jar")) return true;
        if (!x.equals("zip")) return false;
        return ("/" + name.replace('\\', '/').toLowerCase(Locale.ROOT)).contains("/mods/");
    }

    /**
     * Перевірити файл збірки і зробити очищену копію поруч ({@code <файл>.clean.mrpack}). Мережа (пошук модів на
     * Modrinth і CurseForge): не з потоку інтерфейсу.
     */
    public static Report check(File pack, File workDir) throws IOException, InterruptedException {
        Report r = new Report();
        Map<File, String> jars = new LinkedHashMap<File, String>();
        File clean = new File(workDir, pack.getName() + ".clean.mrpack");
        File jarDir = new File(workDir, "jars");
        jarDir.mkdirs();
        boolean hasIndex = false;
        byte[] index = null;
        Set<String> written = new HashSet<String>();
        try (ZipFile zip = new ZipFile(pack); ZipOutputStream out = new ZipOutputStream(new FileOutputStream(clean))) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            int[] jarNo = {0};
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                if (badPath(name)) {
                    r.badPaths.add(name);
                    continue;
                }
                if (e.isDirectory()) continue;
                boolean top = !name.contains("/");
                if (top) {
                    // у корені лише опис збірки
                    if (!name.equals("modrinth.index.json") && !name.equals("gummercraft-curseforge.json")
                            && !name.equals(BuildId.ZIP_ENTRY)) {
                        r.removed.add(name);
                        continue;
                    }
                    if (name.equals("modrinth.index.json")) hasIndex = true;
                } else {
                    String root = name.substring(0, name.indexOf('/'));
                    if (!root.equals("overrides") && !root.equals("client-overrides")) {
                        r.removed.add(name);
                        continue;
                    }
                    String x = ext(name);
                    if (EXECUTABLE.contains(x) || (!x.isEmpty() && !ALLOWED.contains(x))) {
                        r.removed.add(name);
                        continue;
                    }
                }
                byte[] data;
                try (InputStream in = zip.getInputStream(e)) {
                    data = readAll(in, FriendTransfer.MAX_SIZE);
                }
                if (name.equals("modrinth.index.json")) {
                    index = data; // пишеться в кінці, без зовнішніх посилань
                    continue;
                }
                if (isCode(name)) scanCode(r, jars, jarDir, jarNo, name, data);
                if (!written.add(name)) continue;
                out.putNextEntry(new ZipEntry(name));
                out.write(data);
                out.closeEntry();
            }
            if (index != null) {
                byte[] fixed = externals(r, jars, jarDir, jarNo, index, out, written);
                if (fixed != null) {
                    out.putNextEntry(new ZipEntry("modrinth.index.json"));
                    out.write(fixed);
                    out.closeEntry();
                }
            }
        } catch (java.util.zip.ZipException e) {
            r.badPaths.add("zip: " + e.getMessage());
        }
        if (!hasIndex) r.badPaths.add("modrinth.index.json");
        if (r.badPaths.isEmpty() && r.malware.isEmpty()) r.clean = clean;
        else clean.delete();
        if (r.clean != null) name(r, jars);
        for (File f : jars.keySet()) f.delete();
        jarDir.delete();
        log.info("Friend pack check: bad paths " + r.badPaths + ", malware " + r.malware + ", removed " + r.removed
                + ", external " + r.external + ", suspicious " + r.suspicious + ", jars known " + r.known + ", unknown " + r.unknown.size());
        return r;
    }

    /** Які з модів, що лежать у файлі, є на Modrinth чи CurseForge; решта в {@link Report#unknown}. */
    private static void name(Report r, Map<File, String> jars) throws InterruptedException {
        if (jars.isEmpty()) return;
        Map<File, String> pages = com.gummer.launcher.manage.ModPages.resolve(new ArrayList<File>(jars.keySet()));
        int asked = 0;
        for (Map.Entry<File, String> e : jars.entrySet()) {
            if (pages.containsKey(e.getKey())) {
                r.known++;
                continue;
            }
            String p = e.getValue();
            r.unknown.add(new Unknown(p, p.substring(p.lastIndexOf('/') + 1),
                    asked++ < 40 ? com.gummer.launcher.manage.ModPages.pretends(e.getKey()) : null));
        }
    }

    /**
     * 20.12.2026: файл збірки, який гравець обрав на своєму ПК (друг міг скинути його в Discord): лише подивитись, нічого не
     * міняючи. Модпак, який сам є на Modrinth чи CurseForge, не перевіряється. {@link Report#clean} тут сам файл. null:
     * питати нема про що.
     */
    public static Report look(File pack, File workDir) throws IOException, InterruptedException {
        if (!pack.isFile() || !com.gummer.launcher.manage.ModPages.resolve(java.util.Collections.singletonList(pack)).isEmpty()) return null;
        Report r = new Report();
        r.clean = pack;
        Map<File, String> jars = new LinkedHashMap<File, String>();
        File jarDir = new File(workDir, "jars");
        jarDir.mkdirs();
        int[] jarNo = {0};
        byte[] index = null;
        try (ZipFile zip = com.gummer.launcher.manage.WorldImport.open(pack)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                boolean main = e.getName().equals("modrinth.index.json");
                // лише те, що гра завантажить як мод: у zip цілої теки гри тисячі інших jar (бібліотеки, версії)
                boolean mod = isCode(e.getName()) && ("/" + e.getName().replace('\\', '/').toLowerCase(Locale.ROOT)).contains("/mods/");
                if (e.isDirectory() || !main && !mod) continue;
                byte[] data;
                try (InputStream in = zip.getInputStream(e)) {
                    data = readAll(in, FriendTransfer.MAX_SIZE);
                }
                if (main) index = data;
                else scanCode(r, jars, jarDir, jarNo, e.getName(), data);
            }
            if (index != null) links(r, index);
            name(r, jars);
        } finally {
            for (File f : jars.keySet()) f.delete();
            jarDir.delete();
        }
        log.info("Pack file check: malware " + r.malware + ", suspicious " + r.suspicious + ", jars known " + r.known + ", unknown " + r.unknown.size());
        return r.malware.isEmpty() && !r.doubtful() ? null : r;
    }

    /** Моди за посиланнями, яких Modrinth не знає: файл не з Modrinth або з неопублікованого проєкту. */
    private static void links(Report r, byte[] index) throws IOException {
        Map<String, String> byHash = new LinkedHashMap<String, String>();
        for (com.fasterxml.jackson.databind.JsonNode f : new com.fasterxml.jackson.databind.ObjectMapper().readTree(index).path("files")) {
            String path = f.path("path").asText("");
            if (isCode(path)) byHash.put(f.path("hashes").path("sha1").asText("").toLowerCase(Locale.ROOT), path);
        }
        if (byHash.isEmpty()) return;
        Set<String> ok = published.of(byHash.keySet());
        for (Map.Entry<String, String> e : byHash.entrySet()) {
            if (!ok.contains(e.getKey())) r.unknown.add(new Unknown(e.getValue(), e.getValue().substring(e.getValue().lastIndexOf('/') + 1), null));
        }
    }

    private static void scanCode(Report r, Map<File, String> jars, File jarDir, int[] jarNo, String name, byte[] data) throws IOException {
        List<String> soft = new ArrayList<String>();
        String bad = scanJar(data, 0, soft);
        if (bad != null) r.malware.add(name + ": " + bad);
        for (String x : soft) r.suspicious.add(name + ": " + x);
        File f = new File(jarDir, (jarNo[0]++) + ".jar");
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(data);
        }
        jars.put(f, name);
    }

    /**
     * Індекс збірки без зовнішніх посилань: файли з {@link #TRUSTED_HOST} лишаються як є (інші адреси з їхнього
     * {@code downloads} прибираються), решта качається, звіряється з хешем, сканується і йде в {@code out} як
     * {@code overrides/<шлях>}. Повертає новий індекс або null, якщо індекс зламаний (тоді {@link Report#badPaths}).
     */
    static byte[] externals(Report r, Map<File, String> jars, File jarDir, int[] jarNo, byte[] index, ZipOutputStream out,
                            Set<String> written) throws IOException, InterruptedException {
        com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.JsonNode root;
        try {
            root = m.readTree(index);
        } catch (IOException e) {
            r.badPaths.add("modrinth.index.json: " + e.getMessage());
            return null;
        }
        if (!(root instanceof com.fasterxml.jackson.databind.node.ObjectNode)) {
            r.badPaths.add("modrinth.index.json");
            return null;
        }
        com.fasterxml.jackson.databind.node.ArrayNode keep = m.createArrayNode();
        long total = 0;
        Set<String> hashes = new HashSet<String>();
        for (com.fasterxml.jackson.databind.JsonNode f : root.path("files")) {
            String h = f.path("hashes").path("sha1").asText("").toLowerCase(Locale.ROOT);
            if (h.matches("[0-9a-f]{40}")) hashes.add(h);
        }
        Set<String> real = hashes.isEmpty() ? hashes : published.of(hashes);
        for (com.fasterxml.jackson.databind.JsonNode f : root.path("files")) {
            String path = f.path("path").asText("");
            if (badPath(path)) {
                r.badPaths.add("modrinth.index.json: " + path);
                continue;
            }
            if (EXECUTABLE.contains(ext(path)) || !ext(path).isEmpty() && !ALLOWED.contains(ext(path))) {
                r.removed.add(path);
                continue;
            }
            List<String> trusted = new ArrayList<String>(), other = new ArrayList<String>();
            for (com.fasterxml.jackson.databind.JsonNode u : f.path("downloads")) {
                String s = u.asText("");
                String host;
                try {
                    java.net.URL url = new java.net.URL(s);
                    if (!"https".equals(url.getProtocol())) continue;
                    host = url.getHost().toLowerCase(Locale.ROOT);
                } catch (java.net.MalformedURLException e) {
                    continue;
                }
                if (host.equals(TRUSTED_HOST)) trusted.add(s);
                else if (com.gummer.launcher.modrinth.MrpackPacks.HOSTS.contains(host)) other.add(s);
            }
            if (!trusted.isEmpty() && !real.contains(f.path("hashes").path("sha1").asText("").toLowerCase(Locale.ROOT))) {
                other.addAll(0, trusted); // лежить на cdn.modrinth.com, але Modrinth такого файлу не показує нікому
                trusted.clear();
            }
            if (!trusted.isEmpty()) {
                com.fasterxml.jackson.databind.node.ObjectNode copy = ((com.fasterxml.jackson.databind.node.ObjectNode) f).deepCopy();
                com.fasterxml.jackson.databind.node.ArrayNode dl = copy.putArray("downloads");
                for (String s : trusted) dl.add(s);
                keep.add(copy);
                continue;
            }
            if ("unsupported".equals(f.path("env").path("client").asText(""))) continue; // у клієнт не ставиться
            String target = "overrides/" + path;
            if (other.isEmpty()) {
                r.removed.add(path);
                continue;
            }
            if (written.contains(target)) continue; // файл з overrides і так ляже поверх
            byte[] data = null;
            for (String s : other) {
                try {
                    data = fetcher.get(new java.net.URL(s));
                    break;
                } catch (IOException e) {
                    log.info("Friend pack: external " + s + " failed: " + e);
                }
            }
            if (data == null || data.length > MAX_EXTERNAL_FILE || total + data.length > MAX_EXTERNAL_TOTAL
                    || !hashOk(f.path("hashes"), data)) {
                r.removed.add(path);
                continue;
            }
            total += data.length;
            if (isCode(target)) scanCode(r, jars, jarDir, jarNo, target, data);
            written.add(target);
            out.putNextEntry(new ZipEntry(target));
            out.write(data);
            out.closeEntry();
            r.external.add(path);
        }
        ((com.fasterxml.jackson.databind.node.ObjectNode) root).set("files", keep);
        return m.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
    }

    /** Хеш з індексу (sha512 чи sha1, хоч один обов'язковий) збігається з файлом. */
    static boolean hashOk(com.fasterxml.jackson.databind.JsonNode hashes, byte[] data) {
        String want512 = hashes.path("sha512").asText(""), want1 = hashes.path("sha1").asText("");
        try {
            if (!want512.isEmpty()) return want512.equalsIgnoreCase(hex(java.security.MessageDigest.getInstance("SHA-512").digest(data)));
            if (!want1.isEmpty()) return want1.equalsIgnoreCase(hex(java.security.MessageDigest.getInstance("SHA-1").digest(data)));
        } catch (java.security.NoSuchAlgorithmException e) {
            return false;
        }
        return false;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    /** Ознака шкідника в jar (рядок для звіту) або null. {@code depth}: вкладені jar (META-INF/jars) лише один рівень. */
    static String scanJar(byte[] jar, int depth, List<String> soft) {
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName();
                String x = ext(n);
                if (EXECUTABLE_IN_JAR.contains(x)) return "program inside: " + n;
                if (x.equals("class") || (x.equals("jar") && depth == 0)) {
                    byte[] data = readAll(z, 64L * 1024 * 1024);
                    if (x.equals("jar")) {
                        List<String> inner = new ArrayList<String>();
                        String bad = scanJar(data, depth + 1, inner);
                        for (String s : inner) soft.add(n + " -> " + s);
                        if (bad != null) return n + " -> " + bad;
                    } else {
                        String text = new String(data, StandardCharsets.ISO_8859_1);
                        String bad = find(text, IOC);
                        if (bad != null) return n + " (" + bad + ")";
                        String sus = find(text, SUSPICIOUS);
                        if (sus != null && soft.size() < 3) soft.add(n + " (" + sus + ")");
                    }
                }
            }
        } catch (IOException e) {
            return null; // не zip: Minecraft його теж не завантажить
        }
        return null;
    }

    static String find(String text, String[] needles) {
        for (String i : needles) if (text.contains(i)) return i;
        return null;
    }

    private static byte[] readAll(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int r;
        while ((r = in.read(buf)) != -1) {
            out.write(buf, 0, r);
            if (out.size() > limit) throw new IOException("too large");
        }
        return out.toByteArray();
    }
}
