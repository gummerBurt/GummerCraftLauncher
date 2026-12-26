/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.util.LevelDat;
import com.gummer.launcher.util.OfflineUuid;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.UserType;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 15.12.2026 (гаммер: «перенести світ»): один світ, без усієї збірки, з іншого лаунчера ({@link LauncherImport}), з теки
 * чи zip у збірку цього лаунчера. Оригінал лише читається. Версія, модлоадер і моди світу з {@link LevelDat}.
 * <p>
 * Прогрес гравця (інвентар, досягнення, квести) світ зберігає у файлах з UUID. Якщо в цій збірці UUID гравця інший (інший
 * нік, акаунт Microsoft, {@link OfflineUuid}), файли власника світу в КОПІЇ перейменовуються на нього ({@link #adopt}).
 */
public final class WorldImport {

    private static final Logger log = Logger.getLogger(WorldImport.class.getName());

    /** Знайдений світ. */
    public static final class Found {
        public String title;
        /** Тека світу, або null: світ у {@link #zip}. */
        public File dir;
        public File zip;
        /** Шлях світу в zip з «/» у кінці (або порожній). */
        String root = "";
        /** Звідки: «Prism  ·  Моя збірка», назва теки чи архіву. */
        public String where;
        public LevelDat info;
        /** Збірка іншого лаунчера, у якій лежить світ, або null. */
        public LauncherImport.Found build;
        public long played;
        public long bytes = -1;
        /** null, або чому перенести не можна: bedrock, broken. */
        public String problem;
        /** 16.12.2026: бекап лаунчера ({@link Worlds#allBackups}): тека збірки в world-backups, інакше null. */
        public String backupOf;
        /** Збірка, з якої зроблено бекап, або null: її вже немає (чи це не бекап). */
        public com.skcraft.launcher.Instance origin;

        /** Копія для кешу бекапів: поля, які вікно дописує, не течуть у кеш. */
        Found copy() {
            Found f = new Found();
            f.title = title;
            f.dir = dir;
            f.zip = zip;
            f.root = root;
            f.where = where;
            f.info = info;
            f.build = build;
            f.played = played;
            f.bytes = bytes;
            f.problem = problem;
            f.backupOf = backupOf;
            f.origin = origin;
            return f;
        }

        public String mc() {
            return info != null && info.version != null ? info.version : build != null ? build.mc : null;
        }

        public String loader() {
            return info != null && info.loader != null ? info.loader : build != null && build.problem == null ? build.loader : null;
        }

        /** У світі є моди (або він з модлоадера, а які моди, невідомо). */
        public boolean modded() {
            return info != null && !info.mods.isEmpty() || loader() != null && !"vanilla".equals(loader());
        }

        @Override
        public String toString() {
            return title + " (" + loader() + " " + mc() + ", " + (dir != null ? dir : zip + "!" + root) + ")";
        }
    }

    private WorldImport() {
    }

    /** Світи збірок інших лаунчерів, від останнього зіграного. */
    public static List<Found> scan() {
        return scan(LauncherImport.scan());
    }

    /** Світи вже знайдених збірок. */
    public static List<Found> scan(List<LauncherImport.Found> builds) {
        Map<String, Found> out = new LinkedHashMap<String, Found>();
        for (LauncherImport.Found b : builds) {
            if (b.gameDir == null) continue;
            File[] kids = new File(b.gameDir, "saves").listFiles(File::isDirectory);
            if (kids == null) continue;
            for (File w : kids) {
                if (!new File(w, "level.dat").isFile()) continue;
                Found old = out.get(w.getAbsolutePath());
                // спільна .minecraft: той самий світ під кількома версіями, яка з них його, видно лише з level.dat
                if (old != null) {
                    if (old.build != b) old.build = pickBuild(old, b);
                    continue;
                }
                Found f = of(w, b.source + "  ·  " + b.title);
                f.build = b;
                out.put(w.getAbsolutePath(), f);
            }
        }
        return sorted(new ArrayList<Found>(out.values()));
    }

    /**
     * 16.12.2026 (гаммер: «"перенести лише світ" треба зробити як окрему повноцінну опцію під кожною збіркою, яку
     * пропонує перенести лаунчер»): світи однієї знайденої збірки іншого лаунчера (у спільній .minecraft лише її).
     */
    public static List<Found> ofBuild(LauncherImport.Found b) {
        List<Found> out = new ArrayList<Found>();
        if (b.gameDir == null) return out;
        File[] kids = new File(b.gameDir, "saves").listFiles(File::isDirectory);
        if (kids == null) return out;
        for (File w : kids) {
            if (!new File(w, "level.dat").isFile() || !LauncherImport.worldOf(b, w)) continue;
            Found f = of(w, b.source + "  ·  " + b.title);
            f.build = b;
            out.add(f);
        }
        return sorted(out);
    }

    private static LauncherImport.Found pickBuild(Found w, LauncherImport.Found other) {
        boolean fits = other.problem == null && other.mc != null && other.mc.equals(w.mc()) && other.loader.equals(w.loader());
        return fits ? other : w.build;
    }

    private static List<Found> sorted(List<Found> l) {
        Collections.sort(l, (a, b) -> Long.compare(b.played, a.played));
        return l;
    }

    private static Found of(File dir, String where) {
        Found f = new Found();
        f.dir = dir;
        f.where = where;
        f.title = dir.getName();
        f.played = new File(dir, "level.dat").lastModified();
        if (new File(dir, "db").isDirectory()) {
            f.problem = "bedrock";
            return f;
        }
        try {
            f.info = LevelDat.read(new File(dir, "level.dat"));
        } catch (IOException e) {
            log.info("World " + dir + ": " + e.getMessage());
            f.problem = "broken";
        }
        return f;
    }

    /** Світи в теці: сама тека світу, saves, тека гри чи збірки (до 5 рівнів углиб). */
    public static List<Found> fromFolder(File dir) {
        List<Found> out = new ArrayList<Found>();
        walk(dir, 0, new int[]{4000}, out);
        return sorted(out);
    }

    private static void walk(File d, int depth, int[] left, List<Found> out) {
        if (--left[0] < 0) return;
        if (new File(d, "level.dat").isFile()) {
            if (!serverPart(d.getName(), new File(d.getParentFile() == null ? d : d.getParentFile(), baseName(d.getName())))) {
                out.add(of(d, d.getParentFile() != null ? d.getParentFile().getName() : d.getName()));
            }
            return;
        }
        File[] kids = depth >= 5 ? null : d.listFiles(k -> k.isDirectory() && !Files.isSymbolicLink(k.toPath()));
        if (kids != null) for (File k : kids) walk(k, depth + 1, left, out);
    }

    /** Незер чи Енд сервера Bukkit/Paper окремою текою поруч зі світом: це частина світу, а не окремий світ. */
    private static boolean serverPart(String name, File base) {
        return !baseName(name).equals(name) && new File(base, "level.dat").isFile();
    }

    private static String baseName(String n) {
        return n.endsWith("_nether") ? n.substring(0, n.length() - 7) : n.endsWith("_the_end") ? n.substring(0, n.length() - 8) : n;
    }

    /** Світи в архіві zip (.mcworld це Bedrock). Архів не читається: IOException. */
    /**
     * 16.12.2026 (гаммер: «список бекапів світів з інформацією версія - модлоадер/ваніль - час створення - назва, і там
     * же ... перенести в якусь збірку»): бекапи всіх збірок, від новішого. Битий архів показується з problem broken.
     */
    public static List<Found> backups(com.skcraft.launcher.Launcher launcher) {
        List<Found> out = new ArrayList<Found>();
        for (File zip : Worlds.allBackups(launcher)) {
            com.skcraft.launcher.Instance origin = Worlds.backupOwner(launcher, zip);
            String dir = zip.getAbsoluteFile().getParentFile().getName();
            List<Found> in;
            try {
                in = fromZipCached(zip);
            } catch (IOException e) {
                log.log(Level.INFO, "World backup unreadable: " + zip, e);
                Found f = new Found();
                f.zip = zip;
                f.title = zip.getName().replaceAll("(?i)\\.zip$", "");
                f.problem = "broken";
                in = Collections.singletonList(f);
            }
            for (Found f : in) {
                f.backupOf = dir;
                f.origin = origin;
                f.where = origin != null ? origin.getTitle() : dir;
                f.played = zip.lastModified();
                out.add(f);
            }
        }
        return out;
    }

    /**
     * 16.12.2026 (гаммер: «без зайвих прогрузок того самого при кожному відкриванні»): бекап не змінюється, тож світи
     * архіву читаються раз за запуск (ключ: шлях, розмір, час зміни); раніше кожне відкриття «Бекапів світів» відкривало
     * кожен zip. Повертаються копії.
     */
    private static final Map<String, List<Found>> ZIPS = new java.util.concurrent.ConcurrentHashMap<String, List<Found>>();

    static List<Found> fromZipCached(File zip) throws IOException {
        String key = zip.getAbsolutePath() + "|" + zip.length() + "|" + zip.lastModified();
        List<Found> got = ZIPS.get(key);
        if (got == null) {
            got = fromZip(zip);
            if (ZIPS.size() > 1000) ZIPS.clear();
            ZIPS.put(key, got);
        }
        List<Found> out = new ArrayList<Found>(got.size());
        for (Found f : got) out.add(f.copy());
        return out;
    }

    public static List<Found> fromZip(File zip) throws IOException {
        List<Found> out = new ArrayList<Found>();
        try (ZipFile z = open(zip)) {
            Set<String> roots = new HashSet<String>(), names = new HashSet<String>();
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                String n = norm(en.nextElement().getName());
                names.add(n);
                if (n.equals("level.dat") || n.endsWith("/level.dat")) roots.add(n.substring(0, n.length() - "level.dat".length()));
            }
            for (String r : roots) {
                String bare = r.isEmpty() ? "" : r.substring(0, r.length() - 1);
                if (!baseName(bare).equals(bare) && roots.contains(baseName(bare) + "/")) continue;
                Found f = new Found();
                f.zip = zip;
                f.root = r;
                f.where = zip.getName();
                String last = bare.substring(bare.lastIndexOf('/') + 1);
                f.title = last.isEmpty() ? zip.getName().replaceAll("(?i)\\.(zip|mcworld)$", "") : last;
                f.played = zip.lastModified();
                boolean bedrock = names.contains(r + "levelname.txt");
                for (String n : names) if (n.startsWith(r + "db/")) bedrock = true;
                if (bedrock) {
                    f.problem = "bedrock";
                } else {
                    try (InputStream in = entry(z, r + "level.dat")) {
                        f.info = LevelDat.read(in);
                    } catch (IOException e) {
                        f.problem = "broken";
                    }
                }
                out.add(f);
            }
        }
        return sorted(out);
    }

    /** Windows пакує українські назви в cp866, а не в UTF-8: тоді друга спроба з ним. */
    public static ZipFile open(File zip) throws IOException {
        try {
            ZipFile z = new ZipFile(zip, StandardCharsets.UTF_8);
            try {
                for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                    if (en.nextElement().getName().indexOf('�') >= 0) throw new IllegalArgumentException("not UTF-8");
                }
                return z;
            } catch (IllegalArgumentException e) {
                z.close();
                throw e;
            }
        } catch (IllegalArgumentException | java.util.zip.ZipException e) {
            if (!Charset.isSupported("IBM866")) throw new IOException("Cannot read " + zip.getName(), e);
            return new ZipFile(zip, Charset.forName("IBM866"));
        }
    }

    static String norm(String n) {
        return n.replace('\\', '/');
    }

    private static InputStream entry(ZipFile z, String name) throws IOException {
        for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
            ZipEntry e = en.nextElement();
            if (norm(e.getName()).equals(name)) return z.getInputStream(e);
        }
        throw new IOException("No " + name);
    }

    public static long size(Found f) {
        if (f.dir != null) return com.gummer.launcher.util.Uninstall.size(f.dir);
        long s = 0;
        try (ZipFile z = open(f.zip)) {
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                if (norm(e.getName()).startsWith(f.root)) s += Math.max(0, e.getSize());
            }
        } catch (IOException e) {
            return -1;
        }
        return s;
    }

    /** Чи відкрито світ у грі просто зараз: гра тримає {@code session.lock}. Сам файл не змінюється. */
    public static boolean isOpen(File world) {
        File lock = new File(world, "session.lock");
        if (!lock.isFile()) return false;
        try (FileChannel c = FileChannel.open(lock.toPath(), StandardOpenOption.WRITE)) {
            FileLock l = c.tryLock();
            if (l == null) return true;
            l.release();
            return false;
        } catch (java.nio.channels.OverlappingFileLockException e) {
            return true;
        } catch (IOException e) {
            return false; // лише для читання чи мережевий диск: не знаємо
        }
    }

    /** Чого бракуватиме світу в збірці. */
    public static final class Missing {
        /** Моди, чиї блоки, предмети чи істоти є у світі, а в збірці їх немає; від найчастішого. */
        public final List<String> mods;
        /** Світ прочитано весь: порожній список означає, що нічого не зникне. */
        public final boolean sure;

        Missing(List<String> mods, boolean sure) {
            this.mods = mods;
            this.sure = sure;
        }
    }

    /** Прочитати світ і порівняти з увімкненими модами {@code modsDir}. До кількох секунд, не з потоку інтерфейсу. */
    public static Missing missing(Found f, File modsDir) {
        try {
            WorldContent c = WorldContent.of(f);
            List<String> m = c.missing(modsDir);
            log.info("World " + f.title + ": content of " + c.names + ", missing " + m + (c.complete ? "" : " (read partly)"));
            return new Missing(m, c.complete);
        } catch (IOException | RuntimeException e) {
            log.info("World " + f.title + ": content not read: " + e);
            return new Missing(new ArrayList<String>(), false);
        }
    }

    /** UUID, з яким поточний акаунт гратиме в збірці з текою гри {@code contentDir}; акаунтів немає: null. */
    public static UUID playerOf(Launcher launcher, File contentDir) {
        SavedSession s = account(launcher);
        if (s == null) return null;
        String id = s.getType() == UserType.LEGACY || s.getUuid() == null ? OfflineUuid.forBuild(contentDir, s.getUsername().trim()) : s.getUuid();
        return uuid(id);
    }

    private static SavedSession account(Launcher launcher) {
        return launcher == null || launcher.getAccounts().getSize() == 0 ? null : launcher.getAccounts().getElementAt(0);
    }

    static UUID uuid(String s) {
        String h = s == null ? "" : s.replace("-", "");
        if (!h.matches("[0-9a-fA-F]{32}")) return null;
        return new UUID(Long.parseUnsignedLong(h.substring(0, 16), 16), Long.parseUnsignedLong(h.substring(16), 16));
    }

    /** Скопіювати світ у встановлену чи щойно створену збірку. Повертає теку світу в ній. */
    public static File importTo(Launcher launcher, Found f, Instance target) throws IOException {
        return importTo(launcher, f, target, false);
    }

    /** @param move прибрати оригінал у кошик, коли копію звірено; чи прибрано: {@link #gone} */
    public static File importTo(Launcher launcher, Found f, Instance target, boolean move) throws IOException {
        SavedSession s = account(launcher);
        return importTo(f, target.getContentDir(), playerOf(launcher, target.getContentDir()), s == null ? null : s.getUsername().trim(), move);
    }

    /** Чи можна прибрати оригінал: світ окремою текою. Архів і світ сервера, розкладений на три теки, лишаються. */
    public static boolean movable(Found f) {
        if (f.dir == null || f.problem != null) return false;
        File up = f.dir.getAbsoluteFile().getParentFile();
        return !new File(up, f.dir.getName() + "_nether").exists() && !new File(up, f.dir.getName() + "_the_end").exists();
    }

    /** Оригіналу на старому місці вже немає. */
    public static boolean gone(Found f) {
        return f.dir != null && !f.dir.exists();
    }

    /**
     * Нова збірка під світ: {@code mods} true: збірка іншого лаунчера, у якій він лежав, з її модами і налаштуваннями, але
     * без решти світів; false: чиста збірка його версії і модлоадера. Повертає назву теки.
     */
    public static String importAsNew(Launcher launcher, Found f, boolean mods) throws Exception {
        return importAsNew(launcher, f, mods, false);
    }

    public static String importAsNew(Launcher launcher, Found f, boolean mods, boolean move) throws Exception {
        LauncherImport.Found b = f.build;
        if (!mods) {
            b = new LauncherImport.Found();
            b.source = "world";
            b.title = f.title;
            b.mc = f.mc();
            b.loader = f.loader() == null ? "vanilla" : f.loader();
            b.gameDir = new File(f.dir != null ? f.dir : f.zip, ".none"); // такої теки немає: копіювати нічого
        }
        String name = new LauncherImport().importOne(launcher, b, false);
        File dir = new File(launcher.getInstancesDir(), name), content = new File(dir, "minecraft");
        SavedSession s = account(launcher);
        try {
            importTo(f, content, playerOf(launcher, content), s == null ? null : s.getUsername().trim(), move);
        } catch (Exception e) {
            InstanceCopies.deleteQuietly(dir); // щойно створена тека без світу нікому не потрібна
            throw e;
        }
        return name;
    }

    static File importTo(Found f, File contentDir, UUID player, String nick) throws IOException {
        return importTo(f, contentDir, player, nick, false);
    }

    static File importTo(Found f, File contentDir, UUID player, String nick, boolean move) throws IOException {
        boolean same = false;
        if (f.problem != null) throw new IOException("Cannot import " + f + ": " + f.problem);
        File saves = new File(contentDir, "saves");
        com.gummer.launcher.install.DiskSpaceException.check(contentDir, size(f));
        saves.mkdirs();
        // бекап поруч з живим світом: «Світ (бекап)», як було у відновленні з меню бекапів
        File to = Worlds.unique(saves, f.backupOf != null
                ? f.title + " (" + com.skcraft.launcher.util.SharedLocale.tr("manage.worlds.backupSuffix") + ")" : f.title);
        File part = new File(saves, "." + to.getName() + ".part");
        Worlds.deleteTree(part);
        try {
            if (f.dir != null) {
                copy(f.dir, part);
                String n = f.dir.getName();
                for (String[] x : new String[][]{{"_nether", "DIM-1"}, {"_the_end", "DIM1"}}) {
                    File dim = new File(new File(f.dir.getAbsoluteFile().getParentFile(), n + x[0]), x[1]);
                    if (dim.isDirectory() && !new File(part, x[1]).exists()) copy(dim, new File(part, x[1]));
                }
            } else {
                unzip(f, part);
            }
            if (!new File(part, "level.dat").isFile()) throw new IOException("No level.dat in " + f);
            same = move && movable(f) && Worlds.same(f.dir, part); // до adopt: він міняє копію
            if (player != null) adopt(part, player, nick);
            Files.move(part.toPath(), to.toPath());
        } catch (IOException | RuntimeException e) {
            Worlds.deleteTree(part);
            throw e;
        }
        log.info("World imported: " + f + " -> " + to);
        if (same) Worlds.dropOriginal(f.dir);
        return to;
    }

    private static void copy(File from, File to) throws IOException {
        final Path a = from.toPath(), b = to.toPath();
        Files.walkFileTree(a, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes at) throws IOException {
                if (!d.equals(a) && com.gummer.launcher.util.CloudFiles.isLink(d, at)) return FileVisitResult.SKIP_SUBTREE;
                Files.createDirectories(b.resolve(a.relativize(d).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes at) throws IOException {
                // світ копіюється цілим або ніяк: непрочитаний файл регіону це діра у світі
                if (com.gummer.launcher.util.CloudFiles.isFile(file, at) && !file.getFileName().toString().equals("session.lock")) {
                    Files.copy(file, b.resolve(a.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void unzip(Found f, File part) throws IOException {
        String bare = f.root.isEmpty() ? null : f.root.substring(0, f.root.length() - 1);
        try (ZipFile z = open(f.zip)) {
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                String n = norm(e.getName()), rel = null;
                if (n.startsWith(f.root)) rel = n.substring(f.root.length());
                else if (bare != null && n.startsWith(bare + "_nether/DIM-1/")) rel = n.substring(bare.length() + 8);
                else if (bare != null && n.startsWith(bare + "_the_end/DIM1/")) rel = n.substring(bare.length() + 9);
                if (rel == null || rel.isEmpty() || rel.endsWith("/") || e.isDirectory() || rel.equals("session.lock")) continue;
                File t = Worlds.safe(part, rel);
                t.getParentFile().mkdirs();
                try (InputStream in = z.getInputStream(e)) {
                    Files.copy(in, t.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * Віддати прогрес власника світу гравцеві {@code to}: файли з UUID власника в назві (дані гравця, досягнення,
     * статистика, FTB Quests і Teams) дістають новий UUID, і він же пишеться в {@code level.dat}. Власник: з level.dat;
     * світ сервера: гравець з тим самим ніком. У {@code to} у світі вже є свій файл: нічого не міняється. Файли
     * перейменовуються, а не копіюються: інакше {@link OfflineUuid#forBuild} побачив би чужий UUID і змінив гравця в
     * інших світах збірки. Повертає true, якщо прогрес перенесено.
     */
    static boolean adopt(File world, UUID to, String nick) throws IOException {
        File dat = new File(world, "level.dat");
        LevelDat l = LevelDat.read(dat);
        if (hasPlayer(world, to)) return false;
        UUID from = l.owner != null && !l.owner.equals(to) ? l.owner : null;
        if (from == null && nick != null && l.owner == null) {
            for (String s : new String[]{OfflineUuid.standard(nick), OfflineUuid.legacy(nick)}) {
                if (from == null && hasPlayer(world, uuid(s))) from = uuid(s);
            }
        }
        if (from == null) return false;
        final String a = from.toString(), b = to.toString();
        final List<Path> hits = new ArrayList<Path>();
        Files.walkFileTree(world.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes at) {
                String n = d.getFileName().toString();
                return n.equals("region") || n.equals("entities") || n.equals("poi") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes at) {
                if (file.getFileName().toString().toLowerCase(Locale.ROOT).contains(a)) hits.add(file);
                return FileVisitResult.CONTINUE;
            }
        });
        for (Path p : hits) {
            Path t = p.resolveSibling(p.getFileName().toString().toLowerCase(Locale.ROOT).replace(a, b));
            if (!Files.exists(t)) Files.move(p, t);
        }
        // з 26.1 речі власника лише в цьому файлі, і номер у ньому теж має бути новий (LevelDat.playerFile)
        for (String d : new String[]{"playerdata/", "players/data/"}) {
            File own = new File(world, d + b + ".dat");
            if (own.isFile()) try {
                Files.write(own.toPath(), LevelDat.playerFile(own, to));
            } catch (IOException e) {
                log.info("World " + world.getName() + ": player file kept as is: " + e);
            }
        }
        if (l.owner != null) l.writeOwner(dat, to);
        log.info("World " + world.getName() + ": player " + a + " is now " + b + " (" + hits.size() + " files)");
        return true;
    }

    private static boolean hasPlayer(File world, UUID id) {
        return id != null && (new File(world, "playerdata/" + id + ".dat").isFile() || new File(world, "players/data/" + id + ".dat").isFile());
    }
}
