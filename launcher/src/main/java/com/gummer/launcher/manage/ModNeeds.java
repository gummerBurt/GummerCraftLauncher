/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 29.12.2026 (гаммер: «Одразу написати "це мод для такогото модлоадера такої то версії, такої збірки в тебе немає. Створити її
 * та помістити цей мод в неї?"»): яка збірка потрібна файлам модів. Спершу сторінка мода (Modrinth за sha1, інакше CurseForge за
 * відбитком): там точний перелік версій гри. Мода там немає: умови з самого jar і версія гри в назві файлу.
 */
public final class ModNeeds {
    private static final Logger log = Logger.getLogger(ModNeeds.class.getName());
    private static final String[] LOADERS = {"fabric", "neoforge", "forge", "quilt"};
    /** Скільки чекати на сайти і скільки файлів у них питати. */
    private static final long SITE_WAIT_MS = 6000;
    private static final int SITE_FILES = 40;
    /** CurseForge питається по одному файлу, а наш проксі дає 60 запитів на хвилину. */
    private static final int CURSE_FILES = 8;
    private static final int MAX_PARTS = 12;
    private static final Pattern GAME_IN_NAME = Pattern.compile("(?<![0-9.])(1[.][0-9]{1,2}(?:[.][0-9]{1,2})?|2[6-9][.][0-9](?:[.][0-9]{1,2})?)(?![0-9]|[.][0-9])");

    /** Збірки, в яких підуть усі файли: {модлоадер, версія гри}, за модлоадером, від новішої гри. Порожньо: немає або не знаємо. */
    public final List<String[]> builds;
    /** Яку з них радимо. */
    public final int best;
    /** Версію гри автор не вказав ніде: {@link #builds} це лише всі версії модлоадера. */
    public final boolean guess;
    /**
     * 30.12.2026 (гаммер: «а якшо він виділить 20 модів на різні версії та лоадери»): спільної збірки для всіх модів немає.
     * Для кожної з {@link #builds} номери модів, які в ній підуть. null: підуть усі.
     */
    public final List<Set<Integer>> parts;

    private ModNeeds(List<String[]> builds, int best, boolean guess, List<Set<Integer>> parts) {
        this.builds = builds;
        this.best = best;
        this.guess = guess;
        this.parts = parts;
    }

    /** Що каже сторінка мода про цей файл. */
    static final class Site {
        final Set<String> loaders = new HashSet<String>(), games = new HashSet<String>();
    }

