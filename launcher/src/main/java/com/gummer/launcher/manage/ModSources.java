/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * 26.11.2026 (власник: «шукати і на Modrinth, і на CurseForge ... обидва джерела за потреби»): один мод (шейдерпак)
 * за slug Modrinth з запасним CurseForge. Спершу Modrinth: чи є версія під цю гру і завантажувач; якщо проєкту немає
 * або версії під збірку немає, той самий мод на CurseForge (через наш проксі {@code cf.php}, збіг slug чи назви,
 * {@link ModrinthBrowse#sameMod}), з перевіркою, що там є файл саме під цю гру і завантажувач. Далі звичайне
 * встановлення того джерела: залежності, sha1/sha512, журнал поставленого.
 * <p>
 * Для модів, яких на Modrinth немає зовсім, slug {@code cf:Назва мода} шукає лише на CurseForge за назвою.
 * Результат пошуку пам'ятається до кінця запуску (ключ slug, гра, завантажувачі).
 * <p>
 * 28.11.2026 (власник: «зелений текст показується поступово, з великим кд», «багато де тепер видно шо шось
 * підгружається»): кожен мод це 2 запити до Modrinth (і пошук на CurseForge, якщо там немає), і набори питали їх по
 * одному, щоразу після запуску лаунчера наново. Тепер знайдене ще й лежить на диску ({@code cache/mod-sources.json}:
 * знайдене 24 год, «ніде немає» 6 год), а {@link #findAll} шукає кілька модів одночасно.
 */
public final class ModSources {

    private static final Logger log = Logger.getLogger(ModSources.class.getName());
    private static final String API = "https://api.modrinth.com/v2/";
    /** Позначка «ніде немає» у пам'яті пошуку. */
    private static final Found NONE = new Found(null, false);
    private static final Map<String, Found> CACHE = new ConcurrentHashMap<String, Found>();
    /**
     * Скільки знайдене на диску свіже: мод з'являється чи зникає під версію рідко. Старіше (до {@link #DISK_KEEP_MS})
     * однаково віддається одразу, а у фоні перевіряється наново (28.11.2026, власник: «зелені фрази та числа одразу»).
     */
    private static final long DISK_FOUND_MS = 24L * 3600_000, DISK_NONE_MS = 6L * 3600_000, DISK_KEEP_MS = 30L * 24 * 3600_000;
    /** Що вже перевіряється наново у фоні (застаріле з диска). */
    private static final java.util.Set<String> REFRESHING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /**
     * 28.11.2026 ~18:50 (власник: «6,4 с ... це задохуя ... придумати як це оптимізувати»): пошук, що вже йде; другий
     * запит того самого (інший план, інша збірка тієї ж версії) чекає на нього, а не йде в мережу вдруге.
     */
    private static final Map<String, java.util.concurrent.CompletableFuture<Found>> INFLIGHT =
            new ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<Found>>();
    /**
     * Картки проєктів Modrinth за slug (малими), однакові для всіх версій гри: беруться одним запитом на всі
     * ({@code projects?ids=}) замість запиту на кожен мод. {@link #MISSING}: на Modrinth такого немає.
     */
    private static final Map<String, JsonNode> PROJECTS = new ConcurrentHashMap<String, JsonNode>();
    private static final JsonNode MISSING = com.fasterxml.jackson.databind.node.NullNode.getInstance();
    /** Запис кешу на диск не на кожну знахідку, а раз за пачку (холодний старт це десятки знахідок поспіль). */
    private static final java.util.concurrent.ScheduledExecutorService SAVER = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft mod sources save");
        t.setDaemon(true);
        return t;
    });
    private static boolean saveQueued;
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    private static final Object DISK_LOCK = new Object();
    private static com.fasterxml.jackson.databind.node.ObjectNode disk;
    private static File diskFile;
    /** Пошук кількох модів одночасно ({@link #findAll}): Modrinth і CurseForge витримують кілька запитів паралельно. */
    private static final java.util.concurrent.ExecutorService POOL = com.gummer.launcher.util.IdlePool.of(6, r -> {
        Thread t = new Thread(r, "GummerCraft mod sources");
        t.setDaemon(true);
        return t;
    });

    private ModSources() {
    }

    /** Де знайдено. */
    public static final class Found {
        public final ModrinthBrowse.Hit hit;
        /** true: CurseForge ({@code hit.id} = {@code cf-<id>}), false: Modrinth. */
        public final boolean curse;

        Found(ModrinthBrowse.Hit hit, boolean curse) {
            this.hit = hit;
            this.curse = curse;
        }

        public String title() {
            return hit != null && hit.title != null ? hit.title : "?";
        }
    }

    /**
     * Знайти мод під цю гру і завантажувачі. {@code loaders} для шейдерів: завантажувачі шейдерів ({@code iris},
     * {@code optifine}). null: немає ні там, ні там (або нема мережі). Не з потоку інтерфейсу.
     */
    public static Found find(String slug, ModrinthBrowse.Kind kind, String game, String[] loaders) throws InterruptedException {
        String key = slug + "|" + kind + "|" + game + "|" + (loaders == null ? "" : String.join(",", loaders));
        Found c = CACHE.get(key);
        if (c != null) return c == NONE ? null : c;
        c = fromDisk(key);
        if (c != null) {
            CACHE.put(key, c);
            if (stale(key)) refresh(key, slug, kind, game, loaders);
            return c == NONE ? null : c;
        }
        java.util.concurrent.CompletableFuture<Found> mine = new java.util.concurrent.CompletableFuture<Found>();
        java.util.concurrent.CompletableFuture<Found> running = INFLIGHT.putIfAbsent(key, mine);
        if (running != null) {
            try {
                return running.get();
            } catch (java.util.concurrent.ExecutionException e) {
                return null;
            }
        }
        try {
            Found f = findNow(slug, kind, game, loaders);
            if (f == UNKNOWN) {
                // 15.12.2026: сайт не відповів: «немає» не записувати (раніше набір ще 6 годин писав «немає під цю гру»)
                failedAt = System.currentTimeMillis();
                mine.complete(null);
                return null;
            }
            CACHE.put(key, f == null ? NONE : f);
            toDisk(key, f);
            mine.complete(f);
            return f;
        } catch (InterruptedException | RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            INFLIGHT.remove(key, mine);
        }
    }

    /** Сайти не відповіли: є мод чи немає, невідомо. Назовні не виходить ({@link #find} дає null). */
    private static final Found UNKNOWN = new Found(null, false);
    private static volatile long failedAt;

    /** Чи не відповідав хтось із сайтів від {@code since}: тоді «немає» ненадійне. */
    static boolean failedSince(long since) {
        return failedAt >= since;
    }

    /** Відповідь сайту «такого немає» (404), а не збій мережі. */
    static boolean notThere(IOException e) {
        return String.valueOf(e.getMessage()).contains("got 404");
    }

    /** Застарілу відповідь з диска перевірити наново у фоні; нова замінить її для наступних планів. */
    private static void refresh(final String key, final String slug, final ModrinthBrowse.Kind kind, final String game, final String[] loaders) {
        if (!REFRESHING.add(key)) return;
        POOL.submit(() -> {
            try {
                Found f = findNow(slug, kind, game, loaders);
                if (f == UNKNOWN) return;
                CACHE.put(key, f == null ? NONE : f);
                toDisk(key, f);
            } catch (Exception e) {
                log.fine("Mod source refresh failed: " + e);
            } finally {
                REFRESHING.remove(key);
            }
        });
    }

    private static boolean stale(String key) {
        synchronized (DISK_LOCK) {
            com.fasterxml.jackson.databind.node.ObjectNode d = disk();
            JsonNode e = d != null ? d.get(key) : null;
            if (e == null) return false;
            long age = System.currentTimeMillis() - e.path("at").asLong(0);
            return age > (e.path("none").asBoolean(false) ? DISK_NONE_MS : DISK_FOUND_MS);
        }
    }

    /** Чи відповідь уже є (у пам'яті чи на диску): тоді {@link #find} не піде в мережу. */
    public static boolean known(String slug, ModrinthBrowse.Kind kind, String game, String[] loaders) {
        String key = slug + "|" + kind + "|" + game + "|" + (loaders == null ? "" : String.join(",", loaders));
        if (CACHE.containsKey(key)) return true;
        Found c = fromDisk(key);
        if (c != null) CACHE.put(key, c);
        return c != null;
    }

    /**
     * Знайти одразу кілька модів паралельно (6 потоків), щоб далі {@link #find} брав готове. Не з потоку інтерфейсу і не з
     * потоку цього пулу.
     */
    public static void findAll(java.util.Collection<String> slugs, final ModrinthBrowse.Kind kind, final String game, final String[] loaders)
            throws InterruptedException {
        List<java.util.concurrent.Future<?>> jobs = new java.util.ArrayList<java.util.concurrent.Future<?>>();
        List<String> todo = new java.util.ArrayList<String>();
        for (String slug : new java.util.LinkedHashSet<String>(slugs)) if (!known(slug, kind, game, loaders)) todo.add(slug);
        projects(todo);
        for (final String slug : todo) {
            jobs.add(POOL.submit(() -> {
                try {
                    find(slug, kind, game, loaders);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        for (java.util.concurrent.Future<?> j : jobs) {
            try {
                j.get();
            } catch (java.util.concurrent.ExecutionException e) {
                log.info("Mod source lookup failed: " + e.getCause());
            }
        }
    }

    /**
     * Картки всіх ще невідомих проєктів одним запитом ({@code projects?ids=["a","b"]}, slug теж годиться). Чого немає у
     * відповіді, того немає на Modrinth. Збій мережі: нічого не записуємо, {@link #findNow} спитає поштучно.
     */
    private static void projects(List<String> slugs) throws InterruptedException {
        List<String> want = new java.util.ArrayList<String>();
        for (String s : slugs) if (!s.startsWith("cf:") && !PROJECTS.containsKey(lower(s))) want.add(s);
        for (int from = 0; from < want.size(); from += 100) {
            List<String> part = want.subList(from, Math.min(want.size(), from + 100));
            try {
                StringBuilder ids = new StringBuilder("[");
                for (int i = 0; i < part.size(); i++) ids.append(i > 0 ? "," : "").append('"').append(part.get(i).replace("\"", "")).append('"');
                JsonNode arr = ModrinthBrowse.getJson(API + "projects?ids=" + ModrinthBrowse.enc(ids.append(']').toString()));
                for (JsonNode p : arr) {
                    PROJECTS.put(lower(p.path("slug").asText("")), p);
                    PROJECTS.put(lower(p.path("id").asText("")), p);
                }
                for (String s : part) PROJECTS.putIfAbsent(lower(s), MISSING);
            } catch (IOException e) {
                log.info("Mod source: projects lookup failed: " + e.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------- кеш на диску

    private static com.fasterxml.jackson.databind.node.ObjectNode disk() {
        Launcher l = CurseBrowse.shared();
        File f = l != null ? new File(new File(l.getBaseDir(), "cache"), "mod-sources.json") : null;
        if (f == null) return null;
        if (disk == null || !f.equals(diskFile)) {
            diskFile = f;
            disk = null;
            try {
                if (f.isFile()) {
                    JsonNode n = JSON.readTree(f);
                    if (n instanceof com.fasterxml.jackson.databind.node.ObjectNode) disk = (com.fasterxml.jackson.databind.node.ObjectNode) n;
                }
            } catch (Exception e) {
                log.fine("Mod sources cache unreadable, starting over: " + e);
            }
            if (disk == null) disk = JSON.createObjectNode();
        }
        return disk;
    }

    private static Found fromDisk(String key) {
        synchronized (DISK_LOCK) {
            com.fasterxml.jackson.databind.node.ObjectNode d = disk();
            if (d == null) return null;
            JsonNode e = d.get(key);
            if (e == null) return null;
            boolean none = e.path("none").asBoolean(false);
            long age = System.currentTimeMillis() - e.path("at").asLong(0);
            if (age < 0 || age > DISK_KEEP_MS) return null; // старіше за свіже теж годиться: find перевірить у фоні
            // 20.12.2026: «ніде немає», записане до цього дня, часто означало лише «немає на Modrinth»: перевірити ще раз
            if (none && !e.path("bothSites").asBoolean(false)) return null;
            if (none) return NONE;
            ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
            h.id = e.path("id").asText(null);
            h.slug = e.path("slug").asText(null);
            h.title = e.path("title").asText(null);
            h.author = e.path("author").asText(null);
            h.description = e.path("description").asText(null);
            h.iconUrl = e.path("iconUrl").asText(null);
            h.pageUrl = e.path("pageUrl").asText(null);
            if (h.id == null) return null;
            return new Found(h, e.path("curse").asBoolean(false));
        }
    }

    private static void toDisk(String key, Found f) {
        synchronized (DISK_LOCK) {
            com.fasterxml.jackson.databind.node.ObjectNode d = disk();
            if (d == null) return;
            com.fasterxml.jackson.databind.node.ObjectNode e = d.putObject(key);
            e.put("at", System.currentTimeMillis());
            if (f == null || f.hit == null) {
                e.put("none", true);
                e.put("bothSites", true);
            } else {
                e.put("curse", f.curse);
                if (f.hit.id != null) e.put("id", f.hit.id);
                if (f.hit.slug != null) e.put("slug", f.hit.slug);
                if (f.hit.title != null) e.put("title", f.hit.title);
                if (f.hit.author != null) e.put("author", f.hit.author);
                if (f.hit.description != null) e.put("description", f.hit.description);
                if (f.hit.iconUrl != null) e.put("iconUrl", f.hit.iconUrl);
                if (f.hit.pageUrl != null) e.put("pageUrl", f.hit.pageUrl);
            }
            // застарілі записи геть, щоб файл не ріс без меж
            long now = System.currentTimeMillis();
            for (java.util.Iterator<Map.Entry<String, JsonNode>> it = d.fields(); it.hasNext(); ) {
                if (now - it.next().getValue().path("at").asLong(0) > DISK_KEEP_MS) it.remove();
            }
            if (!saveQueued) {
                saveQueued = true;
                SAVER.schedule(ModSources::save, 400, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
        }
    }

    private static void save() {
        synchronized (DISK_LOCK) {
            saveQueued = false;
            com.fasterxml.jackson.databind.node.ObjectNode d = disk;
            if (d == null || diskFile == null) return;
            try {
                diskFile.getParentFile().mkdirs();
                File tmp = new File(diskFile.getPath() + ".tmp");
                JSON.writeValue(tmp, d);
                if (!tmp.renameTo(diskFile)) {
                    diskFile.delete();
                    if (!tmp.renameTo(diskFile)) tmp.delete();
                }
            } catch (Exception ex) {
                log.fine("Mod sources cache not saved: " + ex);
            }
        }
    }

    private static Found findNow(String slug, ModrinthBrowse.Kind kind, String game, String[] loaders) throws InterruptedException {
        ModrinthBrowse.Hit mr = null;
        String cfName = null;
        boolean failed = false;
        if (slug.startsWith("cf:")) {
            cfName = slug.substring(3).trim();
        } else {
            try {
                JsonNode p = PROJECTS.get(lower(slug));
                if (p == MISSING) throw new IOException("not in the projects lookup (got 404)");
                if (p == null) p = ModrinthBrowse.getJson(API + "project/" + ModrinthBrowse.enc(slug));
                mr = new ModrinthBrowse.Hit();
                mr.id = p.path("id").asText(slug);
                mr.slug = p.path("slug").asText(slug);
                mr.title = p.path("title").asText(slug);
                mr.description = p.path("description").asText("");
                mr.iconUrl = p.hasNonNull("icon_url") ? p.path("icon_url").asText(null) : null;
                JsonNode versions = modrinthVersions(mr.id, kind, game, loaders);
                // 19.12.2026 (тікет #509): усі файли під цю гру в badFiles (Mouse Tweaks у Forge 26.4.1): «Набори» обіцяли
                // мод, а потім його не ставили. На CurseForge той самий файл, тож туди не йдемо
                if (kind == ModrinthBrowse.Kind.MOD && allBad(versions, game)) {
                    log.info("Mod source: " + slug + " for " + game + ": only files known to crash");
                    return null;
                }
                if (versions.size() > 0) return new Found(mr, false);
            } catch (IOException e) {
                failed = !notThere(e);
                log.info("Mod source: " + slug + (failed ? ", Modrinth did not answer: " : " is not on Modrinth: ") + e.getMessage());
            }
        }
        // запасне джерело: той самий мод на CurseForge
        Launcher l = CurseBrowse.shared();
        if (l == null) return failed ? UNKNOWN : null;
        ModrinthBrowse.Hit want = mr;
        if (want == null) {
            want = new ModrinthBrowse.Hit();
            // 20.12.2026: на Modrinth такого slug немає (чи він не відповів): раніше тут і закінчувалось, CurseForge не
            // питали зовсім. Тепер той самий slug там
            want.title = cfName != null ? cfName : slug.replace('-', ' ');
            if (cfName == null) want.slug = slug;
        }
        if (want.title == null || want.title.trim().isEmpty()) return failed ? UNKNOWN : null;
        try {
            String loader = kind == ModrinthBrowse.Kind.MOD && loaders != null && loaders.length > 0 ? loaders[loaders.length - 1] : null;
            String query = want.title.replaceAll("[^\\p{L}\\p{Nd}' ]+", " ").trim();
            ModrinthBrowse.Hit same = strictSame(want, CurseBrowse.search(l, kind, query, game, loader, null, CurseBrowse.Sort.BEST, 0).hits);
            if (same == null) {
                log.info("Mod source: " + slug + " for " + game + " " + Arrays.toString(loaders) + " is not on CurseForge either");
                return failed ? UNKNOWN : null;
            }
            String[] tries = kind == ModrinthBrowse.Kind.MOD ? loaders : null;
            if (CurseBrowse.fileChoices(l, kind, same, game, tries).isEmpty()) {
                log.info("Mod source: " + same.title + " on CurseForge has no file for " + game + " " + Arrays.toString(loaders));
                return failed ? UNKNOWN : null;
            }
            log.info("Mod source: " + slug + " for " + game + " " + Arrays.toString(loaders) + " from CurseForge (" + same.slug + ")");
            return new Found(same, true);
        } catch (IOException e) {
            log.info("Mod source: CurseForge unavailable for " + slug + ": " + e.getMessage());
            return UNKNOWN;
        }
    }

    /**
     * Той самий проєкт на CurseForge: той самий slug або та сама назва повністю (без регістру і знаків). Суворіше за
     * {@link ModrinthBrowse#sameMod}: «Presence Footsteps (Forge)» чи «... (Backport)» це порти інших авторів (проба
     * 26.11), для наборів їх не беремо.
     */
    static ModrinthBrowse.Hit strictSame(ModrinthBrowse.Hit a, List<ModrinthBrowse.Hit> found) {
        if (a == null || found == null) return null;
        if (a.slug != null) {
            for (ModrinthBrowse.Hit h : found) if (h.slug != null && a.slug.equalsIgnoreCase(h.slug)) return h;
        }
        String t = plain(a.title);
        if (t.length() < 3) return null;
        for (ModrinthBrowse.Hit h : found) if (t.equals(plain(h.title))) return h;
        return null;
    }

    private static String plain(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }

    /** Чи має проєкт Modrinth версію під цю гру і завантажувачі (для ресурспаків без фільтра завантажувача). */
    static boolean hasModrinthVersion(String projectId, ModrinthBrowse.Kind kind, String game, String[] loaders)
            throws IOException, InterruptedException {
        return modrinthVersions(projectId, kind, game, loaders).size() > 0;
    }

    /** Чи є версії, і в кожній головний файл відомий вильотом на цій грі ({@link ModSets#knownBad}). */
    static boolean allBad(JsonNode versions, String game) {
        for (JsonNode v : versions) {
            JsonNode main = SourcesJar.mainFile(v);
            if (main == null || !ModSets.knownBad(main.path("filename").asText(""), game)) return false;
        }
        return versions.size() > 0;
    }

    private static JsonNode modrinthVersions(String projectId, ModrinthBrowse.Kind kind, String game, String[] loaders)
            throws IOException, InterruptedException {
        StringBuilder url = new StringBuilder(API).append("project/").append(projectId).append("/version?include_changelog=false");
        if (game != null) url.append("&game_versions=").append(ModrinthBrowse.enc("[\"" + game + "\"]"));
        if (kind != ModrinthBrowse.Kind.RESOURCEPACK && loaders != null && loaders.length > 0) {
            StringBuilder a = new StringBuilder("[");
            for (int i = 0; i < loaders.length; i++) a.append(i > 0 ? "," : "").append('"').append(loaders[i]).append('"');
            url.append("&loaders=").append(ModrinthBrowse.enc(a.append(']').toString()));
        }
        return ModrinthBrowse.getJson(url.toString());
    }

    /**
     * Поставити знайдене в теку {@code dir}. Повертає назву файлу. Модrinth: {@link ModrinthBrowse#install}, CurseForge:
     * {@link CurseBrowse#installFile} (файл, який автор дозволяє лише на сайті: вікно «Скачай з CurseForge»).
     */
    public static String install(Found f, ModrinthBrowse.Kind kind, String game, String[] loaders, File dir, List<String> installed,
                                 List<String> missing, List<String> conflicts) throws IOException, InterruptedException {
        if (f == null || f.hit == null) throw new IOException(ModrinthBrowse.NO_VERSION);
        return installHit(kind, f.hit, game, loaders, dir, installed, missing, conflicts, null);
    }

    /**
     * 29.12.2026 (гаммер: «пошукай ще місця, де курсфордж не страхує модрінт та навпаки»): єдине місце, де мод, ресурспак
     * чи шейдер ставиться з картки сайту. Зі свого сайту не вийшло (файл не скачався, жодна версія не йде під збірку,
     * автор дозволяє лише з сайту, а гравець не скачав): той самий проєкт з другого. Не вийшло і там: помилка першого.
     * {@code versionId}: версія, яку вибрав гравець, замість неї іншої не підсовуємо. Напряму
     * {@link ModrinthBrowse#install} і {@link CurseBrowse#installFile} не кликати: це ловить {@code BothSitesTest}.
     */
    public static String installHit(ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game, String[] loaders, File dir,
                                    List<String> installed, List<String> missing, List<String> conflicts, String versionId)
            throws IOException, InterruptedException {
        Launcher l = CurseBrowse.shared();
        IOException failed;
        try {
            if (CurseBrowse.isCurseId(hit.id)) {
                if (l == null) throw new IOException("CurseForge is not ready");
                return CurseBrowse.installFile(l, kind, hit, game, kind == ModrinthBrowse.Kind.MOD ? loaders : null, dir, installed, missing,
                        conflicts, versionId);
            }
            return ModrinthBrowse.install(kind, hit, game, loaders, dir, installed, missing, conflicts, versionId);
        } catch (IOException e) {
            if (versionId != null) throw e;
            failed = e;
        }
        log.info(hit.title + ": not installed from its own site (" + failed.getMessage() + "), trying the other one");
        String file = null;
        try {
            file = fromOther(l, kind, hit, game, loaders, dir, installed, missing, conflicts);
        } catch (IOException e) {
            log.info(hit.title + ": not installed from the other site either: " + e.getMessage());
        }
        if (file == null) throw failed;
        if (new File(dir, file).isFile()) ModrinthBrowse.record(dir, hit.id, file); // і картка першого сайту «Встановлено»
        return file;
    }

    private static String fromOther(Launcher l, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game, String[] loaders, File dir,
                                    List<String> installed, List<String> missing, List<String> conflicts)
            throws IOException, InterruptedException {
        boolean cf = CurseBrowse.isCurseId(hit.id);
        if (kind == ModrinthBrowse.Kind.MOD) {
            return cf ? ModrinthBrowse.installSameAs(hit, game, loaders, dir, installed, missing, conflicts,
                    new java.util.HashSet<String>(java.util.Collections.singleton(hit.id)), 0)
                    : CurseFit.install(hit, game, loaders, dir, installed, missing);
        }
        ModrinthBrowse.Hit o = other(kind, hit);
        if (o == null) return null;
        return cf ? ModrinthBrowse.install(kind, o, game, loaders, dir, installed, missing, conflicts)
                : CurseBrowse.installFile(l, kind, o, game, null, dir, installed, missing, conflicts);
    }

    /**
     * Найновіша версія модпака під цю гру і модлоадер зі свого сайту, а не вийшло, то той самий модпак з другого. Версію,
     * яку гравець вибрав сам на сторінці модпака, інший сайт не замінює: то інший файл з іншими оновленнями.
     */
    public static String installPack(Launcher launcher, ModrinthBrowse.Hit hit, String game, String[] loaders,
                                     com.gummer.launcher.modrinth.MrpackPacks importer) throws Exception {
        try {
            return pack(launcher, hit, game, loaders, importer);
        } catch (IOException e) {
            ModrinthBrowse.Hit o = null;
            try {
                if (!Thread.currentThread().isInterrupted()) o = other(ModrinthBrowse.Kind.MODPACK, hit);
            } catch (IOException off) {
                log.info("Modpack " + hit.slug + ": the other site is unavailable: " + off.getMessage());
            }
            if (o == null) throw e;
            log.info("Modpack " + hit.slug + ": " + e.getMessage() + ", trying " + o.id);
            try {
                return pack(launcher, o, game, loaders, importer);
            } catch (IOException second) {
                log.info("Modpack " + hit.slug + " not installed from the other site either: " + second.getMessage());
                throw e;
            }
        }
    }

    private static String pack(Launcher launcher, ModrinthBrowse.Hit hit, String game, String[] loaders,
                               com.gummer.launcher.modrinth.MrpackPacks importer) throws Exception {
        return CurseBrowse.isCurseId(hit.id) ? CurseBrowse.installModpack(launcher, hit, game, loaders, importer)
                : ModrinthBrowse.installModpack(launcher, hit, game, loaders, importer);
    }

    /** Той самий проєкт на другому сайті (для CurseForge на Modrinth і навпаки) за slug чи повною назвою, або null. */
    public static ModrinthBrowse.Hit other(ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit) throws IOException, InterruptedException {
        Launcher l = CurseBrowse.shared();
        String q = hit == null || hit.title == null ? "" : hit.title.replaceAll("[^\\p{L}\\p{Nd}' ]+", " ").trim();
        if (l == null || q.length() < 3) return null;
        return strictSame(hit, CurseBrowse.isCurseId(hit.id) ? ModrinthBrowse.search(kind, q, null, null, 0).hits
                : CurseBrowse.search(l, kind, q, null, null, null, CurseBrowse.Sort.BEST, 0).hits);
    }

    /** Скільки меню «Встановити» чекає на другий сайт, коли свій уже відповів. */
    private static final long OTHER_WAIT_MS = 2500;
    private static final Map<String, Object[]> VERSIONS = new ConcurrentHashMap<String, Object[]>();

    /**
     * Версії знайденого: {свої, свої разом з версіями того самого проєкту на другому сайті}. Для списку «у яку збірку
     * піде»: {@link #installHit} поставить і те, що є лише на другому. Свій сайт не відповів: {порожньо, другий}; жоден:
     * помилка свого.
     */
    public static List<List<ModrinthBrowse.PackVersion>> versions(final Launcher launcher, final ModrinthBrowse.Kind kind,
                                                                 final ModrinthBrowse.Hit hit) throws IOException, InterruptedException {
        final String key = kind + "|" + hit.id;
        Object[] known = VERSIONS.get(key);
        boolean fresh = known != null && System.currentTimeMillis() - (Long) known[0] < 10 * 60_000L;
        java.util.concurrent.Future<List<ModrinthBrowse.PackVersion>> job = fresh ? null : POOL.submit(() -> {
            ModrinthBrowse.Hit o = other(kind, hit);
            List<ModrinthBrowse.PackVersion> v = o == null ? java.util.Collections.<ModrinthBrowse.PackVersion>emptyList() : own(launcher, kind, o);
            VERSIONS.put(key, new Object[]{System.currentTimeMillis(), v});
            return v;
        });
        List<ModrinthBrowse.PackVersion> mine = java.util.Collections.emptyList(), theirs = java.util.Collections.emptyList();
        IOException failed = null;
        try {
            mine = own(launcher, kind, hit);
        } catch (IOException e) {
            failed = e;
        }
        if (fresh) {
            @SuppressWarnings("unchecked") List<ModrinthBrowse.PackVersion> v = (List<ModrinthBrowse.PackVersion>) known[1];
            theirs = v;
        } else {
            try {
                theirs = job.get(failed == null ? OTHER_WAIT_MS : 20_000, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
                log.info(hit.title + ": versions on the other site unknown: " + e);
            }
        }
        if (failed != null && theirs.isEmpty()) throw failed;
        List<ModrinthBrowse.PackVersion> all = new java.util.ArrayList<ModrinthBrowse.PackVersion>(mine);
        all.addAll(theirs);
        return Arrays.asList(mine, all);
    }

    private static List<ModrinthBrowse.PackVersion> own(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        if (kind != ModrinthBrowse.Kind.MOD) return PackCatalog.versions(launcher, kind, hit);
        return CurseBrowse.isCurseId(hit.id) ? CurseBrowse.modVersions(launcher, hit) : ModrinthBrowse.modVersions(hit.id);
    }

    /** Виконати одночасно (6 потоків); перша помилка назовні. Не з потоку цього пулу. */
    static void together(List<java.util.concurrent.Callable<Void>> jobs) throws IOException, InterruptedException {
        List<java.util.concurrent.Future<Void>> all = new java.util.ArrayList<java.util.concurrent.Future<Void>>();
        for (java.util.concurrent.Callable<Void> j : jobs) all.add(POOL.submit(j));
        try {
            for (java.util.concurrent.Future<Void> f : all) f.get();
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
            throw new IOException(e.getCause());
        } finally {
            for (java.util.concurrent.Future<Void> f : all) f.cancel(true);
        }
    }

    /** Знайти і поставити: назва поставленого (чи вже наявного) мода або null, якщо ніде немає під цю збірку. */
    public static Found installSlug(String slug, ModrinthBrowse.Kind kind, String game, String[] loaders, File dir,
                                    List<String> installed, List<String> missing, List<String> conflicts)
            throws IOException, InterruptedException {
        Found f = find(slug, kind, game, loaders);
        if (f == null) return null;
        if (ModrinthBrowse.looksInstalled(dir, f.hit.id, f.hit.slug)) return f;
        install(f, kind, game, loaders, dir, installed, missing, conflicts);
        return f;
    }

    /** Для журналу і тестів: забути знайдене (наприклад, після зміни версії гри збірки). */
    public static void forget() {
        CACHE.clear();
        PROJECTS.clear();
        synchronized (DISK_LOCK) {
            com.fasterxml.jackson.databind.node.ObjectNode d = disk();
            if (d != null) d.removeAll();
        }
    }

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
