/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.fabric.FabricVersions;
import com.gummer.launcher.forge.ForgeVersions;
import com.gummer.launcher.quilt.QuiltVersions;
import com.gummer.launcher.util.Json;
import com.gummer.launcher.vanilla.VanillaVersions;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.model.modpack.Manifest;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Збірки з Modrinth ({@code .mrpack}, з 1.33): гравець відкриває файл, лаунчер створює пак {@code mrpack-<назва>}
 * (тека {@code instances/mrpack-<назва>}), качає моди за списком {@code modrinth.index.json} (з перевіркою sha1 і
 * sha512, лише з адрес, які дозволяє формат Modrinth) і копіює {@code overrides/} та {@code client-overrides/}.
 *
 * <p>Гру і завантажувач пак ставить так само, як розділи Vanilla, Fabric, Quilt, Forge, NeoForge (той самий код,
 * версії з {@code mrpack.json} у теці паку). Моди качаються один раз при імпорті; оновлення збірки: імпортувати новий
 * файл.</p>
 */
public final class MrpackPacks implements ProgressObservable {

    /** Imports are hidden until 1.34 (decided 13.11.2026): needs more testing (Forge, NeoForge, Quilt packs). */
    public static final boolean ENABLED = true; // 17.11.2026: увімкнено разом з вкладкою «Модпаки» і експортом
    public static final String PREFIX = "mrpack-";
    public static final String INFO = "mrpack.json";
    /** Адреси, з яких формат Modrinth дозволяє качати файли збірки (специфікація .mrpack). */
    public static final List<String> HOSTS = Arrays.asList(
            "cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com");

