/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;

/**
 * 13.12.2026 (гаммер: «можливість обирати версії лоадерів в збірках своїх та скачаних з модрінта/курсфорджа + кнопку
 * повернути модлоадер збірки який вказав автор + прокачай помічника щоб він міг бачити проблеми»): вибір будь-якої
 * версії завантажувача під версію гри збірки у вікні «Збірка» (раніше лише меню «Версія Forge...» для розділів
 * завантажувачів і лише вгору помічником, {@link LoaderVersion#raise}).
 * <ul>
 *     <li>{@link #versions}: усі версії завантажувача для цієї гри (Forge, NeoForge за грою; Fabric, Quilt спільні);</li>
 *     <li>{@link #check}: які увімкнені моди з новою версією не запустяться (вимога з самого jar, {@link ModInfo#loaderMin});</li>
 *     <li>{@link #prepare}: для такого мода старіша версія з Modrinth, якій досить нової версії завантажувача (до
 *     {@link #MAX_TRIES} завантажень, кожна перевіряється по jar); {@link #apply} лише після згоди гравця, стара
 *     йде в {@link ModRollback};</li>
 *     <li>{@link #set}: записати версію (вгору чи вниз), збірка ставить завантажувач при наступному запуску; для збірок
 *     модпаків перед першою зміною запам'ятовується версія автора ({@link LoaderVersion#AUTHOR}), до неї веде
 *     {@link #author} і кнопка «Повернути версію автора».</li>
 * </ul>
 * Верхніх меж (мод хоче не новіший за X) моди майже не пишуть, і тут вони не перевіряються.
 */
public final class LoaderChoice {

    private static final Logger log = Logger.getLogger(LoaderChoice.class.getName());
    private static final String API = "https://api.modrinth.com/v2/";
    /** Скільки старіших версій мода найбільше качаємо, шукаючи ту, що йде під нову версію завантажувача. */
    static final int MAX_TRIES = 6;

    private LoaderChoice() {
    }

    /** Чи можна гравцю міняти версію завантажувача цієї збірки (свої збірки і модпаки Modrinth, CurseForge, імпорт). */
    public static boolean supported(Instance instance) {
        if (instance == null || !instance.isLocal() || !instance.isInstalled()) return false;
        if (InstanceMods.packModsLocked(instance)) return false; // GummerCraft, StalDayZ: версію тримає сервер
        return LoaderVersion.of(instance) != null;
    }

    /** Збірка модпака (Modrinth, CurseForge, імпорт): версію задумав автор, тому попередження і «Повернути». */
    public static boolean fromAuthor(Instance instance) {
        return instance != null && instance.isMrpack();
    }

    /** Версія завантажувача, яку задумав автор модпака (без версії гри), або null (своя збірка, невідомо). */
    public static String author(Instance instance) {
        if (!fromAuthor(instance)) return null;
        JsonNode i = com.gummer.launcher.modrinth.MrpackPacks.info(instance);
        if (i == null) return null;
        String l = i.path("loader").asText("");
        String v = i.hasNonNull(LoaderVersion.AUTHOR) ? i.path(LoaderVersion.AUTHOR).asText() : i.path("loaderVersion").asText(null);
        return v == null ? null : LoaderVersion.plain(l, v, i.path("mc").asText(null));
    }

    /** Чи стоїть зараз інша версія, ніж задумав автор. */
    public static boolean changedFromAuthor(Instance instance) {
        String a = author(instance);
        LoaderVersion now = LoaderVersion.of(instance);
        return a != null && now != null && ModVersionFix.compare(a, now.version) != 0;
    }

    /** Усі версії завантажувача для гри збірки, від новішої, у тому вигляді, як їх пише сам завантажувач (Forge з грою). */
    public static List<String> versions(Launcher launcher, LoaderVersion lv) {
        List<String> all = null;
        try {
            if ("fabric".equals(lv.loader)) all = com.gummer.launcher.fabric.FabricVersions.allLoaders(launcher); // 13.12.2026: не лише «stable» (це одна найновіша)
            else if ("quilt".equals(lv.loader)) all = com.gummer.launcher.quilt.QuiltVersions.loaders(launcher);
            else all = com.gummer.launcher.forge.ForgeVersions.versions(launcher, kind(lv)).get(lv.game);
        } catch (RuntimeException e) {
            log.info("Loader versions unavailable: " + e);
        }
        return all != null ? all : Collections.<String>emptyList();
    }

