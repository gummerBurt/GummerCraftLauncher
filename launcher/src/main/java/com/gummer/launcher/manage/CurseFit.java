package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.curseforge.CurseBrowse;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 20.12.2026 (гаммер: «де лаунчер знову такий "на модрінті нема, на курсфордж мені похуй, мода нема"»): спільне для
 * місць, де запасний шлях через CurseForge був, але спрацьовував не завжди.
 *
 * <p>{@link #locate}: мод збірки на CurseForge. Раніше лише за відбитком файлу, а файл, скачаний з Modrinth, на
 * CurseForge часто зібраний окремо, і відбиток не збігається: лаунчер вирішував, що мода там немає.</p>
 * <p>{@link #install}: найновіша версія мода з CurseForge, яка справді підходить збірці (модлоадер і вимоги інших модів
 * перевіряються по самому jar), коли на Modrinth жодна не підійшла.</p>
 */
final class CurseFit {

    private static final Logger log = Logger.getLogger(CurseFit.class.getName());
    /** Скільки версій найбільше качаємо, шукаючи ту, що підходить. */
    private static final int MAX_TRIES = 6;
    /** Ту саму версію автори викладають на обидва сайти не в одну хвилину. */
    private static final long SAME_RELEASE_MS = 24 * 60 * 60 * 1000L;

    private CurseFit() {
    }

    /**
     * {fileId, modId} мода на CurseForge: за відбитком, інакше той самий мод за slug чи повною назвою. Тоді fileId це
     * файл з такою самою назвою, а немає його, то найновіший файл, не новіший за поставлену версію (за датою з
     * Modrinth): версії з більшим id новіші за поставлену, з меншим старіші. null: мода там немає чи не зрозуміло, яка
     * версія стоїть.
     */
    static int[] locate(File jar, String game, String[] loaders) throws InterruptedException {
        int[] hit = CurseBrowse.matchFile(jar);
        if (hit != null) return hit;
        if (CurseBrowse.shared() == null || jar == null || !jar.isFile() || game == null || loaders == null) return null;
        ModInfo mi = ModInfo.of(jar);
        ModrinthBrowse.Hit want = new ModrinthBrowse.Hit();
        want.title = mi.name;
        want.slug = mi.id == null ? null : mi.id.replace('_', '-');
        long since = 0;
        try {
            JsonNode v = ModrinthBrowse.getJson(ModUpdates.API + "version_file/" + ModSides.sha1Cached(jar) + "?algorithm=sha1");
            since = ModUpdates.dateOf(v.path("date_published").asText(""));
            String pid = v.path("project_id").asText("");
            if (pid.matches("[A-Za-z0-9]+")) {
                JsonNode p = ModrinthBrowse.getJson(ModUpdates.API + "project/" + pid);
                want.title = p.path("title").asText(want.title);
                want.slug = p.path("slug").asText(want.slug);
            }
        } catch (IOException e) {
            log.info("CurseForge lookup: " + jar.getName() + " is not on Modrinth either, searching by its own name");
        }
        if (want.title == null || want.title.trim().isEmpty()) return null;
        String own = jar.getName().replaceAll("(?i)\\.disabled$", "");
        for (int i = loaders.length - 1; i >= 0; i--) {
            ModrinthBrowse.Hit same = ModSources.strictSame(want, CurseBrowse.searchMods(query(want.title), game, loaders[i]));
            int modId = modId(same);
            if (modId <= 0) continue;
            try {
                int at = current(CurseBrowse.files(modId, game, loaders[i]), own, since);
                if (at <= 0) continue;
                log.info("CurseForge lookup: " + jar.getName() + " is " + same.title + " (" + modId + "), around file " + at);
                return new int[]{at, modId};
            } catch (IOException e) {
                log.info("CurseForge lookup: files of " + same.title + " unavailable: " + e.getMessage());
            }
        }
        return null;
    }

    /** Який з файлів {@code files} відповідає поставленому (див. {@link #locate}), або 0. */
    static int current(List<CurseBrowse.Pick> files, String fileName, long since) {
        int byDate = 0, lowest = Integer.MAX_VALUE;
        for (CurseBrowse.Pick p : files) {
            if (p.fileName.equalsIgnoreCase(fileName)) return p.id;
            lowest = Math.min(lowest, p.id);
            long d = ModUpdates.dateOf(p.date);
            if (since > 0 && d > 0 && d <= since + SAME_RELEASE_MS) byDate = Math.max(byDate, p.id);
        }
        if (byDate > 0) return byDate;
        return since > 0 && lowest != Integer.MAX_VALUE ? lowest - 1 : 0;
    }

    /**
     * Поставити мод {@code dep} з CurseForge найновішою версією, яка йде під модлоадер збірки і яку приймають її моди.
     * Файл, який автор дозволяє лише з сайту: вікно «Скачай з CurseForge», якщо з решти нічого не підійшло. Повертає
     * назву файлу або null (немає, не підходить, гравець не скачав).
     */
    static String install(ModrinthBrowse.Hit dep, String game, String[] loaders, File dir, List<String> installed,
                          List<String> missing) throws InterruptedException {
        if (CurseBrowse.shared() == null || dep == null || dep.title == null || game == null || loaders == null) return null;
        LoaderVersion have = LoaderVersion.ofModsDir(dir);
        for (int i = loaders.length - 1; i >= 0; i--) {
            String loader = loaders[i].toLowerCase(Locale.ROOT);
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(dep, CurseBrowse.searchMods(query(dep.title), game, loader));
            int modId = modId(same);
            if (modId <= 0) continue;
            List<CurseBrowse.Pick> files = new ArrayList<CurseBrowse.Pick>(), beta = new ArrayList<CurseBrowse.Pick>();
            try {
                for (CurseBrowse.Pick p : CurseBrowse.files(modId, game, loader)) (p.release ? files : beta).add(p);
            } catch (IOException e) {
                log.info("CurseForge files of " + same.title + " unavailable: " + e.getMessage());
                continue;
            }
            files.addAll(beta);
            List<DepRanges.Cond> conds = DepRanges.forSlug(dir, dep.slug != null ? dep.slug : same.slug, loader, game);
            CurseBrowse.Pick site = null;
            int tries = 0;
            for (CurseBrowse.Pick p : files) {
                if (tries >= MAX_TRIES) break;
                if (ModSets.knownBad(p.fileName, game) || CurseBrowse.knownBad(same, p.fileName, game, loader)) continue;
                File part;
                try {
                    part = CurseBrowse.fetchQuiet(p, dir);
                } catch (IOException e) {
                    if (CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage()) && site == null) site = p;
                    continue;
                }
                tries++;
                String done = place(part, p, conds, have, loader, game, dir);
                if (done != null) return finish(done, same, game, loaders, dir, installed, missing);
            }
            if (site == null) continue;
            File part = CurseBrowse.fetchFromSite(Collections.singletonList(site), dir, same.title).get(site);
            String done = part == null ? null : place(part, site, conds, have, loader, game, dir);
            if (done != null) return finish(done, same, game, loaders, dir, installed, missing);
        }
        return null;
    }

    /** Перевірити скачаний файл і покласти в теку модів; не підходить: прибрати, null. */
    private static String place(File part, CurseBrowse.Pick p, List<DepRanges.Cond> conds, LoaderVersion have, String loader,
                                String game, File dir) {
        try {
            ModInfo info = ModInfo.of(part);
            DepRanges.Cond no = DepRanges.rejecting(conds, DepRanges.modrinthVersion(info.version, game));
            if (no == null) no = ModrinthBrowse.installedDepClash(part, dir, loader, game);
            if (no == null && LoginClash.clashes(part, dir)) {
                log.info("CurseForge " + p.fileName + ": does not work with Krypton, skipped");
                return null;
            }
            if (no != null || have != null && !have.fits(info, dir)) {
                log.info("CurseForge " + p.fileName + " does not fit the build: " + (no != null ? no.toString() : "loader " + have.needOf(info, dir)));
                return null;
            }
            String existing = ModrinthBrowse.alreadyProvided(dir, part);
            if (existing != null) return existing;
            File target = new File(dir, p.fileName);
            if (!target.exists()) com.skcraft.launcher.install.FileMover.move(part, target);
            return p.fileName;
        } catch (IOException e) {
            log.info("CurseForge " + p.fileName + " not placed: " + e.getMessage());
            return null;
        } finally {
            if (part.exists() && !part.delete()) part.deleteOnExit();
        }
    }

    private static String finish(String file, ModrinthBrowse.Hit same, String game, String[] loaders, File dir,
                                 List<String> installed, List<String> missing) throws InterruptedException {
        ModrinthBrowse.record(dir, same.id, file);
        if (installed != null) installed.add(same.title);
        log.info("Installed " + same.title + " from CurseForge, no version on Modrinth fits: " + file);
        CurseBrowse.dependenciesOf(new File(dir, file), game, loaders, dir, installed, missing);
        return file;
    }

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)*");

    /**
     * Чи файл {@code next} справді новіша версія за {@code cur} (за числами в назвах, без версії гри). Modrinth каже, що
     * стоїть найновіша, а на CurseForge той самий випуск буває перезалитий з новішим id: це не оновлення.
     */
    static boolean newerName(String cur, String next, String game) {
        List<String> a = numbers(cur, game), b = numbers(next, game);
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            int c = ModVersionFix.compare(b.get(i), a.get(i));
            if (c != 0) return c > 0;
        }
        return a.size() != b.size();
    }

    /**
     * 29.12.2026: суворіше за {@link #newerName}, для порівняння файлів з різних сайтів: однакова кількість чисел у назвах, і
     * перше відмінне більше. Назви буває складено по-різному, тож у сумніві «ні».
     */
    static boolean surelyNewer(String cur, String next, String game) {
        List<String> a = numbers(cur, game), b = numbers(next, game);
        if (a.isEmpty() || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            int c = ModVersionFix.compare(b.get(i), a.get(i));
            if (c == 0) continue;
            // «1.2.3» і «7»: на другому сайті автор міг рахувати версії зовсім інакше
            String[] x = a.get(i).split("\\."), y = b.get(i).split("\\.");
            return c > 0 && (x.length == y.length || x[0].equals(y[0]));
        }
        return false;
    }

    private static List<String> numbers(String fileName, String game) {
        List<String> out = new ArrayList<String>();
        Matcher m = NUMBER.matcher(fileName == null ? "" : fileName.replaceAll("(?i)\\.jar$", ""));
        while (m.find()) {
            String n = m.group();
            if (game != null && n.indexOf('.') > 0 && (n.equals(game) || game.startsWith(n + ".") || n.startsWith(game + "."))) continue;
            out.add(n);
        }
        return out;
    }

    private static String query(String title) {
        return title.replaceAll("[^\\p{L}\\p{Nd}' ]+", " ").trim();
    }

    private static int modId(ModrinthBrowse.Hit h) {
        if (h == null || h.id == null || !h.id.matches("cf-[0-9]+")) return 0;
        return Integer.parseInt(h.id.substring(3));
    }
}
