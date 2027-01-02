/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.crash.CrashAnalyzer;
import com.gummer.launcher.crash.ConfigRepair;
import com.gummer.launcher.crash.DiskCheck;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 01.12.2026 (власник: «кнопка "виправити збірку"... в кінці розказав гравцю, що доробити далі»; назва «Помічник», дія
 * всередині «Лагодити збірку»; «давай спробуємо зараз»). Помічник збірки: одним проходом збирає все, що лаунчер уже вміє
 * знаходити ({@link #scan}), і лагодить знайдене в сталому порядку ({@link #fix}), перед цим зробивши знімок
 * ({@link Snapshot}), який повертає збірку як було.
 *
 * <p>Лише свої збірки гравця (Vanilla, завантажувачі, .mrpack, копії); збірки GummerCraft і StalDayZ ні (там
 * «Перевстановити модпак»). Помічник вильотів ({@code CrashDialog}) працює як і раніше: він коротший і точковий.</p>
 *
 * <p>Що робиться лише коли помічник вирішив, що треба (рішення власника 01.12): перевстановлення Java гри (у теці Java
 * немає java), скидання {@code options.txt} (файл порожній чи забитий нулями). Світи ({@code saves/}) не чіпаються.</p>
 */
public final class BuildDoctor {

    private static final Logger log = Logger.getLogger(BuildDoctor.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Відмітка останнього вильоту в теці гри: пише лаунчер після вильоту, прибирає після гри без помилки. */
    public static final String LAST_CRASH = ".gummer/last-crash.json";

    public enum Kind {
        /** Проблема з модами з перевірки перед запуском ({@link PreLaunchCheck}). */
        MODS,
        /** Моду потрібна новіша версія іншого мода ({@link ModVersionFix}). */
        DEP_OLD,
        /** 25.12.2026 (тікет #675): мод ховає MixinExtras від інших модів ({@link HiddenMixinExtras}). */
        HIDDEN_LIB,
        /** Модам потрібен новіший завантажувач ({@link LoaderVersion}). */
        LOADER_OLD,
        /**
         * 13.12.2026: у збірці модпака стоїть інша версія завантажувача, ніж задумав автор ({@link LoaderChoice}); з
         * вильотом після цього лагодиться поверненням версії автора, без вильоту лише попередження.
         */
        LOADER_CHANGED,
        /** Файл модпака Modrinth пошкоджений (sha1 не збігається з {@code mrpack-files.json}). */
        PACK_FILE,
        /** 13.12.2026: увімкнений jar мода не відкривається як архів (порожній, обрізаний, забитий нулями). */
        BROKEN_JAR,
        /** Порожні конфіги модів ({@link ConfigRepair}). */
        BLANK_CONFIG,
        /** {@code options.txt} порожній чи забитий нулями: скинути до початкових. */
        OPTIONS,
        /** У теці Java гри немає java: перевстановити. */
        JAVA,
        /** 01.12.2026: збірка позначена встановленою, а файлів самої гри (опис версії, індекс ресурсів) немає. */
        GAME_FILES,
        /** 16.12.2026 (тікет #453): мод «Vanilla (Rust)» без потрібного йому мода, гра з ним не запуститься. */
        HORIZON_NEEDS,
        /** 16.12.2026: моди «Vanilla (Rust)», які встановлена версія Horizon не завантажить (лише показати). */
        HORIZON_OLD,
        /** 24.12.2026 (тікет #622): Windows блокує програми Horizon (лише показати, лаунчер цього не змінить). */
        HORIZON_BLOCKED,
        /** Останній запуск закінчився вильотом (розбір вильоту, кнопка відкрити помічника вильотів). */
        LAST_CRASH,
        /** 01.12.2026: конфіги, схоже, від модів, яких у збірці вже немає (лише показати, не прибирати). */
        OLD_CONFIGS,
        /** Мало місця на диску збірки. */
        DISK,
        /** Пам'ять гри: забагато чи замало. */
        MEMORY
    }

    /** Одна знахідка: текст для гравця, чи лагодить її сама «Лагодити збірку», чи це лише попередження. */
    public static final class Finding {
        public final Kind kind;
        public final String text;
        public final boolean fixable;
        public final boolean warning;
        /** Проблема з модами, з якої зроблено знахідку ({@link Kind#MODS}), або null. */
        public PreLaunchCheck.Issue issue;
        /** 28.12.2026: застара залежність, з якої зроблено знахідку ({@link Kind#DEP_OLD}), або null. */
        public ModVersionFix.Problem old;

        Finding(Kind kind, String text, boolean fixable, boolean warning) {
            this.kind = kind;
            this.text = text;
            this.fixable = fixable;
            this.warning = warning;
        }

        /**
         * 28.12.2026: та сама проблема в новому скані. Текст міг змінитись (бракувало двох модів, лишився один), тому моди
         * порівнюються за видом проблеми і назвою мода, застарі залежності за назвою, решта за видом.
         */
        boolean sameAs(Finding o) {
            if (kind != o.kind) return false;
            if (issue != null && o.issue != null) return issue.kind == o.issue.kind && issue.mod.equals(o.issue.mod);
            if (old != null && o.old != null) return old.by.equals(o.old.by) && old.dep.equals(o.old.dep);
            return kind != Kind.HIDDEN_LIB && kind != Kind.BROKEN_JAR && kind != Kind.PACK_FILE || text.equals(o.text);
        }

        /** 01.12.2026: несумісна пара, з якої гравець сам вибирає, що лишити. */
        public boolean isChoice() {
            return issue != null && issue.kind == PreLaunchCheck.Kind.INCOMPATIBLE && issue.other != null
                    && !issue.disable.isEmpty();
        }

        @Override
        public String toString() {
            return kind + (warning ? " (warning)" : fixable ? "" : " (manual)") + ": " + text;
        }
    }

    /** Звіт скану. */
    public static final class Report {
        public final List<Finding> findings = new ArrayList<Finding>();
        /** Розбір останнього вильоту, якщо він був і після нього гра ще не закривалась нормально. */
        public CrashAnalyzer.Diagnosis crash;
        /** Модам бракує місця: вільно на диску збірки, байти (-1 невідомо). */
        public long freeBytes = -1;
        /** Знахідки з модами (для ланцюжка виправлень). */
        List<PreLaunchCheck.Issue> issues = Collections.emptyList();
        List<ModVersionFix.Problem> depOld = Collections.emptyList();
        String loaderNeed;
        /** 13.12.2026 (тікет #405): версія завантажувача не під гру збірки, поставити рекомендовану. */
        boolean loaderWrong;
        /** 13.12.2026: повернути версію завантажувача автора модпака (була зміна, і після неї виліт), або null. */
        String loaderAuthor;
        List<String> badPackFiles = Collections.emptyList();
        /** 26.12.2026 (тікети #696, #699): файли з CurseForge, без яких модпак зупиняє гру. */
        List<com.gummer.launcher.modrinth.PackExtras.Want> packExtras = Collections.emptyList();
        List<InstanceMods.Mod> brokenJars = Collections.emptyList();
        /** 27.12.2026 (тікет #717): замість мода встановлено файл з його кодом ({@link SourcesJar}). */
        List<InstanceMods.Mod> sourcesJars = Collections.emptyList();
        boolean javaBroken;
        boolean gameFiles;
        boolean optionsBroken;
        boolean blankConfigs;
        /** 16.12.2026: «Vanilla (Rust)»: моди без потрібного (id -> назва потрібного), версія Horizon і скільки модів. */
        java.util.Map<String, String> horizonBlocked = Collections.emptyMap();
        String horizon;
        int horizonMods;

        /** 02.12.2026: застарі залежності зі скану (для {@link com.gummer.launcher.stats.HelperStats}). */
        public List<ModVersionFix.Problem> oldDeps() {
            return depOld;
        }

        public int problems() {
            int n = 0;
            for (Finding f : findings) if (!f.warning) n++;
            return n;
        }

        public int warnings() {
            return findings.size() - problems();
        }

        public boolean fixable() {
            for (Finding f : findings) if (f.fixable) return true;
            return false;
        }
    }

    /** Результат «Лагодити збірку». */
    public static final class Result {
        /** Що зроблено, для гравця. */
        public final List<String> done = new ArrayList<String>();
        /** Що не вийшло і лишилось гравцю. */
        public final List<String> failed = new ArrayList<String>();
        /** Новий скан після виправлень. */
        public Report after;
        /** Збірку треба доставити (новий завантажувач чи Java ставляться встановленням). */
        public boolean needsInstall;
        /** Знімок до виправлень (для «Повернути як було»), або null. */
        public File snapshot;
        /** 13.12.2026 (тікет #399): моди, яких не знайшлось ні на Modrinth, ні на CurseForge (для кнопки пошуку на сайті). */
        public final List<String> notFound = new ArrayList<String>();
        /**
         * 28.12.2026: знахідки, яких після лагодження вже немає ({@link com.gummer.launcher.stats.HelperStats}). Без
         * попереджень і без «минулого разу гра вилетіла»: ту відмітку лагодження прибирає, а не виправляє.
         */
        public final List<Finding> fixed = new ArrayList<Finding>();
    }

    private BuildDoctor() {
    }

    /** Чи є помічник для цієї збірки: встановлена своя збірка гравця, не модпак GummerCraft чи StalDayZ. */
    public static boolean supported(Instance instance) {
        // 17.12.2026 (тест 1.46: після зміни версії «Помічник» зникав): копія і збірка після зміни версії до першого
        // запуску пишуться «не встановленими», а моди в них уже на місці
        if (instance == null || !instance.isLocal() || !(instance.isInstalled() || InstanceCopies.awaitsFirstLaunch(instance))) return false;
        if (!(instance.isBuiltIn() || instance.isCopy())) return false;
        return !InstanceMods.packModsLocked(instance);
    }

    // ------------------------------------------------------------------ скан

    private static final ObjectMapper GAME_MAPPER = com.gummer.launcher.util.Json.newMapper();

    /** id модів, які помічник бачив у збірці (увімкнені і вимкнені): з них видно, які моди прибрали. */
    static final String SEEN = ".gummer/seen-mods.json";
    /** Спільні конфіги завантажувачів і гри: не від модів, ніколи не показуються як зайві. */
    private static final java.util.Set<String> NEVER_OLD = new java.util.HashSet<String>(java.util.Arrays.asList(
            "fml", "forge-client", "forge-common", "forge-server", "neoforge-client", "neoforge-common", "neoforge-server",
            "fabric", "fabric_loader_dependencies", "quilt", "quilt-loader", "options", "minecraft"));

    /** Усі id модів збірки зараз (увімкнені і вимкнені, з вкладеними і «provides»). */
    static java.util.Set<String> modIds(Instance instance) {
        java.util.Set<String> ids = new java.util.TreeSet<String>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            ModInfo mi = ModInfo.of(m.file);
            ids.addAll(mi.provides);
            if (mi.id != null) ids.add(mi.id.toLowerCase(Locale.ROOT));
        }
        for (File f : InstanceMods.versionMods(instance)) { // 23.12.2026 (тікет #594): bspkrsCore у mods/1.7.10
            ModInfo mi = ModInfo.of(f);
            ids.addAll(mi.provides);
            if (mi.id != null) ids.add(mi.id.toLowerCase(Locale.ROOT));
        }
        return ids;
    }

    /**
     * Запам'ятати id модів збірки (файл {@link #SEEN}) і повернути ті, що були раніше, а зараз їх немає. Перший виклик
     * нічого не повертає: історії ще немає, тож старі конфіги, які лежали до цієї версії лаунчера, помічник не вгадує.
     */
    static java.util.Set<String> removedIds(Instance instance) {
        java.util.Set<String> now = modIds(instance);
        File f = new File(instance.getContentDir(), SEEN);
        java.util.Set<String> seen = new java.util.TreeSet<String>();
        try {
            if (f.isFile()) for (JsonNode n : MAPPER.readTree(f)) seen.add(n.asText());
        } catch (IOException e) {
            log.log(Level.FINE, "Helper: " + SEEN + " unreadable", e);
        }
        java.util.Set<String> all = new java.util.TreeSet<String>(seen);
        all.addAll(now);
        if (!all.equals(seen)) {
            try {
                f.getParentFile().mkdirs();
                MAPPER.writeValue(f, all);
            } catch (IOException e) {
                log.log(Level.FINE, "Helper: " + SEEN + " not written", e);
            }
        }
        seen.removeAll(now);
        return seen;
    }

    /**
     * 01.12.2026: конфіги в {@code config/} (верхній рівень), чия назва без розширення дорівнює id прибраного мода або
     * починається з нього і «-», «_», «.» (jei-client.toml), і не підходить так само жодному моду, що є зараз. Лише
     * показати: файли помічник не чіпає.
     */
    static List<String> oldConfigs(Instance instance) {
        java.util.Set<String> removed = removedIds(instance);
        List<String> out = new ArrayList<String>();
        File dir = new File(instance.getContentDir(), "config");
        String[] names = dir.list();
        if (removed.isEmpty() || names == null) return out;
        java.util.Set<String> now = modIds(instance);
        // 28.12.2026: прибраний мод потрібен тому, що є (Sodium Extra без Sodium): «Помічник» його поверне, тож і
        // конфіги його не зайві
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (m.enabled) for (String dep : ModInfo.of(m.file).depends) if (removed.contains(dep)) now.add(dep);
        }
        for (String name : names) {
            String base = name.toLowerCase(Locale.ROOT);
            int dot = base.lastIndexOf('.');
            if (dot > 0 && new File(dir, name).isFile()) base = base.substring(0, dot);
            if (NEVER_OLD.contains(base) || base.startsWith(".")) continue;
            if (matchesAny(base, now)) continue;
            // 01.12.2026 (власник: «конфіги xaero помічник не посварив»): Xaero кладе «xaero/», «xaerohud.txt»,
            // «xaeropatreon.txt», а id модів «xaerominimap», «xaeroworldmap». Тож ще «родина»: спільний початок назви
            // з id прибраного мода від 5 літер, і жодного такого серед модів, що є (поки стоїть хоч один мод Xaero,
            // їх спільні конфіги не показуються). Лише показ, тож зайвий збіг нічого не зламає
            if (matchesAny(base, removed) || family(base, removed) && !family(base, now)) out.add("config/" + name);
        }
        Collections.sort(out);
        return out;
    }

    /** Спільний початок назви конфігу і якогось id не коротший за 5 літер (xaerohud і xaerominimap: «xaero»). */
    private static boolean family(String base, java.util.Set<String> ids) {
        for (String id : ids) {
            int n = 0, max = Math.min(base.length(), id.length());
            while (n < max && base.charAt(n) == id.charAt(n)) n++;
            if (n >= 5) return true;
        }
        return false;
    }

    private static boolean matchesAny(String base, java.util.Set<String> ids) {
        for (String id : ids) {
            if (id.length() < 3) continue; // короткі id («ae», «mc») зачепили б чужі назви
            if (base.equals(id) || base.startsWith(id + "-") || base.startsWith(id + "_") || base.startsWith(id + ".")) return true;
        }
        return false;
    }

    /**
     * 01.12.2026 (власник: після лагодження «Запуск» дав «відсутній індекс ресурсів», а встановлювати довелось самому
     * кнопкою «Встановити без запуску»): чи бракує файлів самої гри у збірці, позначеній встановленою. Ті самі файли
     * читає {@code Runner} перед стартом гри; без них він лише знімав позначку і показував помилку. Без мережі.
     */
    public static boolean gameFilesMissing(Launcher launcher, Instance instance) {
        if (launcher == null || instance == null || !instance.isInstalled() || !instance.isLocal()) return false;
        try {
            File v = instance.getVersionPath();
            if (!v.isFile()) return true;
            // 26.12.2026 (тікет #683): після перенесення на інший диск у Java бракувало lib/modules, гра не стартувала
            File jvm = javaDir(launcher, instance);
            if (com.gummer.launcher.util.BundledJava.incomplete(jvm)) {
                log.info("Java at " + jvm + " has no class library, downloading the missing files before the launch");
                return true;
            }
            com.skcraft.launcher.model.minecraft.VersionManifest vm =
                    GAME_MAPPER.readValue(v, com.skcraft.launcher.model.minecraft.VersionManifest.class);
            return !launcher.getAssets().getIndexPath(vm).isFile();
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Game files check of " + instance.getName() + " failed", e);
            return true;
        }
    }

    /** Скан без мережі. Не з потоку інтерфейсу (читає jar модів, розбирає виліт). */
    public static Report scan(Launcher launcher, Instance instance) {
        long t0 = System.nanoTime();
        Report r = new Report();
        if (!supported(instance)) return r;
        File content = instance.getContentDir();
        // 1. моди: дублікати, не той завантажувач чи гра, несумісні пари, бракує мода
        try {
            r.issues = PreLaunchCheck.find(instance);
            for (PreLaunchCheck.Issue is : r.issues) {
                Finding f = new Finding(Kind.MODS, issueText(is), true, false);
                f.issue = is;
                r.findings.add(f);
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: mod check failed", e);
        }
        // 1а. 16.12.2026 (тікет #453, гаммер: «чому помічник тут не підказує?»): моди «Vanilla (Rust)» свої, не jar
        if (instance.isHorizon() && launcher != null) {
            try {
                horizon(launcher, instance, r);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Helper: Horizon mod check failed", e);
            }
        }
        // 2. моду потрібна новіша версія іншого мода
        try {
            r.depOld = ModVersionFix.find(instance);
            for (ModVersionFix.Problem p : r.depOld) {
                Finding f = new Finding(Kind.DEP_OLD, tr("helper.find.depOld", p.by, p.dep, p.need, p.have), true, false);
                f.old = p;
                r.findings.add(f);
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: dependency version check failed", e);
        }
        // 2a. мод ховає MixinExtras від інших модів
        try {
            HiddenMixinExtras.Found hid = HiddenMixinExtras.find(instance);
            if (hid != null) for (File h : hid.hiders) {
                r.findings.add(new Finding(Kind.HIDDEN_LIB, tr("helper.find.hiddenLib", HiddenMixinExtras.nameOf(h), hid.wantsName), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: MixinExtras check failed", e);
        }
        // 2б. 26.12.2026 (тікет #701): e4mc і Krypton разом не впускають у власний світ
        try {
            LoginClash.Found login = LoginClash.find(instance);
            if (login != null) {
                r.findings.add(new Finding(Kind.HIDDEN_LIB, tr("helper.find.loginClash", LoginClash.nameOf(login.e4mc), LoginClash.nameOf(login.krypton)), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: login check failed", e);
        }
        // 2б1. 28.12.2026: мод, через який минулого разу не зайшов друг
        try {
            InstanceMods.Mod join = JoinClash.find(instance);
            if (join != null) r.findings.add(new Finding(Kind.HIDDEN_LIB, tr("helper.find.joinClash", JoinClash.nameOf(join)), true, false));
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: friend join check failed", e);
        }
        // 2в. 26.12.2026 (тікети #696, #699): файли, без яких модпак зупиняє гру
        try {
            r.packExtras = com.gummer.launcher.modrinth.PackExtras.missing(instance);
            if (!r.packExtras.isEmpty()) {
                List<String> n = new ArrayList<String>();
                for (com.gummer.launcher.modrinth.PackExtras.Want w : r.packExtras) n.add(w.name);
                r.findings.add(new Finding(Kind.PACK_FILE, tr("helper.find.packExtras", n.size(), names(n)), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: required files check failed", e);
        }
        // 3. завантажувач застарий для модів
        try {
            LoaderVersion lv = LoaderVersion.of(instance);
            if (lv != null && !lv.forGame(lv.version)) {
                // 13.12.2026 (тікет #405): у збірці вже NeoForge іншої гри (Помічник до 1.45 ставив 26.3 у збірку 1.21.1)
                r.loaderWrong = true;
                r.findings.add(new Finding(Kind.LOADER_OLD, tr("helper.find.loaderWrong", lv.title(), lv.version, lv.game), true, false));
            } else if (lv != null) {
                String need = null, who = null;
                for (InstanceMods.Mod m : InstanceMods.list(instance)) {
                    if (!m.enabled) continue;
                    ModInfo mi = ModInfo.of(m.file);
                    String n = lv.needOf(mi, m.file.getParentFile());
                    // мод іншої гри (його показує перевірка модів вище) вимагає модлоадер іншої гри: не наша вимога
                    if (n == null || lv.satisfies(n) || !lv.forGame(n)) continue;
                    if (need == null || ModVersionFix.compare(n, need) > 0) {
                        need = n;
                        who = mi.name;
                    }
                }
                if (need != null) {
                    r.loaderNeed = need;
                    r.findings.add(new Finding(Kind.LOADER_OLD, tr("helper.find.loaderOld", lv.title(), lv.version, need, who), true, false));
                }
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: loader check failed", e);
        }
        // 4. пошкоджені файли модпака Modrinth
        try {
            r.badPackFiles = badPackFiles(instance);
            if (!r.badPackFiles.isEmpty()) {
                r.findings.add(new Finding(Kind.PACK_FILE, tr("helper.find.packFiles", r.badPackFiles.size(), names(r.badPackFiles)), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: pack file check failed", e);
        }
        // 4a. битий jar мода, не з модпака Modrinth (ті вище, за sha1)
        try {
            r.brokenJars = brokenJars(instance, r.badPackFiles);
            if (!r.brokenJars.isEmpty()) {
                List<String> n = new ArrayList<String>();
                for (InstanceMods.Mod m : r.brokenJars) n.add(m.name);
                r.findings.add(new Finding(Kind.BROKEN_JAR, tr("helper.find.brokenJar", n.size(), names(n)), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: broken jar check failed", e);
        }
        try {
            r.sourcesJars = SourcesJar.find(instance);
            if (!r.sourcesJars.isEmpty()) {
                List<String> n = new ArrayList<String>();
                for (InstanceMods.Mod m : r.sourcesJars) n.add(m.name);
                r.findings.add(new Finding(Kind.BROKEN_JAR, tr("helper.find.sourcesJar", names(n)), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: sources jar check failed", e);
        }
        // 5. порожні конфіги модів
        try {
            List<String> blank = ConfigRepair.find(instance);
            r.blankConfigs = !blank.isEmpty();
            if (!blank.isEmpty()) r.findings.add(new Finding(Kind.BLANK_CONFIG, tr("helper.find.blankConfig", blank.size(), names(blank)), true, false));
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: config check failed", e);
        }
        // 5a. файли самої гри: опис версії чи індекс ресурсів зникли (тека assets почищена, збірку перенесено)
        if (gameFilesMissing(launcher, instance)) {
            r.gameFiles = true;
            r.findings.add(new Finding(Kind.GAME_FILES, tr("helper.find.gameFiles"), true, false));
        }
        // 5b. конфіги прибраних модів: лише показати (власник 01.12: «лише показувати», бо користь від прибирання мала,
        // а назву конфігу автор мода може дати будь-яку)
        try {
            List<String> old = oldConfigs(instance);
            if (!old.isEmpty()) r.findings.add(new Finding(Kind.OLD_CONFIGS, tr("helper.find.oldConfigs", old.size(), names(old)), false, true));
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: old configs check failed", e);
        }
        // 6. options.txt зіпсований (порожній чи нулі): лише тоді скидається
        r.optionsBroken = blankFile(new File(content, "options.txt"));
        if (r.optionsBroken) r.findings.add(new Finding(Kind.OPTIONS, tr("helper.find.options"), true, false));
        // 7. Java гри без java: лише тоді перевстановлюється
        try {
            File jvm = javaDir(launcher, instance);
            if (jvm != null && jvm.isDirectory() && !com.gummer.launcher.util.BundledJava.usable(jvm)) {
                r.javaBroken = true;
                r.findings.add(new Finding(Kind.JAVA, tr("helper.find.java", instance.getJavaRuntime()), true, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: Java check failed", e);
        }
        // 8. останній виліт
        try {
            r.crash = lastCrash(instance);
            if (r.crash != null) {
                // 04.12.2026 (тікет #230): «мод під новішу Java» помічник лагодить сам (Instance#javaAtLeast)
                boolean java = newerJava(r.crash) > 0;
                r.findings.add(new Finding(Kind.LAST_CRASH, java
                        ? tr("helper.find.crashJava", r.crash.modName != null ? r.crash.modName : "?", newerJava(r.crash))
                        : tr("helper.find.crash", com.gummer.launcher.crash.CrashDialog.titleOf(r.crash)), java, false));
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: last crash analysis failed", e);
        }
        // 8а. версію завантажувача модпака змінено (13.12.2026, LoaderChoice): виліт після зміни - повернути версію автора
        try {
            // 28.12.2026: версія автора застара для теперішніх модів: не повертати її і не радити повертати
            if (LoaderChoice.changedFromAuthor(instance) && LoaderChoice.authorFits(instance)) {
                LoaderVersion lv = LoaderVersion.of(instance);
                String author = LoaderChoice.author(instance);
                if (r.crash != null) {
                    r.loaderAuthor = author;
                    r.findings.add(new Finding(Kind.LOADER_CHANGED, tr("helper.find.loaderChangedCrash", lv.title(), author, lv.version), true, false));
                } else {
                    r.findings.add(new Finding(Kind.LOADER_CHANGED, tr("helper.find.loaderChanged", lv.title(), author, lv.version), false, true));
                }
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: author loader check failed", e);
        }
        // 9. місце на диску
        r.freeBytes = DiskCheck.free(content);
        if (r.freeBytes >= 0 && r.freeBytes < DiskCheck.LOW) {
            r.findings.add(new Finding(Kind.DISK, tr("helper.find.diskLow", DiskCheck.human(r.freeBytes), DiskCheck.drive(content)), false, false));
        } else if (r.freeBytes >= 0 && r.freeBytes < DiskCheck.TIGHT) {
            r.findings.add(new Finding(Kind.DISK, tr("helper.find.diskTight", DiskCheck.human(r.freeBytes), DiskCheck.drive(content)), false, true));
        }
        // 10. пам'ять: забагато (більше половини ПК) чи менше, ніж радимо для цих модів. 19.12.2026 (тікет #505): не для
        // «Vanilla (Rust)»: вона не на Java, і виділеної пам'яті в неї немає
        try {
            if (launcher != null && !instance.isHorizon()) {
                int[] eff = MemoryAdvice.effective(launcher.getConfig(), instance);
                int max = eff[0];
                long total = MemoryAdvice.totalMb();
                if (MemoryAdvice.tooMuch(max)) {
                    r.findings.add(new Finding(Kind.MEMORY, tr("helper.find.memoryTooMuch", MemoryAdvice.gb(max), MemoryAdvice.gb(total)), false, true));
                } else if (!instance.isVanillaLike()) {
                    int mods = MemoryAdvice.modCount(instance);
                    int want = MemoryAdvice.forMods(mods);
                    if (max < want) {
                        int half = MemoryAdvice.halfOfPc();
                        if (half > 0 && half < want && MemoryAdvice.nearMost(max)) {
                            // 19.12.2026 (тікет #501): грі вже дано майже половину пам'яті ПК, більше ПК не дасть, і
                            // попередження лише лякало гравця та йшло в тікет
                        } else if (half > 0 && half < want) {
                            r.findings.add(new Finding(Kind.MEMORY, tr("helper.find.memoryPc", MemoryAdvice.gb(total), mods, MemoryAdvice.gb(MemoryAdvice.most())), false, true));
                        } else {
                            r.findings.add(new Finding(Kind.MEMORY, tr("helper.find.memoryLow", MemoryAdvice.gb(max), mods, MemoryAdvice.gb(want)), false, true));
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: memory check failed", e);
        }
        log.info("Helper scan of " + instance.getName() + ": " + r.problems() + " problem(s), " + r.warnings() + " warning(s) in "
                + (System.nanoTime() - t0) / 1000000 + " ms" + (r.findings.isEmpty() ? "" : " " + r.findings));
        Badges.touched(instance); // значок не суперечить тому, що помічник щойно показав
        return r;
    }

    /** Моди «Vanilla (Rust)»: кому бракує іншого мода і кого не завантажить встановлена версія Horizon. */
    private static void horizon(Launcher launcher, Instance instance, Report r) {
        File base = launcher.getBaseDir(), game = instance.getContentDir();
        java.util.Map<String, JsonNode> have = com.gummer.launcher.horizon.HorizonMods.installed(game);
        r.horizon = com.gummer.launcher.horizon.HorizonCompat.version(base);
        r.horizonMods = have.size();
        com.gummer.launcher.horizon.Horizon.BlockMark mark = com.gummer.launcher.horizon.Horizon.BlockMark.read(base);
        if (mark != null) r.findings.add(new Finding(Kind.HORIZON_BLOCKED, mark.text(r.horizon), false, !mark.game));
        r.horizonBlocked = com.gummer.launcher.horizon.HorizonMods.blocked(base, game, com.gummer.launcher.horizon.Horizon.minecraft(launcher));
        for (java.util.Map.Entry<String, String> e : r.horizonBlocked.entrySet()) {
            r.findings.add(new Finding(Kind.HORIZON_NEEDS, tr("helper.find.horizonNeeds", have.get(e.getKey()).path("name").asText(e.getKey()), e.getValue()), true, false));
        }
        List<String> old = new ArrayList<String>(), lost = new ArrayList<String>();
        for (java.util.Map.Entry<String, com.gummer.launcher.horizon.HorizonCompat.Verdict> e
                : com.gummer.launcher.horizon.HorizonCompat.problems(base, game).entrySet()) {
            if (e.getValue().works != com.gummer.launcher.horizon.HorizonCompat.Works.NO) continue;
            JsonNode rec = have.get(e.getKey());
            (com.gummer.launcher.horizon.HorizonCompat.workedBefore(game, e.getKey(), rec) ? lost : old).add(rec.path("name").asText(e.getKey()));
        }
        if (!lost.isEmpty()) r.findings.add(new Finding(Kind.HORIZON_OLD, tr("helper.find.horizonLost", String.join(", ", lost), r.horizon), false, true));
        if (!old.isEmpty()) r.findings.add(new Finding(Kind.HORIZON_OLD, tr("helper.find.horizonOld", String.join(", ", old), r.horizon), false, true));
    }

    /** «Лагодити»: потрібного мода не встановити, тож мод, який не дає грі запуститись, іде в кошик. */
    private static void fixHorizon(Instance instance, Report before, Result res) {
        File game = instance.getContentDir();
        java.util.Map<String, JsonNode> have = com.gummer.launcher.horizon.HorizonMods.installed(game);
        for (java.util.Map.Entry<String, String> e : before.horizonBlocked.entrySet()) {
            JsonNode rec = have.get(e.getKey());
            if (rec == null) continue;
            String name = rec.path("name").asText(e.getKey());
            try {
                com.gummer.launcher.horizon.HorizonMods.remove(game, e.getKey());
                res.done.add(tr("helper.done.horizonNeeds", name, e.getValue()));
            } catch (IOException ex) {
                res.failed.add(tr("hmods.removeFailed", name, ex.getLocalizedMessage()));
            }
        }
    }

    /** Текст проблеми з модами тими самими словами, що й перевірка перед запуском. */
    static String issueText(PreLaunchCheck.Issue is) {
        String key = is.kind == PreLaunchCheck.Kind.DUPLICATE ? "prelaunch.duplicate"
                : is.kind == PreLaunchCheck.Kind.WRONG_LOADER ? "prelaunch.wrongLoader"
                : is.kind == PreLaunchCheck.Kind.WRONG_GAME ? "prelaunch.wrongGame"
                : is.kind == PreLaunchCheck.Kind.INCOMPATIBLE ? "helper.find.incompatible"
                : is.kind == PreLaunchCheck.Kind.WRONG_DEP ? "helper.find.wrongDep"
                // 09.12.2026 (тікети #321, #322): потрібний мод є, але вимкнений
                : !is.enable.isEmpty() ? "prelaunch.missingDisabled" : "prelaunch.missing";
        return tr(key, is.mod, is.detail, is.extra);
    }

    private static String names(List<String> paths) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String p : paths) {
            if (n++ == 3) {
                sb.append(", ...");
                break;
            }
            sb.append(n > 1 ? ", " : "").append(p.substring(p.lastIndexOf('/') + 1));
        }
        return sb.toString();
    }

    /** Порожній чи забитий нулями файл (так лишається після повного диска чи вимкнення світла). */
    static boolean blankFile(File f) {
        if (!f.isFile()) return false;
        if (f.length() == 0) return true;
        if (f.length() > 4 * 1024 * 1024) return false;
        try {
            byte[] b = Files.readAllBytes(f.toPath());
            for (byte x : b) if (x != 0 && x != ' ' && x != '\n' && x != '\r' && x != '\t') return false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Тека Java цієї збірки (спільна тека runtime лаунчера), або null. */
    static File javaDir(Launcher launcher, Instance instance) {
        if (launcher == null || instance.getJavaRuntime() == null || instance.getJavaRuntime().trim().isEmpty()) return null;
        try {
            return com.gummer.launcher.util.BundledJava.getJavaDir(launcher, instance.getJavaRuntime());
        } catch (Exception e) {
            return null;
        }
    }

    /** 11.12.2026: файли, які гравець сам видалив у «Моди збірки» ({@code .gummer/removed-mods.txt}, шлях від теки гри). */
    public static final String REMOVED = ".gummer/removed-mods.txt";

    static java.util.Set<String> removedByPlayer(Instance instance) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        File f = new File(instance.getContentDir(), REMOVED);
        if (!f.isFile()) return out;
        try {
            for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) if (!l.trim().isEmpty()) out.add(l.trim().toLowerCase(Locale.ROOT));
        } catch (IOException e) {
            log.info("Helper: " + REMOVED + " unreadable: " + e);
        }
        return out;
    }

    /** Записати, що гравець сам видалив файл ({@code path} від теки гри, «mods/x.jar»). */
    public static void rememberRemoved(Instance instance, String path) {
        File f = new File(instance.getContentDir(), REMOVED);
        try {
            f.getParentFile().mkdirs();
            Files.write(f.toPath(), (path + "\n").getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.info("Helper: could not note a removed file: " + e);
        }
    }

    /**
     * 11.12.2026: у теці {@code want} уже є файл того самого мода іншої версії (назва до першого «-1», «_1», «+1»
     * збігається, без регістру і «.disabled»): «primal-1.1.5+1.20.1.jar» і «primal-1.1.6+1.20.1.jar.disabled».
     */
    static boolean sameModThere(File want) {
        File dir = want.getParentFile();
        String stem = stem(want.getName());
        File[] list = dir != null ? dir.listFiles() : null;
        if (list == null || stem.isEmpty()) return false;
        for (File f : list) if (f.isFile() && stem.equals(stem(f.getName()))) return true;
        return false;
    }

    static String stem(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(InstanceMods.DISABLED)) n = n.substring(0, n.length() - InstanceMods.DISABLED.length());
        n = n.replaceAll("\\.(jar|zip)$", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[-_+ ]v?[0-9]").matcher(n);
        return m.find() ? n.substring(0, m.start()) : n;
    }

    /** Файли модпака Modrinth (з {@code mrpack-files.json}), що є в теці з іншим sha1, або зникли (11.12.2026). */
    /**
     * 13.12.2026 (статистика лаунчера: за тиждень 63 тихі вильоти «пошкоджені файли», ZipException і «Invalid or corrupt
     * jarfile», помічник перед ними мовчав): увімкнені jar модів, які не відкриваються як архів. Jar, уже прочитаний
     * {@link ModInfo} з тим самим розміром і датою, цілий, тож відкривається лише непрочитане: на збірці з кешем це
     * мілісекунди. {@code skip}: шляхи модпака Modrinth, які лагодить {@link Kind#PACK_FILE}.
     */
    public static List<InstanceMods.Mod> brokenJars(Instance instance, List<String> skip) {
        List<InstanceMods.Mod> out = new ArrayList<InstanceMods.Mod>();
        if (!supported(instance)) return out;
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled || !m.name.toLowerCase(Locale.ROOT).endsWith(".jar") || !m.file.isFile()) continue;
            if (skip.contains("mods/" + m.name)) continue;
            ModInfo seen = ModInfo.peek(m.file);
            if (seen != null && (seen.id != null || !seen.provides.isEmpty() || !seen.loaders.isEmpty())) continue;
            if (m.file.length() == 0) {
                out.add(m);
                continue;
            }
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(m.file)) {
                if (z.size() == 0) out.add(m);
            } catch (IOException | RuntimeException e) {
                out.add(m);
            }
        }
        return out;
    }

    static List<String> badPackFiles(Instance instance) {
        List<String> out = new ArrayList<String>();
        if (!instance.isMrpack()) return out;
        File list = new File(instance.getDir(), com.gummer.launcher.modrinth.MrpackPacks.FILES);
        if (!list.isFile()) return out;
        try {
            JsonNode files = MAPPER.readTree(list).path("files");
            File content = instance.getContentDir();
            java.util.Set<String> removed = removedByPlayer(instance);
            for (Iterator<Map.Entry<String, JsonNode>> it = files.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                String path = e.getKey(), sha1 = e.getValue().path("sha1").asText("");
                boolean mod = path.startsWith("mods/");
                if (!mod && !path.startsWith("resourcepacks/") && !path.startsWith("shaderpacks/") || !sha1.matches("[0-9a-fA-F]{40}")) continue;
                // 23.12.2026 (тікети #597, #598): «ComplementaryReimagined_r5.5.1.zip.txt» це налаштування шейдера, які
                // переписує сама гра, а не пошкоджений файл
                if (path.toLowerCase(Locale.ROOT).endsWith(".txt")) continue;
                // 24.12.2026 (тікет #638): наш власний кеш хешів, що потрапив у шейдерпак ({@link ModSides#gameOf})
                if (path.endsWith("/" + ModSides.HASH_FILE)) continue;
                File f = new File(content, path);
                if (!f.isFile()) f = new File(content, path + InstanceMods.DISABLED);
                // 11.12.2026: модпак поставив мод вимкненим («x.jar.disabled»), а гравець його увімкнув
                if (!f.isFile() && path.endsWith(InstanceMods.DISABLED)) f = new File(content, path.substring(0, path.length() - InstanceMods.DISABLED.length()));
                if (!f.isFile()) {
                    // 11.12.2026 (знайдено 09.12 під час відновлення даних гаммера: Помічник не бачив зниклих модів):
                    // файлу немає, а гравець його не прибирав (вимкнений мод це .disabled, видалений у «Моди збірки»
                    // записано в .gummer/removed-mods.txt): докачати. Лише файли з Modrinth (з проєктом), бо
                    // redownloadPackFile качає лише звідти; не розпаковані з архіву збірки і не з CurseForge.
                    // Мод оновлено (у create-cosmos гаммера BloodMagic 3.3.5 став 3.3.8, а список модпака пам'ятає
                    // стару назву): той самий мод іншої версії вже лежить у теці, старий не докачувати, інакше дубль
                    // 13.12.2026: і файли з CurseForge (запис «curseforge»), бо redownloadPackFile тепер бере і звідти
                    if (!removed.contains(path.toLowerCase(Locale.ROOT)) && (e.getValue().has("project") || e.getValue().has("curseforge"))
                            && !sameModThere(new File(content, path))) {
                        out.add(path);
                    }
                    continue;
                }
                if (!sha1.equalsIgnoreCase(ModSides.sha1Cached(f))) out.add(path);
            }
        } catch (IOException | RuntimeException e) {
            log.info("Helper: pack file list unreadable: " + e);
        }
        return out;
    }

    /** Номер Java, під яку зібрано мод з останнього вильоту, якщо збірка ще не на ній; інакше 0. */
    static int newerJava(CrashAnalyzer.Diagnosis d) {
        if (d == null || d.action != CrashAnalyzer.Action.NEWER_JAVA || d.detail == null) return 0;
        try {
            return Integer.parseInt(d.detail.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Звіт, новіший за кінець записаної гри на стільки, вже з наступної ({@link CrashAnalyzer} сам відступає на 5 с назад). */
    private static final long NEXT_GAME_MS = 10_000;

    /** Розбір останнього вильоту, якщо після нього гра ще не закривалась без помилки; інакше null. */
    static CrashAnalyzer.Diagnosis lastCrash(Instance instance) {
        File f = new File(instance.getContentDir(), LAST_CRASH);
        if (!f.isFile()) return null;
        try {
            JsonNode n = MAPPER.readTree(f);
            long started = n.path("started").asLong(0);
            int exit = n.path("exit").asInt(1);
            // 15.12.2026 (тікет #434): після записаного вильоту (драйвер Intel, hs_err) гра впала ще раз, уже в моді TaCZ, а
            // лаунчер тоді був закритий і не записав. Файли двох ігор змішувались, і помічник казав «драйвер». Є новіший
            // звіт про збій: розбирати лише його, без файлів і консолі попередньої гри
            long ended = n.path("ended").asLong(0);
            // тікет #560: позначка від вимкнення комп'ютера, записана до 1.47.1
            if (CrashAnalyzer.closedByWindows(instance, started, exit)) return null;
            if (ended > 0 && CrashAnalyzer.crashedAfter(instance, ended + NEXT_GAME_MS)) {
                return unlessOff(instance, ended + NEXT_GAME_MS, CrashAnalyzer.analyze(instance, ended + NEXT_GAME_MS, "", 1));
            }
            String console = "";
            File c = new File(instance.getDir(), com.skcraft.launcher.launch.LaunchProcessHandler.CONSOLE_FILE);
            if (c.isFile() && c.lastModified() >= started) console = new String(Files.readAllBytes(c.toPath()), StandardCharsets.UTF_8);
            // тікет #760: позначка від звичайного виходу, записана до 1.48.9
            if (CrashAnalyzer.diedAfterQuit(instance, started, console, exit)) return null;
            CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(instance, started, console, exit);
            // 31.12.2026 (тікет #794): гра зависла вже на виході; позначку записав лаунчер до 1.49.1, нагадувати нічого
            if (CrashAnalyzer.onExit(d)) return null;
            if (d != null && "horizonMount".equals(d.key) && com.gummer.launcher.util.RedirectGuard.goneSince(ended)) {
                log.info("Helper: the last crash of " + instance.getName() + " was under the installer's guard, which is gone now");
                return null;
            }
            return unlessOff(instance, started, d);
        } catch (IOException | RuntimeException e) {
            log.info("Helper: last crash unreadable: " + e);
            return null;
        }
    }

    /** Причини не видно лише тому, що винний мод уже вимкнено (тікет #437): нагадувати про той виліт нічого. */
    private static CrashAnalyzer.Diagnosis unlessOff(Instance instance, long since, CrashAnalyzer.Diagnosis d) {
        if (d == null) return null;
        // 19.12.2026 (тікет #509): і коли причину видно з самого звіту (modCrash, modLoaderApi): Mouse Tweaks гравець уже
        // прибрав, а помічник далі писав «Гру, схоже, зупинив мод (mousetweaks)» без жодної кнопки
        if (!("unknown".equals(d.key) ? CrashAnalyzer.culpritOff(instance, since) : CrashAnalyzer.namedOff(instance, since, d))) return d;
        log.info("Helper: the mod behind the last crash of " + instance.getName() + " is already off");
        return null;
    }

    /** Лаунчер після гри: виліт (exit != 0) записується, нормальне закриття відмітку прибирає. */
    public static void gameEnded(Instance instance, long startedAt, int exitCode, String key) {
        if (instance == null || instance.getContentDir() == null) return;
        File f = new File(instance.getContentDir(), LAST_CRASH);
        try {
            if (exitCode == 0) {
                if (f.isFile() && !f.delete()) log.info("Could not remove " + f);
                return;
            }
            f.getParentFile().mkdirs();
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("started", startedAt);
            m.put("ended", System.currentTimeMillis());
            m.put("exit", exitCode);
            m.put("key", key);
            MAPPER.writeValue(f, m);
        } catch (IOException | RuntimeException e) {
            log.info("Last crash mark not written: " + e);
        }
        Badges.forget(instance);
    }

    // ------------------------------------------------------------------ лагодження

    /**
     * «Лагодити збірку»: знімок, потім виправлення в сталому порядку (завантажувач, файли модпака, моди, версії
     * залежностей, конфіги, options.txt, Java), після модів ще одне коло (нове виправлення може дати нову проблему: мод,
     * поставлений замість іншого, тягне свою залежність). Мережа: не з потоку інтерфейсу.
     */
    public static Result fix(Launcher launcher, Instance instance, Report before, Consumer<String> progress) throws InterruptedException {
        return fix(launcher, instance, before, progress, false);
    }

    /**
     * {@code again}: ще одне коло після вильоту на пробному запуску ({@link TrialLaunch}): знімок першого кола лишається
     * (новий затер би його, і «Повернути як було» повертало б лише до проміжного стану), зроблене дописується до нього.
     */
    public static Result fix(Launcher launcher, Instance instance, Report before, Consumer<String> progress, boolean again) throws InterruptedException {
        try (ModLock.Talk t = ModLock.talk()) { // про замкнений мод питати раз на все лагодження
            return fixAll(launcher, instance, before, progress, again);
        }
    }

    private static Result fixAll(Launcher launcher, Instance instance, Report before, Consumer<String> progress, boolean again) throws InterruptedException {
        Result res = new Result();
        Consumer<String> say = progress != null ? progress : s -> { };
        say.accept(tr("helper.step.snapshot"));
        try {
            res.snapshot = again && Snapshot.exists(instance) ? Snapshot.dir(instance) : Snapshot.take(instance);
        } catch (IOException e) {
            // без знімка не лагодимо: «Повернути як було» має працювати завжди
            log.log(Level.WARNING, "Helper: snapshot failed, nothing changed", e);
            res.failed.add(tr("helper.fail.snapshot", e.getLocalizedMessage()));
            res.after = before;
            return res;
        }
        // 28.12.2026 (журнал CDN: після «Лагодити» з «бракує мода» не вдавалось ще 40% запусків, часто через інший мод):
        // після кожного кола новий скан, і лагодиться те, чого ще не пробували, доки щось знаходиться
        java.util.Set<String> tried = new java.util.HashSet<String>();
        List<Finding> attempted = new ArrayList<Finding>();
        Report now = before;
        untried(now, tried);
        for (int round = 0; round < MAX_ROUNDS; round++) {
            for (Finding f : now.findings) if (f.fixable && !f.warning) attempted.add(f);
            int done = res.done.size();
            pass(launcher, instance, now, res, say, round == 0);
            if (res.done.size() == done || round + 1 == MAX_ROUNDS) break;
            say.accept(tr("helper.step.again"));
            now = scan(launcher, instance);
            // виліт був до лагодження, його вже враховано в першому колі
            now.crash = null;
            now.loaderAuthor = null;
            if (!untried(now, tried)) break;
            log.info("Helper round " + (round + 2) + " of " + instance.getName() + ": " + now.findings);
        }
        return finish(launcher, instance, res, attempted);
    }

    /** Скільки разів поспіль лагодити і перевіряти знову (кожне коло це мережа, а гравець чекає). */
    static final int MAX_ROUNDS = 5;

    /**
     * Лишити у звіті тільки те, чого ще не лагодили, і запам'ятати його в {@code tried}: друга спроба того самого лише
     * ще раз пішла б у мережу чи відкрила б те саме вікно «Скачай з CurseForge». false: лагодити вже нічого.
     */
    static boolean untried(Report r, java.util.Set<String> tried) {
        List<PreLaunchCheck.Issue> issues = new ArrayList<PreLaunchCheck.Issue>();
        for (PreLaunchCheck.Issue is : r.issues) {
            boolean fresh = false;
            if (is.kind == PreLaunchCheck.Kind.MISSING && is.detail != null) {
                for (String d : is.detail.split(",\\s*")) fresh |= tried.add("mod|" + is.kind + "|" + is.mod + "|" + d.trim());
            } else {
                String file = is.disable.isEmpty() ? "" : is.disable.get(0).name;
                fresh = tried.add("mod|" + is.kind + "|" + is.mod + "|" + is.detail + "|" + is.extra + "|" + file);
            }
            if (fresh) issues.add(is);
        }
        r.issues = issues;
        List<ModVersionFix.Problem> old = new ArrayList<ModVersionFix.Problem>();
        for (ModVersionFix.Problem p : r.depOld) if (tried.add("old|" + p.by + "|" + p.dep + "|" + p.need)) old.add(p);
        r.depOld = old;
        List<String> files = new ArrayList<String>();
        for (String f : r.badPackFiles) if (tried.add("file|" + f)) files.add(f);
        r.badPackFiles = files;
        List<com.gummer.launcher.modrinth.PackExtras.Want> extras = new ArrayList<com.gummer.launcher.modrinth.PackExtras.Want>();
        for (com.gummer.launcher.modrinth.PackExtras.Want w : r.packExtras) if (tried.add("extra|" + w.folder + "/" + w.file)) extras.add(w);
        r.packExtras = extras;
        List<InstanceMods.Mod> jars = new ArrayList<InstanceMods.Mod>();
        for (InstanceMods.Mod m : r.brokenJars) if (tried.add("jar|" + m.name)) jars.add(m);
        r.brokenJars = jars;
        List<InstanceMods.Mod> sources = new ArrayList<InstanceMods.Mod>();
        for (InstanceMods.Mod m : r.sourcesJars) if (tried.add("src|" + m.name)) sources.add(m);
        r.sourcesJars = sources;
        java.util.Map<String, String> horizon = new LinkedHashMap<String, String>();
        for (java.util.Map.Entry<String, String> e : r.horizonBlocked.entrySet()) if (tried.add("horizon|" + e.getKey())) horizon.put(e.getKey(), e.getValue());
        r.horizonBlocked = horizon;
        if (r.loaderNeed != null && !tried.add("loader|" + r.loaderNeed)) r.loaderNeed = null;
        if (r.loaderWrong) r.loaderWrong = tried.add("loaderWrong");
        if (r.blankConfigs) r.blankConfigs = tried.add("configs");
        if (r.optionsBroken) r.optionsBroken = tried.add("options");
        if (r.javaBroken) r.javaBroken = tried.add("java");
        if (r.gameFiles) r.gameFiles = tried.add("game");
        boolean lib = false;
        for (Finding f : r.findings) if (f.kind == Kind.HIDDEN_LIB) lib |= tried.add("lib|" + f.text);
        return lib || r.loaderNeed != null || r.loaderWrong || r.blankConfigs || r.optionsBroken || r.javaBroken || r.gameFiles
                || !(issues.isEmpty() && old.isEmpty() && files.isEmpty() && extras.isEmpty() && jars.isEmpty() && sources.isEmpty() && horizon.isEmpty());
    }

    /** Одне коло лагодження: лише те, що є у звіті {@code before}. */
    private static void pass(Launcher launcher, Instance instance, Report before, Result res, Consumer<String> say, boolean first) throws InterruptedException {
        int was = res.done.size();
        // 1а. версія завантажувача автора модпака (13.12.2026): після неї вимога модів нижче перевіряється заново
        // 28.12.2026: ще раз, чи вона підходить модам: звіт міг застаріти, поки вікно Помічника було відкрите
        if (before.loaderAuthor != null && LoaderChoice.authorFits(instance)) {
            LoaderVersion lv = LoaderVersion.of(instance);
            if (lv != null) {
                say.accept(tr("helper.step.loaderAuthor", lv.title(), before.loaderAuthor));
                try {
                    LoaderChoice.restoreAuthor(instance);
                    res.done.add(tr("helper.done.loaderAuthor", lv.title(), lv.version, before.loaderAuthor));
                    res.needsInstall = true;
                    // 13.12.2026: моди, які лаунчер вимикав чи замінював старішими під час зміни версії, повертаються
                    loaderBack(instance, res);
                } catch (IOException e) {
                    res.failed.add(tr("helper.fail.loaderAuthor", lv.title(), e.getLocalizedMessage()));
                }
            }
        }
        // 0. завантажувач іншої гри (тікет #405): версія автора, якщо вона під цю гру, інакше рекомендована
        if (before.loaderWrong) {
            LoaderVersion lv = LoaderVersion.of(instance);
            if (lv != null && !lv.forGame(lv.version)) {
                String to = LoaderChoice.author(instance);
                if (to != null && !lv.forGame(LoaderChoice.plain(lv, to))) to = null;
                if (to == null) {
                    List<String> all = LoaderChoice.versions(launcher, lv);
                    to = LoaderChoice.defaultFor(launcher, lv, all);
                }
                // 28.12.2026: версія автора чи рекомендована може бути застара для теперішніх модів
                String more = to == null ? null : LoaderChoice.shortfall(instance, lv, LoaderChoice.plain(lv, to));
                if (more != null && lv.pick(launcher, more) != null) to = lv.pick(launcher, more);
                if (to == null || !lv.forGame(LoaderChoice.plain(lv, to))) {
                    res.failed.add(tr("helper.fail.loaderWrong", lv.title(), lv.game, lv.shortTitle()));
                } else {
                    say.accept(tr("helper.step.loader", lv.title(), LoaderChoice.plain(lv, to)));
                    try {
                        LoaderChoice.set(instance, to);
                        res.done.add(tr("helper.done.loader", lv.title(), lv.version, LoaderChoice.plain(lv, to)));
                        res.needsInstall = true;
                        loaderBack(instance, res);
                    } catch (IOException e) {
                        res.failed.add(tr("helper.fail.loaderWrong", lv.title(), lv.game, lv.shortTitle()));
                    }
                }
            }
        }
        if (!before.horizonBlocked.isEmpty()) fixHorizon(instance, before, res);
        // 1. завантажувач
        if (before.loaderNeed != null) {
            LoaderVersion lv = LoaderVersion.of(instance);
            if (lv != null && lv.satisfies(before.loaderNeed)) lv = null; // вже досить: щойно повернуто версію автора
            String to = lv == null ? null : lv.pick(launcher, before.loaderNeed);
            if (lv != null && to == null) {
                res.failed.add(tr("helper.fail.loaderNone", lv.title(), before.loaderNeed, lv.game));
            } else if (lv != null) {
                say.accept(tr("helper.step.loader", lv.title(), to));
                try {
                    LoaderVersion.raise(instance, to);
                    res.done.add(tr("helper.done.loader", lv.title(), lv.version, to));
                    res.needsInstall = true;
                    loaderBack(instance, res);
                } catch (IOException e) {
                    res.failed.add(tr("helper.fail.loader", lv.title(), e.getLocalizedMessage()));
                }
            }
        }
        // 1б. мод під новішу Java (04.12.2026, тікет #230): збірка далі на ній, і встановлення це докачає
        int java = newerJava(before.crash);
        if (java > 0 && !instance.isLaunchwrapperForge()) { // 20.12.2026 (тікет #537): Forge до 1.12.2 лише на Java 8
            instance.setJavaAtLeast(java);
            res.done.add(tr("helper.done.newerJava", java));
            res.needsInstall = true;
        }
        // 2. файли модпака
        if (!before.badPackFiles.isEmpty()) {
            Map<String, String> own = new java.util.LinkedHashMap<String, String>();
            for (String path : before.badPackFiles) {
                check();
                say.accept(tr("helper.step.packFile", path.substring(path.lastIndexOf('/') + 1)));
                try {
                    redownloadPackFile(instance, path);
                    res.done.add(tr("helper.done.packFile", path.substring(path.lastIndexOf('/') + 1)));
                } catch (IOException e) {
                    log.info("Helper: " + path + " not downloaded again: " + e);
                    own.put(path, packSha1(instance, path));
                }
            }
            // 22.12.2026 (тікет #583): файл лежить у самому модпаку, і окремо його ніде немає
            Map<String, byte[]> back = Collections.emptyMap();
            if (!own.isEmpty()) {
                try {
                    back = com.gummer.launcher.modrinth.MrpackUpdate.originals(instance, own);
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    log.info("Helper: the modpack file was not read: " + e);
                }
            }
            for (String path : own.keySet()) {
                String file = path.substring(path.lastIndexOf('/') + 1);
                try {
                    if (!back.containsKey(path)) throw new IOException("Not in the modpack: " + path);
                    putPackFile(instance, path, back.get(path));
                    res.done.add(tr("helper.done.packFile", file));
                } catch (IOException e) {
                    log.info("Helper: " + e);
                    res.failed.add(tr("helper.fail.packFile", file));
                }
            }
        }
        // 26.12.2026 (тікети #696, #699): до модів, бо ці моди можуть бути комусь залежністю
        if (!before.packExtras.isEmpty()) {
            check();
            say.accept(tr("helper.step.packExtras", before.packExtras.size()));
            com.gummer.launcher.modrinth.PackExtras.fetch(launcher, instance, res.done, res.failed);
        }
        // 2a. биті jar: мод модпака (вимкнути не можна) відкладається, і встановлення качає його заново; свій мод гравця
        // вимикається (у теці лишається), бо звідки його взяли, лаунчер не знає
        for (InstanceMods.Mod m : before.brokenJars) {
            check();
            say.accept(tr("helper.step.brokenJar", m.name));
            try {
                if (m.locked || m.source == InstanceMods.Source.PACK) {
                    File aside = new File(m.file.getParentFile(), m.name + ".broken-" + System.currentTimeMillis());
                    if (!m.file.renameTo(aside)) throw new IOException("rename failed");
                    res.needsInstall = true;
                    res.done.add(tr("helper.done.brokenJarPack", m.name));
                } else {
                    InstanceMods.setEnabled(instance, m, false);
                    res.done.add(tr("helper.done.brokenJar", m.name));
                }
            } catch (IOException e) {
                res.failed.add(tr("helper.fail.brokenJar", m.name));
            }
        }
        // 2б. код мода замість мода (27.12.2026, тікет #717): сам мод з Modrinth, а немає там, то з CurseForge
        for (InstanceMods.Mod m : before.sourcesJars) {
            check();
            say.accept(tr("helper.step.sourcesJar", m.name));
            List<String> missing = new ArrayList<String>();
            File nf = LoaderSwap.replace(instance, m.file, ModInfo.of(m.file), missing);
            if (nf != null) res.done.add(tr("helper.done.sourcesJar", m.name, nf.getName()));
            else res.failed.add(tr("helper.fail.sourcesJar", m.name));
        }
        // 3. моди (нове, що з'явилось після цього, візьме наступне коло)
        if (!before.issues.isEmpty()) fixMods(instance, before.issues, res, say);
        if (!before.depOld.isEmpty()) {
            say.accept(tr("helper.step.depOld"));
            for (String s : ModVersionFix.fix(instance, true)) res.done.add(tr("helper.done.depOld", s));
        }
        if (first || res.done.size() > was) {
            HiddenMixinExtras.fix(instance, res.done, res.failed, say); // 25.12.2026 (тікет #675): після модів, бо вони могли оновитись
            LoginClash.fix(instance, res.done, res.failed, say); // 26.12.2026 (тікет #701)
            JoinClash.fix(instance, res.done, res.failed); // 28.12.2026: друг не зміг зайти через мод
        }
        // 4. конфіги
        if (before.blankConfigs) {
            say.accept(tr("helper.step.configs"));
            for (ConfigRepair.Fix f : ConfigRepair.repair(instance)) {
                res.done.add(tr(f.restored ? "helper.done.configRestored" : "helper.done.configMoved", f.name()));
            }
        }
        // 5. options.txt лише якщо зіпсований: у знімку він уже є, гра створить новий
        if (before.optionsBroken) {
            File o = new File(instance.getContentDir(), "options.txt");
            if (o.isFile() && o.delete()) res.done.add(tr("helper.done.options"));
            else res.failed.add(tr("helper.fail.options"));
        }
        // 6. Java гри лише якщо пошкоджена: тека відкладається, лаунчер поставить Java заново при встановленні
        if (before.javaBroken) {
            File jvm = javaDir(launcher, instance);
            if (jvm != null && jvm.isDirectory()) {
                File aside = new File(jvm.getParentFile(), jvm.getName() + ".broken-" + System.currentTimeMillis());
                if (jvm.renameTo(aside)) {
                    res.done.add(tr("helper.done.java", instance.getJavaRuntime()));
                    res.needsInstall = true;
                } else {
                    res.failed.add(tr("helper.fail.java"));
                }
            }
        }
        // 7. файли гри: збірка знову «не встановлена», встановлення одразу після лагодження докачає все, чого бракує
        if (before.gameFiles && instance.isInstalled()) {
            instance.setInstalled(false);
            res.done.add(tr("helper.done.gameFiles"));
            res.needsInstall = true;
        }
    }

    /** Після останнього кола: що не вдалось, позначка вильоту, новий скан. */
    private static Result finish(Launcher launcher, Instance instance, Result res, List<Finding> attempted) {
        // 06.12.2026 (власник, RLCraft: «тисну полагодити, нічо не відбувається»): що так і лишилось, гравець бачить
        // прямо, а не той самий екран знову
        try {
            for (ModVersionFix.Problem p : ModVersionFix.find(instance)) res.failed.add(tr("helper.fail.depOld", p.by, p.dep, p.need));
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Helper: dependency version recheck failed", e);
        }
        // кілька кіл могли сказати те саме
        List<String> failed = new ArrayList<String>(new java.util.LinkedHashSet<String>(res.failed));
        res.failed.clear();
        res.failed.addAll(failed);
        if (res.needsInstall && instance.isLocal()) {
            instance.setUpdatePending(true);
            com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
        }
        Snapshot.recordResult(res.snapshot, res.done);
        // виліт був до лагодження: після нього рядок «Останній запуск закінчився вильотом» лише плутає (чи полагоджено,
        // покаже наступний запуск, і він же поставить відмітку знову, якщо ні); відмітка лишається в знімку
        if (!res.done.isEmpty()) {
            File mark = new File(instance.getContentDir(), LAST_CRASH);
            File kept = new File(res.snapshot, "last-crash.json");
            if (mark.isFile() && kept.isFile()) {
                // друге коло: у знімку вже відмітка вильоту до лагодження, ця з пробного запуску
                if (!mark.delete()) log.info("Last crash mark not removed: " + mark);
            } else if (mark.isFile()) {
                try {
                    Files.move(mark.toPath(), kept.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    log.info("Last crash mark not moved: " + e);
                }
            }
        }
        Badges.forget(instance);
        res.after = scan(launcher, instance);
        for (Finding f : attempted) {
            boolean left = false;
            for (Finding a : res.after.findings) left |= f.sameAs(a);
            for (Finding a : res.fixed) left |= f.sameAs(a);
            if (!left) res.fixed.add(f);
        }
        log.info("Helper fix of " + instance.getName() + ": done " + res.done + ", failed " + res.failed + ", left " + res.after.findings);
        return res;
    }

    private static void check() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    /**
     * Ланцюжок перевірки перед запуском («Знайти заміну», «Встановити сумісні версії», «Докачати»), потім дублікати
     * (лишається новіша версія). Мод не під цю збірку, для якого заміни немає, і решта лишаються гравцю: вимкнути їх
     * він вирішує сам у підсумку. true, якщо щось змінилось.
     */
    static boolean fixMods(Instance instance, List<PreLaunchCheck.Issue> issues, Result res, Consumer<String> say) throws InterruptedException {
        boolean changed = false;
        List<String> missing = new ArrayList<String>();
        java.util.Map<String, String> missingFor = new java.util.HashMap<String, String>();
        for (PreLaunchCheck.Issue is : issues) {
            if ((is.kind != PreLaunchCheck.Kind.WRONG_LOADER && is.kind != PreLaunchCheck.Kind.WRONG_GAME) || is.disable.isEmpty()) continue;
            File f = is.disable.get(0).file;
            if (!f.isFile()) continue;
            say.accept(tr("helper.step.swap", is.mod));
            File nf = LoaderSwap.replace(instance, f, ModInfo.of(f), missing);
            if (nf != null) {
                res.done.add(tr("helper.done.swap", is.mod));
                changed = true;
            }
        }
        for (String s : StaleMods.fix(instance, issues, missing, say)) {
            res.done.add(tr("helper.done.swap", s));
            changed = true;
        }
        if (CompatFix.canTry(issues)) {
            say.accept(tr("helper.step.compat"));
            List<String> c = CompatFix.fix(instance, issues);
            for (String s : c) res.done.add(tr("helper.done.compat", s));
            changed |= !c.isEmpty();
        }
        for (PreLaunchCheck.Issue is : issues) {
            if (is.kind != PreLaunchCheck.Kind.MISSING || is.disable.isEmpty()) continue;
            if (!is.disable.get(0).file.isFile()) continue; // мод щойно замінено
            // 09.12.2026 (тікети #321, #322): потрібне лежить у збірці вимкненим: увімкнути, а не качати ще раз
            boolean enabledAll = !is.enable.isEmpty();
            for (InstanceMods.Mod m : is.enable) {
                try {
                    InstanceMods.setEnabled(instance, m, true);
                    res.done.add(tr("helper.done.enabled", m.file.getName().replaceAll("\\.disabled$", ""), is.mod));
                    changed = true;
                } catch (IOException e) {
                    enabledAll = false;
                    res.failed.add(tr("helper.fail.enable", m.file.getName(), e.getLocalizedMessage()));
                }
            }
            if (enabledAll && PreLaunchCheck.find(instance).stream().noneMatch(x -> x.kind == PreLaunchCheck.Kind.MISSING && is.mod.equals(x.mod))) continue;
            say.accept(tr("helper.step.deps", is.mod));
            int was = missing.size();
            List<String> got = DepFetch.fetch(instance, is.disable.get(0).file, java.util.Arrays.asList(is.detail.split(",\\s*")), missing);
            // 11.12.2026 (тікет #222): Alex Mobs: Tweaks без Alex Mobs, якого для цієї гри ніде немає: порадити прибрати
            // саме доповнення, а не лише «не знайдено»
            for (int i = was; i < missing.size(); i++) missingFor.put(missing.get(i), is.mod);
            for (String s : got) res.done.add(tr("helper.done.dep", s, is.mod));
            changed |= !got.isEmpty();
        }
        // дублікати: той самий мод двічі, вибору тут немає (лишається новіша версія)
        for (PreLaunchCheck.Issue is : PreLaunchCheck.find(instance)) {
            if (is.kind != PreLaunchCheck.Kind.DUPLICATE) continue;
            for (InstanceMods.Mod m : is.disable) {
                try {
                    InstanceMods.setEnabled(instance, m, false);
                    res.done.add(tr("helper.done.duplicate", m.file.getName()));
                    changed = true;
                } catch (IOException e) {
                    res.failed.add(tr("helper.fail.disable", m.file.getName(), e.getLocalizedMessage()));
                }
            }
        }
        for (String m : missing) {
            String why = missingFor.containsKey(m) ? tr("helper.fail.notFoundFor", m, missingFor.get(m)) : tr("helper.fail.notFound", m);
            if (!res.failed.contains(why)) res.failed.add(why);
            String id = m.trim();
            if (id.matches("[A-Za-z0-9_.\\-]+") && !res.notFound.contains(id)) res.notFound.add(id);
        }
        // 11.12.2026 (тікет #334): «Iris: не працює з Sodium 0.8.9, потрібна версія 0.9.x». Сам помічник версій тут не
        // міняє, а раніше «Виправити» мовчки нічого не робив: тепер пише, чому і що зробити
        for (PreLaunchCheck.Issue is : issues) {
            if (is.kind != PreLaunchCheck.Kind.WRONG_DEP) continue;
            String why = tr("helper.fail.wrongDep", is.mod, is.detail, is.extra);
            if (!res.failed.contains(why)) res.failed.add(why);
        }
        return changed;
    }

    /**
     * 01.12.2026 (власник схвалив «вибір, який із двох несумісних модів лишити»): лишити один мод несумісної пари,
     * другий вимкнути (файл лишається, увімкнути можна у «Моди»). {@code keepOther}: лишити {@link PreLaunchCheck.Issue#other}.
     * Повертає назву вимкненого файлу.
     */
    public static String keepOne(Instance instance, PreLaunchCheck.Issue is, boolean keepOther) throws IOException {
        InstanceMods.Mod off = keepOther ? is.disable.get(0) : is.other;
        try {
            InstanceMods.setEnabled(instance, off, false);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e.getLocalizedMessage(), e);
        }
        Badges.forget(instance);
        log.info("Helper: " + instance.getName() + " keeps " + (keepOther ? is.other : is.disable.get(0)).file.getName()
                + ", disabled " + off.file.getName());
        return off.file.getName();
    }

    /**
     * 01.12.2026 (власник схвалив «Поділитися звітом» у підтримку): звіт помічника текстом для звернення: збірка,
     * завантажувач, скільки модів, що знайдено, що зроблено і що лишилось.
     */
    public static String reportText(Instance instance, Report found, Result fixed) {
        StringBuilder b = new StringBuilder();
        b.append(tr("helper.share.head", instance.getTitle()));
        LoaderVersion lv = LoaderVersion.of(instance);
        int mods = 0;
        try {
            for (InstanceMods.Mod m : InstanceMods.list(instance)) if (m.enabled) mods++;
        } catch (RuntimeException ignored) {
            // список модів не прочитався: без числа
        }
        boolean rust = found != null && found.horizon != null;
        b.append('\n').append(tr("helper.share.build", rust ? "Horizon " + found.horizon : lv != null ? lv.title() + " " + lv.version : "-",
                rust ? found.horizonMods : mods));
        Report now = fixed != null && fixed.after != null ? fixed.after : found;
        if (found != null && fixed != null && !found.findings.isEmpty()) {
            b.append("\n\n").append(tr("helper.share.found"));
            for (Finding f : found.findings) b.append("\n- ").append(f.text);
        }
        if (fixed != null && !fixed.done.isEmpty()) {
            b.append("\n\n").append(tr("helper.share.done"));
            for (String s : fixed.done) b.append("\n- ").append(s);
        }
        if (fixed != null && !fixed.failed.isEmpty()) {
            b.append("\n\n").append(tr("helper.share.failed"));
            for (String s : fixed.failed) b.append("\n- ").append(s);
        }
        if (now != null) {
            b.append("\n\n").append(now.findings.isEmpty() ? tr("helper.share.clean") : tr("helper.share.now"));
            for (Finding f : now.findings) b.append("\n- ").append(f.text);
        }
        return b.toString();
    }

    /** Вимкнути моди, які лишились проблемою (вибір гравця в підсумку). Повертає скільки файлів вимкнено. */
    public static int disableLeft(Instance instance) {
        List<PreLaunchCheck.Issue> left = PreLaunchCheck.find(instance);
        int n = PreLaunchCheck.disableAll(instance, left);
        Badges.forget(instance);
        return n;
    }

    /**
     * 13.12.2026 (гаммер: «якщо він повернеться на лоадер котрий задумав автор - увімкнуться назад?»): після того як
     * Помічник змінив версію модлоадера, повернути моди з {@link LoaderMemory}, яким тепер її досить.
     */
    private static void loaderBack(Instance instance, Result res) {
        java.util.List<String> back = LoaderMemory.restoreForCurrent(instance);
        if (!back.isEmpty()) res.done.add(tr("helper.done.loaderBack", String.join(", ", back)));
    }

    static String packSha1(Instance instance, String path) {
        try {
            return MAPPER.readTree(new File(instance.getDir(), com.gummer.launcher.modrinth.MrpackPacks.FILES)).path("files").path(path)
                    .path("sha1").asText("");
        } catch (IOException e) {
            return "";
        }
    }

    /** Файл модпака заново з Modrinth за його sha1 (той самий файл байт у байт), з тим самим станом вкл/викл. */
    static void redownloadPackFile(Instance instance, String path) throws IOException, InterruptedException {
        JsonNode files = MAPPER.readTree(new File(instance.getDir(), com.gummer.launcher.modrinth.MrpackPacks.FILES)).path("files");
        JsonNode rec = files.path(path);
        String sha1 = rec.path("sha1").asText("").toLowerCase(Locale.ROOT);
        if (!sha1.matches("[0-9a-f]{40}")) throw new IOException("No sha1 for " + path);
        byte[] data = null;
        IOException mrError = null;
        try {
            JsonNode v = MAPPER.readTree(new String(com.gummer.launcher.modrinth.MrpackPacks.fetch(
                    new URL("https://api.modrinth.com/v2/version_file/" + sha1 + "?algorithm=sha1"), null), StandardCharsets.UTF_8));
            String url = null;
            for (JsonNode f : v.path("files")) {
                if (sha1.equalsIgnoreCase(f.path("hashes").path("sha1").asText(""))) url = f.path("url").asText(null);
            }
            if (url == null || !url.startsWith("https://cdn.modrinth.com/")) throw new IOException("Not on Modrinth: " + path);
            data = com.gummer.launcher.modrinth.MrpackPacks.fetch(new URL(url), null);
            if (!sha1.equals(sha1(data))) throw new IOException("Hash mismatch after download: " + path);
        } catch (IOException e) {
            mrError = e;
        }
        if (data == null) {
            // 13.12.2026 (гаммер: «курсфордж має страхувати модрінт і навпаки, завжди і всюди»): той самий файл
            // (той самий sha1) з CurseForge: мод модпака CurseForge за його id, інакше пошук за назвою файлу
            File tmpDir = new File(instance.getDir(), ".gummer");
            // 16.12.2026: автор дозволяє лише з сайту: вікно «Скачай з CurseForge» на цей файл, а не «не вдалось»
            File part = com.gummer.launcher.curseforge.CurseBrowse.fetchBySha1(rec.path("curseforge").asInt(0), sha1, path,
                    ModrinthBrowse.gameVersionOf(instance), tmpDir, instance.getTitle(), null);
            if (part == null) throw mrError;
            try {
                data = Files.readAllBytes(part.toPath());
            } finally {
                if (!part.delete()) part.deleteOnExit();
            }
            if (!sha1.equals(sha1(data))) throw new IOException("Hash mismatch after download: " + path);
        }
        putPackFile(instance, path, data);
    }

    private static void putPackFile(Instance instance, String path, byte[] data) throws IOException {
        File content = instance.getContentDir();
        File target = new File(content, path);
        if (!target.isFile() && new File(content, path + InstanceMods.DISABLED).isFile()) target = new File(content, path + InstanceMods.DISABLED);
        if (target.getParentFile() != null) target.getParentFile().mkdirs(); // 11.12.2026: зникла і тека (resourcepacks)
        File tmp = new File(target.getPath() + ".helper-tmp");
        Files.write(tmp.toPath(), data);
        com.skcraft.launcher.install.FileMover.move(tmp, target);
    }

    static String sha1(byte[] data) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ знімок і «Повернути як було»

    /**
     * Знімок збірки перед «Лагодити збірку»: {@code mods/} (жорсткі посилання, без копіювання гігабайтів; де не можна,
     * копія), {@code config/} і {@code options.txt} (копії), файли версії завантажувача з теки збірки. Лежить у
     * {@code .gummer/helper-snapshot} теки гри; зберігається лише останній. «Повернути як було» відкладає теперішні
     * {@code mods/} і {@code config/} у {@code .gummer/helper-snapshot-after} і повертає знімок.
     */
    public static final class Snapshot {
        static final String DIR = ".gummer/helper-snapshot";
        static final String AFTER = ".gummer/helper-snapshot-after";
        static final String[] LOADER_FILES = {"fabric-loader.txt", "quilt-loader.txt", "forge-loader.txt", "neoforge-loader.txt",
                com.gummer.launcher.modrinth.MrpackPacks.INFO};

        private Snapshot() {
        }

        static File dir(Instance instance) {
            return new File(instance.getContentDir(), DIR);
        }

        /** Чи є що повертати (знімок останнього «Лагодити збірку»). */
        public static boolean exists(Instance instance) {
            return instance != null && instance.getContentDir() != null && new File(dir(instance), "snapshot.json").isFile();
        }

        /**
         * 11.12.2026 (знайдено 09.12 під час відновлення даних гаммера: неповний знімок rlcraft підклав би битий набір):
         * знімок є і моди в ньому цілі. Кожен jar не порожній, починається не з нулів і відкривається як zip. Ні: кнопку
         * «Повернути як було» не показуємо, {@link #restore} відмовляє.
         */
        public static boolean usable(Instance instance) {
            if (!exists(instance)) return false;
            File[] jars = new File(dir(instance), "mods").listFiles((x, n) -> {
                String l = n.toLowerCase(Locale.ROOT);
                return l.endsWith(".jar") || l.endsWith(".jar" + InstanceMods.DISABLED);
            });
            if (jars == null) return true;
            for (File j : jars) {
                if (!intactJar(j)) {
                    log.info("Helper snapshot of " + instance.getName() + " has a broken file: " + j.getName());
                    return false;
                }
            }
            return true;
        }

        static boolean intactJar(File j) {
            if (!j.isFile() || j.length() < 22) return false;
            try (java.io.InputStream in = new java.io.FileInputStream(j)) {
                byte[] head = new byte[(int) Math.min(4096, j.length())];
                int n = in.read(head);
                boolean zeros = true;
                for (int i = 0; i < n && zeros; i++) zeros = head[i] == 0;
                if (zeros) return false;
            } catch (IOException e) {
                return false;
            }
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(j)) {
                return z.size() > 0;
            } catch (IOException | RuntimeException e) {
                return false;
            }
        }

        /** Коли зроблено знімок (мс) і що тоді зроблено, або null. */
        public static JsonNode info(Instance instance) {
            try {
                File f = new File(dir(instance), "snapshot.json");
                return f.isFile() ? MAPPER.readTree(f) : null;
            } catch (IOException e) {
                return null;
            }
        }

        static File take(Instance instance) throws IOException {
            File content = instance.getContentDir();
            File d = dir(instance);
            sweepAside(instance);
            clearOld(d); // лише попередній знімок помічника, нічого іншого
            File tmp = new File(d.getPath() + ".tmp");
            clearOld(tmp);
            if (!tmp.mkdirs()) throw new IOException("Cannot create " + tmp);
            File mods = new File(content, "mods");
            if (mods.isDirectory()) linkTree(mods.toPath(), new File(tmp, "mods").toPath());
            File config = new File(content, "config");
            if (config.isDirectory()) copyTree(config.toPath(), new File(tmp, "config").toPath());
            File options = new File(content, "options.txt");
            if (options.isFile()) Files.copy(options.toPath(), new File(tmp, "options.txt").toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            File loader = new File(tmp, "loader");
            loader.mkdirs();
            for (String n : LOADER_FILES) {
                File f = new File(instance.getDir(), n);
                if (f.isFile()) Files.copy(f.toPath(), new File(loader, n).toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("at", System.currentTimeMillis());
            m.put("mods", mods.isDirectory());
            m.put("config", config.isDirectory());
            m.put("options", options.isFile());
            // 23.12.2026 (тікет #603, OneDrive): щойно створену теку ще тримає синхронізація, і перейменування цілком не
            // вдається; moveDir пробує кілька разів, далі переносить по файлах
            moveDir(tmp.toPath(), d.toPath());
            // останнім: знімок без snapshot.json (перенесення обірвалось) не чинний, і «Повернути як було» його не візьме
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(d, "snapshot.json"), m);
            log.info("Helper snapshot of " + instance.getName() + " in " + d);
            return d;
        }

        static void recordResult(File snapshot, List<String> done) {
            if (snapshot == null) return;
            try {
                File f = new File(snapshot, "snapshot.json");
                com.fasterxml.jackson.databind.node.ObjectNode n = (com.fasterxml.jackson.databind.node.ObjectNode) MAPPER.readTree(f);
                // 01.12.2026: дописується (друге коло після пробного запуску, fix(..., again))
                com.fasterxml.jackson.databind.node.ArrayNode a = n.path("done").isArray()
                        ? (com.fasterxml.jackson.databind.node.ArrayNode) n.get("done") : n.putArray("done");
                for (String s : done) a.add(s);
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, n);
            } catch (IOException | RuntimeException e) {
                log.info("Helper snapshot note not written: " + e);
            }
        }

        /**
         * «Повернути як було»: {@code mods/}, {@code config/}, {@code options.txt} і версія завантажувача як у знімку.
         * Теперішні {@code mods/} і {@code config/} відкладаються в {@code .gummer/helper-snapshot-after} (не
         * видаляються). Знімок після цього прибирається. Java не повертається: свіжа Java не шкодить.
         */
        public static void restore(Instance instance) throws IOException {
            File d = dir(instance);
            JsonNode info = info(instance);
            if (info == null) throw new IOException("No helper snapshot for " + instance.getName());
            if (!usable(instance)) throw new IOException("The helper snapshot of " + instance.getName() + " has broken mod files");
            File content = instance.getContentDir();
            File after = new File(content, AFTER);
            clearOld(after);
            after.mkdirs();
            for (String part : new String[]{"mods", "config"}) {
                File now = new File(content, part);
                if (now.exists()) moveDir(now.toPath(), new File(after, part).toPath());
                File was = new File(d, part);
                if (info.path(part).asBoolean(false) && was.isDirectory()) moveDir(was.toPath(), now.toPath());
                else if ("mods".equals(part)) now.mkdirs();
            }
            File options = new File(content, "options.txt");
            File wasOptions = new File(d, "options.txt");
            if (wasOptions.isFile()) Files.copy(wasOptions.toPath(), options.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            File wasCrash = new File(d, "last-crash.json");
            if (wasCrash.isFile()) Files.copy(wasCrash.toPath(), new File(content, LAST_CRASH).toPath(), StandardCopyOption.REPLACE_EXISTING);
            boolean loaderChanged = false;
            for (String n : LOADER_FILES) {
                File was = new File(new File(d, "loader"), n), now = new File(instance.getDir(), n);
                if (was.isFile()) {
                    if (!now.isFile() || !java.util.Arrays.equals(Files.readAllBytes(was.toPath()), Files.readAllBytes(now.toPath()))) {
                        Files.copy(was.toPath(), now.toPath(), StandardCopyOption.REPLACE_EXISTING);
                        loaderChanged = true;
                    }
                }
            }
            if (loaderChanged) {
                com.gummer.launcher.modrinth.MrpackPacks.forgetInfo(instance.getDir());
                instance.setUpdatePending(true);
                com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
            }
            // 04.12.2026: збірку вже повернуто; знімок прибирається без права зірвати «Повернути як було». Спершу
            // snapshot.json, щоб знімок, який не вдалось прибрати цілком, уже не вважався чинним.
            Files.deleteIfExists(new File(d, "snapshot.json").toPath());
            try {
                deleteTree(d.toPath());
            } catch (IOException e) {
                log.info("Helper snapshot not fully removed (" + e + "), left for later");
            }
            Badges.forget(instance);
            log.info("Helper snapshot restored for " + instance.getName() + (loaderChanged ? ", loader version restored" : ""));
        }

        /**
         * 18.12.2026 (тікет #493, тека гри в OneDrive): «Повернути як було» падала на першому ж кроці
         * ({@code AccessDeniedException: ...\mods -> ...\.gummer\helper-snapshot-after\mods}). Windows не дає перенести
         * теку цілком, поки на ній чи на файлі в ній тримається інша програма (OneDrive, антивірус, щойно закрита гра),
         * хоча окремі файли переносяться. Тому: кілька спроб цілою текою, далі по файлах; порожня тека, яку не вдалось
         * прибрати, лишається, а вміст переноситься в теку призначення, навіть якщо та вже є (порожня після збою).
         */
        static void moveDir(java.nio.file.Path from, java.nio.file.Path to) throws IOException {
            if (!Files.exists(to, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                for (int i = 0; ; i++) {
                    try {
                        Files.move(from, to);
                        return;
                    } catch (java.nio.file.FileSystemException e) {
                        if (i >= 3) {
                            log.info("Helper: cannot move " + from + " as a whole (" + e + "), moving file by file");
                            break;
                        }
                        try {
                            Thread.sleep(150L << i);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            throw e;
                        }
                    }
                }
            }
            moveInto(from, to);
            try {
                deleteTree(from);
            } catch (IOException e) {
                log.info("Helper: emptied " + from + " left in place (" + e + ")");
            }
        }

        private static void moveInto(java.nio.file.Path from, java.nio.file.Path to) throws IOException {
            Files.createDirectories(to);
            List<java.nio.file.Path> children = new ArrayList<java.nio.file.Path>();
            try (java.util.stream.Stream<java.nio.file.Path> s = Files.list(from)) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) s::iterator) children.add(p);
            }
            for (java.nio.file.Path p : children) {
                java.nio.file.Path t = to.resolve(p.getFileName().toString());
                if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    moveInto(p, t);
                    continue;
                }
                try {
                    Files.move(p, t, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    // файл тримають: копія, а оригінал прибирається, якщо дадуть (інакше лишиться в старій теці)
                    Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                    try {
                        deleteTree(p);
                    } catch (IOException ignored) {
                        log.info("Helper: copied but could not remove " + p);
                    }
                }
            }
        }

        private static void linkTree(java.nio.file.Path from, java.nio.file.Path to) throws IOException {
            Files.createDirectories(to);
            try (java.util.stream.Stream<java.nio.file.Path> s = Files.list(from)) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) s::iterator) {
                    java.nio.file.Path t = to.resolve(p.getFileName().toString());
                    if (Files.isDirectory(p)) linkTree(p, t);
                    else {
                        try {
                            Files.createLink(t, p);
                        } catch (IOException | UnsupportedOperationException e) {
                            Files.copy(p, t, StandardCopyOption.COPY_ATTRIBUTES);
                        }
                    }
                }
            }
        }

        private static void copyTree(java.nio.file.Path from, java.nio.file.Path to) throws IOException {
            Files.createDirectories(to);
            try (java.util.stream.Stream<java.nio.file.Path> s = Files.list(from)) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) s::iterator) {
                    java.nio.file.Path t = to.resolve(p.getFileName().toString());
                    if (Files.isDirectory(p)) copyTree(p, t);
                    else Files.copy(p, t, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }

        /**
         * 04.12.2026 (тікет #220, тека гри в OneDrive): старий знімок не видалявся ({@code AccessDeniedException} на
         * теці {@code config/alexsmobs}), і «Лагодити збірку» нічого не робила («snapshot failed, nothing changed»),
         * а «Повернути як було» падала на теці {@code loader}. Windows не дає видалити теку чи файл, поки його тримає
         * інша програма (OneDrive, антивірус, індексатор щойно створених файлів) чи на ньому позначка «лише читання».
         * Тому {@link #deleteTree} знімає позначку і пробує ще кілька разів, а якщо теку так і не вдалось прибрати,
         * вона відкладається вбік ({@code ...-old-<час>}) і прибирається наступного разу: знімок і повернення
         * через неї вже не зриваються.
         */
        static void clearOld(File d) throws IOException {
            if (!d.exists()) return;
            try {
                deleteTree(d.toPath());
                return;
            } catch (IOException e) {
                log.info("Helper: cannot remove " + d + " (" + e + "), moving it aside");
            }
            File aside = new File(d.getPath() + "-old-" + System.currentTimeMillis());
            Files.move(d.toPath(), aside.toPath());
        }

        /** Відкладені {@link #clearOld} теки, які тоді не вдалось прибрати (без помилок, якщо й зараз не вийде). */
        static void sweepAside(Instance instance) {
            File g = new File(instance.getContentDir(), ".gummer");
            File[] list = g.listFiles();
            if (list == null) return;
            for (File f : list) {
                String n = f.getName();
                if (!f.isDirectory() || !n.startsWith("helper-snapshot") || !n.contains("-old-")) continue;
                try {
                    deleteTree(f.toPath());
                } catch (IOException e) {
                    log.info("Helper: " + f + " still locked (" + e + ")");
                }
            }
        }

        static void deleteTree(java.nio.file.Path p) throws IOException {
            if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
            if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                try (java.util.stream.Stream<java.nio.file.Path> s = Files.list(p)) {
                    for (java.nio.file.Path c : (Iterable<java.nio.file.Path>) s::iterator) deleteTree(c);
                }
            }
            for (int i = 0; ; i++) {
                try {
                    Files.delete(p);
                    return;
                } catch (java.nio.file.AccessDeniedException | java.nio.file.DirectoryNotEmptyException e) {
                    if (i >= 5) throw e;
                    try {
                        Files.setAttribute(p, "dos:readonly", false, java.nio.file.LinkOption.NOFOLLOW_LINKS);
                    } catch (IOException | UnsupportedOperationException | IllegalArgumentException ignored) {
                        // не Windows чи атрибут недоступний: лише повтор
                    }
                    try {
                        Thread.sleep(100L << Math.min(i, 3));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                } catch (java.nio.file.NoSuchFileException e) {
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ «Проблем: N» у списку збірок

    /**
     * Скільки проблем у збірки (без попереджень), для списку збірок. Рахується у фоні ({@link #refresh}), один раз
     * за запуск лаунчера і після кожної гри чи «Лагодити збірку»; список лише читає готове.
     */
    /**
     * 01.12.2026: скільки того, що «Лагодити збірку» лагодить сама, для «Запуску» (відкрити «Помічника» замість гри).
     * Без відмітки вильоту (її не полагодиш, і після кожного вильоту помічник вискакував би на кожен запуск) і без
     * файлів гри (їх «Запуск» доставляє сам). Без мережі, мілісекунди.
     */
    public static int fixableBeforeLaunch(Launcher launcher, Instance i) {
        return keysBeforeLaunch(launcher, i).size();
    }

    /** 21.12.2026 (тікет #562): те саме, що {@link #fixableBeforeLaunch}, але кожна проблема ключем для {@link HelperSeen}. */
    public static List<String> keysBeforeLaunch(Launcher launcher, Instance i) {
        List<String> n = new ArrayList<String>();
        try {
            for (PreLaunchCheck.Issue is : PreLaunchCheck.find(i)) n.add(HelperSeen.key(is));
            for (ModVersionFix.Problem p : ModVersionFix.find(i)) n.add(HelperSeen.line("dep|" + p));
            HiddenMixinExtras.Found hid = HiddenMixinExtras.find(i); // 25.12.2026 (тікет #675)
            if (hid != null) for (File h : hid.hiders) n.add("hidden|" + h.getName());
            LoginClash.Found login = LoginClash.find(i); // 26.12.2026 (тікет #701)
            if (login != null) n.add("login|" + login.e4mc.getName() + "|" + login.krypton.getName());
            InstanceMods.Mod join = JoinClash.find(i); // 28.12.2026
            if (join != null) n.add("join|" + join.name);
            List<com.gummer.launcher.modrinth.PackExtras.Want> extras = com.gummer.launcher.modrinth.PackExtras.missing(i); // #696
            if (!extras.isEmpty()) n.add(HelperSeen.line("extras|" + extras.size() + "|" + extras.get(0).file));
            List<String> configs = ConfigRepair.findFast(i); // 15.12.2026: без повторного читання незмінених
            if (!configs.isEmpty()) n.add(HelperSeen.line("config|" + configs));
            // 13.12.2026 (статистика: 63 тихі вильоти «пошкоджені файли» за тиждень): битий jar видно до запуску
            for (InstanceMods.Mod m : brokenJars(i, Collections.<String>emptyList())) n.add("jar|" + m.file.getName());
            for (InstanceMods.Mod m : SourcesJar.find(i)) n.add("sources|" + m.file.getName()); // 27.12.2026 (тікет #717)
            // 27.12.2026 (тікет #711): Forge, старший за потрібний моду, про що сам мод мовчить: виліт певний
            LoaderVersion forge = LoaderVersion.of(i);
            if (forge != null) for (InstanceMods.Mod m : InstanceMods.list(i)) {
                if (!m.enabled) continue;
                ModInfo mi = ModInfo.of(m.file);
                String need = mi.contextCtor ? forge.needOf(mi, m.file.getParentFile()) : null;
                if (need != null && !forge.satisfies(need) && forge.forGame(need)) n.add("loader|" + need + "|" + m.file.getName());
            }
            // 16.12.2026 (тікет #453): Horizon з таким модом не запуститься зовсім
            if (i.isHorizon() && launcher != null) {
                for (String id : com.gummer.launcher.horizon.HorizonMods.blocked(launcher.getBaseDir(), i.getContentDir(),
                        com.gummer.launcher.horizon.Horizon.minecraft(launcher)).keySet()) n.add("horizon|" + id);
            }
            if (blankFile(new File(i.getContentDir(), "options.txt"))) n.add("options");
            File jvm = javaDir(launcher, i);
            if (jvm != null && jvm.isDirectory() && !com.gummer.launcher.util.BundledJava.usable(jvm)) n.add("java");
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Helper check for " + i.getName() + " failed", e);
        }
        return n;
    }

    public static final class Badges {
        private static final Map<String, Integer> COUNT = new java.util.concurrent.ConcurrentHashMap<String, Integer>();
        /**
         * 19.12.2026 (тікет #499): число з минулого запуску ({@link BadgeStore}), за абсолютним шляхом теки. Показується,
         * поки збірку не перераховано у фоні після показу вікна; у {@link #COUNT} не йде, тож перерахунок не пропускається.
         */
        private static final Map<String, Integer> SEEDED = new java.util.concurrent.ConcurrentHashMap<String, Integer>();
        private static volatile boolean running;
        /** Запит прийшов, поки рахувалось: після кола порахувати ще раз (інакше збірку після «Лагодити» пропускало). */
        private static volatile boolean again;
        /** Вікно лаунчера, яке показує значки: останній, хто просив їх порахувати. Для {@link #touched}. */
        private static volatile Launcher shownLauncher;
        private static volatile Runnable shownChanged;
        private static final Map<String, javax.swing.Timer> TOUCHED = new java.util.HashMap<String, javax.swing.Timer>();

        private Badges() {
        }

        private static void shown(Launcher launcher, Runnable changed) {
            if (launcher == null || changed == null) return;
            shownLauncher = launcher;
            shownChanged = changed;
        }

        /**
         * Моди збірки змінились або помічник її щойно перевірив: перерахувати значок, хто б це не зробив. 19.12.2026
         * ~23:40 (тест 1.46, тікет #468: «проблем: 1», а помічник каже «все добре»): «Вимкнути» у вікні вильоту вимикало
         * мод, а число, пораховане одразу після гри, так і лишалось, бо вікно вильоту про значки не знає. Кілька змін
         * поспіль рахуються раз.
         */
        public static void touched(final Instance instance) {
            if (instance == null || instance.peekDir() == null || shownChanged == null) return;
            javax.swing.SwingUtilities.invokeLater(() -> {
                final String key = instance.peekDir().getPath();
                javax.swing.Timer t = TOUCHED.get(key);
                if (t == null) {
                    t = new javax.swing.Timer(300, e -> {
                        TOUCHED.remove(key);
                        recheck(shownLauncher, instance, shownChanged);
                    });
                    t.setRepeats(false);
                    TOUCHED.put(key, t);
                }
                t.restart();
            });
        }

        /** Відома кількість проблем, або 0 (ще не рахувалось чи проблем немає). */
        public static int of(Instance instance) {
            if (instance == null || !instance.isLocal() || instance.peekDir() == null) return 0;
            // 02.01.2027: збірка ще завантажується, файлів і модів бракує, бо вони в дорозі, а не через проблему
            if (com.gummer.launcher.install.Downloads.busy(instance)) return 0;
            Integer n = COUNT.get(instance.peekDir().getPath());
            if (n == null) n = SEEDED.get(instance.peekDir().getAbsolutePath());
            return n == null ? 0 : n;
        }

        static void forget(Instance instance) {
            if (instance != null && instance.peekDir() != null) {
                COUNT.remove(instance.peekDir().getPath());
                SEEDED.remove(instance.peekDir().getAbsolutePath());
            }
        }

        /** Число з минулого запуску ({@link BadgeStore#load}). */
        static void seed(String absoluteDir, int count) {
            SEEDED.put(absoluteDir, count);
        }

        /** Записати пораховане: у пам'ять і в {@link BadgeStore}. Повертає попереднє видиме число (або null). */
        private static Integer put(Instance i, int n) {
            Integer was = COUNT.put(i.peekDir().getPath(), n);
            String abs = i.peekDir().getAbsolutePath();
            if (was == null) was = SEEDED.remove(abs);
            BadgeStore.helper(abs, n);
            return was;
        }

        // 19.12.2026 (тікет #499): warm() під заставкою прибрано. Старт більше не рахує збірки: список бере числа з
        // минулого запуску (BadgeStore), а refresh перераховує все у фоні після показу вікна

        /** Порахувати для всіх своїх збірок, яких ще немає, у фоні; {@code changed} у потоці інтерфейсу. */
        public static void refresh(final Launcher launcher, final Runnable changed) {
            if (launcher == null) return;
            shown(launcher, changed);
            if (running) {
                again = true;
                return;
            }
            final List<Instance> todo = new ArrayList<Instance>();
            synchronized (launcher.getInstances()) {
                for (Instance i : launcher.getInstances().getInstances()) {
                    if (supported(i) && i.peekDir() != null && !COUNT.containsKey(i.peekDir().getPath())) todo.add(i);
                }
            }
            if (todo.isEmpty()) return;
            running = true;
            again = false;
            ModrinthBrowse.POOL.submit(() -> {
                boolean any = false;
                try {
                    for (Instance i : todo) {
                        int n = quick(launcher, i);
                        Integer was = put(i, n);
                        // 01.12.2026 ~16:30 (власник: «після лагодження лишилось "5 проблем"»): після «Лагодити збірку»
                        // число стерто (forget) і порахувалось 0, а «змінилось» рахувалось лише для n > 0, тож список і
                        // ключ так і малювали старі 5. Нове число завжди перемальовує
                        if (was == null || was != n) any = true;
                    }
                } finally {
                    running = false;
                }
                if (any && changed != null) javax.swing.SwingUtilities.invokeLater(changed);
                if (again) {
                    again = false;
                    javax.swing.SwingUtilities.invokeLater(() -> refresh(launcher, changed));
                }
            });
        }

        /**
         * Перерахувати одну збірку у фоні (вибір у списку, після «Керування збіркою»): гравець міг додати чи прибрати мод
         * сам. {@code changed} лише якщо число змінилось, тож виклик з {@code changed} не зациклюється.
         */
        public static void recheck(final Launcher launcher, final Instance instance, final Runnable changed) {
            shown(launcher, changed);
            if (launcher == null || !supported(instance) || instance.peekDir() == null) return;
            ModrinthBrowse.POOL.submit(() -> {
                int n = quick(launcher, instance);
                Integer was = put(instance, n);
                if ((was == null || was != n) && changed != null) javax.swing.SwingUtilities.invokeLater(changed);
            });
        }

        /** Швидкий підрахунок для значка: без розбору вильоту і без хешів файлів модпака. */
        static int quick(Launcher launcher, Instance i) {
            int n = fixableBeforeLaunch(launcher, i);
            try {
                removedIds(i); // запам'ятати моди збірки: так помічник потім знає, які прибрали
                // 19.12.2026 (тест 1.46, гаммер: «проблем: 1 ... відкриваю помічника - "з твоєю збіркою все добре"»): виліт
                // рахується за тим самим правилом, що в помічнику (lastCrash: винний мод уже вимкнено - не рахується), а не
                // за самим файлом; розбір лише коли файл є, тобто рідко
                if (new File(i.getContentDir(), LAST_CRASH).isFile() && lastCrash(i) != null) n++;
                if (gameFilesMissing(launcher, i)) n++;
            } catch (RuntimeException e) {
                log.log(Level.FINE, "Helper badge for " + i.getName() + " failed", e);
            }
            return n;
        }
    }
}
