/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * 17.11.2026: оновлення модів, які гравець поставив сам. Modrinth знаходить мод за sha1 файлу (назва файлу не важлива)
 * і віддає найновішу версію під цю гру і завантажувач: два запити на весь список ({@code POST /v2/version_files}
 * поточні версії і {@code POST /v2/version_files/update} найновіші), без запиту на кожен мод. Оновлення пропонується,
 * лише коли нова версія опублікована пізніше за поточну (бета, яку гравець поставив сам, не відкотиться на старіший
 * реліз). Моди модпака сюди не йдуть: їх оновлює сам модпак.
 *
 * <p>25.11.2026 (власник: «обов'язково задіюємо і курсфордж ... вони мають доповнювати та страхувати одне одного»):
 * файли, яких Modrinth не знає, шукаються на CurseForge за fingerprint (через наш проксі): три запити на весь список
 * (fingerprint -> мод і файл, найновіші файли модів під цю гру, дані файлів). Новіший там, де ID файлу більший
 * (CurseForge видає ID по зростанню). Запити до проксі не частіше разу на 1,5 с (у проксі 60 на хвилину з IP, а бейджі
 * перевіряють усі збірки підряд).</p>
 */
public final class ModUpdates {

    private static final Logger log = Logger.getLogger(ModUpdates.class.getName());
    static final String API = "https://api.modrinth.com/v2/";
    private static final long TTL = 30 * 60 * 1000L;
    /**
     * Хеш файлу + гра + завантажувачі -> {час, Update або NONE}. 17.11.2026: по кожному файлу, а не за весь список
     * (власник: «десь секунда проходить поки мені покаже кнопку "оновити все"»): фонова перевірка бейджа (UpdateBadges)
     * наповнює кеш, і вікно «Збірка» показує оновлення одразу, навіть якщо список модів трохи інший.
     */
    private static final Map<String, Object[]> CACHE = new ConcurrentHashMap<String, Object[]>();
    private static final Object NONE = new Object();

    /** Доступне оновлення одного мода. */
    public static final class Update {
        public final File file;
        public final String projectId;
        public final String versionNumber;
        final JsonNode version;
        final JsonNode primary;
        /** 18.11.2026: поставлена зараз версія (номер і дата публікації), для списку змін. */
        public final String currentNumber;
        final String currentDate;

        /** 25.11.2026: новий файл з CurseForge (тоді {@code version} і {@code primary} null), або null: з Modrinth. */
        public final com.gummer.launcher.curseforge.CurseForge.FileInfo cf;

        Update(File file, String projectId, String versionNumber, JsonNode version, JsonNode primary, String currentNumber, String currentDate) {
            this(file, projectId, versionNumber, version, primary, currentNumber, currentDate, null);
        }

        private Update(File file, String projectId, String versionNumber, JsonNode version, JsonNode primary, String currentNumber,
                       String currentDate, com.gummer.launcher.curseforge.CurseForge.FileInfo cf) {
            this.file = file;
            this.projectId = projectId;
            this.versionNumber = versionNumber;
            this.version = version;
            this.primary = primary;
            this.currentNumber = currentNumber;
            this.currentDate = currentDate;
            this.cf = cf;
        }

        /** Звідки нова версія: «CurseForge» чи «Modrinth». */
        public String source() {
            return cf != null ? "CurseForge" : "Modrinth";
        }
    }

    private ModUpdates() {
    }

    /** 20.12.2026: гравець сам натиснув «Перевірити оновлення»: питати сайти наново, без 30 хв кешу. */
    public static void forgetAll() {
        CACHE.clear();
    }

    /**
     * 01.12.2026 (власник: «позначки на модах ... підгружаються на очах і скачуть»): уже знайдене оновлення файлу з
     * кешу пам'яті (будь-якої давності: свіжа перевірка потім лише підтвердить чи прибере), без мережі, або null.
     */
    public static Update peek(File jar, String game, String[] loaders) {
        if (jar == null || game == null || loaders == null || loaders.length == 0) return null;
        String h = ModSides.sha1IfKnown(jar);
        if (h == null) return null;
        Object[] hit = CACHE.get(h + "|" + game + "|" + Arrays.toString(loaders));
        if (hit == null || !(hit[1] instanceof Update) || tooNew(h, (Update) hit[1])) return null;
        Update u = (Update) hit[1];
        if (!u.file.equals(jar)) u = rebind(u, jar);
        return HELD.contains(heldKey(u)) || REFUSED.contains(heldKey(u)) ? null : u;
    }

    /**
     * Які з цих файлів мають новішу версію на Modrinth чи CurseForge під гру {@code game} і завантажувач. Без
     * інтернету: порожньо. Викликати не з потоку інтерфейсу.
     */
    public static Map<File, Update> check(List<File> jars, String game, String[] loaders) {
        Map<File, Update> out = new HashMap<File, Update>();
        if (jars.isEmpty() || game == null || loaders == null || loaders.length == 0) return out;
        long t0 = System.nanoTime();
        Map<String, File> byHash = new LinkedHashMap<String, File>();
        for (File f : jars) {
            try {
                byHash.put(ModSides.sha1Cached(f), f);
            } catch (IOException e) {
                // файл зник чи зайнятий
            }
        }
        if (byHash.isEmpty()) return out;
        String suffix = "|" + game + "|" + Arrays.toString(loaders);
        boolean all = true;
        long now0 = System.currentTimeMillis();
        for (Map.Entry<String, File> e : byHash.entrySet()) {
            Object[] hit = CACHE.get(e.getKey() + suffix);
            if (hit == null || now0 - (Long) hit[0] >= TTL) {
                all = false;
                break;
            }
            if (hit[1] instanceof Update && !tooNew(e.getKey(), (Update) hit[1])) {
                Update u = (Update) hit[1];
                out.put(e.getValue(), u.file.equals(e.getValue()) ? u : rebind(u, e.getValue()));
            }
        }
        if (all) return held(out, game, loaders);
        out.clear();
        Map<String, Update> found = new HashMap<String, Update>();
        java.util.Set<String> onModrinth = new java.util.HashSet<String>();
        boolean modrinthOk = true;
        try {
            Map<String, Object> body = new HashMap<String, Object>();
            body.put("hashes", new ArrayList<String>(byHash.keySet()));
            body.put("algorithm", "sha1");
            JsonNode current = post("version_files", body);
            body.put("loaders", Arrays.asList(loaders));
            body.put("game_versions", java.util.Collections.singletonList(game));
            JsonNode latest = post("version_files/update", body);
            for (Map.Entry<String, File> e : byHash.entrySet()) {
                JsonNode now = current.path(e.getKey());
                JsonNode next = latest.path(e.getKey());
                if (!now.isMissingNode()) onModrinth.add(e.getKey());
                if (now.isMissingNode() || next.isMissingNode()) continue;
                if (now.path("id").asText("").equals(next.path("id").asText(""))) continue;
                // новіша лише за датою: поставлену руками бету не міняємо на старіший реліз
                if (next.path("date_published").asText("").compareTo(now.path("date_published").asText("")) <= 0) continue;
                // 28.11.2026 (власник: «ставлю ванілу і набори модів, все ставиться, але вони одразу хочуть апдейт (3
                // моди)»): version_files/update віддає найновішу будь-яку, і стабільні Fabric API, JEI, Sodium, які
                // щойно поставив лаунчер (він бере стабільні), одразу «оновлювались» на бети. Стабільну міняємо лише на
                // новішу стабільну; бету, поставлену руками, як і раніше на найновішу
                if ("release".equals(now.path("version_type").asText("release"))
                        && !"release".equals(next.path("version_type").asText("release"))) {
                    next = newerRelease(now, game, loaders);
                    if (next == null) continue;
                }
                JsonNode primary = primaryFile(next);
                if (primary == null) continue;
                if (e.getKey().equalsIgnoreCase(primary.path("hashes").path("sha1").asText(""))) continue;
                if (ModSets.knownBad(primary.path("filename").asText(""), game)) continue; // 30.12.2026 (тікет #778)
                // новіша є, але не йде під модлоадер збірки: 29.12.2026 питаємо і CurseForge, там буває проміжна
                if (TOO_NEW.contains(e.getKey() + "|" + next.path("id").asText(""))) continue;
                found.put(e.getKey(), new Update(e.getValue(), next.path("project_id").asText(null),
                        next.path("version_number").asText("?"), next, primary,
                        now.path("version_number").asText("?"), now.path("date_published").asText("")));
            }
        } catch (IOException | InterruptedException | RuntimeException e) {
            log.info("Mod updates are unavailable on Modrinth: " + e);
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                return out;
            }
            modrinthOk = false;
        }
        // 25.11.2026: чого Modrinth не знає (чи Modrinth не відповів), шукаємо на CurseForge
        Map<String, File> rest = new LinkedHashMap<String, File>();
        // 20.12.2026 (гаммер: «на модрінті нема, на курсфордж мені похуй»): і моди, які Modrinth знає, але новішої версії
        // там немає. Частина авторів викладає нові версії лише на CurseForge, і лаунчер писав «оновлень немає»
        for (Map.Entry<String, File> e : byHash.entrySet()) {
            if (!found.containsKey(e.getKey())) rest.put(e.getKey(), e.getValue());
        }
        boolean curseOk = true;
        Map<String, int[]> onCurse = new HashMap<String, int[]>(); // sha1 -> {fileId, modId}
        if (!rest.isEmpty()) {
            try {
                found.putAll(curse(rest, game, loaders, onModrinth, false, onCurse));
            } catch (IOException | RuntimeException e) {
                log.info("Mod updates are unavailable on CurseForge: " + e);
                curseOk = false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return out;
            }
        }
        // 29.12.2026, і навпаки: файл з CurseForge, новішого там немає, а на Modrinth той самий мод уже новіший
        if (modrinthOk) {
            onCurse.keySet().removeAll(onModrinth);
            onCurse.keySet().removeAll(found.keySet());
            try {
                found.putAll(newerOnModrinth(onCurse, byHash, game, loaders));
            } catch (IOException | RuntimeException e) {
                log.info("Mods from CurseForge not checked on Modrinth: " + e);
                curseOk = false; // «немає» не перевірено: не запам'ятовувати
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return out;
            }
        }
        long now = System.currentTimeMillis();
        for (String h : byHash.keySet()) {
            Update u = found.get(h);
            // кешуємо лише відповіді, а не «не вдалося спитати»: інакше 30 хв без оновлень після збою мережі
            if (u != null || modrinthOk && (curseOk || !rest.containsKey(h))) CACHE.put(h + suffix, new Object[]{now, u != null ? u : NONE});
        }
        for (Map.Entry<String, Update> e : found.entrySet()) out.put(e.getValue().file, e.getValue());
        log.info("Mod updates: " + out.size() + " of " + byHash.size() + " (" + rest.size() + " asked on CurseForge) in "
                + (System.nanoTime() - t0) / 1000000 + " ms");
        return held(out, game, loaders);
    }

    /** «шлях файлу|id версії чи файлу», яких не приймає інший мод тієї ж збірки ({@link LegacyDeps}): для {@link #peek}. */
    private static final java.util.Set<String> HELD = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    /** Те саме, але з'ясувалось лише зі скачаного jar (нова версія мода не приймає залежність збірки). До перезапуску лаунчера. */
    private static final java.util.Set<String> REFUSED = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private static String heldKey(Update u) {
        return u.file.getAbsolutePath() + "|" + (u.cf != null ? "cf" + u.cf.id : u.version.path("id").asText(""));
    }

    /**
     * 15.12.2026 (тікет #442): Forge до 1.13: версію, якої не приймає інший увімкнений мод (MixinBooter 12.7 для
     * UniversalModCore 1.3.1), не пропонуємо. Натомість найновіша, яку приймають усі, а немає такої: без оновлення. Кеш
     * вище спільний для всіх збірок, тож це рахується окремо для кожної.
     */
    private static Map<File, Update> held(Map<File, Update> found, String game, String[] loaders) {
        if (found.isEmpty() || !LegacyDeps.applies(game, loaders)) return found;
        Map<File, Update> out = new HashMap<File, Update>();
        for (Map.Entry<File, Update> e : found.entrySet()) {
            Update u = e.getValue();
            if (REFUSED.contains(heldKey(u))) continue;
            DepRanges.Cond c = e.getKey().getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED) ? null
                    : LegacyDeps.rejects(u.file, versionOf(u, game), game);
            if (c == null) {
                HELD.remove(heldKey(u));
                out.put(e.getKey(), u);
                continue;
            }
            HELD.add(heldKey(u));
            Update lower = fitting(u, game, loaders);
            log.info("Mod update held back: " + u.file.getName() + " -> " + u.versionNumber + " (" + c + ")"
                    + (lower != null ? ", offering " + lower.versionNumber : ""));
            if (lower != null && !REFUSED.contains(heldKey(lower))) out.put(e.getKey(), lower);
        }
        return out;
    }

    private static String versionOf(Update u, String game) {
        return u.cf != null ? LegacyDeps.version(null, u.cf.fileName, game)
                : LegacyDeps.version(u.versionNumber, u.primary == null ? null : u.primary.path("filename").asText(null), game);
    }

    /** Найновіша стабільна версія між поставленою і {@code u}, яку приймають усі моди збірки, або null. */
    private static Update fitting(Update u, String game, String[] loaders) {
        Update own = u.cf != null ? fittingCurse(u, game, loaders) : fittingModrinth(u, game, loaders);
        if (own != null) return own;
        // 29.12.2026: на своєму сайті такої немає: другий
        Update other;
        try {
            other = other(u, game, loaders);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        if (other == null) return null;
        String plain = versionOf(other, game);
        if (plain != null && LegacyDeps.rejects(u.file, plain, game) == null) return other;
        return other.cf != null ? fittingCurse(other, game, loaders) : fittingModrinth(other, game, loaders);
    }

    /** sha1 файлу, гра, модлоадери і сайт -> {час, Update або NONE}: {@link #held} питає про це й тоді, коли решта з кешу. */
    private static final Map<String, Object[]> OTHER = new ConcurrentHashMap<String, Object[]>();

    /** Те саме оновлення з другого сайту: для Modrinth з CurseForge, для CurseForge з Modrinth. Немає чи сайт не відповів: null. */
    static Update other(Update u, String game, String[] loaders) throws InterruptedException {
        try {
            String key = ModSides.sha1Cached(u.file) + "|" + game + "|" + Arrays.toString(loaders) + "|" + u.source();
            Object[] hit = OTHER.get(key);
            if (hit == null || System.currentTimeMillis() - (Long) hit[0] >= TTL) {
                Update x = u.cf != null ? sameOnModrinth(u, game, loaders)
                        : checkCurse(java.util.Collections.singletonList(u.file), game, loaders).get(u.file);
                OTHER.put(key, hit = new Object[]{System.currentTimeMillis(), x != null ? x : NONE});
            }
            return !(hit[1] instanceof Update) ? null : ((Update) hit[1]).file.equals(u.file) ? (Update) hit[1] : rebind((Update) hit[1], u.file);
        } catch (IOException | RuntimeException e) {
            log.info("The other site is unavailable for " + u.file.getName() + ": " + e);
        }
        return null;
    }

    /** Мод, якому на CurseForge новішого файлу немає: той самий на Modrinth, новіший за поставлений файл, або null. */
    static Update onModrinth(File jar, String game, String[] loaders) throws InterruptedException {
        com.gummer.launcher.curseforge.CurseForge.FileInfo i = curseIdentity(jar);
        if (i == null) return null;
        try {
            return modrinthSame(jar, i.modName, com.gummer.launcher.curseforge.CurseForge.slugOf(i.modUrl), label(i),
                    com.gummer.launcher.curseforge.CurseBrowse.fileDate(com.gummer.launcher.curseforge.CurseBrowse.shared(), i.modId, i.id, game, loaders),
                    game, loaders);
        } catch (IOException e) {
            log.info("CurseForge file date unavailable for " + jar.getName() + ": " + e.getMessage());
            return null;
        }
    }

    /** Оновлення з CurseForge {@code u}: той самий мод на Modrinth, новіший за поставлений файл, або null. */
    private static Update sameOnModrinth(Update u, String game, String[] loaders) throws IOException, InterruptedException {
        com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
        int[] at = launcher == null ? null : CurseFit.locate(u.file, game, loaders);
        if (at == null) return null;
        return modrinthSame(u.file, u.cf.modName, com.gummer.launcher.curseforge.CurseForge.slugOf(u.cf.modUrl), u.currentNumber,
                com.gummer.launcher.curseforge.CurseBrowse.fileDate(launcher, at[1], at[0], game, loaders), game, loaders);
    }

    private static Update fittingModrinth(Update u, String game, String[] loaders) {
        long since = dateOf(u.currentDate);
        if (since <= 0 || u.projectId == null || !u.projectId.matches("[A-Za-z0-9]+")) return null;
        try {
            for (JsonNode v : newerThan(u.projectId, game, loaders, since)) {
                JsonNode primary = primaryFile(v);
                if (primary == null || !"release".equals(v.path("version_type").asText("release"))) continue;
                Update x = new Update(u.file, u.projectId, v.path("version_number").asText("?"), v, primary, u.currentNumber, u.currentDate);
                String plain = versionOf(x, game);
                if (plain != null && LegacyDeps.rejects(u.file, plain, game) == null) return x;
            }
        } catch (IOException | RuntimeException e) {
            log.info("Mod versions unavailable for " + u.file.getName() + ": " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }

    /** 20.12.2026: те саме для оновлення з CurseForge (раніше мод просто лишався без оновлення). */
    private static Update fittingCurse(Update u, String game, String[] loaders) {
        com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
        try {
            int[] hit = com.gummer.launcher.curseforge.CurseBrowse.matchFile(u.file);
            if (launcher == null || hit == null) return null;
            for (String loader : loaders) {
                for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : com.gummer.launcher.curseforge.CurseBrowse.files(hit[1], game, loader)) {
                    if (p.id <= hit[0] || p.id >= u.cf.id || !p.release) continue;
                    String plain = LegacyDeps.version(null, p.fileName, game);
                    if (plain == null || LegacyDeps.rejects(u.file, plain, game) != null) continue;
                    List<com.gummer.launcher.curseforge.CurseForge.FileInfo> i = lookupSome(launcher, java.util.Collections.singletonList(p.id));
                    if (!i.isEmpty()) return new Update(u.file, u.projectId, label(i.get(0)), null, null, u.currentNumber, "", i.get(0));
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("CurseForge versions unavailable for " + u.file.getName() + ": " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }

    /**
     * 25.11.2026: лише CurseForge, і для файлів, які знає Modrinth: друга спроба, коли найновіша версія з Modrinth не
     * допомогла (виліт через клас, якого в ній немає). Без кешу. Помилки мережі: IOException.
     */
    public static Map<File, Update> checkCurse(List<File> jars, String game, String[] loaders) throws IOException, InterruptedException {
        Map<String, File> byHash = new LinkedHashMap<String, File>();
        for (File f : jars) byHash.put(ModSides.sha1Cached(f), f);
        Map<File, Update> out = new HashMap<File, Update>();
        for (Update u : curse(byHash, game, loaders, byHash.keySet(), true, null).values()) out.put(u.file, u);
        return out;
    }

    /**
     * 25.11.2026: що це за мод на CurseForge (за fingerprint): дані поставленого файлу, або null (файлу там немає чи
     * CurseForge недоступний). Для пошуку того самого мода на Modrinth.
     */
    public static com.gummer.launcher.curseforge.CurseForge.FileInfo curseIdentity(File jar) throws InterruptedException {
        com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (launcher == null || jar == null || !jar.isFile()) return null;
        try {
            long fp = com.gummer.launcher.curseforge.CurseForge.fingerprint(jar);
            gate();
            int[] m = com.gummer.launcher.curseforge.CurseForge.matchFingerprints(launcher, java.util.Collections.singletonList(fp)).get(fp);
            if (m == null) return null;
            gate();
            List<com.gummer.launcher.curseforge.CurseForge.FileInfo> l = lookupSome(launcher, java.util.Collections.singletonList(m[0]));
            return l.isEmpty() ? null : l.get(0);
        } catch (IOException | RuntimeException e) {
            log.info("CurseForge identity unavailable for " + jar.getName() + ": " + e);
            return null;
        }
    }

    /**
     * 25.11.2026 («і навпаки»): мод, якого Modrinth за файлом не знає (поставлений з CurseForge), але той самий мод там
     * є (точний збіг slug чи назви, {@link ModrinthBrowse#sameMod}): версія з Modrinth під цю гру і завантажувач,
     * опублікована пізніше за поставлений файл ({@code currentDate}, ISO; серед новіших спершу стабільна), як оновлення
     * цього файлу. Без дати поставленого файлу нічого не пропонується (стабільна на Modrinth буває старішою за бету з
     * CurseForge: JEI 1.12.2 4.22 проти 4.24). null: немає чи Modrinth недоступний.
     */
    public static Update modrinthSame(File jar, String title, String slug, String currentNumber, String currentDate,
                                      String game, String[] loaders) throws InterruptedException {
        if (jar == null || title == null || currentDate == null || currentDate.isEmpty() || game == null || loaders == null
                || loaders.length == 0 || dateOf(currentDate) <= 0) return null;
        try {
            ModrinthBrowse.Hit a = new ModrinthBrowse.Hit();
            a.title = title;
            a.slug = slug;
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(a, ModrinthBrowse.search(ModrinthBrowse.Kind.MOD, title, game, loaders, 0).hits);
            if (same == null || same.id == null || !same.id.matches("[A-Za-z0-9]+")) return null;
            StringBuilder l = new StringBuilder("[");
            for (int i = 0; i < loaders.length; i++) l.append(i > 0 ? "," : "").append('"').append(loaders[i]).append('"');
            JsonNode versions = ModrinthBrowse.getJson(API + "project/" + same.id + "/version?game_versions="
                    + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc(l.append(']').toString()));
            JsonNode chosen = null;
            for (JsonNode v : versions) { // від найновішої; лише новіші за поставлений файл, серед них спершу стабільна
                if (dateOf(v.path("date_published").asText("")) <= dateOf(currentDate)) break;
                if (chosen == null) chosen = v;
                if ("release".equals(v.path("version_type").asText(""))) {
                    chosen = v;
                    break;
                }
            }
            if (chosen == null) return null;
            JsonNode primary = primaryFile(chosen);
            if (primary == null) return null;
            if (ModSides.sha1Cached(jar).equalsIgnoreCase(primary.path("hashes").path("sha1").asText(""))) return null;
            log.info("Same mod on Modrinth for " + jar.getName() + ": " + same.slug + " " + chosen.path("version_number").asText("?")
                    + " (" + chosen.path("date_published").asText("") + " > " + currentDate + ")");
            return new Update(jar, same.id, chosen.path("version_number").asText("?"), chosen, primary,
                    currentNumber != null ? currentNumber : "?", currentDate); // дата: щоб далі перебрати і проміжні версії
        } catch (IOException | RuntimeException e) {
            log.info("Same mod on Modrinth unavailable for " + jar.getName() + ": " + e);
            return null;
        }
    }

    /**
     * Найновіша стабільна версія того самого проєкту під цю гру і завантажувач, опублікована пізніше за now, або null.
     * Окремий запит лише для модів, де стоїть стабільна, а найновіша бета (зазвичай кілька).
     */
    private static JsonNode newerRelease(JsonNode now, String game, String[] loaders) throws IOException, InterruptedException {
        String project = now.path("project_id").asText("");
        if (!project.matches("[A-Za-z0-9]+")) return null;
        StringBuilder l = new StringBuilder("[");
        for (int i = 0; i < loaders.length; i++) l.append(i > 0 ? "," : "").append('"').append(loaders[i]).append('"');
        JsonNode versions = ModrinthBrowse.getJson(API + "project/" + project + "/version?game_versions="
                + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc(l.append(']').toString()));
        long after = dateOf(now.path("date_published").asText(""));
        for (JsonNode v : versions) { // від найновішої
            if (dateOf(v.path("date_published").asText("")) <= after) return null;
            if ("release".equals(v.path("version_type").asText(""))) return v;
        }
        return null;
    }

    /** Дата ISO (Modrinth «2026-11-21T10:00:00.123Z», CurseForge «2026-11-21T10:00:00.12Z») у мс; не розібрано: 0. */
    static long dateOf(String iso) {
        try {
            return java.time.Instant.parse(iso).toEpochMilli();
        } catch (RuntimeException e) {
            try {
                return java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli();
            } catch (RuntimeException e2) {
                return 0;
            }
        }
    }

    /** sha1 файлу -> fingerprint CurseForge (рахується раз на вміст). */
    private static final Map<String, Long> FINGERPRINTS = new ConcurrentHashMap<String, Long>();
    private static final Object GATE = new Object();
    private static long nextCall;

    /** Не частіше разу на 1,5 с усім лаунчером (ліміт проксі 60 запитів на хвилину з IP). */
    private static void gate() throws InterruptedException {
        long wait;
        synchronized (GATE) {
            long now = System.currentTimeMillis();
            wait = nextCall - now;
            nextCall = Math.max(now, nextCall) + 1500;
        }
        if (wait > 0) Thread.sleep(wait);
    }

    /**
     * Оновлення з CurseForge для цих файлів (sha1 -> файл): sha1 -> Update. {@code strict}: файли, для яких новіший файл
     * має бути новішим і за номером у назві ({@link CurseFit#newerName}). {@code byName}: файлу на CurseForge немає
     * (скачаний з Modrinth, зібраний окремо), то шукати той самий мод за назвою ({@link CurseFit#locate}).
     * {@code known}: сюди {fileId, modId} кожного файлу, який CurseForge знає (може бути null).
     */
    private static Map<String, Update> curse(Map<String, File> byHash, String game, String[] loaders,
                                             java.util.Set<String> strict, boolean byName, Map<String, int[]> known)
            throws IOException, InterruptedException {
        Map<String, Update> found = new HashMap<String, Update>();
        com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (launcher == null || byHash.isEmpty() || game == null || loaders == null || loaders.length == 0) return found;
        Map<Long, String> byFp = new LinkedHashMap<Long, String>();
        for (Map.Entry<String, File> e : byHash.entrySet()) {
            Long fp = FINGERPRINTS.get(e.getKey());
            if (fp == null) {
                fp = com.gummer.launcher.curseforge.CurseForge.fingerprint(e.getValue());
                FINGERPRINTS.put(e.getKey(), fp);
            }
            byFp.put(fp, e.getKey());
        }
        gate();
        Map<Long, int[]> matches = com.gummer.launcher.curseforge.CurseForge.matchFingerprints(launcher, byFp.keySet());
        Map<Integer, Integer> currentFile = new HashMap<Integer, Integer>(); // modId -> поставлений fileId
        Map<Integer, String> hashOfMod = new HashMap<Integer, String>();
        for (Map.Entry<Long, int[]> e : matches.entrySet()) {
            if (e.getValue()[1] <= 0) continue;
            currentFile.put(e.getValue()[1], e.getValue()[0]);
            hashOfMod.put(e.getValue()[1], byFp.get(e.getKey()));
            if (known != null) known.put(byFp.get(e.getKey()), e.getValue());
        }
        if (byName) {
            for (Map.Entry<String, File> e : byHash.entrySet()) {
                if (hashOfMod.containsValue(e.getKey())) continue;
                int[] m = CurseFit.locate(e.getValue(), game, loaders);
                if (m == null || currentFile.containsKey(m[1])) continue;
                currentFile.put(m[1], m[0]);
                hashOfMod.put(m[1], e.getKey());
            }
        }
        if (currentFile.isEmpty()) return found;
        gate();
        Map<Integer, int[]> latest = com.gummer.launcher.curseforge.CurseBrowse.latestFiles(launcher, currentFile.keySet(), game, loaders);
        Map<Integer, Integer> nextFile = new HashMap<Integer, Integer>();
        List<Integer> ids = new ArrayList<Integer>();
        for (Map.Entry<Integer, Integer> e : currentFile.entrySet()) {
            int[] lf = latest.get(e.getKey());
            if (lf == null) continue;
            int cur = e.getValue();
            // новіший файл має більший ID. Спершу новіший стабільний; якщо новішого стабільного немає, найновіший
            // будь-який (так само робить Modrinth version_files/update); на старіший файл нічого не міняємо
            // 28.11.2026 (власник: «ставлю ванілу і набори модів, все ставиться, але вони одразу хочуть апдейт»): якщо
            // стоїть сам найновіший стабільний, новіша бета не оновлення (лаунчер ставить стабільні, ModrinthBrowse.install)
            int next = lf[0] > cur ? lf[0] : lf[0] == cur ? 0 : lf[1] > cur ? lf[1] : 0;
            if (next > 0) {
                nextFile.put(e.getKey(), next);
                ids.add(next);
                ids.add(cur);
            }
        }
        if (ids.isEmpty()) return found;
        Map<Integer, com.gummer.launcher.curseforge.CurseForge.FileInfo> info = new HashMap<Integer, com.gummer.launcher.curseforge.CurseForge.FileInfo>();
        gate();
        for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : lookupSome(launcher, ids)) info.put(i.id, i);
        for (Map.Entry<Integer, Integer> e : currentFile.entrySet()) {
            Integer next = nextFile.get(e.getKey());
            if (next == null) continue;
            com.gummer.launcher.curseforge.CurseForge.FileInfo nx = info.get(next), cur = info.get(e.getValue());
            String hash = hashOfMod.get(e.getKey());
            if (nx == null || hash == null || hash.equalsIgnoreCase(nx.sha1)) continue;
            if (TOO_NEW.contains(hash + "|cf" + nx.id) || ModSets.knownBad(nx.fileName, game)) continue;
            String curName = cur != null ? cur.fileName : byHash.get(hash).getName().replaceAll("(?i)\\.disabled$", "");
            if (strict.contains(hash) && !CurseFit.newerName(curName, nx.fileName, game)) continue;
            found.put(hash, new Update(byHash.get(hash), com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + e.getKey(),
                    label(nx), null, null, cur != null ? label(cur) : "?", "", nx));
        }
        return found;
    }

    /**
     * 29.12.2026 (гаммер: «де курсфордж не страхує модрінт та навпаки»): моди, поставлені з CurseForge, яких Modrinth за
     * файлом не знає ({@code mods}: sha1 -> {fileId, modId}): той самий проєкт на Modrinth (той самий slug і схожа назва)
     * одним запитом на всіх, далі версії кожного знайденого. Пропонується лише те, що новіше і за номером у назві файлу
     * ({@link CurseFit#surelyNewer}), і за датою.
     */
    private static Map<String, Update> newerOnModrinth(Map<String, int[]> mods, Map<String, File> byHash, String game, String[] loaders)
            throws IOException, InterruptedException {
        Map<String, Update> found = new java.util.concurrent.ConcurrentHashMap<String, Update>();
        com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (mods.isEmpty() || launcher == null) return found;
        List<Integer> ids = new ArrayList<Integer>();
        for (int[] m : mods.values()) ids.add(m[0]);
        gate();
        Map<Integer, com.gummer.launcher.curseforge.CurseForge.FileInfo> info = new HashMap<Integer, com.gummer.launcher.curseforge.CurseForge.FileInfo>();
        for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : lookupSome(launcher, ids)) info.put(i.id, i);
        Map<String, String> bySlug = new LinkedHashMap<String, String>(); // slug -> sha1
        for (Map.Entry<String, int[]> e : mods.entrySet()) {
            com.gummer.launcher.curseforge.CurseForge.FileInfo i = info.get(e.getValue()[0]);
            String slug = i == null ? null : com.gummer.launcher.curseforge.CurseForge.slugOf(i.modUrl);
            if (slug != null && slug.matches("[A-Za-z0-9_-]+")) bySlug.put(slug.toLowerCase(Locale.ROOT), e.getKey());
        }
        List<String> slugs = new ArrayList<String>(bySlug.keySet());
        List<java.util.concurrent.Callable<Void>> jobs = new ArrayList<java.util.concurrent.Callable<Void>>();
        for (int from = 0; from < slugs.size(); from += 100) {
            JsonNode page = ModrinthBrowse.getJson(API + "projects?ids=" + ModrinthBrowse.enc(
                    ModrinthBrowse.MAPPER.writeValueAsString(slugs.subList(from, Math.min(slugs.size(), from + 100)))));
            for (final JsonNode p : page) {
                final String hash = bySlug.get(p.path("slug").asText("").toLowerCase(Locale.ROOT));
                if (hash == null || !candidate(p, info.get(mods.get(hash)[0]).modName, game, loaders)) continue;
                final com.gummer.launcher.curseforge.CurseForge.FileInfo cur = info.get(mods.get(hash)[0]);
                jobs.add(() -> {
                    Update u = newerOnModrinth(launcher, p, cur, byHash.get(hash), hash, game, loaders);
                    if (u != null) found.put(hash, u);
                    return null;
                });
            }
        }
        ModSources.together(jobs);
        return found;
    }

    /** Чи проєкт Modrinth {@code p} той самий мод (slug уже збігся) і чи є в ньому щось під цю гру і модлоадер. */
    static boolean candidate(JsonNode p, String title, String game, String[] loaders) {
        if (!"mod".equals(p.path("project_type").asText("mod"))) return false;
        String a = ModrinthBrowse.plainName(title), b = ModrinthBrowse.plainName(p.path("title").asText(""));
        if (a.length() < 3 || b.length() < 3 || !a.contains(b) && !b.contains(a)) return false;
        boolean g = false, l = false;
        for (JsonNode x : p.path("game_versions")) g |= game.equals(x.asText(""));
        for (JsonNode x : p.path("loaders")) l |= Arrays.asList(loaders).contains(x.asText(""));
        return g && l;
    }

    private static Update newerOnModrinth(com.skcraft.launcher.Launcher launcher, JsonNode p,
                                          com.gummer.launcher.curseforge.CurseForge.FileInfo cur, File jar, String hash, String game,
                                          String[] loaders) throws IOException, InterruptedException {
        String id = p.path("id").asText("");
        if (!id.matches("[A-Za-z0-9]+")) return null;
        JsonNode best = null;
        for (JsonNode v : newerThan(id, game, loaders, 0)) { // від найновішої: стабільна, інакше найновіша
            if (primaryFile(v) == null || KnownBadVersions.bad(p.path("slug").asText(""), v.path("version_number").asText(""), game, loaders[0])
                    || ModSets.knownBad(primaryFile(v).path("filename").asText(""), game)) continue;
            if (best == null) best = v;
            if ("release".equals(v.path("version_type").asText("release"))) {
                best = v;
                break;
            }
        }
        if (best == null || TOO_NEW.contains(hash + "|" + best.path("id").asText(""))) return null;
        JsonNode primary = primaryFile(best);
        if (hash.equalsIgnoreCase(primary.path("hashes").path("sha1").asText(""))
                || !CurseFit.surelyNewer(cur.fileName, primary.path("filename").asText(""), game)) return null;
        gate();
        String date = com.gummer.launcher.curseforge.CurseBrowse.fileDate(launcher, cur.modId, cur.id, game, loaders);
        if (date == null || dateOf(date) <= 0 || dateOf(best.path("date_published").asText("")) <= dateOf(date)) return null;
        log.info("Newer on Modrinth than on CurseForge: " + jar.getName() + " -> " + primary.path("filename").asText(""));
        return new Update(jar, id, best.path("version_number").asText("?"), best, primary, label(cur), date);
    }

    /** Дані файлів CurseForge; файл, якого вже немає (автор прибрав), просто пропускається. */
    static List<com.gummer.launcher.curseforge.CurseForge.FileInfo> lookupSome(com.skcraft.launcher.Launcher launcher, List<Integer> ids)
            throws IOException, InterruptedException {
        try {
            return com.gummer.launcher.curseforge.CurseForge.lookup(launcher, ids);
        } catch (IOException e) {
            if (e.getMessage() == null || !e.getMessage().startsWith("CurseForge has no file")) throw e;
            List<com.gummer.launcher.curseforge.CurseForge.FileInfo> out = new ArrayList<com.gummer.launcher.curseforge.CurseForge.FileInfo>();
            for (Integer id : ids) {
                try {
                    out.addAll(com.gummer.launcher.curseforge.CurseForge.lookup(launcher, java.util.Collections.singletonList(id)));
                } catch (IOException gone) {
                    // цього файлу на CurseForge вже немає
                }
            }
            return out;
        }
    }

    /** Назва версії CurseForge для списку: як її назвав автор, інакше назва файлу без .jar. */
    private static String label(com.gummer.launcher.curseforge.CurseForge.FileInfo i) {
        String n = i.displayName != null && !i.displayName.trim().isEmpty() ? i.displayName.trim() : i.fileName;
        return n == null ? "?" : n.replaceAll("(?i)\\.jar$", "");
    }

    /**
     * 25.11.2026 (тікет #122): нова версія мода вимагає новіший завантажувач, ніж стоїть у збірці, і жодна з новіших
     * за поставлену під нього не йде. Мод лишається як був.
     */
    public static final class LoaderTooOld extends IOException {
        /** Завантажувач (fabric, quilt, forge, neoforge), що стоїть, і найменша версія, якої досить новішій версії мода. */
        public final String loader;
        public final String have;
        public final String need;
        public final String mod;

        LoaderTooOld(String mod, LoaderVersion have, String need) {
            super(mod + " needs " + have.title() + " " + need + " or later, the instance has " + have.version);
            this.mod = mod;
            this.loader = have.loader;
            this.have = have.version;
            this.need = need;
        }

        /** Для гравця (вікна «Мої моди», вильоту): «Новіша версія Create вимагає Fabric Loader 0.17.2 ...». */
        @Override
        public String getLocalizedMessage() {
            return com.skcraft.launcher.util.SharedLocale.tr("manage.mods.loaderTooOld", mod, LoaderVersion.title(loader), need, have);
        }
    }

    /**
     * 25.11.2026: «sha1 поставленого файлу|id найновішої версії», для яких жодна новіша версія не йде під завантажувач
     * збірки (до перезапуску лаунчера): таке оновлення більше не пропонується, інакше бейдж і «Оновити все» висіли б
     * вічно, а кожне натискання качало б ті самі файли.
     */
    private static final java.util.Set<String> TOO_NEW = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private static boolean tooNew(String sha1, Update u) {
        return TOO_NEW.contains(sha1 + "|" + (u.cf != null ? "cf" + u.cf.id : u.version.path("id").asText("")));
    }

    /** Скільки версій мода найбільше качаємо, шукаючи ту, що йде під завантажувач збірки. */
    private static final int MAX_TRIES = 6;

    /**
     * Поставити нову версію замість старого файлу: качається поруч, звіряється sha512, потім старий файл прибирається.
     * Вимкнений мод лишається вимкненим. Обов'язкові залежності нової версії ставляться, як при встановленні з
     * пошуку ({@code missing}, {@code conflicts} як у {@link ModrinthBrowse#install}). Повертає новий файл.
     * <p>
     * 25.11.2026 (тікет #122): найновіша версія може вимагати новіший завантажувач, ніж стоїть у збірці (Create для
     * Fabric 6.0.8 хоче Fabric Loader 0.17.2, а збірка на 0.16.0): тоді гра не запускається взагалі. Тож вимога з
     * самого jar звіряється з {@link LoaderVersion} збірки, і якщо не підходить, береться новіша за поставлену, але
     * старіша версія, що підходить (до {@link #MAX_TRIES} завантажень). Жодна не підходить: {@link LoaderTooOld},
     * мод лишається як був.
     */
    public static File apply(Update u, String game, String[] loaders, List<String> missing, List<String> conflicts)
            throws IOException, InterruptedException {
        return apply(u, game, loaders, missing, conflicts, null);
    }

    /**
     * Те саме, але не найновіша, а найменша версія, новіша за поставлену, у jar якої версія не нижча за {@code atLeast}
     * (для {@link ModVersionFix}: моду потрібна версія залежності від 1.3.4, тож ставимо першу таку, а не найновішу,
     * яка може вимагати ще щось). {@code atLeast} null: найновіша, як {@link #apply(Update, String, String[], List, List)}.
     * <p>
     * 29.12.2026 (гаммер: «де курсфордж не страхує модрінт та навпаки»): не вийшло зі свого сайту (не скачалось, жодна
     * версія не йде під збірку): те саме з другого. Не вийшло і там: помилка першого.
     */
    public static File apply(Update u, String game, String[] loaders, List<String> missing, List<String> conflicts, String atLeast)
            throws IOException, InterruptedException {
        Update other = null;
        if (u.cf != null && u.cf.downloadUrl == null) {
            // автор дозволяє лише з сайту: якщо на Modrinth не старіша версія, браузер не потрібен
            other = other(u, game, loaders);
            if (other != null && !CurseFit.surelyNewer(other.primary.path("filename").asText(""), u.cf.fileName, game)) {
                try {
                    return applyFrom(other, game, loaders, missing, conflicts, atLeast, null, null);
                } catch (IOException e) {
                    if (!u.file.isFile()) throw e;
                    log.info(u.file.getName() + ": not updated from Modrinth: " + e.getMessage());
                }
                other = null; // уже пробували
            }
        }
        try {
            return applyFrom(u, game, loaders, missing, conflicts, atLeast, null, null);
        } catch (IOException e) {
            if (!u.file.isFile()) throw e; // файл уже замінено, не вийшло щось після того
            if (other == null) other = other(u, game, loaders);
            if (other == null) throw e;
            log.info(u.file.getName() + ": not updated from " + u.source() + " (" + e.getMessage() + "), trying " + other.source());
            boolean unfit = e instanceof LoaderTooOld || e instanceof LegacyDeps.HeldBack;
            try {
                return applyFrom(other, game, loaders, missing, conflicts, atLeast,
                        unfit && u.primary != null ? u.primary.path("hashes").path("sha1").asText(null) : null, e);
            } catch (IOException second) {
                log.info(u.file.getName() + ": not updated from " + other.source() + " either: " + second.getMessage());
                throw u.file.isFile() ? e : second;
            }
        }
    }

    /**
     * З сайту самого {@code u}. CurseForge: найновіша, а не йде вона під збірку, то нижчі (лише новіші за поставлену).
     * {@code unfit}: sha1 файлу, який уже перевірено на другому сайті і який не підійшов ({@code why}).
     */
    private static File applyFrom(Update u, String game, String[] loaders, List<String> missing, List<String> conflicts, String atLeast,
                                  String unfit, IOException why) throws IOException, InterruptedException {
        if (u.cf == null) return applyOne(u, game, loaders, missing, conflicts, atLeast);
        IOException failed;
        if (unfit != null && unfit.equalsIgnoreCase(u.cf.sha1)) {
            if (why instanceof LoaderTooOld) TOO_NEW.add(ModSides.sha1Cached(u.file) + "|cf" + u.cf.id);
            failed = why;
        } else {
            try {
                return applyOne(u, game, loaders, missing, conflicts, atLeast);
            } catch (LoaderTooOld | LegacyDeps.HeldBack e) {
                failed = e;
            }
        }
        for (Update x : lower(u, game, loaders)) {
            if (!u.file.isFile()) break;
            try {
                File f = applyOne(x, game, loaders, missing, conflicts, atLeast);
                log.info("Mod updated from CurseForge, not the newest " + u.versionNumber + ": " + f.getName());
                return f;
            } catch (IOException e) {
                log.info("CurseForge " + x.cf.fileName + " does not fit either: " + e.getMessage());
            }
        }
        throw failed;
    }

    /** Файли CurseForge між поставленим і {@code u}, від новішого: стабільні, а немає їх, то бети. */
    private static List<Update> lower(Update u, String game, String[] loaders) throws InterruptedException {
        List<Update> out = new ArrayList<Update>();
        com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
        try {
            int[] at = launcher == null ? null : CurseFit.locate(u.file, game, loaders);
            if (at == null) return out;
            for (String loader : loaders) {
                List<Integer> stable = new ArrayList<Integer>(), beta = new ArrayList<Integer>();
                boolean site = false;
                for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : com.gummer.launcher.curseforge.CurseBrowse.files(at[1], game, loader)) {
                    if (p.id <= at[0] || p.id >= u.cf.id || ModSets.knownBad(p.fileName, game)) continue;
                    if (p.siteOnly && site) continue; // вікно «Скачай з CurseForge» не більше одного зайвого разу
                    site |= p.siteOnly;
                    (p.release ? stable : beta).add(p.id);
                }
                List<Integer> ids = stable.isEmpty() ? beta : stable;
                if (ids.isEmpty()) continue;
                for (com.gummer.launcher.curseforge.CurseForge.FileInfo i : lookupSome(launcher, ids.subList(0, Math.min(ids.size(), MAX_TRIES - 1)))) {
                    out.add(new Update(u.file, u.projectId, label(i), null, null, u.currentNumber, "", i));
                }
                break;
            }
        } catch (IOException | RuntimeException e) {
            log.info("CurseForge versions unavailable for " + u.file.getName() + ": " + e);
        }
        return out;
    }

    private static File applyOne(Update u, String game, String[] loaders, List<String> missing, List<String> conflicts, String atLeast)
            throws IOException, InterruptedException {
        File dir = u.file.getParentFile();
        LoaderVersion have = LoaderVersion.ofModsDir(dir);
        if (u.cf != null) {
            com.skcraft.launcher.Launcher launcher = com.gummer.launcher.curseforge.CurseBrowse.shared();
            if (launcher == null) throw new IOException("CurseForge is not ready");
            boolean legacy = LegacyDeps.applies(game, loaders) && !u.file.getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED);
            DepRanges.Cond no = legacy ? LegacyDeps.rejects(u.file, versionOf(u, game), game) : null;
            if (no != null) throw new LegacyDeps.HeldBack(nameOf(u.file), no);
            File nf = com.gummer.launcher.curseforge.CurseBrowse.replace(launcher, u.file, u.cf, u.currentNumber, game, loaders, missing, conflicts);
            // не йде під завантажувач збірки: повертаємо як було (інші версії перебирає applyFrom)
            ModInfo info = ModInfo.of(nf);
            no = legacy ? LegacyDeps.tooNewFor(nf, dir, game) : hidesLib(u, nf, dir, game, loaders);
            if (no != null) {
                ModRollback.Entry back = ModRollback.recentFor(nf);
                if (back != null) {
                    ModRollback.rollback(back);
                    REFUSED.add(heldKey(u));
                    throw new LegacyDeps.HeldBack(nameOf(u.file), no);
                }
            }
            // 06.12.2026 (власник, RLCraft: CreativeCore 1.10.70 замінено на 1.10.71, а вимога «2.0.0» так і лишилась):
            // з CurseForge ставиться найновіша, і якщо її версія все одно нижча за потрібну, це не виправлення: назад
            if (atLeast != null && info.version != null && !info.version.contains("${")
                    && ModVersionFix.compare(ModVersionFix.strip(info.version, game), ModVersionFix.strip(atLeast, game)) < 0) {
                ModRollback.Entry back = ModRollback.recentFor(nf);
                if (back != null) ModRollback.rollback(back);
                throw new IOException("No fitting version of " + u.file.getName() + " >= " + atLeast + " (found " + info.version + ")");
            }
            if (have != null && !have.fits(info, dir)) {
                ModRollback.Entry back = ModRollback.recentFor(nf);
                if (back != null) {
                    ModRollback.rollback(back);
                    // 20.12.2026: як і з Modrinth, вдруге не пропонувати: інакше «Оновити все» качало б його щоразу
                    if (u.file.isFile()) TOO_NEW.add(ModSides.sha1Cached(u.file) + "|cf" + u.cf.id);
                    log.info("Mod update rolled back, needs a newer loader: " + nf.getName() + " (" + have.needOf(info, dir) + " > " + have.version + ")");
                    throw new LoaderTooOld(info.name != null ? info.name : nf.getName(), have, have.needOf(info, dir));
                }
            }
            return nf;
        }
        Picked p = pick(u, game, loaders, dir, have, atLeast);
        String fileName = p.primary.path("filename").asText("");
        boolean disabled = u.file.getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED);
        File target = new File(dir, disabled ? fileName + InstanceMods.DISABLED : fileName);
        try {
            // 19.11.2026 (власник: «Відкат моду після оновлення ... давай»): стара версія не видаляється, а йде в
            // .gummer/mod-prev (ModRollback): після вильоту через цей мод помічник запропонує повернути її
            if (!target.equals(u.file) && target.exists()) {
                // нова версія вже лежить поруч (поставили руками): лишаємо її, прибираємо стару
                if (!ModRollback.keep(u.file, target.getName(), u.currentNumber, u.projectId)) Files.delete(u.file.toPath());
            } else if (target.equals(u.file)) {
                // та сама назва файлу: стару спершу в сховище, інакше нова її перезапише
                ModRollback.keep(u.file, target.getName(), u.currentNumber, u.projectId);
                com.skcraft.launcher.install.FileMover.move(p.part, target);
            } else {
                com.skcraft.launcher.install.FileMover.move(p.part, target);
                ModRollback.replace(u.file, target, u.currentNumber, u.projectId);
            }
        } finally {
            p.part.delete();
        }
        if (u.projectId != null) ModrinthBrowse.record(dir, u.projectId, fileName);
        log.info("Mod updated: " + u.file.getName() + " -> " + target.getName()
                + (p.version == u.version ? "" : " (" + p.version.path("version_number").asText("?") + ", not the newest " + u.versionNumber + ")"));
        ModrinthBrowse.dependencies(p.version, game, loaders, dir, null, missing, conflicts,
                new java.util.HashSet<String>(java.util.Collections.singleton(String.valueOf(u.projectId))), 0);
        return target;
    }

    /** Вибрана версія: дані з Modrinth і вже скачаний і звірений файл ({@code part}, поруч з модом). */
    private static final class Picked {
        final JsonNode version;
        final JsonNode primary;
        final File part;

        Picked(JsonNode version, JsonNode primary, File part) {
            this.version = version;
            this.primary = primary;
            this.part = part;
        }
    }

    /**
     * Яку версію ставити. Звичайне оновлення: найновіша, а якщо вона не йде під завантажувач збірки, наступні від
     * новішої вниз (лише новіші за поставлену). {@code atLeast}: від найстарішої з новіших за поставлену вгору, перша,
     * у jar якої версія не нижча за {@code atLeast} і яка йде під завантажувач. Кожна перевіряється по самому jar.
     */
    private static Picked pick(Update u, String game, String[] loaders, File dir, LoaderVersion have, String atLeast)
            throws IOException, InterruptedException {
        long since = dateOf(u.currentDate);
        boolean canList = since > 0 && u.projectId != null && u.projectId.matches("[A-Za-z0-9]+");
        List<JsonNode> cands = new ArrayList<JsonNode>();
        boolean listed = false;
        if (atLeast != null && canList) {
            cands.addAll(newerThan(u.projectId, game, loaders, since));
            java.util.Collections.reverse(cands); // від найстарішої
            // 13.12.2026 (тікет #403): спершу стабільні, потім бети (порядок усередині той самий). Раніше шість спроб
            // ішли на 0.9.3-beta.1 ... beta.5, і до 0.9.4 черга не доходила
            List<JsonNode> stable = new ArrayList<JsonNode>(), other = new ArrayList<JsonNode>();
            for (JsonNode v : cands) ("release".equals(v.path("version_type").asText("release")) ? stable : other).add(v);
            cands.clear();
            cands.addAll(stable);
            cands.addAll(other);
            listed = true;
        }
        if (cands.isEmpty()) cands.add(u.version);
        String loaderNeed = null;
        String found = null;
        // 15.12.2026 (тікет #442): Forge до 1.13, умови версій з @Mod, в обидва боки
        boolean legacy = LegacyDeps.applies(game, loaders) && !u.file.getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED);
        DepRanges.Cond heldBy = null;
        int tries = 0;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (int i = 0; i < cands.size() && tries < MAX_TRIES; i++) {
            JsonNode v = cands.get(i);
            if (!seen.add(v.path("id").asText(""))) continue;
            String number = v.path("version_number").asText("");
            JsonNode primary = primaryFile(v);
            // номер версії на Modrinth не завжди той, що в jar: без завантаження пропускаємо лише явно старі
            boolean skip = primary == null || atLeast != null && !number.isEmpty() && Character.isDigit(number.charAt(0))
                    && ModVersionFix.compare(ModVersionFix.strip(number, game), ModVersionFix.strip(atLeast, game)) < 0;
            if (!skip && legacy) {
                DepRanges.Cond no = LegacyDeps.rejects(u.file, LegacyDeps.version(number, primary.path("filename").asText(null), game), game);
                if (no != null) {
                    skip = true;
                    heldBy = no;
                }
            }
            if (!skip) {
                tries++;
                File part = fetch(primary, dir);
                DepRanges.Cond no = legacy ? LegacyDeps.tooNewFor(part, dir, game) : hidesLib(u, part, dir, game, loaders);
                if (no != null) {
                    part.delete();
                    heldBy = no;
                    log.info(u.file.getName() + ": " + number + " does not fit the build: " + no);
                    if (!listed && canList && i == cands.size() - 1) {
                        cands.addAll(newerThan(u.projectId, game, loaders, since));
                        listed = true;
                    }
                    continue;
                }
                // 30.12.2026 (тікет #778): з такою версією гра не запуститься, далі старіша, але новіша за поставлену
                String link = BadDescriptor.link(part, loaders[0]);
                if (link != null) {
                    part.delete();
                    log.info(u.file.getName() + ": " + number + " has a broken link in its description (" + link + "), skipped");
                    try {
                        TOO_NEW.add(ModSides.sha1Cached(u.file) + "|" + u.version.path("id").asText(""));
                    } catch (IOException ignored) {
                        // лише не запам'ятається
                    }
                    if (!listed && canList && i == cands.size() - 1) {
                        cands.addAll(newerThan(u.projectId, game, loaders, since));
                        listed = true;
                    }
                    continue;
                }
                ModInfo info = ModInfo.of(part);
                boolean loaderOk = have == null || have.fits(info, dir);
                boolean versionOk = atLeast == null || info.version == null || info.version.contains("${")
                        || ModVersionFix.compare(ModVersionFix.strip(info.version, game), ModVersionFix.strip(atLeast, game)) >= 0;
                if (loaderOk && versionOk) return new Picked(v, primary, part);
                part.delete();
                if (!loaderOk) {
                    String need = have.needOf(info, dir);
                    log.info(u.file.getName() + ": " + number + " needs " + have.title() + " " + need + ", the instance has " + have.version);
                    if (loaderNeed == null || ModVersionFix.compare(need, loaderNeed) < 0) loaderNeed = need;
                } else {
                    found = info.version;
                }
            }
            if (!listed && canList && i == cands.size() - 1) {
                // найновіша не підійшла: далі версії від новішої вниз, лише новіші за поставлену
                cands.addAll(newerThan(u.projectId, game, loaders, since));
                listed = true;
            }
        }
        if (heldBy != null && loaderNeed == null) {
            REFUSED.add(heldKey(u)); // не TOO_NEW: той спільний для всіх збірок з цим файлом, а в інших версія може підходити
            throw new LegacyDeps.HeldBack(nameOf(u.file), heldBy);
        }
        if (loaderNeed != null && have != null) {
            try {
                TOO_NEW.add(ModSides.sha1Cached(u.file) + "|" + u.version.path("id").asText(""));
            } catch (IOException ignored) {
                // лише не запам'ятається
            }
            String name = ModInfo.of(u.file).name;
            throw new LoaderTooOld(name != null ? name : u.file.getName(), have, loaderNeed);
        }
        throw new IOException("No fitting version of " + u.file.getName() + (atLeast != null ? " >= " + atLeast : "")
                + (found != null ? " (found " + found + ")" : ""));
    }

    /** 25.12.2026 (тікет #675): нова версія сховає MixinExtras від інших модів збірки ({@link HiddenMixinExtras}). */
    private static DepRanges.Cond hidesLib(Update u, File fresh, File dir, String game, String[] loaders) {
        if (loaders == null || loaders.length == 0 || u.file.getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED)) return null;
        return HiddenMixinExtras.adding(fresh, dir, loaders[0], game);
    }

    private static String nameOf(File jar) {
        String name = ModInfo.of(jar).name;
        return name != null ? name : jar.getName();
    }

    /** Версії мода під цю гру і завантажувач, опубліковані пізніше за {@code since}, від найновішої. */
    static List<JsonNode> newerThan(String projectId, String game, String[] loaders, long since) throws IOException, InterruptedException {
        StringBuilder l = new StringBuilder("[");
        for (int i = 0; i < loaders.length; i++) l.append(i > 0 ? "," : "").append('"').append(loaders[i]).append('"');
        JsonNode versions = ModrinthBrowse.getJson(API + "project/" + projectId + "/version?game_versions="
                + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc(l.append(']').toString()));
        List<JsonNode> out = new ArrayList<JsonNode>();
        for (JsonNode v : versions) if (dateOf(v.path("date_published").asText("")) > since) out.add(v);
        return out;
    }

    /** Скачати файл версії поруч з модами як {@code .назва.part} і звірити sha512 (лише cdn.modrinth.com). */
    static File fetch(JsonNode primary, File dir) throws IOException, InterruptedException {
        String fileName = primary.path("filename").asText("");
        String sha512 = primary.path("hashes").path("sha512").asText(null);
        URL url = new URL(primary.path("url").asText(""));
        if (!"https".equals(url.getProtocol()) || !ModrinthBrowse.CDN_HOST.equalsIgnoreCase(url.getHost())) {
            throw new IOException("Not a Modrinth file: " + url.getHost());
        }
        if (fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.startsWith(".")
                || !fileName.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("Unexpected file name: " + fileName);
        }
        if (sha512 == null || !sha512.matches("[0-9a-fA-F]{128}")) throw new IOException("No sha512 for " + fileName);
        File part = new File(dir, "." + fileName + ".part");
        boolean ok = false;
        try {
            HttpRequest.get(url).execute().expectResponseCode(200).saveContent(part);
            if (!ModrinthBrowse.sha(part, "SHA-512").equalsIgnoreCase(sha512)) throw new IOException("sha512 mismatch for " + fileName);
            ok = true;
            return part;
        } finally {
            if (!ok) part.delete();
        }
    }

    private static Update rebind(Update u, File f) {
        return new Update(f, u.projectId, u.versionNumber, u.version, u.primary, u.currentNumber, u.currentDate, u.cf);
    }

    /**
     * 18.11.2026 (власник: «список змін і для модів» «хороша ідея»): що написав автор мода про версії між поставленою
     * і новою (під цю гру і завантажувач, від нової вниз, до 10 версій), простим текстом. Не вдалось отримати список
     * версій: лише текст нової версії. Порожньо: автор нічого не написав. Не з потоку інтерфейсу.
     */
    public static String changelog(Update u, String game, String[] loaders) {
        // 25.11.2026: список змін CurseForge наш проксі поки не віддає
        if (u.cf != null) return com.skcraft.launcher.util.SharedLocale.tr("manage.mods.curseNoChangelog");
        StringBuilder out = new StringBuilder();
        String newDate = u.version.path("date_published").asText("");
        try {
            int n = 0;
            for (ModrinthBrowse.PackVersion v : ModrinthBrowse.modVersions(u.projectId)) {
                if (v.date == null || v.date.compareTo(u.currentDate) <= 0 || v.date.compareTo(newDate) > 0) continue;
                if (game != null && !v.games.contains(game)) continue;
                boolean loaderOk = loaders == null;
                if (loaders != null) for (String l : loaders) loaderOk |= v.loaders.contains(l);
                if (!loaderOk) continue;
                append(out, v.number, v.date, v.changelog);
                if (++n >= 10 || out.length() > 12000) break;
            }
        } catch (IOException | InterruptedException | RuntimeException e) {
            log.info("Mod changelog list unavailable for " + u.projectId + ": " + e);
        }
        if (out.length() == 0) append(out, u.versionNumber, newDate, u.version.path("changelog").asText(""));
        return out.toString().trim();
    }

    private static void append(StringBuilder out, String number, String date, String md) {
        String text = com.gummer.launcher.modrinth.MrpackUpdate.plain(md);
        out.append(out.length() > 0 ? "\n\n" : "").append(number);
        if (date != null && date.length() >= 10) out.append("  (").append(date, 8, 10).append('.').append(date, 5, 7).append('.').append(date, 0, 4).append(')');
        out.append('\n').append(text.isEmpty() ? com.skcraft.launcher.util.SharedLocale.tr("mrpack.update.noChangelog") : text);
    }

    static JsonNode primaryFile(JsonNode version) {
        return SourcesJar.mainFile(version);
    }

    static JsonNode post(String path, Map<String, Object> body) throws IOException, InterruptedException {
        return ModrinthBrowse.MAPPER.readTree(HttpRequest.post(new URL(API + path)).bodyJson(body)
                .execute().expectResponseCode(200).returnContent().asString("UTF-8"));
    }
}
