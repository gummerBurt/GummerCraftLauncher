/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.lan.FriendNet;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 26.11.2026 (власник: «гру з другом дуже просять ... автоматизована гра з другом»): логіка помічника «Гра з другом».
 * Ставить мод під завантажувач і версію збірки, сам налаштовує його і, на Windows, дозволяє Java в брандмауері.
 * ТЗ і таблиці версій: «Лаунчер - робоча/НАБОРИ-МОДІВ.md».
 * <ul>
 * <li>одна мережа: LAN World Plug-n-Play ({@code mcwifipnp}, Fabric і Forge 1.15.2+, NeoForge 1.20+), де його немає,
 * Allow Offline Lan Join (Forge 1.8.9-1.12.2), далі EasyLAN (Forge 1.7.10);</li>
 * <li>через інтернет: e4all (форк e4mc з офлайн-акаунтами і голосом), запасний e4mc; Forge 1.7.10-1.16 лише e4mc Retro з
 * CurseForge, автор заборонив сторонні завантаження: лише сторінка мода; 25.12.2026: e4all з сайтів прибрано, тож там, де
 * немає e4mc (Forge 1.21+, Minecraft 26.4+), своя збірка e4all ({@link OwnMods});</li>
 * <li>голос: Simple Voice Chat обом гравцям.</li>
 * </ul>
 * Список перебирається по черзі: перший мод, для якого Modrinth має версію під цю гру і завантажувач, ставиться (так
 * таблиця версій не зашивається в код і не старіє).
 */
@Log
public final class FriendPlay {

    public enum Mode { LAN, INTERNET }

    /**
     * 26.11.2026: де нема LAN World Plug-n-Play, запасні з вимкненням перевірки ліцензії у «Відкрити для мережі»:
     * OfflineLAN (Fabric 1.14-26.3) і LAN Server Properties (Forge і NeoForge 1.20.5-1.21.3 на Modrinth, старіші на
     * CurseForge), далі як раніше. OfflineLAN раніше: на CurseForge є і стара Fabric-збірка LAN Server Properties 1.0
     * (проба 26.11, Fabric 1.14.4), з іншими налаштуваннями.
     */
    static final String[] LAN_MODS = {"mcwifipnp", "offlinelan", "lan-server-properties", "allow-offline-lan-join", "easylan"};
    static final String[] NET_MODS = {"e4all", "e4mc"};
    static final String VOICE = "simple-voice-chat";
    /** Id модів у jar, що вже дають те саме (не ставити другий). */
    static final String[] LAN_IDS = {"mcwifipnp", "allowofflinelanjoin", "allow_offline_lan_join", "easylan", "lanserverproperties", "lan_server_properties", "offlinelan", "customlan", "e4all"};
    static final String[] NET_IDS = {"e4all", "e4mc", "e4mc_minecraft", "e4mcretro", "e4mc_retro", "worldhost", "world-host", "opentopublic"};
    static final String[] VOICE_IDS = {"voicechat", "plasmovoice"};
    /** e4mc Retro (CurseForge, без сторонніх завантажень): Forge 1.7.10 - 1.16.x. */
    public static final String E4MC_RETRO_PAGE = "https://www.curseforge.com/minecraft/mc-mods/e4mc-retro";

    private FriendPlay() {
    }

    /** Що з помічником для цієї збірки. */
    public enum Availability {
        /** можна ставити моди */
        OK,
        /** ваніль без завантажувача: потрібна копія на Fabric */
        VANILLA,
        /** збірка ГаммерКрафту чи StalDayZ: свої моди не ставимо (StalDayZ кікає за моди поза білим списком) */
        LOCKED
    }

    public static Availability availability(Instance instance) {
        if (instance == null) return Availability.LOCKED;
        if (!instance.isBuiltIn() || InstanceMods.packModsLocked(instance)) return Availability.LOCKED;
        String section = com.skcraft.launcher.swing.InstanceTableModel.installedSectionOf(instance);
        if ("gummercraft".equals(section)) return Availability.LOCKED;
        if (instance.isHorizon()) return Availability.LOCKED; // 14.12.2026: «Vanilla (Rust)», агент Java йому не підходить
        if (instance.isVanillaLike()) return Availability.VANILLA; // 23.12.2026: і ваніль, імпортована з .mrpack чи іншого лаунчера
        String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        if (l == null || l.length == 0 || ModrinthBrowse.gameVersionOf(instance) == null) return Availability.LOCKED;
        return Availability.OK;
    }

    /** 27.12.2026: «Гра з другом» працює в самій цій збірці; ваніль теж, коли мод не потрібен ({@link FriendNet}). */
    public static boolean playable(Instance instance) {
        Availability a = availability(instance);
        return a == Availability.OK || a == Availability.VANILLA && FriendNet.fits(instance);
    }

    /** Замість мода: світ відкриває сам лаунчер ({@link FriendNet}). */
    public static final String OWN = "launcher";

    /** Що вийшло. */
    public static final class Result {
        /** назва поставленого (або вже наявного) мода для гри з другом, null якщо нема під цю версію */
        public String mod;
        /** slug цього мода (mcwifipnp, e4all, ...) */
        public String slug;
        public boolean alreadyHad;
        /** 29.11.2026: мод для офлайн-входу друга поруч з e4mc (у e4mc свого нема), або null */
        public String offlineMod;
        /** slug цього мода (mcwifipnp, offlinelan, ...) */
        public String offlineSlug;
        /** 26.11.2026: мод уже стояв до відкриття помічника (нічого не ставили, лише показуємо кроки) */
        public boolean preexisting;
        /** спосіб гри для {@link #existing} */
        public Mode mode;
        /** чи поставлено голос (якщо просили) */
        public String voice;
        public final List<String> installedFiles = new ArrayList<String>();
        public final List<String> notes = new ArrayList<String>();
        /** немає нічого автоматичного, але є сторінка мода (e4mc Retro) */
        public String manualPage;
        /** скільки світів налаштовано (LAN World Plug-n-Play) */
        public int worldsConfigured;
        /** 27.12.2026: чому не вийшло, ключ lang; null: причина за режимом */
        public String why;
        /** пускати друга без ліцензії (для вже налаштованої збірки) */
        public boolean offline;

