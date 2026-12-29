/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.curseforge.CurseForge;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.logging.Logger;

/**
 * 15.12.2026 (гаммер: «гравець мав збірку на 26.3 і хоче змігрувати на 26.4», «саме ЇХ збірка перенесеться на іншу версію,
 * а не створеться копія»): збірка переходить на іншу версію Minecraft з тим самим модлоадером: ті самі моди у версіях під
 * неї, їхні налаштування, налаштування гри, паки і світи. Нова версія спершу повністю збирається поруч, і лише тоді стара
 * тека цілою стає тимчасовою копією {@link GamePrevious}: світ, відкритий у новішій грі, назад уже не повернути.
 * <p>
 * {@link #plan} лише шукає (Modrinth за sha1, CurseForge за fingerprint, інакше той самий мод за назвою на іншому сайті),
 * {@link #call} створює. Мод, якого під нову версію немає, лягає вимкненим у старій версії: щойно автор його випустить,
 * «Мої моди» запропонують оновлення. Моди, яким без такого не запуститись, теж вимикаються.
 */
public final class GameMigrate implements Callable<String>, ProgressObservable {

    private static final Logger log = Logger.getLogger(GameMigrate.class.getName());

    public enum State {
        /** Є версія під нову гру. */
        FOUND,
        /** Той самий файл працює і з новою грою. */
        SAME,
        /** Є, але автор дозволяє качати лише з сайту CurseForge. */
        SITE,
        /** Під нову гру ще немає. */
        NONE
    }

    /** Один мод старої збірки. */
    public static final class Item {
        public final File jar;
        public final boolean enabled;
        public String name;
        public State state = State.NONE;
        /** Нова версія (для списку), або null. */
        public String number;
        String projectId, slug;
        JsonNode version;
        CurseBrowse.Pick pick;
        /** Файл у новій збірці. */
        File placed;

        Item(File jar) {
            this.jar = jar;
            this.enabled = jar.getName().toLowerCase(Locale.ROOT).endsWith(".jar");
            String n = ModInfo.of(jar).name;
            this.name = n != null ? n : fileName(jar);
        }
    }

    /** Що буде перенесено. */
    public static final class Plan {
        public final Instance source, base;
        public final String fromGame, game;
        final String[] loaders;
        public final List<Item> items = new ArrayList<Item>();

        Plan(Instance source, Instance base, String fromGame, String game, String[] loaders) {
            this.source = source;
            this.base = base;
            this.fromGame = fromGame;
            this.game = game;
            this.loaders = loaders;
        }

        /** Увімкнені моди цього стану. */
        public List<Item> of(State s) {
            List<Item> out = new ArrayList<Item>();
            for (Item i : items) if (i.enabled && i.state == s) out.add(i);
            return out;
        }

        public boolean older() {
            return Worlds.compareGame(game, fromGame) < 0;
        }
    }

    // ------------------------------------------------------------------ вибір версії

    /** Збірка, яку лаунчер збирає сам (зокрема копія чи модпак Modrinth, CurseForge), уже встановлена. */
    public static boolean supported(Instance i) {
        return i != null && i.isLocal() && i.isInstalled() && i.isBuiltIn() && !i.isHorizon() && InstanceCopies.canCopy(i)
                && !InstanceMods.packModsLocked(i) && InstanceCopies.minecraftVersionOf(i) != null;
    }

    /** Чисті версії того самого розділу (Fabric 26.4 для Fabric 26.3), від новішої, без поточної версії гри. */
    public static List<Instance> targets(Launcher launcher, Instance source) {
        String section = InstanceCopies.sectionOf(source), mc = InstanceCopies.minecraftVersionOf(source);
        List<Instance> out = new ArrayList<Instance>();
        for (Instance i : catalog(launcher, section)) if (!String.valueOf(InstanceCopies.minecraftVersionOf(i)).equals(mc)) out.add(i);
        return out;
    }

    /** Чиста версія розділу для цієї гри («fabric», «26.4»), або null: лаунчер такої не має. */
    public static Instance baseOf(Launcher launcher, String section, String mc) {
        for (Instance i : catalog(launcher, section)) if (mc != null && mc.equals(InstanceCopies.minecraftVersionOf(i))) return i;
        return null;
    }

