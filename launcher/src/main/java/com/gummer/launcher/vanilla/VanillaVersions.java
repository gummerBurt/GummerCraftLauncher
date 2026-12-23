/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.vanilla;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.model.minecraft.VersionManifest;
import com.skcraft.launcher.model.modpack.Manifest;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Вкладка Vanilla (з 1.32): чисті версії Minecraft прямо з маніфесту Mojang, без модів і без нашого CDN.
 * Кожна версія це звичайний пак лаунчера з назвою {@code vanilla-<версія>} (тека {@code instances/vanilla-1.21.4}),
 * бібліотеки, ресурси і клієнт ті самі, що у модпаків (спільні {@code libraries/}, {@code assets/}, {@code versions/}).
 * Замість маніфесту модпака з CDN маніфест збирається на місці з JSON версії від Mojang
 * ({@link #buildManifest}), далі встановлення і запуск ідуть звичайним шляхом.
 */
public final class VanillaVersions {

    public static final String PREFIX = "vanilla-";
    public static final String GROUP = "vanilla";
    /** Найстаріший реліз для завантажувачів: 1.7.10 (у Mojang дата 14.05.2014; старий Forge). */
    private static final String OLDEST_LOADER_TIME = "2014-05-01";

    private static final Logger log = Logger.getLogger(VanillaVersions.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();

    /** Реліз зі списку Mojang. */
    public static final class Release {
        public final String id;
        public final String url;
        /**
         * «Музей» (з 16.11.2026): pre-classic, Classic, Indev, Infdev, Alpha, Beta і релізи старіші за 1.7.10.
         * Лише у Vanilla, без завантажувачів. Версії до 1.6 запускаються без звуків: їм треба ассети в
         * {@code <гра>/resources} ({@code map_to_resources}), цього лаунчер свідомо не робить.
         */
        public final boolean museum;
        /**
         * 17.11.2026: снапшот, пре-реліз чи кандидат у реліз (у Mojang тип {@code snapshot}). Лише у Vanilla, без
         * завантажувачів і без фільтра версій Modrinth.
         */
        public final boolean snapshot;
        /**
         * Чи показувати у списку Vanilla. З 14.12.2026 усі версії, і старі снапшоти теж (у групі «Снапшоти», див.
         * {@link #oldSnapshotTarget}); до того лише новіші за останній реліз.
         */
        public final boolean listed;
        /** 13.12.2026: першоквітнева жартівлива версія Mojang ({@link #APRIL}). */
        public final boolean aprilFools;

        Release(String id, String url, boolean museum, boolean snapshot, boolean listed) {
            this(id, url, museum, snapshot, listed, false);
        }

        Release(String id, String url, boolean museum, boolean snapshot, boolean listed, boolean aprilFools) {
            this.id = id;
            this.url = url;
            this.museum = museum;
            this.snapshot = snapshot;
            this.listed = listed;
            this.aprilFools = aprilFools;
        }
    }

    /**
     * 13.12.2026 (гаммер: «у ваніль хочу додати можливість вибору першоквітневих версій окремо ... сортуємо їх по часу
     * виходу, позначаємо іншим кольором та людською назвою»): першоквітневі жартівливі версії Mojang (id -> рік). У
     * маніфесті вони звичайні {@code snapshot}, і як старі снапшоти не показувались. Розпізнаються лише за цим переліком,
     * не за датою: 1 квітня виходять і звичайні версії (26.1.1 01.04.2026). Новий жарт: дописати сюди і назву в lang
     * ({@code vanilla.april.<id>}, пробіли в id як «_»). «2.0» (2013) у маніфесті Mojang немає.
     */
    static final java.util.Map<String, Integer> APRIL = new java.util.LinkedHashMap<String, Integer>();

    static {
        APRIL.put("25w14craftmine", 2025);
        APRIL.put("24w14potato", 2024);
        APRIL.put("23w13a_or_b", 2023);
        APRIL.put("22w13oneblockatatime", 2022);
        APRIL.put("20w14infinite", 2020);
        APRIL.put("3D Shareware v1.34", 2019);
        APRIL.put("1.RV-Pre1", 2016);
        APRIL.put("15w14a", 2015);
    }

    /** Порядок першоквітневих версій (назва паку -> 0 для найновішої), як у маніфесті Mojang, тобто за часом виходу. */
    private static volatile java.util.Map<String, Integer> aprilOrder = java.util.Collections.emptyMap();

    /** Порядок «музею» з маніфесту Mojang (назва паку -> 0 для найновішої), для сортування списку. */
    private static volatile java.util.Map<String, Integer> museumOrder = java.util.Collections.emptyMap();

    /**
     * 17.11.2026 (власник: «додай також ванільні снапшоти ... завжди між версіями - після останньої стабільної
     * версії»): снапшоти, новіші за останній реліз (назва паку -> 0 для найновішого), і сам цей реліз. У списку
     * вони стоять одразу під ним, від новішого до старішого.
     */
    private static volatile java.util.Map<String, Integer> snapshotOrder = java.util.Collections.emptyMap();
    /**
     * 14.12.2026 (гаммер: «додай в список версій ванільної гри всі старі снапшоти на галочку ... в списку снапшотів зроби
     * мінімальний порядок: рік виходу, напис до якої ті снапшоти версії»): усі снапшоти з маніфесту, а не лише новіші за
     * останній реліз. Назва паку -> реліз, за яким снапшот стоїть у списку: для актуальних останній реліз (як і раніше),
     * для старих той реліз, до якого вони вийшли (24w14a -> 1.20.5).
     */
    private static volatile java.util.Map<String, String> snapshotBases = java.util.Collections.emptyMap();
    /** 14.12.2026: лише старі снапшоти (вийшли до релізу): назва паку -> реліз, до якого вони. Їх ховає група «Снапшоти». */
    private static volatile java.util.Map<String, String> snapshotTargets = java.util.Collections.emptyMap();
    /** 14.12.2026: реліз -> роки виходу його снапшотів («2024» чи «2023-2024»). */
    private static volatile java.util.Map<String, String> snapshotYears = java.util.Collections.emptyMap();
    /** 14.12.2026: id з пробілом («1.14 Pre-Release 5»): назва теки без пробілів (нижній регістр) -> id Mojang. */
    private static volatile java.util.Map<String, String> spacedIds = java.util.Collections.emptyMap();

    private VanillaVersions() {
    }

    /**
     * Місце версії в «музеї» (0 найновіша) або -1, якщо це не музейна версія чи список ще не завантажений.
     * Номери з назв тут не годяться: Beta 1.7.3 стала б поруч з релізом 1.7.3, а rd-20090515 вище rd-161348.
     */
    public static int museumIndex(Instance instance) {
        if (!isVanilla(instance)) return -1;
        Integer i = museumOrder.get(instance.getKindName().toLowerCase(Locale.ROOT));
        return i != null ? i : -1;
    }

    /** 13.12.2026: місце першоквітневої версії (0 найновіша) або -1. */
    public static int aprilIndex(Instance instance) {
        if (!isVanilla(instance)) return -1;
        Integer i = aprilOrder.get(instance.getKindName().toLowerCase(Locale.ROOT));
        return i != null ? i : -1;
    }

    /** 13.12.2026: чи це першоквітнева жартівлива версія (за id). */
    public static boolean isAprilFools(String versionId) {
        return versionId != null && APRIL.containsKey(versionId);
    }

    public static boolean isAprilFools(Instance instance) {
        return isVanilla(instance) && isAprilFools(versionIdOf(instance));
    }

    /** Місце снапшота серед усіх снапшотів маніфесту (0 найновіший) або -1. */
    public static int snapshotIndex(Instance instance) {
        if (!isVanilla(instance)) return -1;
        Integer i = snapshotOrder.get(instance.getKindName().toLowerCase(Locale.ROOT));
        return i != null ? i : -1;
    }

    /**
     * Реліз, за яким снапшот стоїть у списку: для новіших за останній реліз сам цей реліз («26.3»), для старих той, до
     * якого вони вийшли (з 14.12.2026); не снапшот: null.
     */
    public static String snapshotBase(Instance instance) {
        if (!isVanilla(instance)) return null;
        return snapshotBases.get(instance.getKindName().toLowerCase(Locale.ROOT));
    }

    /** 14.12.2026: для старого снапшота (вийшов до релізу) реліз, до якого він («1.20.5»); інакше null. */
    public static String oldSnapshotTarget(Instance instance) {
        if (!isVanilla(instance)) return null;
        return snapshotTargets.get(instance.getKindName().toLowerCase(Locale.ROOT));
    }

    /** 14.12.2026: роки, коли виходили снапшоти до цього релізу («2024», «2023-2024»), або null. */
    public static String snapshotYears(String release) {
        return release == null ? null : snapshotYears.get(release);
    }

    public static boolean isVanilla(Instance instance) {
        return instance != null && isVanillaName(instance.getKindName());
    }

    public static boolean isVanillaName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).startsWith(PREFIX);
    }

    public static String nameOf(String versionId) {
        return PREFIX + safeId(versionId);
    }

    /** id як назва теки: «3D Shareware v1.34» -> «3D_Shareware_v1.34» (пробіл у назві теки ламав би шляхи). */
    static String safeId(String versionId) {
        return versionId == null ? null : versionId.replace(' ', '_');
    }

    public static String titleOf(String versionId) {
        if (isAprilFools(versionId)) return museumName(versionId); // «Отруйна картопля (2024)», без «Minecraft»
        return "Minecraft " + museumName(versionId);
    }

    /** Людська назва старих версій: b1.7.3 -> Beta 1.7.3, c0.30_01c -> Classic 0.30_01c, rd-132211 -> Pre-classic rd-132211. */
    public static String museumName(String id) {
        // 13.12.2026: першоквітневі: людська назва і рік, id Mojang у дужках у підказці не потрібен
        if (isAprilFools(id)) {
            return com.skcraft.launcher.util.SharedLocale.tr("vanilla.april." + safeId(id)) + " (" + APRIL.get(id) + ")";
        }
        // 17.11.2026: снапшоти нової нумерації: 26.4-snapshot-10 -> 26.4 Snapshot 10, 26.4-pre-1, 26.4-rc-1
        java.util.regex.Matcher s = SNAPSHOT_ID.matcher(id);
        if (s.matches()) {
            String kind = s.group(2).equals("snapshot") ? "Snapshot" : s.group(2).equals("pre") ? "Pre-Release" : "Release Candidate";
            return s.group(1) + " " + kind + " " + s.group(3);
        }
        if (id.startsWith("rd-")) return "Pre-classic " + id;
        if (id.startsWith("c0.")) return "Classic " + id.substring(1);
        if (id.startsWith("in-")) return "Indev " + id.substring(3);
        if (id.startsWith("inf-")) return "Infdev " + id.substring(4);
        if (id.matches("a1\\..*")) return "Alpha " + id.substring(1);
        if (id.matches("b1\\..*")) return "Beta " + id.substring(1);
        return id;
    }

    private static final java.util.regex.Pattern SNAPSHOT_ID = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)+)-(snapshot|pre|rc)-(\\d+)");

    /** Версія з назви паку: vanilla-1.21.4 -> 1.21.4. */
    public static String versionIdOf(Instance instance) {
        // 23.12.2026: збірка з модпака чи мапи без модлоадера (тека mrpack-...): версія записана в ній, а не в назві теки;
        // у manifest.json ставало «Minecraft echnical-details-puzzle-map»
        if (instance.isMrpack()) {
            String mc = com.gummer.launcher.modrinth.MrpackPacks.mcOf(instance);
            if (mc != null && !mc.isEmpty()) return mc;
        }
        String safe = instance.getKindName().substring(PREFIX.length());
        // 13.12.2026: назва теки першоквітневої версії без пробілів, id Mojang з ними
        for (String id : APRIL.keySet()) if (safeId(id).equalsIgnoreCase(safe)) return id;
        // 14.12.2026: старі пре-релізи з пробілом у id («1.14 Pre-Release 5», тека vanilla-1.14_Pre-Release_5)
        String spaced = spacedIds.get(safe.toLowerCase(Locale.ROOT));
        return spaced != null ? spaced : safe;
    }

    /**
     * Релізи від новішого до старішого; снапшоти ({@link Release#snapshot}, усі з 14.12.2026: новіші за останній реліз
     * під ним, старші в групі «Снапшоти»); наприкінці «музей» ({@link Release#museum}). Список кешується в {@code <тека>/vanilla_versions.json}:
     * без інтернету показується останній збережений.
     */
    public static List<Release> releases(Launcher launcher) {
        File cache = new File(launcher.getBaseDir(), "vanilla_versions.json");
        JsonNode root = null;
        try {
            URL url = HttpRequest.url(launcher.getProperties().getProperty("versionManifestUrl"));
            byte[] body = HttpRequest.get(url).execute().expectResponseCode(200).returnContent().asBytes();
            root = MAPPER.readTree(body);
            if (root.path("versions").isArray()) {
                try {
                    java.nio.file.Files.write(cache.toPath(), body);
                } catch (IOException e) {
                    log.log(Level.FINE, "Could not cache the vanilla version list", e);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            if (com.skcraft.launcher.util.HttpRequest.isCacheOnly(e)) log.info("Cache-only pass, using the cached vanilla version list");
            else log.log(Level.WARNING, "Could not download the vanilla version list, trying the cached copy", e);
        }
        if ((root == null || !root.path("versions").isArray()) && cache.isFile()) {
            try {
                root = MAPPER.readTree(cache);
            } catch (IOException e) {
                log.log(Level.WARNING, "The cached vanilla version list is unreadable", e);
            }
        }
        List<Release> out = new ArrayList<Release>();
        if (root == null) return out;
        java.util.Map<String, Integer> order = new java.util.HashMap<String, Integer>();
        java.util.Map<String, Integer> snaps = new java.util.HashMap<String, Integer>();
        java.util.Map<String, Integer> april = new java.util.HashMap<String, Integer>();
        java.util.Map<String, String> bases = new java.util.HashMap<String, String>();
        java.util.Map<String, String> targets = new java.util.HashMap<String, String>();
        java.util.Map<String, int[]> yearSpan = new java.util.HashMap<String, int[]>();
        java.util.Map<String, String> spaced = new java.util.HashMap<String, String>();
        List<String> current = new ArrayList<String>();
        String latest = null;
        String newerRelease = null; // реліз, що вийшов одразу після снапшотів, які йдуть далі в маніфесті
        // Mojang перелічує від новішої: усе, що до першого релізу, новіше за нього (снапшоти наступної версії)
        for (JsonNode v : root.path("versions")) {
            String id = v.path("id").asText(null);
            String url = v.path("url").asText(null);
            String type = v.path("type").asText("");
            String time = v.path("releaseTime").asText("");
            boolean release = "release".equals(type);
            boolean snapshot = "snapshot".equals(type);
            if (id == null || url == null || !(release || snapshot || "old_beta".equals(type) || "old_alpha".equals(type))) continue;
            // 13.12.2026: першоквітневі окремо, у порядку маніфесту (від новішої за часом виходу)
            if (snapshot && isAprilFools(id)) {
                april.put(nameOf(id).toLowerCase(Locale.ROOT), april.size());
                out.add(new Release(id, url, false, true, true, true));
                continue;
            }
            if (!safeId(id).matches("[0-9A-Za-z._-]+")) continue; // стає назвою теки
            if (id.indexOf(' ') >= 0) spaced.put(safeId(id).toLowerCase(Locale.ROOT), id);
            if (snapshot) {
                // 14.12.2026: усі снапшоти в списку. Новіші за останній реліз стоять під ним, як і раніше; старші ховає
                // група «Снапшоти» з підгрупами за релізом, до якого вони вийшли
                String key = nameOf(id).toLowerCase(Locale.ROOT);
                snaps.put(key, snaps.size());
                if (latest == null) {
                    current.add(key);
                } else {
                    bases.put(key, newerRelease);
                    targets.put(key, newerRelease);
                    if (time.length() >= 4 && time.substring(0, 4).matches("\\d{4}")) {
                        int y = Integer.parseInt(time.substring(0, 4));
                        int[] span = yearSpan.get(newerRelease);
                        if (span == null) yearSpan.put(newerRelease, new int[]{y, y});
                        else {
                            span[0] = Math.min(span[0], y);
                            span[1] = Math.max(span[1], y);
                        }
                    }
                }
                out.add(new Release(id, url, false, true, true));
                continue;
            }
            if (release) newerRelease = id;
            if (release && latest == null) latest = id;
            boolean museum = !release || time.compareTo(OLDEST_LOADER_TIME) < 0;
            if (museum) order.put(nameOf(id).toLowerCase(Locale.ROOT), order.size());
            out.add(new Release(id, url, museum, false, true));
        }
        museumOrder = order;
        aprilOrder = april;
        if (latest != null) for (String key : current) bases.put(key, latest);
        java.util.Map<String, String> years = new java.util.HashMap<String, String>();
        for (java.util.Map.Entry<String, int[]> e : yearSpan.entrySet()) {
            int[] s = e.getValue();
            years.put(e.getKey(), s[0] == s[1] ? String.valueOf(s[0]) : s[0] + "-" + s[1]);
        }
        spacedIds = spaced;
        snapshotBases = bases;
        snapshotTargets = targets;
        snapshotYears = years;
        snapshotOrder = latest != null ? snaps : java.util.Collections.<String, Integer>emptyMap();
        return out;
    }

    /** Паузи перед повторами запиту JSON версії Mojang, мс. */
    private static final long[] VERSION_JSON_RETRY = {2000, 5000};

    /**
     * 11.12.2026 (тікет #182: «UnknownHostException: piston-meta.mojang.com» на мить, а наш CDN у тій самій мережі
     * відповідав): JSON версії від Mojang для збірки. Ще 2 спроби з паузою 2 і 5 с. Не вийшло, а ця збірка вже
     * отримувала JSON з тієї самої адреси (адреса Mojang містить sha1 файлу, тобто та сама версія): збережена копія з
     * теки збірки. Кожна вдала відповідь зберігається туди ж ({@code mojang-version.json} і {@code .url}).
     */
    public static byte[] versionJson(Instance instance, URL url) throws IOException, InterruptedException {
        File dir = instance.getDir();
        File saved = new File(dir, "mojang-version.json"), savedUrl = new File(dir, "mojang-version.url");
        IOException last = null;
        for (int i = 0; i <= VERSION_JSON_RETRY.length; i++) {
            if (i > 0) {
                log.info("Mojang version JSON failed (" + last + "), retry " + i + " in " + VERSION_JSON_RETRY[i - 1] / 1000 + " s");
                Thread.sleep(VERSION_JSON_RETRY[i - 1]);
            }
            try {
                byte[] body = HttpRequest.get(url).execute().expectResponseCode(200).returnContent().asBytes();
                MAPPER.readTree(body); // зіпсована відповідь: як збій
                try {
                    dir.mkdirs();
                    java.nio.file.Files.write(saved.toPath(), body);
                    java.nio.file.Files.write(savedUrl.toPath(), url.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                } catch (IOException e) {
                    log.log(Level.FINE, "Could not keep a copy of the Mojang version JSON", e);
                }
                return body;
            } catch (IOException e) {
                last = e;
                if (com.skcraft.launcher.util.HttpRequest.isCacheOnly(e)) break;
            }
        }
        try {
            if (saved.isFile() && savedUrl.isFile()
                    && url.toString().equals(new String(java.nio.file.Files.readAllBytes(savedUrl.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim())) {
                byte[] body = java.nio.file.Files.readAllBytes(saved.toPath());
                MAPPER.readTree(body);
                log.warning("Mojang version JSON unavailable (" + last + "), using the saved copy of " + url);
                return body;
            }
        } catch (IOException e) {
            log.log(Level.FINE, "The saved Mojang version JSON is unreadable", e);
        }
        throw last;
    }

    /**
     * Маніфест «паку» для ванільної версії: JSON версії від Mojang, Java з його поля javaVersion
     * (8, 16, 17, 21, 25: ті самі ключі, що в нашому маніфесті Java), без модів, файлів і завантажувачів.
     * Копія пишеться в manifest.json паку, як для звичайного модпака.
     */
    public static Manifest buildManifest(Instance instance) throws IOException, InterruptedException {
        return buildManifest(instance, versionIdOf(instance), null);
    }

    /**
     * 14.12.2026: те саме для збірки з іншою назвою теки (розділ «Vanilla (Rust)», клієнт Horizon: тека horizon, гра
     * версії id). title null: назва версії.
     */
    public static Manifest buildManifest(Instance instance, String id, String title) throws IOException, InterruptedException {
        URL url = instance.getManifestURL();
        if (url == null) {
            throw new IOException("No Mojang version URL for " + instance.getName());
        }
        byte[] body = VanillaVersions.versionJson(instance, url); // 11.12.2026 (тікет #182): з повтором
        VersionManifest version = MAPPER.readValue(body, VersionManifest.class);

        int java = 8;
        JsonNode jv = MAPPER.readTree(body).path("javaVersion").path("majorVersion");
        if (jv.isInt()) java = jv.asInt();

        Manifest manifest = new Manifest();
        manifest.setName(instance.getName());
        manifest.setTitle(title != null ? title : titleOf(id));
        manifest.setVersion(id);
        manifest.setGameVersion(id);
        manifest.setJavaRuntime(String.valueOf(java));
        manifest.setMinimumVersion(0);
        manifest.setBaseUrl(url);
        // Без цього бібліотеки спершу шукались поруч з JSON версії (piston-meta, 404 на кожну), і лише потім
        // на librariesSource. Абсолютна адреса: Manifest.getLibrariesUrl бере її як є.
        manifest.setLibrariesLocation("https://libraries.minecraft.net");
        manifest.setVersionManifest(version);

        instance.setJavaRuntime(manifest.getJavaRuntime());
        instance.setTitle(manifest.getTitle());
        try {
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(instance.getManifestPath(), manifest);
        } catch (Exception e) {
            log.log(Level.FINE, "Could not write manifest.json for " + instance.getName(), e);
        }
        return manifest;
    }
}
