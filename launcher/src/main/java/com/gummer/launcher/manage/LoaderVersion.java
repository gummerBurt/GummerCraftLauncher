/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.logging.Logger;

/**
 * 25.11.2026 (тікет #122): який завантажувач і якої версії стоїть у збірці, і як його підняти.
 * <p>
 * Звідки: збірки Modrinth (.mrpack) пишуть завантажувач у {@code mrpack.json} ({@code loader}, {@code loaderVersion};
 * Forge там як «1.20.1-47.2.0»). Розділи Fabric, Quilt, Forge, NeoForge і їхні копії закріплюють версію у файлі
 * теки збірки ({@code fabric-loader.txt}, {@code quilt-loader.txt}, {@code forge-loader.txt}, {@code neoforge-loader.txt}),
 * який пишеться при першому встановленні. Немає ні того, ні іншого: версія невідома, і перевірки її не чіпають.
 * <p>
 * Підняти: записати нову версію туди ж і позначити збірку до оновлення, як це робить меню «Версія завантажувача»;
 * при наступному запуску лаунчер поставить новий завантажувач сам. Моди, світи і налаштування не змінюються.
 */
public final class LoaderVersion {

    private static final Logger log = Logger.getLogger(LoaderVersion.class.getName());
    private static final String SAFE = "[0-9A-Za-z.+_-]+";

    /** Завантажувач (fabric, quilt, forge, neoforge) і його версія без версії гри (47.2.0, не 1.20.1-47.2.0). */
    public final String loader;
    public final String version;
    /** Версія гри збірки (для Forge версія пишеться як «гра-версія»). */
    public final String game;
    final boolean mrpack;

    private LoaderVersion(String loader, String version, String game, boolean mrpack) {
        this.loader = loader;
        this.version = version;
        this.game = game;
        this.mrpack = mrpack;
    }

    /** Назва для гравця: «Fabric Loader», «Quilt Loader», «Forge», «NeoForge». */
    public static String title(String loader) {
        if ("fabric".equals(loader)) return "Fabric Loader";
        if ("quilt".equals(loader)) return "Quilt Loader";
        if ("neoforge".equals(loader)) return "NeoForge";
        if ("forge".equals(loader)) return "Forge";
        return loader;
    }

    public String title() {
        return title(loader);
    }

    /** «Fabric», «Quilt» без «Loader»: назва картки «Версія Fabric» (гаммер 16.12.2026). */
    public String shortTitle() {
        return title().replace(" Loader", "");
    }

    /** Що стоїть у збірці, або null (не збірка з модами, модпак GummerCraft, версія невідома). */
    public static LoaderVersion of(Instance instance) {
        if (instance == null || instance.isVanillaLike() || !(instance.isBuiltIn() || instance.isCopy())) return null;
        File dir = instance.peekDir();
        if (dir == null) return null;
        String game = InstanceCopies.minecraftVersionOf(instance);
        if (instance.isMrpack()) {
            JsonNode i = com.gummer.launcher.modrinth.MrpackPacks.info(instance);
            if (i == null) return null;
            String l = i.path("loader").asText("vanilla");
            String v = i.path("loaderVersion").asText(null);
            String mc = i.path("mc").asText(game);
            if (v == null || !v.matches(SAFE) || !isLoader(l)) return null;
            return new LoaderVersion(l, plain(l, v, mc), mc, true);
        }
        String l = instance.isQuilt() ? "quilt" : instance.isFabric() ? "fabric" : null;
        if (l == null && instance.isForgeLike()) {
            l = com.gummer.launcher.forge.ForgeVersions.kindOf(instance) == com.gummer.launcher.forge.ForgeVersions.Kind.FORGE ? "forge" : "neoforge";
        }
        if (l == null) return null;
        String v = read(new File(dir, l + "-loader.txt"));
        return v == null ? null : new LoaderVersion(l, plain(l, v, game), game, false);
    }