    /** Версії гри, які лаунчер ставить у цьому розділі (fabric, forge, neoforge, quilt, vanilla), від новішої. */
    public static List<String> versions(Launcher launcher, String section) {
        List<String> out = new ArrayList<String>();
        for (Instance i : catalog(launcher, section)) {
            String mc = InstanceCopies.minecraftVersionOf(i);
            if (!out.contains(mc)) out.add(mc);
        }
        return out;
    }

    private static List<Instance> catalog(Launcher launcher, String section) {
        List<Instance> out = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (section == null || i.isCopy() || i.isMrpack() || i.isHorizon() || !i.isBuiltIn()) continue;
                String mc = InstanceCopies.minecraftVersionOf(i);
                // лише релізи: снапшоти не порівняти, і модів під них немає
                if (section.equals(InstanceCopies.sectionOf(i)) && McRange.parse(mc) != null) out.add(i);
            }
        }
        out.sort((a, b) -> McRange.cmp(McRange.parse(InstanceCopies.minecraftVersionOf(b)), McRange.parse(InstanceCopies.minecraftVersionOf(a))));
        return out;
    }

    /** Назва після переходу: та сама, але з новою версією, якщо стара в ній була; без своєї назви «Fabric 26.4». */
    public static String titleFor(Instance source, Instance base) {
        String from = InstanceCopies.minecraftVersionOf(source), to = InstanceCopies.minecraftVersionOf(base);
        String custom = source.getCustomTitle() != null ? source.getCustomTitle() : source.isMrpack() ? source.getTitle() : null;
        if (custom == null || custom.trim().isEmpty()) return InstanceCopies.kindTitleOf(base);
        if (from != null && custom.contains(from)) return InstanceCopies.cleanTitle(custom.replace(from, to));
        return InstanceCopies.cleanTitle(custom);
    }

    /** Назва окремої копії: не така, як у наявних збірок («Виживання» стає «Виживання 26.4»). */
    static String copyTitleFor(Launcher launcher, Instance source, Instance base) {
        String t = titleFor(source, base), to = InstanceCopies.minecraftVersionOf(base);
        if (t.equals(source.getTitle()) || t.equals(source.getCustomTitle())) t = InstanceCopies.cleanTitle(t + " " + to);
        if (launcher != null) {
            synchronized (launcher.getInstances()) {
                for (Instance i : launcher.getInstances().getInstances()) {
                    if (t.equals(i.getTitle())) return InstanceCopies.cleanTitle(SharedLocale.tr("manage.copy.defaultTitle", t));
                }
            }
        }
        return t;
    }

    // ------------------------------------------------------------------ пошук модів

    /** Знайти моди під нову гру. Не з потоку інтерфейсу. Modrinth недоступний: IOException (а не «модів немає»). */
    public static Plan plan(Launcher launcher, Instance source, Instance base) throws IOException, InterruptedException {
        Plan p = new Plan(source, base, InstanceCopies.minecraftVersionOf(source), InstanceCopies.minecraftVersionOf(base),
                base.isVanillaLike() ? null : ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, base));
        if (p.loaders == null) return p;
        find(p, new File(new File(source.getDir(), "minecraft"), "mods"));
        return p;
    }

    static void find(final Plan p, File modsDir) throws IOException, InterruptedException {
        long t0 = System.nanoTime();
        File[] files = modsDir.listFiles();
        if (files == null) return;
        Arrays.sort(files);
        Map<String, Item> byHash = new LinkedHashMap<String, Item>();
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile() || n.startsWith(".") || !(n.endsWith(".jar") || n.endsWith(".jar" + InstanceMods.DISABLED))) continue;
            Item i = new Item(f);
            Item old = byHash.put(ModSides.sha1Cached(f), i);
            if (old != null && old.enabled) byHash.put(ModSides.sha1Cached(f), old);
        }
        if (byHash.isEmpty()) return;

        Map<String, Object> body = new HashMap<String, Object>();
        body.put("hashes", new ArrayList<String>(byHash.keySet()));
        body.put("algorithm", "sha1");
        JsonNode now = com.fasterxml.jackson.databind.node.MissingNode.getInstance();
        IOException down = null;
        try {
            now = ModUpdates.post("version_files", body);
        } catch (IOException e) {
            // 20.12.2026: Modrinth не відповідає: моди ще можна знайти на CurseForge. Чого немає і там, невідомо: помилка
            if (CurseBrowse.shared() == null) throw e;
            log.info("Migration: Modrinth is unavailable, CurseForge only: " + e);
            down = e;
        }
        final IOException modrinthDown = down;
        Set<String> ids = new HashSet<String>();
        for (Map.Entry<String, Item> e : byHash.entrySet()) {
            String id = now.path(e.getKey()).path("project_id").asText("");
            if (!id.matches("[A-Za-z0-9]+")) continue;
            e.getValue().projectId = id;
            ids.add(id);
        }
        if (!ids.isEmpty()) {
            JsonNode projects = ModrinthBrowse.getJson(ModUpdates.API + "projects?ids="
                    + ModrinthBrowse.enc(ModrinthBrowse.MAPPER.writeValueAsString(new ArrayList<String>(ids))));
            for (JsonNode x : projects) {
                for (Item i : byHash.values()) {
                    if (!x.path("id").asText("").equals(i.projectId)) continue;
                    i.slug = x.path("slug").asText(null);
                    i.name = x.path("title").asText(i.name);
                }
            }
        }
        // той самий мод двома файлами (увімкнений і старий вимкнений): лишається увімкнений
        Map<String, Item> one = new LinkedHashMap<String, Item>();
        for (Map.Entry<String, Item> e : byHash.entrySet()) {
            String k = e.getValue().projectId != null ? e.getValue().projectId : e.getKey();
            Item old = one.get(k);
            if (old == null || !old.enabled && e.getValue().enabled) one.put(k, e.getValue());
        }
        p.items.addAll(one.values());
        final Map<Item, int[]> curse = fingerprints(p.items);

        List<Future<Void>> jobs = new ArrayList<Future<Void>>();
        for (final Item i : p.items) {
            jobs.add(ModrinthBrowse.POOL.submit(() -> {
                lookup(p, i, curse.get(i), modrinthDown);
                return null;
            }));
        }
        for (Future<Void> j : jobs) {
            try {
                j.get();
            } catch (ExecutionException e) {
                for (Future<Void> x : jobs) x.cancel(true);
                if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
                throw new IOException(e.getCause());
            }
        }
        p.items.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        log.info("Migration " + p.fromGame + " -> " + p.game + ": " + p.of(State.FOUND).size() + " found, " + p.of(State.SAME).size()
                + " same, " + p.of(State.SITE).size() + " site only, " + p.of(State.NONE).size() + " none, in " + (System.nanoTime() - t0) / 1000000 + " ms");
    }

    /** {fileId, modId} на CurseForge за відбитком, одним запитом на всі моди. CurseForge недоступний: порожньо. */
    private static Map<Item, int[]> fingerprints(List<Item> items) throws InterruptedException {
        Map<Item, int[]> out = new HashMap<Item, int[]>();
        if (CurseBrowse.shared() == null) return out;
        try {
            Map<Long, Item> fp = new HashMap<Long, Item>();
            for (Item i : items) fp.put(CurseForge.fingerprint(i.jar), i);
            if (fp.isEmpty()) return out;
            for (Map.Entry<Long, int[]> e : CurseForge.matchFingerprints(CurseBrowse.shared(), fp.keySet()).entrySet()) {
                if (fp.get(e.getKey()) != null && e.getValue() != null) out.put(fp.get(e.getKey()), e.getValue());
            }
        } catch (IOException | RuntimeException e) {
            log.info("Migration: CurseForge fingerprints unavailable: " + e);
        }
        return out;
    }

    private static void lookup(Plan p, Item i, int[] curse, IOException modrinthDown) throws IOException, InterruptedException {
        IOException failed = modrinthDown;
        if (i.projectId != null) {
            String id = i.projectId;
            try {
                if (modrinth(p, i, id)) return;
            } catch (IOException e) {
                failed = e;
            }
            if (curse != null && curse(p, i, curse[1])) return;
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i), curseHits(p, i.name));
            if (same != null && curse(p, i, modId(same.id))) return;
        } else {
            boolean here = curse != null && curse(p, i, curse[1]);
            if (here && i.state != State.SITE) return;
            // 29.12.2026: і коли автор дозволяє лише сайт CurseForge: з Modrinth гравцеві не треба нічого качати руками
            if (modrinthDown == null) {
                try {
                    ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i), ModrinthBrowse.search(ModrinthBrowse.Kind.MOD, i.name, p.game, p.loaders, 0).hits);
                    if (same != null && modrinth(p, i, same.id)) return;
                } catch (IOException e) {
                    log.info("Migration: " + i.name + " not found on Modrinth: " + e);
                }
            }
            if (here) return;
            // 20.12.2026: файлу не знає жоден сайт (зібраний окремо чи старий): той самий мод на CurseForge за назвою.
            // Раніше за назвою шукали лише на Modrinth
            if (curse == null) {
                ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i), curseHits(p, i.name));
                if (same != null && curse(p, i, modId(same.id))) return;
            }
        }
        if (failed != null) throw failed; // «немає» не перевірено
        // жоден сайт не має: може, сам файл заявлений і для нової гри. «>=1.20» без верхньої межі нічого не доводить
        ModInfo mi = ModInfo.of(i.jar);
        String loader = p.loaders[0];
        if (Boolean.TRUE.equals(LauncherImport.acceptsGame(mi, loader, p.game)) && Boolean.FALSE.equals(LauncherImport.acceptsGame(mi, loader, "999.0"))) {
            i.state = State.SAME;
        }
    }

    private static ModrinthBrowse.Hit hit(Item i) {
        ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
        h.title = i.name;
        h.slug = i.slug != null ? i.slug : ModInfo.of(i.jar).id;
        return h;
    }

    private static List<ModrinthBrowse.Hit> curseHits(Plan p, String name) throws InterruptedException {
        List<ModrinthBrowse.Hit> out = new ArrayList<ModrinthBrowse.Hit>();
        for (String l : p.loaders) out.addAll(CurseBrowse.searchMods(name, p.game, l));
        return out;
    }

    private static int modId(String hitId) {
        return hitId != null && hitId.matches("cf-[0-9]+") ? Integer.parseInt(hitId.substring(3)) : 0;
    }

    /** Найновіша стабільна версія під нову гру, інакше найновіша будь-яка. */
    private static boolean modrinth(Plan p, Item i, String project) throws IOException, InterruptedException {
        JsonNode best = null;
        for (JsonNode v : ModUpdates.newerThan(project, p.game, p.loaders, 0)) {
            if (ModUpdates.primaryFile(v) == null) continue;
            if (KnownBadVersions.bad(i.slug, v.path("version_number").asText(""), p.game, p.loaders[0])) continue;
            if (best == null) best = v;
            if ("release".equals(v.path("version_type").asText("release"))) {
                best = v;
                break;
            }
        }
        if (best == null) return false;
        i.projectId = project;
        i.version = best;
        i.number = best.path("version_number").asText("?");
        boolean same = ModSides.sha1Cached(i.jar).equalsIgnoreCase(ModUpdates.primaryFile(best).path("hashes").path("sha1").asText(""));
        i.state = same ? State.SAME : State.FOUND;
        return true;
    }

    private static boolean curse(Plan p, Item i, int modId) throws InterruptedException {
        if (modId <= 0 || CurseBrowse.shared() == null) return false;
        for (String l : p.loaders) {
            try {
                CurseBrowse.Pick best = null;
                for (CurseBrowse.Pick x : CurseBrowse.files(modId, p.game, l)) {
                    if (best == null || x.release && !best.release) best = x;
                }
                if (best == null) continue;
                i.pick = best;
                i.number = best.displayName;
                i.projectId = CurseBrowse.ID_PREFIX + modId;
                i.state = best.sha1 != null && best.sha1.equalsIgnoreCase(ModSides.sha1Cached(i.jar)) ? State.SAME : best.siteOnly ? State.SITE : State.FOUND;
                return true;
            } catch (IOException e) {
                log.info("Migration: CurseForge files of " + i.name + " unavailable: " + e.getMessage());
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ створення

    private final Plan plan;
    private final Launcher launcher;
    private final InstanceCopies.Copier copier;
    private volatile String status;
    private volatile double progress = -1;

    /** Моди, які лягли вимкненими: під нову версію їх немає або вони не скачались. */
    public final List<String> held = Collections.synchronizedList(new ArrayList<String>());
    /** Моди, вимкнені через те, що без {@link #held} не запустяться. */
    public final List<String> waiting = Collections.synchronizedList(new ArrayList<String>());
    /** Залежності нових версій, яких не знайшлось. */
    public final List<String> missing = Collections.synchronizedList(new ArrayList<String>());

    /** Гравець увімкнув червоний перемикач: світи йдуть і в старішу гру. Цілі лишаються в {@link GamePrevious}. */
    public final boolean risky;

    public GameMigrate(Launcher launcher, Plan plan) {
        this(launcher, plan, false);
    }

    /** 16.12.2026 (гаммер: «копія на інші версії, чи ... саме цю збірку»): true: нова збірка поруч, ця без змін. */
    public final boolean separate;
    /** Назва, яку дістане збірка. */
    public final String title;

    public GameMigrate(Launcher launcher, Plan plan, boolean worldsAnyway) {
        this(launcher, plan, worldsAnyway, false);
    }

    public GameMigrate(Launcher launcher, Plan plan, boolean worldsAnyway, boolean separate) {
        this.plan = plan;
        this.separate = separate;
        this.title = separate ? copyTitleFor(launcher, plan.source, plan.base) : titleFor(plan.source, plan.base);
        this.risky = worldsAnyway && plan.older();
        this.launcher = launcher;
        EnumSet<InstanceCopies.Part> parts = EnumSet.of(InstanceCopies.Part.MODS, InstanceCopies.Part.SETTINGS, InstanceCopies.Part.PACKS);
        if (!plan.older() || risky) parts.add(InstanceCopies.Part.WORLDS);
        this.copier = new InstanceCopies.Copier(launcher, plan.source, title, parts, plan.base, this::fill);
        this.copier.separate = separate;
    }

    @Override
    public double getProgress() {
        return status != null ? progress : copier.getProgress();
    }

    @Override
    public String getStatus() {
        return status != null ? status : copier.getStatus();
    }

    /** Повертає назву теки збірки на новій версії. Помилка на будь-якому кроці: збірка лишається такою, як була. */
    @Override
    public String call() throws Exception {
        File old = plan.source.getDir();
        if (separate) {
            String copy = copier.call();
            BuildFolders.besides(BuildFolders.keyOf(plan.source), copy); // 17.12.2026: копія в папці оригіналу
            log.info("Copied " + plan.source.getName() + " (" + plan.fromGame + ") to " + copy + " (" + plan.game + "): held " + held
                    + ", waiting " + waiting + ", missing " + missing);
            return copy;
        }
        GamePrevious.checkFree(old);
        String name = copier.call();
        File now = new File(launcher.getInstancesDir(), name);
        try {
            GamePrevious.attach(now, old, plan.fromGame, plan.source.getPlaySeconds(), spare(old, now));
        } catch (Exception e) {
            if (old.isDirectory()) InstanceCopies.deleteQuietly(now);
            throw e;
        }
        plan.source.markDirGone(name); // 17.12.2026: старий об'єкт збірки більше не відтворює її теку
        BuildFolders.renamed(plan.source.getName(), name); // папка, порядок і зірочка лишаються
        log.info("Migrated " + plan.source.getName() + " (" + plan.fromGame + ") to " + name + " (" + plan.game + "): held " + held
                + ", waiting " + waiting + ", missing " + missing);
        return name;
    }

    /** Чи все зі світів старої версії є і в новій: тоді копію згодом можна прибрати ({@link GamePrevious#purge}). */
    private boolean spare(File old, File now) {
        File[] w = new File(old, "minecraft/saves").listFiles(f -> new File(f, "level.dat").isFile());
        if (w == null || w.length == 0) return true;
        if (plan.older()) return false; // і з risky: світ у старішій грі міг зламатись, цілий лише тут
        if (held.isEmpty() && waiting.isEmpty()) return true;
        for (File x : w) {
            for (WorldImport.Found f : WorldImport.fromFolder(x)) {
                WorldImport.Missing m = WorldImport.missing(f, new File(now, "minecraft/mods"));
                if (!m.sure || !m.mods.isEmpty()) return false;
            }
        }
        return true;
    }

    /** Моди нової збірки (викликає {@link InstanceCopies.Copier} після решти файлів). */
    void fill(File modsDir) throws IOException, InterruptedException {
        if (plan.loaders == null || plan.items.isEmpty()) return;
        modsDir.mkdirs();
        int n = 0;
        List<CurseBrowse.Pick> site = new ArrayList<CurseBrowse.Pick>();
        Map<CurseBrowse.Pick, Item> siteOf = new HashMap<CurseBrowse.Pick, Item>();
        for (Item i : plan.items) {
            if (Thread.interrupted()) throw new InterruptedException();
            status = SharedLocale.tr("migrate.progressMod", i.name);
            progress = (double) n++ / plan.items.size();
            try {
                if (i.state == State.NONE) hold(i, modsDir);
                else if (i.state == State.SAME) place(i, null, fileName(i.jar), modsDir);
                else if (i.version != null) {
                    JsonNode f = ModUpdates.primaryFile(i.version);
                    place(i, ModUpdates.fetch(f, modsDir), f.path("filename").asText(), modsDir);
                } else {
                    place(i, CurseBrowse.fetchQuiet(i.pick, modsDir), i.pick.fileName, modsDir);
                }
            } catch (IOException e) {
                if (i.pick != null && CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage()) && i.enabled) {
                    site.add(i.pick);
                    siteOf.put(i.pick, i);
                } else {
                    log.info("Migration: " + i.name + " not downloaded: " + e);
                    if (!otherSite(i, modsDir, site, siteOf)) hold(i, modsDir);
                }
            }
        }
        if (!site.isEmpty()) {
            Map<CurseBrowse.Pick, File> got = CurseBrowse.fetchFromSite(site, modsDir, InstanceCopies.kindTitleOf(plan.base));
            for (CurseBrowse.Pick x : site) {
                if (got.get(x) != null) place(siteOf.get(x), got.get(x), x.fileName, modsDir);
                else hold(siteOf.get(x), modsDir);
            }
        }
        status = SharedLocale.tr("migrate.progressDeps");
        progress = -1;
        dependencies(modsDir);
        fit(modsDir);
        holdDependents(modsDir);
    }

    /** 29.12.2026: файл зі свого сайту не скачався: той самий мод з другого. false: і там не вийшло. */
    private boolean otherSite(Item i, File modsDir, List<CurseBrowse.Pick> site, Map<CurseBrowse.Pick, Item> siteOf) throws InterruptedException {
        if (i.state == State.NONE || i.state == State.SAME) return false;
        boolean modrinth = i.version != null;
        i.version = null;
        i.pick = null;
        try {
            if (!modrinth) {
                ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i),
                        ModrinthBrowse.search(ModrinthBrowse.Kind.MOD, i.name, plan.game, plan.loaders, 0).hits);
                if (same == null || !modrinth(plan, i, same.id)) return false;
                JsonNode f = ModUpdates.primaryFile(i.version);
                place(i, ModUpdates.fetch(f, modsDir), f.path("filename").asText(), modsDir);
                return true;
            }
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i), curseHits(plan, i.name));
            if (same == null || !curse(plan, i, modId(same.id))) return false;
            try {
                place(i, CurseBrowse.fetchQuiet(i.pick, modsDir), i.pick.fileName, modsDir);
            } catch (IOException e) {
                if (!i.enabled || !CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage())) throw e;
                site.add(i.pick);
                siteOf.put(i.pick, i);
            }
            return true;
        } catch (IOException e) {
            log.info("Migration: " + i.name + " not downloaded from the other site either: " + e);
            return false;
        }
    }

    /** {@code part} null: той самий файл, що в старій збірці. */
    private void place(Item i, File part, String fileName, File modsDir) throws IOException {
        File to = new File(modsDir, i.enabled ? fileName : fileName + InstanceMods.DISABLED);
        if (part == null) Files.copy(i.jar.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        else Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        i.placed = to;
        if (i.projectId != null) ModrinthBrowse.record(modsDir, i.projectId, fileName);
    }

    private void hold(Item i, File modsDir) throws IOException {
        Files.copy(i.jar.toPath(), new File(modsDir, fileName(i.jar) + InstanceMods.DISABLED).toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (i.enabled) held.add(i.name);
    }

    static String fileName(File jar) {
        String n = jar.getName();
        return n.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED) ? n.substring(0, n.length() - InstanceMods.DISABLED.length()) : n;
    }

    /** Нові версії можуть вимагати модів, яких у старій збірці не було. */
    private void dependencies(File modsDir) throws InterruptedException {
        Set<String> seen = new HashSet<String>();
        for (Item i : plan.items) if (i.projectId != null) seen.add(i.projectId);
        for (Item i : plan.items) {
            if (!i.enabled || i.placed == null || i.state == State.SAME) continue;
            try {
                if (i.version != null) ModrinthBrowse.dependencies(i.version, plan.game, plan.loaders, modsDir, null, missing, null, seen, 0);
                else CurseBrowse.dependenciesOf(i.placed, plan.game, plan.loaders, modsDir, null, missing);
            } catch (IOException e) {
                log.info("Migration: dependencies of " + i.name + ": " + e);
            }
        }
    }

    /** Найновіші версії двох модів не завжди дружать (Iris хоче певний Sodium): тоді інша версія під ту саму гру. */
    private void fit(File modsDir) throws InterruptedException {
        for (int pass = 0; pass < 2; pass++) {
            boolean changed = false;
            for (Item i : plan.items) {
                if (!i.enabled || i.placed == null || i.version == null && i.pick == null) continue;
                List<DepRanges.Cond> conds = condsOn(i.placed, modsDir);
                String have = ModInfo.of(i.placed).forLoader(plan.loaders[0], plan.game).version;
                DepRanges.Cond no = DepRanges.rejecting(conds, have);
                if (no == null) continue;
                // 29.12.2026: свій сайт, далі другий (раніше моди з CurseForge тут пропускались зовсім)
                boolean done = i.version != null ? fitModrinth(i, conds, modsDir) || fitCurse(i, conds, modsDir)
                        : fitCurse(i, conds, modsDir) || fitModrinth(i, conds, modsDir);
                log.info("Migration: " + i.name + " " + have + (done ? " -> " + i.number : ": no fitting version") + ", because " + no);
                changed |= done;
            }
            if (!changed) return;
        }
    }

    private boolean fitModrinth(Item i, List<DepRanges.Cond> conds, File modsDir) throws InterruptedException {
        try {
            String project = i.projectId;
            if (i.version == null) {
                ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i),
                        ModrinthBrowse.search(ModrinthBrowse.Kind.MOD, i.name, plan.game, plan.loaders, 0).hits);
                if (same == null) return false;
                project = same.id;
            }
            for (JsonNode v : ModUpdates.newerThan(project, plan.game, plan.loaders, 0)) {
                String number = v.path("version_number").asText("?");
                String plain = LegacyDeps.version(number, null, plan.game);
                if (plain == null || DepRanges.rejecting(conds, plain) != null || ModUpdates.primaryFile(v) == null) continue;
                File part = ModUpdates.fetch(ModUpdates.primaryFile(v), modsDir);
                Files.delete(i.placed.toPath());
                i.version = v;
                i.pick = null;
                i.projectId = project;
                i.number = number;
                place(i, part, ModUpdates.primaryFile(v).path("filename").asText(), modsDir);
                return true;
            }
        } catch (IOException e) {
            log.info("Migration: no fitting version of " + i.name + " on Modrinth: " + e);
        }
        return false;
    }

    private boolean fitCurse(Item i, List<DepRanges.Cond> conds, File modsDir) throws InterruptedException {
        int mod = i.pick != null ? i.pick.modId : 0;
        if (mod == 0) {
            ModrinthBrowse.Hit same = ModrinthBrowse.sameMod(hit(i), curseHits(plan, i.name));
            mod = same == null ? 0 : modId(same.id);
        }
        if (mod <= 0 || CurseBrowse.shared() == null) return false;
        int tries = 0;
        for (String l : plan.loaders) {
            try {
                for (CurseBrowse.Pick x : CurseBrowse.files(mod, plan.game, l)) {
                    String plain = LegacyDeps.version(null, x.fileName, plan.game);
                    if (plain == null || DepRanges.rejecting(conds, plain) != null || x.siteOnly) continue;
                    if (++tries > 4) return false;
                    File part = CurseBrowse.fetchQuiet(x, modsDir);
                    if (DepRanges.rejecting(conds, ModInfo.of(part).forLoader(plan.loaders[0], plan.game).version) != null) {
                        Files.delete(part.toPath()); // номер у назві файлу буває не той, що в самому моді
                        continue;
                    }
                    Files.delete(i.placed.toPath());
                    i.version = null;
                    i.pick = x;
                    i.projectId = CurseBrowse.ID_PREFIX + mod;
                    i.number = x.displayName;
                    place(i, part, x.fileName, modsDir);
                    return true;
                }
            } catch (IOException e) {
                log.info("Migration: no fitting version of " + i.name + " on CurseForge: " + e);
            }
        }
        return false;
    }

    private List<DepRanges.Cond> condsOn(File jar, File modsDir) {
        ModInfo mi = ModInfo.of(jar).forLoader(plan.loaders[0], plan.game);
        Set<String> ids = new HashSet<String>(mi.provides);
        if (mi.id != null) ids.add(mi.id.toLowerCase(Locale.ROOT));
        List<DepRanges.Cond> out = new ArrayList<DepRanges.Cond>();
        for (File f : enabled(modsDir)) {
            if (f.equals(jar)) continue;
            List<DepRanges.Cond> l = DepRanges.of(ModInfo.of(f), f, plan.loaders[0], plan.game);
            if (LegacyDeps.applies(plan.game, plan.loaders)) l.addAll(LegacyDeps.of(f));
            for (DepRanges.Cond c : l) if (c.id != null && ids.contains(c.id.toLowerCase(Locale.ROOT)) && !DepRanges.isApiModule(c.id, mi.id)) out.add(c);
        }
        return out;
    }

    private static List<File> enabled(File modsDir) {
        List<File> out = new ArrayList<File>();
        File[] all = modsDir.listFiles();
        if (all != null) for (File f : all) if (f.isFile() && !f.getName().startsWith(".") && f.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) out.add(f);
        return out;
    }

    /** Мод, чия обов'язкова залежність лежить вимкненою, теж вимикається (і далі по ланцюжку). */
    private void holdDependents(File modsDir) throws IOException {
        for (boolean again = true; again; ) {
            again = false;
            Set<String> on = new HashSet<String>(), off = new HashSet<String>();
            File[] all = modsDir.listFiles();
            if (all == null) return;
            for (File f : all) {
                if (!f.isFile() || f.getName().startsWith(".")) continue;
                ModInfo mi = ModInfo.of(f);
                Set<String> ids = f.getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED) ? off : on;
                ids.addAll(mi.provides);
                if (mi.id != null) ids.add(mi.id.toLowerCase(Locale.ROOT));
            }
            off.removeAll(on);
            for (File f : enabled(modsDir)) {
                ModInfo mi = ModInfo.of(f);
                if (Collections.disjoint(mi.dependsFor(plan.loaders[0], plan.game), off)) continue;
                Files.move(f.toPath(), new File(modsDir, f.getName() + InstanceMods.DISABLED).toPath(), StandardCopyOption.REPLACE_EXISTING);
                waiting.add(mi.name != null ? mi.name : f.getName());
                again = true;
                break;
            }
        }
    }
}
