package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 29.12.2026 (гаммер: «Ми вже з тобою через це сварились десятки разів, і ти досі про це забуваєш»): Modrinth і CurseForge
 * страхують один одного. Кожне пряме звернення до одного з сайтів записано тут разом з тим, чим воно страхується. Нове
 * звернення чи текст про один сайт валить цей тест, доки його не звірено.
 */
public class BothSitesTest {

    private static final Pattern CALL = Pattern.compile("\\b(ModrinthBrowse|CurseBrowse)\\.(install|installFile|installModpack|installModpackVersion"
            + "|downloadFile|fetchQuiet|modVersions|modpackVersions|versions|fileChoices|search)\\(|\\b(ModUpdates)\\.(fetch)\\(|(api\\.modrinth\\.com|cf\\.php)");

    /** Файл | виклик=скільки разів | чим страхується чи чому сайт один. */
    private static final String[] KNOWN = {
            // --- страховка сама тут
            "ModSources | CurseBrowse.installFile=2 ModrinthBrowse.install=2 CurseBrowse.installModpack=1 ModrinthBrowse.installModpack=1 "
                    + "CurseBrowse.modVersions=1 ModrinthBrowse.modVersions=1 CurseBrowse.fileChoices=1 CurseBrowse.search=2 ModrinthBrowse.search=1 "
                    + "api.modrinth.com=1 | installHit, installPack, other, versions: свій сайт, потім другий",
            "ModUpdates | ModrinthBrowse.modVersions=1 ModrinthBrowse.search=1 api.modrinth.com=1 | check, fitting, apply: обидва сайти в обидва боки",
            "CurseFit | CurseBrowse.fetchQuiet=1 | це і є страховка Modrinth з CurseForge",
            // --- свій обхід обох сайтів
            "CompatFix | CurseBrowse.downloadFile=1 CurseBrowse.fileChoices=1 ModUpdates.fetch=1 api.modrinth.com=1 | Modrinth, потім fixPairCurse з вікном",
            "GameMigrate | CurseBrowse.fetchQuiet=3 ModrinthBrowse.search=3 ModUpdates.fetch=3 | lookup, otherSite, fitModrinth і fitCurse",
            "LegacyDeps | CurseBrowse.fetchQuiet=1 | refit: Modrinth, потім CurseForge",
            "LoaderChoice | CurseBrowse.fetchQuiet=1 ModUpdates.fetch=1 api.modrinth.com=1 | старша версія: Modrinth, потім CurseForge з вікном",
            "LoaderSwap | CurseBrowse.installFile=1 CurseBrowse.fileChoices=1 api.modrinth.com=1 | Modrinth, потім fromCurse",
            "ModIdFind | CurseBrowse.fetchQuiet=1 ModUpdates.fetch=1 api.modrinth.com=1 | мод за modid: обидва сайти",
            "ModSwap | CurseBrowse.fetchQuiet=1 api.modrinth.com=1 | заміна: Modrinth, потім CurseForge",
            "DepFetch | api.modrinth.com=1 | залежність: Modrinth, потім CurseForge",
            "CopyReset | api.modrinth.com=1 | файли копії: Modrinth, потім CurseForge за sha1 з вікном",
            "BuildDoctor | api.modrinth.com=1 | redownloadPackFile: адреса з модпака, Modrinth, CurseForge",
            "Cloud | api.modrinth.com=1 | чого немає на Modrinth, шукається на CurseForge",
            "MrpackExport | api.modrinth.com=1 | чого немає на Modrinth, шукається на CurseForge",
            "CurseForge | api.modrinth.com=1 | modrinthCopies: файл CurseForge, який лежить і на Modrinth",
            "ModCart | CurseBrowse.fileChoices=1 ModrinthBrowse.modVersions=1 | Source.versions; другий сайт це Source.other",
            "SmartSearch | CurseBrowse.search=1 api.modrinth.com=1 | розумний пошук має каталоги обох сайтів",
            // --- вікна: пошук у вкладці одного сайту, а нижче «знайдено на іншому»; встановлення через ModSources
            "InstanceManageDialog | CurseBrowse.search=3 ModrinthBrowse.search=3 CurseBrowse.modVersions=1 ModrinthBrowse.modVersions=2 "
                    + "CurseBrowse.fileChoices=1 | пошук має блок другого сайту, вибір версії питає другий, коли свій порожній",
            "ModrinthPage | CurseBrowse.search=1 ModrinthBrowse.search=1 CurseBrowse.versions=1 ModrinthBrowse.modpackVersions=1 CurseBrowse.fileChoices=1 "
                    + "CurseBrowse.install=1 ModrinthBrowse.installModpackVersion=1 | пошук має блок другого сайту; версію модпака чи мода "
                    + "гравець вибрав сам, іншою її не замінюємо",
            "CloudDialog | CurseBrowse.install=1 ModrinthBrowse.installModpackVersion=1 CurseBrowse.versions=1 ModrinthBrowse.modpackVersions=1 "
                    + "| свій сайт, потім ModSources.other",
            "ModCartUi | ModrinthBrowse.modVersions=1 | лише прогрів кешу, вибір збірки через ModSources.versions",
            // --- сайт один навмисно
            "ModrinthBrowse | api.modrinth.com=1 | клієнт Modrinth",
            "MrpackUpdate | CurseBrowse.search=1 ModrinthBrowse.search=1 CurseBrowse.versions=2 ModrinthBrowse.modpackVersions=2 | нова версія модпака лише з "
                    + "сайту, звідки він: на другому це інші файли; самі файли модпака страхує otherSite",
            "ModPages | api.modrinth.com=3 | посилання «Сайт мода»: Modrinth, потім CurseForge",
            "ModSides | api.modrinth.com=1 | чи потрібен мод на сервері: CurseForge цього не каже",
    };