    private static final Logger log = Logger.getLogger(MrpackPacks.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();

    private volatile double progress = -1;
    private volatile String status = "";

    // 17.11.2026 (власник: «дуже довго починається закачка, і в логах нічого не пише, лише після секунд 30 починає
    // писати (1/14)»): перші секунди качався сам файл .mrpack без жодного статусу. Тепер видно мегабайти файлу
    // модпака, а далі файлів модпака в сумі (fileSize з modrinth.index.json).
    private volatile HttpRequest watched;
    private volatile boolean filesPhase;
    private volatile int filesTotal;
    private volatile long bytesTotal;
    private volatile String lastPath = "";
    private final java.util.concurrent.atomic.AtomicInteger filesDone = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicLong bytesDone = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.Set<HttpRequest> active = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /**
     * 01.12.2026 (тікет #189: «виглядає страшно коли скачує по одному файлу з 500»): файли качаються по 16 одночасно, а
     * статус показував лише останній готовий. Тепер файли, що качаються саме зараз, і швидкість.
     */
    private final java.util.Set<String> inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private long speedAt;
    private long speedBytes;
    private volatile double speed = -1;

    /**
     * 17.11.2026 (власник: «хочу щоб коли качаєш збірку з modrinth, в неї ставала іконка не modrinth, а самої
     * збірки»): іконка проєкту Modrinth у теці збірки (поза {@code minecraft/}, щоб не змішувати з файлами модпака).
     */
    public static final String PACK_ICON = "pack-icon.png";

    /**
     * 17.11.2026: файли, які поставив сам модпак (шлях у теці гри -> sha1 і проєкт Modrinth), для оновлення модпака:
     * файл, який гравець не міняв, оновлюється, а змінений гравцем лишається (див. {@link MrpackUpdate}).
     */
    public static final String FILES = "mrpack-files.json";

    private volatile String preferredVersionId;
    private volatile String preferredVersionNumber;
    private volatile com.gummer.launcher.account.Hub.Item hub;

    /** 21.12.2026: файл з публікації «Спільноти»: збірка запам'ятає її версію, і лаунчер шукатиме новішу ({@link HubPack}). */
    public void fromHub(com.gummer.launcher.account.Hub.Item pub) {
        this.hub = pub;
        if (pub.title != null && !pub.title.trim().isEmpty()) this.preferredTitle = pub.title.trim(); // автор міг змінити назву на сторінці, а у файлі стара
    }

    private volatile com.gummer.launcher.manage.HostInvite.Info host;

    /** 26.12.2026: збірка сервера ГК хоста за запрошенням: який це сервер і яку версію його модів встановлено. */
    public void fromHost(com.gummer.launcher.manage.HostInvite.Info server) {
        this.host = server;
        this.preferredTitle = server.name;
    }

    /** 17.11.2026: версія Modrinth, з якої ставиться модпак (id і номер), для перевірки оновлень. */
    public void preferVersion(String versionId, String versionNumber) {
        this.preferredVersionId = versionId;
        this.preferredVersionNumber = versionNumber;
    }

    /** 17.11.2026: чи вже є збірка з цього проєкту Modrinth (записано при встановленні з вкладки «Модпаки»). */
    public static boolean hasProject(Launcher launcher, String projectId) {
        return !dirsOfProject(launcher, projectId).isEmpty();
    }

    /** Теки збірок, встановлених з цього проєкту Modrinth. */
    public static java.util.List<File> dirsOfProject(Launcher launcher, String projectId) {
        java.util.List<File> out = new java.util.ArrayList<File>();
        if (projectId == null) return out;
        File[] dirs = launcher.getInstancesDir().listFiles();
        if (dirs == null) return out;
        for (File d : dirs) {
            if (!isMrpackName(d.getName())) continue;
            File f = new File(d, INFO);
            if (!f.isFile()) continue;
            try {
                if (projectId.equals(MAPPER.readTree(f).path("projectId").asText(null))) out.add(d);
            } catch (IOException ignored) {
                // зіпсований файл: не наш
            }
        }
        return out;
    }

    /** Повідомити прогрес ззовні (завантаження самого .mrpack перед імпортом). */
    public void setStatus(String status, double progress) {
        this.status = status;
        this.progress = progress;
    }

    private volatile String preferredTitle;

    /**
     * 17.11.2026: назва збірки з Modrinth (сторінка модпаків). У файлі модпака назву часто пишуть як версію
     * («26.3-NeoForge» у Simply Optimized Reloaded), і збірка в списку звалась саме так.
     */
    public void preferTitle(String title) {
        this.preferredTitle = title;
    }

    /** 17.11.2026: показувати прогрес цього запиту (файл .mrpack з Modrinth); null - більше не показувати. */
    public void watch(HttpRequest request) {
        this.watched = request;
    }

    private long bytesNow() {
        long b = bytesDone.get();
        for (HttpRequest r : active) b += r.getReadBytes();
        return b;
    }

    public static boolean isMrpackName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).startsWith(PREFIX);
    }

    /** Що записано в mrpack.json паку: назва, версія Minecraft, завантажувач (vanilla, fabric, quilt, forge, neoforge) і його версія. */
    public static JsonNode info(Instance instance) {
        // 17.11.2026 ~22:50: читається і з малювання списку (розділ, оформлення збірки), тож кеш: файл перечитується, лише
        // якщо змінився час його зміни, а час перевіряється не частіше разу на 2 с. Повертається копія (викликачі можуть міняти)
        File dir = instance.peekDir();
        if (dir == null) return null;
        File f = new File(dir, INFO);
        String key = f.getPath();
        long now = System.currentTimeMillis();
        Object[] c = INFO_CACHE.get(key);
        if (c == null || now - (Long) c[0] >= 2000) {
            long mtime = f.lastModified();
            if (c == null || (Long) c[1] != mtime) {
                JsonNode n = null;
                if (mtime != 0) {
                    try {
                        n = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(f));
                    } catch (IOException e) {
                        n = null;
                    }
                }
                c = new Object[]{now, mtime, n};
            } else {
                c = new Object[]{now, mtime, c[2]};
            }
            INFO_CACHE.put(key, c);
        }
        return c[2] == null ? null : ((JsonNode) c[2]).deepCopy();
    }

    private static final java.util.Map<String, Object[]> INFO_CACHE = new java.util.concurrent.ConcurrentHashMap<String, Object[]>();

    /** Забути кеш mrpack.json теки збірки (після запису файлу). */
    public static void forgetInfo(File dir) {
        if (dir != null) INFO_CACHE.remove(new File(dir, INFO).getPath());
    }

    public static String mcOf(Instance instance) {
        JsonNode i = info(instance);
        return i != null ? i.path("mc").asText(null) : null;
    }

    public static String titleOf(Instance instance) {
        JsonNode i = info(instance);
        String t = i != null ? i.path("name").asText(null) : null;
        return t != null && !t.trim().isEmpty() ? t.trim() : instance.getName();
    }

    /** 17.12.2026: збірка .mrpack (чи її копія) без завантажувача, як ваніль з SKlauncher: поводиться як Vanilla. */
    public static boolean isPlainVanilla(Instance instance) {
        if (instance == null || !instance.isMrpack()) return false;
        JsonNode i = info(instance);
        return i != null && "vanilla".equalsIgnoreCase(i.path("loader").asText(""));
    }

    /** Завантажувач паку (fabric, quilt, forge, neoforge або vanilla). */
    public static String loaderOf(Instance instance) {
        JsonNode i = info(instance);
        return i != null ? i.path("loader").asText("vanilla") : "vanilla";
    }

    /**
     * 30.12.2026 (тікет #784): після гри в теці збірки не стало ні опису ({@code mrpack.json}), ні файлів версії, а гравець
     * бачив сире «no mrpack.json» і сім разів тиснув «Спробувати ще раз». Тут причина людською мовою і куди дивитись.
     */
    public static final class PackGone extends IOException {
        /** true: файл опису на місці, але не читається (OneDrive без мережі, антивірус). */
        public final boolean unreadable;
        private final String title;

        PackGone(Instance instance, boolean unreadable) {
            super(instance.getName() + ": " + (unreadable ? "cannot read " : "no ") + INFO);
            this.unreadable = unreadable;
            this.title = instance.getTitle() == null ? instance.getName() : instance.getTitle();
        }

        public String heading() {
            return com.skcraft.launcher.util.SharedLocale.tr(unreadable ? "launcher.packUnreadableTitle" : "launcher.packGoneTitle", title);
        }

        @Override
        public String getLocalizedMessage() {
            return com.skcraft.launcher.util.SharedLocale.tr(unreadable ? "launcher.packUnreadable" : "launcher.packGone", title);
        }
    }

    /** Чи зник опис збірки з диска (null: усе гаразд). У лог іде, що в теці залишилось, щоб було видно причину. */
    public static PackGone gone(Instance instance) {
        if (instance == null || !instance.isMrpack() || instance.peekDir() == null) return null;
        File dir = instance.peekDir();
        forgetInfo(dir); // без кешу: файл могли щойно повернути з кошика
        if (info(instance) != null) return null;
        boolean there = new File(dir, INFO).exists();
        String[] left = dir.list(), game = new File(dir, "minecraft").list();
        log.warning(instance.getName() + ": " + INFO + (there ? " cannot be read" : " is missing") + "; left in the build folder: "
                + (left == null ? "no folder" : Arrays.toString(left)) + ", in minecraft: " + (game == null ? "no folder" : Arrays.toString(game)));
        return new PackGone(instance, there);
    }

    /** Маніфест: гра і завантажувач тим самим кодом, що й розділи лаунчера. */
    public static Manifest buildManifest(Launcher launcher, Instance instance) throws IOException, InterruptedException {
        PackGone gone = gone(instance);
        if (gone != null) throw gone;
        JsonNode i = info(instance);
        if (i == null) throw new IOException(instance.getName() + ": no " + INFO);
        String mc = i.path("mc").asText();
        String loader = i.path("loader").asText("vanilla");
        String lv = i.path("loaderVersion").asText(null);
        Manifest m;
        switch (loader) {
            case "fabric":
                m = FabricVersions.buildManifest(launcher, instance, mc, lv);
                break;
            case "quilt":
                m = QuiltVersions.buildManifest(launcher, instance, mc, lv);
                break;
            case "forge":
                m = ForgeVersions.buildManifest(launcher, instance, ForgeVersions.Kind.FORGE, mc, lv);
                break;
            case "neoforge":
                m = ForgeVersions.buildManifest(launcher, instance, ForgeVersions.Kind.NEOFORGE, mc, lv);
                break;
            default:
                m = VanillaVersions.buildManifest(instance);
        }
        // 25.11.2026 (тікет #123): Forge міг поставити іншу версію, ніж у модпаку (тієї для цієї гри не існує): у
        // mrpack.json записати ту, що справді стоїть, щоб перевірки модів (LoaderVersion) і вікно вильоту бачили її
        String prefix = "+" + loader + "-";
        int at = m.getVersion() == null ? -1 : m.getVersion().indexOf(prefix);
        // 26.12.2026 (тікет #697): Quilt теж може взяти сусідню версію
        if (lv != null && at > 0 && ("forge".equals(loader) || "neoforge".equals(loader) || "quilt".equals(loader))) {
            String actual = m.getVersion().substring(at + prefix.length());
            if (!actual.equals(lv) && i instanceof com.fasterxml.jackson.databind.node.ObjectNode) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) i).put("loaderVersion", actual);
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(instance.getDir(), INFO), i);
                forgetInfo(instance.getDir());
                log.info(instance.getName() + ": " + loader + " " + lv + " -> " + actual + " in " + INFO);
            }
        }
        m.setName(instance.getName());
        m.setTitle(titleOf(instance));
        instance.setTitle(titleOf(instance));
        return m;
    }

    /**
     * Імпорт файлу: створює теку паку, качає моди, копіює overrides. Повертає назву нового паку. Нічого не лишає
     * напівготовим: при помилці тека паку видаляється.
     */
    public String importFile(Launcher launcher, File mrpack) throws Exception {
        return importFile(launcher, mrpack, null);
    }

    /** Як вище; {@code projectId} проєкту на Modrinth, звідки модпак (17.11.2026: щоб позначити «Встановлено»). */
    public String importFile(Launcher launcher, File mrpack, String projectId) throws Exception {
        status = com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.reading");
        progress = -1;
        // 13.12.2026 (тікет #393, macOS): гравець вибрав теку збірки іншого лаунчера (`minecraft/versions/GreatModPack`),
        // і ZipFile падав «(Is a directory)» сирим винятком. Теку імпортуємо так само, як збірки з інших лаунчерів
        if (mrpack.isDirectory()) return importFolder(launcher, mrpack);
        // 17.12.2026 (тікет #470): назви в архіві не в UTF-8 (кирилиця з «Стиснутої теки» Windows у cp866) давали
        // «invalid CEN header (bad entry name or comment)» і «Task failed». Друга спроба з cp866, як для світів
        try (ZipFile zip = com.gummer.launcher.manage.WorldImport.open(mrpack)) {
            ZipEntry ie = zip.getEntry("modrinth.index.json");
            // 1.40.0: zip-збірка CurseForge (manifest.json) іде тим самим шляхом: та сама тека mrpack-*, mrpack.json
            if (ie == null && zip.getEntry("manifest.json") != null) return importCurseForge(launcher, zip, mrpack, projectId);
            // 03.12.2026 (тікет #198): zip без опису Modrinth чи CurseForge (експорт Prism, тека гри з модами, файли
            // сервера модпака): той самий імпорт, що з інших лаунчерів
            if (ie == null) return importLoose(launcher, zip, mrpack);
            JsonNode index;
            try (InputStream in = zip.getInputStream(ie)) {
                index = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(in));
            }
            if (!"minecraft".equals(index.path("game").asText())) throw new IOException("Not a Minecraft modpack");
            JsonNode deps = index.path("dependencies");
            String mc = deps.path("minecraft").asText(null);
            if (mc == null || !mc.matches("[0-9A-Za-z._-]+")) throw new IOException("The modpack has no Minecraft version");
            String loader = "vanilla", lv = null;
            String[][] known = {{"fabric-loader", "fabric"}, {"quilt-loader", "quilt"}, {"forge", "forge"}, {"neoforge", "neoforge"}};
            for (String[] k : known) {
                if (deps.has(k[0])) {
                    loader = k[1];
                    lv = deps.path(k[0]).asText();
                }
            }
            if (lv != null && !lv.matches("[0-9A-Za-z.+_-]+")) throw new IOException("Bad loader version " + lv);
            // Forge у .mrpack пишеться без версії Minecraft (47.3.0), у maven Forge повна (1.20.1-47.3.0)
            if ("forge".equals(loader) && lv != null && !lv.startsWith(mc + "-")) lv = mc + "-" + lv;

            String title = preferredTitle != null && !preferredTitle.trim().isEmpty() ? preferredTitle.trim()
                    : index.path("name").asText("Modrinth");
            String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
            if (slug.isEmpty()) slug = "pack";
            if (slug.length() > 40) slug = slug.substring(0, 40);
            String name = PREFIX + slug;
            File dir = new File(launcher.getInstancesDir(), name);
            for (int n = 2; dir.exists(); n++) {
                name = PREFIX + slug + "-" + n;
                dir = new File(launcher.getInstancesDir(), name);
            }
            com.gummer.launcher.install.Downloads.making(name); // 29.12.2026: у фоні список перечитується, а збірка ще не вся
            File content = new File(dir, "minecraft");
            content.mkdirs();
            try {
                JsonNode files = index.path("files");
                // 17.11.2026: 6 файлів одночасно (раніше по одному: модпак на 200 модів качався хвилинами); кожен
                // звіряється з sha1 і sha512, перша ж помилка зупиняє імпорт
                final java.util.List<JsonNode> todo = new java.util.ArrayList<JsonNode>();
                final ObjectNode manifest = MAPPER.createObjectNode();
                for (JsonNode f : files) {
                    if (!"unsupported".equals(f.path("env").path("client").asText(""))) todo.add(f);
                }
                final int total = todo.size();
                final java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
                long size = 0;
                for (JsonNode f : todo) {
                    long s = f.path("fileSize").asLong(0);
                    if (s <= 0) {
                        size = 0; // розмір не в усіх файлів: рахуємо лише штуки
                        break;
                    }
                    size += s;
                }
                filesTotal = total;
                bytesTotal = size;
                filesDone.set(0);
                bytesDone.set(0);
                filesPhase = true;
                // 16.12.2026: файли, які на CurseForge автор дозволяє лише з сайту: одним вікном «Скачай з CurseForge» після всіх
                final com.gummer.launcher.curseforge.CurseBrowse.SiteLater later = new com.gummer.launcher.curseforge.CurseBrowse.SiteLater();
                final java.util.Map<String, JsonNode> waiting = new java.util.concurrent.ConcurrentHashMap<String, JsonNode>();
                final java.util.Set<String> broken = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
                // 27.12.2026: той самий файл з іншої збірки гравця не качається вдруге
                final com.gummer.launcher.manage.SamePack.OnDisk disk = new com.gummer.launcher.manage.SamePack.OnDisk(launcher.getInstancesDir());
                final java.util.concurrent.atomic.AtomicInteger copied = new java.util.concurrent.atomic.AtomicInteger();
                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(16, // 24.11.2026: 6 -> 16, як HttpDownloader
                        com.gummer.launcher.install.Downloads.threads("mrpack-download"));
                try {
                    java.util.List<java.util.concurrent.Future<?>> jobs = new java.util.ArrayList<java.util.concurrent.Future<?>>();
                    for (final JsonNode f : todo) {
                        jobs.add(pool.submit(() -> {
                            String path = f.path("path").asText("");
                            File target = safe(content, path);
                            byte[] data = disk.get(f.path("fileSize").asLong(0), f.path("hashes").path("sha1").asText(null));
                            if (data != null) copied.incrementAndGet();
                            IOException last = null;
                            inFlight.add(path);
                            try {
                            if (data == null) for (JsonNode u : f.path("downloads")) {
                                URL url = new URL(u.asText());
                                if (!"https".equals(url.getProtocol()) || !HOSTS.contains(url.getHost().toLowerCase(Locale.ROOT))) {
                                    last = new IOException("Download host not allowed by the .mrpack format: " + url.getHost());
                                    continue;
                                }
                                try {
                                    byte[] got = fetch(url, active); // 24.11.2026: з повторами
                                    // 16.12.2026 (тікет #459): хеш звіряється тут, щоб не той файл з однієї адреси
                                    // перейшов до наступної адреси і CurseForge, а не зупинив увесь імпорт
                                    check(path, got, "SHA-1", f.path("hashes").path("sha1").asText(null));
                                    check(path, got, "SHA-512", f.path("hashes").path("sha512").asText(null));
                                    data = got;
                                    break;
                                } catch (IOException e) {
                                    last = e;
                                }
                            }
                            if (data == null) {
                                // 13.12.2026 (гаммер: «курсфордж має страхувати модрінт і навпаки, завжди і всюди»):
                                // адреса з модпака не віддала файл (прибрали з Modrinth чи GitHub): той самий файл
                                // (той самий sha1) з CurseForge, мод шукається за назвою файлу
                                File part = com.gummer.launcher.curseforge.CurseBrowse.fetchBySha1(0,
                                        f.path("hashes").path("sha1").asText(""), path, mc, target.getParentFile(), null, later); // 17.12.2026: з версією гри
                                if (part != null) {
                                    try {
                                        data = Files.readAllBytes(part.toPath());
                                    } finally {
                                        if (!part.delete()) part.deleteOnExit();
                                    }
                                }
                            }
                            } finally {
                                inFlight.remove(path);
                            }
                            if (data == null && later.has(f.path("hashes").path("sha1").asText(null))) {
                                waiting.put(path, f);
                                return null;
                            }
                            if (data == null && last != null && String.valueOf(last.getMessage()).endsWith(HASH_MISMATCH)) {
                                // 16.12.2026 (тікет #459): Modrinth віддає crashexploitfixer-neoforge-1.1.0+1.21.jar на
                                // байт довшим, ніж записано в ньому ж (і в модпаку), а на CurseForge того файлу немає.
                                // Чужий файл не ставимо, але й імпорт через нього не зупиняємо: збірка без нього і вікно
                                log.warning("Pack file " + path + " left out, no source gives the expected file: " + last.getMessage());
                                broken.add(path);
                                return null;
                            }
                            if (data == null) throw last != null ? last : new IOException("No download for " + path);
                            check(path, data, "SHA-1", f.path("hashes").path("sha1").asText(null));
                            check(path, data, "SHA-512", f.path("hashes").path("sha512").asText(null));
                            target.getParentFile().mkdirs();
                            Files.write(target.toPath(), data);
                            int n = done.incrementAndGet();
                            bytesDone.addAndGet(data.length);
                            filesDone.set(n);
                            lastPath = path;
                            status = "(" + n + "/" + total + ") " + path;
                            progress = (double) n / Math.max(1, total);
                            return null;
                        }));
                    }
                    for (java.util.concurrent.Future<?> j : jobs) {
                        try {
                            j.get();
                        } catch (java.util.concurrent.ExecutionException e) {
                            Throwable c = e.getCause();
                            if (c instanceof Exception) throw (Exception) c;
                            throw new IOException(c);
                        }
                    }
                } finally {
                    pool.shutdownNow();
                    filesPhase = false;
                }
                if (copied.get() > 0) log.info(copied.get() + " of " + total + " files taken from the builds already on this PC");
                if (!waiting.isEmpty()) {
                    java.util.Map<String, File> got = later.resolve(content, title);
                    for (java.util.Map.Entry<String, JsonNode> w : waiting.entrySet()) {
                        String sha1 = w.getValue().path("hashes").path("sha1").asText("").toLowerCase(Locale.ROOT);
                        File part = got.get(sha1);
                        if (part == null) throw new IOException("No download for " + w.getKey() + " (CurseForge site-only, not downloaded)");
                        byte[] data;
                        try {
                            data = Files.readAllBytes(part.toPath());
                        } finally {
                            if (!part.delete()) part.deleteOnExit();
                        }
                        check(w.getKey(), data, "SHA-1", w.getValue().path("hashes").path("sha1").asText(null));
                        check(w.getKey(), data, "SHA-512", w.getValue().path("hashes").path("sha512").asText(null));
                        File target = safe(content, w.getKey());
                        target.getParentFile().mkdirs();
                        Files.write(target.toPath(), data);
                    }
                }
                // 25.11.2026: моди CurseForge з нашого експорту (MrpackExport.CF_FILE): проект і файл, ставляться через
                // API CurseForge, як у zip-збірках CurseForge
                final java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> cfTodo =
                        new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.FileInfo>();
                final java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> cfBlockedFiles =
                        new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.Blocked>();
                ZipEntry cfe = zip.getEntry(MrpackExport.CF_FILE);
                if (cfe != null) {
                    JsonNode cf;
                    try (InputStream in = zip.getInputStream(cfe)) {
                        cf = MAPPER.readTree(in);
                    }
                    java.util.List<Integer> ids = new java.util.ArrayList<Integer>();
                    for (JsonNode f : cf.path("files")) {
                        int id = f.path("fileID").asInt(0);
                        if (id > 0 && !ids.contains(id)) ids.add(id);
                    }
                    if (!ids.isEmpty()) cfDownload(launcher, ids, content, cfTodo, cfBlockedFiles);
                }
                status = com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.overrides");
                progress = -1;
                java.util.List<String> extracted = new java.util.ArrayList<String>();
                extract(zip, "overrides/", content, extracted);
                extract(zip, "client-overrides/", content, extracted);
                PackExtras.install(this, launcher, content, cfTodo, cfBlockedFiles); // 26.12.2026 (тікети #696, #699)
                cfBlocked(title, cfBlockedFiles);
                if (!broken.isEmpty()) brokenNotice(title, broken);
                for (JsonNode f : todo) {
                    if (broken.contains(f.path("path").asText(""))) continue;
                    ObjectNode e = manifest.putObject(f.path("path").asText("").replace('\\', '/'));
                    e.put("sha1", f.path("hashes").path("sha1").asText(""));
                    String project = projectOf(f);
                    if (project != null) e.put("project", project);
                }
                com.fasterxml.jackson.databind.node.ArrayNode cfMissing = MAPPER.createArrayNode();
                cfManifest(manifest, cfMissing, cfTodo, cfBlockedFiles);
                for (String path : extracted) {
                    ObjectNode e = manifest.putObject(path);
                    e.put("sha1", sha1(new File(content, path)));
                }
                ObjectNode filesInfo = MAPPER.createObjectNode();
                filesInfo.set("files", manifest);
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, FILES), filesInfo);

                ObjectNode info = MAPPER.createObjectNode();
                info.put("name", title);
                info.put("mc", mc);
                info.put("loader", loader);
                if (lv != null) info.put("loaderVersion", lv);
                info.put("versionId", index.path("versionId").asText(""));
                if (preferredVersionId != null) info.put("mrVersionId", preferredVersionId);
                if (preferredVersionNumber != null) info.put("versionNumber", preferredVersionNumber);
                if (hub != null) HubPack.write(info, hub.id, hub.ver, hub.by.nick);
                if (host != null) HostPack.write(info, host.id, host.code, host.rev);
                info.put("file", mrpack.getName());
                if (projectId != null) info.put("projectId", projectId);
                if (cfMissing.size() > 0) info.set("missing", cfMissing);
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, INFO), info);
                forgetInfo(dir);
                // 03.12.2026: номер збірки з нашого експорту (BuildId): імпортована копія та сама збірка
                ZipEntry be = zip.getEntry(com.gummer.launcher.account.BuildId.ZIP_ENTRY);
                if (be != null) {
                    try (InputStream in = zip.getInputStream(be)) {
                        com.gummer.launcher.account.BuildId.setQuietly(dir, MAPPER.readTree(in).path("id").asText(""));
                    } catch (IOException ex) {
                        log.info("Build id in " + mrpack.getName() + " is unreadable: " + ex);
                    }
                }
                if (host == null) fillDeps(dir, name, title); // набір модів сервера ГК хоста не змінюємо
            } catch (Exception e) {
                deleteTree(dir);
                throw e;
            }
            log.info("Imported " + mrpack.getName() + " as " + name + " (Minecraft " + mc + ", " + loader + " " + lv + ")");
            return name;
        }
    }

    /** 26.12.2026: обов'язкові моди, яких немає в самому модпаку ({@link com.gummer.launcher.manage.PackDeps}). */
    private void fillDeps(File dir, String name, String title) throws InterruptedException {
        com.skcraft.launcher.Instance in = new com.skcraft.launcher.Instance();
        in.setName(name);
        in.setTitle(title);
        in.setDir(dir);
        progress = -1;
        com.gummer.launcher.manage.PackDeps.fill(in, java.util.Collections.<String>emptySet(), s -> status = s);
    }

    /**
     * 03.12.2026 (тікет #198, власник: «а чому просто не імпортувати його і без опису збірки?»): zip, у якому немає ні
     * {@code modrinth.index.json}, ні {@code manifest.json}. Розпаковуємо в тимчасову теку і віддаємо імпорту з інших
     * лаунчерів ({@link com.gummer.launcher.manage.LauncherImport#detect}): експорт Prism, MultiMC, ATLauncher чи
     * CurseForge App він впізнає сам, а для голої теки з модами (чи файлів сервера модпака) версію гри і завантажувач
     * визначає з модів. Нічого не впізнали: зрозуміле повідомлення гравцю, а не «Not a Modrinth modpack».
     */
    private String importLoose(Launcher launcher, ZipFile zip, File source) throws Exception {
        File tmp = new File(launcher.getTemporaryDir(), "zip-import-" + System.currentTimeMillis());
        try {
            status = com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.unpacking");
            progress = -1;
            java.util.List<? extends ZipEntry> all = java.util.Collections.list(zip.entries());
            long size = 0;
            for (ZipEntry e : all) if (e.getSize() > 0) size += e.getSize();
            com.gummer.launcher.install.DiskSpaceException.check(launcher.getTemporaryDir(), size);
            int n = 0;
            for (ZipEntry e : all) {
                n++;
                String path = e.getName().replace('\\', '/');
                if (path.startsWith("__MACOSX/")) continue;
                File target = safe(tmp, path);
                if (e.isDirectory()) {
                    target.mkdirs();
                    continue;
                }
                target.getParentFile().mkdirs();
                try (InputStream in = zip.getInputStream(e)) {
                    Files.copy(in, target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                progress = (double) n / Math.max(1, all.size());
            }
            String title = source.getName().replaceFirst("(?i)\\.(zip|mrpack)$", "");
            if (preferredTitle != null && !preferredTitle.trim().isEmpty()) title = preferredTitle.trim();
            com.gummer.launcher.manage.LauncherImport.Found found = null;
            for (com.gummer.launcher.manage.LauncherImport.Found f : com.gummer.launcher.manage.LauncherImport.detect(tmp)) {
                if (f.problem == null) {
                    found = f;
                    break;
                }
            }
            if (found == null) {
                throw new com.skcraft.launcher.LauncherException("No modpack in " + source.getName(),
                        com.skcraft.launcher.util.SharedLocale.tr("mrpack.notPack", source.getName()));
            }
            // назва теки (zip-import-...) чи «minecraft» нічого не каже: назва файлу
            if (found.title == null || found.title.startsWith("zip-import-") || found.loose) found.title = title;
            status = com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.overrides");
            String name = new com.gummer.launcher.manage.LauncherImport().importOne(launcher, found, true);
            // звідки збірка: сам zip, а не тимчасова тека, якої вже не буде
            File infoFile = new File(new File(launcher.getInstancesDir(), name), INFO);
            JsonNode info = MAPPER.readTree(infoFile);
            if (info instanceof ObjectNode) {
                ((ObjectNode) info).put("importedPath", source.getAbsolutePath());
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(infoFile, info);
                forgetInfo(infoFile.getParentFile());
            }
            log.info("Imported " + source.getName() + " (no modpack index: " + found + ") as " + name);
            return name;
        } finally {
            deleteTree(tmp);
        }
    }

    /** Тека гри чи збірки з іншого лаунчера, вибрана замість архіву: {@link com.gummer.launcher.manage.LauncherImport}. */
    private String importFolder(Launcher launcher, File dir) throws Exception {
        com.gummer.launcher.manage.LauncherImport.Found found = null;
        for (com.gummer.launcher.manage.LauncherImport.Found f : com.gummer.launcher.manage.LauncherImport.detect(dir)) {
            if (f.problem == null) {
                found = f;
                break;
            }
        }
        if (found == null) {
            throw new com.skcraft.launcher.LauncherException("No modpack in folder " + dir,
                    com.skcraft.launcher.util.SharedLocale.tr("mrpack.notPackFolder", dir.getName()));
        }
        if (found.title == null || found.loose) found.title = dir.getName();
        status = com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.overrides");
        String name = new com.gummer.launcher.manage.LauncherImport().importOne(launcher, found, true);
        log.info("Imported folder " + dir + " (" + found + ") as " + name);
        return name;
    }

    /**
     * 1.40.0 (24.11.2026): zip-збірка CurseForge. {@code manifest.json}: версія Minecraft, завантажувач
     * ({@code forge-47.2.0}, {@code neoforge-21.1.77}, {@code fabric-0.16.5}, {@code quilt-0.26.0}), список
     * {@code projectID}/{@code fileID} і тека {@code overrides}. Дані файлів через наш проксі ({@link
     * com.gummer.launcher.curseforge.CurseForge#lookup}), файли напряму з CDN CurseForge з перевіркою sha1. Заборонені
     * автором для сторонніх лаунчерів файли гравець качає з сайту сам (вікно, яке малює launcher-flat), лаунчер бере їх з
     * «Завантажень». Чого гравець так і не скачав, записано в {@code mrpack.json} ({@code missing}).
     */
    private String importCurseForge(Launcher launcher, ZipFile zip, File source, String projectId) throws Exception {
        JsonNode m;
        try (InputStream in = zip.getInputStream(zip.getEntry("manifest.json"))) {
            m = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(in));
        }
        if (!"minecraftModpack".equals(m.path("manifestType").asText("minecraftModpack"))) {
            throw new IOException("Not a CurseForge Minecraft modpack");
        }
        String mc = m.path("minecraft").path("version").asText(null);
        if (mc == null || !mc.matches("[0-9A-Za-z._-]+")) throw new IOException("The modpack has no Minecraft version");
        String loader = "vanilla", lv = null;
        JsonNode chosen = null;
        for (JsonNode l : m.path("minecraft").path("modLoaders")) {
            if (chosen == null || l.path("primary").asBoolean(false)) chosen = l;
        }
        if (chosen != null) {
            String id = chosen.path("id").asText("");
            int dash = id.indexOf('-');
            if (dash <= 0) throw new IOException("Unknown mod loader " + id);
            String kind = id.substring(0, dash).toLowerCase(Locale.ROOT);
            lv = id.substring(dash + 1);
            switch (kind) {
                case "forge":
                    loader = "forge";
                    if (!lv.startsWith(mc + "-")) lv = mc + "-" + lv;
                    break;
                case "neoforge":
                    loader = "neoforge";
                    break;
                case "fabric":
                    loader = "fabric";
                    break;
                case "quilt":
                    loader = "quilt";
                    break;
                default:
                    throw new IOException("Unknown mod loader " + id);
            }
            if (!lv.matches("[0-9A-Za-z.+_-]+")) throw new IOException("Bad loader version " + lv);
        }

        String title = preferredTitle != null && !preferredTitle.trim().isEmpty() ? preferredTitle.trim()
                : m.path("name").asText("CurseForge").trim();
        if (title.isEmpty()) title = "CurseForge";
        String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) slug = "curseforge";
        if (slug.length() > 40) slug = slug.substring(0, 40);
        String name = PREFIX + slug;
        File dir = new File(launcher.getInstancesDir(), name);
        for (int n = 2; dir.exists(); n++) {
            name = PREFIX + slug + "-" + n;
            dir = new File(launcher.getInstancesDir(), name);
        }
        com.gummer.launcher.install.Downloads.making(name);
        final File content = new File(dir, "minecraft");
        content.mkdirs();
        try {
            java.util.List<Integer> ids = new java.util.ArrayList<Integer>();
            for (JsonNode f : m.path("files")) {
                // required: false - необов'язковий файл, який автор збірки вимкнув; CurseForge App його теж не ставить
                if (!f.path("required").asBoolean(true)) continue;
                int id = f.path("fileID").asInt(0);
                if (id > 0 && !ids.contains(id)) ids.add(id);
            }
            final java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> todo =
                    new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.FileInfo>();
            final java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked =
                    new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.Blocked>();
            cfDownload(launcher, ids, content, todo, blocked);

            status = com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.overrides");
            progress = -1;
            String overrides = m.path("overrides").asText("overrides").replace('\\', '/');
            if (overrides.isEmpty()) overrides = "overrides";
            java.util.List<String> extracted = new java.util.ArrayList<String>();
            extract(zip, overrides.endsWith("/") ? overrides : overrides + "/", content, extracted);

            int fromModrinth = cfBlocked(title, blocked);

            ObjectNode manifest = MAPPER.createObjectNode();
            com.fasterxml.jackson.databind.node.ArrayNode missing = MAPPER.createArrayNode();
            cfManifest(manifest, missing, todo, blocked);
            for (String path : extracted) {
                ObjectNode e = manifest.putObject(path);
                e.put("sha1", sha1(new File(content, path)));
            }
            ObjectNode filesInfo = MAPPER.createObjectNode();
            filesInfo.set("files", manifest);
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, FILES), filesInfo);

            ObjectNode info = MAPPER.createObjectNode();
            info.put("name", title);
            info.put("mc", mc);
            info.put("loader", loader);
            if (lv != null) info.put("loaderVersion", lv);
            info.put("source", "curseforge");
            // 1.40.0: зі сторінки CurseForge лаунчера «cf-<id>» (як projectId Modrinth: «Встановлено», «Грати»)
            if (projectId != null) info.put("projectId", projectId);
            if (preferredVersionId != null) info.put("cfFileId", preferredVersionId);
            info.put("versionNumber", preferredVersionNumber != null ? preferredVersionNumber : m.path("version").asText(""));
            info.put("author", m.path("author").asText(""));
            info.put("file", source.getName());
            if (missing.size() > 0) info.set("missing", missing);
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, INFO), info);
            forgetInfo(dir);
            log.info("Imported CurseForge pack " + source.getName() + " as " + name + " (Minecraft " + mc + ", " + loader
                    + " " + lv + ", " + todo.size() + " files, " + blocked.size() + " blocked by authors (" + fromModrinth
                    + " of them from Modrinth by sha1), "
                    + missing.size() + " still missing)");
            fillDeps(dir, name, title);
        } catch (Exception e) {
            deleteTree(dir);
            throw e;
        }
        return name;
    }

    /**
     * Файли CurseForge за ID: дані через проксі, дозволені качаються в {@code content} (16 потоків, sha1 і розмір) і
     * йдуть у {@code todo}, заборонені автором у {@code blocked} (їх далі {@link #cfBlocked}). 25.11.2026: винесено з
     * {@link #importCurseForge}, щоб тим самим кодом ставити моди CurseForge з нашого експорту .mrpack.
     */
    private void cfDownload(Launcher launcher, java.util.List<Integer> ids, final File content,
                            final java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> todo,
                            final java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked) throws Exception {
        cfDownload(launcher, ids, content, todo, blocked, false);
    }

    /** 26.12.2026: з {@code skipGone} файли, яких на CurseForge вже немає, пропускаються ({@link PackExtras}). */
    void cfDownload(Launcher launcher, java.util.List<Integer> ids, final File content,
                    final java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> todo,
                    final java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked, boolean skipGone) throws Exception {
        {
            status = com.skcraft.launcher.util.SharedLocale.tr("curseforge.status.lookup", ids.size());
            progress = -1;
            java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> infos = ids.isEmpty()
                    ? new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.FileInfo>()
                    : com.gummer.launcher.curseforge.CurseForge.lookup(launcher, ids, skipGone);
            long size = 0;
            for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : infos) {
                File target = safe(content, i.folder() + "/" + i.fileName);
                if (i.downloadUrl == null) {
                    blocked.add(new com.gummer.launcher.curseforge.CurseForge.Blocked(i, target));
                } else {
                    todo.add(i);
                    size += Math.max(0, i.length);
                }
            }
            final int total = todo.size();
            final java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
            // 25.12.2026 (тікет #669): один прибраний з CurseForge файл зривав усю збірку («IOException» у вікні «Друзі»)
            final java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> gone = java.util.Collections.synchronizedList(new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.FileInfo>());
            filesTotal = total;
            bytesTotal = size;
            filesDone.set(0);
            bytesDone.set(0);
            filesPhase = true;
            final com.gummer.launcher.manage.SamePack.OnDisk disk = new com.gummer.launcher.manage.SamePack.OnDisk(launcher.getInstancesDir()); // 27.12.2026
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(16, // 24.11.2026: 6 -> 16, як HttpDownloader
                    com.gummer.launcher.install.Downloads.threads("curseforge-download"));
            try {
                java.util.List<java.util.concurrent.Future<?>> jobs = new java.util.ArrayList<java.util.concurrent.Future<?>>();
                for (final com.gummer.launcher.curseforge.CurseForge.FileInfo i : todo) {
                    jobs.add(pool.submit(() -> {
                        String path = i.folder() + "/" + i.fileName;
                        File target = safe(content, path);
                        byte[] data = disk.get(i.length, i.sha1);
                        inFlight.add(path);
                        try {
                            if (data == null) data = fetch(com.gummer.launcher.curseforge.CurseForge.fileUrl(i.downloadUrl), active); // 24.11.2026: з повторами
                        } catch (IOException e) {
                            if (!com.gummer.launcher.curseforge.CurseForge.gone(e)) throw e;
                            log.warning("CurseForge no longer has " + path + ": " + e.getMessage());
                            gone.add(i);
                            return null;
                        } finally {
                            inFlight.remove(path);
                        }
                        check(path, data, "SHA-1", i.sha1);
                        // без sha1 (буває в CurseForge) звіряємо хоча б розмір
                        if (i.length > 0 && data.length != i.length) {
                            throw new IOException(path + ": size " + data.length + " instead of " + i.length);
                        }
                        target.getParentFile().mkdirs();
                        Files.write(target.toPath(), data);
                        int n = done.incrementAndGet();
                        bytesDone.addAndGet(data.length);
                        filesDone.set(n);
                        lastPath = path;
                        status = "(" + n + "/" + total + ") " + path;
                        progress = (double) n / Math.max(1, total);
                        return null;
                    }));
                }
                for (java.util.concurrent.Future<?> j : jobs) {
                    try {
                        j.get();
                    } catch (java.util.concurrent.ExecutionException e) {
                        Throwable c = e.getCause();
                        if (c instanceof Exception) throw (Exception) c;
                        throw new IOException(c);
                    }
                }
            } finally {
                pool.shutdownNow();
                filesPhase = false;
            }
            for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : gone) { // далі cfBlocked: Modrinth, «Завантаження», вікно
                todo.remove(i);
                com.gummer.launcher.curseforge.CurseForge.Blocked b = new com.gummer.launcher.curseforge.CurseForge.Blocked(i, safe(content, i.folder() + "/" + i.fileName));
                b.gone = true;
                blocked.add(b);
            }
        }
    }

    /**
     * Заборонені автором файли CurseForge: спершу точні копії на Modrinth за sha1, потім те, що гравець уже колись
     * качав («Завантаження»), потім вікно з браузером. Повертає, скільки взято з Modrinth. 25.11.2026: винесено з
     * {@link #importCurseForge}.
     */
    /** 09.12.2026: і для оновлення збірки CurseForge ({@link MrpackUpdate}). */
    int cfBlocked(String title, java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked) throws InterruptedException {
        int fromModrinth = 0;
        if (!blocked.isEmpty()) {
            // 1.40.0: спершу точні копії на Modrinth за sha1 (той самий файл, без браузера)
            fromModrinth = takeFromModrinth(blocked);
        }
        if (!blocked.isEmpty()) {
            // спершу те, що гравець уже колись качав (збірку ставлять вдруге), потім вікно
            com.gummer.launcher.curseforge.CurseForge.pickup(blocked, com.gummer.launcher.curseforge.CurseForge.downloadDirs());
            boolean left = false;
            for (com.gummer.launcher.curseforge.CurseForge.Blocked b : blocked) left |= !b.isDone();
            com.gummer.launcher.curseforge.CurseForge.BlockedHandler h = com.gummer.launcher.curseforge.CurseForge.blockedHandler();
            if (left && h != null) {
                // у вікні лише те, чого немає ні на Modrinth, ні в «Завантаженнях»
                java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> rest =
                        new java.util.ArrayList<com.gummer.launcher.curseforge.CurseForge.Blocked>();
                for (com.gummer.launcher.curseforge.CurseForge.Blocked b : blocked) if (!b.isDone()) rest.add(b);
                status = com.skcraft.launcher.util.SharedLocale.tr("curseforge.status.blocked", rest.size());
                h.resolve(title, rest);
            }
        }
        return fromModrinth;
    }

    /** Файли CurseForge у {@value #FILES} (поставлені) і в {@code missing} (так і не скачані). 25.11.2026: винесено. */
    static void cfManifest(ObjectNode manifest, com.fasterxml.jackson.databind.node.ArrayNode missing,
                                   java.util.List<com.gummer.launcher.curseforge.CurseForge.FileInfo> todo,
                                   java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked) {
        for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : todo) {
            ObjectNode e = manifest.putObject(i.folder() + "/" + i.fileName);
            e.put("sha1", i.sha1 != null ? i.sha1 : "");
            e.put("curseforge", i.modId);
        }
        for (com.gummer.launcher.curseforge.CurseForge.Blocked b : blocked) {
            if (b.isDone()) {
                ObjectNode e = manifest.putObject(b.file.folder() + "/" + b.file.fileName);
                e.put("sha1", b.file.sha1 != null ? b.file.sha1 : "");
                e.put("curseforge", b.file.modId);
                if (b.modrinthProject != null) e.put("modrinth", b.modrinthProject);
            } else {
                ObjectNode x = missing.addObject();
                x.put("name", b.file.title());
                x.put("file", b.file.folder() + "/" + b.file.fileName);
                x.put("page", b.file.downloadPage());
                x.put("sha1", b.file.sha1 != null ? b.file.sha1 : "");
                x.put("length", b.file.length);
            }
        }
    }

    private static void extract(ZipFile zip, String prefix, File content, java.util.List<String> paths) throws IOException {
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (e.isDirectory() || !e.getName().startsWith(prefix)) continue;
            String rel = e.getName().substring(prefix.length());
            File target = safe(content, rel);
            target.getParentFile().mkdirs();
            try (InputStream in = zip.getInputStream(e)) {
                Files.copy(in, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            if (paths != null && !paths.contains(rel)) paths.add(rel);
        }
    }

    /** Проєкт Modrinth файлу модпака з адреси {@code https://cdn.modrinth.com/data/<проєкт>/versions/...}, або null. */
    static String projectOf(JsonNode file) {
        for (JsonNode u : file.path("downloads")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^https://cdn\\.modrinth\\.com/data/([A-Za-z0-9]+)/").matcher(u.asText(""));
            if (m.find()) return m.group(1);
        }
        return null;
    }

    static String sha1(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Шлях лише всередині теки гри (без .., без абсолютних шляхів). */
    static File safe(File base, String rel) throws IOException {
        if (rel.isEmpty() || rel.startsWith("/") || rel.startsWith("\\") || rel.contains(":")) {
            throw new IOException("Bad path in the modpack: " + rel);
        }
        File f = new File(base, rel).getCanonicalFile();
        if (!f.toPath().startsWith(base.getCanonicalFile().toPath())) throw new IOException("Bad path in the modpack: " + rel);
        return f;
    }

    /** 24.11.2026: скільки разів пробувати один файл збірки (перша спроба і два повтори). */
    private static final int FETCH_TRIES = 3;
    /**
     * 24.11.2026: повтори всіх збірок разом ідуть не більше ніж у 4 з'єднання. Перша спроба качає в 16 потоків, а файл
     * не скачався, найчастіше, на слабкому чи нестабільному зв'язку, де 16 одночасних з'єднань лише душать канал.
     */
    private static final java.util.concurrent.Semaphore RETRY_SLOTS = new java.util.concurrent.Semaphore(4);
    private static final java.util.regex.Pattern HTTP_CODE = java.util.regex.Pattern.compile("got (\\d{3})");

    /**
     * 24.11.2026: файл збірки з повторами. До цього один обрив будь-якого з сотень файлів зривав установку або
     * оновлення всього модпака (з 16 потоками це стало б імовірніше). Повтор через 3 і 6 с, у слот {@link #RETRY_SLOTS};
     * 4xx (крім 408 і 429) не повторюється: файлу там немає чи доступ заборонено. Скасування (переривання потоку) не
     * повторюється.
     *
     * @param active запити, що качаються зараз (для швидкості в рядку прогресу), або null
     */
    /**
     * 1.40.0: заборонені на CurseForge файли збірки, які автор виклав і на Modrinth (точно той самий файл за sha1),
     * качаються звідти (cdn.modrinth.com, звірка sha512 і sha1). Не вийшло: файл лишається для вікна. Повертає, скільки
     * взято.
     */
    private int takeFromModrinth(java.util.List<com.gummer.launcher.curseforge.CurseForge.Blocked> blocked) throws InterruptedException {
        java.util.List<String> hashes = new java.util.ArrayList<String>();
        for (com.gummer.launcher.curseforge.CurseForge.Blocked b : blocked) if (b.file.sha1 != null) hashes.add(b.file.sha1);
        if (hashes.isEmpty()) return 0;
        status = com.skcraft.launcher.util.SharedLocale.tr("curseforge.status.modrinth", hashes.size());
        progress = -1;
        java.util.Map<String, com.gummer.launcher.curseforge.CurseForge.ModrinthCopy> copies =
                com.gummer.launcher.curseforge.CurseForge.modrinthCopies(hashes);
        int taken = 0;
        for (com.gummer.launcher.curseforge.CurseForge.Blocked b : blocked) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            com.gummer.launcher.curseforge.CurseForge.ModrinthCopy c = b.file.sha1 == null ? null
                    : copies.get(b.file.sha1.toLowerCase(java.util.Locale.ROOT));
            if (c == null) continue;
            try {
                byte[] data = fetch(new URL(c.url), null);
                check(b.target.getName(), data, "SHA-512", c.sha512);
                check(b.target.getName(), data, "SHA-1", b.file.sha1);
                b.target.getParentFile().mkdirs();
                Files.write(b.target.toPath(), data);
                b.modrinthProject = c.projectId;
                b.markDone();
                taken++;
                status = "(Modrinth " + taken + ") " + b.file.folder() + "/" + b.file.fileName;
            } catch (IOException e) {
                log.info("CurseForge file " + b.file.fileName + " from Modrinth failed, left for the browser: " + e);
            }
        }
        log.info("CurseForge pack: " + taken + " of " + blocked.size() + " author-restricted files taken from Modrinth by sha1");
        return taken;
    }

    public static byte[] fetch(URL url, java.util.Collection<HttpRequest> active) throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < FETCH_TRIES; attempt++) {
            if (attempt > 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                Thread.sleep(attempt * 3000L);
                RETRY_SLOTS.acquire();
            }
            HttpRequest req = HttpRequest.get(url);
            if (active != null) active.add(req);
            try {
                return req.execute().expectResponseCode(200).returnContent().asBytes();
            } catch (IOException e) {
                last = e;
                java.util.regex.Matcher m = HTTP_CODE.matcher(String.valueOf(e.getMessage()));
                if (m.find()) {
                    int code = Integer.parseInt(m.group(1));
                    if (code >= 400 && code < 500 && code != 408 && code != 429) throw e;
                }
                if (Thread.currentThread().isInterrupted()) throw e;
                log.info("Retrying " + url + " (" + (attempt + 1) + " of " + FETCH_TRIES + "): " + e);
            } finally {
                if (active != null) active.remove(req);
                if (attempt > 0) RETRY_SLOTS.release();
            }
        }
        throw last;
    }

    static final String HASH_MISMATCH = " does not match";

    /** 16.12.2026 (тікет #459): файли, яких жодне джерело не віддало таким, як записано в збірці, гравцю одним вікном. */
    private static void brokenNotice(String title, java.util.Collection<String> paths) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (String p : paths) names.add(p.substring(p.lastIndexOf('/') + 1));
        java.util.Collections.sort(names);
        if (java.awt.GraphicsEnvironment.isHeadless()) return;
        com.skcraft.launcher.swing.SwingHelper.showMessageDialog(null,
                com.skcraft.launcher.util.SharedLocale.tr("mrpack.brokenFiles", title, String.join(", ", names)),
                com.skcraft.launcher.util.SharedLocale.tr("mrpack.progressTitle"), null, javax.swing.JOptionPane.WARNING_MESSAGE);
    }

    static void check(String path, byte[] data, String algo, String expected) throws IOException {
        if (expected == null || expected.isEmpty()) return;
        try {
            byte[] d = MessageDigest.getInstance(algo).digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            if (!sb.toString().equalsIgnoreCase(expected)) throw new IOException(path + ": " + algo + HASH_MISMATCH);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * 23.12.2026: «Скасувати» натиснуто, коли збірка щойно склалась (далі йшли іконка і фон): гравець скасував, тож
     * нової збірки в списку бути не повинно.
     */
    public static void dropIfCancelled(Launcher launcher, String name) throws InterruptedException {
        if (!Thread.currentThread().isInterrupted()) return;
        deleteTree(new File(launcher.getInstancesDir(), name));
        log.info("Import cancelled at the very end, " + name + " removed");
        throw new InterruptedException();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    @Override
    public double getProgress() {
        HttpRequest w = watched;
        if (w != null) return w.getProgress();
        if (filesPhase && bytesTotal > 0) return Math.min(1.0, bytesNow() / (double) bytesTotal);
        return progress;
    }

    @Override
    public String getStatus() {
        double mb = 1024.0 * 1024.0;
        HttpRequest w = watched;
        if (w != null) {
            long read = w.getReadBytes(), len = w.getContentLength();
            if (len > 0) return com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.packFile", read / mb, len / mb);
            if (read > 0) return com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.packFileNoTotal", read / mb);
            return com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.connecting");
        }
        if (filesPhase) {
            String head = bytesTotal > 0
                    ? com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.files", filesDone.get(), filesTotal, bytesNow() / mb, bytesTotal / mb)
                    : com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.filesNoSize", filesDone.get(), filesTotal);
            long b = bytesNow(), t = System.currentTimeMillis();
            synchronized (this) {
                if (speedAt == 0) {
                    speedAt = t;
                    speedBytes = b;
                } else if (t - speedAt >= 1500) {
                    speed = (b - speedBytes) / mb / ((t - speedAt) / 1000.0);
                    speedAt = t;
                    speedBytes = b;
                }
            }
            if (speed >= 0) head += " · " + com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.speed", speed);
            java.util.List<String> now = new java.util.ArrayList<String>(inFlight);
            if (now.isEmpty()) {
                String p = lastPath;
                return p.isEmpty() ? head : head + "\n" + p;
            }
            java.util.Collections.sort(now);
            StringBuilder sb = new StringBuilder(head).append('\n')
                    .append(com.skcraft.launcher.util.SharedLocale.tr("mrpack.status.parallel", now.size()));
            for (String p : now) sb.append('\n').append(p);
            return sb.toString();
        }
        return status;
    }
}
