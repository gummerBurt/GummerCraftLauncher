/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseForge;
import com.gummer.launcher.install.DiskSpaceException;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.SharedLocale;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 23.12.2026 (гаммер: «завантаження мап "одним кліком" по АРІ, як шейдери, текстурпаки і моди ... показувати буде або ту
 * куди мапа встане - тобто правильна або новіша версія, якщо такої немає - запропонує встановити збірку під цю мапу»):
 * мапи з розділу Worlds CurseForge. Файл качається в тимчасову теку, світи в ньому знаходить {@link WorldImport}, далі
 * вони копіюються в збірку гравця або в нову. Версія для вибору збірки з CurseForge, справжня з {@code level.dat}.
 * <p>
 * На відміну від «Перенести світ» гравець тут не власник світу, тож прогрес автора мапи на нього не переписується.
 */
public final class MapCatalog {

    private static final Logger log = Logger.getLogger(MapCatalog.class.getName());

    /** Скільки архівів усередині архіву дивитись, якщо світу зверху немає. */
    private static final int NESTED = 6;

    private MapCatalog() {
    }

    private static boolean release(String game) {
        return game != null && game.matches("[0-9]+([.][0-9]+)+");
    }

    /** Файл мапи саме під цю версію гри. */
    public static boolean exact(ModrinthBrowse.PackVersion f, String game) {
        return f != null && game != null && f.games.contains(game);
    }

    /** Найновіша версія, під яку зроблено файл, не новіша за {@code game}; null, якщо всі новіші. */
    private static String below(ModrinthBrowse.PackVersion f, String game) {
        String best = null;
        for (String g : f.games) {
            if (!release(g) || Worlds.compareGame(g, game) > 0) continue;
            if (best == null || Worlds.compareGame(g, best) > 0) best = g;
        }
        return best;
    }

    /**
     * Який файл мапи ставити у збірку на {@code game}: зроблений під неї, інакше під найближчу старішу. Стабільний
     * перед бетою, далі новіший (порядок списку). null: мапа новіша за збірку, гра такий світ не відкриє.
     */
    public static ModrinthBrowse.PackVersion fileFor(List<ModrinthBrowse.PackVersion> files, String game) {
        if (!release(game)) return null;
        ModrinthBrowse.PackVersion best = null;
        String near = null;
        for (boolean stable : new boolean[]{true, false}) {
            for (ModrinthBrowse.PackVersion f : files) {
                if ("release".equals(f.type) != stable) continue;
                String g = below(f, game);
                if (g == null) continue;
                if (best == null || Worlds.compareGame(g, near) > 0) {
                    best = f;
                    near = g;
                }
            }
        }
        return best;
    }

    /** Файл для нової збірки: найновіший стабільний (інакше найновіша бета). */
    public static ModrinthBrowse.PackVersion newest(List<ModrinthBrowse.PackVersion> files) {
        for (ModrinthBrowse.PackVersion f : files) if ("release".equals(f.type)) return f;
        return files.isEmpty() ? null : files.get(0);
    }

    /**
     * Версія гри нової збірки. {@code real}: ким світ збережено (level.dat), або null, доки файл не завантажено (і в
     * старих світах до 1.9). Автор позначив кілька версій: найближча не старіша за справжню, бо саме на ній мапу грали.
     */
    public static String gameFor(ModrinthBrowse.PackVersion f, String real) {
        List<String> tags = new ArrayList<String>();
        for (String g : f.games) if (release(g)) tags.add(g);
        Collections.sort(tags, Worlds::compareGame);
        if (!release(real)) return tags.isEmpty() ? null : tags.get(tags.size() - 1);
        for (String g : tags) if (Worlds.compareGame(g, real) >= 0) return g;
        return real;
    }

    /** Чи є в лаунчері чиста збірка цього модлоадера і версії. */
    public static boolean canBuild(Launcher launcher, String loader, String game) {
        return game != null && GameMigrate.baseOf(launcher, loader == null ? "vanilla" : loader, game) != null;
    }

    /** Що показує вікно прогресу. */
    public static final class Progress implements ProgressObservable {
        private volatile String status = "";
        private volatile HttpRequest request;
        private volatile long total;

        void say(String status) {
            this.status = status;
        }

        @Override
        public double getProgress() {
            HttpRequest r = request;
            return r == null || total <= 0 ? -1 : Math.min(1, r.getReadBytes() / (double) total);
        }

        @Override
        public String getStatus() {
            HttpRequest r = request;
            if (r == null || total <= 0) return status;
            return SharedLocale.tr("mpage.map.downloading", r.getReadBytes() / 1048576.0, total / 1048576.0);
        }
    }

