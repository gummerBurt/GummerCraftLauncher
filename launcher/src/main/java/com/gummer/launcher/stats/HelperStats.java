/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.stats;

import com.gummer.launcher.crash.CrashAnalyzer;
import com.gummer.launcher.manage.BuildDoctor;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModInfo;
import com.gummer.launcher.manage.ModPages;
import com.gummer.launcher.manage.ModVersionFix;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.PreLaunchCheck;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 02.12.2026 (власник: «шкода, що лаунчер не може збирати дані спрацювань гравців ... ми б тоді могли звіряти те, що каже
 * помічник, з фактичними справами»; «так, додавай ... достатньо ID модів, котрі лаунчер впізнав»; «робимо зараз»):
 * анонімна статистика перевірки перед запуском і «Помічника» проти того, чим скінчилась гра. Той самий канал, що
 * {@link LaunchStats} ({@code launchStatsUrl}, анонімний ID, вимикається {@code off} у {@code stats-id.txt}).
 *
 * <p>Три події:</p>
 * <ul>
 *   <li>{@code e=pc}: перевірка перед запуском щось знайшла; {@code x} що саме, {@code c} що вибрав гравець
 *       ({@code fetch}, {@code fix}, {@code anyway}, {@code helper}, {@code cancel});</li>
 *   <li>{@code e=hd}: вікно «Помічника» закрито; {@code x} перші знахідки, {@code a} дії гравця ({@code fix},
 *       {@code keep}, {@code restore}, {@code share}, {@code play}), {@code s} звідки відкрито ({@code launch}, {@code menu});
 *       з 28.12.2026 {@code d}: які саме знахідки полагоджено (після «Лагодити» їх у збірці вже немає), {@code none} нічого;</li>
 *   <li>{@code e=go}: гра закрилась (лише збірки, де працює перевірка модів); {@code o} чим скінчилось: {@code menu}
 *       дійшла до меню, {@code modfail} екран помилок модів, {@code crash} виліт (з {@code k}: вид вильоту),
 *       {@code quit} закрили до меню; {@code w} що було перед цим запуском ({@code none} перевірка нічого не казала,
 *       або вибір гравця) і {@code y} що тоді знайшли; {@code x} чого, за словами самої гри, бракувало; з 13.12.2026
 *       для {@code modfail} ще {@code f}: вид помилки модів словами з білого списку ({@link #failKinds}); з 28.12.2026
 *       {@code d}, що з {@code y} полагоджено ({@code w=fix} лише тоді, коли полагоджено хоч щось; попередження про пам'ять
 *       чи минулий виліт полагодженими не рахуються), а для {@code k=unknown} і {@code f=other} клас помилки {@code ec} і
 *       пакет {@code ep} ({@link ErrorSpot}).</li>
 * </ul>
 *
 * <p>Знахідка з модом: літера виду ({@code M} бракує, {@code L} не той модлоадер, {@code G} не та версія гри,
 * {@code D} дублікат, {@code I} несумісні, {@code O} застара залежність), крапка, id мода і, через крапку, id
 * залежностей. Id лише тих модів, які лаунчер упізнав на Modrinth чи CurseForge (той самий файл байт у байт,
 * {@link ModPages}): решта йде словом {@code custom}, без залежностей. Інші знахідки помічника лише словом
 * ({@code lo} старий модлоадер, {@code pf} пошкоджені файли модпака, {@code bc} порожні конфіги, {@code op}
 * {@code options.txt}, {@code jv} Java гри, {@code gf} файли гри, {@code lc} останній виліт, {@code oc} старі конфіги,
 * {@code dk} місце на диску, {@code mm} пам'ять; з 13.12.2026 {@code bj} битий jar мода, {@code mc} Windows зараз не
 * дасть стільки пам'яті; з 28.12.2026 {@code hl} мод ховає бібліотеку чи не пускає у світ). Ніка, акаунта, шляхів, назв файлів, назв збірок і тексту логів
 * немає. Запити у фоні, помилки мовчки ігноруються.</p>
 */
public final class HelperStats {

    private static final Logger log = Logger.getLogger(HelperStats.class.getName());
    /** id мода, як їх дозволяють Fabric і Forge: малі латинські, цифри, дефіс, підкреслення. */
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final String CUSTOM = "custom";
    /** Скільки знахідок у запиті (решта відкидається: запит короткий). */
    private static final int MAX_ITEMS = 12;
    /** Вибір перед запуском важить для результату гри лише недовго (потім гравець міг усе змінити). */
    private static final long PENDING_MS = 3L * 3600_000;

    /** Що було перед наступним запуском збірки: вибір гравця і що знайдено (вже закодовано). */
    private static final class Pending {
        final String choice;
        final String items;
        /** Що з цього полагоджено, або null: «Помічник» нічого не лагодив (вибір з вікна перед запуском). */
        final String fixed;
        final long at = System.currentTimeMillis();

        Pending(String choice, String items) {
            this(choice, items, null);
        }

        Pending(String choice, String items, String fixed) {
            this.choice = choice;
            this.items = items;
            this.fixed = fixed;
        }
    }

    private static final Map<String, Pending> PENDING = new ConcurrentHashMap<String, Pending>();

    private HelperStats() {
    }

    // ------------------------------------------------------------------ події

    /** Перевірка перед запуском показала проблеми, гравець вибрав {@code choice}. Ніколи не кидає. */
    public static void preLaunch(final Instance instance, final List<PreLaunchCheck.Issue> issues, final String choice) {
        background(() -> {
            String x = items(issues, null);
            if (!"cancel".equals(choice)) PENDING.put(instance.getName(), new Pending(choice, x));
            send(launcher(), "e=pc" + scope(instance) + "&c=" + safe(choice) + "&x=" + x);
        });
    }

    /**
     * 13.12.2026: вікно «Пам'яті може не вистачити» перед запуском ({@link com.gummer.launcher.crash.MemoryCheck}),
     * знахідка {@code mc}; {@code choice}: {@code fix} зменшив на цей запуск, {@code anyway}, {@code cancel}. Ніколи не кидає.
     */
    public static void memoryWarned(final Instance instance, final String choice) {
        background(() -> {
            if (!"cancel".equals(choice)) {
                Pending was = PENDING.get(instance.getName());
                boolean fresh = was != null && was.at > System.currentTimeMillis() - 600_000L && !was.items.isEmpty();
                // перевірка модів щойно щось знайшла: її вибір лишається, «mc» додається до знахідок
                PENDING.put(instance.getName(), fresh ? new Pending(was.choice, was.items + "~mc", was.fixed) : new Pending(choice, "mc"));
            }
            send(launcher(), "e=pc" + scope(instance) + "&c=" + safe(choice) + "&x=mc");
        });
    }

    /**
     * Вікно «Помічника» закрито. {@code first}: перший показаний звіт (що помічник сказав спершу), {@code acts}: дії
     * гравця за цей раз, {@code fixed}: що полагоджено ({@link BuildDoctor.Result#fixed}), {@code fromLaunch}: відкрито з «Запуску», {@code play}: гравець пішов грати. Ніколи не кидає.
     */
    public static void helperClosed(final Launcher launcher, final Instance instance, final BuildDoctor.Report first,
                                    final Collection<BuildDoctor.Finding> fixed, final Collection<String> acts,
                                    final boolean fromLaunch, final boolean play) {
        if (first == null) return;
        final List<String> a = new ArrayList<String>(acts);
        final List<BuildDoctor.Finding> done = new ArrayList<BuildDoctor.Finding>(fixed);
        background(() -> {
            String x = helperItems(first.findings);
            String d = a.contains("restore") ? "" : helperItems(done); // «Повернути як було»: полагоджене повернуто назад
            boolean tried = a.contains("fix");
            if (!first.findings.isEmpty()) {
                // що піде у «w» наступного запуску: полагодив (хоч щось) чи лишив як є
                String choice = !d.isEmpty() || a.contains("keep") ? "fix" : "anyway";
                PENDING.put(instance.getName(), new Pending(choice, x, tried ? d : null));
            }
            if (play) a.add("play");
            send(launcher, "e=hd" + scope(instance) + "&s=" + (fromLaunch ? "launch" : "menu")
                    + "&a=" + (a.isEmpty() ? "none" : String.join("_", new LinkedHashSet<String>(a))) + "&x=" + x
                    + (tried ? "&d=" + (d.isEmpty() ? "none" : d) : ""));
        });
    }

    /**
     * Гра закрилась: чим скінчилось і що перевірка казала перед цим запуском. Лише збірки, де працює перевірка модів
     * ({@link PreLaunchCheck#loader}). Ніколи не кидає.
     */
    public static void gameEnded(final Launcher launcher, final Instance instance, final long startedAt, final int exitCode,
                                 final String console, final CrashAnalyzer.Diagnosis crash) {
        if (instance == null) return;
        background(() -> {
            if (PreLaunchCheck.loader(instance) == null) return;
            Pending p = PENDING.remove(instance.getName());
            if (p != null && p.at < startedAt - PENDING_MS) p = null;
            String text = console != null ? console : "";
            String outcome = outcome(text, exitCode);
            if (outcome == null) {
                // консоль лаунчера тримає останні 10 000 рядків: у довгій грі початок міг випасти, тоді лог гри
                String log = latestLog(instance, startedAt);
                outcome = log != null ? outcome(log, exitCode) : null;
                if (log != null) text = log + "\n" + text;
            }
            if (outcome == null) outcome = exitCode != 0 ? "crash" : "quit";
            if (exitCode != 0 && "menu".equals(outcome)) outcome = "crash"; // дійшла до меню, а потім вилетіла
            StringBuilder q = new StringBuilder("e=go").append(scope(instance)).append("&o=").append(outcome);
            // 28.12.2026: і для екрана помилок модів: «other» у f це лише вид тексту гри, а причину лаунчер міг назвати
            boolean failed = "crash".equals(outcome) || "modfail".equals(outcome);
            if (failed && crash != null && crash.key != null) q.append("&k=").append(safe(crash.key));
            q.append("&w=").append(p != null ? safe(p.choice) : "none");
            if (p != null && !p.items.isEmpty()) q.append("&y=").append(p.items);
            if (p != null && p.fixed != null) q.append("&d=").append(p.fixed.isEmpty() ? "none" : p.fixed);
            if ("modfail".equals(outcome) || "crash".equals(outcome)) {
                String x = gameMissing(instance, text);
                if (!x.isEmpty()) q.append("&x=").append(x);
            }
            String kinds = "modfail".equals(outcome) ? failKinds(text) : null;
            if (kinds != null) q.append("&f=").append(kinds);
            if (("other".equals(kinds) || "crash".equals(outcome)) && (crash == null || "unknown".equals(crash.key))) {
                q.append("&n=").append(exitCode).append(ErrorSpot.query(reportText(crash), text));
            }
            send(launcher, q.toString());
        });
    }

    /** Звіт про збій, з якого аналізатор брав причину (до 1 МБ), або null. */
    private static String reportText(CrashAnalyzer.Diagnosis crash) {
        File f = crash == null ? null : crash.source;
        if (f == null || !f.isFile() || f.length() > 1024 * 1024 || !f.getName().startsWith("crash-")) return null;
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ чим скінчилась гра

    /** {@code modfail}, {@code menu} або null (у тексті немає ні того, ні іншого). Ознаки ті самі, що в пробному запуску. */
    static String outcome(String text, int exitCode) {
        boolean menu = false;
        boolean noSound = false;
        for (String line : text.split("\n")) {
            if (PreLaunchCheck.gameStuckLine(line)) return "modfail";
            if (menu) continue;
            if (PreLaunchCheck.gameMenuLine(line)) menu = true;
            String l = line.toLowerCase(Locale.ROOT);
            if (l.contains("openal") && (l.contains("fail") || l.contains("error") || l.contains("unable"))) noSound = true;
            if (noSound && l.contains("-atlas")) menu = true;
        }
        return menu ? "menu" : null;
    }

    /** logs/latest.log гри, якщо його писав саме цей запуск (до 8 МБ з початку), або null. */
    private static String latestLog(Instance instance, long startedAt) {
        try {
            File f = new File(new File(instance.getContentDir(), "logs"), "latest.log");
            if (!f.isFile() || f.lastModified() < startedAt) return null;
            byte[] buf = new byte[(int) Math.min(f.length(), 8L * 1024 * 1024)];
            try (InputStream in = new java.io.FileInputStream(f)) {
                int off = 0;
                while (off < buf.length) {
                    int r = in.read(buf, off, buf.length - off);
                    if (r < 0) break;
                    off += r;
                }
                return new String(buf, 0, off, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Fabric: «Mod 'Sodium Extra' (sodium-extra) 0.5.4 requires any version of ... (sodium), which is missing!». */
    private static final Pattern FABRIC_MISSING = Pattern.compile(
            "Mod '[^'\\n]+' \\(([a-z0-9_-]+)\\)[^\\n]*? requires [^\\n]*?\\(([a-z0-9_-]+)\\), which is missing");
    /** Forge 1.16 і NeoForge 1.20.5+: «Mod cruisemissiles requires geckolib 4.7 or above». */
    private static final Pattern FORGE_REQUIRES = Pattern.compile("Mod ([a-z0-9_-]+) (?:requires|only supports) ([a-z0-9_-]+) \\S+ or above");
    /** Forge 1.17-1.20: «Mod ID: 'geckolib', Requested by: 'cruisemissiles', Expected range: ..., Actual version: '[MISSING]'». */
    private static final Pattern FORGE_RANGE = Pattern.compile("Mod ID: '([a-z0-9_-]+)', Requested by: '([a-z0-9_-]+)'");

    /** Чого бракувало за словами самої гри: «мод.залежність» через «~», лише для впізнаних модів. */
    static String gameMissing(Instance instance, String text) {
        Map<String, Set<String>> pairs = new LinkedHashMap<String, Set<String>>();
        Matcher m = FABRIC_MISSING.matcher(text);
        while (m.find()) pair(pairs, m.group(1), m.group(2));
        m = FORGE_REQUIRES.matcher(text);
        while (m.find()) pair(pairs, m.group(1), m.group(2));
        m = FORGE_RANGE.matcher(text);
        while (m.find()) pair(pairs, m.group(2), m.group(1));
        pairs.keySet().removeIf(k -> k.equals("minecraft") || k.equals("forge") || k.equals("neoforge") || k.equals("fabricloader"));
        if (pairs.isEmpty()) return "";
        Map<String, File> jarOf = new LinkedHashMap<String, File>();
        for (InstanceMods.Mod mod : InstanceMods.list(instance)) {
            if (!mod.enabled) continue;
            for (String id : ModInfo.of(mod.file).provides) if (pairs.containsKey(id) && !jarOf.containsKey(id)) jarOf.put(id, mod.file);
        }
        Set<File> known = recognized(jarOf.values());
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, Set<String>> e : pairs.entrySet()) {
            if (out.size() == MAX_ITEMS) break;
            File jar = jarOf.get(e.getKey());
            if (jar == null || !known.contains(jar)) {
                out.add("M." + CUSTOM);
                continue;
            }
            StringBuilder s = new StringBuilder("M.").append(e.getKey());
            for (String d : e.getValue()) if (ID.matcher(d).matches()) s.append('.').append(d);
            out.add(s.toString());
        }
        return String.join("~", out);
    }

    /** Залежність, якої немає, словами Fabric, Forge 1.17-1.20 і NeoForge. */
    private static final Pattern F_MISSING = Pattern.compile("which is missing|Actual version: '\\[MISSING\\]'");
    /** Forge 1.16 і NeoForge: «Mod X requires Y 1.2 or above», далі «Currently, Y is not installed» чи «Currently, Y is 1.1». */
    private static final Pattern F_REQ = Pattern.compile("Mod [a-z0-9_-]+ requires ([a-z0-9_-]+) \\S+ or above(?!, and below)");
    /** Стоїть не та версія іншого мода (застара чи занова). */
    private static final Pattern F_VERSION = Pattern.compile("but only the wrong version is present: |Expected range: '[^'\\n]*', Actual version: '(?!\\[MISSING\\])"
            + "|requires [^\\n]{0,80} or above, and below|only supports [^\\n]{0,80} or (?:above|below)");
    /** Те саме, але про сам завантажувач чи гру чи Java. */
    private static final Pattern F_LOADER = Pattern.compile("of (?:mod )?'(?:Fabric Loader|Quilt Loader|Forge|NeoForge)' \\((?:fabricloader|quilt_loader|forge|neoforge)\\)"
            + "|Mod ID: '(?:forge|neoforge|fabricloader)', Requested by|Mod \\S+ requires (?:forge|neoforge|fabricloader) ");
    private static final Pattern F_GAME = Pattern.compile("of (?:mod )?'Minecraft' \\(minecraft\\)|Mod ID: 'minecraft', Requested by|Mod \\S+ requires minecraft ");
    private static final Pattern F_JAVA = Pattern.compile("of (?:mod )?'Java[^']*' \\(java\\)|Mod \\S+ requires java ");
    private static final Pattern F_INCOMPAT = Pattern.compile("is incompatible with|Mod '[^'\\n]+' is incompatible|breaks |conflicts with");
    private static final Pattern F_DUP = Pattern.compile("[Dd]uplicate mods?|Found \\d+ duplicate|Mod ID '[^'\\n]+' from mod files|provided by '[^'\\n]+' and '");

    /**
     * 13.12.2026 (статистика: 189 екранів помилок модів за тиждень, у яких гра не назвала мода, якого бракує, тож
     * причина лишалась невідомою): вид помилки модів словами з білого списку через «_», без назв, версій і шляхів:
     * {@code dep} бракує мода, {@code ver} не та версія іншого мода, {@code loader} завантажувач, {@code game} версія
     * гри, {@code java} Java, {@code incompat} несумісні, {@code dup} дублікат, {@code other} інше.
     */
    static String failKinds(String text) {
        String t = text == null ? "" : text;
        List<String> k = new ArrayList<String>();
        if (F_LOADER.matcher(t).find()) k.add("loader");
        if (F_GAME.matcher(t).find()) k.add("game");
        if (F_JAVA.matcher(t).find()) k.add("java");
        if (F_MISSING.matcher(t).find()) k.add("dep");
        boolean ver = countVersion(t);
        Matcher r = F_REQ.matcher(t);
        while (r.find()) {
            String dep = r.group(1);
            if (dep.equals("minecraft") || dep.equals("forge") || dep.equals("neoforge") || dep.equals("java")) continue;
            if (t.contains("Currently, " + dep + " is not installed") || !t.contains("Currently, " + dep + " is ")) k.add("dep");
            else ver = true;
        }
        if (ver) k.add("ver");
        if (F_INCOMPAT.matcher(t).find()) k.add("incompat");
        if (F_DUP.matcher(t).find()) k.add("dup");
        return k.isEmpty() ? "other" : String.join("_", new LinkedHashSet<String>(k));
    }

    /** Хибне «не та версія» лише через завантажувач: рахуємо рядки з версією, де мова не про завантажувач чи гру. */
    private static boolean countVersion(String t) {
        for (String line : t.split("\n")) {
            if (!F_VERSION.matcher(line).find()) continue;
            if (!F_LOADER.matcher(line).find() && !F_GAME.matcher(line).find() && !F_JAVA.matcher(line).find()) return true;
        }
        return false;
    }

    private static void pair(Map<String, Set<String>> pairs, String mod, String dep) {
        String a = mod.toLowerCase(Locale.ROOT), b = dep.toLowerCase(Locale.ROOT);
        if (!ID.matcher(a).matches() || a.equals(b)) return;
        if (b.equals("minecraft") || b.equals("forge") || b.equals("neoforge") || b.equals("fabricloader") || b.equals("java")) return;
        Set<String> s = pairs.get(a);
        if (s == null) pairs.put(a, s = new LinkedHashSet<String>());
        s.add(b);
    }

    // ------------------------------------------------------------------ знахідки

    /** Знахідки перевірки модів у вигляді для запиту. */
    static String items(List<PreLaunchCheck.Issue> issues, List<ModVersionFix.Problem> old) {
        List<File> jars = new ArrayList<File>();
        if (issues != null) {
            for (PreLaunchCheck.Issue is : issues) {
                if (!is.disable.isEmpty()) jars.add(is.disable.get(0).file);
                if (is.other != null) jars.add(is.other.file);
            }
        }
        if (old != null) for (ModVersionFix.Problem p : old) if (p.file != null) jars.add(p.file);
        Set<File> known = recognized(jars);
        List<String> out = new ArrayList<String>();
        if (issues != null) for (PreLaunchCheck.Issue is : issues) out.add(issue(is, known));
        if (old != null) {
            for (ModVersionFix.Problem p : old) {
                String dep = p.dep == null ? "" : p.dep.toLowerCase(Locale.ROOT);
                out.add("O." + (p.file != null && known.contains(p.file) && ID.matcher(dep).matches() ? dep : CUSTOM));
            }
        }
        return join(out);
    }

    private static String issue(PreLaunchCheck.Issue is, Set<File> known) {
        String k = is.kind == PreLaunchCheck.Kind.MISSING ? "M" : is.kind == PreLaunchCheck.Kind.WRONG_LOADER ? "L"
                : is.kind == PreLaunchCheck.Kind.WRONG_GAME ? "G" : is.kind == PreLaunchCheck.Kind.DUPLICATE ? "D"
                : is.kind == PreLaunchCheck.Kind.WRONG_DEP ? "V" : "I";
        File jar = is.disable.isEmpty() ? null : is.disable.get(0).file;
        String id = jar != null && known.contains(jar) ? idOf(jar) : null;
        if (id == null) return k + "." + CUSTOM;
        StringBuilder s = new StringBuilder(k).append('.').append(id);
        if (is.kind == PreLaunchCheck.Kind.MISSING && is.detail != null) {
            for (String d : is.detail.split(",\\s*")) {
                String x = d.trim().toLowerCase(Locale.ROOT);
                if (ID.matcher(x).matches()) s.append('.').append(x);
            }
        } else if ((is.kind == PreLaunchCheck.Kind.INCOMPATIBLE || is.kind == PreLaunchCheck.Kind.WRONG_DEP) && is.other != null) {
            String other = known.contains(is.other.file) ? idOf(is.other.file) : null;
            s.append('.').append(other != null ? other : CUSTOM);
        }
        return s.toString();
    }

    /** Звіт «Помічника»: моди як вище, решта знахідок словом. */
    static String helperItems(Collection<BuildDoctor.Finding> findings) {
        List<PreLaunchCheck.Issue> issues = new ArrayList<PreLaunchCheck.Issue>();
        List<ModVersionFix.Problem> old = new ArrayList<ModVersionFix.Problem>();
        List<String> other = new ArrayList<String>();
        for (BuildDoctor.Finding f : findings) {
            if (f.issue != null) {
                issues.add(f.issue);
                continue;
            }
            if (f.old != null) {
                old.add(f.old);
                continue;
            }
            String w = word(f.kind);
            if (w != null) other.add(w);
        }
        String mods = items(issues, old);
        String rest = join(other);
        return mods.isEmpty() ? rest : rest.isEmpty() ? mods : mods + "~" + rest;
    }

    private static String word(BuildDoctor.Kind k) {
        switch (k) {
            case LOADER_OLD: return "lo";
            case LOADER_CHANGED: return "la";
            case PACK_FILE: return "pf";
            case BROKEN_JAR: return "bj";
            case BLANK_CONFIG: return "bc";
            case OPTIONS: return "op";
            case JAVA: return "jv";
            case GAME_FILES: return "gf";
            case LAST_CRASH: return "lc";
            case OLD_CONFIGS: return "oc";
            case DISK: return "dk";
            case MEMORY: return "mm";
            case HIDDEN_LIB: return "hl"; // 28.12.2026
            default: return null; // MODS (вище, з модом), DEP_OLD (вище, з залежністю)
        }
    }

    /** Файли, які лаунчер упізнав на Modrinth чи CurseForge (кеш «Сайт мода», за потреби запит). Мережа: лише у фоні. */
    private static Set<File> recognized(Collection<File> jars) {
        Set<File> out = new java.util.HashSet<File>();
        List<File> list = new ArrayList<File>();
        for (File f : jars) if (f != null && f.isFile()) list.add(f);
        if (list.isEmpty()) return out;
        try {
            out.addAll(ModPages.resolve(list).keySet());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Helper statistics: mod lookup failed", e);
        }
        return out;
    }

    private static String idOf(File jar) {
        String id = ModInfo.of(jar).id;
        if (id == null) return null;
        id = id.trim().toLowerCase(Locale.ROOT);
        return ID.matcher(id).matches() ? id : null;
    }

    private static String join(List<String> items) {
        List<String> out = items.size() > MAX_ITEMS ? items.subList(0, MAX_ITEMS) : items;
        return String.join("~", out);
    }

    // ------------------------------------------------------------------ запит

    /** Модлоадер, версія гри і збірка (як у події запуску: лише назви наших збірок і типи, не назви гравця). */
    private static String scope(Instance instance) {
        String loader = PreLaunchCheck.loader(instance);
        String game = ModrinthBrowse.gameVersionOf(instance);
        return "&l=" + (loader != null ? safe(loader) : "none") + "&g=" + (game != null ? safe(game) : "none")
                + "&p=" + LaunchStats.packOf(instance);
    }

    private static String safe(String s) {
        if (s == null) return "none";
        String x = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "");
        return x.isEmpty() ? "none" : x.length() > 40 ? x.substring(0, 40) : x;
    }

    private static Launcher launcher() {
        return com.gummer.launcher.curseforge.CurseBrowse.shared();
    }

    private static void send(Launcher launcher, String query) {
        URL url = launcher != null ? LaunchStats.eventUrl(launcher, query) : null;
        // у журнал лаунчера і тоді, коли статистику вимкнено: видно, що пішло б (перевірка, підтримка)
        log.info("Helper statistics" + (url == null ? " (not sent)" : "") + ": " + query);
        if (url != null) LaunchStats.send(url);
    }

    private static void background(Runnable r) {
        try {
            Thread t = new Thread(() -> {
                try {
                    r.run();
                } catch (Throwable e) {
                    log.log(Level.FINE, "Helper statistics failed", e);
                }
            }, "helper-stats");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {
            log.log(Level.FINE, "Helper statistics are unavailable", t);
        }
    }
}
