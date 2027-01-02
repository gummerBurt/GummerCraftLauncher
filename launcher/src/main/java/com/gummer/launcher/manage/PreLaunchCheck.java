/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 17.11.2026 ~23:30 (власник: «перевірка перед запуском: однакові моди двічі в одній збірці, нестача залежностей, мод
 * не під той завантажувач ... так, го»). Без мережі, з кешу {@link ModInfo}: що з увімкнених модів не дасть грі
 * запуститись. Застаріла версія залежності тут не рахується: її сам ставить {@link ModVersionFix} до цієї перевірки.
 */
public final class PreLaunchCheck {

    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(PreLaunchCheck.class.getName());

    public enum Kind { DUPLICATE, WRONG_LOADER, WRONG_GAME, INCOMPATIBLE, MISSING, WRONG_DEP }

    /** Одна проблема: що сказати гравцю і які файли вимкнути, щоб її прибрати. */
    public static final class Issue {
        public final Kind kind;
        /** Назва мода, якого стосується проблема. */
        public final String mod;
        /** Деталь: файли дублікатів, завантажувачі мода, яких модів бракує. */
        public final String detail;
        /** Ще одна деталь для тексту: версія гри збірки (WRONG_GAME). */
        public String extra = "";
        public final List<InstanceMods.Mod> disable = new ArrayList<InstanceMods.Mod>();
        /** 19.12.2026 (тікет #508): DUPLICATE: звичайний Fabric API поруч з Quilted Fabric API ({@link #dropFabricApi}). */
        public boolean fabricApi;
        /**
         * 09.12.2026 (тікети #321, #322): MISSING: потрібний мод у збірці є, але вимкнений (гравець вимкнув Sodium, а Iris
         * без нього не працює). «Помічник» вмикає їх замість того, щоб качати ще раз.
         */
        public final List<InstanceMods.Mod> enable = new ArrayList<InstanceMods.Mod>();
        /**
         * 26.11.2026: INCOMPATIBLE: мод, який оголосив несумісність саме з версіями (не «з усіма»), або null. Тоді
         * {@link CompatFix} може поставити іншу версію одного з двох замість вимкнення.
         */
        public InstanceMods.Mod by;
        /**
         * 01.12.2026: INCOMPATIBLE: другий мод пари (той, що лишається увімкненим), або null. Для «Помічника»: гравець
         * сам вибирає, який з двох лишити (власник схвалив 01.12).
         */
        public InstanceMods.Mod other;

        Issue(Kind kind, String mod, String detail) {
            this.kind = kind;
            this.mod = mod;
            this.detail = detail;
        }
    }

    private PreLaunchCheck() {
    }

