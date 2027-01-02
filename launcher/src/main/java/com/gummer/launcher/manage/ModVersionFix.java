/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * 17.11.2026: мод вимагає новішу версію іншого мода, ніж та, що стоїть у збірці, і лаунчер ставить потрібну з
 * Modrinth сам, перед запуском гри.
 * <p>
 * Звідки береться: збірки з Modrinth інколи кладуть стару залежність. The Pixelmon Modpack 9.1.13 (Forge 1.16.5) у
 * своєму списку має byg 1.1.6, а Pixelmon 9.1.13 у {@code mods.toml} вимагає byg {@code [1.3.4,)}: гра зупиняється
 * на «Mod pixelmon only supports byg 1.3.4 or above». Те саме буває, коли гравець оновлює один мод, а його
 * залежність ні.
 * <p>
 * Як: вимоги до версій з самих jar ({@link ModInfo#minVersions}), порівняння з версією мода, що стоїть; лише «надто
 * стара» (нижня межа), на новішу ніколи не міняємо і назад не відкочуємо. Знайдене оновлюється тим самим кодом, що й
 * «Оновити» в «Мої моди» ({@link ModUpdates}): з 25.11.2026 перша версія, якої досить, під гру і завантажувач збірки (і під його версію), файл лише з
 * cdn.modrinth.com зі звіркою sha512. Мода немає на Modrinth чи найновіша там все одно стара: з 16.12.2026 те саме на
 * CurseForge (файл, який автор дозволяє лише з сайту, через вікно «Скачай з CurseForge»); немає і там: нічого не міняється.
 * <p>
 * Лише збірки, моди яких веде гравець: Vanilla і завантажувачі, копії, збірки Modrinth. Модпаки GummerCraft і
 * StalDayZ не чіпаються: їхні моди задає наш CDN.
 */
public final class ModVersionFix {

    private static final Logger log = Logger.getLogger(ModVersionFix.class.getName());

    /** Одна невідповідність: моду {@code by} потрібна версія {@code need} мода {@code dep}, а стоїть {@code have}. */
    public static final class Problem {
        public final String by;
        public final String dep;
        public final String need;
        public final String have;
        public final File file;
        /**
         * 01.01.2027 (тікет #815): мод {@code by} сам несе в собі нову {@code dep} (Papyrus Config Library і стара
         * supermartijn642configlib), а Forge і NeoForge беруть старішу копію з теки модів. Її досить вимкнути.
         */
        public boolean bundled;

        Problem(String by, String dep, String need, String have, File file) {
            this.by = by;
            this.dep = dep;
            this.need = need;
            this.have = have;
            this.file = file;
        }

        @Override
        public String toString() {
            return by + " needs " + dep + " >= " + need + ", has " + have + " (" + file.getName() + ")";
        }
    }

    private ModVersionFix() {
    }

    /** Чи стосується це збірки: лише ті, де моди веде гравець. */
    public static boolean applies(Instance instance) {
        return instance != null && (instance.isBuiltIn() || instance.isCopy()) && !instance.isVanillaLike()
                && !InstanceMods.packModsLocked(instance);
    }

    /** Знайти невідповідності версій серед увімкнених модів (без мережі; jar читаються з кешу ModInfo). */
    public static List<Problem> find(Instance instance) {
        List<Problem> out = new ArrayList<Problem>();
        if (!applies(instance)) return out;
        // 01.12.2026: опис мода з боку завантажувача збірки (jar під Forge із заглушкою fabric.mod.json, див. ModInfo.neoView)
        String loader = PreLaunchCheck.loaderOf(instance);
        String game = InstanceCopies.minecraftVersionOf(instance);
        String mcGame = ModrinthBrowse.gameVersionOf(instance);
        List<InstanceMods.Mod> mods = new ArrayList<InstanceMods.Mod>();
        Map<String, InstanceMods.Mod> byId = new HashMap<String, InstanceMods.Mod>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled) continue;
            mods.add(m);
            String id = ModInfo.of(m.file).forLoader(loader, mcGame).id;
            if (id != null) byId.put(id.toLowerCase(Locale.ROOT), m);
        }
        FabricOverrides over = FabricOverrides.of(instance, loader);
        Map<File, Problem> worst = new LinkedHashMap<File, Problem>();
        boolean connector = false;
        for (InstanceMods.Mod m : mods) connector |= PreLaunchCheck.isConnector(m.file, ModInfo.of(m.file));
        for (InstanceMods.Mod m : mods) {
            // 24.12.2026 (тікет #654): автор модпака на Forge поклав Hands-On Delight для Fabric. Forge такий jar не
            // завантажує, тож його вимоги (Farmer's Delight з нумерацією Fabric) нікого не стосуються
            if (loader != null && !PreLaunchCheck.fits(ModInfo.of(m.file).loaders, loader, connector)) continue;
            ModInfo info = ModInfo.of(m.file).forLoader(loader, mcGame);
            for (Map.Entry<String, String> need : info.minVersions.entrySet()) {
                InstanceMods.Mod dep = byId.get(need.getKey());
                if (dep == null || dep == m || over.changed(info, "depends", need.getKey())) continue;
                String have = ModInfo.of(dep.file).forLoader(loader, mcGame).version;
                if (have == null || have.contains("${")) continue;
                // «0.0.0», «0.0.0+forge»: версія не задана (заглушка, збірка з середовища розробки), а не стара
                if (tokens(strip(have, game), true).isEmpty()) continue;
                // 14.12.2026 (скрін гаммера: «Create Aquatic Ambitions потребує kubejs версії 2101.7.2 або новішої, а стоїть
                // 2101.7.2-build.381»): порівнювати так, як записано саму вимогу. Вимога з mods.toml (Forge, NeoForge) це
                // Maven, і «-build.381» там після релізу, навіть коли модлоадер збірки не визначився (null) і бралось semver
                boolean mv = info.needsMaven.containsKey(need.getKey()) || !info.needsFabric.containsKey(need.getKey())
                        && (maven(loader) || !info.loaders.isEmpty() && !info.loaders.contains("fabric") && !info.loaders.contains("quilt"));
                if (!older(have, need.getValue(), game, mv)) continue;
                // 12.12.2026 (тікет #387): WaterMedia: Binaries вимагав watermedia >= 3.0.1, а WaterFrames, WaterVision і
                // YT Plugin [2.1.34,2.2). Лаунчер піднімав watermedia до 3.0.1, ламав три моди, гравець ставив 2.1.37
                // назад, і так по колу. Нову версію відкидає інший увімкнений мод: вимоги несумісні, оновлення нічого не
                // виправить. Не чіпаємо: помічник покаже, що мод A не працює з цією версією (PreLaunchCheck.wrongDep)
                DepRanges.Cond against = conflictWith(mods, m, need.getKey(), need.getValue(), loader, mcGame);
                if (against != null) {
                    log.info("Mod version fix not possible: " + info.name + " needs " + need.getKey() + " >= " + need.getValue()
                            + ", but " + against);
                    continue;
                }
                Problem p = new Problem(info.name, need.getKey(), need.getValue(), have, dep.file);
                p.bundled = loader != null && loader.endsWith("forge") && info.provides.contains(need.getKey().toLowerCase(Locale.ROOT));
                Problem before = worst.get(dep.file);
                // кілька модів вимагають різне: найвища вимога
                if (before == null || compare(strip(p.need, game), strip(before.need, game), mv) > 0) worst.put(dep.file, p);
            }
        }
        out.addAll(worst.values());
        return out;
    }

    /**
     * 12.12.2026 (тікет #387): умова іншого увімкненого мода (не {@code self}), яка точно відкидає версію {@code need}
     * залежності {@code depId}, або null. Тоді підняти залежність до {@code need} означає зламати той мод.
     */
    static DepRanges.Cond conflictWith(java.util.Collection<InstanceMods.Mod> mods, InstanceMods.Mod self, String depId,
                                       String need, String loader, String game) {
        if (depId == null || need == null) return null;
        String id = depId.toLowerCase(Locale.ROOT);
        for (InstanceMods.Mod o : mods) {
            if (o == self || !o.enabled) continue;
            for (DepRanges.Cond c : DepRanges.of(ModInfo.of(o.file), o.file, loader, game)) {
                if (c.id != null && c.id.toLowerCase(Locale.ROOT).equals(id) && Boolean.FALSE.equals(c.accepts(need))) return c;
            }
        }
        return null;
    }

    /**
     * Знайти і виправити (мережа: викликати не з потоку інтерфейсу). Повертає описи виправленого («byg 1.1.6 ->
     * 1.3.4»); що виправити не вдалось, лише в журналі. Без інтернету: порожньо, гра запускається як є.
     * <p>
     * 25.11.2026 (тікет #122): ставиться не найновіша версія залежності, а перша, якої досить ({@code need}) і яка йде під
     * завантажувач збірки ({@link ModUpdates#apply(ModUpdates.Update, String, String[], List, List, String)}): найновіша
     * може вимагати ще новіший завантажувач чи інші моди, і гра впаде вже через неї. Зроблене пишеться в
     * {@link AutoFixLog}: поки гра після нього жодного разу не закрилась без вильоту, лаунчер сам більше нічого не
     * міняє (інакше кожен запуск оновлював би наступний мод по ланцюжку), а відкочене гравцем не повторює.
     */
    public static List<String> fixBeforeLaunch(Instance instance) {
        return fix(instance, false);
    }

    /**
     * 01.12.2026: {@code force} для «Помічника» («Лагодити збірку»): гравець сам натиснув, тож не чекаємо чистого
     * закриття гри після попереднього автовиправлення і не пропускаємо відкочене раніше (знімок помічника все одно є).
     */
    public static List<String> fix(Instance instance, boolean force) {
        List<String> done = new ArrayList<String>();
        List<Problem> problems;
        try {
            problems = find(instance);
        } catch (RuntimeException e) {
            log.info("Mod version check failed: " + e);
            return done;
        }
        if (problems.isEmpty()) return done;
        for (Problem p : problems) log.info("Mod version problem: " + p);
        if (!force && AutoFixLog.unconfirmed(instance)) {
            log.info("Mod version fix skipped: the previous auto-fix was not followed by a clean game exit");
            return done;
        }
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        if (game == null || loaders == null || loaders.length == 0) return done;
        List<Problem> todo = new ArrayList<Problem>();
        for (Problem p : problems) {
            if (!force && AutoFixLog.declined(instance, p.dep, p.need)) log.info("Mod version fix declined earlier: " + p.dep + " >= " + p.need);
            else todo.add(p);
        }
        if (todo.isEmpty()) return done;
        for (java.util.Iterator<Problem> it = todo.iterator(); it.hasNext(); ) {
            Problem p = it.next();
            if (!p.bundled) continue;
            it.remove();
            if (!ModLock.allow(p.file)) continue;
            for (InstanceMods.Mod m : InstanceMods.list(instance)) {
                if (!m.enabled || !m.file.equals(p.file)) continue;
                try {
                    InstanceMods.setEnabled(instance, m, false);
                    done.add(p.dep + " " + p.have + " → " + p.need);
                    log.info("Mod version fixed: " + m.name + " turned off, " + p.by + " carries a newer one inside");
                } catch (java.io.IOException e) {
                    log.info("Mod version fix failed for " + m.name + ": " + e);
                }
            }
        }
        if (todo.isEmpty()) return done;
        List<File> files = new ArrayList<File>();
        for (Problem p : todo) files.add(p.file);
        Map<File, ModUpdates.Update> updates = ModUpdates.check(files, game, loaders);
        List<AutoFixLog.Fix> fixes = new ArrayList<AutoFixLog.Fix>();
        for (Problem p : todo) {
            ModUpdates.Update u = updates.get(p.file);
            if (u == null || tooOld(u, p, game, loaders)) {
                // 16.12.2026 (гаммер: «де щось шукається на модрінті, і якщо на модрінті не знайшлось, має шукатись на
                // курсфорджі»): мод є на Modrinth, але новішої чи досить нової версії там немає: та сама спроба на
                // CurseForge (ModUpdates.check питає CurseForge лише про моди, яких Modrinth не знає)
                ModUpdates.Update cf = null;
                try {
                    cf = ModUpdates.checkCurse(java.util.Collections.singletonList(p.file), game, loaders).get(p.file);
                } catch (java.io.IOException e) {
                    log.info("CurseForge check for " + p.dep + " failed: " + e.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                if (cf != null && !tooOld(cf, p, game, loaders)) {
                    log.info(p.dep + ": " + (u == null ? "no newer version on Modrinth" : "Modrinth " + u.versionNumber + " too old")
                            + ", CurseForge " + cf.versionNumber);
                    u = cf;
                } else {
                    // 29.12.2026, і навпаки: мод з CurseForge, а досить нова версія лише на Modrinth
                    ModUpdates.Update mr = null;
                    try {
                        ModUpdates.Update known = u != null && u.cf != null ? u : cf;
                        if (known != null) mr = ModUpdates.other(known, game, loaders);
                        else if (u == null) mr = ModUpdates.onModrinth(p.file, game, loaders);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    if (mr == null || tooOld(mr, p, game, loaders)) {
                        log.info("No new enough " + p.dep + " (>= " + p.need + ") on Modrinth or CurseForge for " + game + " " + String.join(",", loaders));
                        continue;
                    }
                    log.info(p.dep + ": too old on CurseForge, Modrinth " + mr.versionNumber);
                    u = mr;
                }
            }
            if (!ModLock.allow(p.file)) {
                if (!force) AutoFixLog.decline(instance, p.dep, p.need);
                continue;
            }
            try {
                List<String> missing = new ArrayList<String>(), conflicts = new ArrayList<String>();
                File nf = ModUpdates.apply(u, game, loaders, missing, conflicts, p.need);
                String to = ModInfo.of(nf).version != null ? ModInfo.of(nf).version : u.versionNumber;
                done.add(p.dep + " " + p.have + " → " + to);
                fixes.add(new AutoFixLog.Fix(p.dep, p.need, p.have, to, nf));
                log.info("Mod version fixed: " + p.file.getName() + " -> " + nf.getName() + " (" + p.by + " needs " + p.need + ")");
            } catch (Exception e) {
                log.info("Mod version fix failed for " + p.file.getName() + ": " + e);
            }
        }
        AutoFixLog.record(instance, fixes);
        return done;
    }

    /** Номер версії на сайті не завжди той, що в jar, тож «замала» лише тоді, коли він явно старший за потрібну. */
    private static boolean tooOld(ModUpdates.Update u, Problem p, String game, String[] loaders) {
        return Character.isDigit(u.versionNumber.isEmpty() ? 'x' : u.versionNumber.charAt(0))
                && compare(strip(u.versionNumber, game), strip(p.need, game), maven(loaders[0].toLowerCase(Locale.ROOT))) < 0;
    }

    /**
     * 01.12.2026 (тест помічника, Create Cosmos): чи версія {@code have} точно старша за потрібну. Лише коли так і за
     * повним рядком (так порівнює сам Forge: «1.20.1-1.2.8» для нього не менше за «1.20.1», і гра йде), і без версії гри
     * спереду (наша оцінка). Chopper's Delight пише для farmersdelight діапазон «[1.20.1,1.21)», тобто версію гри, а не
     * мода: без першої умови «1.2.8» виходило старшим за «1.20.1».
     */
    static boolean older(String have, String need, String game) {
        return older(have, need, game, null);
    }

    /**
     * 02.12.2026 (тікет #189, NeoForge 1.21.1: «Create Aquatic Ambitions потребує kubejs версії 2101.7.2 або новішої, а
     * стоїть 2101.7.2-build.381», гра при цьому йде): з {@code loader} Forge чи NeoForge порівнюємо так, як вони
     * ({@link #compare(String, String, boolean)} з {@code maven}).
     */
    static boolean older(String have, String need, String game, String loader) {
        return older(have, need, game, maven(loader));
    }

    /** 14.12.2026: {@code mv} так, як порівнює той, хто записав вимогу: Maven (Forge, NeoForge) чи semver (Fabric, Quilt). */
    static boolean older(String have, String need, String game, boolean mv) {
        return compare(noV(have), noV(need), mv) < 0 && compare(strip(have, game), strip(need, game), mv) < 0;
    }

    /** Forge і NeoForge перевіряють версії залежностей через Maven ({@code ComparableVersion}), Fabric і Quilt через semver. */
    static boolean maven(String loader) {
        return "forge".equals(loader) || "neoforge".equals(loader);
    }

    private static String noV(String v) {
        v = v == null ? "" : v.trim();
        return v.startsWith("v") || v.startsWith("V") ? v.substring(1) : v;
    }

    /** «1.16.5-4.0.1» при грі 1.16.5 -> «4.0.1»: багато модів пишуть версію гри перед своєю. */
    static String strip(String v, String game) {
        if (v == null) return "";
        v = v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        if (game != null) {
            for (String sep : new String[]{"-", "+", "_"}) {
                // 24.12.2026 (тікет #651): Immersive Weathering пише «1.18.2-1.18.2-3.0.3», і решта «1.18.2-3.0.3» виходила
                // старшою за потрібну «3.0». Вдруге прибирається лише та сама версія гри
                while (v.startsWith(game + sep + game + sep)) v = v.substring(game.length() + 1);
                if (v.startsWith(game + sep) && v.length() > game.length() + 1) return v.substring(game.length() + 1);
                if (v.startsWith("mc" + game + sep)) return v.substring(game.length() + 3);
            }
        }
        // 01.12.2026 (тест помічника, Create Cosmos на 1.20.1): префікс іншої версії гри теж. Chefs Delight вимагає
        // farmersdelight «1.20-1.2», Origins++ origins «1.19.2-1.7.1.7»: без цього «1.2.8» порівнювалось з «1.20-1.2» і
        // виходило «стара»
        java.util.regex.Matcher mc = MC_PREFIX.matcher(v);
        if (mc.find()) return v.substring(mc.end());
        return v;
    }

    /** Версія гри перед версією мода: «1.20-», «mc1.19.2_», «1.21.1+», «26.1-»; далі обов'язково цифра. */
    private static final java.util.regex.Pattern MC_PREFIX = java.util.regex.Pattern.compile(
            "^(?:mc)?(?:1\\.(?:[7-9]|1\\d|2\\d)(?:\\.\\d{1,2})?|2\\d\\.\\d{1,2}(?:\\.\\d{1,2})?)[-+_](?=\\d)",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Порівняння версій як у Maven і semver: числа за значенням, «1.0» = «1.0.0», «1.0-beta» менше за «1.0»,
     * «1.0.1» більше за «1.0-rc». Мітки збірки після «+» не враховуються.
     */
    public static int compare(String a, String b) {
        return compare(a, b, false);
    }

    /**
     * 02.12.2026 (тікет #189): {@code maven} так, як Forge і NeoForge ({@code ComparableVersion}): передреліз лише
     * alpha, beta, milestone, rc (cr) і snapshot, будь-яка інша мітка ({@code build}, {@code pre}, {@code dev}) йде ПІСЛЯ
     * релізу, тож «2101.7.2-build.381» не менша за «2101.7.2». Без {@code maven} {@link #PRE} (і {@code build},
     * {@code pre}, {@code dev} передрелізи, як у semver Fabric).
     */
    static int compare(String a, String b, boolean maven) {
        java.util.Set<Object> pre = maven ? PRE_MAVEN : PRE;
        List<Object> x = tokens(a, maven), y = tokens(b, maven);
        int n = Math.max(x.size(), y.size());
        for (int i = 0; i < n; i++) {
            Object p = i < x.size() ? x.get(i) : null, q = i < y.size() ? y.get(i) : null;
            int c = compareToken(p, q, pre);
            if (c != 0) return c;
        }
        return 0;
    }

    private static int compareToken(Object p, Object q, java.util.Set<Object> pre) {
        if (p == null && q == null) return 0;
        // 13.12.2026 (тікет #403): «0.9.3-» у Fabric це найменший передреліз 0.9.3: нижче за будь-яку мітку і за реліз
        if (LOWEST.equals(p) || LOWEST.equals(q)) return LOWEST.equals(p) ? (LOWEST.equals(q) ? 0 : -1) : 1;
        // бракує частини: «1.0» проти «1.0.0» рівні, проти «1.0.1» менше, проти «1.0-beta» більше; проти «1.0-forge»
        // чи «5.8.5p6» менше: як у Maven (так порівнює і Forge), невідома мітка це не передреліз, а щось після релізу
        if (p == null) return q instanceof Long ? (((Long) q) == 0 ? 0 : -1) : pre.contains(q) ? 1 : -1;
        if (q == null) return p instanceof Long ? (((Long) p) == 0 ? 0 : 1) : pre.contains(p) ? -1 : 1;
        if (p instanceof Long && q instanceof Long) return Long.compare((Long) p, (Long) q);
        if (p instanceof Long) return 1; // число новіше за мітку (1.0.1 > 1.0-rc)
        if (q instanceof Long) return -1;
        return ((String) p).compareTo((String) q);
    }

    /** Мітки передрелізу (менші за реліз); решта міток (forge, p, sp, final) не менші. */
    private static final java.util.Set<Object> PRE = new java.util.HashSet<Object>(java.util.Arrays.<Object>asList(
            "alpha", "a", "beta", "b", "milestone", "m", "rc", "cr", "pre", "snapshot", "dev", "build"));

    /** Передрелізи Maven ({@code ComparableVersion}, так рахують Forge і NeoForge); решта міток після релізу. */
    private static final java.util.Set<Object> PRE_MAVEN = new java.util.HashSet<Object>(java.util.Arrays.<Object>asList(
            "alpha", "a", "beta", "b", "milestone", "m", "rc", "cr", "snapshot"));

    /**
     * 23.12.2026 (тікети #597, #598, Forge 1.19.2: «Connectedness потребує reforgium 1.0.12 або новішої, а стоїть 1.0.12a»,
     * гра при цьому йде): літера a, b чи m це alpha, beta, milestone, лише коли за нею цифра («1.0a1»); сама по собі
     * («1.6.9a») вона йде ПІСЛЯ 1.6.9 (звірено з {@code ComparableVersion} самого Maven). У semver так само, якщо
     * літера стоїть одразу за цифрою, а «1.0.0-a» лишається передрелізом.
     */
    private static List<Object> tokens(String v, boolean maven) {
        List<Object> out = new ArrayList<Object>();
        if (v == null) return out;
        int plus = v.indexOf('+');
        if (plus > 0) v = v.substring(0, plus);
        StringBuilder cur = new StringBuilder();
        int kind = 0; // 1 цифри, 2 літери
        for (int i = 0; i <= v.length(); i++) {
            char c = i < v.length() ? Character.toLowerCase(v.charAt(i)) : '.';
            int k = Character.isDigit(c) ? 1 : Character.isLetter(c) ? 2 : 0;
            if (k != kind || k == 0) {
                if (cur.length() > 0) {
                    if (kind == 1) {
                        try {
                            out.add(Long.parseLong(cur.length() > 18 ? cur.substring(0, 18) : cur.toString()));
                        } catch (NumberFormatException e) {
                            out.add(0L);
                        }
                    } else {
                        String w = cur.toString();
                        int before = i - w.length() - 1;
                        boolean late = k != 1 && (w.equals("a") || w.equals("b") || w.equals("m"))
                                && (maven || before >= 0 && Character.isDigit(v.charAt(before)));
                        out.add(late ? w + LATE : w);
                    }
                }
                cur.setLength(0);
                kind = k;
            }
            if (k != 0) cur.append(c);
        }
        // хвостові нулі не значать нічого: 1.0.0 = 1
        while (!out.isEmpty() && Long.valueOf(0L).equals(out.get(out.size() - 1))) out.remove(out.size() - 1);
        // 13.12.2026 (тікет #403): Iris вимагає sodium «>=0.9.3-», і 0.9.3-beta.5 вважалась старшою: «0.9.3-» = 0.9.3 і
        // найменша мітка ({@link #LOWEST}), тож підходить будь-яка 0.9.3, разом з бетами
        if (v.trim().endsWith("-") && !out.isEmpty()) out.add(LOWEST);
        return out;
    }

    /** Мітка нижча за будь-яку іншу і за реліз: хвіст «-» у версії («0.9.3-»). */
    private static final String LOWEST = "";
    /** Позначка літери після релізу («1.6.9a»), щоб вона не збіглась з передрелізом {@link #PRE}. */
    private static final String LATE = "~";
}