    /**
     * Питає сайти і читає файли: не в потоці інтерфейсу.
     *
     * @param popular версії гри, які радимо для модлоадера, краща перша
     * @param prefer  версія гри збірки, на яку файл відпустили, або null: її радимо насамперед
     */
    public static ModNeeds of(final Launcher launcher, List<File> mods, Function<String, String[]> popular, String prefer) throws InterruptedException {
        List<Future<Site>> asked = new ArrayList<Future<Site>>();
        final java.util.concurrent.atomic.AtomicInteger curse = new java.util.concurrent.atomic.AtomicInteger(CURSE_FILES);
        for (final File f : mods.subList(0, Math.min(SITE_FILES, mods.size()))) asked.add(ModSources.POOL.submit(() -> site(launcher, f, curse)));
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SITE_WAIT_MS);
        List<Map<String, List<String>>> all = new ArrayList<Map<String, List<String>>>();
        boolean[] guess = {false};
        Function<String, List<String>> versions = l -> GameMigrate.versions(launcher, l);
        for (int i = 0; i < mods.size(); i++) {
            Site s = null;
            if (i < asked.size()) try {
                s = asked.get(i).get(Math.max(1, until - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
                log.info("Mod page unknown for " + mods.get(i).getName() + ": " + e);
                asked.get(i).cancel(true);
            }
            all.add(s != null ? bySite(s, versions) : byFile(ModInfo.of(mods.get(i)), mods.get(i).getName(), versions, guess));
        }
        ModNeeds n = choose(all, popular, prefer, guess[0]);
        log.info("Dropped mods need: " + (n.builds.isEmpty() ? "unknown" : String.join(" ", n.builds.get(n.best)) + " of " + n.builds.size() + (n.parts != null ? ", only " + n.parts.get(0).size() + " of " + mods.size() + " mods" : "") + (n.guess ? ", a guess" : "")));
        return n;
    }

    /** null: файла немає на жодному з двох сайтів. */
    private static Site site(Launcher launcher, File f, java.util.concurrent.atomic.AtomicInteger curse) throws InterruptedException {
        Site s = new Site();
        try {
            JsonNode v = ModrinthBrowse.getJson(ModUpdates.API + "version_file/" + ModSides.sha1Cached(f) + "?algorithm=sha1");
            for (JsonNode x : v.path("loaders")) s.loaders.add(x.asText());
            for (JsonNode x : v.path("game_versions")) s.games.add(x.asText());
            if (!s.loaders.isEmpty() && !s.games.isEmpty()) return s;
        } catch (IOException e) {
            log.info("Not on Modrinth, asking CurseForge: " + f.getName() + ": " + e.getMessage());
        }
        if (curse.getAndDecrement() <= 0) return null;
        try {
            int[] hit = CurseBrowse.matchFile(f);
            if (hit == null || !CurseBrowse.describe(launcher, hit, f.getName(), s.games, s.loaders)) return null;
            if (s.loaders.isEmpty()) s.loaders.addAll(ModInfo.of(f).loaders); // старі файли там без модлоадера
            return s.loaders.isEmpty() || s.games.isEmpty() ? null : s;
        } catch (IOException e) {
            log.info("CurseForge does not describe " + f.getName() + ": " + e.getMessage());
            return null;
        }
    }

    static Map<String, List<String>> bySite(Site s, Function<String, List<String>> versions) {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        for (String l : LOADERS) {
            if (!s.loaders.contains(l)) continue;
            List<String> ok = new ArrayList<String>(versions.apply(l));
            ok.retainAll(s.games);
            if (!ok.isEmpty()) out.put(l, ok);
        }
        return out;
    }

    /** null: файл не каже навіть модлоадера, тож він нікому не заважає. */
    static Map<String, List<String>> byFile(ModInfo mi, String name, Function<String, List<String>> versions, boolean[] guess) {
        if (mi.loaders.isEmpty()) return null;
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        for (String l : LOADERS) {
            if (!mi.loaders.contains(l)) continue;
            List<String> ok = new ArrayList<String>();
            boolean sure = false;
            for (String v : versions.apply(l)) {
                Boolean a = wrongEra(mi, l, v) ? Boolean.FALSE : LauncherImport.acceptsGame(mi, l, v);
                if (Boolean.FALSE.equals(a)) continue;
                if (a != null) sure = true;
                ok.add(v);
            }
            List<String> named = new ArrayList<String>();
            for (Matcher m = GAME_IN_NAME.matcher(name); m.find(); ) {
                if (ok.contains(m.group(1)) && !m.group(1).equals(mi.version)) named.add(m.group(1));
            }
            if (!sure && !named.isEmpty()) ok.retainAll(named);
            else if (!sure && !ok.isEmpty()) guess[0] = true;
            if (!ok.isEmpty()) out.put(l, ok);
        }
        return out;
    }

    /** Forge до 1.13 читає лише {@code mcmod.info}, новіший лише {@code mods.toml}: мод з одним з них в іншому не запрацює. */
    static boolean wrongEra(ModInfo mi, String loader, String game) {
        int[] g = McRange.parse(game);
        if (!"forge".equals(loader) || g == null) return false;
        boolean toml = mi.legacyView != null || mi.forgeView != null, old = mi.loaders.contains("mcmod");
        return old != toml && old == McRange.cmp(g, new int[]{1, 13}) >= 0;
    }

    static ModNeeds choose(List<Map<String, List<String>>> all, Function<String, String[]> popular, String prefer, boolean guess) {
        List<String[]> out = new ArrayList<String[]>();
        int best = -1;
        for (String l : LOADERS) {
            List<String> games = null;
            for (Map<String, List<String>> one : all) {
                if (one == null) continue;
                List<String> g = one.containsKey(l) ? one.get(l) : Collections.<String>emptyList();
                if (games == null) games = new ArrayList<String>(g);
                else games.retainAll(g);
            }
            if (games == null || games.isEmpty()) continue;
            if ("quilt".equals(l) && !out.isEmpty() && "fabric".equals(out.get(0)[0])) continue; // той самий мод, гравцю зайвий вибір
            int from = out.size(), at = prefer == null ? -1 : games.indexOf(prefer);
            boolean asked = at >= 0;
            for (String p : popular.apply(l)) if (at < 0) at = games.indexOf(p);
            for (String g : games) out.add(new String[]{l, g});
            if (best < 0 || asked && !out.get(best)[1].equals(prefer)) best = from + Math.max(0, at);
        }
        if (out.isEmpty() && all.size() > 1) return split(all, popular, prefer);
        return new ModNeeds(out, Math.max(0, best), guess && out.size() > 1, null);
    }

    /** Моди під різні версії чи модлоадери: збірки, в яких піде частина, від найбільшої частини. */
    private static ModNeeds split(List<Map<String, List<String>>> all, Function<String, String[]> popular, String prefer) {
        List<String[]> found = new ArrayList<String[]>();
        final List<Set<Integer>> sets = new ArrayList<Set<Integer>>();
        for (String l : LOADERS) {
            Set<String> games = new java.util.LinkedHashSet<String>(); // за однакової кількості модів краща версія перша
            if (prefer != null) games.add(prefer);
            Collections.addAll(games, popular.apply(l));
            for (Map<String, List<String>> one : all) if (one != null && one.containsKey(l)) games.addAll(one.get(l));
            for (String g : games) {
                Set<Integer> in = new java.util.TreeSet<Integer>();
                boolean known = false;
                for (int i = 0; i < all.size(); i++) {
                    Map<String, List<String>> one = all.get(i);
                    boolean fits = one != null && one.containsKey(l) && one.get(l).contains(g);
                    known |= fits;
                    if (one == null || fits) in.add(i);
                }
                if (!known) continue;
                found.add(new String[]{l, g});
                sets.add(in);
            }
        }
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < found.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(sets.get(b).size(), sets.get(a).size()));
        List<String[]> out = new ArrayList<String[]>();
        List<Set<Integer>> parts = new ArrayList<Set<Integer>>();
        for (int i : order) {
            boolean more = true; // ті самі моди вже підуть у збірці вище
            for (Set<Integer> p : parts) if (p.containsAll(sets.get(i))) more = false;
            if (!more || out.size() == MAX_PARTS) continue;
            out.add(found.get(i));
            parts.add(sets.get(i));
        }
        return new ModNeeds(out, 0, false, parts);
    }