    /** Список версій і рекомендована, як їх дають {@link #versions} і {@link #recommended}. */
    public static final class Loaded {
        public final List<String> all;
        public final String recommended;
        final long at;

        Loaded(List<String> all, String recommended) {
            this.all = Collections.unmodifiableList(new ArrayList<String>(all));
            this.recommended = recommended;
            this.at = System.currentTimeMillis();
        }
    }

    /**
     * 13.12.2026 (гаммер: «Коли я відкриваю налаштування збірки то версія лоадера підгруждається на очах, десь пів
     * секунди. Бісить»): кожне відкриття картки «Модлоадер» качало список заново (Fabric Meta, maven Forge і NeoForge,
     * promotions Forge). Тепер список пам'ятається на {@link #FRESH_MS} і підтягується у фоні ({@link #warm}), щойно
     * збірку вибрано в головному вікні.
     */
    private static final java.util.Map<String, Loaded> MEMO = new java.util.concurrent.ConcurrentHashMap<String, Loaded>();
    private static final long FRESH_MS = 30 * 60_000L;
    private static final java.util.Set<String> WARMING = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    private static String key(LoaderVersion lv) {
        return lv.loader + "|" + lv.game;
    }

    /** Свіжий список з пам'яті (без мережі), або null. */
    public static Loaded cached(LoaderVersion lv) {
        Loaded l = lv == null ? null : MEMO.get(key(lv));
        return l != null && System.currentTimeMillis() - l.at < FRESH_MS ? l : null;
    }

    /** Список з пам'яті, а якщо його немає, з мережі (не з потоку інтерфейсу). Порожній список не запам'ятовується. */
    public static Loaded load(Launcher launcher, LoaderVersion lv) {
        Loaded l = cached(lv);
        if (l != null) return l;
        List<String> all = versions(launcher, lv);
        l = new Loaded(all, recommended(launcher, lv, all));
        if (!all.isEmpty()) MEMO.put(key(lv), l);
        return l;
    }