    /** Завантажувач збірки (fabric, quilt, forge, neoforge) або null: збірка без модів гравця, перевірка не потрібна. */
    static String loaderOf(Instance i) {
        if (i == null || i.isVanilla() || InstanceMods.packModsLocked(i)) return null;
        String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, i);
        return l == null || l.length == 0 ? null : l[0].toLowerCase(Locale.ROOT);
    }

    /** Чи завантажить завантажувач збірки jar з такими описами. Без опису (бібліотека) вважаємо, що так. */
    static boolean fits(Set<String> jar, String loader, boolean connector) {
        if (jar.isEmpty() || jar.contains(loader)) return true;
        if ("quilt".equals(loader) && jar.contains("fabric")) return true; // Quilt вантажить Fabric-моди
        if ("neoforge".equals(loader) && jar.contains("forge")) return true; // NeoForge 1.20.1 і багато портів
        if (connector && ("forge".equals(loader) || "neoforge".equals(loader)) && jar.contains("fabric")) return true; // Sinytra Connector
        return false;
    }

    /** Sinytra Connector (Fabric-моди на Forge / NeoForge): за id чи назвою файлу (його jar без звичного опису). */
    public static boolean isConnector(File file, ModInfo mi) {
        return mi.provides.contains("connector") || file.getName().toLowerCase(Locale.ROOT).startsWith("connector-");
    }

    /** Завантажувач збірки для перевірки або null (див. {@link #loaderOf}). */
    public static String loader(Instance i) {
        return loaderOf(i);
    }

    /**
     * Чи перевіряти «бракує обов'язкового мода» для цього jar. 18.11.2026: ті самі правила і для списку модів у вікні
     * «Збірка» (там з Connector було хибне «Не запуститься без: fabric-api»). З Connector ні для Fabric-модів: їхні
     * залежності дає сам Connector і Forgified Fabric API. 02.12.2026 (власник: «Цього помічник не побачив», NeoForge
     * 1.21.1, cruisemissiles без geckolib, гра впала на завантаженні): і для Forge та NeoForge, бо {@link ModInfo} тепер
     * читає вкладені моди (META-INF/jarjar) і всі [[mods]] jar; залежності брати {@link ModInfo#dependsFor}. Старий
     * mcmod.info (1.12 і раніше) не перевіряється: id там ненадійні
     */
    public static boolean checkDepends(String loader, ModInfo mi, boolean connector) {
        if (loader == null) return false;
        if (connector && !mi.loaders.contains(loader)) return false;
        if ("fabric".equals(loader) || "quilt".equals(loader)) return true;
        return ("forge".equals(loader) || "neoforge".equals(loader)) && !mi.loaders.contains("mcmod")
                && (mi.loaders.contains("forge") || mi.loaders.contains("neoforge"));
    }

    /** 02.12.2026: рядок виводу гри «дійшла до головного меню» (як у пробному запуску, {@link TrialLaunch}). */
    public static boolean gameMenuLine(String line) {
        return TrialLaunch.isMenu(line);
    }

    /** 02.12.2026: рядок виводу гри «екран помилок модів, до меню не дійде» (як у пробному запуску). */
    public static boolean gameStuckLine(String line) {
        return TrialLaunch.isStuck(line);
    }

    public static List<Issue> find(Instance instance) {
        List<Issue> out = new ArrayList<Issue>();
        String loader = loaderOf(instance);
        if (loader == null) return out;
        Map<InstanceMods.Mod, ModInfo> info = new LinkedHashMap<InstanceMods.Mod, ModInfo>();
        boolean connector = false;
        // 01.12.2026 (власник: «помічник наш фолспозитив часто ловить», ATM10 і вчора CustomSkinLoader): моди, які поставив
        // сам модпак і які не мінялись, автор модпака вже перевірив разом, і гра з ними йде. Їх не називаємо «не для цієї
        // версії гри», «не для цього завантажувача», дублікатами. Мод, доданий чи оновлений гравцем (інше ім'я файлу),
        // перевіряється як раніше. Після вильоту (відмітка Помічника) довіра знімається для несумісних пар і версій
        // залежностей; «бракує мода» з 13.12.2026 без довіри взагалі (див. нижче)
        List<InstanceMods.Mod> all = InstanceMods.list(instance);
        Set<String> packPaths = packMods(instance);
        Set<InstanceMods.Mod> trusted = new HashSet<InstanceMods.Mod>();
        for (InstanceMods.Mod m : all) {
            String p = ("mods/" + m.name).toLowerCase(Locale.ROOT);
            if (m.enabled && packPaths.contains(p)) trusted.add(m);
        }
        for (InstanceMods.Mod m : all) {
            if (!m.enabled) continue;
            ModInfo mi = ModInfo.of(m.file);
            info.put(m, mi);
            // Sinytra Connector (Fabric-моди на Forge / NeoForge): за id чи назвою файлу (його jar без звичного опису)
            if (isConnector(m.file, mi)) connector = true;
        }
        Set<InstanceMods.Mod> off = new HashSet<InstanceMods.Mod>();
        // 1. не під той завантажувач
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            ModInfo mi = e.getValue();
            if (trusted.contains(e.getKey()) || fits(mi.loaders, loader, connector)) continue;
            Issue is = new Issue(Kind.WRONG_LOADER, mi.name, String.join(", ", mi.loaders));
            is.disable.add(e.getKey());
            out.add(is);
            off.add(e.getKey());
        }
        // 1б. 19.11.2026 (власник: «Мод не під ту версію Minecraft. -- давай»): умова версії гри з опису мода, за правилами
        // самого завантажувача (McRange). Лише точне «не підходить»: незвичну умову (снапшоти, літери) пропускаємо. Мод
        // під інший завантажувач (Connector) і jar під кілька завантажувачів у Forge-збірці (опис читається з боку Fabric)
        // не перевіряються
        String game = ModrinthBrowse.gameVersionOf(instance);
        // 20.12.2026 (тікет #521): залежності, які автор модпака змінив сам
        FabricOverrides over = FabricOverrides.of(instance, loader);
        if (McRange.parse(game) != null) {
            boolean fabricLike = "fabric".equals(loader) || "quilt".equals(loader);
            boolean forgeLike = "forge".equals(loader) || "neoforge".equals(loader);
            for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
                if (off.contains(e.getKey()) || trusted.contains(e.getKey())) continue;
                ModInfo mi = e.getValue();
                Boolean ok = null;
                String want = null;
                if (fabricLike && mi.loaders.contains("fabric") && !mi.mcFabric.isEmpty() && !over.changed(mi, "depends", "minecraft")) {
                    ok = McRange.fabric(mi.mcFabric, game);
                    // 01.12.2026: «>=1.21-» (мінус у Fabric означає «і передрелізи») гравцю показуємо як «>=1.21»
                    want = String.join(" | ", mi.mcFabric).replaceAll("(\\d)-(?=\\s|$)", "$1");
                } else if (forgeLike && (mi.loaders.contains("forge") || mi.loaders.contains("neoforge"))
                        && !mi.forLoader(loader, game).mcMaven.isEmpty()) {
                    ok = Boolean.TRUE;
                    // 01.12.2026: умова з того опису, який читає саме цей завантажувач (Forge: mods.toml)
                    for (String r : mi.forLoader(loader, game).mcMaven) {
                        Boolean x = McRange.mavenGame(r, game, loader);
                        if (x == null) ok = null;
                        else if (!x) {
                            ok = Boolean.FALSE;
                            want = r;
                            break;
                        }
                    }
                }
                // 11.12.2026 (тікет #328: appleskin-fabric-mc1.21.3-3.0.6.jar у грі 1.21.1, умова мода широка і 1.21.1
                // приймає, а гра падала з NoSuchMethodError): умова «так», але версія гри в назві файлу чи у версії мода
                // новіша за гру тієї ж лінійки (1.21.3 у 1.21.1). Лише з однозначним тегом, лише новіша: старіші моди
                // на новішій грі часто працюють, а новіший мод звертається до того, чого в старій грі ще немає
                // 12.12.2026 (тікети #375-#377): ImmediatelyFast-Fabric-1.5.5+1.20.4.jar сам пише «>=1.20 <=1.20.4» (один jar
                // на всю лінійку, Modrinth теж дає його для 1.20.1), а правило бачило «1.20.4» у назві і казало «не для 1.20.1».
                // Помічник «ставив версію під збірку», Modrinth давав той самий файл, і так на кожному запуску. Назва файлу
                // важить лише тоді, коли умова мода відкрита згори (#328: «>=1.21»), а не коли автор сам указав верхню межу
                boolean openTop = fabricLike ? openTop(mi.mcFabric, null) : openTop(null, mi.forLoader(loader, game).mcMaven);
                if (Boolean.TRUE.equals(ok) && openTop) {
                    String tag = com.gummer.launcher.crash.CrashAnalyzer.mcTag(mi.version);
                    if (tag == null) tag = com.gummer.launcher.crash.CrashAnalyzer.fileGameTag(e.getKey().name);
                    if (newerSameLine(tag, game)) {
                        ok = Boolean.FALSE;
                        want = tag;
                    }
                }
                // 15.12.2026 (тікет #418): у збірку 1.12.2 скопійовано сім модів для 1.20.1 і 1.20.6, «Помічник» назвав лише
                // FallingTree. Старий Forge нового опису (mods.toml) не читає, тож для гри до 1.13 досить цього опису і версії
                // гри в назві файлу
                if (!Boolean.FALSE.equals(ok) && forgeLike) {
                    String tag = modernTag(e.getKey().name, game);
                    if (tag != null && hasModsToml(e.getKey().file)) {
                        ok = Boolean.FALSE;
                        want = tag;
                    }
                }
                if (ok == null || ok) continue;
                Issue is = new Issue(Kind.WRONG_GAME, mi.name, want);
                is.extra = game;
                is.disable.add(e.getKey());
                out.add(is);
                off.add(e.getKey());
            }
        }
        // 2а. 19.12.2026 (тікет #508, Quilt 1.20.1): Quilted Fabric API (QSL) сам є Fabric API, і звичайний Fabric API поруч
        // з ним Quilt Loader не пускає («Duplicate mandatory mod ids [fabric-api, fabric]»). id різні, тож пошук дублів
        // нижче їх не бачив. Лишається QFAPI: моди Fabric з ним працюють, а моди Quilt без нього ні. Довіри модпаку тут
        // немає: з такою парою гра не запускається ніколи
        if ("quilt".equals(loader)) {
            List<InstanceMods.Mod> live = new ArrayList<InstanceMods.Mod>();
            for (InstanceMods.Mod m : info.keySet()) if (!off.contains(m)) live.add(m);
            InstanceMods.Mod quilted = quiltedApi(live);
            List<InstanceMods.Mod> plain = quilted == null ? new ArrayList<InstanceMods.Mod>() : plainFabricApi(live);
            if (!plain.isEmpty()) {
                StringBuilder files = new StringBuilder(quilted.file.getName());
                for (InstanceMods.Mod m : plain) files.append(", ").append(m.file.getName());
                Issue is = new Issue(Kind.DUPLICATE, info.get(plain.get(0)).name, files.toString());
                is.fabricApi = true;
                is.disable.addAll(plain);
                off.addAll(plain);
                out.add(is);
            }
        }
        // 2. той самий мод двічі: лишається новіша версія
        Map<String, List<InstanceMods.Mod>> byId = new LinkedHashMap<String, List<InstanceMods.Mod>>();
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            if (off.contains(e.getKey()) || e.getValue().id == null) continue;
            // 18.11.2026 (власник: «на скріні відверта брехня - це не однакові моди, і якщо їх вимкнути, збірка не
            // запускається»): у Grand Theft Warzone (1.12.2) BasicsAddon і PTRLib обидва з шаблонним id «examplemod», а
            // ACsGuis у mcmod.info має id «sqript». За старим mcmod.info дублікати не шукаються взагалі
            if (e.getValue().loaders.contains("mcmod") || "examplemod".equalsIgnoreCase(e.getValue().id)) continue;
            String id = sameMod(e.getValue().id.toLowerCase(Locale.ROOT));
            if (!byId.containsKey(id)) byId.put(id, new ArrayList<InstanceMods.Mod>());
            byId.get(id).add(e.getKey());
        }
        for (List<InstanceMods.Mod> same : byId.values()) {
            if (same.size() < 2 || trusted.containsAll(same)) continue;
            InstanceMods.Mod keep = same.get(0);
            for (InstanceMods.Mod m : same) {
                String a = loaderVersion(info.get(m), loader, game), b = loaderVersion(info.get(keep), loader, game);
                int c = a != null && b != null ? ModVersionFix.compare(a, b) : 0;
                // 01.12.2026: версії однакові: лишається не «копія» (copy, «Копія», «(1)»), далі той, що лежить у збірці
                // довше (у пробі «Помічника» лишалась «appleskin-copy.jar», а вимикався оригінал)
                if (c == 0 && looksCopy(m.file) != looksCopy(keep.file)) {
                    if (looksCopy(keep.file)) keep = m;
                } else if (c > 0 || c == 0 && m.file.lastModified() < keep.file.lastModified()) {
                    keep = m;
                }
            }
            StringBuilder files = new StringBuilder();
            for (InstanceMods.Mod m : same) files.append(files.length() > 0 ? ", " : "").append(m.file.getName());
            Issue is = new Issue(Kind.DUPLICATE, info.get(keep).name, files.toString());
            for (InstanceMods.Mod m : same) {
                if (m == keep) continue;
                is.disable.add(m);
                off.add(m);
            }
            out.add(is);
        }
        // 2а. 01.01.2027 (тікет #802): два MixinBooter: гра 1.12.2 падає ще до вікна (flushCrashes кличеться двічі). Лишається
        // той, що лежить у збірці довше: з ним її зібрав автор, а другий докачав лаунчер
        if (LegacyDeps.applies(game, loader)) {
            List<InstanceMods.Mod> boot = new ArrayList<InstanceMods.Mod>();
            for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
                if (!off.contains(e.getKey()) && "MixinBooter".equals(e.getValue().name) && e.getValue().provides.contains("mixinbooter")) boot.add(e.getKey());
            }
            if (boot.size() > 1) {
                InstanceMods.Mod keep = boot.get(0);
                for (InstanceMods.Mod m : boot) if (m.file.lastModified() < keep.file.lastModified()) keep = m;
                StringBuilder files = new StringBuilder();
                for (InstanceMods.Mod m : boot) files.append(files.length() > 0 ? ", " : "").append(m.file.getName());
                Issue is = new Issue(Kind.DUPLICATE, "MixinBooter", files.toString());
                boot.remove(keep);
                is.disable.addAll(boot);
                off.addAll(boot);
                out.add(is);
            }
        }
        // 2б. 19.11.2026 (власник: «Несумісні пари модів. -- теж імба, давай»): мод сам оголосив себе несумісним з іншим
        // (Fabric breaks, NeoForge incompatible), і такий мод стоїть: завантажувач гру не запустить. Вимикається той, з
        // яким несумісно (Sodium «ламає» OptiFabric: вимкнути OptiFabric). Плюс OptiFine, який сам нічого не оголошує, з
        // модами, що замінюють його рендер (Sodium, Embeddium, Rubidium, Iris, Oculus): вимикається OptiFine
        // 02.12.2026 (тікет #194): збірка вже вилетіла (відмітка помічника): «автор модпака перевірив їх разом» не
        // справдилось, тож несумісність, яку мод оголосив сам, показується і для пари з модпака. Завантажувач з такою
        // парою гру не запускає, і в #194 саме вона давала «Причину визначити не вдалося»
        boolean crashed = new File(instance.peekContentDir(), BuildDoctor.LAST_CRASH).isFile();
        incompatible(info, off, out, crashed ? new HashSet<InstanceMods.Mod>() : trusted, loader, game, over);
        // 2в. 03.12.2026 (тікет #199): залежність стоїть, але не тієї версії, яку мод вимагає (Iris 1.6.11 хоче Sodium рівно
        // 0.5.3, а стоїть 0.4.10). Завантажувач таку гру не запустить. «Надто стару» оновлює сам ModVersionFix
        wrongDep(info, off, out, crashed ? new HashSet<InstanceMods.Mod>() : trusted, loader, game, ModVersionFix.applies(instance), over);
        // 3. бракує обов'язкового мода (серед того, що лишиться увімкненим)
        Set<String> have = new HashSet<String>();
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) if (!off.contains(e.getKey())) have.addAll(e.getValue().provides);
        for (java.io.File f : InstanceMods.versionMods(instance)) have.addAll(ModInfo.of(f).provides); // 23.12.2026 (тікет #594)
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            // 13.12.2026 (гаммер: «в "моди" пише, що бракує мода, про це мав би писати і сам помічник - інформація вже є,
            // і вона достовірна»): та сама перевірка, що на вкладці «Моди» (InstanceManageDialog.updateDependencyWarnings:
            // checkDepends, depends, provides увімкнених), без довіри модпаку. Раніше моди модпака пропускались, поки
            // нічого з модпака не вимкнено і не було вильоту, і вкладка «Моди» писала «Не запуститься без: mezz_config»,
            // а Помічник був зелений
            if (off.contains(e.getKey())) continue;
            List<String> miss = new ArrayList<String>();
            InstanceMods.Mod ngt = null;
            if (isRtm(e.getKey().file)) {
                boolean on = false;
                for (InstanceMods.Mod m : all) {
                    if (!hasEntry(m.file, NGT_CLASS)) continue;
                    if (m.enabled) on = true;
                    else ngt = m;
                }
                if (!on) miss.add("ngtlib");
            }
            // 29.12.2026 (тікет #753): coremod без MixinBooter валить гру 1.12.2 ще до вікна
            if (needsBooter(e.getValue(), loader, game) && !have.contains("mixinbooter")) miss.add("mixinbooter");
            // Collective у Forge-збірці «вимагав» fabric: хибна тривога гірша за пропуск
            boolean declared = checkDepends(loader, e.getValue(), connector);
            if (!declared && miss.isEmpty()) continue;
            if (declared) for (String d : over.depends(e.getValue(), e.getValue().dependsFor(loader, game))) if (!have.contains(d)) miss.add(d);
            // 09.12.2026 (тікети #321, #322): Iris на NeoForge не оголошує Sodium обов'язковим, а без нього падає ще на старті
            for (String d : impliedDeps(e.getValue(), loader)) if (!have.contains(d) && !miss.contains(d)) miss.add(d);
            if (miss.isEmpty()) continue;
            Issue is = new Issue(Kind.MISSING, e.getValue().name, String.join(", ", miss));
            is.disable.add(e.getKey());
            if (ngt != null && miss.contains("ngtlib")) is.enable.add(ngt);
            // 09.12.2026: те, чого бракує, лежить у збірці вимкненим: увімкнути, а не качати
            for (InstanceMods.Mod m : all) {
                if (m.enabled) continue;
                java.util.Set<String> p = ModInfo.of(m.file).provides;
                for (String d : miss) {
                    if (p.contains(d)) {
                        is.enable.add(m);
                        break;
                    }
                }
            }
            out.add(is);
        }
        return out;
    }

    /** Увімкнений Quilted Fabric API (qfapi-..._qsl-...jar) або null. */
    private static InstanceMods.Mod quiltedApi(List<InstanceMods.Mod> mods) {
        for (InstanceMods.Mod m : mods) if (m.enabled && "quilted_fabric_api".equalsIgnoreCase(ModInfo.of(m.file).id)) return m;
        return null;
    }

    /** Увімкнені звичайні Fabric API (до 0.59 мод мав id «fabric»). */
    private static List<InstanceMods.Mod> plainFabricApi(List<InstanceMods.Mod> mods) {
        List<InstanceMods.Mod> out = new ArrayList<InstanceMods.Mod>();
        for (InstanceMods.Mod m : mods) {
            String id = ModInfo.of(m.file).id;
            if (m.enabled && ("fabric-api".equalsIgnoreCase(id) || "fabric".equalsIgnoreCase(id))) out.add(m);
        }
        return out;
    }

    /**
     * 19.12.2026 (тікет #508): у збірці Quilt є Quilted Fabric API, тож звичайний Fabric API вимкнути. Викликають ті, хто
     * щойно встановив мод з QFAPI у залежностях («Гра з другом», набори), і лише коли все встановилось: до того відкат
     * рахує нові файли теки й видалив би вимкнений Fabric API гравця.
     */
    public static int dropFabricApi(Instance instance) {
        if (!"quilt".equals(loaderOf(instance))) return 0;
        List<InstanceMods.Mod> all = InstanceMods.list(instance);
        if (quiltedApi(all) == null) return 0;
        int n = 0;
        for (InstanceMods.Mod m : plainFabricApi(all)) {
            try {
                InstanceMods.setEnabled(instance, m, false);
                n++;
                log.info("Fabric API " + m.name + " turned off in " + instance.getName() + ": Quilted Fabric API already provides it");
            } catch (java.io.IOException e) {
                log.warning("Cannot turn off " + m.name + ": " + e); // перед запуском про пару скаже перевірка збірки
            }
        }
        return n;
    }

    private static final String RTM_CLASS = "jp/ngt/rtm/RTMCore.class";
    private static final String NGT_CLASS = "jp/ngt/ngtlib/NGTCore.class";

    /**
     * 15.12.2026 (тікет #442): RealTrainMod для 1.12.2 не працює без NGTLib, але ніде цього не оголошує: ні в @Mod, ні в
     * mcmod.info (він у обох порожній, тож і id невідомі). Обидва впізнаємо за головним класом. Відкриваються лише jar,
     * назва яких схожа на RTM.
     */
    private static boolean isRtm(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return (n.startsWith("rtm") || n.contains("realtrainmod")) && hasEntry(f, RTM_CLASS) && !hasEntry(f, NGT_CLASS);
    }

    private static boolean hasEntry(File f, String entry) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(f)) {
            return z.getEntry(entry) != null;
        } catch (java.io.IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * 15.12.2026 (тікет #439): Xaero's Minimap і її версія Fair-Play мають різні id, але ті самі класи, і разом гра не
     * запускається («Duplicate interface name "xaero/common/server/player/IServerPlayer"»). Для пошуку дублів це один мод.
     */
    static String sameMod(String id) {
        return "xaerominimapfair".equals(id) ? "xaerominimap" : id;
    }

    /**
     * 09.12.2026 (тікети #321, #322): залежності, яких мод не оголошує, але без яких не працює. Iris на NeoForge завжди
     * працює поверх Sodium. На Fabric Iris оголошує Sodium сам (а давні версії працювали і без нього), на Forge шейдери
     * дає Oculus з Embeddium: їх не чіпаємо.
     */
    public static List<String> impliedDeps(ModInfo mi, String loader) {
        List<String> out = new ArrayList<String>();
        if (mi.provides.contains("iris") && "neoforge".equals(loader)) {
            out.add("sodium");
        }
        return out;
    }

    /**
     * 09.12.2026 (тікети #321, #322): обов'язкові залежності мода для цієї збірки разом з неявними ({@link #impliedDeps}):
     * для вікна «Моди» (попередити перед вимкненням Sodium під Iris) і ланцюжка «Вимкнути разом з ...».
     */
    public static java.util.Set<String> depends(ModInfo mi, String loader, String game, FabricOverrides over) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>(over.depends(mi, mi.dependsFor(loader, game)));
        out.addAll(impliedDeps(mi, loader));
        if (needsBooter(mi, loader, game)) out.add("mixinbooter");
        return out;
    }

    /** Збірка Forge до 1.13. */
    public static boolean legacyForge(Instance instance) {
        return LegacyDeps.applies(ModrinthBrowse.gameVersionOf(instance), loaderOf(instance));
    }

    private static boolean needsBooter(ModInfo mi, String loader, String game) {
        return mi.mixinBooter && LegacyDeps.applies(game, loader);
    }

    /** Моди, які разом з OptiFine не працюють (замінюють його рендер). */
    private static final String[] NOT_WITH_OPTIFINE = {"sodium", "embeddium", "rubidium", "magnesium", "iris", "oculus"};

    /**
     * 01.12.2026: шляхи модів, які поставив сам модпак, малими літерами з «mods/»: {@code mrpack-files.json} (Modrinth і
     * CurseForge, пишеться при імпорті й оновленні паку) і {@code install_log.json} (модпаки GummerCraft з CDN).
     */
    static Set<String> packMods(Instance instance) {
        Set<String> out = new HashSet<String>();
        if (instance == null) return out;
        if (!instance.isBuiltIn()) out.addAll(InstanceMods.packFiles(instance));
        File f = new File(instance.peekDir(), com.gummer.launcher.modrinth.MrpackPacks.FILES);
        if (f.isFile()) {
            try {
                java.util.Iterator<String> it = new com.fasterxml.jackson.databind.ObjectMapper().readTree(f).path("files").fieldNames();
                while (it.hasNext()) out.add(it.next().replace('\\', '/').toLowerCase(Locale.ROOT));
            } catch (java.io.IOException | RuntimeException ignored) {
                // зіпсований список: такі моди перевіряються як звичайні
            }
        }
        out.removeIf(p -> !p.startsWith("mods/"));
        return out;
    }

    /** Обидва моди поставив модпак: їхню пару автор паку перевірив, несумісністю не називаємо. */
    private static boolean bothPack(Set<InstanceMods.Mod> trusted, InstanceMods.Mod a, InstanceMods.Mod b) {
        return trusted.contains(a) && trusted.contains(b);
    }

    private static final java.util.regex.Pattern COPY_NAME =
            java.util.regex.Pattern.compile("(?iu).*(copy|копія|\\(\\d+\\)).*");

    /**
     * 12.12.2026: умова версії гри відкрита згори («>=1.21», «*», «[1.21,)»). Є хоч одна верхня межа («<=1.20.4», «~1.20»,
     * «1.20.x», точна версія, «[1.20,1.20.4]»): false, автор сам сказав, до якої версії мод працює.
     */
    static boolean openTop(List<String> fabric, List<String> maven) {
        if (fabric != null) {
            if (fabric.isEmpty()) return false;
            for (String alt : fabric) {
                for (String tok : alt.trim().split("\\s+")) {
                    if (tok.isEmpty() || tok.equals("*")) continue;
                    if (!(tok.startsWith(">=") || tok.startsWith(">"))) return false;
                }
            }
            return true;
        }
        if (maven == null || maven.isEmpty()) return false;
        for (String r : maven) {
            if (!r.trim().matches("[\\[(][^,]*,\\s*\\)")) return false;
        }
        return true;
    }

    /**
     * Версія гри 1.13 чи новіша з назви файлу мода, коли гра старіша за 1.13 (інший Forge, інші назви класів, разом не
     * працюють ніколи); null, якщо такої немає або в назві є і лінійка самої гри («1.12.2»).
     */
    public static String modernTag(String fileName, String game) {
        int[] g = McRange.parse(game), line = {1, 13};
        if (g == null || g.length < 2 || McRange.cmp(g, line) >= 0) return null;
        String found = null;
        for (String tag : com.gummer.launcher.crash.CrashAnalyzer.fileGameTags(fileName)) {
            int[] t = McRange.parse(tag);
            if (t == null || t.length < 2) continue;
            if (t[0] == g[0] && t[1] == g[1]) return null;
            if (found == null && McRange.cmp(t, line) >= 0) found = tag;
        }
        return found;
    }

    /** Чи є в jar опис нового Forge (1.13+). */
    private static boolean hasModsToml(File jar) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar)) {
            return zip.getEntry("META-INF/mods.toml") != null;
        } catch (java.io.IOException | RuntimeException e) {
            return false;
        }
    }

    /** 11.12.2026: {@code tag} новіша за {@code game} у тій самій лінійці («1.21.3» і «1.21.1», «26.4.1» і «26.4»). */
    static boolean newerSameLine(String tag, String game) {
        int[] t = McRange.parse(tag), g = McRange.parse(game);
        if (t == null || g == null || t.length < 2 || g.length < 2 || t[0] != g[0] || t[1] != g[1]) return false;
        if (tag.startsWith(game + ".")) return false; // гра 1.21, мод для 1.21.1: так позначають і моди для всієї 1.21
        return McRange.cmp(t, g) > 0;
    }

    /** Назва файлу схожа на копію, зроблену провідником чи браузером. */
    static boolean looksCopy(File f) {
        return COPY_NAME.matcher(f.getName()).matches();
    }

    private static void incompatible(Map<InstanceMods.Mod, ModInfo> info, Set<InstanceMods.Mod> off, List<Issue> out,
                                     Set<InstanceMods.Mod> trusted, String loader, String game, FabricOverrides over) {
        Map<String, InstanceMods.Mod> byId = new LinkedHashMap<String, InstanceMods.Mod>();
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            if (off.contains(e.getKey())) continue;
            for (String id : e.getValue().provides) if (!byId.containsKey(id)) byId.put(id, e.getKey());
        }
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            if (off.contains(e.getKey())) continue;
            ModInfo a = e.getValue();
            for (Map.Entry<String, List<String>> b : a.breaksFabric.entrySet()) {
                InstanceMods.Mod target = byId.get(b.getKey());
                if (target == null || target == e.getKey() || off.contains(target) || bothPack(trusted, target, e.getKey())
                        || over.changed(a, "breaks", b.getKey())) continue;
                Boolean hit = b.getValue().contains("*") ? Boolean.TRUE : McRange.fabric(b.getValue(), versionFor(info.get(target), b.getKey(), loader, game));
                if (Boolean.TRUE.equals(hit)) conflict(info, target, e.getKey(), off, out).by = b.getValue().contains("*") ? null : e.getKey();
            }
            for (Map.Entry<String, String> b : a.forLoader(loader, game).breaksMaven.entrySet()) {
                InstanceMods.Mod target = byId.get(b.getKey());
                if (target == null || target == e.getKey() || off.contains(target) || bothPack(trusted, target, e.getKey())) continue;
                String r = b.getValue().trim();
                Boolean hit = r.isEmpty() || r.equals("*") ? Boolean.TRUE : McRange.maven(r, versionFor(info.get(target), b.getKey(), loader, game));
                if (Boolean.TRUE.equals(hit)) conflict(info, target, e.getKey(), off, out).by = r.isEmpty() || r.equals("*") ? null : e.getKey();
            }
        }
        InstanceMods.Mod optifine = byId.get("optifine");
        if (optifine != null && !off.contains(optifine)) {
            for (String id : NOT_WITH_OPTIFINE) {
                InstanceMods.Mod other = byId.get(id);
                if (other == null || other == optifine || off.contains(other) || bothPack(trusted, optifine, other)) continue;
                conflict(info, optifine, other, off, out);
                break;
            }
        }
    }

    /**
     * 03.12.2026 (тікет #199): умови версій залежностей ({@link DepRanges}): мод A вимагає B такої версії, а стоїть інша.
     * Вимикається A (B потрібен іншим модам). Лише точне «не підходить»: версія з літерами, шаблон, вкладений мод чи
     * заглушка «0.0.0» не чіпаються. Нижня межа, яку {@link ModVersionFix} оновить сам ({@code autoFix}), тут не
     * показується, щоб не було двох знахідок на одну пару.
     */
    private static void wrongDep(Map<InstanceMods.Mod, ModInfo> info, Set<InstanceMods.Mod> off, List<Issue> out,
                                 Set<InstanceMods.Mod> trusted, String loader, String game, boolean autoFix,
                                 FabricOverrides over) {
        Map<String, InstanceMods.Mod> byId = new LinkedHashMap<String, InstanceMods.Mod>();
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            if (off.contains(e.getKey())) continue;
            for (String id : e.getValue().provides) if (!byId.containsKey(id)) byId.put(id, e.getKey());
        }
        for (Map.Entry<InstanceMods.Mod, ModInfo> e : info.entrySet()) {
            if (off.contains(e.getKey())) continue;
            ModInfo a = e.getValue();
            for (DepRanges.Cond c : DepRanges.of(a, e.getKey().file, loader, game)) {
                InstanceMods.Mod target = byId.get(c.id);
                if (target == null || target == e.getKey() || off.contains(target) || bothPack(trusted, target, e.getKey())
                        || over.changed(a, "depends", c.id)) continue;
                String have = versionFor(info.get(target), c.id, loader, game);
                if (have == null || !Boolean.FALSE.equals(c.accepts(have))) continue;
                String min = (loader == null ? a : a.forLoader(loader, game)).minVersions.get(c.id);
                // 12.12.2026 (тікет #387): ModVersionFix не піднімає залежність, яку нова версія ламає іншому моду, тож тоді
                // мовчати не можна: інакше ні виправлення, ні пояснення, і гра падає
                if (autoFix && min != null && ModVersionFix.older(have, min, game, loader)) {
                    List<InstanceMods.Mod> live = new ArrayList<InstanceMods.Mod>();
                    for (InstanceMods.Mod m : info.keySet()) if (!off.contains(m)) live.add(m);
                    if (ModVersionFix.conflictWith(live, e.getKey(), c.id, min, loader, game) == null) continue;
                }
                Issue is = new Issue(Kind.WRONG_DEP, c.by, info.get(target).name + " " + have);
                is.extra = c.text();
                is.disable.add(e.getKey());
                is.other = target;
                out.add(is);
                off.add(e.getKey());
                break;
            }
        }
    }

    /**
     * Версія мода, якщо умову записано саме про його головний id (вкладені моди мають свої версії), інакше null.
     * 02.12.2026 (тікет #194): з опису, який читає завантажувач збірки. Iris для NeoForge 26.3 це один jar під Fabric і
     * NeoForge, і в головному (Fabric) описі версія лишилась шаблоном «${version}»: несумісність Sodium 0.9.3 з Iris
     * нижче 1.12.1 не бачилась, і гра падала на екрані помилок NeoForge.
     */
    private static String versionFor(ModInfo mi, String id, String loader, String game) {
        if (mi == null) return null;
        String v = loader == null ? null : plainVersion(mi.forLoader(loader, game), id);
        return v != null ? v : plainVersion(mi, id);
    }

    private static String plainVersion(ModInfo mi, String id) {
        if (mi == null || mi.id == null || !mi.id.equalsIgnoreCase(id)) return null;
        return McRange.plainModVersion(mi.version);
    }

    /** 02.12.2026: версія мода з опису для завантажувача збірки, якщо там вона справжня (не шаблон «${...}»). */
    private static String loaderVersion(ModInfo mi, String loader, String game) {
        String v = mi.forLoader(loader, game).version;
        return v != null && !v.contains("${") ? v : mi.version;
    }

    private static Issue conflict(Map<InstanceMods.Mod, ModInfo> info, InstanceMods.Mod disable, InstanceMods.Mod with,
                                  Set<InstanceMods.Mod> off, List<Issue> out) {
        Issue is = new Issue(Kind.INCOMPATIBLE, info.get(disable).name, info.get(with).name);
        is.disable.add(disable);
        is.other = with;
        out.add(is);
        off.add(disable);
        return is;
    }

    /**
     * 26.11.2026: чи оголосив мод {@code a} несумісність з модом {@code b} саме такої версії (Fabric breaks, NeoForge
     * incompatible), за тими самими правилами, що і перевірка. Для {@link CompatFix}: чи підходить інша версія.
     */
    static boolean breaks(ModInfo a, ModInfo b) {
        return breaks(a, b, null, null);
    }

    /** 02.12.2026 (тікет #194): як вище, з описами для завантажувача збірки (jar під кілька завантажувачів). */
    static boolean breaks(ModInfo a, ModInfo b, String loader, String game) {
        if (a == null || b == null) return false;
        for (Map.Entry<String, List<String>> e : a.breaksFabric.entrySet()) {
            if (!b.provides.contains(e.getKey())) continue;
            Boolean hit = e.getValue().contains("*") ? Boolean.TRUE : McRange.fabric(e.getValue(), versionFor(b, e.getKey(), loader, game));
            if (Boolean.TRUE.equals(hit)) return true;
        }
        for (Map.Entry<String, String> e : (loader == null ? a : a.forLoader(loader, game)).breaksMaven.entrySet()) {
            if (!b.provides.contains(e.getKey())) continue;
            String r = e.getValue().trim();
            Boolean hit = r.isEmpty() || r.equals("*") ? Boolean.TRUE : McRange.maven(r, versionFor(b, e.getKey(), loader, game));
            if (Boolean.TRUE.equals(hit)) return true;
        }
        return false;
    }

    /** Вимкнути файли, які пропонують проблеми (лишаються в теці як вимкнені, вмикаються у вікні «Збірка»). */
    public static int disableAll(Instance instance, List<Issue> issues) {
        int n = 0;
        Set<File> done = new HashSet<File>();
        for (Issue is : issues) {
            for (InstanceMods.Mod m : is.disable) {
                if (!done.add(m.file)) continue;
                try {
                    InstanceMods.setEnabled(instance, m, false);
                    n++;
                } catch (Exception ignored) {
                    // файл зайнятий чи зник: лишається як є
                }
            }
        }
        return n;
    }
}