        /** Збірку налаштовано без мода. */
        public boolean own() {
            return OWN.equals(slug);
        }
    }

    /** Поставити і налаштувати. Не з потоку інтерфейсу. */
    public static Result setup(Instance instance, Mode mode, boolean offlineFriend, boolean voice) throws InterruptedException {
        Result r = new Result();
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        File dir = InstanceMods.modsDir(instance);
        // 27.12.2026: мод не потрібен. Виняток: голос через інтернет передає лише e4all, а він є не для всіх версій
        if (FriendNet.fits(game) && !(voice && mode == Mode.INTERNET && OwnMods.find("e4all", game, loaders) != null)) {
            return setupOwn(instance, mode, offlineFriend, voice, game, loaders, dir, r);
        }
        dir.mkdirs();
        dropKnownBad(instance, game, loaders, r);
        dropHider(instance, r);
        Set<String> have = installedIds(instance);
        String[] ids = mode == Mode.LAN ? LAN_IDS : NET_IDS;
        String already = firstPresent(have, ids);
        if (already != null) {
            r.mod = already;
            r.slug = slugOfId(already);
            r.alreadyHad = true;
        } else {
            // 05.12.2026 (тікети #223, #224, #250): e4all і e4mc несуть свою бібліотеку QUIC (netty). На Forge і NeoForge
            // Java не стартує, якщо інший мод збірки несе ту саму (luna_minecraft в Otherworld): такий мод не ставимо
            String[] quic = mode == Mode.INTERNET ? quicElsewhere(dir) : null;
            // Luna (luna_minecraft, ядро збірок Luna Pixel Studios, як-от Otherworld) несе в собі весь e4mc: гра з другом
            // через інтернет у збірці вже є, свій мод не потрібен
            if (quic != null && quic[1] != null) {
                r.mod = quic[0] + " (e4mc)";
                r.slug = "e4mc";
                r.alreadyHad = true;
            }
            String quicOwner = quic != null && !"fabric".equalsIgnoreCase(loaders[0]) && !"quilt".equalsIgnoreCase(loaders[0]) ? quic[0] : null;
            for (String slug : r.mod != null ? new String[0] : mode == Mode.LAN ? LAN_MODS : NET_MODS) {
                if (quicOwner != null && (slug.startsWith("e4all") || slug.startsWith("e4mc"))) {
                    r.notes.add(titleOf(slug) + ": " + SharedLocale.tr("friend.quicClash", quicOwner));
                    continue;
                }
                // 07.12.2026 (тікет #297): мод «Гри з другом» у цій збірці вимкнено (вікно вильоту «Вимкнути» після конфлікту
                // з іншим модом, як e4all з PortalGunFixer на Forge 1.12.2, чи сам гравець): не ставити його знову
                if (disabledHere(dir, slug)) {
                    r.notes.add(titleOf(slug) + ": " + SharedLocale.tr("friend.disabledHere"));
                    continue;
                }
                String title = installOne(slug, game, loaders, dir, r);
                if (title != null) {
                    r.mod = title;
                    r.slug = slug;
                    break;
                }
            }
            // 25.12.2026: e4all з Modrinth прибрано, а e4mc немає для Forge 1.21+ і Minecraft 26.4+: своя збірка e4all
            OwnMods.Own own = r.mod == null && mode == Mode.INTERNET && quicOwner == null && !disabledHere(dir, "e4all") ? OwnMods.find("e4all", game, loaders) : null;
            if (own != null && OwnMods.install(own, dir)) {
                r.mod = r.slug = own.slug;
                r.installedFiles.add(own.file);
            }
            if (r.mod == null && mode == Mode.INTERNET && "forge".equalsIgnoreCase(loaders[0]) && minorOf(game) > 0 && minorOf(game) <= 16) {
                r.manualPage = E4MC_RETRO_PAGE;
            }
        }
        // 29.11.2026 (власник: «щоб ... офлайн мод ставився автоматично»): через інтернет без e4all (e4mc, World Host)
        // ретранслятор лише пересилає з'єднання на «Відкрити для мережі», а в самого e4mc перевірки ліцензії не вимкнути.
        // Друг без ліцензії: поруч ставимо мод для мережі з офлайн-входом (LAN World Plug-n-Play чи запасні) і
        // налаштовуємо його так само, як для гри поруч. e4all має свій offlineMode, йому це не треба.
        if (mode == Mode.INTERNET && offlineFriend && r.slug != null && !"e4all".equals(r.slug)) {
            String lan = firstPresent(have, LAN_IDS);
            String lanSlug = lan != null ? slugOfId(lan) : null;
            if (lan == null) {
                for (String slug : LAN_MODS) {
                    String title = installOne(slug, game, loaders, dir, r);
                    if (title != null) {
                        r.offlineMod = title;
                        lanSlug = slug;
                        break;
                    }
                }
            } else {
                r.offlineMod = titleOf(lanSlug);
            }
            if (lanSlug != null) {
                r.offlineSlug = lanSlug;
                configure(instance, lanSlug, r, offlineFriend);
            }
        }
        if (voice) {
            String v = firstPresent(have, VOICE_IDS);
            r.voice = v != null ? v : installOne(VOICE, game, loaders, dir, r);
        }
        if (r.slug != null) configure(instance, r.slug, r, offlineFriend);
        // 19.12.2026 (тікет #508): LAN World Plug-n-Play для Quilt приніс Quilted Fabric API, а в збірці вже був Fabric API
        PreLaunchCheck.dropFabricApi(instance);
        FriendReady.recheck(instance); // 26.11.2026: значок «готово до гри з другом» у списку і на «Робочому столі»
        log.info("Friend play " + mode + " for " + instance.getName() + ": " + r.mod + (r.alreadyHad ? " (had)" : "")
                + ", voice " + r.voice + ", files " + r.installedFiles + ", notes " + r.notes + ", worlds " + r.worldsConfigured);
        return r;
    }