    /** Підтягнути список для збірки у фоні (збірка з модлоадером, встановлена чи ні). */
    public static void warm(final Launcher launcher, Instance instance) {
        LoaderVersion lv = null;
        try {
            lv = instance == null ? null : LoaderVersion.of(instance);
            if (lv == null) lv = LoaderVersion.beforeInstall(instance);
        } catch (RuntimeException e) {
            log.log(java.util.logging.Level.FINE, "Loader warm-up skipped", e);
        }
        if (lv == null || lv.game == null || cached(lv) != null || !WARMING.add(key(lv))) return;
        final LoaderVersion v = lv;
        Thread t = new Thread(() -> {
            try {
                load(launcher, v);
            } catch (RuntimeException e) {
                log.log(java.util.logging.Level.FINE, "Loader warm-up failed", e);
            } finally {
                WARMING.remove(key(v));
            }
        }, "GummerCraft loader versions");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Рекомендована версія: Forge з promotions, NeoForge найновіша не бета, Fabric та, що Fabric Meta позначає «stable»
     * (13.12.2026), Quilt найновіша зі списку (там і так без бет); або null.
     */
    public static String recommended(Launcher launcher, LoaderVersion lv, List<String> all) {
        if (all == null || all.isEmpty()) return null;
        if ("fabric".equals(lv.loader)) {
            List<String> stable = com.gummer.launcher.fabric.FabricVersions.loaders(launcher);
            for (String v : stable) if (all.contains(v)) return v;
            return null;
        }
        if ("quilt".equals(lv.loader)) return all.get(0);
        if (!"forge".equals(lv.loader) && !"neoforge".equals(lv.loader)) return null;
        return com.gummer.launcher.forge.ForgeVersions.recommended(launcher, kind(lv), lv.game, all);
    }

    private static com.gummer.launcher.forge.ForgeVersions.Kind kind(LoaderVersion lv) {
        return "forge".equals(lv.loader) ? com.gummer.launcher.forge.ForgeVersions.Kind.FORGE : com.gummer.launcher.forge.ForgeVersions.Kind.NEOFORGE;
    }

    /** Версія без версії гри: «1.20.1-47.2.0» -> «47.2.0», для порівнянь і для гравця. */
    public static String plain(LoaderVersion lv, String raw) {
        return LoaderVersion.plain(lv.loader, raw, lv.game);
    }

    public static boolean isBeta(String raw) {
        return raw != null && com.gummer.launcher.forge.ForgeVersions.isBeta(raw);
    }

    /** Мод, якому нова версія завантажувача не підійде. */
    public static final class Clash {
        public final InstanceMods.Mod mod;
        public final String title;
        /** Скільки мод вимагає (не нижче за). */
        public final String need;
        /**
         * 13.12.2026 (гаммер: «Нехай знаходить, просто кнопка "встановити" буде вести на сайт»): старіша версія з
         * CurseForge, яку автор дозволяє качати лише з сайту. Перевірити модлоадер до скачування не можна, тому
         * {@link #prepare} її не ставить, а вікно зміни пропонує скачати через «Скачай з CurseForge». null: немає.
         */
        public volatile com.gummer.launcher.curseforge.CurseBrowse.Pick siteOnly;

        Clash(InstanceMods.Mod mod, String title, String need) {
            this.mod = mod;
            this.title = title;
            this.need = need;
        }
    }

    /** Увімкнені моди, яким потрібна новіша версія завантажувача, ніж {@code plainVersion}. */
    public static List<Clash> check(Instance instance, LoaderVersion lv, String plainVersion) {
        LoaderVersion target = lv.withVersion(plainVersion);
        List<Clash> out = new ArrayList<Clash>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled) continue;
            ModInfo mi = ModInfo.of(m.file);
            String need = target.needOf(mi, m.file.getParentFile());
            if (need == null || target.satisfies(need)) continue;
            out.add(new Clash(m, mi.name != null ? mi.name : m.name, need));
        }
        return out;
    }

    /**
     * 28.12.2026: найвища вимога увімкнених модів, якої не дає версія {@code plainVersion}, або null: підходить усім. Вимога
     * під модлоадер іншої гри не рахується (такий мод показує перевірка модів).
     */
    public static String shortfall(Instance instance, LoaderVersion lv, String plainVersion) {
        String need = null;
        for (Clash k : check(instance, lv, plainVersion)) {
            if (lv.forGame(k.need) && (need == null || ModVersionFix.compare(k.need, need) > 0)) need = k.need;
        }
        return need;
    }

    /**
     * 28.12.2026 (журнал CDN: після «повернуто версію автора» 49 збоїв з 58 ігор, найчастіше екран «потрібен новіший
     * модлоадер»): чи можна повернути версію автора, тобто чи вона під цю гру і чи досить її теперішнім модам. Мод,
     * доданий чи оновлений після встановлення модпака, часто хоче новішу, і саме через нього версію колись підняли.
     */
    public static boolean authorFits(Instance instance) {
        String a = author(instance);
        LoaderVersion lv = LoaderVersion.of(instance);
        return a != null && lv != null && lv.forGame(a) && shortfall(instance, lv, a) == null;
    }

    /**
     * Записати версію {@code raw} (як у {@link #versions}) і позначити збірку до оновлення: завантажувач стане при
     * наступному запуску, моди, світи і налаштування не змінюються.
     */
    public static void set(Instance instance, String raw) throws IOException {
        LoaderVersion now = LoaderVersion.of(instance);
        if (now == null) throw new IOException("Unknown loader of " + instance.getName());
        if (raw == null || !raw.matches("[0-9A-Za-z.+_-]+")) throw new IOException("Bad loader version " + raw);
        File dir = instance.getDir();
        if (now.mrpack) {
            File f = new File(dir, com.gummer.launcher.modrinth.MrpackPacks.INFO);
            JsonNode i = com.gummer.launcher.util.Json.newMapper().readTree(f);
            if (!(i instanceof ObjectNode)) throw new IOException("Bad " + f.getName());
            LoaderVersion.rememberAuthor((ObjectNode) i);
            String stored = "forge".equals(now.loader) && now.game != null && !raw.startsWith(now.game + "-") ? now.game + "-" + raw : raw;
            ((ObjectNode) i).put("loaderVersion", stored);
            com.gummer.launcher.util.Json.newMapper().writerWithDefaultPrettyPrinter().writeValue(f, i);
            com.gummer.launcher.modrinth.MrpackPacks.forgetInfo(dir);
        } else if (instance.isFabric()) {
            com.gummer.launcher.fabric.FabricVersions.pinLoader(instance, raw);
        } else if (instance.isQuilt()) {
            com.gummer.launcher.quilt.QuiltVersions.pinLoader(instance, raw);
        } else if (instance.isForgeLike()) {
            com.gummer.launcher.forge.ForgeVersions.pinLoader(instance, raw);
        } else {
            Files.write(new File(dir, now.loader + "-loader.txt").toPath(), raw.getBytes(StandardCharsets.UTF_8));
        }
        if (instance.isLocal()) {
            instance.setUpdatePending(true);
            com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
        }
        log.info(instance.getName() + ": " + now.title() + " " + now.version + " -> " + plain(now, raw) + " (chosen by the player)");
    }

    /**
     * Версія, яку встановить нова збірка, якщо гравець нічого не вибрав: {@link #recommended} (так само вибирають
     * {@code FabricVersions}, {@code QuiltVersions}, {@code ForgeVersions.buildManifest}). null: список порожній.
     */
    public static String defaultFor(Launcher launcher, LoaderVersion lv, List<String> all) {
        if (all == null || all.isEmpty()) return null;
        Loaded c = cached(lv);
        String r = c != null ? c.recommended : recommended(launcher, lv, all);
        return r != null ? r : all.get(0);
    }

    /** Закріпити версію модлоадера нової збірки до встановлення (13.12.2026, вікно «Нова збірка»). */
    public static void pinBeforeInstall(Instance instance, String raw) throws IOException {
        if (raw == null || !raw.matches("[0-9A-Za-z.+_-]+")) throw new IOException("Bad loader version " + raw);
        if (instance.isFabric()) com.gummer.launcher.fabric.FabricVersions.pinLoader(instance, raw);
        else if (instance.isQuilt()) com.gummer.launcher.quilt.QuiltVersions.pinLoader(instance, raw);
        else if (instance.isForgeLike()) com.gummer.launcher.forge.ForgeVersions.pinLoader(instance, raw);
        else throw new IOException("Not a loader build: " + instance.getName());
        log.info(instance.getName() + ": loader " + raw + " chosen before install");
    }

    /** Повернути версію автора модпака. */
    public static void restoreAuthor(Instance instance) throws IOException {
        String a = author(instance);
        LoaderVersion now = LoaderVersion.of(instance);
        if (a == null || now == null) throw new IOException("No author loader version for " + instance.getName());
        set(instance, a);
    }

    /**
     * Старіша версія мода з Modrinth, уже скачана поруч ({@code .part}) і перевірена по jar, але ще не поставлена:
     * спершу гравець бачить «Create 6.0.8 → 0.5.1» (13.12.2026: проба показала, що підбір може відкотити мод з блоками
     * на кілька великих версій назад, а це ламає світи), і лише після його «так» {@link #apply}.
     */
    public static final class Candidate {
        public final Clash clash;
        public final String fromVersion;
        public final String toVersion;
        final File part;
        final String fileName;
        final String project;

        Candidate(Clash clash, String fromVersion, String toVersion, File part, String fileName, String project) {
            this.clash = clash;
            this.fromVersion = fromVersion;
            this.toVersion = toVersion;
            this.part = part;
            this.fileName = fileName;
            this.project = project;
        }

        /** Не ставити: прибрати скачаний файл. */
        public void discard() {
            if (part.exists() && !part.delete()) part.deleteOnExit();
        }
    }

    /**
     * Знайти для мода зі списку {@link #check} старішу версію, якій досить версії {@code plainVersion} завантажувача:
     * спершу на Modrinth, а якщо мода там немає чи жодна версія не підійшла, на CurseForge (13.12.2026, гаммер:
     * «курсфордж має страхувати модрінт ... і навпаки»). Від новішої вниз, лише старіші за поставлену, до
     * {@link #MAX_TRIES} завантажень на сайт. Нічого не міняє. null: не знайшлось ніде.
     */
    public static Candidate prepare(Instance instance, LoaderVersion lv, Clash k, String plainVersion)
            throws IOException, InterruptedException {
        long[] since = {0L};
        Candidate c = null;
        IOException mrError = null;
        try {
            c = prepareModrinth(instance, lv, k, plainVersion, since);
        } catch (IOException e) {
            mrError = e;
            log.info("Loader fit: Modrinth failed for " + k.mod.file.getName() + ": " + e.getMessage());
        }
        if (c != null) return c;
        Candidate cf = prepareCurse(instance, lv, k, plainVersion, since[0]);
        if (cf == null && mrError != null) throw mrError;
        return cf;
    }

    private static Candidate prepareModrinth(Instance instance, LoaderVersion lv, Clash k, String plainVersion, long[] sinceOut)
            throws IOException, InterruptedException {
        LoaderVersion target = lv.withVersion(plainVersion);
        File jar = k.mod.file;
        JsonNode now;
        try {
            now = ModrinthBrowse.getJson(API + "version_file/" + ModrinthBrowse.sha(jar, "SHA-1") + "?algorithm=sha1");
        } catch (IOException e) {
            log.info("Loader fit: " + jar.getName() + " is not on Modrinth");
            return null;
        }
        String project = now.path("project_id").asText(null);
        long since = ModUpdates.dateOf(now.path("date_published").asText(""));
        sinceOut[0] = since;
        if (project == null || !project.matches("[A-Za-z0-9]+")) return null;
        String game = lv.game != null ? lv.game : ModrinthBrowse.gameVersionOf(instance);
        JsonNode versions = ModrinthBrowse.getJson(API + "project/" + project + "/version?game_versions="
                + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc("[\"" + lv.loader + "\"]"));
        File dir = jar.getParentFile();
        String from = ModInfo.of(jar).version;
        if (from == null || from.contains("${")) from = now.path("version_number").asText("?");
        int tries = 0;
        for (JsonNode v : versions) {
            if (tries >= MAX_TRIES) break;
            if (since > 0 && ModUpdates.dateOf(v.path("date_published").asText("")) >= since) continue;
            JsonNode primary = ModUpdates.primaryFile(v);
            if (primary == null) continue;
            tries++;
            File part = ModUpdates.fetch(primary, dir);
            ModInfo info = ModInfo.of(part);
            if (!target.fits(info, dir)) {
                part.delete();
                continue;
            }
            String to = info.version != null && !info.version.contains("${") ? info.version : v.path("version_number").asText("?");
            log.info("Loader fit: " + jar.getName() + " can be " + primary.path("filename").asText("") + " for " + lv.title() + " " + plainVersion);
            return new Candidate(k, from, to, part, primary.path("filename").asText(""), project);
        }
        log.info("Loader fit: no " + lv.loader + " " + game + " version of " + jar.getName() + " fits " + plainVersion
                + " (" + tries + " tried)");
        return null;
    }

    /**
     * Те саме на CurseForge. Мод знаходиться за fingerprint файлу (тоді старіші це файли з меншим id), інакше за назвою
     * (тоді старіші за датою версії з Modrinth {@code since}, якщо вона є). Файли, які автор дозволяє лише на сайті і
     * копії яких на Modrinth немає, пропускаються: без файлу не перевірити, чи підходить він модлоадеру.
     */
    private static Candidate prepareCurse(Instance instance, LoaderVersion lv, Clash k, String plainVersion, long since)
            throws InterruptedException {
        LoaderVersion target = lv.withVersion(plainVersion);
        File jar = k.mod.file;
        String game = lv.game != null ? lv.game : ModrinthBrowse.gameVersionOf(instance);
        int modId;
        int nowFile = 0;
        int[] hit = com.gummer.launcher.curseforge.CurseBrowse.matchFile(jar);
        if (hit != null) {
            nowFile = hit[0];
            modId = hit[1];
        } else {
            ModInfo mi = ModInfo.of(jar);
            ModrinthBrowse.Hit want = new ModrinthBrowse.Hit();
            want.title = k.title;
            want.slug = mi.id;
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(want,
                    com.gummer.launcher.curseforge.CurseBrowse.searchMods(want.title, game, lv.loader));
            if (same == null || same.id == null || !com.gummer.launcher.curseforge.CurseBrowse.isCurseId(same.id)) {
                log.info("Loader fit: " + jar.getName() + " is not on CurseForge either");
                return null;
            }
            try {
                modId = Integer.parseInt(same.id.substring(com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX.length()));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        List<com.gummer.launcher.curseforge.CurseBrowse.Pick> files;
        try {
            files = com.gummer.launcher.curseforge.CurseBrowse.files(modId, game, lv.loader);
        } catch (IOException e) {
            log.info("Loader fit: CurseForge files unavailable for " + jar.getName() + ": " + e.getMessage());
            return null;
        }
        File dir = jar.getParentFile();
        // 13.12.2026: назва файлу з CurseForge, а не версія з jar: автори CurseForge часто її не міняють
        // (у WRB-Armor-0.4.1.jar записано 0.4.0, у 0.4.0 записано 0.1)
        String from = ModInfo.of(jar).version;
        if (from == null || from.contains("${")) from = jar.getName().replaceAll("(?i)\\.jar$", "");
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : files) {
            if (p.id == nowFile) from = p.displayName;
        }
        int tries = 0, siteOnly = 0;
        // найменший id файлу, який скачали і який не підійшов: старіша версія «лише з сайту» має бути старішою за нього
        int failedId = Integer.MAX_VALUE;
        List<com.gummer.launcher.curseforge.CurseBrowse.Pick> site = new ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : files) {
            if (nowFile > 0 ? p.id >= nowFile : since > 0 && ModUpdates.dateOf(p.date) >= since) continue;
            if (tries >= MAX_TRIES) { // далі лише збираємо версії «лише з сайту»
                if (p.siteOnly) site.add(p);
                continue;
            }
            File part;
            try {
                part = com.gummer.launcher.curseforge.CurseBrowse.fetchQuiet(p, dir);
            } catch (IOException e) {
                if (com.gummer.launcher.curseforge.CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage())) {
                    siteOnly++;
                    site.add(p); // копії на Modrinth немає: лише з сайту
                } else {
                    log.info("Loader fit: CurseForge " + p.fileName + " not downloaded: " + e.getMessage());
                }
                continue;
            }
            tries++;
            ModInfo info = ModInfo.of(part);
            if (!target.fits(info, dir)) {
                part.delete();
                failedId = Math.min(failedId, p.id);
                continue;
            }
            String to = p.displayName;
            log.info("Loader fit: " + jar.getName() + " can be CurseForge " + p.fileName + " for " + lv.title() + " " + plainVersion);
            return new Candidate(k, from, to, part, p.fileName, com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + modId);
        }
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : site) {
            if (p.id < failedId) {
                k.siteOnly = p;
                break;
            }
        }
        log.info("Loader fit: no CurseForge " + lv.loader + " " + game + " version of " + jar.getName() + " fits " + plainVersion
                + " (" + tries + " tried, " + siteOnly + " site-only skipped" + (k.siteOnly != null ? ", offering " + k.siteOnly.fileName : "") + ")");
        return null;
    }

    /**
     * Поставити знайдену версію замість старої. Стара йде в {@link ModRollback} (її можна повернути, як після
     * оновлення). Повертає новий файл.
     */
    public static File apply(Candidate c) throws IOException {
        File jar = c.clash.mod.file;
        File dest;
        try {
            dest = place(jar, c.part, c.fileName, c.fromVersion, c.project);
        } finally {
            c.discard();
        }
        log.info("Loader fit: " + jar.getName() + " -> " + c.fileName + " (" + c.fromVersion + " -> " + c.toVersion + ")");
        return dest;
    }

    /**
     * 13.12.2026: версія «лише з сайту» ({@link Clash#siteOnly}), яку гравець скачав через вікно «Скачай з CurseForge»:
     * якщо вона йде з {@code target}, стає замість мода (той після зміни вимкнений, нова версія вмикається, стара йде
     * в {@link ModRollback}) і записується в {@link LoaderMemory}. Не підходить: файл прибирається, null.
     */
    public static File applySite(Instance instance, Clash k, File part, LoaderVersion target) throws IOException {
        com.gummer.launcher.curseforge.CurseBrowse.Pick p = k.siteOnly;
        try {
            if (p == null || !target.fits(ModInfo.of(part), k.mod.file.getParentFile())) {
                log.info("Loader fit: site file " + (p != null ? p.fileName : part.getName()) + " needs a newer " + target.title());
                return null;
            }
            File jar = k.mod.file;
            if (!jar.isFile()) {
                String base = jar.getName().toLowerCase(java.util.Locale.ROOT).endsWith(InstanceMods.DISABLED)
                        ? jar.getName().substring(0, jar.getName().length() - InstanceMods.DISABLED.length()) : jar.getName();
                File off = new File(jar.getParentFile(), base + InstanceMods.DISABLED), on = new File(jar.getParentFile(), base);
                jar = off.isFile() ? off : on;
            }
            if (!jar.isFile()) throw new IOException("Mod file is gone: " + k.mod.file.getName());
            // вимкнений при зміні мод модпака записаний у disabled-mods.json, і перед запуском його вимкнуло б знову:
            // спершу ввімкнути звичайним шляхом (запис прибирається), потім замінити
            if (jar.getName().toLowerCase(java.util.Locale.ROOT).endsWith(InstanceMods.DISABLED)) {
                for (InstanceMods.Mod m : InstanceMods.list(instance)) {
                    if (m.file.equals(jar)) jar = InstanceMods.setEnabled(instance, m, true);
                }
            }
            String from = ModInfo.of(jar).version;
            if (from == null || from.contains("${")) from = jar.getName().replaceAll("(?i)\\.jar(\\.disabled)?$", "");
            File dest = place(jar, part, p.fileName, from, com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + p.modId);
            LoaderMemory.older(instance, k, dest, from, target);
            log.info("Loader fit: " + jar.getName() + " -> " + p.fileName + " (from the CurseForge site)");
            return dest;
        } finally {
            if (part.exists() && !part.delete()) part.deleteOnExit();
        }
    }

    /**
     * Поставити скачаний {@code part} як {@code fileName} замість {@code jar}; стара версія йде в {@link ModRollback}.
     * 13.12.2026: винесено з {@link #apply}, ним же ставить версії з CurseForge {@link ModSwap}.
     */
    static File place(File jar, File part, String fileName, String fromVersion, String project) throws IOException {
        File dir = jar.getParentFile();
        File dest = new File(dir, fileName);
        if (dest.equals(jar)) {
            ModRollback.keep(jar, fileName, fromVersion, project);
            com.skcraft.launcher.install.FileMover.move(part, dest);
        } else {
            com.skcraft.launcher.install.FileMover.move(part, dest);
            ModRollback.replace(jar, dest, fromVersion, project);
        }
        ModrinthBrowse.record(dir, project, fileName);
        return dest;
    }

    /** Назва для гравця, наприклад «Forge 47.2.0» чи «Fabric Loader 0.16.10». */
    public static String label(LoaderVersion lv, String raw) {
        return lv.title() + " " + plain(lv, raw);
    }
}