    /** Рядки lang, де навмисно названо один сайт: у пошуку є такий самий рядок про другий, або йдеться про сам сайт чи програму. */
    private static final Set<String> ONE_SITE = new HashSet<String>(Arrays.asList((""
            // програма Modrinth App чи лаунчер CurseForge
            + "import.problem.modrinthDb manage.share.hintVanilla import.kid.sub quick.go.import.sub "
            // пара «Modrinth» і «CurseForge»: показується та, на якій сторінці гравець
            + "manage.browse.title manage.browse.titleCurse manage.browse.failed manage.browse.failedCurse manage.browse.hintModpacks "
            + "manage.browse.hintModpacksCurse manage.browse.elsewhereOpenTip manage.browse.elsewhereOpenTipCurse mpage.title cpage.title "
            + "mpage.titleMods cpage.titleMods mpage.page cpage.page cpage.hint cpage.foundMany curseforge.status.modrinth launcher.section.modrinth launcher.modrinthRowSub "
            + "launcher.curseforgeRowSub launcher.modrinthDock mrpack.status.connecting curseforge.status.lookup helper.searchCurse "
            + "helper.searchCurseTip helper.searchModrinth helper.searchModrinthTip "
            // автор дозволяє лише сайт CurseForge, на Modrinth такого обмеження немає
            + "sets.notDownloaded manage.loader.planSite manage.loader.siteNext manage.loader.siteDone curseforge.status.blocked cpage.notDownloaded "
            + "mrpack.update.cfMissing copyReset.notDownloaded migrate.site cart.fail.site helper.find.packExtras helper.step.packExtras "
            + "helper.fail.packExtras manage.mods.curseNoChangelog "
            // мапи є лише на CurseForge
            + "cpage.titleMaps mpage.map.blocked mpage.map.err.broken mpage.map.err.archive mpage.map.err.none manage.worlds.findMapsTip").trim().split("\\s+")));

    @Test
    public void everyDirectCallIsCoveredByTheOtherSite() throws Exception {
        Map<String, String> known = new TreeMap<String, String>();
        for (String k : KNOWN) {
            String[] p = k.split(" \\| ");
            assertTrue("Без пояснення, чим страхується: " + k, p.length == 3 && p[2].trim().length() > 8);
            for (String c : p[1].trim().split("\\s+")) known.put(p[0] + " " + c.substring(0, c.indexOf('=')), c.substring(c.indexOf('=') + 1));
        }
        Map<String, String> now = new TreeMap<String, String>();
        List<File> all = new ArrayList<File>();
        java(new File("src/main/java"), all);
        java(new File("../launcher-flat/src/main/java"), all);
        assertTrue("Немає коду вікон поряд", all.size() > 300);
        for (File f : all) {
            String name = f.getName().substring(0, f.getName().length() - 5);
            for (String line : read(f).split("\n")) {
                String s = line.trim();
                if (s.startsWith("*") || s.startsWith("//") || s.startsWith("/*")) continue;
                int c = s.indexOf(" // "); // коментар у кінці рядка: виклики там не рахуємо
                Matcher m = CALL.matcher(c < 0 ? s : s.substring(0, c));
                while (m.find()) {
                    String call = m.group(5) != null ? m.group(5) : m.group(3) != null ? "ModUpdates.fetch" : m.group(1) + "." + m.group(2);
                    String key = name + " " + call, was = now.get(key);
                    now.put(key, String.valueOf(was == null ? 1 : Integer.parseInt(was) + 1));
                }
            }
        }
        StringBuilder out = new StringBuilder();
        Set<String> keys = new java.util.TreeSet<String>(known.keySet());
        keys.addAll(now.keySet());
        for (String k : keys) {
            if (!String.valueOf(known.get(k)).equals(String.valueOf(now.get(k)))) {
                out.append("\n  ").append(k).append(": у коді ").append(now.get(k)).append(", записано ").append(known.get(k));
            }
        }
        if (out.length() > 0) fail("Нове звернення до одного з сайтів. Modrinth і CurseForge страхують один одного: встановлюй через "
                + "ModSources.installHit або installPack, версії бери з ModSources.versions. Якщо сайт один навмисно, запиши його в KNOWN "
                + "з поясненням:" + out);
    }