    /**
     * 27.12.2026: налаштувати без мода у збірці. Мод для гри через інтернет, який уже є, залишається і працює як раніше;
     * його версія, що не запускається в цій збірці, прибирається, і світ відкриває лаунчер.
     */
    private static Result setupOwn(Instance instance, Mode mode, boolean offlineFriend, boolean voice, String game, String[] loaders,
                                   File dir, Result r) throws InterruptedException {
        boolean mods = loaders != null && loaders.length > 0;
        if (mods) {
            dropKnownBad(instance, game, loaders, r);
            dropHider(instance, r);
        }
        Set<String> have = installedIds(instance);
        String net = mode == Mode.INTERNET ? netModIn(instance) : null, lan = firstPresent(have, LAN_IDS);
        if (net != null) {
            r.slug = slugOfId(net);
            r.mod = titleOf(r.slug);
            r.alreadyHad = true;
            configure(instance, r.slug, r, offlineFriend);
        } else if (mode == Mode.INTERNET && !FriendNet.prepareJava(instance)) {
            r.why = "friend.noneJava";
            return r;
        } else {
            r.slug = OWN;
            r.mod = OWN;
        }
        if (lan != null && !lan.equals(net)) configure(instance, slugOfId(lan), r, offlineFriend); // перевірка ліцензії в самому моді
        try {
            FriendNet.mark(instance, mode, offlineFriend);
        } catch (IOException e) {
            log.warning("Friend play: " + e);
            r.mod = null;
            r.why = "friend.noneWrite";
            return r;
        }
        if (voice && mods) {
            dir.mkdirs();
            String v = firstPresent(have, VOICE_IDS);
            r.voice = v != null ? v : installOne(VOICE, game, loaders, dir, r);
            PreLaunchCheck.dropFabricApi(instance);
        }
        FriendReady.recheck(instance);
        log.info("Friend play " + mode + " for " + instance.getName() + ": " + r.mod + (r.alreadyHad ? " (had)" : ", no mod needed")
                + ", voice " + r.voice + ", files " + r.installedFiles + ", notes " + r.notes + ", worlds " + r.worldsConfigured);
        return r;
    }

    /** Id мода збірки, який відкриває світ в інтернет (сам чи в складі Luna), або null. */
    public static String netModIn(Instance instance) {
        String id = firstPresent(installedIds(instance), NET_IDS);
        return id != null ? id : FriendNet.carriesE4mc(instance) != null ? "e4mc" : null;
    }

    /** Поставити мод із залежностями; не вийшло повністю: прибрати поставлене і null (22.12.2026 ще й мод для схематик). */
    public static String installOne(String slug, String game, String[] loaders, File dir, Result r) throws InterruptedException {
        List<String> conflicts = new ArrayList<String>(), missing = new ArrayList<String>(), got = new ArrayList<String>();
        // 26.11.2026: Modrinth, а якщо там немає під цю збірку, той самий мод з CurseForge (ModSources)
        ModSources.Found h;
        try {
            h = ModSources.find(slug, ModrinthBrowse.Kind.MOD, game, loaders);
            if (h == null) return null; // немає версії під цю гру і завантажувач: наступний у списку
            if (ModrinthBrowse.looksInstalled(dir, h.hit.id, h.hit.slug)) return h.title();
            Set<String> before = names(dir);
            try {
                ModSources.install(h, ModrinthBrowse.Kind.MOD, game, loaders, dir, null, missing, conflicts);
            } finally {
                for (String f : names(dir)) if (!before.contains(f)) got.add(f);
            }
        } catch (IOException e) {
            for (String f : got) new File(dir, f).delete();
            return null;
        }
        // 12.12.2026 (тікети #362, #363): Modrinth рахує залежність за проєктом (Fabric API «є»), а модлоадер за id з jar:
        // Fabric API для 1.19 і 1.19.1 має id «fabric», а мод вимагає «fabric-api». Тоді гра не запуститься, а Помічник
        // по колу пише «бракує fabric-api» і нічого не докачує. Обов'язкову залежність мода, якої немає в збірці навіть
        // після встановлення, рахуємо як «не під цю збірку»: прибрати і пробувати наступний мод
        if (conflicts.isEmpty() && missing.isEmpty()) {
            String unmet = unmetDependency(dir, got, game, loaders[0]);
            if (unmet != null) {
                for (String f : got) new File(dir, f).delete();
                log.info("Friend play: " + slug + " needs " + unmet + ", which this build does not provide; trying the next mod");
                r.notes.add(h.title() + ": " + SharedLocale.tr("friend.depMissing", unmet));
                return null;
            }
        }
        if (!conflicts.isEmpty() || !missing.isEmpty()) {
            for (String f : got) new File(dir, f).delete();
            r.notes.add(h.title() + ": " + (conflicts.isEmpty() ? SharedLocale.tr("fps.mods.noDeps")
                    : SharedLocale.tr("fps.mods.conflict", String.join(", ", conflicts))));
            return null;
        }
        r.installedFiles.addAll(got);
        return h.title();
    }

    /** Ідентифікатори, які дає сам модлоадер і гра, а не моди з теки mods. */
    private static final Set<String> BUILTIN_DEPS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader", "quilted_fabric_loader", "forge", "neoforge", "fml"));

