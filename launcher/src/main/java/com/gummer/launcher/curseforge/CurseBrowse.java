/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.curseforge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.40.0 (24.11.2026, власник: «зроби тут вкладку CurseForge і скачку модпаків з курсфордж точно як з модрінта»):
 * сторінка модпаків CurseForge (та сама ModrinthPage у режимі CurseForge). Пошук, категорії і версії модпака через наш
 * проксі {@code cf.php} (ключ лише там), сам zip модпака і його файли напряму з CDN CurseForge, далі звичайний імпорт
 * zip-збірки ({@link MrpackPacks#importFile}). Збірка позначається {@code projectId = "cf-<id>"} у mrpack.json, тож
 * «Встановлено» і «Грати» працюють як у Modrinth і ID не перетинаються (у Modrinth лише літери й цифри).
 *
 * <p>Модпак, автор якого дозволяє качати його лише з сайту ({@code downloadUrl} порожній): той самий вікно, що для
 * заборонених модів ({@link CurseForge#blockedHandler()}), гравець качає zip на сайті, лаунчер підхоплює його з
 * «Завантажень» і ставить.</p>
 */
public final class CurseBrowse {

    private CurseBrowse() {
    }

    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Префікс projectId збірок з CurseForge у mrpack.json. */
    public static final String ID_PREFIX = "cf-";

    public static boolean isCurseId(String projectId) {
        return projectId != null && projectId.startsWith(ID_PREFIX);
    }

    /** Порядок, як у сторінки Modrinth: популярні, нові, оновлені. */
    public enum Sort {BEST, NEWEST, UPDATED}

    /** 24.11.2026: лаунчер для запитів проксі з місць, де його не передають (залежності модів Modrinth). */
    private static volatile Launcher shared;

    public static void use(Launcher launcher) {
        shared = launcher;
    }

    /** 25.11.2026: лаунчер для запитів проксі (оновлення модів, докачування), або null до старту. */
    public static Launcher shared() {
        return shared;
    }

    /**
     * 25.11.2026 (власник: «обов'язково задіюємо і курсфордж ... чого немає на модрінті, потрібно спробувати знайти на
     * курс форджі та навпаки»): найновіший файл кожного мода під цю гру одним запитом на весь список (проксі
     * {@code modsLatest}). Завантажувачі за порядком переваги (Quilt, потім Fabric): для першого, де щось є.
     * modId -> {найновіший стабільний fileId або 0, найновіший будь-який fileId}. Старий проксі чи CurseForge
     * недоступний: IOException.
     */
    public static Map<Integer, int[]> latestFiles(Launcher launcher, java.util.Collection<Integer> modIds, String game,
                                                 String[] loaders) throws IOException, InterruptedException {
        Map<Integer, int[]> out = new HashMap<Integer, int[]>();
        if (modIds.isEmpty() || game == null || loaders == null || loaders.length == 0) return out;
        Map<String, Object> q = new LinkedHashMap<String, Object>();
        q.put("ids", new ArrayList<Integer>(modIds));
        q.put("game", game);
        q.put("loaders", java.util.Arrays.asList(loaders));
        JsonNode a = call(launcher, Collections.<String, Object>singletonMap("modsLatest", q));
        if (!a.has("latest")) throw new IOException("The CurseForge proxy does not know modsLatest yet");
        Map<Integer, int[]> best = new HashMap<Integer, int[]>(); // modId -> {ранг завантажувача, стабільний, будь-який}
        for (JsonNode x : a.path("latest")) {
            int mod = x.path("modId").asInt(0), file = x.path("file").asInt(0);
            int rank = java.util.Arrays.asList(loaders).indexOf(x.path("loader").asText(""));
            if (mod <= 0 || file <= 0 || rank < 0) continue;
            boolean stable = "release".equals(x.path("type").asText("release"));
            int[] b = best.get(mod);
            if (b == null || rank < b[0]) best.put(mod, b = new int[]{rank, 0, 0});
            if (rank > b[0]) continue;
            if (stable && file > b[1]) b[1] = file;
            if (file > b[2]) b[2] = file;
        }
        for (Map.Entry<Integer, int[]> e : best.entrySet()) out.put(e.getKey(), new int[]{e.getValue()[1], e.getValue()[2]});
        return out;
    }

    /** 25.11.2026: дата публікації файлу мода на CurseForge (ISO), з файлів під цю гру; null, якщо не знайдено. */
    public static String fileDate(Launcher launcher, int modId, int fileId, String game, String[] loaders)
            throws IOException, InterruptedException {
        if (launcher == null || loaders == null) return null;
        for (String l : loaders) {
            for (JsonNode f : projectFiles(launcher, ID_PREFIX + modId, game, l).path("files")) {
                if (f.path("id").asInt() == fileId) return f.path("date").asText(null);
            }
        }
        return null;
    }

    /**
     * 25.11.2026: поставити файл CurseForge {@code info} замість мода {@code old} (оновлення). Качається поруч
     * (заборонений автором для лаунчерів: точна копія з Modrinth за sha1, інакше вікно «Скачай з CurseForge»), звіряється
     * sha1, стара версія йде у сховище відкату ({@link com.gummer.launcher.manage.ModRollback}), вимкнений мод лишається
     * вимкненим. Далі обов'язкові залежності нової версії, як при встановленні з пошуку. Повертає новий файл.
     */
    public static File replace(Launcher launcher, File old, CurseForge.FileInfo info, String currentNumber, String game,
                               String[] loaders, List<String> missing, List<String> conflicts)
            throws IOException, InterruptedException {
        File dir = old.getParentFile();
        String fileName = info.fileName;
        if (fileName == null || fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.startsWith(".")
                || !fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
            throw new IOException("Unexpected file name: " + fileName);
        }
        boolean disabled = old.getName().toLowerCase(java.util.Locale.ROOT).endsWith(com.gummer.launcher.manage.InstanceMods.DISABLED);
        File target = new File(dir, disabled ? fileName + com.gummer.launcher.manage.InstanceMods.DISABLED : fileName);
        String hitId = ID_PREFIX + info.modId;
        CurseForge.ModrinthCopy exact = info.downloadUrl == null && info.sha1 != null
                ? CurseForge.modrinthCopies(Collections.singletonList(info.sha1)).get(info.sha1.toLowerCase(java.util.Locale.ROOT)) : null;
        File part = new File(dir, "." + fileName + ".part");
        try {
            download(info, exact, part, info.title());
            if (!target.equals(old) && target.exists()) {
                // нова версія вже лежить поруч (поставили руками): лишаємо її, прибираємо стару
                if (!com.gummer.launcher.manage.ModRollback.keep(old, target.getName(), currentNumber, hitId)) java.nio.file.Files.delete(old.toPath());
            } else if (target.equals(old)) {
                com.gummer.launcher.manage.ModRollback.keep(old, target.getName(), currentNumber, hitId);
                com.skcraft.launcher.install.FileMover.move(part, target);
            } else {
                com.skcraft.launcher.install.FileMover.move(part, target);
                com.gummer.launcher.manage.ModRollback.replace(old, target, currentNumber, hitId);
            }
        } finally {
            part.delete();
        }
        ModrinthBrowse.record(dir, hitId, fileName);
        java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("Mod updated from CurseForge: " + old.getName() + " -> " + target.getName());
        // залежності нової версії: у projectFiles під цю гру (там і deps), лише якщо файл там є
        java.util.Set<String> seen = new java.util.HashSet<String>(Collections.singleton(hitId));
        for (String l : loaders) {
            JsonNode file = null;
            try {
                for (JsonNode f : projectFiles(launcher, hitId, game, l).path("files")) {
                    if (f.path("id").asInt() == info.id) file = f;
                }
            } catch (IOException e) {
                break;
            }
            if (file != null) {
                dependencies(launcher, file, target, game, loaders, dir, null, missing, conflicts, seen, 0);
                break;
            }
        }
        return target;
    }

    /**
     * 25.11.2026: обов'язкові залежності мода {@code modFile} за даними CurseForge (мод знайдено за fingerprint): для
     * «Докачати», коли мода немає на Modrinth. Нічого не знайдено чи CurseForge недоступний: нічого не робить.
     */
    public static void dependenciesOf(File modFile, String game, String[] loaders, File dir, List<String> installed,
                                      List<String> missing) throws InterruptedException {
        Launcher l = shared;
        if (l == null || modFile == null || !modFile.isFile() || game == null || loaders == null) return;
        try {
            long fp = CurseForge.fingerprint(modFile);
            int[] hit = CurseForge.matchFingerprints(l, Collections.singletonList(fp)).get(fp);
            if (hit == null || hit[1] <= 0) return;
            String hitId = ID_PREFIX + hit[1];
            java.util.Set<String> seen = new java.util.HashSet<String>(Collections.singleton(hitId));
            for (String loader : loaders) {
                for (JsonNode f : projectFiles(l, hitId, game, loader).path("files")) {
                    if (f.path("id").asInt() == hit[0]) {
                        dependencies(l, f, modFile, game, loaders, dir, installed, missing, null, seen, 0);
                        return;
                    }
                }
            }
        } catch (IOException e) {
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge dependencies unavailable for " + modFile.getName() + ": " + e.getMessage());
        }
    }

    /**
     * 13.12.2026 (гаммер: «курсфордж має страхувати модрінт з модами, котрих немає на модрінті, і навпаки»): файл мода
     * на CurseForge за fingerprint, {fileId, modId}, або null (не знайдено чи CurseForge недоступний).
     */
    public static int[] matchFile(File jar) throws InterruptedException {
        Launcher l = shared;
        if (l == null || jar == null || !jar.isFile()) return null;
        try {
            long fp = CurseForge.fingerprint(jar);
            int[] hit = CurseForge.matchFingerprints(l, Collections.singletonList(fp)).get(fp);
            return hit == null || hit[1] <= 0 ? null : hit;
        } catch (IOException e) {
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge fingerprint lookup failed for " + jar.getName() + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * 29.12.2026: для яких версій гри і модлоадерів файл {@code hit} ({@link #matchFile}). Перелік файлів мода проксі дає лише
     * під версію гри, тож спершу її: найновіші файли мода названі з версією, у старого вона буває в назві. false: не знайдено.
     */
    public static boolean describe(Launcher launcher, int[] hit, String fileName, java.util.Set<String> games, java.util.Set<String> loaders)
            throws IOException, InterruptedException {
        java.util.Set<String> ask = new java.util.LinkedHashSet<String>(), named = new java.util.LinkedHashSet<String>();
        for (JsonNode x : projectFiles(launcher, ID_PREFIX + hit[1], null, null).path("latest")) {
            String g = x.path("game").asText("");
            if (g.isEmpty()) continue;
            if (x.path("file").asInt() == hit[0]) ask.add(g);
            else if (fileName.contains(g)) named.add(g);
        }
        ask.addAll(named);
        for (JsonNode x : projectFiles(launcher, ID_PREFIX + hit[1], null, null).path("latest")) { // у назві версії немає: останні версії мода
            if (!x.path("game").asText("").isEmpty()) ask.add(x.path("game").asText());
        }
        int tries = 0;
        for (String g : ask) {
            if (tries++ == 3) break;
            for (JsonNode f : projectFiles(launcher, ID_PREFIX + hit[1], g, null).path("files")) {
                if (f.path("id").asInt() != hit[0]) continue;
                for (JsonNode x : f.path("games")) games.add(x.asText());
                for (JsonNode x : f.path("loaders")) loaders.add(x.asText());
                return !games.isEmpty();
            }
        }
        return false;
    }

    /** 13.12.2026: файл мода CurseForge для підбору версії (зміна модлоадера, пошук мода за id). */
    public static final class Pick {
        public final int id;
        public final int modId;
        public final String fileName;
        /** Назва файлу на сайті (часто з версією: «WRB-Armor-Forge-1.20.1-0.6.1.jar»). */
        public final String displayName;
        public final String modName;
        /** Дата файлу ISO, як у CurseForge (може бути порожня). */
        public final String date;
        public final boolean release;
        /** Автор дозволяє качати лише з сайту (без точної копії на Modrinth лаунчер його не скачає сам). */
        public final boolean siteOnly;
        /** sha1 файлу (може бути порожній). */
        public final String sha1;
        final JsonNode file;
        final JsonNode mod;

        Pick(JsonNode file, JsonNode mod, int modId) {
            this.file = file;
            this.mod = mod;
            this.modId = modId;
            this.id = file.path("id").asInt();
            this.fileName = file.path("fileName").asText("");
            this.displayName = file.path("name").asText(this.fileName).replaceAll("(?i)\\.jar$", "");
            this.modName = mod.path("name").asText("");
            this.date = file.path("date").asText("");
            this.release = "release".equals(file.path("type").asText("release"));
            this.siteOnly = !mod.path("allowModDistribution").asBoolean(true) || !file.hasNonNull("downloadUrl");
            this.sha1 = file.path("sha1").asText("");
        }
    }

    /** Файли мода {@code modId} під гру і завантажувач, від новішого. CurseForge недоступний: IOException. */
    public static List<Pick> files(int modId, String game, String loader) throws IOException, InterruptedException {
        Launcher l = shared;
        if (l == null) throw new IOException("CurseForge is not available");
        JsonNode a = projectFiles(l, ID_PREFIX + modId, game, loader);
        List<Pick> out = new java.util.ArrayList<Pick>();
        for (JsonNode f : a.path("files")) {
            boolean untaggedForge = "forge".equals(loader) && f.path("loaders").size() == 0;
            if (loader != null && !untaggedForge && !contains(f.path("loaders"), loader)) continue;
            out.add(new Pick(f, a.path("mod"), modId));
        }
        out.sort((x, y) -> Integer.compare(y.id, x.id));
        return out;
    }

    /**
     * Скачати файл у приховану «.назва.part» у {@code dir} (CDN CurseForge або точна копія з Modrinth), зі звіркою sha1.
     * Без вікон: файл, який автор дозволяє лише на сайті і копії якого немає, дає IOException {@link #NOT_DOWNLOADED}.
     */
    public static File fetchQuiet(Pick p, File dir) throws IOException, InterruptedException {
        ModrinthBrowse.Hit hit = new ModrinthBrowse.Hit();
        hit.id = ID_PREFIX + p.modId;
        hit.title = p.modName;
        CurseForge.FileInfo info = fileInfo(p.file, p.mod, p.modId, hit);
        String fileName = info.fileName;
        String low = fileName.toLowerCase(java.util.Locale.ROOT);
        if (fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.startsWith(".")
                || !low.endsWith(".jar") && !low.endsWith(".zip")) {
            throw new IOException("Unexpected file name: " + fileName);
        }
        CurseForge.ModrinthCopy exact = info.downloadUrl == null && info.sha1 != null
                ? CurseForge.modrinthCopies(Collections.singletonList(info.sha1)).get(info.sha1.toLowerCase(java.util.Locale.ROOT)) : null;
        if (info.downloadUrl == null && exact == null) throw new IOException(NOT_DOWNLOADED);
        dir.mkdirs();
        File part = new File(dir, "." + fileName + ".part");
        boolean ok = false;
        try {
            download(info, exact, part, hit.title);
            ok = true;
            return part;
        } finally {
            if (!ok) part.delete();
        }
    }

    /**
     * 13.12.2026 (гаммер: «Нехай знаходить, просто кнопка "встановити" буде вести на сайт»): файли, які автор дозволяє
     * качати лише з сайту, через вікно «Скачай з CurseForge» (кнопка на сайт, файл забирається з «Завантажень»).
     * Блокує потік до закриття вікна: не з потоку інтерфейсу. Повертає скачані приховані «.назва.part» у {@code dir}
     * (звірені за sha1, якщо CurseForge його дав); чого гравець не скачав, того в результаті немає.
     */
    public static java.util.Map<Pick, File> fetchFromSite(List<Pick> picks, File dir, String title) throws InterruptedException {
        java.util.Map<Pick, File> out = new java.util.LinkedHashMap<Pick, File>();
        CurseForge.BlockedHandler h = CurseForge.blockedHandler();
        if (h == null || picks == null || picks.isEmpty()) return out;
        dir.mkdirs();
        java.util.Map<Pick, CurseForge.Blocked> asked = new java.util.LinkedHashMap<Pick, CurseForge.Blocked>();
        for (Pick p : picks) {
            try {
                ModrinthBrowse.Hit hit = new ModrinthBrowse.Hit();
                hit.id = ID_PREFIX + p.modId;
                hit.title = p.modName;
                CurseForge.FileInfo info = fileInfo(p.file, p.mod, p.modId, hit);
                if (info.fileName.isEmpty() || info.fileName.contains("/") || info.fileName.contains("\\") || info.fileName.startsWith(".")) continue;
                asked.put(p, new CurseForge.Blocked(info, new File(dir, "." + info.fileName + ".part")));
            } catch (IOException e) {
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge site file " + p.fileName + ": " + e.getMessage());
            }
        }
        if (asked.isEmpty()) return out;
        h.resolve(title, new ArrayList<CurseForge.Blocked>(asked.values()));
        for (java.util.Map.Entry<Pick, CurseForge.Blocked> e : asked.entrySet()) {
            CurseForge.Blocked b = e.getValue();
            if (!b.isDone() || !b.target.isFile()) continue;
            String sha = e.getKey().sha1;
            try {
                if (sha != null && !sha.isEmpty() && !sha.equalsIgnoreCase(CurseForge.sha1(b.target))) {
                    java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge site file " + e.getKey().fileName + ": sha1 mismatch");
                    if (!b.target.delete()) b.target.deleteOnExit();
                    continue;
                }
            } catch (IOException ex) {
                continue;
            }
            out.put(e.getKey(), b.target);
        }
        return out;
    }

    /**
     * 13.12.2026 (гаммер: «курсфордж має страхувати модрінт і навпаки, завжди і всюди»): той самий файл байт у байт
     * з CurseForge за sha1, коли на Modrinth його немає (файл модпака, повернення копії збірки). Мод відомий
     * ({@code modId} з запису модпака) або шукається за назвою файлу ({@code fileName}, до 5 збігів). Береться лише файл
     * з тим самим sha1, тож чужого не буде. Повертає приховану «.назва.part» у {@code dir} або null.
     * <p>16.12.2026 (гаммер: «Якшо на курсфорджі є, але автор забороняє качати прямо в лаунчер, гравцю пропонується скачка
     * з курсфорджа в папку завантажені»): файл, який автор дозволяє лише з сайту, раніше тихо пропускався. Тепер з
     * {@code later} він відкладається, щоб показати одне вікно «Скачай з CurseForge» на всі такі файли
     * ({@link SiteLater#resolve}); без {@code later}, але з {@code title} вікно одразу на цей файл; без обох як раніше.
     * Не з потоку інтерфейсу (вікно чекає гравця).</p>
     */
    public static File fetchBySha1(int modId, String sha1, String fileName, String game, File dir, String title, SiteLater later)
            throws InterruptedException {
        Launcher l = shared;
        if (l == null || sha1 == null || !sha1.matches("[0-9a-fA-F]{40}")) return null;
        List<Integer> ids = new java.util.ArrayList<Integer>();
        if (modId > 0) ids.add(modId);
        else {
            String q = nameOfFile(fileName);
            if (q == null) return null;
            ModrinthBrowse.Kind kind = fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar") ? ModrinthBrowse.Kind.MOD
                    : fileName.contains("shader") ? ModrinthBrowse.Kind.SHADER : ModrinthBrowse.Kind.RESOURCEPACK;
            try {
                for (ModrinthBrowse.Hit h : search(l, kind, q, game, null, null, Sort.BEST, 0).hits) {
                    if (ids.size() >= 5) break;
                    if (h.id != null && isCurseId(h.id)) ids.add(numericId(h.id));
                }
            } catch (IOException e) {
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge search for " + q + " failed: " + e.getMessage());
            }
        }
        for (int id : ids) {
            // 17.12.2026 (тест 1.46 (8), сц. 33): проксі віддає файли мода лише під конкретну версію гри, без неї список
            // порожній. Тому раніше пошук без версії (повернення копії, файли модпака) на CurseForge не знаходив нічого.
            // Тепер: версія збірки, далі кожна версія гри з останніх файлів мода (latestFilesIndexes), до 12
            java.util.LinkedHashSet<String> games = new java.util.LinkedHashSet<String>();
            if (game != null && !game.isEmpty()) games.add(game);
            try {
                for (JsonNode x : projectFiles(l, ID_PREFIX + id, null, null).path("latest")) {
                    String gv = x.path("game").asText("");
                    if (gv.matches("[0-9]+([.][0-9]+)+") && games.size() < 12) games.add(gv);
                }
            } catch (IOException e) {
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge " + id + " versions: " + e.getMessage());
            }
            for (String g : games) {
                try {
                    for (Pick p : files(id, g, null)) {
                        if (!sha1.equalsIgnoreCase(p.sha1)) continue;
                        File part;
                        try {
                            part = fetchQuiet(p, dir);
                        } catch (IOException e) {
                            if (!NOT_DOWNLOADED.equals(e.getMessage())) throw e;
                            // автор дозволяє лише з сайту: «Скачай з CurseForge» (зараз або одним вікном потім)
                            if (later != null) {
                                later.add(sha1, p);
                                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("File " + fileName + " is site-only on CurseForge (" + p.fileName + "), asked later");
                                return null;
                            }
                            if (title == null) throw e;
                            File got = fetchFromSite(Collections.singletonList(p), dir, title).get(p);
                            if (got == null) return null;
                            part = got;
                        }
                        java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("File " + fileName + " taken from CurseForge (" + p.fileName + ", same sha1)");
                        return part;
                    }
                } catch (IOException e) {
                    java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge " + id + " for " + fileName + ": " + e.getMessage());
                }
            }
        }
        return null;
    }

    /**
     * 16.12.2026: файли «лише з сайту», знайдені {@link #fetchBySha1} за sha1, щоб попросити їх одним вікном «Скачай з
     * CurseForge» наприкінці, а не окремим вікном на кожен файл (повернення копії збірки, файли модпака). Потокобезпечний.
     */
    public static final class SiteLater {
        private final Map<String, Pick> bySha = Collections.synchronizedMap(new java.util.LinkedHashMap<String, Pick>());

        void add(String sha1, Pick p) {
            bySha.put(sha1.toLowerCase(java.util.Locale.ROOT), p);
        }

        /** Чи файл з цим sha1 чекає на вікно. */
        public boolean has(String sha1) {
            return sha1 != null && bySha.containsKey(sha1.toLowerCase(java.util.Locale.ROOT));
        }

        public boolean isEmpty() {
            return bySha.isEmpty();
        }

        /**
         * Одне вікно «Скачай з CurseForge» на всі відкладені файли. Повертає sha1 (малими) -> прихована «.назва.part» у
         * {@code dir} (звірена за sha1); чого гравець не скачав, того немає. Не з потоку інтерфейсу.
         */
        public Map<String, File> resolve(File dir, String title) throws InterruptedException {
            Map<String, File> out = new java.util.HashMap<String, File>();
            List<Pick> picks;
            synchronized (bySha) {
                picks = new ArrayList<Pick>(bySha.values());
            }
            if (picks.isEmpty()) return out;
            Map<Pick, File> got = fetchFromSite(picks, dir, title);
            synchronized (bySha) {
                for (Map.Entry<String, Pick> e : bySha.entrySet()) {
                    File f = got.get(e.getValue());
                    if (f != null) out.put(e.getKey(), f);
                }
            }
            return out;
        }
    }

    /** Назва для пошуку з назви файлу: «twilightforest-1.20.1-4.3.2508-universal.jar» → «twilightforest». */
    static String nameOfFile(String fileName) {
        if (fileName == null) return null;
        String n = fileName.substring(fileName.lastIndexOf('/') + 1).replaceAll("(?i)\\.(jar|zip)(\\.disabled)?$", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[-_+ ](mc|v)?\\d").matcher(n);
        if (m.find() && m.start() >= 3) n = n.substring(0, m.start());
        n = n.replaceAll("[-_+]+", " ").trim();
        return n.length() >= 3 ? n : null;
    }

    /** Пошук модів CurseForge (до 20) під гру і завантажувач; помилка: порожній список. */
    public static List<ModrinthBrowse.Hit> searchMods(String query, String game, String loader) throws InterruptedException {
        Launcher l = shared;
        if (l == null) return Collections.emptyList();
        try {
            return search(l, ModrinthBrowse.Kind.MOD, query, game, loader, null, Sort.BEST, 0).hits;
        } catch (IOException e) {
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge search failed for " + query + ": " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Поставити мод CurseForge {@code hit} у збірку (з залежностями). Файл, який автор дозволяє лише на сайті, через
     * вікно «Скачай з CurseForge» (кнопка на сайт і пошук файлу в «Завантаженнях»). Повертає назву файлу.
     */
    public static String installMod(ModrinthBrowse.Hit hit, String game, String[] loaders, File dir, List<String> installed,
                                    List<String> missing) throws IOException, InterruptedException {
        Launcher l = shared;
        if (l == null) throw new IOException("CurseForge is not available");
        return installFile(l, ModrinthBrowse.Kind.MOD, hit, game, loaders, dir, installed, missing, null,
                new java.util.HashSet<String>(), 0);
    }

    /**
     * 24.11.2026 (власник: «чого немає на курсфордж, можна спробувати знайти на модрінт, і навпаки»): обов'язкова
     * залежність мода Modrinth, якої на Modrinth немає під цю гру, ставиться з CurseForge, якщо там той самий мод
     * (збіг slug або назви, {@link ModrinthBrowse#sameMod}). Далі звичайне встановлення з CurseForge (sha1, його
     * залежності). Повертає назву файлу або null: не знайдено чи не вдалося.
     */
    public static String installSameAs(ModrinthBrowse.Hit dep, String game, String[] loaders, File dir, List<String> installed,
                                       List<String> missing, List<String> conflicts, java.util.Set<String> seen, int depth)
            throws InterruptedException {
        Launcher l = shared;
        if (l == null || dep == null || dep.title == null || loaders == null || loaders.length == 0 || depth > 3) return null;
        try {
            String loader = loaders[loaders.length - 1]; // як пошук модів CurseForge у вікні «Збірка» (Quilt шукає Fabric)
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(dep, search(l, ModrinthBrowse.Kind.MOD, dep.title, game, loader, null, Sort.BEST, 0).hits);
            if (same == null || seen.contains(same.id)) return null;
            if (ModrinthBrowse.looksInstalled(dir, same.id, same.slug)) return same.title;
            String file = installFile(l, ModrinthBrowse.Kind.MOD, same, game, loaders, dir, installed, missing, conflicts, seen, depth);
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("Dependency " + dep.title + " installed from CurseForge instead (" + same.slug + ")");
            return file;
        } catch (IOException e) {
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("Dependency " + dep.title + " is not on CurseForge either: " + e.getMessage());
            return null;
        }
    }

    private static JsonNode call(Launcher launcher, Map<String, Object> body) throws IOException, InterruptedException {
        // 12.12.2026 (тікет #359): з повтором на 429 (CurseForge.proxyPost)
        return com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(CurseForge.proxyPost(launcher, body)));
    }

    private static final Map<String, Object[]> PAGES = new java.util.concurrent.ConcurrentHashMap<String, Object[]>();
    private static final long PAGE_TTL = 5 * 60 * 1000L;

    /**
     * Скільки результатів CurseForge віддає щонайбільше: {@code totalCount} у нього не більший за 10000, і далі 10000
     * пошук не гортає (перевірено 24.11.2026: модпаків, модів і ресурспаків «10000», шейдерів 976). Справжньої кількості
     * API не дає, тож лаунчер пише «понад 10 000».
     */
    public static final int MAX_RESULTS = 10000;

    /** Клас проєктів CurseForge для виду Modrinth: модпаки 4471, моди 6, ресурспаки 12, шейдери 6552, мапи (Worlds) 17. */
    public static int classOf(ModrinthBrowse.Kind kind) {
        switch (kind) {
            case MOD:
                return 6;
            case RESOURCEPACK:
                return 12;
            case SHADER:
                return 6552;
            case WORLD:
                return 17;
            default:
                return 4471;
        }
    }

    /** Розділ сайту CurseForge для адреси проєкту. */
    private static String sitePath(ModrinthBrowse.Kind kind) {
        switch (kind) {
            case MOD:
                return "mc-mods";
            case RESOURCEPACK:
                return "texture-packs";
            case SHADER:
                return "shaders";
            case WORLD:
                return "worlds";
            default:
                return "modpacks";
        }
    }

    /** Сторінка пошуку модпаків (20 штук), з пам'яті 5 хв. */
    public static ModrinthBrowse.Page search(Launcher launcher, String query, String game, String loader, Integer category,
                                             Sort sort, int offset) throws IOException, InterruptedException {
        return search(launcher, ModrinthBrowse.Kind.MODPACK, query, game, loader, category, sort, offset);
    }

    /**
     * 24.11.2026 (власник: «воно все має працювати ідентично для курсфордж як працювало для модрінта»): пошук модпаків,
     * модів, ресурспаків чи шейдерів CurseForge (20 штук), з пам'яті 5 хв. {@code loader} лише для модів і модпаків.
     * Після 10000 результатів CurseForge не гортає: тоді порожня сторінка.
     */
    public static ModrinthBrowse.Page search(Launcher launcher, ModrinthBrowse.Kind kind, String query, String game, String loader,
                                             Integer category, Sort sort, int offset) throws IOException, InterruptedException {
        if (offset + ModrinthBrowse.PAGE > MAX_RESULTS) {
            ModrinthBrowse.Page end = new ModrinthBrowse.Page();
            end.total = MAX_RESULTS;
            return end;
        }
        Map<String, Object> q = new LinkedHashMap<String, Object>();
        q.put("class", classOf(kind));
        q.put("q", query == null ? "" : query.trim());
        if (game != null) q.put("game", game);
        if (loader != null) q.put("loader", loader);
        if (category != null) q.put("category", category);
        q.put("sort", sort == Sort.NEWEST ? "new" : sort == Sort.UPDATED ? "updated" : "best");
        q.put("offset", offset);
        String key = q.toString();
        Object[] c = PAGES.get(key);
        if (c != null && System.currentTimeMillis() - (Long) c[0] < PAGE_TTL) return (ModrinthBrowse.Page) c[1];
        ModrinthBrowse.checkCacheOnly(); // 06.12.2026: лише з пам'яті (ModrinthBrowse.cachedOnly)
        JsonNode a = call(launcher, Collections.<String, Object>singletonMap("search", q));
        ModrinthBrowse.Page page = new ModrinthBrowse.Page();
        page.total = a.path("total").asInt(0);
        for (JsonNode m : a.path("hits")) page.hits.add(hitOf(m, kind));
        if (PAGES.size() > 200) PAGES.clear();
        PAGES.put(key, new Object[]{System.currentTimeMillis(), page});
        return page;
    }

    private static ModrinthBrowse.Hit hitOf(JsonNode m, ModrinthBrowse.Kind kind) {
        ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
        h.id = ID_PREFIX + m.path("id").asInt();
        h.slug = m.path("slug").asText(null);
        h.title = m.path("name").asText("");
        h.author = m.path("author").asText("");
        h.description = m.path("summary").asText("");
        h.iconUrl = m.hasNonNull("icon") ? m.path("icon").asText(null) : null;
        h.galleryUrl = m.hasNonNull("gallery") ? m.path("gallery").asText(null) : null;
        h.downloads = m.path("downloads").asLong(0);
        String url = m.path("url").asText("");
        h.pageUrl = url.startsWith("https://www.curseforge.com/") ? url
                : "https://www.curseforge.com/minecraft/" + sitePath(kind) + "/" + (h.slug != null ? h.slug : "");
        return h;
    }

    private static final Map<Integer, List<Object[]>> CATEGORIES = new java.util.concurrent.ConcurrentHashMap<Integer, List<Object[]>>();

    /** Категорії модпаків: {id (Integer), назва англійською}, за абеткою. */
    public static List<Object[]> categories(Launcher launcher) throws IOException, InterruptedException {
        return categories(launcher, ModrinthBrowse.Kind.MODPACK);
    }

    /** Категорії цього виду (лише верхній рівень): {id (Integer), назва англійською}, за абеткою. */
    public static List<Object[]> categories(Launcher launcher, ModrinthBrowse.Kind kind) throws IOException, InterruptedException {
        int cls = classOf(kind);
        List<Object[]> c = CATEGORIES.get(cls);
        if (c != null) return c;
        List<Object[]> out = new ArrayList<Object[]>();
        for (JsonNode n : call(launcher, Collections.<String, Object>singletonMap("categories", cls)).path("categories")) {
            out.add(new Object[]{n.path("id").asInt(), n.path("name").asText("")});
        }
        CATEGORIES.put(cls, out);
        return out;
    }

    // ------------------------------------------------------------ моди, ресурспаки, шейдери

    private static final Map<String, Object[]> PROJECT_FILES = new java.util.concurrent.ConcurrentHashMap<String, Object[]>();

    /** Відповідь проксі {@code projectFiles} (файли під гру і завантажувач, mod, latest), з пам'яті 5 хв. */
    private static JsonNode projectFiles(Launcher launcher, String hitId, String game, String loader)
            throws IOException, InterruptedException {
        int id = numericId(hitId);
        String key = id + "|" + game + "|" + loader;
        Object[] c = PROJECT_FILES.get(key);
        if (c != null && System.currentTimeMillis() - (Long) c[0] < PAGE_TTL) return (JsonNode) c[1];
        Map<String, Object> q = new LinkedHashMap<String, Object>();
        q.put("id", id);
        if (game != null) q.put("game", game);
        if (loader != null) q.put("loader", loader);
        JsonNode a = call(launcher, Collections.<String, Object>singletonMap("projectFiles", q));
        if (PROJECT_FILES.size() > 300) PROJECT_FILES.clear();
        PROJECT_FILES.put(key, new Object[]{System.currentTimeMillis(), a});
        return a;
    }

    /**
     * Де є мод (для меню «Встановити в збірку» і «Нова збірка з цим модом»): найновіший файл на кожну пару гра +
     * завантажувач ({@code latestFilesIndexes} CurseForge), у вигляді версій Modrinth, щоб працювали ті самі
     * {@link ModrinthBrowse#fits} і вибір версії. Лише відомі лаунчеру завантажувачі.
     */
    public static List<ModrinthBrowse.PackVersion> modVersions(Launcher launcher, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        List<ModrinthBrowse.PackVersion> out = new ArrayList<ModrinthBrowse.PackVersion>();
        for (JsonNode x : projectFiles(launcher, hit.id, null, null).path("latest")) {
            String game = x.path("game").asText(""), loader = x.path("loader").asText("");
            if (!game.matches("[0-9]+([.][0-9]+)+") || loader.isEmpty()) continue;
            ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
            v.id = String.valueOf(x.path("file").asInt());
            v.number = v.id;
            v.name = v.id;
            v.type = x.path("type").asText("release");
            v.games.add(game);
            v.loaders.add(loader);
            if (v.loader() != null) out.add(v);
        }
        return out;
    }

    /**
     * 23.12.2026: усі файли мапи (клас Worlds), від новішого, з версіями гри; {@code extra} це {@link CurseForge.FileInfo}.
     * Модлоадера в мап немає. Далі {@link com.gummer.launcher.manage.MapCatalog}.
     */
    public static List<ModrinthBrowse.PackVersion> mapFiles(Launcher launcher, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        List<ModrinthBrowse.PackVersion> out = new ArrayList<ModrinthBrowse.PackVersion>();
        JsonNode a = projectFiles(launcher, hit.id, null, null);
        for (JsonNode f : a.path("files")) {
            ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
            v.id = String.valueOf(f.path("id").asInt());
            v.name = f.path("name").asText(f.path("fileName").asText(v.id));
            v.number = shortName(v.name, hit.title);
            v.type = f.path("type").asText("release");
            v.date = f.path("date").asText("");
            for (JsonNode g : f.path("games")) v.games.add(g.asText());
            Collections.sort(v.games, CurseBrowse::compareGame);
            v.extra = fileInfo(f, a.path("mod"), numericId(hit.id), hit);
            out.add(v);
        }
        // автори кладуть поруч скріншоти, rar і версію для Bedrock: є zip, то лише вони
        List<ModrinthBrowse.PackVersion> zips = new ArrayList<ModrinthBrowse.PackVersion>();
        for (ModrinthBrowse.PackVersion v : out) {
            if (((CurseForge.FileInfo) v.extra).fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) zips.add(v);
        }
        return zips.isEmpty() ? out : zips;
    }

    /**
     * 25.12.2026: які версії гри має ресурспак чи шейдер: найновіший файл на кожну. Усі файли разом проксі віддає лише для
     * мап; завантажувач тут не важливий (автори шейдерів позначають Iris, OptiFine або нічого).
     */
    public static List<ModrinthBrowse.PackVersion> packVersions(Launcher launcher, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        return packVersions(projectFiles(launcher, hit.id, null, null).path("latest"));
    }

    static List<ModrinthBrowse.PackVersion> packVersions(JsonNode latest) {
        Map<String, ModrinthBrowse.PackVersion> out = new LinkedHashMap<String, ModrinthBrowse.PackVersion>();
        for (JsonNode x : latest) {
            String game = x.path("game").asText("");
            if (!game.matches("[0-9]+([.][0-9]+)+")) continue;
            String id = String.valueOf(x.path("file").asInt());
            ModrinthBrowse.PackVersion v = out.get(id);
            if (v == null) {
                v = new ModrinthBrowse.PackVersion();
                v.id = v.number = v.name = id;
                v.type = "release";
                v.date = "";
                out.put(id, v);
            }
            if (!v.games.contains(game)) v.games.add(game);
        }
        return new ArrayList<ModrinthBrowse.PackVersion>(out.values());
    }

    /** Текст помилки «автор дозволяє цей файл лише на сайті, гравець його не скачав». */
    public static final String NOT_DOWNLOADED = "CF_NOT_DOWNLOADED";

    /**
     * 24.11.2026: як {@link ModrinthBrowse#install(ModrinthBrowse.Kind, ModrinthBrowse.Hit, String, String[], File,
     * List, List, List)}, але з CurseForge: найновіший стабільний файл (інакше найновіша бета) під цю гру і
     * завантажувач у теку {@code dir}, звірка sha1 (без sha1 розміру), журнал поставленого той самий
     * ({@link ModrinthBrowse#INDEX}, ID {@code cf-<id>}). Для модів ще обов'язкові залежності (до 3 рівнів, кожна раз) і
     * несумісні з уже наявними. Файл, який автор дозволяє лише на сайті: вікно «Скачай з CurseForge», як в імпорті
     * збірки. Повертає назву файлу.
     */
    public static String installFile(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game,
                                     String[] loaders, File dir, List<String> installed, List<String> missing,
                                     List<String> conflicts) throws IOException, InterruptedException {
        return installFile(launcher, kind, hit, game, loaders, dir, installed, missing, conflicts, new java.util.HashSet<String>(), 0, null);
    }

    /**
     * 26.11.2026 (власник: «дозволь обирати версії модів перед установкою»): як вище, але саме файл {@code fileId}, який
     * гравець вибрав зі списку ({@link #fileChoices}). null: як раніше, найновіший.
     */
    public static String installFile(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game,
                                     String[] loaders, File dir, List<String> installed, List<String> missing,
                                     List<String> conflicts, String fileId) throws IOException, InterruptedException {
        return installFile(launcher, kind, hit, game, loaders, dir, installed, missing, conflicts, new java.util.HashSet<String>(), 0, fileId);
    }

    private static final Map<String, ModrinthBrowse.Hit> PACKS = new java.util.concurrent.ConcurrentHashMap<String, ModrinthBrowse.Hit>();

    /** 27.12.2026: модпак за нашим id ({@code cf-<номер>}), null: в каталозі його немає або це не модпак. Мережа. */
    public static ModrinthBrowse.Hit modpack(Launcher launcher, String id) throws IOException, InterruptedException {
        ModrinthBrowse.Hit known = PACKS.get(id);
        if (known != null) return known;
        JsonNode mod;
        try {
            mod = call(launcher, Collections.<String, Object>singletonMap("packFiles", numericId(id))).path("mod");
        } catch (IOException e) {
            // 400: це не модпак; 502: сам CurseForge не дав проєкту, тобто його прибрали
            String m = String.valueOf(e.getMessage());
            if (m.contains("got 400") || m.contains("got 502")) return null;
            throw e;
        }
        if (mod.path("id").asInt() <= 0) return null;
        ModrinthBrowse.Hit h = hitOf(mod, ModrinthBrowse.Kind.MODPACK);
        PACKS.put(id, h);
        return h;
    }

    /** 25.12.2026: назва, slug та іконка мода за нашим id, або null, якщо це не мод чи CurseForge не відповів. */
    public static ModrinthBrowse.Hit project(Launcher launcher, String id) throws InterruptedException {
        try {
            JsonNode mod = projectFiles(launcher, id, null, null).path("mod");
            ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
            h.id = id;
            h.slug = mod.path("slug").asText(null);
            h.title = mod.path("name").asText(id);
            h.iconUrl = mod.hasNonNull("icon") ? mod.path("icon").asText() : null;
            return h;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 27.12.2026: проєкт за адресою сторінки ({@link com.gummer.launcher.manage.ProjectLink}). CurseForge шукає лише за номером
     * або словами, тож без номера беремо зі знайденого той, чия адреса така сама. null: немає.
     */
    public static ModrinthBrowse.Hit bySlug(Launcher launcher, ModrinthBrowse.Kind kind, String slug, int id) throws IOException, InterruptedException {
        ModrinthBrowse.Hit h = null;
        if (id > 0) {
            if (kind == ModrinthBrowse.Kind.MODPACK) h = modpack(launcher, ID_PREFIX + id);
            else {
                JsonNode mod = projectFiles(launcher, ID_PREFIX + id, null, null).path("mod");
                if (mod.path("id").asInt() == id && mod.path("classId").asInt() == classOf(kind)) h = hitOf(mod, kind);
            }
            if (h != null && !slug.equalsIgnoreCase(h.slug)) h = null; // номер від іншого проєкту: віримо адресі
        }
        for (String q : new String[]{slug.replace('-', ' '), slug}) {
            if (h != null) break;
            for (ModrinthBrowse.Hit x : search(launcher, kind, q, null, null, null, Sort.BEST, 0).hits) {
                if (h == null && slug.equalsIgnoreCase(x.slug)) h = x;
            }
        }
        if (h != null) h.kind = kind;
        return h;
    }

    /**
     * 26.11.2026: файли мода (ресурспака, шейдера) під цю гру і завантажувач збірки, від новішого, у вигляді версій
     * Modrinth: для вибору версії перед встановленням. {@code id} це id файлу CurseForge.
     */
    public static List<ModrinthBrowse.PackVersion> fileChoices(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit,
                                                               String game, String[] loaders) throws IOException, InterruptedException {
        List<ModrinthBrowse.PackVersion> out = new ArrayList<ModrinthBrowse.PackVersion>();
        java.util.Set<String> ids = new java.util.HashSet<String>();
        String[] tries = kind == ModrinthBrowse.Kind.MOD && loaders != null ? loaders : new String[]{null};
        for (String l : tries) {
            for (JsonNode f : projectFiles(launcher, hit.id, game, l).path("files")) {
                boolean untaggedForge = "forge".equals(l) && f.path("loaders").size() == 0;
                if (l != null && !untaggedForge && !contains(f.path("loaders"), l)) continue;
                if (l != null && ANDROID.matcher(f.path("fileName").asText("")).find()) continue; // 25.12.2026: e4all, лише для Android
                String id = String.valueOf(f.path("id").asInt());
                if (!ids.add(id)) continue;
                ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
                v.id = id;
                v.name = f.path("name").asText(f.path("fileName").asText(id));
                v.number = v.name;
                v.type = f.path("type").asText("release");
                v.date = f.path("date").asText("");
                v.fileName = f.path("fileName").asText("");
                v.size = f.path("length").asLong(0);
                for (JsonNode d : f.path("deps")) {
                    String type = d.path("type").asText("");
                    if (("required".equals(type) || "incompatible".equals(type)) && d.path("modId").asInt() > 0) {
                        v.deps.add(new String[]{ID_PREFIX + d.path("modId").asInt(), type, null});
                    }
                }
                if (game != null) v.games.add(game);
                if (l != null) v.loaders.add(l);
                out.add(v);
            }
        }
        return out;
    }

    /**
     * 26.11.2026 (сумісні версії з CurseForge, {@link com.gummer.launcher.manage.CompatFix}): лише сам файл {@code fileId}
     * мода {@code hitId} (без залежностей і без запису в журнал) у {@code part}, зі звіркою sha1. Повертає назву файлу,
     * як вона на CurseForge. Файл, який автор дозволяє лише на сайті і якого немає на Modrinth: IOException (без вікна).
     */
    public static String downloadFile(Launcher launcher, String hitId, String game, String[] loaders, String fileId, File part)
            throws IOException, InterruptedException {
        for (String l : loaders) {
            JsonNode a = projectFiles(launcher, hitId, game, l);
            for (JsonNode f : a.path("files")) {
                if (!fileId.equals(String.valueOf(f.path("id").asInt()))) continue;
                ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
                h.id = hitId;
                CurseForge.FileInfo info = fileInfo(f, a.path("mod"), numericId(hitId), h);
                String fileName = info.fileName;
                if (fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.startsWith(".")
                        || !fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
                    throw new IOException("Unexpected file name: " + fileName);
                }
                CurseForge.ModrinthCopy exact = info.downloadUrl == null && info.sha1 != null
                        ? CurseForge.modrinthCopies(Collections.singletonList(info.sha1)).get(info.sha1.toLowerCase(java.util.Locale.ROOT)) : null;
                if (info.downloadUrl == null && exact == null) throw new IOException(NOT_DOWNLOADED);
                download(info, exact, part, fileName);
                return fileName;
            }
        }
        throw new IOException(ModrinthBrowse.NO_VERSION);
    }

    /** Номер версії з назви файлу CurseForge («kotlinforforge-6.0.0-all.jar» → 6.0.0). */
    private static final java.util.regex.Pattern FILE_VERSION = java.util.regex.Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)*)");

    private static final java.util.regex.Pattern ANDROID = java.util.regex.Pattern.compile("(?i)[-_.+]android(?=[-_.+])");

    /** 30.12.2026 (тікет #778): файл зі списку {@code badFiles} (mod-sets.json). */
    public static boolean badFile(String fileName, String game) {
        return com.gummer.launcher.manage.ModSets.knownBad(fileName, game);
    }

    /** 12.12.2026: {@link com.gummer.launcher.manage.KnownBadVersions} для файлу CurseForge (за slug і за назвою мода). */
    public static boolean knownBad(ModrinthBrowse.Hit hit, String fileName, String game, String loader) {
        // 25.12.2026 (тікет #669): e4all має на CurseForge окремий файл для Android, і для NeoForge лишився тільки він
        if (ANDROID.matcher(fileName).find()) return true;
        java.util.regex.Matcher m = FILE_VERSION.matcher(fileName);
        if (!m.find()) return false;
        String v = m.group(1);
        String slug = hit.slug != null ? hit.slug : "";
        String byName = fileName.replaceAll("[-_ ].*$", "");
        return com.gummer.launcher.manage.KnownBadVersions.bad(slug, v, game, loader)
                || com.gummer.launcher.manage.KnownBadVersions.bad(byName, v, game, loader);
    }

    private static String installFile(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game,
                                      String[] loaders, File dir, List<String> installed, List<String> missing,
                                      List<String> conflicts, java.util.Set<String> seen, int depth)
            throws IOException, InterruptedException {
        return installFile(launcher, kind, hit, game, loaders, dir, installed, missing, conflicts, seen, depth, null);
    }

    private static String installFile(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game,
                                      String[] loaders, File dir, List<String> installed, List<String> missing,
                                      List<String> conflicts, java.util.Set<String> seen, int depth, String fileId)
            throws IOException, InterruptedException {
        seen.add(hit.id);
        // як у Modrinth: мод без завантажувача не ставимо (прийшла б Forge-збірка у Fabric)
        if (kind == ModrinthBrowse.Kind.MOD && (loaders == null || loaders.length == 0)) throw new IOException(ModrinthBrowse.NO_VERSION);
        String[] tries = kind == ModrinthBrowse.Kind.MOD ? loaders : new String[]{null};
        JsonNode chosen = null, mod = null;
        for (String l : tries) {
            JsonNode a = projectFiles(launcher, hit.id, game, l);
            mod = a.path("mod");
            JsonNode fallback = null;
            for (JsonNode f : a.path("files")) {
                // 25.11.2026: старі файли (Minecraft 1.12.2 і раніше, Baubles 1.5.2) CurseForge не позначав завантажувачем
                // зовсім, а під фільтр Forge віддає їх сам; тоді інших завантажувачів ще не було, тож лише для Forge
                boolean untaggedForge = "forge".equals(l) && f.path("loaders").size() == 0;
                if (l != null && !untaggedForge && !contains(f.path("loaders"), l)) continue;
                // 12.12.2026 (тікети #350, #366): версія, яка на цій грі точно не запускається (KnownBadVersions), і з
                // CurseForge. Раніше Modrinth її відкидав, а запасний шлях через CurseForge ставив той самий файл
                if (fileId == null && kind == ModrinthBrowse.Kind.MOD && l != null && (knownBad(hit, f.path("fileName").asText(""), game, l)
                        || badFile(f.path("fileName").asText(""), game))) {
                    java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge " + f.path("fileName").asText("")
                            + ": known not to work on " + game + ", skipped");
                    continue;
                }
                if (fileId != null) {
                    // вибір гравця: лише цей файл
                    if (fileId.equals(String.valueOf(f.path("id").asInt()))) {
                        chosen = f;
                        break;
                    }
                    continue;
                }
                if ("release".equals(f.path("type").asText("release"))) {
                    chosen = f;
                    break;
                }
                if (fallback == null) fallback = f;
            }
            if (chosen == null) chosen = fallback;
            if (chosen != null) break;
        }
        // 20.12.2026 (тікет #539, як у Modrinth): залежність, якої на точну версію гри немає, з версії основної гри
        // цієї лінійки (26.4 для 26.4.1)
        if (chosen == null && fileId == null && depth > 0 && kind == ModrinthBrowse.Kind.MOD && game != null
                && game.matches("\\d+\\.\\d+\\.\\d+")) {
            String base = game.substring(0, game.lastIndexOf('.'));
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge " + hit.slug + ": nothing for "
                    + game + ", trying " + base);
            return installFile(launcher, kind, hit, base, loaders, dir, installed, missing, conflicts, seen, depth, null);
        }
        if (chosen == null) throw new IOException(ModrinthBrowse.NO_VERSION);

        CurseForge.FileInfo info = fileInfo(chosen, mod, numericId(hit.id), hit);
        String fileName = info.fileName;
        if (fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.startsWith(".")
                || !fileName.toLowerCase(java.util.Locale.ROOT).endsWith(kind.extension)) {
            throw new IOException("Unexpected file name: " + fileName);
        }
        dir.mkdirs();
        File target = new File(dir, fileName);
        if (target.exists() || new File(dir, fileName + ".disabled").exists()) {
            ModrinthBrowse.record(dir, hit.id, fileName);
            return fileName;
        }
        // 1.40.0: файл, який автор дозволяє лише на сайті CurseForge, спершу шукаємо на Modrinth як точну копію за sha1
        // (той самий файл байт у байт); для залежностей далі ще пошук того самого мода за назвою, і лише тоді браузер
        CurseForge.ModrinthCopy exact = info.downloadUrl == null && info.sha1 != null
                ? CurseForge.modrinthCopies(Collections.singletonList(info.sha1)).get(info.sha1.toLowerCase(java.util.Locale.ROOT)) : null;
        if (exact == null && depth > 0 && info.downloadUrl == null && kind == ModrinthBrowse.Kind.MOD) {
            // 24.11.2026: залежність, яку автор дозволяє лише на сайті CurseForge: якщо той самий мод є на Modrinth,
            // звідти, без браузера
            String mr = ModrinthBrowse.installSameAs(hit, game, loaders, dir, installed, missing, conflicts, seen, depth);
            if (mr != null) return mr;
        }
        File part = new File(dir, "." + fileName + ".part");
        try {
            download(info, exact, part, hit.title);
            // 26.12.2026 (тікет #701): Modrinth такий e4mc відкидає, а запасний шлях ставив би його з CurseForge
            if (kind == ModrinthBrowse.Kind.MOD && fileId == null && com.gummer.launcher.manage.LoginClash.clashes(part, dir)) {
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge " + fileName + ": does not work with Krypton, skipped");
                throw new IOException(ModrinthBrowse.NO_VERSION);
            }
            // 30.12.2026 (тікет #778): Modrinth мод з битим посиланням в описі відкидає, CurseForge теж не має його ставити
            String link = kind == ModrinthBrowse.Kind.MOD && fileId == null ? com.gummer.launcher.manage.BadDescriptor.link(part, loaders[0]) : null;
            if (link != null) {
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge " + fileName + ": broken link in the mod description (" + link + "), skipped");
                throw new IOException(ModrinthBrowse.NO_VERSION);
            }
            if (kind == ModrinthBrowse.Kind.MOD) {
                // мод з таким id уже є під іншою назвою файлу: другого такого самого гра не запустить, лишаємо наявний
                String existing = ModrinthBrowse.alreadyProvided(dir, part);
                if (existing != null) {
                    ModrinthBrowse.record(dir, hit.id, existing);
                    return existing;
                }
            }
            com.skcraft.launcher.install.FileMover.move(part, target);
        } finally {
            part.delete();
        }
        ModrinthBrowse.record(dir, hit.id, fileName);
        java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("Installed CurseForge " + kind.projectType + " " + hit.slug + " -> " + target);
        if (installed != null) installed.add(hit.title);
        if (kind == ModrinthBrowse.Kind.MOD) {
            dependencies(launcher, chosen, target, game, loaders, dir, installed, missing, conflicts, seen, depth);
        }
        return fileName;
    }

    /**
     * Файл CurseForge у {@code part}: напряму з CDN CurseForge, або точна копія з Modrinth ({@code exact}), або (автор
     * дозволяє лише сайт) через вікно «Скачай з CurseForge». Далі звірка sha1 (без sha1 розміру).
     */
    private static void download(CurseForge.FileInfo info, CurseForge.ModrinthCopy exact, File part, String title)
            throws IOException, InterruptedException {
        IOException gone = null;
        if (info.downloadUrl != null) {
            try {
                HttpRequest.get(CurseForge.fileUrl(info.downloadUrl)).execute().expectResponseCode(200).saveContent(part);
            } catch (IOException e) {
                // 25.12.2026 (тікет #669): автор прибрав файл з CurseForge: лишається точна копія на Modrinth
                if (!CurseForge.gone(e) || info.sha1 == null) throw e;
                exact = CurseForge.modrinthCopies(Collections.singletonList(info.sha1)).get(info.sha1.toLowerCase(java.util.Locale.ROOT));
                if (exact == null) throw e;
                gone = e;
            }
        }
        if (info.downloadUrl != null && gone == null) {
            // уже в part
        } else if (exact != null) {
            HttpRequest.get(new URL(exact.url)).execute().expectResponseCode(200).saveContent(part);
            if (!CurseForge.sha512(part).equalsIgnoreCase(exact.sha512)) throw new IOException("sha512 mismatch for " + info.fileName);
        } else {
            CurseForge.BlockedHandler h = CurseForge.blockedHandler();
            if (h == null || info.length <= 0) throw new IOException(NOT_DOWNLOADED);
            CurseForge.Blocked b = new CurseForge.Blocked(info, part);
            h.resolve(title, Collections.singletonList(b));
            if (!b.isDone()) throw new IOException(NOT_DOWNLOADED);
        }
        if (info.sha1 != null) {
            if (!CurseForge.sha1(part).equalsIgnoreCase(info.sha1)) throw new IOException("sha1 mismatch for " + info.fileName);
        } else if (info.length > 0 && part.length() != info.length) {
            throw new IOException("Size mismatch for " + info.fileName);
        }
    }

    /**
     * Обов'язкові залежності файлу ставляться, несумісні, що вже є в теці, йдуть у {@code conflicts}.
     * 16.12.2026 (тікет #452, TaCZ Tactical Breaching на Forge 1.20.1): автор записав на CurseForge обов'язковими і TaCZ, і
     * його порт під NeoForge. TaCZ встановлено, а гравцю було «не знайдено TaCZ NeoForge Port, без нього мод не працює,
     * вимкни його». Тепер те, чого не знайшлось, звіряється з самим jar ({@code owner}): усе, що він вимагає, вже є в
     * теці, то й повідомляти нема про що.
     */
    private static void dependencies(Launcher launcher, JsonNode file, File owner, String game, String[] loaders, File dir,
                                     List<String> installed, List<String> missing, List<String> conflicts,
                                     java.util.Set<String> seen, int depth) throws InterruptedException {
        List<String> mine = new java.util.ArrayList<String>();
        for (JsonNode d : file.path("deps")) {
            String id = ID_PREFIX + d.path("modId").asInt();
            boolean required = "required".equals(d.path("type").asText(""));
            if (seen.contains(id) || !required && conflicts == null) continue;
            ModrinthBrowse.Hit dep = new ModrinthBrowse.Hit();
            dep.id = id;
            try {
                JsonNode mod = projectFiles(launcher, id, null, null).path("mod");
                dep.slug = mod.path("slug").asText(null);
                dep.title = mod.path("name").asText(id);
            } catch (IOException e) {
                // не мод (наприклад, модпак) чи CurseForge не відповів: без нього, як у Modrinth
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge dependency " + id + " unavailable: " + e.getMessage());
                continue;
            }
            if (!required) {
                // 15.12.2026: без самого мода (Embeddium дає id «rubidium»), див. ModrinthBrowse.conflictInstalled
                if (ModrinthBrowse.conflictInstalled(dir, id, dep.slug, seen, java.util.Collections.<String>emptyList())) conflicts.add(dep.title);
                continue;
            }
            boolean here = ModrinthBrowse.looksInstalled(dir, id, dep.slug);
            seen.add(id);
            if (here || depth >= 3) continue;
            try {
                installFile(launcher, ModrinthBrowse.Kind.MOD, dep, game, loaders, dir, installed, missing, conflicts, seen, depth + 1);
            } catch (IOException e) {
                java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge dependency " + dep.slug + " not installed: " + e.getMessage());
                // 24.11.2026: тоді той самий мод з Modrinth, і лише якщо там теж немає, попередження
                if (ModrinthBrowse.installSameAs(dep, game, loaders, dir, installed, missing, conflicts, seen, depth + 1) == null) mine.add(dep.title);
            }
        }
        if (mine.isEmpty() || missing == null) return;
        if (com.gummer.launcher.manage.DepFetch.satisfied(owner, dir, loaders, game)) {
            java.util.logging.Logger.getLogger(CurseBrowse.class.getName()).info("CurseForge lists " + mine + " for " + owner.getName()
                    + ", but the mod itself already has everything it requires");
        } else {
            missing.addAll(mine);
        }
    }

    private static boolean contains(JsonNode array, String value) {
        for (JsonNode n : array) if (value.equalsIgnoreCase(n.asText())) return true;
        return false;
    }

    /** Дані файлу для завантаження: адреса лише з CDN CurseForge по https і лише якщо автор дозволяє лаунчери. */
    private static CurseForge.FileInfo fileInfo(JsonNode f, JsonNode mod, int modId, ModrinthBrowse.Hit hit) throws IOException {
        CurseForge.FileInfo info = new CurseForge.FileInfo();
        info.id = f.path("id").asInt();
        info.modId = modId;
        info.fileName = f.path("fileName").asText("");
        info.displayName = f.path("name").asText("");
        info.downloadUrl = f.hasNonNull("downloadUrl") ? f.path("downloadUrl").asText(null) : null;
        info.sha1 = f.hasNonNull("sha1") ? f.path("sha1").asText(null) : null;
        info.length = f.path("length").asLong(0);
        info.modName = mod.path("name").asText(hit.title != null ? hit.title : "");
        info.modUrl = mod.path("url").asText(hit.pageUrl != null ? hit.pageUrl : "");
        info.author = mod.path("author").asText(hit.author != null ? hit.author : "");
        info.classId = mod.path("classId").asInt(6);
        if (!mod.path("allowModDistribution").asBoolean(true)) info.downloadUrl = null;
        if (info.downloadUrl != null) {
            URL u = new URL(info.downloadUrl);
            if (!"https".equals(u.getProtocol()) || !CurseForge.HOSTS.contains(u.getHost().toLowerCase(java.util.Locale.ROOT))) {
                info.downloadUrl = null;
            }
        }
        return info;
    }

    /**
     * 24.11.2026: модпак з вікна «Збірка» (вкладка «Модпаки», «Знайти на CurseForge»): найновіша стабільна версія під
     * цю гру і завантажувач (інакше найновіша бета), далі як {@link #install}. Повертає назву нової збірки.
     */
    public static String installModpack(Launcher launcher, ModrinthBrowse.Hit hit, String game, String[] loaders,
                                        MrpackPacks importer) throws Exception {
        ModrinthBrowse.PackVersion pick = null, fallback = null;
        for (ModrinthBrowse.PackVersion v : versions(launcher, hit)) {
            if (game != null && !v.games.contains(game)) continue;
            if (loaders != null && loaders.length > 0 && !loaders[0].equals(v.loader())) continue;
            if ("release".equals(v.type)) {
                pick = v;
                break;
            }
            if (fallback == null) fallback = v;
        }
        if (pick == null) pick = fallback;
        if (pick == null) throw new IOException(ModrinthBrowse.NO_VERSION);
        return install(launcher, hit, pick, importer);
    }

    private static final Map<String, Object[]> VERSIONS = new java.util.concurrent.ConcurrentHashMap<String, Object[]>();

    /** 19.12.2026: «Перевірити оновлення» модпака питає версії заново. */
    public static void forgetVersions(String projectId) {
        if (projectId != null) VERSIONS.remove(projectId);
    }

    /** Версії модпака, які лаунчер уміє поставити (відомий завантажувач і версія гри), від новішої; з пам'яті 10 хв. */
    public static List<ModrinthBrowse.PackVersion> versions(Launcher launcher, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        int id = numericId(hit.id);
        Object[] c = VERSIONS.get(hit.id);
        if (c != null && System.currentTimeMillis() - (Long) c[0] < 10 * 60 * 1000L) {
            @SuppressWarnings("unchecked") List<ModrinthBrowse.PackVersion> l = (List<ModrinthBrowse.PackVersion>) c[1];
            return l;
        }
        JsonNode a = call(launcher, Collections.<String, Object>singletonMap("packFiles", id));
        JsonNode mod = a.path("mod");
        List<ModrinthBrowse.PackVersion> out = new ArrayList<ModrinthBrowse.PackVersion>();
        for (JsonNode f : a.path("files")) {
            ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
            v.id = String.valueOf(f.path("id").asInt());
            v.name = f.path("name").asText("");
            v.number = shortName(v.name, hit.title);
            v.type = f.path("type").asText("release");
            v.date = f.path("date").asText("");
            for (JsonNode g : f.path("games")) v.games.add(g.asText());
            for (JsonNode l : f.path("loaders")) v.loaders.add(l.asText());
            if (v.loader() == null || v.games.isEmpty()) continue;
            Collections.sort(v.games, CurseBrowse::compareGame); // game() бере останню, тобто найновішу
            CurseForge.FileInfo info = new CurseForge.FileInfo();
            info.id = f.path("id").asInt();
            info.modId = id;
            info.fileName = f.path("fileName").asText("");
            info.displayName = v.name;
            info.downloadUrl = f.hasNonNull("downloadUrl") ? f.path("downloadUrl").asText(null) : null;
            info.sha1 = f.hasNonNull("sha1") ? f.path("sha1").asText(null) : null;
            info.length = f.path("length").asLong(0);
            info.modName = hit.title;
            info.modUrl = mod.path("url").asText(hit.pageUrl != null ? hit.pageUrl : "");
            info.author = hit.author;
            info.classId = 4471;
            if (!mod.path("allowModDistribution").asBoolean(true)) info.downloadUrl = null;
            if (info.downloadUrl != null) {
                URL u = new URL(info.downloadUrl);
                if (!"https".equals(u.getProtocol()) || !CurseForge.HOSTS.contains(u.getHost().toLowerCase(java.util.Locale.ROOT))) {
                    info.downloadUrl = null;
                }
            }
            v.extra = info;
            out.add(v);
        }
        VERSIONS.put(hit.id, new Object[]{System.currentTimeMillis(), out});
        return out;
    }

    /**
     * Назва версії для списку: як її назвав автор («15.0.0-beta.4 for 26.3»), без «.zip» і без назви модпака на початку
     * («Better MC [FORGE] BMC4 v52» стає «v52»), якщо після неї щось лишається.
     */
    static String shortName(String fileName, String packTitle) {
        if (fileName == null) return "";
        String n = fileName.replaceAll("(?i)\\.zip$", "").trim();
        if (packTitle != null && !packTitle.isEmpty() && n.toLowerCase(java.util.Locale.ROOT).startsWith(packTitle.toLowerCase(java.util.Locale.ROOT))) {
            String rest = n.substring(packTitle.length()).replaceAll("^[\\s_:-]+", "").trim();
            if (!rest.isEmpty()) return rest;
        }
        return n;
    }

    private static int compareGame(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? parse(x[i]) : 0, q = i < y.length ? parse(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static int numericId(String hitId) throws IOException {
        if (!isCurseId(hitId) || !hitId.substring(ID_PREFIX.length()).matches("[0-9]{1,10}")) throw new IOException("Bad CurseForge id " + hitId);
        return Integer.parseInt(hitId.substring(ID_PREFIX.length()));
    }

    /**
     * Поставити цю версію модпака як нову збірку: zip з CDN CurseForge (звірка sha1, інакше розміру) або, якщо автор
     * дозволяє лише сайт, через вікно «Скачай з CurseForge»; далі імпорт zip-збірки. Повертає назву збірки.
     */
    public static String install(Launcher launcher, ModrinthBrowse.Hit hit, ModrinthBrowse.PackVersion version,
                                 MrpackPacks importer) throws Exception {
        CurseForge.FileInfo f = (CurseForge.FileInfo) version.extra;
        if (f == null) throw new IOException("No CurseForge file");
        launcher.getTemporaryDir().mkdirs();
        File tmp = File.createTempFile("gummer-cfpack-", ".zip", launcher.getTemporaryDir());
        try {
            importer.preferVersion(version.id, version.number);
            importer.preferTitle(hit.title);
            if (f.downloadUrl != null) {
                importer.setStatus(SharedLocale.tr("mrpack.status.connecting"), -1);
                HttpRequest req = HttpRequest.get(CurseForge.fileUrl(f.downloadUrl));
                importer.watch(req);
                try {
                    req.execute().expectResponseCode(200).saveContent(tmp);
                } finally {
                    importer.watch(null);
                }
            } else {
                CurseForge.BlockedHandler h = CurseForge.blockedHandler();
                if (h == null || f.length <= 0) throw new IOException("The author allows this modpack only on the CurseForge website");
                CurseForge.Blocked b = new CurseForge.Blocked(f, tmp);
                importer.setStatus(SharedLocale.tr("curseforge.status.blocked"), -1);
                h.resolve(hit.title, Collections.singletonList(b));
                if (!b.isDone()) throw new InterruptedException("The modpack file was not downloaded");
            }
            importer.setStatus(SharedLocale.tr("mrpack.status.reading"), -1);
            if (f.sha1 != null) {
                if (!CurseForge.sha1(tmp).equalsIgnoreCase(f.sha1)) throw new IOException("sha1 mismatch for the modpack");
            } else if (f.length > 0 && tmp.length() != f.length) {
                throw new IOException("Size mismatch for the modpack");
            }
            String name = importer.importFile(launcher, tmp, hit.id);
            File dir = new File(launcher.getInstancesDir(), name);
            ModrinthBrowse.savePackIcon(dir, hit);
            ModrinthBrowse.savePackBackground(dir, hit);
            MrpackPacks.dropIfCancelled(launcher, name);
            return name;
        } finally {
            tmp.delete();
        }
    }

}
