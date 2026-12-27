/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.gummer.launcher.util.Json;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Імпорт збірок з інших лаунчерів (19.11.2026, власник: «Імпорт з інших лаунчерів -- го»).
 *
 * <p>У всіх популярних лаунчерів збірка це тека гри (моди, конфіги, світи) плюс файл, де записано версію Minecraft і
 * завантажувач. Лаунчер знаходить такі збірки в стандартних місцях ({@link #scan}) або в теці, яку вибрав гравець
 * ({@link #detect}), і створює з кожної свою збірку того ж виду, що імпорт {@code .mrpack}: тека
 * {@code instances/mrpack-<назва>}, у {@code mrpack.json} версія гри і завантажувача, а гру і завантажувач лаунчер
 * ставить своїм звичайним кодом. Файли гри копіюються, оригінал не чіпається.
 *
 * <p>Що розуміє:
 * <ul>
 * <li>Prism Launcher і MultiMC: {@code instance.cfg} і {@code mmc-pack.json} (тека гри {@code .minecraft} або {@code minecraft});</li>
 * <li>CurseForge: {@code minecraftinstance.json} ({@code baseModLoader.name}: forge-47.2.0, fabric-0.15.7-1.20.1, neoforge-21.1.77);</li>
 * <li>ATLauncher: {@code instance.json} ({@code id} версія гри, {@code launcher.loaderVersion});</li>
 * <li>Modrinth App: {@code profile.json} у теці профілю (старі версії App). Нові версії тримають усе в базі SQLite, тож
 * такий профіль показується з поясненням, що його краще експортувати з Modrinth App у .mrpack;</li>
 * <li>офіційний лаунчер, SKlauncher і TLauncher: профілі з {@code launcher_profiles.json}, версія з {@code versions/<id>/<id>.json}
 * (inheritsFrom і бібліотеки завантажувача). Окрема тека гри профілю копіюється цілком; із самої .minecraft усе, крім
 * файлів гри (versions, libraries, assets), лаунчерів і тек інших профілів.</li>
 * </ul>
 * Чого не вміє (і чесно пише): збірки з невідомим форматом, снапшоти і «latest-release» без конкретної версії.
 */
public final class LauncherImport implements ProgressObservable {

    private static final Logger log = Logger.getLogger(LauncherImport.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();

    /** Чого не копіювати з теки збірки іншого лаунчера: кеші, логи, файли самого лаунчера. */
    static final Set<String> SKIP = new HashSet<String>(Arrays.asList(
            "logs", "crash-reports", ".cache", "cache", "natives", "libraries", "versions", "assets", ".fabric",
            ".quilt", ".mixin.out", "downloads", "debug", "backups", "minecraftinstance.json", "instance.json",
            "profile.json", "instance.cfg", "mmc-pack.json", "icon.png", ".curseclient", "usercache.json",
            "usernamecache.json", "launcher_profiles.json", "launcher_accounts.json", "launcher_log.txt",
            "launcher_msa_credentials.bin", "launcher_ui_state.json", "launcher_settings.json", "runtime", "bin",
            "TlauncherProfiles.json", "tlauncher_profiles.json", "webcache", "webcache2", "realms_persistence.json"));
    /**
     * Спільна .minecraft офіційного лаунчера, SKlauncher і TLauncher: копіюється все, крім {@link #SKIP} і файлів самих
     * лаунчерів. 21.11.2026 (тікет #97, власник: «зроби імпорт універсальним, ... багато модів люблять робити свої
     * власні теки, як от кастомнпс»): раніше тут був білий список (mods, config, saves...), і губилось усе інше:
     * оформлення меню модпака (resources, fancymenu_data), дані модів у своїх теках (customnpcs, ftbquests,
     * serverconfig, local...). Модів, що пишуть свої теки, сотні, тож чорний список, а не білий.
     */
    static final Set<String> DOT_SKIP = new HashSet<String>(Arrays.asList(
            "jre", "jre-x64", "jre-legacy", "java", "launcher", "skins", "profiles", "updates", "treatment_tags.json",
            // 22.11.2026: Java офіційного лаунчера (runtime) і кеш браузера лаунчера (webcache2), не потрібні збірці
            "runtime", "webcache", "webcache2"));
    /** Що з .minecraft читає сама гра без модів (для ванільної збірки зі спільної теки, де є профілі з модами). */
    static final Set<String> VANILLA_FILES = new HashSet<String>(Arrays.asList(
            "saves", "resourcepacks", "texturepacks", "options.txt", "servers.dat", "servers.dat_old", "hotbar.nbt",
            "command_history.txt", "screenshots", "server-resource-packs"));
    /** Початки назв файлів і тек самих лаунчерів у .minecraft (launcher_*, sklauncher*, tlauncher*, звіти JVM). */
    static final String[] DOT_SKIP_PREFIX = {"launcher_", "launcher-", "sklauncher", ".sklauncher", "tlauncher", ".tlauncher",
            "hs_err_pid"};

    private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z._+-]+");

    /** Знайдена збірка. {@code problem} не null: показати, але не імпортувати (ключ lang з поясненням). */
    public static final class Found {
        public String source;      // Prism, CurseForge, ATLauncher, Modrinth App, Minecraft
        public String title;
        public String mc;
        public String loader = "vanilla";
        public String loaderVersion;
        public File gameDir;
        /** Тека гри це сама спільна .minecraft (а не окрема тека профілю): відкидаються ще й файли лаунчерів. */
        public boolean dotMinecraft;
        /** Теки інших профілів усередині .minecraft: їх не тягнемо в цю збірку. */
        public List<File> nested = new ArrayList<File>();
        /**
         * 16.12.2026 (гаммер: SKlauncher, GummerVibe на Forge 1.16.5 і latest release 26.4 в одній .minecraft): версії
         * гри інших профілів тієї самої .minecraft. Світ з такою версією належить їм і в цю збірку не копіюється.
         */
        public java.util.Set<String> otherMc = new java.util.HashSet<String>();
        /** Інший профіль тієї самої .minecraft з модлоадером: його mods не тягнемо у ванільну збірку. */
        public boolean otherModded;
        /** 16.12.2026: коли грали востаннє (мс) з опису профілю (lastUsed), 0: невідомо; див. {@link #playedOf}. */
        public long played;
        /** 16.12.2026: назва збірки цього лаунчера, в яку цю вже переносили, або null; див. {@link #markImported}. */
        public String importedAs;
        public String problem;
        public long bytes = -1;
        /**
         * 03.12.2026 (тікет #198): тека гри без опису збірки (zip з модами, файли сервера модпака): версію гри і
         * завантажувач визначено з самих модів ({@link #loose}), файли сервера не копіюються ({@link #serverOnly}).
         */
        public boolean loose;
        /** 03.12.2026: у теці лежать файли сервера (server.properties, eula.txt, run.bat): модів лише для клієнта там може не бути. */
        public boolean serverFiles;
        /** 05.12.2026 (тікет #248): версія гри з бібліотек версії (forge 1.20.1-47.4.28, intermediary 1.20.1), або null. */
        String libMc;

        public String loaderTitle() {
            switch (loader) {
                case "fabric":
                    return "Fabric";
                case "quilt":
                    return "Quilt";
                case "forge":
                    return "Forge";
                case "neoforge":
                    return "NeoForge";
                default:
                    return "Vanilla";
            }
        }

        @Override
        public String toString() {
            return source + ": " + title + " (" + mc + ", " + loader + " " + loaderVersion + ") " + gameDir
                    + (problem != null ? " [" + problem + "]" : "");
        }
    }

    // ------------------------------------------------------------------ пошук

    /** Збірки в стандартних місцях усіх відомих лаунчерів. Не з потоку інтерфейсу. */
    public static List<Found> scan() {
        List<Found> out = new ArrayList<Found>();
        File home = new File(System.getProperty("user.home"));
        Platform pl = Environment.getInstance().getPlatform();
        String appdata = System.getenv("APPDATA");
        List<File> data = new ArrayList<File>(); // теки даних програм на цій ОС
        if (pl == Platform.WINDOWS && appdata != null) data.add(new File(appdata));
        if (pl == Platform.MAC_OS_X) data.add(new File(home, "Library/Application Support"));
        if (pl == Platform.LINUX) {
            String xdg = System.getenv("XDG_DATA_HOME");
            data.add(xdg != null && !xdg.isEmpty() ? new File(xdg) : new File(home, ".local/share"));
            data.add(new File(home, ".var/app/org.prismlauncher.PrismLauncher/data")); // Flatpak
        }
        // 22.11.2026: кожне місце окремо: помилка в одному (дивний instance.cfg, профіль TLauncher) лише в лог, решта знайдеться
        for (File d : data) {
            for (String n : new String[]{"PrismLauncher", "prismlauncher", "PolyMC", "polymc"}) {
                File root = new File(d, n); // PolyMC: попередник Prism, той самий формат
                safely(root, () -> scanPrism(root, n.toLowerCase(Locale.ROOT).startsWith("poly") ? "PolyMC" : "Prism Launcher", out));
            }
            for (String rel : new String[]{"ATLauncher/instances", "atlauncher/instances", "ModrinthApp/profiles",
                    "com.modrinth.theseus/profiles"}) {
                File dir = new File(d, rel);
                safely(dir, () -> scanEach(dir, out));
            }
        }
        for (String rel : new String[]{"curseforge/minecraft/Instances", "Documents/curseforge/minecraft/Instances"}) {
            File dir = new File(home, rel);
            safely(dir, () -> scanEach(dir, out));
        }
        File dot = pl == Platform.WINDOWS && appdata != null ? new File(appdata, ".minecraft")
                : pl == Platform.MAC_OS_X ? new File(home, "Library/Application Support/minecraft") : new File(home, ".minecraft");
        safely(dot, () -> scanDotMinecraft(dot, out));
        return dedupe(out);
    }

    private static void safely(File where, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            java.util.logging.Logger.getLogger(LauncherImport.class.getName())
                    .log(java.util.logging.Level.WARNING, "Import: scanning " + where + " failed", e);
        }
    }

    private static List<Found> dedupe(List<Found> in) {
        Map<String, Found> m = new LinkedHashMap<String, Found>();
        for (Found f : in) {
            String key;
            try {
                key = f.gameDir.getCanonicalPath() + "|" + f.mc + "|" + f.loader;
            } catch (IOException e) {
                key = f.gameDir.getAbsolutePath() + "|" + f.mc + "|" + f.loader;
            }
            if (!m.containsKey(key)) m.put(key, f);
        }
        return new ArrayList<Found>(m.values());
    }

    private static void scanPrism(File root, String source, List<Found> out) {
        if (!root.isDirectory()) return;
        File instances = new File(root, "instances");
        String custom = cfg(new File(root, root.getName().toLowerCase(Locale.ROOT).startsWith("poly") ? "polymc.cfg" : "prismlauncher.cfg"), "InstanceDir");
        if (custom != null && !custom.trim().isEmpty()) {
            File c = new File(custom.trim());
            instances = c.isAbsolute() ? c : new File(root, custom.trim());
        }
        File[] kids = instances.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            Found f = prism(k);
            if (f != null) {
                f.source = source;
                out.add(f);
            }
        }
    }

    private static void scanEach(File dir, List<Found> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (!k.isDirectory()) continue;
            Found f = detectOne(k);
            if (f != null) out.add(f);
        }
    }

    /** Тека, вибрана гравцем: сама збірка, тека зі збірками або .minecraft. */
    public static List<Found> detect(File dir) {
        List<Found> out = new ArrayList<Found>();
        if (dir == null || !dir.isDirectory()) return out;
        Found f = detectOne(dir);
        if (f != null) {
            out.add(f);
            return out;
        }
        if (new File(dir, "launcher_profiles.json").isFile() || new File(dir, "versions").isDirectory()
                && new File(dir, "assets").isDirectory()) {
            scanDotMinecraft(dir, out);
            if (!out.isEmpty()) return dedupe(out);
        }
        if (new File(dir, "instances").isDirectory()) scanPrism(dir, "Prism Launcher", out);
        if (out.isEmpty()) scanEach(dir, out);
        if (out.isEmpty()) scanEach(new File(dir, "instances"), out);
        if (out.isEmpty()) scanEach(new File(dir, "profiles"), out);
        if (out.isEmpty()) scanEach(new File(dir, "Instances"), out);
        // вибрали теку гри всередині збірки (.minecraft Prism)
        if (out.isEmpty() && dir.getParentFile() != null) {
            Found p = detectOne(dir.getParentFile());
            if (p != null) out.add(p);
        }
        // 03.12.2026 (тікет #198): жоден лаунчер не впізнано, але є тека mods: версію гри визначаємо з модів
        if (out.isEmpty()) {
            Found l = loose(dir);
            if (l != null) out.add(l);
        }
        return dedupe(out);
    }

    // ------------------------------------------------------------------ тека без опису збірки (03.12.2026, тікет #198)

    /** Файли й теки сервера модпака, яких грі не треба. */
    static final Set<String> SERVER_SKIP = new HashSet<String>(Arrays.asList(
            "server.properties", "eula.txt", "ops.json", "whitelist.json", "banned-players.json", "banned-ips.json",
            "server-icon.png", "user_jvm_args.txt", "variables.txt", "world", ".fabric-server"));
    /** Версія гри в назві чи версії мода: 1.20.1, 1.21, 26.3. */
    private static final Pattern GAME_TOKEN = Pattern.compile(
            "(?<![0-9.])(1\\.[0-9]{1,2}(?:\\.[0-9]{1,2})?|[2-9][0-9]\\.[0-9]{1,2}(?:\\.[0-9]{1,2})?)(?![0-9])");

    /** Файл чи тека верхнього рівня, яка потрібна лише серверу (скрипти запуску, jar сервера, налаштування сервера). */
    static boolean serverOnly(File k) {
        String low = k.getName().toLowerCase(Locale.ROOT);
        if (SERVER_SKIP.contains(low)) return true;
        if (!k.isFile()) return false;
        return low.endsWith(".bat") || low.endsWith(".sh") || low.endsWith(".cmd") || low.endsWith(".ps1")
                || low.endsWith(".command") || low.endsWith(".jar") || low.endsWith(".exe");
    }

    /** Тека гри: сама тека, її .minecraft чи minecraft, або єдина вкладена тека (до двох рівнів), де є mods. */
    static File gameRoot(File dir, int depth) {
        if (new File(dir, "mods").isDirectory()) return dir;
        for (String n : new String[]{".minecraft", "minecraft"}) {
            File d = new File(dir, n);
            if (new File(d, "mods").isDirectory()) return d;
        }
        if (depth >= 2) return null;
        File only = null;
        File[] kids = dir.listFiles();
        if (kids == null) return null;
        for (File k : kids) {
            if (!k.isDirectory() || k.getName().startsWith(".") || k.getName().equals("__MACOSX")) continue;
            if (only != null) return null;
            only = k;
        }
        return only != null ? gameRoot(only, depth + 1) : null;
    }

    /**
     * Тека гри без опису збірки: завантажувач, під який описано найбільше модів, і версія гри, яку приймають усі (чи
     * майже всі) моди. З кількох однаково придатних версій та, що найчастіше трапляється в назвах і версіях модів
     * (моди для 1.20.1 часто пишуть «[1.20,1.21)», і без назв версія 1.20.6 пройшла б так само). Версію завантажувача
     * не вгадуємо: лаунчер поставить рекомендовану для цієї гри.
     */
    static Found loose(File dir) {
        File root = gameRoot(dir, 0);
        if (root == null) return null;
        Found f = new Found();
        f.source = "zip";
        f.title = dir.getName();
        f.gameDir = root;
        f.loose = true;
        // ops.json і usercache.json бувають і в теці гри (світ по LAN), тож лише те, що є саме в сервера
        for (String n : new String[]{"server.properties", "eula.txt", "run.bat", "run.sh", "user_jvm_args.txt"}) {
            if (new File(root, n).isFile()) f.serverFiles = true;
        }
        File[] jars = new File(root, "mods").listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (jars == null || jars.length == 0) {
            f.problem = "noVersion";
            return f;
        }
        List<ModInfo> infos = new ArrayList<ModInfo>();
        Map<String, Integer> votes = new LinkedHashMap<String, Integer>();
        boolean quiltOnly = false;
        Map<String, Integer> tokens = new LinkedHashMap<String, Integer>();
        for (File j : jars) {
            ModInfo mi = ModInfo.of(j);
            infos.add(mi);
            for (String l : mi.loaders) votes.merge(l, 1, Integer::sum);
            if (mi.loaders.size() == 1 && mi.loaders.contains("quilt")) quiltOnly = true;
            Set<String> seen = new HashSet<String>();
            for (String src : new String[]{j.getName(), mi.version}) {
                if (src == null) continue;
                Matcher m = GAME_TOKEN.matcher(src);
                while (m.find()) if (seen.add(m.group(1))) tokens.merge(m.group(1), 1, Integer::sum);
            }
        }
        String loader = null;
        int best = 0;
        for (String l : new String[]{"forge", "neoforge", "fabric"}) {
            Integer v = votes.get(l);
            if (v != null && v > best) {
                best = v;
                loader = l;
            }
        }
        if ("fabric".equals(loader) && quiltOnly) loader = "quilt";
        if (loader == null) {
            f.problem = "noVersion";
            return f;
        }
        String game = null;
        int bestRejects = Integer.MAX_VALUE, bestAccepts = 0, bestFreq = -1;
        for (Map.Entry<String, Integer> c : tokens.entrySet()) {
            String v = c.getKey();
            if (McRange.parse(v) == null) continue;
            int accepts = 0, rejects = 0;
            for (ModInfo mi : infos) {
                Boolean ok = acceptsGame(mi, loader, v);
                if (ok == null) continue;
                if (ok) accepts++;
                else rejects++;
            }
            if (accepts == 0) continue;
            if (rejects < bestRejects || rejects == bestRejects && c.getValue() > bestFreq) {
                game = v;
                bestRejects = rejects;
                bestAccepts = accepts;
                bestFreq = c.getValue();
            }
        }
        // більше відмов, ніж згод: це не одна версія гри, а суміш; такого не вгадуємо
        if (game == null || bestRejects > bestAccepts) {
            f.problem = "noVersion";
            return f;
        }
        f.mc = game;
        f.loader = loader;
        f.loaderVersion = looseLoader(dir, root, loader, game, infos);
        log.info("Import: " + root + ": " + jars.length + " mods, loader votes " + votes + ", Minecraft " + game
                + " (" + bestAccepts + " mods accept, " + bestRejects + " reject)" + (f.serverFiles ? ", server files" : "")
                + (f.loaderVersion != null ? ", loader version " + f.loaderVersion : ""));
        return finish(f);
    }

    /** Версія Forge в шляху бібліотек сервера: «libraries/net/minecraftforge/forge/1.20.1-47.4.10/». */
    private static final Pattern SERVER_FORGE = Pattern.compile("net[\\\\/]minecraftforge[\\\\/]forge[\\\\/]([0-9][0-9.]*)-([0-9][0-9A-Za-z.\\-]*?)[\\\\/]");
    private static final Pattern SERVER_NEO = Pattern.compile("net[\\\\/]neoforged[\\\\/]neoforge[\\\\/]([0-9][0-9A-Za-z.\\-]*?)[\\\\/]");
    /** Інсталятор поруч: «forge-1.20.1-47.4.10-installer.jar», «neoforge-21.1.77-installer.jar». */
    private static final Pattern INSTALLER_FORGE = Pattern.compile("(?i)^forge-([0-9][0-9.]*)-([0-9][0-9.]*)-installer\\.jar$");
    private static final Pattern INSTALLER_NEO = Pattern.compile("(?i)^neoforge-([0-9][0-9A-Za-z.\\-]*?)-installer\\.jar$");
    /** variables.txt (ServerPackCreator): «MODLOADER_VERSION=47.4.10». */
    private static final Pattern VARIABLES_LOADER = Pattern.compile("(?m)^\\s*(?:MODLOADER_VERSION|LOADER_VERSION|FORGE_VERSION|NEOFORGE_VERSION|FABRIC_LOADER_VERSION)\\s*=\\s*\"?([0-9][0-9A-Za-z.+\\-]*)\"?\\s*$");
    private static final Pattern THREE_PART = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");

    /**
     * 11.12.2026 (тікет #333, Vortex 1.1.3b з архіву: моди потребують Forge 47.4.10, а лаунчер ставив найновіший
     * 47.4.28). Версія завантажувача теки без опису збірки, по черзі: файли сервера ({@code run.bat}, {@code run.sh},
     * {@code user_jvm_args.txt}, тека {@code libraries}), інсталятор Forge чи NeoForge поруч, {@code manifest.json}
     * CurseForge ({@code minecraft.modLoaders[].id}), {@code variables.txt}. Нічого немає: найбільша з найменших версій,
     * яких вимагають самі моди (лише повна, з трьох чисел). І цього немає: null, лаунчер поставить рекомендовану.
     */
    static String looseLoader(File dir, File root, String loader, String game, List<ModInfo> infos) {
        boolean forge = "forge".equals(loader), neo = "neoforge".equals(loader);
        List<File> places = new ArrayList<File>();
        for (File p = root; p != null && places.size() < 4; p = p.getParentFile()) {
            places.add(p);
            if (same(p, dir)) break;
        }
        try {
            for (File p : places) {
                for (String n : new String[]{"run.bat", "run.sh", "user_jvm_args.txt", "startserver.bat", "startserver.sh"}) {
                    String v = fromServerText(new File(p, n), forge, neo, game);
                    if (v != null) return v;
                }
                if (forge) {
                    String[] got = new File(p, "libraries/net/minecraftforge/forge").list();
                    if (got != null) for (String g : got) if (g.startsWith(game + "-")) return g.substring(game.length() + 1);
                } else if (neo) {
                    String[] got = new File(p, "libraries/net/neoforged/neoforge").list();
                    if (got != null && got.length == 1) return got[0];
                }
                File[] top = p.listFiles();
                if (top != null) {
                    for (File x : top) {
                        Matcher m = (forge ? INSTALLER_FORGE : INSTALLER_NEO).matcher(x.getName());
                        if (forge && m.matches() && game.equals(m.group(1))) return m.group(2);
                        if (neo && m.matches()) return m.group(1);
                    }
                }
                File manifest = new File(p, "manifest.json");
                if (manifest.isFile()) {
                    JsonNode j = MAPPER.readTree(manifest);
                    for (JsonNode l : j.path("minecraft").path("modLoaders")) {
                        String id = l.path("id").asText("");
                        if (id.startsWith(loader + "-")) {
                            String v = id.substring(loader.length() + 1);
                            // Fabric у CurseForge: «fabric-0.15.7-1.20.1»
                            if (!forge && !neo && v.endsWith("-" + game)) v = v.substring(0, v.length() - game.length() - 1);
                            if (VERSION.matcher(v).matches()) return v;
                        }
                    }
                }
                File vars = new File(p, "variables.txt");
                if (vars.isFile()) {
                    Matcher m = VARIABLES_LOADER.matcher(new String(java.nio.file.Files.readAllBytes(vars.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                    if (m.find()) return m.group(1);
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Import: loader version files unreadable: " + e);
        }
        String need = null;
        for (ModInfo mi : infos) {
            ModInfo view = forge || neo ? mi.forLoader(loader, game) : mi;
            String min = view.loaderMin.get(loader);
            if ("fabric".equals(loader)) min = LoaderVersion.nestedNeed(view, infos, min); // 23.12.2026: і вкладені моди
            if (min == null || !THREE_PART.matcher(min).matches()) continue;
            if (need == null || ModVersionFix.compare(min, need) > 0) need = min;
        }
        if (need != null) log.info("Import: no loader version in files, the lowest that all mods accept: " + need);
        return need;
    }

    /** Версія завантажувача з тексту скрипта сервера: шлях до його бібліотек. */
    private static String fromServerText(File f, boolean forge, boolean neo, String game) throws IOException {
        if (!f.isFile() || f.length() > 256 * 1024) return null;
        String t = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        if (forge) {
            Matcher m = SERVER_FORGE.matcher(t);
            while (m.find()) if (game.equals(m.group(1))) return m.group(2);
        } else if (neo) {
            Matcher m = SERVER_NEO.matcher(t);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /** Чи приймає мод цю версію гри під цим завантажувачем; null, якщо умови немає. */
    static Boolean acceptsGame(ModInfo mi, String loader, String game) {
        if ("fabric".equals(loader) || "quilt".equals(loader)) {
            return mi.loaders.contains("fabric") && !mi.mcFabric.isEmpty() ? McRange.fabric(mi.mcFabric, game) : null;
        }
        if (!mi.loaders.contains("forge") && !mi.loaders.contains("neoforge")) return null;
        List<String> ranges = mi.forLoader(loader, game).mcMaven;
        if (ranges.isEmpty()) return null;
        Boolean ok = Boolean.TRUE;
        for (String r : ranges) {
            Boolean x = McRange.mavenGame(r, game, loader);
            if (x == null) ok = null;
            else if (!x) return Boolean.FALSE;
        }
        return ok;
    }

    /** Збірка будь-якого відомого формату в цій теці, або null. */
    static Found detectOne(File dir) {
        if (new File(dir, "mmc-pack.json").isFile()) {
            Found f = prism(dir);
            if (f != null) f.source = "Prism Launcher / MultiMC";
            return f;
        }
        if (new File(dir, "minecraftinstance.json").isFile()) return curseForge(dir);
        if (new File(dir, "instance.json").isFile()) return atLauncher(dir);
        if (new File(dir, "profile.json").isFile()) return modrinthOld(dir);
        // Modrinth App 0.8+: профілі без profile.json, опис у базі SQLite самої програми
        File p = dir.getParentFile();
        if (p != null && "profiles".equals(p.getName()) && p.getParentFile() != null
                && p.getParentFile().getName().toLowerCase(Locale.ROOT).contains("modrinth")
                && (new File(dir, "mods").isDirectory() || new File(dir, "saves").isDirectory())) {
            Found f = new Found();
            f.source = "Modrinth App";
            f.title = dir.getName();
            f.gameDir = dir;
            f.problem = "modrinthDb";
            return f;
        }
        return null;
    }

    static Found prism(File dir) {
        File pack = new File(dir, "mmc-pack.json");
        if (!pack.isFile()) return null;
        Found f = new Found();
        f.title = com.gummer.launcher.util.Json.noHtml(cfg(new File(dir, "instance.cfg"), "name"));
        if (f.title == null) f.title = dir.getName();
        File game = new File(dir, ".minecraft");
        if (!game.isDirectory()) game = new File(dir, "minecraft");
        f.gameDir = game;
        try {
            for (JsonNode c : MAPPER.readTree(pack).path("components")) {
                String uid = c.path("uid").asText(""), v = c.path("version").asText(null);
                if (v == null) continue;
                switch (uid) {
                    case "net.minecraft":
                        f.mc = v;
                        break;
                    case "net.fabricmc.fabric-loader":
                        loader(f, "fabric", v);
                        break;
                    case "org.quiltmc.quilt-loader":
                        loader(f, "quilt", v);
                        break;
                    case "net.minecraftforge":
                        loader(f, "forge", v);
                        break;
                    case "net.neoforged":
                        loader(f, "neoforge", v);
                        break;
                    default:
                        break;
                }
            }
        } catch (IOException e) {
            f.problem = "unreadable";
        }
        return finish(f);
    }

    /**
     * 19.12.2026 (Сергій: FTB Continuum 2, перенесений з застосунку CurseForge, «лаунчер не шарить шо збірку треба
     * оновити»; гаммер: «mrpack.json був порожнім»). Модпак, з якого інший лаунчер поставив збірку: {сайт (curseforge чи
     * modrinth), projectId (CurseForge з «cf-»), id версії, номер версії або null} або null (збірка своя чи опису немає).
     * CurseForge: {@code minecraftinstance.json} ({@code installedModpack.addonID}, {@code installedFile.id}); Prism і
     * MultiMC: {@code instance.cfg} ({@code ManagedPackType} flame чи modrinth); старий Modrinth App: {@code profile.json}
     * ({@code metadata.linked_data}). Тека гри: та, що в {@link Found#gameDir}.
     */
    public static String[] packRef(File gameDir) {
        if (gameDir == null) return null;
        try {
            File cf = new File(gameDir, "minecraftinstance.json");
            if (cf.isFile()) {
                JsonNode j = MAPPER.readTree(cf), mp = j.path("installedModpack"), file = mp.path("installedFile");
                long project = mp.path("addonID").asLong(j.path("projectID").asLong(0));
                long id = file.path("id").asLong(j.path("fileID").asLong(0));
                if (project <= 0 || id <= 0) return null;
                String number = j.path("manifest").path("version").asText("");
                if (number.isEmpty()) number = file.path("displayName").asText("");
                return new String[]{"curseforge", com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + project, String.valueOf(id),
                        number.isEmpty() ? null : number};
            }
            File parent = gameDir.getAbsoluteFile().getParentFile();
            File cfg = parent == null ? null : new File(parent, "instance.cfg");
            if (cfg != null && cfg.isFile() && "true".equalsIgnoreCase(String.valueOf(cfg(cfg, "ManagedPack")))) {
                String type = String.valueOf(cfg(cfg, "ManagedPackType")).toLowerCase(Locale.ROOT);
                String project = cfg(cfg, "ManagedPackID"), id = cfg(cfg, "ManagedPackVersionID"), number = cfg(cfg, "ManagedPackVersionName");
                if (project == null || id == null || project.isEmpty() || id.isEmpty()) return null;
                if ("flame".equals(type) && project.matches("[0-9]+") && id.matches("[0-9]+")) {
                    return new String[]{"curseforge", com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + project, id, number};
                }
                if ("modrinth".equals(type)) return new String[]{"modrinth", project, id, number};
                return null;
            }
            File pj = new File(gameDir, "profile.json");
            if (pj.isFile()) {
                JsonNode ld = MAPPER.readTree(pj).path("metadata").path("linked_data");
                String project = ld.path("project_id").asText(""), id = ld.path("version_id").asText("");
                if (!project.isEmpty() && !id.isEmpty()) return new String[]{"modrinth", project, id, null};
            }
        } catch (IOException | RuntimeException e) {
            log.log(java.util.logging.Level.FINE, "No modpack reference in " + gameDir, e);
        }
        return null;
    }

    /** Записати в mrpack.json модпак з {@link #packRef}: тоді збірка оновлюється, як поставлена зі сторінки модпака. */
    public static boolean putPack(ObjectNode info, String[] ref) {
        if (info == null || ref == null) return false;
        boolean curse = "curseforge".equals(ref[0]);
        if (curse) info.put("source", "curseforge");
        info.put("projectId", ref[1]);
        info.put(curse ? "cfFileId" : "mrVersionId", ref[2]);
        if (ref[3] != null && !info.hasNonNull("versionNumber")) info.put("versionNumber", ref[3]);
        return true;
    }

    static Found curseForge(File dir) {
        Found f = new Found();
        f.source = "CurseForge";
        f.gameDir = dir;
        f.title = dir.getName();
        try {
            JsonNode j = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(new File(dir, "minecraftinstance.json")));
            f.title = j.path("name").asText(dir.getName());
            JsonNode b = j.path("baseModLoader");
            f.mc = b.path("minecraftVersion").asText(null);
            if (f.mc == null || f.mc.isEmpty()) f.mc = j.path("gameVersion").asText(null);
            String name = b.path("name").asText(""); // forge-47.2.0, fabric-0.15.7-1.20.1, neoforge-21.1.77, quilt-0.26.0-1.20.1
            int dash = name.indexOf('-');
            if (dash > 0) {
                String kind = name.substring(0, dash).toLowerCase(Locale.ROOT), v = name.substring(dash + 1);
                if (f.mc != null && v.endsWith("-" + f.mc) && !"forge".equals(kind)) v = v.substring(0, v.length() - f.mc.length() - 1);
                if ("forge".equals(kind) || "fabric".equals(kind) || "quilt".equals(kind) || "neoforge".equals(kind)) loader(f, kind, v);
            }
        } catch (IOException e) {
            f.problem = "unreadable";
        }
        return finish(f);
    }

    static Found atLauncher(File dir) {
        Found f = new Found();
        f.source = "ATLauncher";
        f.gameDir = dir;
        f.title = dir.getName();
        try {
            JsonNode j = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(new File(dir, "instance.json")));
            JsonNode l = j.path("launcher");
            if (l.isMissingNode() && !j.has("id")) return null; // чужий instance.json
            f.title = l.path("name").asText(dir.getName());
            f.mc = j.path("id").asText(null);
            JsonNode lv = l.path("loaderVersion");
            String type = lv.path("type").asText("").toLowerCase(Locale.ROOT);
            String v = lv.path("version").asText(null);
            if (v != null && (type.equals("fabric") || type.equals("quilt") || type.equals("forge") || type.equals("neoforge"))) {
                loader(f, type, v);
            }
        } catch (IOException e) {
            f.problem = "unreadable";
        }
        return finish(f);
    }

    static Found modrinthOld(File dir) {
        Found f = new Found();
        f.source = "Modrinth App";
        f.gameDir = dir;
        f.title = dir.getName();
        try {
            JsonNode j = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(new File(dir, "profile.json")));
            JsonNode m = j.path("metadata");
            f.title = m.path("name").asText(dir.getName());
            f.mc = m.path("game_version").asText(null);
            String kind = m.path("loader").asText("vanilla").toLowerCase(Locale.ROOT);
            String v = m.path("loader_version").path("id").asText(null);
            if (v != null && !"vanilla".equals(kind)) loader(f, kind, v);
        } catch (IOException e) {
            f.problem = "unreadable";
        }
        return finish(f);
    }

    /** Офіційний лаунчер і TLauncher: профілі з launcher_profiles.json (або всі версії, якщо профілів немає). */
    static void scanDotMinecraft(File dot, List<Found> out) {
        if (!dot.isDirectory()) return;
        List<String[]> profiles = new ArrayList<String[]>(); // name, versionId, gameDir, лаунчер
        // 19.11.2026 (власник: «СКлаунчер визначило як тлаунчер»): .minecraft спільна для офіційного лаунчера, SKlauncher
        // і TLauncher, тож назва береться за їхніми слідами: TLauncher пише свій файл профілів, SKlauncher лишає
        // теку sklauncher і sklauncher-fx.jar
        boolean sk = new File(dot, "sklauncher").isDirectory() || new File(dot, "sklauncher-fx.jar").isFile();
        for (String pf : new String[]{"launcher_profiles.json", "TlauncherProfiles.json", "tlauncher_profiles.json"}) {
            File f = new File(dot, pf);
            String who = pf.toLowerCase(Locale.ROOT).startsWith("tlauncher") ? "TLauncher" : sk ? "SKlauncher" : "Minecraft Launcher";
            if (!f.isFile()) continue;
            try {
                JsonNode ps = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(f)).path("profiles");
                for (Iterator<Map.Entry<String, JsonNode>> it = ps.fields(); it.hasNext(); ) {
                    JsonNode p = it.next().getValue();
                    String v = p.path("lastVersionId").asText(null);
                    String name = p.path("name").asText("");
                    String type = p.path("type").asText("");
                    // 16.12.2026 (гаммер: «створив в склаунчері latest release, створив там світ, але бачу в лаунчері лише
                    // gummervibe збірку»): профіль «останній реліз» (type latest-release, без lastVersionId і без назви)
                    // пропускався. Його версія: найновіша встановлена ванільна версія цього типу у versions/. Профіль, у
                    // якому ще не грали (lastUsed = created), нічого не має, тож його немає і в списку
                    if (v == null || v.startsWith("latest-") || type.startsWith("latest-")) {
                        boolean snap = "latest-snapshot".equals(type) || "latest-snapshot".equals(v);
                        String used = p.path("lastUsed").asText(""), created = p.path("created").asText("");
                        v = used.isEmpty() || used.equals(created) ? null : newestInstalled(dot, snap ? "snapshot" : "release");
                        if (v == null) continue;
                        if (name.isEmpty()) name = com.skcraft.launcher.util.SharedLocale.tr(snap ? "import.latestSnapshot" : "import.latestRelease", v);
                    }
                    profiles.add(new String[]{name.isEmpty() ? v : name, v, p.path("gameDir").asText(null), who, p.path("lastUsed").asText("")});
                }
            } catch (IOException e) {
                log.info("Unreadable " + f + ": " + e);
            }
        }
        if (profiles.isEmpty()) {
            File[] vs = new File(dot, "versions").listFiles();
            String who = sk ? "SKlauncher" : new File(dot, "TlauncherProfiles.json").isFile() ? "TLauncher" : "Minecraft Launcher";
            if (vs != null) for (File v : vs) if (new File(v, v.getName() + ".json").isFile()) profiles.add(new String[]{v.getName(), v.getName(), null, who});
        }
        // Окрема тека гри профілю (SKlauncher і TLauncher так ставлять модпаки) належить лише цій збірці і копіюється
        // цілком, як збірка Prism. Сама .minecraft спільна: без файлів лаунчерів і без тек інших профілів у ній.
        // 05.12.2026 (тікет #248, збірка Veriti з TLauncher): TLauncher ставить свої збірки в versions/<назва> (там mods,
        // config, saves), а в профілі теки гри не пише. Раніше бралась сама .minecraft, де модів цієї збірки немає
        for (String[] p : profiles) {
            if (p[2] == null || p[2].trim().isEmpty()) {
                File vd = new File(new File(dot, "versions"), p[1]);
                if (new File(vd, "mods").isDirectory()) p[2] = vd.getAbsolutePath();
            }
        }
        List<Found> shared = new ArrayList<Found>();
        List<File> own = new ArrayList<File>();
        for (String[] p : profiles) {
            File gd = gameDirOf(dot, p[2]);
            if (!same(gd, dot)) own.add(gd);
        }
        for (String[] p : profiles) {
            Found f = new Found();
            f.source = p[3];
            f.title = p[0].isEmpty() ? p[1] : p[0];
            f.gameDir = gameDirOf(dot, p[2]);
            f.dotMinecraft = same(f.gameDir, dot);
            if (f.dotMinecraft) f.nested.addAll(own);
            if (p.length > 4 && !p[4].isEmpty()) {
                try {
                    f.played = java.time.OffsetDateTime.parse(p[4]).toInstant().toEpochMilli();
                } catch (RuntimeException ignored) {
                    // інший формат дати: візьметься з файлів гри
                }
            }
            versionJson(f, dot, p[1], 0);
            // 05.12.2026 (тікет #248): json збірки TLauncher без inheritsFrom, і версією гри ставала назва «Veriti»
            // (у лозі «forge Veriti-47.4.28»). Версія з бібліотек певніша за id, що не схожий на версію гри
            if (f.libMc != null && (f.mc == null || !looksLikeGame(f.mc))) f.mc = f.libMc;
            // 23.12.2026 (тікет #547, збірка «d8» з TLauncher): у Fabric для Minecraft 26.x бібліотеки intermediary вже немає,
            // і версією гри знову ставала назва збірки. Точна версія записана в самому jar гри
            if (f.mc == null || !looksLikeGame(f.mc)) {
                String jar = jarVersion(dot, p[1]);
                if (jar != null) f.mc = jar;
            }
            if (f.mc == null) parseVersionId(f, p[1]);
            shared.add(f);
            out.add(finish(f));
        }
        for (Found f : shared) {
            if (!f.dotMinecraft) continue;
            for (Found o : shared) {
                if (o == f || !o.dotMinecraft || o.mc == null || o.mc.equals(f.mc)) continue;
                f.otherMc.add(o.mc);
                if (!"vanilla".equals(o.loader)) f.otherModded = true;
            }
        }
    }

    /**
     * 16.12.2026 (гаммер: «а якшо збірок буде десятки? сотні? ... має бути пошук, сортування»): коли грали востаннє, для
     * сортування «Спершу нещодавні». Prism і PolyMC: lastLaunchTime з instance.cfg; офіційний лаунчер, SKlauncher,
     * TLauncher: lastUsed профілю; решта: час logs/latest.log чи options.txt. 0: невідомо. Лише кілька звертань до диска.
     */
    public static long playedOf(Found f) {
        if (f.gameDir == null) return f.played;
        String last = cfg(new File(f.gameDir.getAbsoluteFile().getParentFile(), "instance.cfg"), "lastLaunchTime");
        if (last != null) {
            try {
                long t = Long.parseLong(last.trim());
                if (t > 0) return t;
            } catch (NumberFormatException ignored) {
                // далі з профілю чи файлів
            }
        }
        if (f.played > 0) return f.played;
        return Math.max(new File(f.gameDir, "logs/latest.log").lastModified(), new File(f.gameDir, "options.txt").lastModified());
    }

    /**
     * 16.12.2026 (гаммер: «можна позначити, але дати можливість вибрати - а якшо шось пішло не так і гравець захоче її
     * імпортнути ще раз?»): позначає знайдені збірки, які вже переносили. Перенос пише в mrpack.json importedPath (тека
     * гри оригіналу), mc і loader; збігаються всі три: та сама збірка (у спільній .minecraft профілі різняться версією
     * чи модлоадером). Видалену з лаунчера збірку вже не позначить.
     */
    public static void markImported(List<Found> found, Iterable<com.skcraft.launcher.Instance> instances) {
        List<Object[]> done = new ArrayList<Object[]>(); // {тека, mc, loader, назва}
        for (com.skcraft.launcher.Instance i : instances) {
            JsonNode n = MrpackPacks.info(i);
            if (n == null || !n.hasNonNull("importedPath")) continue;
            done.add(new Object[]{new File(n.path("importedPath").asText()), n.path("mc").asText(""), n.path("loader").asText("vanilla"), i.getTitle()});
        }
        for (Found f : found) {
            f.importedAs = null;
            if (f.gameDir == null) continue;
            for (Object[] x : done) {
                if (String.valueOf(f.mc).equals(x[1]) && String.valueOf(f.loader).equals(x[2]) && same((File) x[0], f.gameDir)) {
                    f.importedAs = (String) x[3];
                    break;
                }
            }
        }
    }

    /**
     * 16.12.2026 (гаммер: «без зайвих прогрузок того самого при кожному відкриванні»): розмір і кількість світів знайдених
     * збірок на час роботи лаунчера. Раніше кожне відкриття імпорту проходило всі файли кожної збірки (сотні збірок по
     * кілька ГБ: десятки секунд диска). Відбиток: тека гри, профіль і час зміни кожного файла й теки першого рівня та
     * кожного світу; гра в іншому лаунчері міняє logs і options.txt, новий мод теку mods, тож відбиток змінюється.
     */
    private static final Map<String, long[]> MEASURED = new java.util.concurrent.ConcurrentHashMap<String, long[]>();

    /** {розмір, світи} з минулого заміру, якщо збірка відтоді не змінилась, або null. */
    public static long[] measured(Found f) {
        return f.gameDir == null ? null : MEASURED.get(stamp(f));
    }

    public static void remember(Found f, String stamp, long bytes, int worlds) {
        if (MEASURED.size() > 2000) MEASURED.clear();
        MEASURED.put(stamp, new long[]{bytes, worlds});
    }

    /** Відбиток збірки для {@link #measured}: кілька звертань до диска замість обходу всіх файлів. */
    public static String stamp(Found f) {
        File d = f.gameDir;
        long sum = d.lastModified();
        int n = 0;
        for (File dir : new File[]{d, new File(d, "saves")}) {
            File[] kids = dir.listFiles();
            if (kids == null) continue;
            for (File k : kids) {
                sum += k.lastModified() * 31 + k.getName().hashCode();
                n++;
            }
        }
        return d.getAbsolutePath() + "|" + f.title + "|" + f.mc + "|" + f.loader + "|" + n + "|" + sum;
    }

    /** Найновіша встановлена ванільна версія типу release чи snapshot у {@code versions/}, або null. */
    static String newestInstalled(File dot, String type) {
        String best = null, bestTime = "";
        File[] vs = new File(dot, "versions").listFiles(File::isDirectory);
        if (vs == null) return null;
        for (File v : vs) {
            File j = new File(v, v.getName() + ".json");
            if (!j.isFile()) continue;
            try {
                JsonNode n = MAPPER.readTree(j);
                if (!type.equals(n.path("type").asText()) || n.has("inheritsFrom")) continue;
                String t = n.path("releaseTime").asText("");
                if (best == null || t.compareTo(bestTime) > 0) {
                    best = n.path("id").asText(v.getName());
                    bestTime = t;
                }
            } catch (IOException e) {
                log.info("Unreadable " + j + ": " + e);
            }
        }
        return best;
    }

    /**
     * Чи світ належить цій збірці: у спільній .minecraft світ з версією гри іншого профілю (і не цієї збірки) належить
     * тому профілю. Світ без версії чи з версією, якої немає в жодного профілю, належить усім.
     */
    public static boolean worldOf(Found f, File world) {
        if (f.otherMc.isEmpty()) return true;
        String v;
        try {
            v = com.gummer.launcher.util.LevelDat.read(new File(world, "level.dat")).version;
        } catch (IOException e) {
            return true;
        }
        return v == null || v.equals(f.mc) || !f.otherMc.contains(v);
    }

    /** versions/<id>/<id>.json: inheritsFrom дає версію гри, бібліотеки дають завантажувач. */
    private static void versionJson(Found f, File dot, String id, int depth) {
        File j = new File(new File(new File(dot, "versions"), id), id + ".json");
        if (!j.isFile() || depth > 3) return;
        try {
            JsonNode v = MAPPER.readTree(j);
            for (JsonNode lib : v.path("libraries")) {
                String n = lib.path("name").asText("");
                String[] g = n.split(":");
                if (g.length < 3) continue;
                String ga = g[0] + ":" + g[1];
                if (ga.equals("net.fabricmc:fabric-loader")) loader(f, "fabric", g[2]);
                else if (ga.equals("org.quiltmc:quilt-loader")) loader(f, "quilt", g[2]);
                else if (ga.equals("net.minecraftforge:forge") || ga.equals("net.minecraftforge:fmlloader")) {
                    String fv = g[2]; // 1.20.1-47.2.0 (finish додасть версію гри назад)
                    loader(f, "forge", fv.contains("-") ? fv.substring(fv.indexOf('-') + 1) : fv);
                    if (fv.contains("-") && looksLikeGame(fv.substring(0, fv.indexOf('-')))) f.libMc = fv.substring(0, fv.indexOf('-'));
                } else if (ga.equals("net.neoforged:neoforge")) {
                    loader(f, "neoforge", g[2]);
                    if (f.libMc == null) f.libMc = neoMc(g[2]);
                } else if (ga.equals("net.fabricmc:intermediary") || ga.equals("org.quiltmc:hashed")) {
                    if (looksLikeGame(g[2])) f.libMc = g[2];
                }
            }
            String parent = v.path("inheritsFrom").asText(null);
            if (parent != null) {
                if (f.mc == null) f.mc = parent;
                versionJson(f, dot, parent, depth + 1);
            } else if (f.mc == null) {
                f.mc = v.path("id").asText(id);
            }
        } catch (IOException e) {
            log.info("Unreadable " + j + ": " + e);
        }
    }

    /** Версія гри з {@code version.json} усередині {@code versions/<id>/<id>.jar} (є з 1.14), або null. */
    static String jarVersion(File dot, String id) {
        File versions = new File(dot, "versions");
        List<String> names = new ArrayList<String>();
        names.add(id);
        try {
            File j = new File(new File(versions, id), id + ".json");
            String jar = j.isFile() ? MAPPER.readTree(j).path("jar").asText("") : "";
            if (!jar.isEmpty()) names.add(jar);
        } catch (IOException e) {
            log.info("Unreadable json of " + id + ": " + e);
        }
        for (String n : names) {
            File jar = new File(new File(versions, n), n + ".jar");
            if (!jar.isFile()) continue;
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
                java.util.zip.ZipEntry e = z.getEntry("version.json");
                if (e == null) {
                    String old = oldJarVersion(z);
                    if (old != null) return old;
                    continue;
                }
                try (java.io.InputStream in = z.getInputStream(e)) {
                    String v = MAPPER.readTree(in).path("id").asText("").split(" ")[0]; // 1.14: «1.14 / 5dac5567e13e46bdb0c1d90aa8d8b3f7»
                    if (looksLikeGame(v)) return v;
                }
            } catch (IOException e) {
                log.info("Unreadable " + jar + ": " + e);
            }
        }
        return null;
    }

    /**
     * 25.12.2026 (тікет #664, клієнт BatMod): до 1.14 version.json у jar гри немає, і версією ставала назва збірки. Сама гра
     * тримає свою версію окремим рядком у кількох класах (перевірено на jar Mojang 1.6.4-1.13.2: від 6 класів, інші
     * версії щонайбільше в одному). Береться найчастіша, якщо вона є хоч у трьох класах. Читається лише, коли інакше
     * версії не видно.
     */
    static String oldJarVersion(java.util.zip.ZipFile z) throws IOException {
        Map<String, Integer> seen = new LinkedHashMap<String, Integer>();
        for (java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
            java.util.zip.ZipEntry e = en.nextElement();
            if (!e.getName().endsWith(".class") || e.getSize() > 4_000_000) continue;
            Set<String> here = new HashSet<String>();
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(z.getInputStream(e)))) {
                if (in.readInt() != 0xCAFEBABE) continue;
                in.readInt();
                int n = in.readUnsignedShort();
                for (int i = 1; i < n; i++) {
                    int tag = in.readUnsignedByte();
                    if (tag == 1) {
                        String v = in.readUTF();
                        if (v.length() <= 8 && v.startsWith("1.") && PLAIN.matcher(v).matches()) here.add(v);
                    } else if (tag == 5 || tag == 6) {
                        in.readLong();
                        i++; // long і double займають два місця
                    } else if (tag == 7 || tag == 8 || tag == 16 || tag == 19 || tag == 20) {
                        in.readUnsignedShort();
                    } else if (tag == 15) {
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    } else {
                        in.readInt();
                    }
                }
            } catch (IOException bad) {
                continue; // один зіпсований клас не заважає решті
            }
            for (String v : here) seen.merge(v, 1, Integer::sum);
        }
        String best = null;
        for (Map.Entry<String, Integer> e : seen.entrySet()) {
            if (e.getValue() >= 3 && (best == null || e.getValue() > seen.get(best))) best = e.getKey();
        }
        return best;
    }

    /**
     * 23.12.2026 (тікет #547): збірку перенесли раніше, і версією гри в ній записано назву. Поки оригінал на місці,
     * версія береться з нього і записується в збірку. Повертає версію або null.
     */
    public static String healVersion(com.skcraft.launcher.Instance instance) {
        JsonNode n = MrpackPacks.info(instance);
        if (n == null || !n.hasNonNull("importedPath") || looksLikeGame(n.path("mc").asText(""))) return null;
        File dir = new File(n.path("importedPath").asText()), versions = dir.getParentFile();
        String v;
        if (new File(dir, "versions").isDirectory()) {
            v = jarVersion(dir, n.path("mc").asText("")); // тікет #664: збірка зі спільної .minecraft, у mc лишилась назва версії
        } else {
            if (versions == null || !"versions".equals(versions.getName()) || versions.getParentFile() == null) return null;
            v = jarVersion(versions.getParentFile(), dir.getName());
        }
        if (v == null) return null;
        try {
            ObjectNode o = n.deepCopy();
            o.put("mc", v);
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(instance.getDir(), MrpackPacks.INFO), o);
            MrpackPacks.forgetInfo(instance.getDir());
        } catch (IOException e) {
            log.warning("Could not save the game version of " + instance.getName() + ": " + e);
            return null;
        }
        log.info("Game version of " + instance.getName() + ": " + n.path("mc").asText("") + " -> " + v);
        return v;
    }

    private static final Pattern FABRIC_ID = Pattern.compile("(fabric|quilt)-loader-([0-9A-Za-z.+_-]+?)-([0-9][0-9A-Za-z.\\-]*)");
    private static final Pattern FORGE_ID = Pattern.compile("([0-9][0-9.]*)-forge-?([0-9][0-9A-Za-z.\\-]*)");
    private static final Pattern NEO_ID = Pattern.compile("neoforge-([0-9]+\\.[0-9]+\\.[0-9A-Za-z.\\-]+)");
    private static final Pattern PLAIN = Pattern.compile("[0-9]+\\.[0-9]+(\\.[0-9]+)?");

    /** Без json версії: за самою назвою (fabric-loader-0.15.11-1.20.1, 1.20.1-forge-47.2.0, neoforge-21.1.77, 1.20.1). */
    static void parseVersionId(Found f, String id) {
        Matcher m = FABRIC_ID.matcher(id);
        if (m.matches()) {
            f.mc = m.group(3);
            loader(f, m.group(1), m.group(2));
            return;
        }
        m = FORGE_ID.matcher(id);
        if (m.matches()) {
            f.mc = m.group(1);
            loader(f, "forge", m.group(2));
            return;
        }
        m = NEO_ID.matcher(id);
        if (m.matches()) {
            f.mc = neoMc(m.group(1));
            loader(f, "neoforge", m.group(1));
            return;
        }
        Matcher p = Pattern.compile("^(" + PLAIN.pattern() + ")").matcher(id);
        if (p.find()) f.mc = p.group(1); // 1.20.1-OptiFine_HD_U_I6 і подібне: ваніль
    }

    /** Схоже на версію гри: 1.20.1, 26.3, 26.3-snapshot-9, b1.7.3, a1.0.4, 23w13a. */
    public static boolean looksLikeGame(String v) {
        return v != null && v.matches("(?:[ab]?[0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:[-_][0-9A-Za-z.\\-]+)?|[0-9]{2}w[0-9]{2}[a-z])");
    }

    /**
     * NeoForge 21.1.x = Minecraft 1.21.1, 20.4.x = 1.20.4, 21.0.x = 1.21. 23.12.2026 (тікет #604): 26.3.0.119 = 26.3, а
     * виходило «1.26.3», і імпортована збірка вічно писала «Необхідне оновлення».
     */
    static String neoMc(String v) {
        return com.gummer.launcher.forge.ForgeVersions.neoMc(v);
    }

    private static void loader(Found f, String kind, String v) {
        if (v == null || v.isEmpty()) return;
        f.loader = kind;
        f.loaderVersion = v;
    }

    /** Звести до формату лаунчера і перевірити, що імпортувати можна. */
    private static Found finish(Found f) {
        if (f == null) return null;
        if (f.problem != null) return f;
        // 25.12.2026 (тікет #664): «BatMod» теж проходило, збірка переносилась і потім не встановлювалась. Світи з неї
        // переносяться і так ({@link WorldImport}). Лише слово без жодної цифри: дивні, але справжні версії не чіпаються
        if (f.mc == null || !VERSION.matcher(f.mc).matches() || !looksLikeGame(f.mc) && !f.mc.matches(".*[0-9].*")) {
            f.problem = "noVersion";
            return f;
        }
        if (f.loaderVersion != null && !VERSION.matcher(f.loaderVersion).matches()) {
            f.problem = "noVersion";
            return f;
        }
        // Forge у лаунчері повною версією maven: 1.20.1-47.2.0
        if ("forge".equals(f.loader) && f.loaderVersion != null && !f.loaderVersion.startsWith(f.mc + "-")) {
            f.loaderVersion = f.mc + "-" + f.loaderVersion;
        }
        if (f.gameDir == null || !f.gameDir.isDirectory()) f.problem = "noFiles";
        return f;
    }

    /** Тека гри профілю launcher_profiles.json: своя, якщо задана і існує (відносна від .minecraft), інакше .minecraft. */
    static File gameDirOf(File dot, String gameDir) {
        if (gameDir == null || gameDir.trim().isEmpty()) return dot;
        File gd = new File(gameDir.trim());
        if (!gd.isAbsolute()) gd = new File(dot, gameDir.trim());
        return gd.isDirectory() ? gd : dot;
    }

    static boolean same(File a, File b) {
        try {
            return a.getCanonicalFile().equals(b.getCanonicalFile());
        } catch (IOException e) {
            return a.getAbsoluteFile().equals(b.getAbsoluteFile());
        }
    }

    /** Чи лежить {@code inner} у {@code outer} (або це вона сама). */
    static boolean inside(File inner, File outer) {
        try {
            return inner.getCanonicalFile().toPath().startsWith(outer.getCanonicalFile().toPath());
        } catch (IOException e) {
            return inner.getAbsoluteFile().toPath().startsWith(outer.getAbsoluteFile().toPath());
        }
    }

    /** Чи копіювати файл чи теку верхнього рівня теки гри. */
    static boolean copyTop(Found f, File k) {
        String n = k.getName();
        String low = n.toLowerCase(Locale.ROOT);
        if (SKIP.contains(n) || SKIP.contains(low) || low.endsWith(".log") || low.endsWith(".tmp")) return false;
        if (f.loose && serverOnly(k)) return false; // 03.12.2026: скрипти, jar і налаштування сервера модпака
        if (!f.dotMinecraft) return true;
        if (DOT_SKIP.contains(low)) return false;
        for (String p : DOT_SKIP_PREFIX) if (low.startsWith(p)) return false;
        if (k.isFile() && (low.endsWith(".jar") || low.endsWith(".exe"))) return false; // sklauncher-fx.jar, TLauncher.exe
        for (File o : f.nested) if (inside(o, k)) return false; // тека іншого профілю чи тека з ними
        return true;
    }

    /** Значення з ini-подібного файлу (instance.cfg, prismlauncher.cfg), або null. */
    static String cfg(File f, String key) {
        if (!f.isFile()) return null;
        try (BufferedReader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith(key + "=")) return line.substring(key.length() + 1).trim();
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    // ------------------------------------------------------------------ копіювання

    /** Що буде скопійовано (верхній рівень теки гри). */
    static List<File> sources(Found f, boolean worlds) {
        List<File> out = new ArrayList<File>();
        File[] kids = f.gameDir.listFiles();
        if (kids == null) return out;
        for (File k : kids) {
            String n = k.getName();
            if (!worlds && n.equals("saves")) continue;
            if (!copyTop(f, k)) continue;
            // 16.12.2026: спільна .minecraft кількох профілів: моди профілю з модлоадером не у ванільну збірку, а світи
            // лише свої (кожен світ окремо, див. worldOf і savesWorld)
            if (f.dotMinecraft && f.otherModded && "vanilla".equals(f.loader) && n.equals("mods")) continue;
            // 17.12.2026 (тест 1.46, гаммер: «бекграунд на 26.4 поставився з гаммервайбу»): у ванільну збірку зі
            // спільної .minecraft, де є профілі з модами, лише файли самої гри, без тек модів (config, customnpcs,
            // XaeroWorldMap...); скріншоти спільні для всіх профілів, з них лаунчер бере фон збірки, тож коли в теці
            // кілька версій гри, їх не переносимо (вони лишаються в .minecraft)
            if (f.dotMinecraft && f.otherModded && "vanilla".equals(f.loader) && !VANILLA_FILES.contains(n)) continue;
            if (f.dotMinecraft && !f.otherMc.isEmpty() && n.equals("screenshots")) continue;
            if (f.dotMinecraft && !f.otherMc.isEmpty() && n.equals("saves") && k.isDirectory()) {
                File[] ws = k.listFiles();
                if (ws != null) for (File w : ws) if (!w.isDirectory() || worldOf(f, w)) out.add(w);
                continue;
            }
            out.add(k);
        }
        return out;
    }

    /** Розмір того, що буде скопійовано. */
    public static long size(Found f, boolean worlds) {
        long s = 0;
        for (File k : sources(f, worlds)) s += com.gummer.launcher.util.Uninstall.size(k);
        return s;
    }

    private volatile double progress = -1;
    private volatile String status = "";

    @Override
    public double getProgress() {
        return progress;
    }

    @Override
    public String getStatus() {
        return status;
    }

    /** Створити збірку з знайденої. @return назва нової збірки */
    public String importOne(Launcher launcher, Found f, boolean worlds) throws Exception {
        return importInto(launcher.getInstancesDir(), f, worlds);
    }

    /** Як вище, у вказану теку збірок (для перевірки без лаунчера). */
    public String importInto(File instancesDir, Found f, boolean worlds) throws Exception {
        if (f.problem != null) throw new IOException("Cannot import " + f + ": " + f.problem);
        status = f.title;
        progress = -1;
        List<File> src = sources(f, worlds);
        long total = 0;
        for (File k : src) total += com.gummer.launcher.util.Uninstall.size(k);
        com.gummer.launcher.install.DiskSpaceException.check(instancesDir, total);

        String slug = f.title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) slug = "import";
        if (slug.length() > 40) slug = slug.substring(0, 40);
        String name = MrpackPacks.PREFIX + slug;
        File dir = new File(instancesDir, name);
        for (int n = 2; dir.exists(); n++) {
            name = MrpackPacks.PREFIX + slug + "-" + n;
            dir = new File(instancesDir, name);
        }
        final File content = new File(dir, "minecraft");
        content.mkdirs();
        try {
            final long all = Math.max(1, total);
            final long[] done = {0};
            for (File k : src) {
                final Path from = k.toPath();
                // світ із saves спільної .minecraft (sources кладе їх по одному): у saves збірки
                boolean world = f.dotMinecraft && k.getParentFile().equals(new File(f.gameDir, "saves"));
                final Path to = new File(world ? new File(content, "saves") : content, k.getName()).toPath();
                Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException {
                        if (com.gummer.launcher.util.CloudFiles.isLink(d, a)) return FileVisitResult.SKIP_SUBTREE; // junction, symlink (тека OneDrive не посилання)
                        Files.createDirectories(to.resolve(from.relativize(d).toString()));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                        if (!com.gummer.launcher.util.CloudFiles.isFile(file, a)) return FileVisitResult.CONTINUE;
                        Path t = to.resolve(from.relativize(file).toString());
                        if (t.getParent() != null) Files.createDirectories(t.getParent());
                        Files.copy(file, t, StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS);
                        done[0] += a.size();
                        progress = (double) done[0] / all;
                        status = f.title + ": " + from.getParent().relativize(file);
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException e) {
                        log.info("Import: skipped " + file + ": " + e); // зайнятий чи без доступу: решта копіюється
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
            ObjectNode info = MAPPER.createObjectNode();
            info.put("name", f.title.length() > InstanceCopies.MAX_TITLE ? f.title.substring(0, InstanceCopies.MAX_TITLE) : f.title);
            info.put("mc", f.mc);
            info.put("loader", f.loader);
            if (f.loaderVersion != null) info.put("loaderVersion", f.loaderVersion);
            info.put("importedFrom", f.source);
            info.put("importedPath", f.gameDir.getAbsolutePath());
            putPack(info, packRef(f.gameDir));
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(new File(dir, MrpackPacks.INFO), info);
            MrpackPacks.forgetInfo(dir);
        } catch (Exception e) {
            InstanceCopies.deleteQuietly(dir);
            throw e;
        }
        log.info("Imported " + f + " as " + name);
        return name;
    }
}