    /** Мапу не поставити. {@link #getMessage}: bedrock, broken, archive (не zip), none (світу немає), noBuild. */
    public static final class MapException extends IOException {
        MapException(String why) {
            super(why);
        }
    }

    /** Завантажена мапа, ще ні в якій збірці. {@link #close} прибирає тимчасове. */
    public static final class Ready implements Closeable {
        private final File dir;
        public final List<WorldImport.Found> worlds = new ArrayList<WorldImport.Found>();

        Ready(File dir) {
            this.dir = dir;
        }

        /** Найновіша гра, якою збережено світи мапи, або null: у файлі її немає. */
        public String game() {
            String best = null;
            for (WorldImport.Found w : worlds) {
                String g = w.mc();
                if (release(g) && (best == null || Worlds.compareGame(g, best) > 0)) best = g;
            }
            return best;
        }

        /** Моди, чиї блоки, предмети чи істоти справді є в мапі; див. {@link #inspect}. */
        public final List<String> mods = new ArrayList<String>();
        private boolean sure = true;

        /**
         * Модлоадер нової збірки. Багато ванільних мап збережено в грі з Forge (OptiFine, мінікарта автора), і в level.dat
         * стоїть Forge, хоча жодного блока з модів там немає: таким мапам потрібна звичайна ваніль.
         */
        public String loader() {
            if (mods.isEmpty() && sure) return "vanilla";
            for (WorldImport.Found w : worlds) if (w.modded() && w.loader() != null) return w.loader();
            return "vanilla";
        }

        /** Прочитати світи (до кількох секунд). */
        void inspect() {
            mods.addAll(missing(new File(dir, ".no-mods")));
        }

        /** Моди мапи, яких немає в {@code modsDir}. Не з потоку інтерфейсу. */
        public List<String> missing(File modsDir) {
            List<String> out = new ArrayList<String>();
            for (WorldImport.Found w : worlds) {
                if (!w.modded()) continue;
                WorldImport.Missing got = WorldImport.missing(w, modsDir);
                if (!got.sure) sure = false;
                for (String m : got.mods) if (!out.contains(m)) out.add(m);
            }
            return out;
        }

        @Override
        public void close() {
            Worlds.deleteTree(dir);
        }
    }

    /**
     * Завантажити файл мапи і знайти в ньому світи. Автор дозволяє файл лише на сайті: вікно «Скачай з CurseForge», як у
     * модпаків. Гравець його закрив: {@link InterruptedException}.
     */
    public static Ready fetch(Launcher launcher, ModrinthBrowse.Hit hit, ModrinthBrowse.PackVersion file, Progress progress)
            throws IOException, InterruptedException {
        CurseForge.FileInfo f = (CurseForge.FileInfo) file.extra;
        if (f == null) throw new IOException("No CurseForge file");
        String name = f.fileName.toLowerCase(Locale.ROOT);
        if (name.matches(".*[.](rar|7z|tar|gz|exe|jar|mcpack|mcaddon|png|jpg|txt|pdf|schem|schematic)")) throw new MapException("archive");
        launcher.getTemporaryDir().mkdirs();
        // лаунчер закрили посеред завантаження: мапа на сотні мегабайтів так і лежала б у temp
        File[] old = launcher.getTemporaryDir().listFiles((d, n) -> n.startsWith("gummer-map-"));
        if (old != null) for (File o : old) if (System.currentTimeMillis() - o.lastModified() > 86400000L) Worlds.deleteTree(o);
        Ready r = new Ready(Files.createTempDirectory(launcher.getTemporaryDir().toPath(), "gummer-map-").toFile());
        boolean ok = false;
        try {
            DiskSpaceException.check(r.dir, f.length);
            File zip = new File(r.dir, "map.zip");
            if (f.downloadUrl != null) {
                HttpRequest req = HttpRequest.get(CurseForge.fileUrl(f.downloadUrl));
                progress.total = f.length;
                progress.request = req;
                try {
                    req.execute().expectResponseCode(200).saveContent(zip);
                } finally {
                    progress.request = null;
                }
            } else {
                CurseForge.BlockedHandler h = CurseForge.blockedHandler();
                if (h == null || f.length <= 0) throw new IOException("The author allows this map only on the CurseForge website");
                CurseForge.Blocked b = new CurseForge.Blocked(f, zip);
                b.map = true;
                progress.say(SharedLocale.tr("mpage.map.blocked"));
                h.resolve(hit.title, Collections.singletonList(b));
                if (!b.isDone()) throw new InterruptedException("The map file was not downloaded");
            }
            progress.say(SharedLocale.tr("mpage.map.reading"));
            if (f.sha1 != null) {
                if (!CurseForge.sha1(zip).equalsIgnoreCase(f.sha1)) throw new IOException("sha1 mismatch for " + f.fileName);
            } else if (f.length > 0 && zip.length() != f.length) {
                throw new IOException("Size mismatch for " + f.fileName);
            }
            r.worlds.addAll(worldsIn(zip, r.dir));
            String title = folder(hit.title);
            if (r.worlds.size() == 1 && !title.isEmpty()) r.worlds.get(0).title = title; // у zip часто «New World»
            r.inspect();
            if (Thread.interrupted()) throw new InterruptedException();
            ok = true;
            return r;
        } finally {
            if (!ok) r.close();
        }
    }

