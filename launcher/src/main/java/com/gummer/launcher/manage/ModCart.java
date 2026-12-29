/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 25.12.2026 (ідея №42 гравця: «вкладинку, де буде показано, які саме моди вибрані для завантаження»): «Вибрані». Моди з
 * Modrinth і CurseForge в одному списку, перед завантаженням видно версію, розмір, залежності та що з чим не сходиться,
 * а встановлюються вони тими самими шляхами, що і по одному ({@link ModrinthBrowse#install}, {@link CurseBrowse#installFile}).
 * Список змінюється лише в потоці інтерфейсу.
 */
public final class ModCart {
    private static final Logger log = Logger.getLogger(ModCart.class.getName());

    private static final Map<String, ModCart> ALL = new ConcurrentHashMap<String, ModCart>();

    /** Список цього місця (збірка за назвою теки або «Додати +»): живе, доки працює лаунчер. */
    public static ModCart of(String place) {
        ModCart c = ALL.get(place);
        if (c == null) ALL.put(place, c = new ModCart());
        return c;
    }

    private final Map<String, ModrinthBrowse.Hit> items = new LinkedHashMap<String, ModrinthBrowse.Hit>();
    private final List<java.lang.ref.WeakReference<Runnable>> listeners = new ArrayList<java.lang.ref.WeakReference<Runnable>>();

    /** Слухач тримає той, хто слухає (слабке посилання): закрите вікно не лишається в пам'яті. */
    public void listen(Runnable changed) {
        listeners.add(new java.lang.ref.WeakReference<Runnable>(changed));
    }

    private void changed() {
        for (java.lang.ref.WeakReference<Runnable> w : new ArrayList<java.lang.ref.WeakReference<Runnable>>(listeners)) {
            Runnable r = w.get();
            if (r == null) listeners.remove(w);
            else r.run();
        }
    }

    public boolean has(ModrinthBrowse.Hit h) {
        return items.containsKey(h.id);
    }

    /** Додати чи прибрати; той самий мод з іншого сайту замінює попередній. */
    public void toggle(ModrinthBrowse.Hit h) {
        if (items.remove(h.id) == null) {
            String same = null;
            for (ModrinthBrowse.Hit x : items.values()) if (same(x.slug, h.slug)) same = x.id;
            if (same != null) items.remove(same);
            items.put(h.id, h);
        }
        changed();
    }

    public void remove(Collection<String> ids) {
        if (items.keySet().removeAll(new ArrayList<String>(ids))) changed();
    }

    public void clear() {
        if (items.isEmpty()) return;
        items.clear();
        changed();
    }

    public int size() {
        return items.size();
    }

    public List<ModrinthBrowse.Hit> items() {
        return new ArrayList<ModrinthBrowse.Hit>(items.values());
    }

    static boolean same(String a, String b) {
        return a != null && b != null && !a.isEmpty() && norm(a).equals(norm(b));
    }

    private static String norm(String slug) {
        return slug.toLowerCase(Locale.ROOT).replaceAll("[-_ ]", "");
    }

    // ------------------------------------------------------------------ що саме встановиться

    public enum State {
        /** Буде завантажено. */
        OK,
        /** Вже є у збірці. */
        HERE,
        /** Під цю гру і модлоадер версії немає. */
        NO_VERSION,
        /** Сайт не відповів. */
        FAILED
    }

    /** Рядок списку: вибраний мод або його залежність. */
    public static final class Row {
        public final ModrinthBrowse.Hit hit;
        /** Для кого ця залежність; у вибраного мода порожньо. */
        public final Set<String> neededBy = new LinkedHashSet<String>();
        /** З чим не сходиться (назви). */
        public final Set<String> clashes = new LinkedHashSet<String>();
        public ModrinthBrowse.PackVersion version;
        public State state = State.OK;

        Row(ModrinthBrowse.Hit hit) {
            this.hit = hit;
        }

        public boolean chosen() {
            return neededBy.isEmpty();
        }
    }

    /** Звідки план бере дані: сайти і тека модів, а в тестах вигадане. */
    interface Source {
        List<ModrinthBrowse.PackVersion> versions(ModrinthBrowse.Hit hit) throws IOException, InterruptedException;

        Map<String, ModrinthBrowse.Hit> projects(Collection<String> ids) throws InterruptedException;

        boolean here(ModrinthBrowse.Hit hit);

        boolean bad(ModrinthBrowse.Hit hit, ModrinthBrowse.PackVersion v);

        /** Той самий мод на другому сайті або null. */
        default ModrinthBrowse.Hit other(ModrinthBrowse.Hit hit) throws InterruptedException {
            return null;
        }
    }

    /** Глибина залежностей, як у встановлення. */
    private static final int DEPTH = 3;

    /**
     * Не з потоку інтерфейсу: вибрані моди, за ними залежності, яких у збірці ще немає. Версія та сама, яку бере
     * встановлення: найновіша стабільна (або бета, якщо стабільних немає). Якщо їй замалий модлоадер збірки, встановлення
     * візьме старшу, про це знає лише сам jar.
     */
    public static List<Row> plan(Launcher launcher, List<ModrinthBrowse.Hit> chosen, String game, String[] loaders, File dir)
            throws InterruptedException {
        return plan(chosen, new Sites(launcher, game, loaders, dir));
    }

    static List<Row> plan(List<ModrinthBrowse.Hit> chosen, Source src) throws InterruptedException {
        List<Row> rows = new ArrayList<Row>();
        for (ModrinthBrowse.Hit h : chosen) rows.add(new Row(h));
        Map<Row, List<String[]>> against = new LinkedHashMap<Row, List<String[]>>();
        List<Row> level = new ArrayList<Row>(rows);
        for (int depth = 0; !level.isEmpty(); depth++) {
            Set<String> ask = new LinkedHashSet<String>();
            for (Row r : level) {
                fill(r, src);
                if (r.state != State.OK) continue;
                for (String[] d : r.version.deps) if (find(rows, d[0], null) == null) ask.add(d[0]);
            }
            Map<String, ModrinthBrowse.Hit> known = src.projects(ask);
            List<Row> next = new ArrayList<Row>();
            for (Row r : level) {
                if (r.state != State.OK) continue;
                for (String[] d : r.version.deps) {
                    ModrinthBrowse.Hit h = known.get(d[0]);
                    Row have = find(rows, d[0], h == null ? null : h.slug);
                    if ("incompatible".equals(d[1])) {
                        List<String[]> l = against.get(r);
                        if (l == null) against.put(r, l = new ArrayList<String[]>());
                        l.add(new String[]{d[0], h == null ? null : h.slug, h == null ? null : h.title});
                    } else if (have != null) {
                        if (!have.chosen()) have.neededBy.add(r.hit.title);
                    } else if (h != null && depth < DEPTH && !src.here(h)) {
                        Row dep = new Row(h);
                        dep.neededBy.add(r.hit.title);
                        rows.add(dep);
                        next.add(dep);
                    }
                }
            }
            level = next;
        }
        for (Map.Entry<Row, List<String[]>> e : against.entrySet()) {
            for (String[] x : e.getValue()) {
                Row other = find(rows, x[0], x[1]);
                if (other == e.getKey()) continue;
                if (other != null) {
                    e.getKey().clashes.add(other.hit.title);
                    other.clashes.add(e.getKey().hit.title);
                } else if (x[1] != null) {
                    ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
                    h.id = x[0];
                    h.slug = x[1];
                    h.title = x[2];
                    // Embeddium дає грі ще й id «rubidium»: сам вибраний мод собі не заважає, бо в теці його ще немає
                    if (src.here(h)) e.getKey().clashes.add(h.title);
                }
            }
        }
        return rows;
    }

    private static void fill(Row r, Source src) throws InterruptedException {
        if (r.chosen() && src.here(r.hit)) {
            r.state = State.HERE;
            return;
        }
        version(r, src);
        if (r.state == State.OK) return;
        // 29.12.2026: на своєму сайті версії немає чи він не відповів: та сама, яку поставить ModSources.installHit з другого
        ModrinthBrowse.Hit o = src.other(r.hit);
        if (o == null) return;
        Row there = new Row(o);
        version(there, src);
        if (there.state != State.OK) return;
        r.version = there.version;
        r.state = State.OK;
    }

    private static void version(Row r, Source src) throws InterruptedException {
        try {
            ModrinthBrowse.PackVersion beta = null;
            for (ModrinthBrowse.PackVersion v : src.versions(r.hit)) {
                if (src.bad(r.hit, v)) continue;
                if ("release".equals(v.type)) {
                    r.version = v;
                    break;
                }
                if (beta == null) beta = v;
            }
            if (r.version == null) r.version = beta;
            if (r.version == null) r.state = State.NO_VERSION;
        } catch (IOException e) {
            log.log(Level.INFO, "Versions failed: " + r.hit.slug, e);
            r.state = State.FAILED;
        }
    }

    private static Row find(List<Row> rows, String id, String slug) {
        for (Row r : rows) if (id.equals(r.hit.id) || same(r.hit.slug, slug)) return r;
        return null;
    }

    private static final class Sites implements Source {
        private final Launcher launcher;
        private final String game;
        private final String[] loaders;
        private final File dir;

        Sites(Launcher launcher, String game, String[] loaders, File dir) {
            this.launcher = launcher;
            this.game = game;
            this.loaders = loaders;
            this.dir = dir;
        }

        @Override
        public List<ModrinthBrowse.PackVersion> versions(ModrinthBrowse.Hit hit) throws IOException, InterruptedException {
            if (CurseBrowse.isCurseId(hit.id)) return CurseBrowse.fileChoices(launcher, ModrinthBrowse.Kind.MOD, hit, game, loaders);
            List<ModrinthBrowse.PackVersion> all = ModrinthBrowse.modVersions(hit.id);
            List<ModrinthBrowse.PackVersion> out = fitting(all, game);
            // як у встановленні: чого немає на 26.4.1, береться з 26.4
            if (out.isEmpty() && game.matches("[0-9]+[.][0-9]+[.][0-9]+")) out = fitting(all, game.substring(0, game.lastIndexOf('.')));
            return out;
        }

        private List<ModrinthBrowse.PackVersion> fitting(List<ModrinthBrowse.PackVersion> all, String game) {
            List<ModrinthBrowse.PackVersion> out = new ArrayList<ModrinthBrowse.PackVersion>();
            for (ModrinthBrowse.PackVersion v : all) if (ModrinthBrowse.fits(Collections.singletonList(v), game, loaders)) out.add(v);
            return out;
        }

        @Override
        public Map<String, ModrinthBrowse.Hit> projects(Collection<String> ids) throws InterruptedException {
            Map<String, ModrinthBrowse.Hit> out = new HashMap<String, ModrinthBrowse.Hit>();
            List<String> modrinth = new ArrayList<String>();
            for (String id : ids) {
                if (!CurseBrowse.isCurseId(id)) {
                    modrinth.add(id);
                    continue;
                }
                ModrinthBrowse.Hit h = CurseBrowse.project(launcher, id);
                if (h != null) out.put(id, h);
            }
            try {
                out.putAll(ModrinthBrowse.projects(modrinth));
            } catch (IOException e) {
                log.log(Level.INFO, "Modrinth dependencies are unavailable", e);
            }
            return out;
        }

        @Override
        public boolean here(ModrinthBrowse.Hit hit) {
            return ModrinthBrowse.looksInstalled(dir, hit.id, hit.slug);
        }

        @Override
        public boolean bad(ModrinthBrowse.Hit hit, ModrinthBrowse.PackVersion v) {
            if (CurseBrowse.isCurseId(hit.id)) return CurseBrowse.knownBad(hit, v.fileName == null ? "" : v.fileName, game, loaders[0]);
            return KnownBadVersions.bad(hit.slug, v.number, game, loaders[0]);
        }

        @Override
        public ModrinthBrowse.Hit other(ModrinthBrowse.Hit hit) throws InterruptedException {
            try {
                return ModSources.other(ModrinthBrowse.Kind.MOD, hit);
            } catch (IOException e) {
                log.log(Level.INFO, "The other site is unavailable for " + hit.slug, e);
                return null;
            }
        }
    }

    /** Чому мод не встановився, словами для гравця; {@code where} «Fabric 1.21.1». */
    public static String reason(Exception e, String where) {
        String m = String.valueOf(e.getMessage());
        if (e instanceof DepRanges.NoFit) return ((DepRanges.NoFit) e).explain();
        if (e instanceof ModUpdates.LoaderTooOld) return e.getLocalizedMessage();
        if (ModrinthBrowse.NO_VERSION.equals(m)) return com.skcraft.launcher.util.SharedLocale.tr("cart.noVersion", where);
        if (CurseBrowse.NOT_DOWNLOADED.equals(m)) return com.skcraft.launcher.util.SharedLocale.tr("cart.fail.site");
        return com.skcraft.launcher.util.SharedLocale.tr("cart.fail.other");
    }

    // ------------------------------------------------------------------ встановлення

    /** Встановити вибране одним заходом; помилка одного мода не зупиняє решту. */
    public static final class Installer implements Callable<Installer>, ProgressObservable {
        private final Launcher launcher;
        private final List<ModrinthBrowse.Hit> chosen;
        private final String game;
        private final String[] loaders;
        private final File dir;
        private volatile int at;
        private volatile String now = "";

        /** id вибраних, які тепер є у збірці. */
        public final Set<String> done = Collections.synchronizedSet(new LinkedHashSet<String>());
        /** Назви всього нового (з залежностями). */
        public final List<String> added = Collections.synchronizedList(new ArrayList<String>());
        public final Set<String> missing = Collections.synchronizedSet(new LinkedHashSet<String>());
        public final Set<String> conflicts = Collections.synchronizedSet(new LinkedHashSet<String>());
        /** Назва мода і чому він не встановився. */
        public final Map<String, Exception> failed = Collections.synchronizedMap(new LinkedHashMap<String, Exception>());

        public Installer(Launcher launcher, List<ModrinthBrowse.Hit> chosen, String game, String[] loaders, File dir) {
            this.launcher = launcher;
            this.chosen = chosen;
            this.game = game;
            this.loaders = loaders;
            this.dir = dir;
        }

        @Override
        public Installer call() throws InterruptedException {
            for (ModrinthBrowse.Hit h : chosen) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                now = h.title;
                List<String> miss = new ArrayList<String>(), clash = new ArrayList<String>();
                try {
                    ModSources.installHit(ModrinthBrowse.Kind.MOD, h, game, loaders, dir, added, miss, clash, null);
                    done.add(h.id);
                } catch (IOException e) {
                    log.log(Level.WARNING, "Mod install failed: " + h.id + " " + h.slug, e);
                    failed.put(h.title, e);
                } catch (RuntimeException e) {
                    log.log(Level.WARNING, "Mod install failed: " + h.id + " " + h.slug, e);
                    failed.put(h.title, e);
                }
                for (String m : miss) missing.add(h.title + " → " + m);
                for (String c : clash) conflicts.add(h.title + " ↔ " + c);
                at++;
            }
            return this;
        }

        @Override
        public double getProgress() {
            return chosen.isEmpty() ? 1 : at / (double) chosen.size();
        }

        @Override
        public String getStatus() {
            return com.skcraft.launcher.util.SharedLocale.tr("cart.progress", now, Math.min(at + 1, chosen.size()), chosen.size());
        }
    }
}