    /**
     * 13.12.2026 (гаммер: «Перед "встановити" гравцю має запропонувати вибір лоадера ще перед встановленням»): нова, ще не
     * встановлена збірка Fabric, Quilt, Forge, NeoForge (не модпак): модлоадер і гра; {@link #version} закріплена версія
     * або null (тоді встановиться рекомендована). null: не така збірка.
     */
    public static LoaderVersion beforeInstall(Instance instance) {
        if (instance == null || instance.isInstalled() || instance.isVanillaLike() || instance.isMrpack()) return null;
        if (!(instance.isBuiltIn() || instance.isCopy())) return null;
        String l = instance.isQuilt() ? "quilt" : instance.isFabric() ? "fabric" : null;
        if (l == null && instance.isForgeLike()) {
            l = com.gummer.launcher.forge.ForgeVersions.kindOf(instance) == com.gummer.launcher.forge.ForgeVersions.Kind.FORGE ? "forge" : "neoforge";
        }
        String game = InstanceCopies.minecraftVersionOf(instance);
        if (l == null || game == null) return null;
        File dir = instance.peekDir();
        String v = dir == null ? null : read(new File(dir, l + "-loader.txt"));
        return new LoaderVersion(l, v == null ? null : plain(l, v, game), game, false);
    }

    /**
     * Те саме за текою модів ({@code <збірка>/minecraft/mods}), без самої збірки: для {@link ModUpdates#apply}, куди
     * приходить лише файл мода. Модпаки GummerCraft і StalDayZ цих файлів не мають: null.
     */
    public static LoaderVersion ofModsDir(File modsDir) {
        File content = modsDir == null ? null : modsDir.getParentFile();
        File dir = content == null ? null : content.getParentFile();
        if (dir == null || !"mods".equals(modsDir.getName())) return null;
        File info = new File(dir, com.gummer.launcher.modrinth.MrpackPacks.INFO);
        if (info.isFile()) {
            try {
                JsonNode i = com.gummer.launcher.util.Json.newMapper().readTree(info);
                String l = i.path("loader").asText("vanilla");
                String v = i.path("loaderVersion").asText(null);
                String mc = i.path("mc").asText(null);
                if (v == null || !v.matches(SAFE) || !isLoader(l)) return null;
                return new LoaderVersion(l, plain(l, v, mc), mc, true);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
        LoaderVersion found = null;
        for (String l : new String[]{"fabric", "quilt", "forge", "neoforge"}) {
            String v = read(new File(dir, l + "-loader.txt"));
            if (v == null) continue;
            if (found != null) return null; // два файли: не знаємо, який діє
            String game = "forge".equals(l) ? gameOf(v) : null;
            found = new LoaderVersion(l, plain(l, v, game), game, false);
        }
        return found;
    }

    private static boolean isLoader(String l) {
        return "fabric".equals(l) || "quilt".equals(l) || "forge".equals(l) || "neoforge".equals(l);
    }

    /** «1.20.1-47.2.0» -> «47.2.0» (Forge пише версію гри попереду, моди вимагають без неї). */
    static String plain(String loader, String v, String game) {
        if (!"forge".equals(loader) || v == null) return v;
        if (game != null && v.startsWith(game + "-")) return v.substring(game.length() + 1);
        // 19.12.2026 (тікет #509): і нова нумерація гри («26.4.1-68.0.1»). Раніше лише «1.x»: без відомої гри
        // (ofModsDir) версія лишалась «26.4.1-68.0.1», порівнювалось 26 з 67, і на Forge 26.x лаунчер відкидав усі моди з
        // вимогою до Forge (Xaero's Minimap «[67.0.6,)»). «10.13.4.1614-1.7.10» і «26.0.63» не чіпаються
        int dash = v.indexOf('-');
        return dash > 0 && v.substring(0, dash).matches("(?:1|2[0-9])\\.[0-9.]+") ? v.substring(dash + 1) : v;
    }

    /**
     * 23.12.2026: версія гри з «1.12.2-14.23.5.2859», або null. Без неї {@link ModInfo#forLoader} не знав, що Forge до 1.13 не
     * читає {@code mods.toml}, і набір «Більше ФПС» не ставив у Forge 1.12.2 Entity Culling («потрібен Forge 35»).
     */
    private static String gameOf(String v) {
        int dash = v.indexOf('-');
        return dash > 0 && v.substring(0, dash).matches("(?:1|2[0-9])[.][0-9.]+") ? v.substring(0, dash) : null;
    }

    private static String read(File f) {
        if (!f.isFile()) return null;
        try {
            String v = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            return v.matches(SAFE) ? v : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 13.12.2026 (тікет #405): чи версія {@code v} цього завантажувача може бути під гру збірки. Знає лише NeoForge з
     * 1.20.2, де версія сама називає гру (21.1.268 для 1.21.1, 21.0.x для 1.21, 26.1.0.x для 26.1); решта і невідоме:
     * true. Мод Immersive Armors для 26.3 у збірці 1.21.1 вимагав NeoForge 26.3.x, і Помічник ставив його в збірку
     * 1.21.1: встановлення падало на патчі Blaze3D.class, а гра на старті з «rendererFuture is null».
     */
    public boolean forGame(String v) {
        return forGame(loader, v, game);
    }

    static boolean forGame(String loader, String v, String game) {
        if (!"neoforge".equals(loader) || v == null || game == null) return true;
        int[] g = nums(game.startsWith("1.") ? game.substring(2) : game);
        int[] n = nums(v);
        if (g == null || n == null || n.length < 2) return true;
        if (game.startsWith("1.")) {
            if (g[0] < 20 || (g[0] == 20 && (g.length < 2 || g[1] < 2))) return true; // 1.20.1 і старіші: інша схема
            int minor = g.length > 1 ? g[1] : 0;
            return n[0] == g[0] && n[1] == minor;
        }
        int patch = g.length > 2 ? g[2] : 0, nPatch = n.length > 2 ? n[2] : 0;
        return n[0] == g[0] && n[1] == (g.length > 1 ? g[1] : 0) && nPatch == patch;
    }

    /** «21.1.268-beta» -> {21, 1, 268}; null, коли початок не числа. */
    private static int[] nums(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([0-9]+(?:\\.[0-9]+)*)").matcher(s);
        if (!m.find()) return null;
        String[] p = m.group(1).split("\\.");
        int[] out = new int[p.length];
        try {
            for (int i = 0; i < p.length; i++) out[i] = Integer.parseInt(p[i]);
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    /** Чи досить цієї версії для вимоги {@code need} (null: вимоги немає). */
    public boolean satisfies(String need) {
        return need == null || ModVersionFix.compare(version, need) >= 0;
    }

    /** Чи досить завантажувача збірки для мода (лише вимога під завантажувач самої збірки); {@code modsDir}: {@link #needOf(ModInfo, File)}. */
    public boolean fits(ModInfo info, File modsDir) {
        return satisfies(needOf(info, modsDir));
    }

    /**
     * 23.12.2026: {@link #needOf(ModInfo)} разом з тим, чого хочуть моди, вкладені в цей ({@link ModInfo#nestedLoader}), якщо
     * їх не дає інший увімкнений мод з теки {@code modsDir}.
     */
    public String needOf(ModInfo info, File modsDir) {
        String need = needOf(info);
        if (info == null || !"fabric".equals(loader)) return need;
        boolean ask = false;
        for (String v : info.nestedLoader.values()) ask |= !satisfies(v);
        if (!ask) return need; // майже завжди: теку модів не читаємо
        List<ModInfo> all = new java.util.ArrayList<ModInfo>();
        File[] files = modsDir == null ? null : modsDir.listFiles();
        if (files != null) for (File f : files) {
            String n = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (f.isFile() && n.endsWith(".jar") && !n.startsWith(".")) all.add(ModInfo.of(f));
        }
        return nestedNeed(info, all, need);
    }

    /** Найбільша з {@code need} і вимог вкладених модів, яких не дає жоден інший мод зі списку. */
    static String nestedNeed(ModInfo info, Iterable<ModInfo> all, String need) {
        for (java.util.Map.Entry<String, String> e : info.nestedLoader.entrySet()) {
            boolean given = false;
            for (ModInfo o : all) {
                if (o == null || o == info || info.id != null && info.id.equalsIgnoreCase(o.id)) continue; // стара версія того самого мода
                given |= o.provides.contains(e.getKey());
            }
            if (!given && (need == null || ModVersionFix.compare(e.getValue(), need) > 0)) need = e.getValue();
        }
        return need;
    }

    /**
     * Що вимагає мод від завантажувача збірки, або null. 13.12.2026: з опису, який читає саме цей завантажувач
     * ({@link ModInfo#forLoader}): у jar під Forge і NeoForge (WarBorn Renewed 0.6.0: «[47.3.0,)» у mods.toml) основний
     * опис з neoforge.mods.toml, і вимогу Forge раніше не бачили зовсім, тож стара версія мода «підходила» до будь-якого Forge.
     */
    public String needOf(ModInfo info) {
        if (info == null) return null;
        ModInfo mi = info.forLoader(loader, game);
        String need = mi.loaderMin.get(loader);
        // 21.12.2026 (тікет #570, Forge 43.0.11): Embeddium для 1.19.2 (усі 35 версій на Modrinth) кличе
        // BakedQuad.hasAmbientOcclusion(), який Forge додав у 43.1.24, а в mods.toml цього не пише. Гра доходить до меню і
        // падає у світі на першому ж чанку
        if ("forge".equals(loader) && "embeddium".equalsIgnoreCase(mi.id) && mi.version != null && mi.version.contains("mc1.19.2")
                && (need == null || ModVersionFix.compare(need, EMBEDDIUM_1192) < 0)) return EMBEDDIUM_1192;
        // 21.12.2026 (тікети #571, #572, DawnCraft на Forge 40.2.17): e4mc з 6.0.6 несе вкладений mixinextras-forge
        // (GAMELIBRARY). Якщо інший мод збірки несе свій MixinExtras, Forge 1.18.2 до 40.3.10 падає ще до вікна гри
        // (IndexOutOfBoundsException в UniqueModListBuilder.getVersion, виправлено в 40.3.10). Тоді береться e4mc 6.0.5
        if ("forge".equals(loader) && "1.18.2".equals(game) && "e4mc".equalsIgnoreCase(mi.id) && mi.version != null
                && ModVersionFix.compare(mi.version, "6.0.6") >= 0
                && (need == null || ModVersionFix.compare(need, UMLB_1182) < 0)) return UMLB_1182;
        // 27.12.2026 (тікет #711, Forge 43.4.0): мод хоче FMLJavaModLoadingContext у конструкторі і про версію Forge мовчить
        String ctx = "forge".equals(loader) && info.contextCtor ? ContextCtor.since(game) : null;
        if (ctx != null && (need == null || ModVersionFix.compare(need, ctx) < 0)) return ctx;
        return need;
    }

    /** Версія Forge, якої бракує моду з цього вильоту (тікет #711, {@link ContextCtor}), або null. */
    public static String contextNeed(String crash) {
        return ContextCtor.neededIn(crash);
    }

    /** Перший Forge 1.19.2 з {@code BakedQuad.hasAmbientOcclusion()} (список змін Forge, #9019). */
    public static final String EMBEDDIUM_1192 = "43.1.24";
    /** Перший Forge 1.18.2, що не падає на двох копіях бібліотеки (список змін Forge 40.3.10, #10522). */
    public static final String UMLB_1182 = "40.3.10";

    /**
     * Найменша відома стабільна версія завантажувача, не нижча за {@code need}, для цієї гри (списки з кешу лаунчера).
     * Немає списку: сама {@code need}, як її назвав мод чи завантажувач (Fabric у тексті помилки називає точну версію).
     * 13.12.2026 (тікет #405): null, коли під цю гру такої версії немає (Forge і NeoForge: список гри є, а версії, не
     * нижчої за {@code need}, у ньому немає; чи {@code need} від NeoForge іншої гри). Раніше поверталась сама
     * {@code need}, і в збірку 1.21.1 ставився NeoForge 26.3.
     */
    public String pick(com.skcraft.launcher.Launcher launcher, String need) {
        if (need == null || !forGame(need)) return null;
        List<String> all = null;
        try {
            if (launcher != null) {
                if ("fabric".equals(loader)) all = com.gummer.launcher.fabric.FabricVersions.loaders(launcher);
                else if ("quilt".equals(loader)) all = com.gummer.launcher.quilt.QuiltVersions.loaders(launcher);
                else all = com.gummer.launcher.forge.ForgeVersions.versions(launcher, "forge".equals(loader)
                            ? com.gummer.launcher.forge.ForgeVersions.Kind.FORGE : com.gummer.launcher.forge.ForgeVersions.Kind.NEOFORGE).get(game);
            }
        } catch (RuntimeException e) {
            all = null;
        }
        String best = null;
        if (all != null) {
            for (String v : all) {
                String p = plain(loader, v, game);
                if (ModVersionFix.compare(p, need) < 0 || com.gummer.launcher.forge.ForgeVersions.isBeta(p)) continue;
                if (best == null || ModVersionFix.compare(p, best) < 0) best = p;
            }
        }
        if (best != null) return best;
        boolean forgeLike = "forge".equals(loader) || "neoforge".equals(loader);
        return forgeLike && all != null && !all.isEmpty() ? null : need;
    }

    /**
     * Поставити версію {@code version} (без версії гри) і позначити збірку до оновлення: новий завантажувач лаунчер
     * поставить при наступному запуску. Нижче поточної не опускає.
     */
    public static void raise(Instance instance, String version) throws IOException {
        LoaderVersion now = of(instance);
        if (now == null) throw new IOException("Unknown loader of " + instance.getName());
        if (version == null || !version.matches(SAFE)) throw new IOException("Bad loader version " + version);
        if (!now.forGame(version)) throw new IOException(now.title() + " " + version + " is not for Minecraft " + now.game);
        if (ModVersionFix.compare(now.version, version) >= 0) return;
        String stored = "forge".equals(now.loader) && now.game != null ? now.game + "-" + version : version;
        File dir = instance.getDir();
        if (now.mrpack) {
            File f = new File(dir, com.gummer.launcher.modrinth.MrpackPacks.INFO);
            JsonNode i = com.gummer.launcher.util.Json.newMapper().readTree(f);
            if (!(i instanceof ObjectNode)) throw new IOException("Bad " + f.getName());
            rememberAuthor((ObjectNode) i);
            ((ObjectNode) i).put("loaderVersion", stored);
            com.gummer.launcher.util.Json.newMapper().writerWithDefaultPrettyPrinter().writeValue(f, i);
            com.gummer.launcher.modrinth.MrpackPacks.forgetInfo(dir);
        } else {
            Files.write(new File(dir, now.loader + "-loader.txt").toPath(), stored.getBytes(StandardCharsets.UTF_8));
        }
        if (instance.isLocal()) {
            instance.setUpdatePending(true);
            com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
        }
        log.info(instance.getName() + ": " + now.title() + " " + now.version + " -> " + version + " (needed by a mod)");
    }

    /** 13.12.2026: та сама збірка з іншою версією завантажувача (для перевірки модів до зміни, {@link LoaderChoice}). */
    public LoaderVersion withVersion(String plainVersion) {
        return new LoaderVersion(loader, plainVersion, game, mrpack);
    }

    /**
     * 13.12.2026 (гаммер: «кнопку повернути модлоадер збірки який вказав автор»): у {@code mrpack.json} поле
     * {@link #AUTHOR}, версія завантажувача, з якою збірку випустив автор (Modrinth, CurseForge, імпорт). Пишеться один
     * раз, перед першою зміною версії (гравцем чи помічником); оновлення модпака пише {@code mrpack.json} заново, і
     * тоді версія автора знову та, що в паку.
     */
    public static final String AUTHOR = "loaderVersionAuthor";

    static void rememberAuthor(ObjectNode info) {
        if (info.hasNonNull(AUTHOR) || !info.hasNonNull("loaderVersion")) return;
        String v = info.path("loaderVersion").asText();
        // 13.12.2026 (тікет #405): NeoForge іншої гри (його ставив Помічник до 1.45) не версія автора
        if (!forGame(info.path("loader").asText(""), v, info.path("mc").asText(null))) return;
        info.put(AUTHOR, v);
    }

    @Override
    public String toString() {
        return loader + " " + version;
    }
}