    /** Придатні світи архіву; зверху їх немає: в архівах усередині нього (розпаковуються в {@code dir}). */
    static List<WorldImport.Found> worldsIn(File zip, File dir) throws IOException {
        List<WorldImport.Found> found;
        try {
            found = new ArrayList<WorldImport.Found>(WorldImport.fromZip(zip));
        } catch (java.util.zip.ZipException e) {
            throw new MapException("archive"); // rar чи 7z з назвою .zip
        }
        if (found.isEmpty()) {
            for (File inner : unpackInner(zip, dir)) {
                try {
                    found.addAll(WorldImport.fromZip(inner));
                } catch (IOException e) {
                    log.log(Level.INFO, "Map: inner archive unreadable: " + inner.getName(), e);
                }
            }
        }
        List<WorldImport.Found> good = new ArrayList<WorldImport.Found>();
        String why = "none";
        for (WorldImport.Found w : found) {
            if (w.problem == null) good.add(w);
            else if (!"bedrock".equals(why)) why = w.problem;
        }
        if (good.isEmpty()) throw new MapException(why);
        return good;
    }

    private static List<File> unpackInner(File zip, File dir) throws IOException {
        List<File> out = new ArrayList<File>();
        try (ZipFile z = WorldImport.open(zip)) {
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements() && out.size() < NESTED; ) {
                ZipEntry e = en.nextElement();
                String n = WorldImport.norm(e.getName());
                if (e.isDirectory() || !n.toLowerCase(Locale.ROOT).matches(".*[.](zip|mcworld)")) continue;
                DiskSpaceException.check(dir, e.getSize());
                File own = new File(dir, "inner" + out.size()); // своя тека: назва архіву стає назвою світу
                own.mkdirs();
                File t = Worlds.safe(own, n.substring(n.lastIndexOf('/') + 1));
                try (InputStream in = z.getInputStream(e)) {
                    Files.copy(in, t.toPath());
                }
                out.add(t);
            }
        }
        return out;
    }

    /** Назва мапи як назва теки: без знаків, яких не вміє Windows, і крапок у кінці. */
    static String folder(String title) {
        String s = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > 60) s = s.substring(0, 60);
        return s.replaceAll("[. ]+$", "");
    }

    /** Усі світи мапи у встановлену збірку. Повертає теки світів. */
    public static List<File> install(Ready r, Instance target) throws IOException, InterruptedException {
        return install(r, target.getContentDir());
    }

    static List<File> install(Ready r, File contentDir) throws IOException, InterruptedException {
        List<File> out = new ArrayList<File>();
        boolean ok = false;
        try {
            for (WorldImport.Found w : r.worlds) {
                out.add(WorldImport.importTo(w, contentDir, null, null));
                if (Thread.interrupted()) throw new InterruptedException(); // «Скасувати»
            }
            ok = true;
            return out;
        } finally {
            if (!ok) for (File w : out) Worlds.deleteTree(w); // половина мапи нікому не потрібна
        }
    }

    /** Нова чиста збірка під мапу, з її картинкою. Гру далі ставить вікно. Повертає назву теки. */
    public static String installNew(Launcher launcher, Ready r, ModrinthBrowse.Hit hit, ModrinthBrowse.PackVersion file)
            throws Exception {
        LauncherImport.Found b = new LauncherImport.Found();
        b.source = "world";
        b.title = InstanceCopies.cleanTitle(hit.title);
        if (b.title == null || b.title.isEmpty()) b.title = "Map";
        b.mc = gameFor(file, r.game());
        b.loader = r.loader();
        if (!canBuild(launcher, b.loader, b.mc)) throw new MapException("noBuild");
        b.gameDir = new File(r.dir, ".none"); // такої теки немає: копіювати нічого
        String name = new LauncherImport().importOne(launcher, b, false);
        File dir = new File(launcher.getInstancesDir(), name);
        try {
            install(r, new File(dir, "minecraft"));
        } catch (Exception e) {
            InstanceCopies.deleteQuietly(dir);
            throw e;
        }
        ModrinthBrowse.savePackIcon(dir, hit);
        ModrinthBrowse.savePackBackground(dir, hit);
        MrpackPacks.dropIfCancelled(launcher, name);
        return name;
    }
}