    /** Шейдерам потрібен Iris: збірки Fabric, для яких він є. */
    public static ModNeeds shaders(Launcher launcher, Function<String, String[]> popular, String prefer) throws IOException, InterruptedException {
        List<ModrinthBrowse.PackVersion> iris = ModSources.versions(launcher, ModrinthBrowse.Kind.MOD, PackCatalog.iris()).get(1);
        List<String> ok = new ArrayList<String>();
        for (String v : GameMigrate.versions(launcher, "fabric")) if (ModrinthBrowse.fits(iris, v, new String[]{"fabric"})) ok.add(v);
        return choose(Collections.singletonList(Collections.singletonMap("fabric", ok)), popular, prefer, false);
    }

    /** Покласти файли в теку гри нової збірки. */
    public interface Put {
        void into(Instance in) throws IOException;
    }

    /**
     * Нова збірка {@code build} з файлами і всім, чого вимагають моди (Fabric API тощо). Залежність, яку не знайдено, не
     * заважає: про неї скаже перевірка перед запуском. Файли не поклались: збірки немає.
     */
    public static Instance make(Launcher launcher, InstanceCopies.Copier copier, String[] build, Put put, Collection<File> mods, boolean shaders)
            throws Exception {
        Instance base = GameMigrate.baseOf(launcher, build[0], build[1]);
        if (base == null || base.getManifestURL() == null) throw new IOException("No game manifest for " + build[0] + " " + build[1]);
        File dir = new File(launcher.getInstancesDir(), copier.call());
        boolean ok = false;
        try {
            Instance made = Persistence.load(new File(dir, "instance.json"), Instance.class);
            made.setDir(dir);
            made.setName(dir.getName());
            made.setManifestURL(base.getManifestURL()); // її ставить лише перечитування списку, а без неї Updater падає
            put.into(made);
            File to = InstanceMods.modsDir(made);
            if (shaders) {
                to.mkdirs();
                ModSources.installHit(ModrinthBrowse.Kind.MOD, PackCatalog.iris(), build[1], new String[]{build[0]}, to, null, null, null, null);
            }
            for (File f : mods) {
                List<String> need = new ArrayList<String>(), missing = new ArrayList<String>();
                for (String id : ModInfo.of(f).dependsFor(build[0], build[1])) if (DepFetch.slugOf(id) != null && !DepFetch.provided(to, id)) need.add(id);
                try {
                    DepFetch.fetch(made, new File(to, f.getName()), need, missing);
                } catch (RuntimeException e) {
                    log.log(Level.WARNING, "Dependencies of " + f.getName(), e);
                }
            }
            ok = true;
            return made;
        } finally {
            if (!ok) InstanceCopies.deleteQuietly(dir);
        }
    }
}