    /**
     * 12.12.2026 (тікети #362, #363): перша обов'язкова залежність щойно встановлених jar ({@code got}), якої не надає жоден
     * jar збірки (id чи provides, разом з вкладеними). null: усе є (чи прочитати не вдалось: тоді не заважаємо).
     */
    static String unmetDependency(File dir, List<String> got, String game, String loader) {
        try {
            Set<String> have = new java.util.HashSet<String>(BUILTIN_DEPS);
            File[] jars = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jar"));
            if (jars == null) return null;
            for (File j : jars) {
                ModInfo i = ModInfo.of(j);
                if (i.id != null) have.add(i.id.toLowerCase(Locale.ROOT));
                for (String p : i.provides) have.add(p.toLowerCase(Locale.ROOT));
            }
            for (String f : got) {
                File j = new File(dir, f);
                if (!f.toLowerCase(Locale.ROOT).endsWith(".jar") || !j.isFile()) continue;
                for (String dep : ModInfo.of(j).dependsFor(loader, game)) {
                    String d = dep.toLowerCase(Locale.ROOT);
                    if (!have.contains(d)) return dep;
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    // ------------------------------------------------------------------ автоконфіг

    private static void configure(Instance instance, String slug, Result r, boolean offlineFriend) {
        File game = instance.getContentDir();
        try {
            if ("mcwifipnp".equals(slug)) r.worldsConfigured = configureWifiPnp(new File(game, "saves"), offlineFriend);
            else if ("e4all".equals(slug)) configureE4all(new File(game, "config"), offlineFriend);
            else if ("lan-server-properties".equals(slug)) configureLsp(new File(game, "config"), offlineFriend);
        } catch (IOException e) {
            log.warning("Friend play config failed: " + e);
        }
    }

    /**
     * LAN World Plug-n-Play тримає налаштування в кожному світі ({@code saves/<світ>/mcwifipnp.json}, Gson) і за
     * замовчуванням перевіряє ліцензію ({@code OnlineMode: true}). Друг з локальним акаунтом тоді не зайде, тож у кожному
     * наявному світі ставимо {@code OnlineMode} як треба. Наявний файл правиться лише в цьому полі; нового світу після
     * цього це не торкнеться (у грі той самий перемикач у вікні «Відкрити для мережі»).
     */
    static int configureWifiPnp(File saves, boolean offlineFriend) throws IOException {
        File[] worlds = saves.listFiles(File::isDirectory);
        if (worlds == null) return 0;
        com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
        int n = 0;
        for (File w : worlds) {
            if (!new File(w, "level.dat").isFile()) continue;
            File f = new File(w, "mcwifipnp.json");
            com.fasterxml.jackson.databind.node.ObjectNode o;
            if (f.isFile()) {
                com.fasterxml.jackson.databind.JsonNode j = m.readTree(f);
                if (!(j instanceof com.fasterxml.jackson.databind.node.ObjectNode)) continue;
                o = (com.fasterxml.jackson.databind.node.ObjectNode) j;
            } else {
                // усі поля, як Config мода за замовчуванням (Gson лишив би пропущені нулями: порт 0)
                o = m.createObjectNode();
                o.put("port", 25565);
                o.put("maxPlayers", 8);
                o.put("GameMode", "survival");
                o.put("motd", w.getName());
                o.put("AllPlayersCheats", false);
                o.put("Whitelist", false);
                o.put("UseUPnP", true);
                o.put("AllowCommands", false);
                o.put("EnableUUIDFixer", false);
                o.putArray("ForceOfflinePlayers");
                o.put("PvP", true);
                o.put("CopyToClipboard", true);
            }
            o.put("OnlineMode", !offlineFriend);
            Files.write(f.toPath(), m.writerWithDefaultPrettyPrinter().writeValueAsBytes(o));
            n++;
        }
        return n;
    }

    /**
     * 26.11.2026: LAN Server Properties тримає вибір вікна «Відкрити для мережі» в {@code config/lsp.json} (Gson,
     * {@code rikka.lanserverproperties.Preferences}, перевірено javap 1.13.2) і за замовчуванням вантажить його
     * ({@code enablePreference}). Друг без ліцензії: {@code onlineMode = false}, {@code fixUUID} лишається (гравці з
     * ліцензією зберігають свої UUID і речі). Наявний файл правиться лише в цих полях.
     */
    static void configureLsp(File config, boolean offlineFriend) throws IOException {
        File f = new File(config, "lsp.json");
        com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.node.ObjectNode o = null;
        if (f.isFile()) {
            com.fasterxml.jackson.databind.JsonNode j = m.readTree(f);
            if (j instanceof com.fasterxml.jackson.databind.node.ObjectNode) o = (com.fasterxml.jackson.databind.node.ObjectNode) j;
        }
        if (o == null) {
            // усі поля, як Preferences мода за замовчуванням (Gson лишив би пропущені нулями: порт 0)
            o = m.createObjectNode();
            o.put("gameMode", "SURVIVAL");
            o.put("allowCheat", false);
            o.put("defaultPort", 25565);
            o.put("fixUUID", true);
            o.put("allowPVP", true);
            o.put("maxPlayer", 8);
            o.putArray("playersAlwaysOffline");
        }
        o.put("enablePreference", true);
        o.put("onlineMode", !offlineFriend);
        config.mkdirs();
        Files.write(f.toPath(), m.writerWithDefaultPrettyPrinter().writeValueAsBytes(o));
    }

    /** e4all: один файл на збірку, {@code config/e4all/e4all.toml}, ключ {@code offlineMode} (за замовчуванням false). */
    static void configureE4all(File config, boolean offlineFriend) throws IOException {
        File f = new File(new File(config, "e4all"), "e4all.toml");
        f.getParentFile().mkdirs();
        String line = "offlineMode = " + offlineFriend;
        if (f.isFile()) {
            List<String> lines = new ArrayList<String>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8));
            boolean done = false;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).trim().matches("offlineMode\\s*=.*")) {
                    lines.set(i, line);
                    done = true;
                }
            }
            if (!done) lines.add(line);
            Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
        } else {
            Files.write(f.toPath(), Arrays.asList("# GummerCraft Launcher: гра з другом", line), StandardCharsets.UTF_8);
        }
    }

    // ------------------------------------------------------------------ брандмауер Windows

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    public enum Firewall { ALLOWED, BLOCKED, NOT_SET, UNKNOWN }

    /** Наше правило для Java (одне на всі javaw лаунчера). */
    static final String RULE = "GummerCraft - game with a friend";

    /** Усі javaw.exe, якими лаунчер запускає гру: рантайми лаунчера і Java самого лаунчера. */
    public static List<File> javaws(File launcherBaseDir) {
        List<File> out = new ArrayList<File>();
        // 27.11.2026: і запасна тека Java поза текою даних (JavaPlace)
        for (File root : com.gummer.launcher.util.JavaPlace.allRoots(launcherBaseDir)) collect(root, out, 0);
        File own = new File(System.getProperty("java.home", ""), "bin" + File.separator + "javaw.exe");
        if (own.isFile() && !out.contains(own)) out.add(own);
        return out;
    }

    private static void collect(File d, List<File> out, int depth) {
        if (depth > 6) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) collect(f, out, depth + 1);
            else if (f.getName().equalsIgnoreCase("javaw.exe")) out.add(f.getAbsoluteFile());
        }
    }

    /**
     * Стан для цих javaw. Не з потоку інтерфейсу: PowerShell стартує секунду-дві. Читаємо через COM
     * {@code HNetCfg.FwPolicy2}: {@code Get-NetFirewallApplicationFilter} без прав адміністратора дає «Access is denied»
     * (перевірено 26.11), а вивід {@code netsh} перекладено мовою Windows. Direction 1 = вхідні, Action 0 = блокувати,
     * 1 = дозволити.
     */
    public static Firewall firewallState(List<File> javaws) {
        if (!isWindows() || javaws.isEmpty()) return Firewall.UNKNOWN;
        StringBuilder ps = new StringBuilder("$ProgressPreference='SilentlyContinue';$p=@(");
        for (int i = 0; i < javaws.size(); i++) ps.append(i == 0 ? "" : ",").append(quote(javaws.get(i).getAbsolutePath().toLowerCase(Locale.ROOT)));
        ps.append(");$b=0;$a=0;(New-Object -ComObject HNetCfg.FwPolicy2).Rules | Where-Object { $_.Direction -eq 1 -and $_.Enabled")
                .append(" -and $_.ApplicationName -and $p -contains [Environment]::ExpandEnvironmentVariables($_.ApplicationName).ToLower() }")
                .append(" | ForEach-Object { if ($_.Action -eq 0) { $b++ } elseif ($_.Action -eq 1) { $a++ } };")
                .append("Write-Output \"$b $a\"");
        String out = powershell(ps.toString(), false);
        if (out == null) return Firewall.UNKNOWN;
        // перший запуск PowerShell дописує службовий CLIXML («Preparing modules for first use»): шукаємо сам рядок «N N»
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*(\\d+) (\\d+)\\s*$").matcher(out);
        if (!m.find()) {
            log.warning("Friend play firewall state: unexpected output " + out.replaceAll("\\s+", " "));
            return Firewall.UNKNOWN;
        }
        int b = Integer.parseInt(m.group(1)), a = Integer.parseInt(m.group(2));
        return b > 0 ? Firewall.BLOCKED : a > 0 ? Firewall.ALLOWED : Firewall.NOT_SET;
    }

    /**
     * Дозволити ці javaw у брандмауері (вікно адміністратора Windows): прибрати правила «Блокувати» саме для них (їх
     * Windows пише, коли гравець натиснув «Скасувати»; блокування сильніше за дозвіл) і додати наш дозвіл для всіх
     * профілів мережі (домашня Wi-Fi у Windows 11 часто «Загальнодоступна»). Повертає true, якщо після цього дозволено.
     */
    public static boolean firewallAllow(List<File> javaws) {
        if (!isWindows() || javaws.isEmpty()) return false;
        StringBuilder s = new StringBuilder("$ErrorActionPreference='SilentlyContinue';$p=@(");
        for (int i = 0; i < javaws.size(); i++) s.append(i == 0 ? "" : ",").append(quote(javaws.get(i).getAbsolutePath()));
        s.append(");$l=$p | ForEach-Object { $_.ToLower() };")
                .append("Get-NetFirewallApplicationFilter | Where-Object { $_.Program -and $l -contains $_.Program.ToLower() }")
                .append(" | Get-NetFirewallRule | Where-Object { $_.Action -eq 'Block' } | Remove-NetFirewallRule;")
                .append("Remove-NetFirewallRule -DisplayName ").append(quote(RULE)).append(";")
                .append("foreach ($j in $p) { New-NetFirewallRule -DisplayName ").append(quote(RULE))
                .append(" -Direction Inbound -Program $j -Action Allow -Profile Any | Out-Null }");
        String inner = Base64.getEncoder().encodeToString(s.toString().getBytes(StandardCharsets.UTF_16LE));
        String outer = "try { $pr = Start-Process powershell -Verb RunAs -Wait -PassThru -WindowStyle Hidden -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-EncodedCommand','"
                + inner + "'; Write-Output ('ok ' + $pr.ExitCode) } catch { Write-Output 'cancel' }";
        String out = powershell(outer, true);
        log.info("Friend play firewall: " + out);
        return firewallState(javaws) == Firewall.ALLOWED;
    }

    private static String quote(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    private static String powershell(String script, boolean longWait) {
        try {
            String enc = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", enc);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            p.getOutputStream().close();
            byte[] buf = readAll(p.getInputStream());
            if (!p.waitFor(longWait ? 300 : 60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return new String(buf, java.nio.charset.Charset.defaultCharset());
        } catch (Exception e) {
            log.warning("powershell failed: " + e);
            return null;
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] t = new byte[4096];
        int n;
        while ((n = in.read(t)) > 0) b.write(t, 0, n);
        return b.toByteArray();
    }

    // ------------------------------------------------------------------ допоміжне

    /**
     * 26.11.2026: чи вже стоїть мод для гри з другом (LAN чи через інтернет). Читає моди збірки, не з потоку інтерфейсу
     * для великих збірок.
     */
    public static boolean hasFriendMod(Instance instance) {
        if (FriendNet.mode(instance) != null) return true; // 27.12.2026: налаштовано без мода
        Set<String> have = installedIds(instance);
        return firstPresent(have, LAN_IDS) != null || firstPresent(have, NET_IDS) != null;
    }

    /** 27.12.2026: до збірки можна кликати через інтернет (налаштування для гри поруч для запрошення замало). */
    public static boolean readyForInternet(Instance instance) {
        if (!FriendNet.fits(instance)) return hasFriendMod(instance);
        Result r = existing(instance);
        return r != null && r.mode == Mode.INTERNET;
    }

    // ------------------------------------------------------------------ чи є мод під версію, наперед (21.12.2026)

    /*
     * 21.12.2026 (гаммер: «На 26.4 треба зробити попередження що гри з другом немає і на "стікері" грати з другом, і в
     * запросити. Вже кілька людей на це жалілись»). Для найновішої версії гри мода для гри через інтернет часто ще немає,
     * а гравець дізнавався про це лише після встановлення чи відправки збірки. Тепер відповідь шукається у фоні наперед і
     * запам'ятовується за версією гри та модлоадером: «є» на годину, «немає» на 10 хв (сайти могли бути недоступні).
     */
    /** Версія гри та модлоадер -> {@link #netRemember}. */
    private static final java.util.concurrent.ConcurrentHashMap<String, long[]> NET_BY_VERSION = new java.util.concurrent.ConcurrentHashMap<String, long[]>();
    private static final java.util.concurrent.ConcurrentHashMap<String, String> NET_KEY_OF = new java.util.concurrent.ConcurrentHashMap<String, String>();
    private static final Set<String> NET_ASKED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final List<Runnable> NET_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    /** Відповідь {@link #netModKnown} змінилась (у фоновому потоці). */
    public static void addNetListener(Runnable r) {
        NET_LISTENERS.add(r);
    }

    /**
     * FALSE лише тоді, коли пошук вже пройшов і мода для гри через інтернет під версію цієї збірки немає, а в самій збірці
     * його теж немає. TRUE: є. null: ще невідомо (пошук запущено у фоні, відповідь прийде через {@link #addNetListener}),
     * або збірка не для «Гри з другом». Будь-який потік, без мережі й диска.
     */
    public static Boolean netModKnown(final Instance instance) {
        if (instance == null || !instance.isLocal() || !instance.isInstalled() || instance.peekDir() == null) return null;
        if (FriendReady.of(instance)) return Boolean.TRUE; // мод вже стоїть
        final String dir = instance.peekDir().getAbsolutePath();
        String key = NET_KEY_OF.get(dir);
        long[] v = key == null ? null : NET_BY_VERSION.get(key);
        long now = System.currentTimeMillis();
        if (v != null && now < v[1]) return netAnswer(v);
        if (NET_ASKED.add(dir)) {
            Thread t = new Thread(() -> {
                try {
                    if (!playable(instance)) return;
                    String game = ModrinthBrowse.gameVersionOf(instance);
                    if (FriendNet.fits(game)) { // 27.12.2026: мод не потрібен, шукати нічого
                        NET_KEY_OF.put(dir, game + "|" + OWN);
                        NET_BY_VERSION.put(game + "|" + OWN, new long[]{1, Long.MAX_VALUE});
                        for (Runnable r : NET_LISTENERS) r.run();
                        return;
                    }
                    String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
                    if (game == null || game.isEmpty() || loaders == null || loaders.length == 0) return;
                    String k = game + "|" + loaders[0].toLowerCase(Locale.ROOT);
                    NET_KEY_OF.put(dir, k);
                    long[] had = NET_BY_VERSION.get(k);
                    if (had == null || System.currentTimeMillis() >= had[1]) {
                        // 26.12.2026 (#634): вимкнений у цій збірці мод під версію гри є, а відповідь спільна для всіх збірок версії
                        long since = System.currentTimeMillis();
                        boolean ok = netModExists(instance, true);
                        boolean silent = !ok && ModSources.failedSince(since);
                        NET_BY_VERSION.put(k, netRemember(had, ok, silent, System.currentTimeMillis()));
                        log.info("Friend play mod for " + k + ": " + (ok ? "found" : silent ? "not known, the sites did not answer" : "none on Modrinth or CurseForge"));
                    }
                    for (Runnable r : NET_LISTENERS) r.run();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException e) {
                    log.log(java.util.logging.Level.FINE, "Friend play mod lookup failed", e);
                } finally {
                    NET_ASKED.remove(dir);
                }
            }, "GummerCraft friend mod lookup");
            t.setDaemon(true);
            t.start();
        }
        return netAnswer(v); // застаріла відповідь, доки шукаємо нову
    }

    /**
     * Що запам'ятати після пошуку: {відповідь, доки вона дійсна}. Відповідь 1 є, 0 немає, 2 невідомо. 26.12.2026 (#692): без
     * інтернету пошук теж дає «немає», і наклейка казала «Наразі немає» про версію, для якої мод є. Тепер це «невідомо» на
     * хвилину, а знайдене раніше «є» лишається.
     */
    static long[] netRemember(long[] had, boolean ok, boolean silent, long now) {
        if (ok) return new long[]{1, now + 3600_000L};
        if (silent) return new long[]{had != null && had[0] == 1 ? 1 : 2, now + 60_000L};
        return new long[]{0, now + 600_000L};
    }

    static Boolean netAnswer(long[] v) {
        return v == null || v[0] == 2 ? null : Boolean.valueOf(v[0] == 1);
    }

    /** Версія гри збірки для тексту попередження («26.4»), без диска, якщо вже питали {@link #netModKnown}. */
    public static String netVersionOf(Instance instance) {
        String key = instance == null || instance.peekDir() == null ? null : NET_KEY_OF.get(instance.peekDir().getAbsolutePath());
        return key == null ? "" : key.substring(0, key.indexOf('|'));
    }

    /**
     * 21.12.2026: чи знайдеться мод для гри через інтернет під цю збірку, тим самим пошуком, що і в {@link #setup}
     * (Modrinth, потім CurseForge), нічого не встановлюючи. Оверлей питає це до того, як закрити гру заради мода: для
     * найновішої версії гри мода часто ще немає, і тоді закривати гру даремно. false і тоді, коли обидва сайти недоступні.
     * Мережа, не з потоку інтерфейсу.
     */
    public static boolean netModExists(Instance instance) throws InterruptedException {
        return netModExists(instance, false);
    }

    /** 26.12.2026 (#634): мод для гри через інтернет у цій збірці є, але вимкнений, тож {@link #setup} його не встановить. */
    public static boolean netModOff(Instance instance) {
        if (FriendNet.fits(instance)) return false; // 27.12.2026: вимкнений мод грі разом не заважає
        File dir = InstanceMods.modsDir(instance);
        for (String slug : NET_MODS) if (disabledHere(dir, slug)) return true;
        return false;
    }

    /** {@code off}: рахувати і той мод, який у цій збірці вимкнено. */
    private static boolean netModExists(Instance instance, boolean off) throws InterruptedException {
        if (FriendNet.fits(instance)) return true;
        File dir = InstanceMods.modsDir(instance);
        String[] quic = quicElsewhere(dir);
        if (quic != null && quic[1] != null) return true; // Luna несе e4mc у собі
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        for (String slug : NET_MODS) {
            if (!off && disabledHere(dir, slug)) continue;
            if (ModSources.find(slug, ModrinthBrowse.Kind.MOD, game, loaders) != null) return true;
        }
        return (off || !disabledHere(dir, "e4all")) && OwnMods.find("e4all", game, loaders) != null;
    }

    /**
     * 26.11.2026 (власник: кнопка «Видалити моди мультиплеєра», «про всяк»): моди для гри з другом у збірці, увімкнені
     * чи вимкнені: LAN (LAN World Plug-n-Play, OfflineLAN, LAN Server Properties, ...), через інтернет (e4all, e4mc,
     * World Host, ...) і голосовий чат (Simple Voice Chat, Plasmo Voice). Моди модпака під замком не беруться. Бібліотеки,
     * які помічник поставив як залежність (Fabric API тощо), лишаються: їх можуть потребувати інші моди. Читає моди, не з
     * потоку інтерфейсу.
     */
    public static List<InstanceMods.Mod> friendMods(Instance instance) {
        Set<String> ids = new HashSet<String>();
        ids.addAll(Arrays.asList(LAN_IDS));
        ids.addAll(Arrays.asList(NET_IDS));
        ids.addAll(Arrays.asList(VOICE_IDS));
        List<InstanceMods.Mod> out = new ArrayList<InstanceMods.Mod>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (m.locked) continue;
            Set<String> have = new HashSet<String>(ModInfo.of(m.file).provides);
            have.add(m.name.toLowerCase(Locale.ROOT).replaceAll("[-_ ]?\\d.*$", ""));
            boolean hit = false;
            for (String h : have) for (String id : ids) if (sameMod(h, id)) hit = true;
            if (hit) out.add(m);
        }
        return out;
    }

    /** Видалити ці моди з диска. Повертає скільки файлів видалено. */
    public static int removeFriendMods(Instance instance, List<InstanceMods.Mod> mods) {
        int n = 0;
        List<String> gone = new ArrayList<String>();
        for (InstanceMods.Mod m : mods) {
            if (m.file.isFile() && m.file.delete()) {
                n++;
                gone.add(m.file.getName());
            }
        }
        FriendNet.unmark(instance);
        log.info("Friend play mods removed from " + instance.getName() + ": " + gone);
        FriendReady.recheck(instance);
        return n;
    }

    /**
     * 05.12.2026 (тікет #249): мод «Гри з другом», версія якого на цій грі точно не запускається ({@link KnownBadVersions}),
     * прибирається, щоб помічник поставив робочу (e4all 2.6.0 на Fabric 1.19 падав при старті, 2.3.0 працює).
     */
    private static void dropKnownBad(Instance instance, String game, String[] loaders, Result r) {
        if (loaders == null || loaders.length == 0) return;
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            ModInfo info = ModInfo.of(m.file);
            if (info.id == null || !KnownBadVersions.bad(info.id, info.version, game, loaders[0])) continue;
            if (m.file.delete()) {
                log.info("Friend play: removed " + m.file.getName() + " (" + info.id + " " + info.version + " does not work on " + game + ")");
                r.notes.add(SharedLocale.tr("friend.badVersionReplaced", info.name != null ? info.name : info.id, info.version));
            }
        }
    }

    /**
     * 25.12.2026 (тікети #651, #675): e4mc з 6.0.6 ховає MixinExtras від модів збірки, і гра з ним не запускається: прибрати,
     * щоб далі встановилась версія, яка підходить ({@link HiddenMixinExtras#adding}, для e4mc це 6.0.5).
     */
    static void dropHider(Instance instance, Result r) {
        LoginClash.Found login = LoginClash.find(instance); // 26.12.2026 (тікет #701): e4mc від 6.0.0 поруч з Krypton
        if (login != null) {
            ModInfo info = ModInfo.of(login.e4mc);
            if (login.e4mc.delete()) {
                log.info("Friend play: removed " + login.e4mc.getName() + ", it does not work with " + login.krypton.getName());
                r.notes.add(SharedLocale.tr("friend.hiddenLibReplaced", info.name != null ? info.name : info.id, info.version, LoginClash.nameOf(login.krypton)));
            }
        }
        File dir = InstanceMods.modsDir(instance);
        File[] off = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).matches("e4(mc|all)[-_.].*[.]jar[.]disabled"));
        if (off != null) for (File h : off) { // вимкнений за нашою ж порадою (#675): інакше мод рахується встановленим
            if (!wrongVersion(h, dir)) continue;
            ModInfo info = ModInfo.of(h);
            if (h.delete()) log.info("Friend play: removed " + h.getName() + ", version " + info.version + " does not work in this build");
        }
        HiddenMixinExtras.Found f = HiddenMixinExtras.find(instance);
        if (f == null) return;
        for (File h : f.hiders) {
            ModInfo info = ModInfo.of(h);
            if (info.id == null || !(info.id.startsWith("e4mc") || info.id.startsWith("e4all"))) continue;
            if (h.delete()) {
                log.info("Friend play: removed " + h.getName() + ", it hides MixinExtras from " + f.wantsName);
                r.notes.add(SharedLocale.tr("friend.hiddenLibReplaced", info.name != null ? info.name : info.id, info.version, f.wantsName));
            }
        }
    }

    /** У теці модів є вимкнений jar цього мода («e4all_forge-2.6.0+1.12.x.jar.disabled» для slug e4all). */
    static boolean disabledHere(File dir, String slug) {
        File[] off = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED));
        if (off == null) return false;
        String id = slug.toLowerCase(Locale.ROOT);
        for (File f : off) {
            // не через «обрізати від першої цифри»: у «e4all» цифра в самій назві
            String name = f.getName().toLowerCase(Locale.ROOT);
            if ((name.startsWith(id + "_") || name.startsWith(id + "-") || name.startsWith(id + ".")) && !wrongVersion(f, dir)) return true;
        }
        return false;
    }

    /**
     * 26.12.2026 (тікети #675, #701): мод вимкнено, бо саме ця його версія не працює з іншим модом збірки. Це не відмова від
     * мода: {@link #dropHider} прибере непридатний файл, як і увімкнений, і встановиться версія, яка підходить.
     */
    private static boolean wrongVersion(File jar, File dir) {
        LoaderVersion lv = LoaderVersion.ofModsDir(dir);
        return lv != null && HiddenMixinExtras.adding(jar, dir, lv.loader, lv.game) != null;
    }

    /** Пакет QUIC (netty), який несуть e4all і e4mc. */
    private static final String QUIC = "io/netty/incubator/codec/quic/";

    /**
     * Мод збірки (не e4all, не e4mc), який несе ту саму бібліотеку QUIC, сам чи вкладеним jar (Forge jarjar, Fabric
     * jars): {назва, "e4mc" якщо в ньому весь e4mc (Luna), інакше null}, або null. Див. тікет #250.
     */
    static String[] quicElsewhere(File dir) {
        File[] jars = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (jars == null) return null;
        for (File jar : jars) {
            String low = jar.getName().toLowerCase(Locale.ROOT);
            if (low.startsWith("e4all") || low.startsWith("e4mc")) continue;
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
                if (hasQuic(z)) return new String[]{nameOf(jar), z.getEntry("link/e4mc/E4mcClient.class") != null ? "e4mc" : null};
            } catch (IOException | RuntimeException e) {
                // не читається: не наш випадок
            }
        }
        return null;
    }

    private static boolean hasQuic(java.util.zip.ZipFile z) throws IOException {
        java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
        while (en.hasMoreElements()) {
            java.util.zip.ZipEntry e = en.nextElement();
            String n = e.getName();
            if (n.startsWith(QUIC)) return true;
            if (n.endsWith(".jar") && (n.startsWith("META-INF/jarjar/") || n.startsWith("META-INF/jars/"))) {
                String inner = n.toLowerCase(Locale.ROOT);
                if (!inner.contains("netty") && !inner.contains("quic") && !inner.contains("luna")) continue; // лише схожі, щоб не читати сотні jar
                try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(z.getInputStream(e))) {
                    java.util.zip.ZipEntry ie;
                    while ((ie = in.getNextEntry()) != null) {
                        if (ie.getName().startsWith(QUIC)) return true;
                    }
                }
            }
        }
        return false;
    }

    private static String nameOf(File jar) {
        ModInfo info = ModInfo.of(jar);
        return info.name != null ? info.name : jar.getName();
    }

    /** Id увімкнених модів збірки разом з вкладеними. */
    public static Set<String> installedIds(Instance instance) {
        Set<String> have = new HashSet<String>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (m.file.getName().endsWith(InstanceMods.DISABLED)) continue;
            have.addAll(ModInfo.of(m.file).provides);
            have.add(m.file.getName().toLowerCase(Locale.ROOT).replaceAll("[-_ ]?\\d.*$", ""));
        }
        return have;
    }

    /**
     * Перший id зі списку, що є в збірці. 26.11.2026 (власник: «на сталдейз тест іконка не поставилась»): збіг і з
     * варіантами того самого мода, «id_щось» чи «id-щось» (e4all для Forge 1.16 це {@code e4all_legacy}); раніше лише
     * точний id, тож такий мод не впізнавався: ні значка, ні «вже є», і помічник ставив би його вдруге.
     */
    private static String firstPresent(Set<String> have, String[] ids) {
        for (String id : ids) {
            for (String h : have) if (sameMod(h, id)) return h;
        }
        return null;
    }

    private static boolean sameMod(String have, String id) {
        return have.equals(id) || have.startsWith(id + "_") || have.startsWith(id + "-");
    }

    /**
     * 26.11.2026 (власник: «якшо вже моди поставлені, нашо показувати те ж діалогове вікно?»): що вже стоїть у
     * збірці, щоб помічник одразу показав кроки в грі. Спосіб: через інтернет, якщо є мод для цього (e4all, e4mc, ...),
     * інакше поруч. null: мода для гри з другом немає. Читає моди, не для великих збірок на потоці інтерфейсу.
     */
    public static Result existing(Instance instance) {
        Set<String> have = installedIds(instance);
        String net = firstPresent(have, NET_IDS), lan = firstPresent(have, LAN_IDS);
        String id = net != null ? net : lan;
        Mode own = FriendNet.mode(instance);
        if (net == null && own != null) { // 27.12.2026: налаштовано без мода
            Result r = new Result();
            r.slug = OWN;
            r.mod = OWN;
            r.alreadyHad = true;
            r.preexisting = true;
            r.mode = own;
            r.offline = FriendNet.offline(instance);
            r.voice = firstPresent(have, VOICE_IDS);
            return r;
        }
        if (id == null) return null;
        Result r = new Result();
        r.offline = true;
        r.slug = slugOfId(id);
        r.mod = titleOf(r.slug);
        r.alreadyHad = true;
        r.preexisting = true;
        r.mode = net != null ? Mode.INTERNET : Mode.LAN;
        r.voice = firstPresent(have, VOICE_IDS);
        return r;
    }

    /** Назва мода для людей. */
    static String titleOf(String slug) {
        if ("mcwifipnp".equals(slug)) return "LAN World Plug-n-Play";
        if ("lan-server-properties".equals(slug)) return "LAN Server Properties";
        if ("offlinelan".equals(slug)) return "OfflineLAN";
        if ("worldhost".equals(slug) || "world-host".equals(slug)) return "World Host";
        return slug;
    }

    private static String slugOfId(String id) {
        if (id.startsWith("e4all")) return "e4all";
        if (id.startsWith("e4mc")) return "e4mc";
        if (id.equals("mcwifipnp")) return "mcwifipnp";
        if (id.startsWith("offlinelan")) return "offlinelan";
        if (id.startsWith("lanserverproperties") || id.startsWith("lan_server_properties")) return "lan-server-properties";
        return id;
    }

    private static Set<String> names(File dir) {
        Set<String> out = new HashSet<String>();
        String[] n = dir.list();
        if (n != null) out.addAll(Arrays.asList(n));
        return out;
    }

    static int minorOf(String game) {
        if (game == null) return 0;
        String[] p = game.split("\\.");
        if (p.length < 2 || !"1".equals(p[0])) return p.length > 0 && p[0].matches("\\d+") && !"1".equals(p[0]) ? 100 : 0;
        try {
            return Integer.parseInt(p[1].replaceAll("[^0-9].*$", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
