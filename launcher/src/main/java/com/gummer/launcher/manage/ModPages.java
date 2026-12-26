/*
 * GummerCraft Launcher
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.curseforge.CurseForge;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.HttpRequest;

import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * 29.11.2026 (власник: «в списку модів гравця варто додавати лінки на ці моди модрінту або курсфорджу, якщо це
 * можливо»): сторінка мода для «Сайт мода», коли в самому jar адреси немає (e4all, багато модів з CurseForge). Шукається
 * той самий файл байт у байт: Modrinth за sha1 (один запит {@code POST /v2/version_files} на весь список і один
 * {@code projects?ids=} на картки), що не знайшлось, CurseForge за fingerprint (через наш проксі). Відповідь пам'ятається
 * в {@code cache/mod-pages.json} за sha1: знайдене 30 днів, «немає ніде» 3 дні. Не з потоку інтерфейсу.
 */
public final class ModPages {

    private static final Logger log = Logger.getLogger(ModPages.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long FOUND_MS = 30L * 24 * 3600_000, NONE_MS = 3L * 24 * 3600_000;
    /** sha1 -> адреса сторінки, "" якщо немає ніде. */
    private static final Map<String, String> MEMORY = new ConcurrentHashMap<String, String>();
    private static final Object DISK_LOCK = new Object();
    private static ObjectNode disk;
    private static File diskFile;

    private ModPages() {
    }

    /** Сторінки для файлів (лише знайдені). Мережа: не з потоку інтерфейсу. */
    public static Map<File, String> resolve(List<File> jars) throws InterruptedException {
        Map<File, String> out = new HashMap<File, String>();
        Map<String, File> todo = new LinkedHashMap<String, File>();
        for (File f : jars) {
            String h;
            try {
                h = ModSides.sha1Cached(f).toLowerCase(Locale.ROOT);
            } catch (Exception e) {
                continue;
            }
            // 25.12.2026: своя збірка мода (OwnMods): на сайтах її немає, але це не «невідомий мод» у збірці від друга
            String known = OwnMods.page(h);
            if (known == null) known = known(h);
            if (known == null) todo.put(h, f);
            else if (!known.isEmpty()) out.put(f, known);
        }
        if (todo.isEmpty()) return out;
        Map<String, String> found = new HashMap<String, String>();
        boolean modrinthOk = modrinth(new ArrayList<String>(todo.keySet()), found);
        Map<String, File> rest = new LinkedHashMap<String, File>();
        for (Map.Entry<String, File> e : todo.entrySet()) if (!found.containsKey(e.getKey())) rest.put(e.getKey(), e.getValue());
        boolean curseOk = rest.isEmpty() || curse(rest, found);

        for (Map.Entry<String, File> e : todo.entrySet()) {
            String url = found.get(e.getKey());
            if (url != null) {
                out.put(e.getValue(), url);
                remember(e.getKey(), url);
            } else if (curseOk && modrinthOk && !Thread.currentThread().isInterrupted()) {
                remember(e.getKey(), ""); // ніде немає (свій мод, приватна збірка); без відповіді CurseForge не записуємо
            }
        }
        save();
        return out;
    }

    /**
     * 20.12.2026: які з цих sha1 (малі літери) справді опубліковано на Modrinth у проєкті, що пройшов модерацію. Адреса
     * {@code cdn.modrinth.com} цього не доводить: файл чернетки, яку ніхто не перевіряв, теж лежить там.
     *
     * @throws java.io.IOException Modrinth не відповів: не знаємо, чи справжні файли
     */
    public static java.util.Set<String> published(java.util.Collection<String> sha1) throws java.io.IOException {
        java.util.Set<String> out = new java.util.HashSet<String>();
        List<String> todo = new ArrayList<String>();
        for (String h : new java.util.LinkedHashSet<String>(sha1)) {
            String k = known(h);
            if (k != null && !k.isEmpty()) out.add(h);
            else todo.add(h);
        }
        if (todo.isEmpty()) return out;
        Map<String, String> found = new HashMap<String, String>();
        if (!modrinth(todo, found) && !modrinth(todo, found)) throw new java.io.IOException("Modrinth did not answer, the mods cannot be verified");
        for (Map.Entry<String, String> e : found.entrySet()) remember(e.getKey(), e.getValue());
        save();
        out.addAll(found.keySet());
        return out;
    }

    /** Проєкт бачать усі (модерацію пройдено). Чернетка, відхилений чи на перевірці: ні. */
    private static boolean open(JsonNode project) {
        String s = project.path("status").asText("");
        return s.equals("approved") || s.equals("archived") || s.equals("unlisted");
    }

    /**
     * Мод, під який підроблено файл {@code jar} (його самого немає ні на Modrinth, ні на CurseForge): назва справжнього мода
     * з таким самим id і назвою на одному з сайтів, або null. Це може бути і чесна власна переробка, тому лише попередження.
     */
    public static String pretends(File jar) throws InterruptedException {
        ModInfo m = ModInfo.of(jar);
        if (m == null || m.id == null || m.id.length() < 3 || !m.id.matches("[A-Za-z0-9_.-]+")) return null;
        String name = plain(m.name);
        java.util.Set<String> slugs = new java.util.LinkedHashSet<String>(java.util.Arrays.asList(m.id.toLowerCase(Locale.ROOT),
                m.id.toLowerCase(Locale.ROOT).replace('_', '-')));
        for (String slug : slugs) {
            try {
                JsonNode p = JSON.readTree(HttpRequest.get(new URL("https://api.modrinth.com/v2/project/" + slug)).execute()
                        .expectResponseCode(200).returnContent().asString("UTF-8"));
                String t = p.path("title").asText("");
                if (open(p) && same(plain(t), name, plain(m.id))) return t;
            } catch (java.io.IOException e) {
                log.fine("Mod pages: no Modrinth project " + slug + ": " + e);
            }
        }
        for (ModrinthBrowse.Hit h : CurseBrowse.searchMods(m.name == null || m.name.isEmpty() ? m.id : m.name, null, null)) {
            if (h.slug != null && slugs.contains(h.slug.toLowerCase(Locale.ROOT)) && same(plain(h.title), name, plain(m.id))) return h.title;
        }
        return null;
    }

    static boolean same(String title, String name, String id) {
        return !title.isEmpty() && (title.equals(name) || title.equals(id) || name.length() > 3 && title.startsWith(name));
    }

    private static String plain(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    /** Modrinth: sha1 -> версія -> проєкт -> https://modrinth.com/<тип>/<slug>. false: збій мережі, знайдено не все. */
    private static boolean modrinth(List<String> hashes, Map<String, String> found) {
        for (int from = 0; from < hashes.size(); from += 500) {
            List<String> chunk = hashes.subList(from, Math.min(hashes.size(), from + 500));
            try {
                Map<String, Object> body = new HashMap<String, Object>();
                body.put("hashes", chunk);
                body.put("algorithm", "sha1");
                JsonNode versions = JSON.readTree(HttpRequest.post(new URL("https://api.modrinth.com/v2/version_files"))
                        .bodyJson(body).execute().expectResponseCode(200).returnContent().asString("UTF-8"));
                Map<String, String> projectOf = new HashMap<String, String>();
                for (String h : chunk) {
                    String pid = versions.path(h).path("project_id").asText("");
                    if (pid.matches("[A-Za-z0-9]+")) projectOf.put(h, pid);
                }
                if (projectOf.isEmpty()) continue;
                StringBuilder ids = new StringBuilder("[");
                for (String pid : new java.util.LinkedHashSet<String>(projectOf.values())) ids.append(ids.length() > 1 ? "," : "").append('"').append(pid).append('"');
                JsonNode projects = JSON.readTree(HttpRequest.get(new URL("https://api.modrinth.com/v2/projects?ids="
                        + java.net.URLEncoder.encode(ids.append(']').toString(), "UTF-8"))).execute().expectResponseCode(200)
                        .returnContent().asString("UTF-8"));
                Map<String, String> pageOf = new HashMap<String, String>();
                for (JsonNode p : projects) {
                    if (!open(p)) continue;
                    String slug = p.path("slug").asText(""), type = p.path("project_type").asText("mod");
                    if (!slug.matches("[A-Za-z0-9._-]+") || !type.matches("[a-z]+")) continue;
                    pageOf.put(p.path("id").asText(""), "https://modrinth.com/" + type + "/" + slug);
                }
                for (Map.Entry<String, String> e : projectOf.entrySet()) {
                    String url = pageOf.get(e.getValue());
                    if (url != null) found.put(e.getKey(), url);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (Exception e) {
                log.info("Mod pages: Modrinth lookup failed: " + e);
                return false;
            }
        }
        return true;
    }

    /** CurseForge за fingerprint (наш проксі): сторінка мода з даних файлу. true: CurseForge відповів. */
    private static boolean curse(Map<String, File> rest, Map<String, String> found) throws InterruptedException {
        Launcher launcher = CurseBrowse.shared();
        if (launcher == null) return false;
        try {
            Map<Long, String> hashOf = new HashMap<Long, String>();
            for (Map.Entry<String, File> e : rest.entrySet()) hashOf.put(CurseForge.fingerprint(e.getValue()), e.getKey());
            Map<Long, int[]> m = CurseForge.matchFingerprints(launcher, hashOf.keySet());
            if (m.isEmpty()) return true;
            Map<Integer, String> hashOfFile = new HashMap<Integer, String>();
            for (Map.Entry<Long, int[]> e : m.entrySet()) hashOfFile.put(e.getValue()[0], hashOf.get(e.getKey()));
            for (CurseForge.FileInfo i : ModUpdates.lookupSome(launcher, new ArrayList<Integer>(hashOfFile.keySet()))) {
                String h = hashOfFile.get(i.id);
                if (h != null && i.modUrl != null && i.modUrl.startsWith("https://www.curseforge.com/")) found.put(h, i.modUrl);
            }
            return true;
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            log.info("Mod pages: CurseForge lookup failed: " + e);
            return false;
        }
    }

    /**
     * 01.12.2026 (власник: «позначки на модах ... підгружаються на очах і скачуть»): уже знайдена сторінка (пам'ять чи
     * {@code cache/mod-pages.json}) без мережі і без читання jar, або null. Рядок мода показує «Сайт мода» одразу.
     */
    public static String peek(File jar) {
        String h = ModSides.sha1IfKnown(jar);
        if (h == null) return null;
        String url = known(h.toLowerCase(Locale.ROOT));
        return url == null || url.isEmpty() ? null : url;
    }

    // ---------------------------------------------------------------- кеш

    private static String known(String sha1) {
        String m = MEMORY.get(sha1);
        if (m != null) return m;
        synchronized (DISK_LOCK) {
            ObjectNode d = disk();
            JsonNode e = d != null ? d.get(sha1) : null;
            if (e == null) return null;
            String url = e.path("url").asText("");
            long age = System.currentTimeMillis() - e.path("at").asLong(0);
            if (age < 0 || age > (url.isEmpty() ? NONE_MS : FOUND_MS)) return null;
            MEMORY.put(sha1, url);
            return url;
        }
    }

    private static void remember(String sha1, String url) {
        MEMORY.put(sha1, url);
        synchronized (DISK_LOCK) {
            ObjectNode d = disk();
            if (d == null) return;
            ObjectNode e = d.putObject(sha1);
            e.put("url", url);
            e.put("at", System.currentTimeMillis());
        }
    }

    private static ObjectNode disk() {
        Launcher l = CurseBrowse.shared();
        File f = l != null ? new File(new File(l.getBaseDir(), "cache"), "mod-pages.json") : null;
        if (f == null) return null;
        if (disk == null || !f.equals(diskFile)) {
            diskFile = f;
            disk = null;
            try {
                if (f.isFile()) {
                    JsonNode n = JSON.readTree(f);
                    if (n instanceof ObjectNode) disk = (ObjectNode) n;
                }
            } catch (Exception e) {
                log.fine("Mod pages cache unreadable, starting over: " + e);
            }
            if (disk == null) disk = JSON.createObjectNode();
        }
        return disk;
    }

    private static void save() {
        synchronized (DISK_LOCK) {
            if (disk == null || diskFile == null) return;
            long now = System.currentTimeMillis();
            for (Iterator<Map.Entry<String, JsonNode>> it = disk.fields(); it.hasNext(); ) {
                if (now - it.next().getValue().path("at").asLong(0) > FOUND_MS) it.remove();
            }
            try {
                diskFile.getParentFile().mkdirs();
                File tmp = new File(diskFile.getPath() + ".tmp");
                JSON.writeValue(tmp, disk);
                if (!tmp.renameTo(diskFile)) {
                    diskFile.delete();
                    if (!tmp.renameTo(diskFile)) tmp.delete();
                }
            } catch (Exception e) {
                log.fine("Mod pages cache not saved: " + e);
            }
        }
    }
}
