package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.curseforge.CurseBrowse;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * 13.12.2026 (тікет #399; гаммер: «Нехай знаходить, просто кнопка "встановити" буде вести на сайт», «курсфордж має
 * страхувати модрінт з модами, котрих немає на модрінті, і навпаки»): мод за його id з гри, коли назва на сайті інша
 * (id «twilightforest», «warbornrenewed», а на сайті «The Twilight Forest», «WarBorn Renewed»). Пошук на Modrinth і
 * CurseForge за id, кандидати лише ті, чия назва чи slug містить id; кожен кандидат скачується і перевіряється по
 * jar (його modId чи provides), до {@link #MAX_CHECKS} завантажень. Підійшов: ставиться звичайним шляхом з
 * залежностями. Файл, який автор дозволяє лише на сайті CurseForge, без файлу не перевірити: такий кандидат (лише з
 * назвою, що починається з id) повертається як «лише на сайті», і помічник показує кнопку «Встановити», яка відкриває
 * вікно «Скачай з CurseForge» (сайт і пошук файлу в «Завантаженнях»).
 */
final class ModIdFind {

    private static final Logger log = Logger.getLogger(ModIdFind.class.getName());
    private static final String API = "https://api.modrinth.com/v2/";
    static final int MAX_CHECKS = 4;

    /** Що знайшлось: назва поставленого файлу, або мод лише на сайті CurseForge, або нічого (обидва null). */
    static final class Found {
        String installed;
        ModrinthBrowse.Hit siteOnly;
    }

    private ModIdFind() {
    }

    static Found find(String id, String game, String[] loaders, File dir, List<String> installed, List<String> missing)
            throws InterruptedException {
        Found out = new Found();
        String want = ModrinthBrowse.plainName(id);
        if (want.length() < 4 || game == null || loaders == null || loaders.length == 0) return out;
        String loader = loaders[loaders.length - 1];
        String query = words(id);
        List<ModrinthBrowse.Hit> cands = new ArrayList<ModrinthBrowse.Hit>();
        try {
            JsonNode r = ModrinthBrowse.getJson(API + "search?limit=10&query=" + ModrinthBrowse.enc(query) + "&facets="
                    + ModrinthBrowse.enc("[[\"project_type:mod\"],[\"versions:" + game + "\"],[\"categories:" + loader + "\"]]"));
            for (JsonNode h : r.path("hits")) {
                ModrinthBrowse.Hit x = new ModrinthBrowse.Hit();
                x.id = h.path("project_id").asText(null);
                x.slug = h.path("slug").asText(null);
                x.title = h.path("title").asText("");
                if (x.id != null && names(want, x)) cands.add(x);
            }
        } catch (IOException e) {
            log.info("Mod id " + id + ": Modrinth search failed: " + e.getMessage());
        }
        List<ModrinthBrowse.Hit> cf = CurseBrowse.searchMods(query, game, loader);
        // CurseForge шукає за словами: «twilightforest» дає лише доповнення, а сам мод знаходиться за «twilight forest».
        // Слова, які разом дають id, беруться з назв уже знайденого, і ще один запит ними
        String phrase = null;
        for (ModrinthBrowse.Hit h : cands) if (phrase == null) phrase = phrase(want, h.title);
        for (ModrinthBrowse.Hit h : cf) if (phrase == null) phrase = phrase(want, h.title);
        if (phrase != null && !phrase.equalsIgnoreCase(query)) {
            List<ModrinthBrowse.Hit> more = new ArrayList<ModrinthBrowse.Hit>(CurseBrowse.searchMods(phrase, game, loader));
            more.addAll(cf);
            cf = more;
        }
        // той самий мод на обох сайтах перевіряється раз (спершу Modrinth)
        java.util.Set<String> ids = new java.util.HashSet<String>();
        for (ModrinthBrowse.Hit h : cands) {
            ids.add(h.id);
            ids.add(ModrinthBrowse.plainName(h.title));
        }
        for (ModrinthBrowse.Hit h : cf) {
            if (h.id != null && names(want, h) && ids.add(h.id) && ids.add(ModrinthBrowse.plainName(h.title))) cands.add(h);
        }
        // спершу точний збіг назви («The Twilight Forest» для twilightforest), потім «починається з», потім «містить»:
        // інакше ліміт перевірок з'їдають доповнення з тією ж назвою («Twilight Forest Smithing»)
        cands.sort((x, y) -> Integer.compare(score(want, y), score(want, x)));
        int checks = 0;
        for (ModrinthBrowse.Hit h : cands) {
            if (checks >= MAX_CHECKS) break;
            if (ModrinthBrowse.looksInstalled(dir, h.id, h.slug)) continue;
            File part;
            try {
                if (CurseBrowse.isCurseId(h.id)) {
                    List<CurseBrowse.Pick> files = CurseBrowse.files(Integer.parseInt(h.id.substring(CurseBrowse.ID_PREFIX.length())), game, loader);
                    CurseBrowse.Pick p = null;
                    for (CurseBrowse.Pick f : files) {
                        if (f.release) {
                            p = f;
                            break;
                        }
                    }
                    if (p == null && !files.isEmpty()) p = files.get(0);
                    if (p == null) continue;
                    // той самий файл уже в збірці: це не той мод, якого бракує (#399: Warborn Compact сам просить warborn)
                    if (new File(dir, p.fileName).exists() || new File(dir, p.fileName + ".disabled").exists()) continue;
                    try {
                        part = CurseBrowse.fetchQuiet(p, dir);
                    } catch (IOException e) {
                        if (CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage()) && out.siteOnly == null && starts(want, h)) {
                            out.siteOnly = h;
                            log.info("Mod id " + id + ": " + h.title + " is only on the CurseForge site, not checked");
                        }
                        continue;
                    }
                } else {
                    JsonNode versions = ModrinthBrowse.getJson(API + "project/" + h.id + "/version?game_versions="
                            + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc("[\"" + loader + "\"]"));
                    JsonNode primary = versions.size() > 0 ? ModUpdates.primaryFile(versions.get(0)) : null;
                    if (primary == null) continue;
                    part = ModUpdates.fetch(primary, dir);
                }
            } catch (IOException | NumberFormatException e) {
                log.info("Mod id " + id + ": " + h.title + " not checked: " + e.getMessage());
                continue;
            }
            checks++;
            boolean ok;
            try {
                ok = provides(ModInfo.of(part), id);
            } finally {
                if (!part.delete()) part.deleteOnExit();
            }
            if (!ok) {
                log.info("Mod id " + id + ": " + h.title + " is a different mod");
                continue;
            }
            try {
                out.installed = CurseBrowse.isCurseId(h.id)
                        ? CurseBrowse.installMod(h, game, loaders, dir, installed, missing)
                        : ModrinthBrowse.installForBuild(ModrinthBrowse.Kind.MOD, h, game, loaders, dir, installed, missing, null);
                log.info("Mod id " + id + " found as " + h.title + " (" + h.id + "): " + out.installed);
                out.siteOnly = null;
                return out;
            } catch (IOException e) {
                log.info("Mod id " + id + ": " + h.title + " not installed: " + e.getMessage());
            }
        }
        return out;
    }

    /**
     * Запит для сайтів з id мода. 20.12.2026 (тікет #521): моди FTB мають id злитно («ftbquests»), а CurseForge знаходить їх
     * лише за «ftb quests». На Modrinth їх немає, тож підказати слова з назв там нікому.
     */
    static String words(String id) {
        String s = id.replace('_', ' ').replace('-', ' ').trim();
        return s.toLowerCase(Locale.ROOT).matches("ftb[a-z0-9]{3,}") ? "ftb " + s.substring(3) : s;
    }

    static boolean provides(ModInfo mi, String id) {
        if (mi == null) return false;
        String low = id.toLowerCase(Locale.ROOT);
        if (mi.id != null && mi.id.equalsIgnoreCase(low)) return true;
        for (String p : mi.provides) if (p.equalsIgnoreCase(low)) return true;
        return false;
    }

    private static boolean names(String want, ModrinthBrowse.Hit h) {
        return ModrinthBrowse.plainName(h.title).contains(want) || h.slug != null && ModrinthBrowse.plainName(h.slug).contains(want);
    }

    /** Слова з назви, які разом без пробілів дають id: «[FORK] Twilight Forest Thread Safety Addon» → «Twilight Forest». */
    static String phrase(String want, String title) {
        if (title == null) return null;
        String[] words = title.split("[^\\p{L}\\p{Nd}]+");
        for (int i = 0; i < words.length; i++) {
            StringBuilder plain = new StringBuilder(), orig = new StringBuilder();
            for (int j = i; j < words.length && plain.length() < want.length(); j++) {
                if (words[j].isEmpty()) continue;
                plain.append(words[j].toLowerCase(Locale.ROOT));
                if (orig.length() > 0) orig.append(' ');
                orig.append(words[j]);
                if (plain.toString().equals(want) && orig.indexOf(" ") > 0) return orig.toString();
            }
        }
        return null;
    }

    private static int score(String want, ModrinthBrowse.Hit h) {
        // «FTB Quests (Fabric)», «ftb-quests-forge»: позначка модлоадера не частина назви
        String t = noLoader(noThe(ModrinthBrowse.plainName(h.title)));
        String s = h.slug == null ? "" : noLoader(noThe(ModrinthBrowse.plainName(h.slug)));
        if (t.equals(want) || s.equals(want)) return 3;
        if (t.startsWith(want) || s.startsWith(want)) return 2;
        return 1;
    }

    private static String noLoader(String plain) {
        return plain.replaceFirst("(?<=...)(neoforge|forge|fabric|quilt)$", "");
    }

    private static String noThe(String plain) {
        return plain.startsWith("the") && plain.length() > 6 ? plain.substring(3) : plain;
    }

    private static boolean starts(String want, ModrinthBrowse.Hit h) {
        return ModrinthBrowse.plainName(h.title).startsWith(want) || h.slug != null && ModrinthBrowse.plainName(h.slug).startsWith(want);
    }
}
