/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * 27.11.2026 (тікет #139, власник: «якщо Sodium стоїть бета- чи альфа-версією, то "Поставити стабільну Sodium"; інакше
 * "Поставити попередню версію Sodium"»). Мод A не вставився в мод B, бо стоїть не та версія B. Яка саме версія B
 * сумісна з A, лаунчер не знає (автори рідко це пишуть), тож евристика: замість бети чи альфи найновіша стабільна
 * (release) під цю гру і завантажувач, а якщо стоїть стабільна, то попередня за датою. Ставиться через
 * {@link ModUpdates#apply} (перевірка завантажувача по самому jar, залежності), стара версія йде в
 * {@link ModRollback}, тож у наступному вікні вильоту є «Повернути». Modrinth, а з 13.12.2026 і CurseForge.
 */
public final class ModSwap {

    private static final Logger log = Logger.getLogger(ModSwap.class.getName());
    private static final String API = "https://api.modrinth.com/v2/";
    /** Скільки версій пробувати, якщо найближча не йде під завантажувач збірки. */
    private static final int MAX_TRIES = 4;

    private ModSwap() {
    }

    /** Версія мода не стабільна: бета, альфа, rc, pre (з jar). */
    public static boolean isPrerelease(String version) {
        if (version == null) return false;
        String v = version.toLowerCase(Locale.ROOT);
        return v.matches(".*(alpha|beta|[-.+]rc[-.0-9]|[-.+]rc$|[-.+]pre[-.0-9]|[-.+]pre$|snapshot).*");
    }

    /**
     * Поставити замість jar стабільну ({@code stable}) або попередню версію. Повертає номер поставленої версії.
     * IOException з текстом для гравця, якщо мода немає на Modrinth чи підхожої версії немає.
     */
    public static String swap(File jar, boolean stable, String game, String[] loaders, String buildTitle) throws IOException, InterruptedException {
        return swap(jar, stable, game, loaders, buildTitle, MAX_TRIES);
    }

    /** Те саме, але пробувати до {@code tries} версій ({@link HiddenMixinExtras}: підхожа буває за кілька випусків). */
    static String swap(File jar, boolean stable, String game, String[] loaders, String buildTitle, int maxTries) throws IOException, InterruptedException {
        if (game == null || loaders == null || loaders.length == 0) throw new IOException(com.skcraft.launcher.util.SharedLocale.tr("crash.swapMod.notModrinth"));
        // 13.12.2026 (гаммер: «курсфордж має страхувати модрінт і навпаки, завжди і всюди»): мода немає на Modrinth
        // чи там немає підхожої версії: те саме на CurseForge
        try {
            return swapModrinth(jar, stable, game, loaders, maxTries);
        } catch (IOException e) {
            String cf = swapCurse(jar, stable, game, loaders, buildTitle, maxTries);
            if (cf != null) return cf;
            throw e;
        }
    }

    /** 26.12.2026: «6.1.1-fabric» -> «6.1.1» (e4mc): інакше номер не розібрати, і кожна версія скачується лише для перевірки. */
    static String plainNumber(String number) {
        return number.replaceFirst("(?i)[-+](?:fabric|quilt|forge|neoforge)$", "");
    }

    private static String swapModrinth(File jar, boolean stable, String game, String[] loaders, int maxTries) throws IOException, InterruptedException {
        String sha1 = ModSides.sha1Cached(jar);
        JsonNode now;
        try {
            now = ModrinthBrowse.getJson(API + "version_file/" + sha1 + "?algorithm=sha1");
        } catch (IOException e) {
            throw new IOException(com.skcraft.launcher.util.SharedLocale.tr("crash.swapMod.notModrinth"), e);
        }
        String projectId = now.path("project_id").asText("");
        if (!projectId.matches("[A-Za-z0-9]+")) throw new IOException(com.skcraft.launcher.util.SharedLocale.tr("crash.swapMod.notModrinth"));
        String nowId = now.path("id").asText("");
        String nowDate = now.path("date_published").asText("");
        // стоїть стабільна з погляду Modrinth, хоча в jar написано beta: тоді попередня
        boolean toStable = stable && !"release".equals(now.path("version_type").asText(""));
        StringBuilder l = new StringBuilder("[");
        for (int i = 0; i < loaders.length; i++) l.append(i > 0 ? "," : "").append('"').append(loaders[i]).append('"');
        JsonNode versions = ModrinthBrowse.getJson(API + "project/" + projectId + "/version?game_versions="
                + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc(l.append(']').toString()));
        List<JsonNode> cands = new ArrayList<JsonNode>();
        for (JsonNode v : versions) { // Modrinth віддає від найновішої
            if (nowId.equals(v.path("id").asText(""))) continue;
            if (toStable) {
                if ("release".equals(v.path("version_type").asText(""))) cands.add(v);
            } else if (v.path("date_published").asText("").compareTo(nowDate) < 0) {
                // попередня: старіша за поставлену, спершу стабільні, якщо поставлена теж стабільна
                cands.add(v);
            }
        }
        if (!toStable) {
            List<JsonNode> rel = new ArrayList<JsonNode>();
            for (JsonNode v : cands) if ("release".equals(v.path("version_type").asText(""))) rel.add(v);
            if (!rel.isEmpty() && "release".equals(now.path("version_type").asText(""))) cands = rel;
        }
        if (cands.isEmpty()) throw new IOException(com.skcraft.launcher.util.SharedLocale.tr(toStable ? "crash.swapMod.noStable" : "crash.swapMod.noOlder", game));
        IOException last = null;
        // 21.12.2026 (тікет #567): версія, яку точно відкине інший мод збірки, нічого не виправить
        List<DepRanges.Cond> conds = DepRanges.onJar(jar, loaders[0], game);
        DepRanges.Cond login = LoginClash.adding(jar, jar.getParentFile()); // 26.12.2026 (тікет #701)
        if (login != null) conds.add(login);
        int tries = 0;
        for (JsonNode v : cands) {
            if (tries >= maxTries) break;
            DepRanges.Cond no = DepRanges.rejecting(conds, DepRanges.modrinthVersion(plainNumber(v.path("version_number").asText("")), game));
            if (no != null) {
                log.info("Mod swap: " + v.path("version_number").asText("?") + " skipped, " + no);
                continue;
            }
            tries++;
            JsonNode primary = ModUpdates.primaryFile(v);
            if (primary == null) continue;
            ModUpdates.Update u = new ModUpdates.Update(jar, projectId, v.path("version_number").asText("?"), v, primary,
                    now.path("version_number").asText("?"), "");
            try {
                ModUpdates.apply(u, game, loaders, new ArrayList<String>(), new ArrayList<String>());
                log.info("Mod swapped (" + (toStable ? "stable" : "previous") + "): " + jar.getName() + " "
                        + now.path("version_number").asText("?") + " -> " + u.versionNumber);
                return u.versionNumber;
            } catch (ModUpdates.LoaderTooOld | LegacyDeps.HeldBack e) {
                last = e;
                log.info("Mod swap: " + u.versionNumber + " does not fit the build, trying older");
            }
        }
        throw last != null ? last : new IOException(com.skcraft.launcher.util.SharedLocale.tr(toStable ? "crash.swapMod.noStable" : "crash.swapMod.noOlder", game));
    }

    /**
     * Те саме з CurseForge: мод за fingerprint, стабільна (найновіша release, якщо стоїть не release) або попередня
     * (файл з меншим id, спершу release), до {@link #MAX_TRIES} скачувань, перевірка модлоадера по jar. Файли, які
     * автор дозволяє лише на сайті, пропускаються. null: не вийшло.
     * <p>16.12.2026 (гаммер: «Якшо на курсфорджі є, але автор забороняє качати прямо в лаунчер, гравцю пропонується
     * скачка з курсфорджа в папку завантажені»): якщо жодна версія, яку можна скачати, не підійшла, перша версія «лише з
     * сайту» через вікно «Скачай з CurseForge» ({@code buildTitle} у вікні), як у {@link LoaderChoice}.</p>
     */
    private static String swapCurse(File jar, boolean stable, String game, String[] loaders, String buildTitle, int maxTries) throws InterruptedException {
        int[] hit = CurseFit.locate(jar, game, loaders); // 20.12.2026: і за назвою, не лише за відбитком
        if (hit == null) return null;
        List<com.gummer.launcher.curseforge.CurseBrowse.Pick> all = new ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
        for (String loader : loaders) {
            try {
                all.addAll(com.gummer.launcher.curseforge.CurseBrowse.files(hit[1], game, loader));
            } catch (IOException e) {
                log.info("Mod swap: CurseForge files unavailable: " + e.getMessage());
            }
        }
        all.sort((x, y) -> Integer.compare(y.id, x.id));
        com.gummer.launcher.curseforge.CurseBrowse.Pick now = null;
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : all) if (p.id == hit[0]) now = p;
        boolean nowRelease = now == null || now.release;
        boolean toStable = stable && !nowRelease;
        List<com.gummer.launcher.curseforge.CurseBrowse.Pick> cands = new ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : all) {
            if (p.id == hit[0] || !seen.add(p.id)) continue;
            if (toStable ? p.release : p.id < hit[0]) cands.add(p);
        }
        if (!toStable && nowRelease) {
            List<com.gummer.launcher.curseforge.CurseBrowse.Pick> rel = new ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
            for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : cands) if (p.release) rel.add(p);
            if (!rel.isEmpty()) cands = rel;
        }
        File dir = jar.getParentFile();
        LoaderVersion lv = LoaderVersion.ofModsDir(dir);
        List<DepRanges.Cond> conds = DepRanges.onJar(jar, loaders[0], game);
        DepRanges.Cond login = LoginClash.adding(jar, jar.getParentFile()); // 26.12.2026 (тікет #701)
        if (login != null) conds.add(login);
        String from = now != null ? now.displayName : jar.getName();
        int tries = 0;
        List<com.gummer.launcher.curseforge.CurseBrowse.Pick> site = new ArrayList<com.gummer.launcher.curseforge.CurseBrowse.Pick>();
        for (com.gummer.launcher.curseforge.CurseBrowse.Pick p : cands) {
            if (tries >= maxTries) break;
            File part;
            try {
                part = com.gummer.launcher.curseforge.CurseBrowse.fetchQuiet(p, dir);
            } catch (IOException e) {
                if (com.gummer.launcher.curseforge.CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage())) site.add(p);
                log.info("Mod swap: CurseForge " + p.fileName + " not downloaded: " + e.getMessage());
                continue;
            }
            tries++;
            try {
                ModInfo info = ModInfo.of(part);
                if (lv != null && !lv.fits(info, dir)) {
                    log.info("Mod swap: CurseForge " + p.fileName + " does not fit the build, trying older");
                    continue;
                }
                DepRanges.Cond no = DepRanges.rejecting(conds, info.forLoader(loaders[0], game).version);
                if (no == null) no = HiddenMixinExtras.adding(part, dir, loaders[0], game);
                if (no != null) {
                    log.info("Mod swap: CurseForge " + p.fileName + " skipped, " + no);
                    continue;
                }
                LoaderChoice.place(jar, part, p.fileName, from, com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + hit[1]);
                String to = p.displayName; // назва з CurseForge: версія в jar буває застаріла
                log.info("Mod swapped from CurseForge (" + (toStable ? "stable" : "previous") + "): " + jar.getName() + " -> " + p.fileName);
                return to;
            } catch (IOException e) {
                log.info("Mod swap: CurseForge " + p.fileName + " not placed: " + e.getMessage());
            } finally {
                if (part.exists() && !part.delete()) part.deleteOnExit();
            }
        }
        if (site.isEmpty() || buildTitle == null) return null;
        // жодна версія, яку можна скачати, не підійшла: перша «лише з сайту» через «Скачай з CurseForge»
        com.gummer.launcher.curseforge.CurseBrowse.Pick p = site.get(0);
        File part = com.gummer.launcher.curseforge.CurseBrowse.fetchFromSite(java.util.Collections.singletonList(p), dir, buildTitle).get(p);
        if (part == null) return null; // гравець закрив вікно
        try {
            ModInfo info = ModInfo.of(part);
            if (lv != null && !lv.fits(info, dir) || HiddenMixinExtras.adding(part, dir, loaders[0], game) != null) {
                log.info("Mod swap: CurseForge site file " + p.fileName + " does not fit the build");
                return null;
            }
            LoaderChoice.place(jar, part, p.fileName, from, com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + hit[1]);
            log.info("Mod swapped from the CurseForge site (" + (toStable ? "stable" : "previous") + "): " + jar.getName() + " -> " + p.fileName);
            return p.displayName;
        } catch (IOException e) {
            log.info("Mod swap: CurseForge site file " + p.fileName + " not placed: " + e.getMessage());
            return null;
        } finally {
            if (part.exists() && !part.delete()) part.deleteOnExit();
        }
    }
}