    @Test
    public void textsNameBothSites() throws Exception {
        Pattern row = Pattern.compile("^([A-Za-z0-9_.]+)=(.*)$");
        Set<String> bad = new java.util.TreeSet<String>();
        Set<String> seen = new HashSet<String>();
        for (String l : new String[]{"uk_ua", "en_us"}) {
            for (String line : read(new File("src/main/resources/com/gummer/launcher/lang/Launcher_" + l + ".properties")).split("\n")) {
                Matcher m = row.matcher(line.trim());
                if (!m.matches()) continue;
                String t = m.group(2).toLowerCase(java.util.Locale.ROOT);
                if (t.contains("modrinth") == t.contains("curseforge")) continue;
                seen.add(m.group(1));
                if (!ONE_SITE.contains(m.group(1)) && !m.group(1).startsWith("curseforge.blocked.")) bad.add(m.group(1) + " (" + l + ")");
            }
        }
        assertTrue("Текст називає лише один сайт. Перевір у коді, чи є гілка другого, і назви обидва, або запиши ключ в ONE_SITE: " + bad, bad.isEmpty());
        Set<String> gone = new java.util.TreeSet<String>(ONE_SITE);
        gone.removeAll(seen);
        // ключі, де сайт названо лише в самому ключі, у переліку не потрібні
        for (String k : new ArrayList<String>(gone)) if (k.startsWith("launcher.") || k.startsWith("helper.search")) gone.remove(k);
        assertTrue("Ці ключі в ONE_SITE вже зайві: " + gone, gone.isEmpty());
    }

    /** Файли з різних сайтів порівнюємо лише тоді, коли назви складено однаково: у сумніві оновлення не пропонуємо. */
    @Test
    public void surelyNewerOnTheOtherSite() {
        assertTrue(CurseFit.surelyNewer("jei-1.20.1-forge-15.2.0.27.jar", "jei-1.20.1-forge-15.3.0.4.jar", "1.20.1"));
        assertFalse(CurseFit.surelyNewer("jei-1.20.1-forge-15.3.0.4.jar", "jei-1.20.1-forge-15.2.0.27.jar", "1.20.1"));
        assertFalse(CurseFit.surelyNewer("mod-1.2.3.jar", "mod-1.2.3.jar", "1.20.1"));
        assertFalse(CurseFit.surelyNewer("mod-1.2.3.jar", "mod-7.jar", "1.20.1"));
        assertFalse(CurseFit.surelyNewer("mod.jar", "mod-2.0.jar", "1.20.1"));
    }

    @Test
    public void sameProjectOnModrinth() throws Exception {
        JsonNode p = new ObjectMapper().readTree("{\"project_type\":\"mod\",\"title\":\"Sodium Extra\",\"game_versions\":[\"1.20.1\"],\"loaders\":[\"fabric\"]}");
        String[] fabric = {"fabric"};
        assertTrue(ModUpdates.candidate(p, "Sodium Extra (Fabric)", "1.20.1", fabric));
        assertFalse("інша гра", ModUpdates.candidate(p, "Sodium Extra", "1.21.1", fabric));
        assertFalse("інший модлоадер", ModUpdates.candidate(p, "Sodium Extra", "1.20.1", new String[]{"forge"}));
        assertFalse("той самий slug, інший мод", ModUpdates.candidate(p, "Backpacks", "1.20.1", fabric));
    }

    @Test
    public void togetherKeepsTheFirstError() throws Exception {
        final int[] done = {0};
        List<Callable<Void>> ok = new ArrayList<Callable<Void>>();
        for (int i = 0; i < 20; i++) ok.add(() -> {
            synchronized (done) {
                done[0]++;
            }
            return null;
        });
        ModSources.together(ok);
        assertEquals(20, done[0]);
        ok.add(0, () -> {
            throw new IOException("offline");
        });
        try {
            ModSources.together(ok);
            fail();
        } catch (IOException e) {
            assertEquals("offline", e.getMessage());
        }
    }

    private static void java(File dir, List<File> out) {
        File[] l = dir.listFiles();
        if (l == null) return;
        for (File f : l) {
            if (f.isDirectory()) java(f, out);
            else if (f.getName().endsWith(".java")) out.add(f);
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
