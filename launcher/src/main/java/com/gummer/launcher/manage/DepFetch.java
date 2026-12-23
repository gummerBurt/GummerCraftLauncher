/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * 18.11.2026 (власник: «коли моду бракує іншого мода ... а можна дати можливість докачати цей мод? Або докачати
 * автоматично»). Докачати обов'язкові залежності мода з Modrinth у теку модів збірки (з 25.11.2026: чого на Modrinth
 * немає, з CurseForge, лише точний збіг slug чи назви; мод не з Modrinth: його залежності за даними CurseForge). Спершу сам мод шукається на
 * Modrinth за sha1 файлу: його версія знає точні проєкти залежностей (так ставиться саме те, що потрібно, під цю гру і
 * завантажувач). Мод не з Modrinth: залежність шукається за її id (на Modrinth slug зазвичай той самий) з кількома
 * відомими розбіжностями. Нічого не видаляє і не міняє: лише додає файли. Не з потоку інтерфейсу.
 * <p>
 * 03.12.2026 (тікет #199): ставиться не найновіша версія залежності, а та, яку приймають усі моди збірки, що її
 * вимагають ({@link DepRanges}): раніше для Indium ставився Sodium 0.4.10, хоча Iris у тій самій збірці вимагав 0.5.3.
 * Такої немає: нічого не ставиться, у {@code missing} пояснення, яка пара не сходиться.
 */
public final class DepFetch {

    private static final Logger log = Logger.getLogger(DepFetch.class.getName());
    private static final String API = "https://api.modrinth.com/v2/";

    /** id мода -> slug на Modrinth, де вони різні. */
    private static final Map<String, String> ALIASES = new HashMap<String, String>();

    static {
        ALIASES.put("fabric", "fabric-api");
        ALIASES.put("fabric-api-base", "fabric-api");
        ALIASES.put("cloth-config2", "cloth-config");
        ALIASES.put("cloth_config", "cloth-config");
        ALIASES.put("architectury", "architectury-api");
        ALIASES.put("geckolib3", "geckolib");
        ALIASES.put("forgeconfigapiport", "forge-config-api-port");
        ALIASES.put("owo", "owo-lib");
        ALIASES.put("yet_another_config_lib_v3", "yacl");
        ALIASES.put("yet-another-config-lib", "yacl");
        ALIASES.put("kotlinforforge", "kotlin-for-forge");
        ALIASES.put("fabric_language_kotlin", "fabric-language-kotlin");
        ALIASES.put("puzzleslib", "puzzles-lib");
        ALIASES.put("modmenu", "modmenu");
    }

    private DepFetch() {
    }

    /**
     * @param modFile мод, якому бракує залежностей (може бути null)
     * @param depIds  id залежностей з повідомлення гри чи перевірки (можуть бути порожні)
     * @param missing сюди назви того, що не знайшлося чи не скачалось (може бути null)
     * @return назви поставлених файлів
     */
    public static List<String> fetch(Instance instance, File modFile, List<String> depIds, List<String> missing)
            throws InterruptedException {
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        File dir = InstanceMods.modsDir(instance);
        List<String> installed = new ArrayList<String>();
        List<String> miss = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        if (game == null || loaders == null || loaders.length == 0) {
            if (missing != null) missing.addAll(depIds);
            return installed;
        }
        boolean viaMod = false, cfDepsTried = false;
        if (modFile != null && modFile.isFile()) {
            try {
                JsonNode v = ModrinthBrowse.getJson(API + "version_file/" + ModrinthBrowse.sha(modFile, "SHA-1") + "?algorithm=sha1");
                String own = v.path("project_id").asText("");
                if (!own.isEmpty()) seen.add(own);
                ModrinthBrowse.dependencies(v, game, loaders, dir, installed, miss, null, seen, 0);
                viaMod = true;
            } catch (IOException e) {
                log.info("Mod is not on Modrinth, looking up dependencies on CurseForge and by id: " + modFile.getName());
                // 25.11.2026: мод не з Modrinth: його залежності за даними CurseForge (мод знайдено за fingerprint)
                int before = installed.size();
                com.gummer.launcher.curseforge.CurseBrowse.dependenciesOf(modFile, game, loaders, dir, installed, miss);
                viaMod = installed.size() > before;
                cfDepsTried = true;
            }
        }
        // за id: якщо мода нема на Modrinth або його версія не назвала саме цієї залежності
        for (String id : depIds) {
            if (id == null || id.trim().isEmpty()) continue;
            String slug = slugOf(id);
            if (slug == null) continue;
            // 20.12.2026: раніше тут був вихід, щойно встановилась хоч одна залежність, і решта мовчки пропускалась
            // (одна є на Modrinth, друга лише на CurseForge)
            if (viaMod && provided(dir, id)) continue;
            ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
            h.slug = slug;
            h.title = id;
            try {
                JsonNode proj = ModrinthBrowse.getJson(API + "project/" + slug);
                // 20.12.2026: під цією назвою на Modrinth не мод, а модпак чи ресурспак: мод шукаємо на CurseForge (нижче)
                if (!"mod".equals(proj.path("project_type").asText("mod"))) throw new IOException(slug + " is not a mod on Modrinth");
                h.id = proj.path("id").asText(slug);
                h.slug = proj.path("slug").asText(slug);
                h.title = proj.path("title").asText(id);
                if (seen.contains(h.id) || ModrinthBrowse.looksInstalled(dir, h.id, h.slug)) continue;
                // 03.12.2026 (тікет #199): версія, яка підходить усім модам збірки, що вимагають цю залежність
                ModrinthBrowse.installForBuild(ModrinthBrowse.Kind.MOD, h, game, loaders, dir, installed, miss, null);
                seen.add(h.id);
            } catch (DepRanges.NoFit e) {
                log.info("Dependency " + id + " not installed: " + e.getMessage());
                if (CurseFit.install(h, game, loaders, dir, installed, miss) == null) miss.add(e.explain());
            } catch (IOException e) {
                // 25.11.2026 (власник: «чого немає на модрінті, потрібно спробувати знайти на курс форджі»): немає на
                // Modrinth чи немає там під цю гру: той самий мод на CurseForge, лише точний збіг slug чи назви
                String got = com.gummer.launcher.curseforge.CurseBrowse.installSameAs(h, game, loaders, dir, installed, miss, null, seen, 0);
                // 09.12.2026 (тікет #324): за id не знайшлось (CurseForge не шукає «twilightforest» злитно), а мод, якому
                // бракує, є на Modrinth: його залежності за даними CurseForge (там вони з точними id проєктів). Один раз
                if (got == null && !cfDepsTried && modFile != null && modFile.isFile()) {
                    cfDepsTried = true;
                    int before = installed.size();
                    List<String> cfMiss = new ArrayList<String>();
                    com.gummer.launcher.curseforge.CurseBrowse.dependenciesOf(modFile, game, loaders, dir, installed, cfMiss);
                    if (installed.size() > before) {
                        got = String.join(", ", installed.subList(before, installed.size()));
                        log.info("Dependency " + id + ": fetched dependencies of " + modFile.getName() + " from CurseForge: " + got);
                    }
                }
                // 13.12.2026 (тікет #399): на сайтах мод зветься інакше, ніж його id у грі: пошук за id на Modrinth і
                // CurseForge з перевіркою jar; мод лише на сайті CurseForge через вікно «Скачай з CurseForge»
                if (got == null) {
                    ModIdFind.Found f = ModIdFind.find(id, game, loaders, dir, installed, miss);
                    if (f.installed != null) got = f.installed;
                    else if (f.siteOnly != null) got = siteOnly(f.siteOnly, id, game, loaders, dir, installed, miss);
                }
                if (got == null) miss.add(id);
                else log.info("Dependency " + id + " fetched: " + got);
            }
        }
        if (missing != null) missing.addAll(miss);
        log.info("Dependencies fetched for " + instance.getName() + ": " + installed + ", missing " + miss);
        return installed;
    }

    /** Чи дає цей id якийсь увімкнений мод теки (модулі Fabric API лежать усередині самого Fabric API). */
    static boolean provided(File dir, String id) {
        String want = id.trim().toLowerCase(Locale.ROOT);
        int sp = want.indexOf(' ');
        if (sp > 0) want = want.substring(0, sp);
        String slug = slugOf(want);
        File[] files = dir.listFiles();
        if (files == null) return false;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.startsWith(".") || !n.endsWith(".jar")) continue;
            for (String p : ModInfo.of(f).provides) {
                if (p.equalsIgnoreCase(want) || slug != null && p.equalsIgnoreCase(slug)) return true;
            }
        }
        return false;
    }

    /**
     * Мод, який автор дозволяє качати лише з сайту CurseForge: вікно «Скачай з CurseForge» (кнопка на сайт, файл
     * лаунчер забирає з «Завантажень»). Скачаний файл перевіряється: якщо це інший мод (без id {@code id}), він
     * прибирається. Повертає назву файлу або null (гравець не скачав чи мод не той).
     */
    private static String siteOnly(ModrinthBrowse.Hit hit, String id, String game, String[] loaders, File dir,
                                   List<String> installed, List<String> miss) throws InterruptedException {
        int before = installed.size();
        try {
            String file = com.gummer.launcher.curseforge.CurseBrowse.installMod(hit, game, loaders, dir, installed, miss);
            File got = new File(dir, file);
            if (got.isFile() && !ModIdFind.provides(ModInfo.of(got), id)) {
                log.info("Dependency " + id + ": " + file + " from the CurseForge site is a different mod, removed");
                if (!got.delete()) got.deleteOnExit();
                while (installed.size() > before) installed.remove(installed.size() - 1);
                return null;
            }
            return file;
        } catch (IOException e) {
            log.info("Dependency " + id + ": " + hit.title + " from the CurseForge site not installed: " + e.getMessage());
            return null;
        }
    }

    /**
     * 16.12.2026 (тікет #452): чи є в теці ввімкненим усе, що вимагає сам jar {@code mod} (за описом під завантажувач
     * збірки). Мод без опису чи без жодної залежності: false, тобто «не знаємо».
     * 22.12.2026 (тікет #578): до 1.13 залежності записано лише в анотації {@code @Mod}, і {@code dependsFor} їх не бачить.
     * CurseForge назвав Controlling 3.0.12.3 для 1.12.2 потрібним Searchables, якого для 1.12.2 не існує, гравець прочитав
     * «без нього гра не запуститься», а мод його не вимагає і гра працювала. Тут порожньо означає «нічого не вимагає».
     */
    public static boolean satisfied(File mod, File dir, String[] loaders, String game) {
        if (mod == null || !mod.isFile() || loaders == null || loaders.length == 0) return false;
        ModInfo own = ModInfo.of(mod);
        Set<String> need = new HashSet<String>();
        int[] g = McRange.parse(game);
        if ("forge".equals(loaders[0]) && g != null && McRange.cmp(g, new int[]{1, 13}) < 0) {
            Set<String> legacy = ModInfo.legacyRequired(mod);
            if (legacy.isEmpty()) return ModInfo.legacyMod(mod);
            need.addAll(legacy);
        } else for (String id : own.dependsFor(loaders[0], game)) if (slugOf(id) != null) need.add(id.toLowerCase(Locale.ROOT));
        if (need.isEmpty()) return false;
        need.removeAll(own.provides);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (need.isEmpty()) break;
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (!n.startsWith(".") && n.endsWith(".jar")) need.removeAll(ModInfo.of(f).provides);
            }
        }
        return need.isEmpty();
    }

    /** slug на Modrinth для id мода, або null (вбудоване в гру чи завантажувач). */
    static String slugOf(String id) {
        String s = id.trim().toLowerCase(Locale.ROOT);
        int sp = s.indexOf(' ');
        if (sp > 0) s = s.substring(0, sp); // «sodium 0.5.0+» з повідомлення про версію
        if (s.equals("minecraft") || s.equals("java") || s.equals("fabricloader") || s.equals("forge") || s.equals("neoforge")
                || s.equals("quilt_loader") || s.equals("fml")) return null;
        if (s.startsWith("fabric-") && s.matches(".*-v[0-9]+$")) return "fabric-api"; // модулі Fabric API
        if (ALIASES.containsKey(s)) return ALIASES.get(s);
        s = s.replace('_', '-');
        return s.matches("[a-z0-9-]+") ? s : null;
    }
}
