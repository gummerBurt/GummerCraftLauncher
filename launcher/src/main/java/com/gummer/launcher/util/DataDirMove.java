/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.shared.BootstrapConfig;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 05.12.2026 (тікети #251, #254; гаммер: «переносити файли в іншу теку має бути максимально легко - це доволі дефолтна
 * фіча, котрої нам бракує»): перенесення теки даних лаунчера разом зі збірками, світами, Java, акаунтом і налаштуваннями.
 * Раніше «Тека даних» лише записувала нову теку в {@code bootstrap.yml}: гравець опинявся без акаунта і збірок, а старі
 * гігабайти лишались на C:.
 *
 * <p><b>Що переноситься.</b> Лише наше (як у {@link Uninstall}: теку даних гравець міг колись вибрати хоч {@code D:\}). Якщо
 * тека виділена під лаунчер (у назві «GummerCraft» чи {@code %LOCALAPPDATA%\GummerCraft\data}), то все, крім
 * {@code bootstrap.yml} і {@code portable.txt} (вони вказують, де дані, і лишаються на місці). Інакше лише відомі назви.</p>
 *
 * <p><b>Як.</b> На тому самому диску кожна тека переїжджає перейменуванням (миттєво). На інший диск: спершу копія всього з
 * перевіркою розміру, лише потім нова тека в {@code bootstrap.yml} і видалення старого; помилка під час копії скасовує
 * все (скопійоване прибирається, лаунчер лишається на старій теці). Теки, які тримає запущений лаунчер ({@code launcher}
 * з його jar, {@code logs}), копіюються, а старі прибирає вже новий лаунчер після перезапуску ({@link #finishPending}),
 * як і все, що не вдалось видалити зараз. Абсолютні шляхи на стару теку в наших json переписуються на нову.</p>
 */
@Log
public final class DataDirMove {

    /** Лишаються на старому місці завжди: показують, де дані. */
    static final Set<String> KEEP = new HashSet<>(Arrays.asList("bootstrap.yml", "portable.txt"));
    /** Тимчасове: не копіюється, у старій теці видаляється. */
    static final Set<String> DROP = new HashSet<>(Arrays.asList("temp"));
    /** Зайняті запущеним лаунчером: копія зараз, стара видаляється після перезапуску. */
    static final Set<String> BUSY = new HashSet<>(Arrays.asList("launcher", "logs"));
    /** Наше поза {@link Uninstall#BUILD_ENTRIES} і {@link Uninstall#OTHER_ENTRIES}. */
    static final String[] MORE = {"account-cache", "cache", "game-prefs.json", "gpu-prefs.txt", "news-cache.json",
            "launcher.log", "launcher-1.log"};
    private static final Pattern OUR_FILE = Pattern.compile("[a-z0-9]+_(versions|games|loaders|promotions)\\.(json|xml)|launcher-\\d+\\.log");
    /** Позначка в новій теці: звідки переїхали і що ще прибрати там (рядок на шлях). */
    static final String MARKER = ".moved-from.txt";
    /**
     * 01.01.2027: рядок позначки «і решта нашого»: після переїзду на ходу ({@link DataDirLive}) старий лаунчер до виходу
     * ще дописує туди свої кеші.
     */
    static final String ALL = "*";
    /** Запас місця понад розмір даних на іншому диску. */
    static final long MARGIN = 300L * 1024 * 1024;

    private DataDirMove() {
    }

    /** Чим закінчилась перевірка вибраної теки. */
    public enum Kind {
        /** Можна переносити в {@link Target#dir}. */
        MOVE,
        /** У {@link Target#dir} уже є дані GummerCraft: перейти на них (свої дрібні файли докопіювати). */
        EXISTING,
        /** Та сама тека, що зараз. */
        SAME,
        /** Вибрано теку всередині теперішньої. */
        INSIDE,
        /** Тека зайнята чужими файлами (і вкладена «GummerCraft» теж). */
        FOREIGN,
        /** Windows не передасть цей шлях Java (літери поза кодовою сторінкою): гра звідти не запуститься. */
        BAD_LETTERS,
        /** 06.12.2026: у шляху «;» чи «!» ({@link DataDirCheck#badChar}), Java з такої теки не запуститься. */
        BAD_CHAR,
        /** Туди не можна писати. */
        NOT_WRITABLE
    }

    public static final class Target {
        public final Kind kind;
        public final File dir;
        public final boolean oneDrive;

        Target(Kind kind, File dir) {
            this.kind = kind;
            this.dir = dir;
            this.oneDrive = dir != null && DataDirCheck.inOneDrive(dir.getAbsolutePath());
        }
    }

    /**
     * Вибрана гравцем тека → куди насправді. Непорожня чужа тека (наприклад, корінь {@code D:\}) отримує вкладену
     * {@code GummerCraft}: гравцю досить вибрати диск. Нічого не створює, крім перевірки запису.
     */
    public static Target resolve(File picked, File base) {
        File b = base.getAbsoluteFile();
        File p = picked.getAbsoluteFile();
        if (same(p, b)) return new Target(Kind.SAME, p);
        if (inside(p, b)) return new Target(Kind.INSIDE, p);
        File t = p;
        if (!Uninstall.looksLikeOurs(t) && !emptyOrMissing(t)) {
            t = new File(p, "GummerCraft");
            if (same(t, b)) return new Target(Kind.SAME, t);
            if (!Uninstall.looksLikeOurs(t) && !emptyOrMissing(t)) return new Target(Kind.FOREIGN, t);
        }
        if (inside(b, t)) return new Target(Kind.FOREIGN, t); // нова тека містила б стару: не плутаємо їх
        if (!DataDirCheck.encodable(t.getAbsolutePath())) return new Target(Kind.BAD_LETTERS, t);
        if (DataDirCheck.badChar(t.getAbsolutePath()) != null) return new Target(Kind.BAD_CHAR, t);
        File probe = t;
        while (probe != null && !probe.exists()) probe = probe.getParentFile();
        if (probe == null || !probe.isDirectory() || !Files.isWritable(probe.toPath())) return new Target(Kind.NOT_WRITABLE, t);
        return new Target(Uninstall.looksLikeOurs(t) ? Kind.EXISTING : Kind.MOVE, t);
    }

    static boolean same(File a, File b) {
        return a.getAbsolutePath().replace('/', '\\').replaceAll("\\\\+$", "")
                .equalsIgnoreCase(b.getAbsolutePath().replace('/', '\\').replaceAll("\\\\+$", ""));
    }

    /** a лежить усередині b. */
    static boolean inside(File a, File b) {
        String x = a.getAbsolutePath().replace('/', '\\').toLowerCase(Locale.ROOT);
        String y = b.getAbsolutePath().replace('/', '\\').toLowerCase(Locale.ROOT);
        if (!y.endsWith("\\")) y += "\\";
        return x.startsWith(y);
    }

    static boolean emptyOrMissing(File dir) {
        if (!dir.exists()) return true;
        String[] names = dir.list();
        return names != null && names.length == 0;
    }

    /** Шлях в OneDrive (для порад вікна вильоту). */
    public static boolean inOneDrive(File f) {
        return f != null && DataDirCheck.inOneDrive(f.getAbsolutePath());
    }

    /** Тека виділена під лаунчер: переносимо все, крім {@link #KEEP}. */
    static boolean dedicated(File base) {
        String name = base.getName().toLowerCase(Locale.ROOT);
        if (name.contains("gummercraft")) return true;
        String local = System.getenv("LOCALAPPDATA");
        return local != null && same(base, new File(local.trim(), "GummerCraft" + File.separator + "data"));
    }

    /** Що переносити зі старої теки (наявні верхні файли і теки). */
    public static List<File> entries(File base) {
        List<File> out = new ArrayList<>();
        File[] top = base.listFiles();
        if (top == null) return out;
        boolean all = dedicated(base);
        Set<String> ours = new HashSet<>();
        for (String n : Uninstall.BUILD_ENTRIES) ours.add(n);
        for (String n : Uninstall.OTHER_ENTRIES) ours.add(n);
        for (String n : MORE) ours.add(n);
        Arrays.sort(top);
        for (File f : top) {
            String n = f.getName();
            if (KEEP.contains(n.toLowerCase(Locale.ROOT)) || n.equals(MARKER)) continue;
            if (all || ours.contains(n) || OUR_FILE.matcher(n.toLowerCase(Locale.ROOT)).matches()) out.add(f);
        }
        return out;
    }

    /** Розмір (без тимчасового), для вікна і перевірки місця. */
    public static long size(List<File> entries) {
        long sum = 0;
        for (File f : entries) if (!DROP.contains(f.getName())) sum += Uninstall.size(f);
        return sum;
    }

    /** Той самий диск: перейменування замість копії. */
    static boolean sameVolume(File a, File b) {
        Path ra = a.getAbsoluteFile().toPath().getRoot();
        Path rb = b.getAbsoluteFile().toPath().getRoot();
        if (ra == null || rb == null || !ra.toString().equalsIgnoreCase(rb.toString())) return false;
        try {
            Path pa = a.toPath();
            File eb = b.getAbsoluteFile();
            while (eb != null && !eb.exists()) eb = eb.getParentFile();
            return eb != null && Files.getFileStore(pa).equals(Files.getFileStore(eb.toPath()));
        } catch (IOException | RuntimeException e) {
            return true; // той самий корінь диска: найімовірніше той самий том
        }
    }

    /** Що відбувається, для вікна з поступом. */
    public interface Progress {
        /** done і total у байтах; what: назва теки чи файлу зараз. */
        void update(long done, long total, String what, Stage stage);

        boolean cancelled();
    }

    public enum Stage {COPY, SWITCH, CLEAN}

    /** Підсумок для вікна і логу. */
    public static final class Result {
        public int leftForLater;
        public long bytes;
        public boolean renamed;
    }

    /** Перенесення скасовано гравцем (до перемикання на нову теку): нічого не змінено. */
    public static final class Cancelled extends IOException {
        Cancelled() {
            super("cancelled");
        }
    }

    /**
     * Перенести і перемкнути лаунчер на нову теку. Викликати не з потоку інтерфейсу. Кидає виняток лише поки нічого не
     * перемкнуто (тоді все як було); після перемикання помилки видалення лишаються на {@link #finishPending}.
     *
     * @param switchTo запис нової теки (у справжньому лаунчері {@link #switchBootstrap}; у пробі своє)
     */
    public static Result move(File base, File target, Progress progress, IOAction<File> switchTo) throws IOException {
        final File from = base.getAbsoluteFile();
        final File to = target.getAbsoluteFile();
        List<File> list = entries(from);
        final long total = size(list);
        final long[] done = {0};
        Result r = new Result();
        r.bytes = total;
        Files.createDirectories(to.toPath());
        // 09.12.2026: з OneDrive лише копія. Перейменування виносить файли з теки OneDrive, і той прибирає їх і з хмари, а
        // файл «лише в хмарі» без запущеного OneDrive не переїде цілим. Копія читає кожен файл (OneDrive докачує), і стара
        // тека лишається, поки лаунчер не запуститься з нової. Під «Контрольованим доступом» перейменування і так не
        // вдається (Windows не дає міняти «Документи»), там теж копія
        boolean rename = sameVolume(from, to) && !inOneDrive(from) && DataDirCheck.probeWrite(from);
        r.renamed = rename;
        List<File> moved = new ArrayList<>(); // перейменовані (для відкату)
        List<File> copied = new ArrayList<>(); // скопійовані в нову теку (для відкату)
        List<File> later = new ArrayList<>(); // старі, які видаляти після перемикання
        try {
            for (File src : list) {
                if (progress.cancelled()) throw new Cancelled();
                String n = src.getName();
                File dst = new File(to, n);
                if (DROP.contains(n)) {
                    later.add(src);
                    continue;
                }
                if (dst.exists()) {
                    // у новій теці вже є (лаунчер там уже бував): наше новіше не затираємо, старе лишаємо на місці
                    log.info("Data dir move: " + n + " already in the new folder, kept the new one");
                    done[0] += Uninstall.size(src);
                    continue;
                }
                progress.update(done[0], total, n, Stage.COPY);
                if (rename && !BUSY.contains(n)) {
                    try {
                        long sz = Uninstall.size(src);
                        Files.move(src.toPath(), dst.toPath());
                        moved.add(dst);
                        done[0] += sz;
                        continue;
                    } catch (IOException e) {
                        log.log(Level.INFO, "Data dir move: rename of " + n + " failed, copying", e);
                    }
                }
                copied.add(dst); // до копії: скасування посеред неї теж прибирає недокопійоване (проба 05.12 зловила)
                copyTree(src.toPath(), dst.toPath(), done, total, progress, BUSY.contains(n));
                later.add(src);
            }
            progress.update(done[0], total, "", Stage.SWITCH);
            rewritePaths(from, to);
            writeMarker(to, from, later);
            switchTo.run(to);
        } catch (IOException | RuntimeException e) {
            // відкат: перейменоване назад, скопійоване геть; лаунчер лишається на старій теці
            for (File d : moved) {
                try {
                    Files.move(d.toPath(), new File(from, d.getName()).toPath());
                } catch (IOException x) {
                    log.log(Level.WARNING, "Data dir move: rollback of " + d + " failed", x);
                }
            }
            for (File d : copied) deleteTree(d);
            new File(to, MARKER).delete();
            String[] rest = to.list();
            if (rest != null && rest.length == 0) to.delete();
            throw e;
        }
        log.info("Data dir moved: " + from + " -> " + to + " (" + total + " bytes, " + (rename ? "renamed" : "copied") + ")");
        // 09.12.2026 (вирішено: «спершу копія, потім перемикання, а стара тека лишається, поки нове місце не запрацює»):
        // скопійоване старе тепер не видаляється одразу, а лише новим лаунчером, коли він запуститься з нової теки
        // (finishPending). Раніше видалялось тут, ще до перезапуску. Тимчасове (temp) прибирається одразу
        List<File> left = new ArrayList<>();
        for (File f : later) {
            if (DROP.contains(f.getName())) {
                progress.update(total, total, f.getName(), Stage.CLEAN);
                if (deleteTree(f)) continue;
            }
            left.add(f);
        }
        writeMarker(to, from, left);
        r.leftForLater = left.size();
        return r;
    }

    public interface IOAction<T> {
        void run(T t) throws IOException;
    }

    /**
     * 09.12.2026: чи вдасться записати нову теку в {@code bootstrap.yml}. Перевіряється до копії гігабайтів: під
     * «Контрольованим доступом» Windows не дає переписати {@code Документи\GummerCraft\bootstrap.yml}. Exe з
     * завантажувачем 2 (і jar без exe) тоді пише {@code %LOCALAPPDATA%\GummerCraft\bootstrap.yml}; старий exe його не
     * читає, тож зі старим exe це глухий кут: лише дозвіл у захисті Windows чи новий лаунчер з сайту.
     */
    public static boolean canSwitch() {
        try {
            BootstrapConfig cfg = com.gummer.launcher.util.BootCfg.get();
            File f = cfg.getFile();
            if (f != null && DataDirCheck.probeWrite(f.getAbsoluteFile().getParentFile())) return true;
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Data dir: bootstrap.yml check failed", e);
        }
        int bs = com.skcraft.launcher.Launcher.bootstrapVersion;
        if (bs != 0 && bs < 2) return false;
        File local = DataDirCheck.localBootstrapFile();
        return local != null && DataDirCheck.probeWrite(local.getParentFile());
    }

    /** Нова тека в {@code bootstrap.yml}. */
    public static void switchBootstrap(File to) throws IOException {
        try {
            BootstrapConfig cfg = com.gummer.launcher.util.BootCfg.get();
            cfg.setWorkingDirectory(to.getAbsoluteFile());
            cfg.save();
        } catch (RuntimeException e) {
            throw new IOException("bootstrap.yml: " + e.getMessage(), e);
        }
    }

    /** Перейти на теку, де вже є дані GummerCraft: докопіювати лише свої дрібні файли, яких там немає (акаунт). */
    public static void useExisting(File base, File target, IOAction<File> switchTo) throws IOException {
        Files.createDirectories(target.toPath()); // «Почати з порожньої теки»: її ще немає (проба 05.12 зловила)
        for (String name : DataDirCheck.CARRY) {
            File src = new File(base, name);
            File dst = new File(target, name);
            if (src.isFile() && !dst.exists()) Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
        }
        switchTo.run(target.getAbsoluteFile());
        log.info("Data dir switched to existing " + target.getAbsolutePath() + " (from " + base.getAbsolutePath() + ")");
    }

    private static void copyTree(Path src, Path dst, long[] done, long total, Progress progress, boolean tolerant) throws IOException {
        final String top = src.getFileName().toString();
        Files.walkFileTree(src, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (progress.cancelled()) throw new Cancelled();
                Files.createDirectories(dst.resolve(src.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (progress.cancelled()) throw new Cancelled();
                Path out = dst.resolve(src.relativize(file).toString());
                try {
                    Files.copy(file, out, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
                    if (CloudFiles.isFile(file, attrs) && Files.size(out) != attrs.size())
                        throw new IOException("size mismatch after copy: " + file);
                } catch (IOException e) {
                    if (!tolerant) throw e;
                    log.log(Level.INFO, "Data dir move: skipped busy " + file, e); // лог, що пишеться зараз
                }
                done[0] += attrs.size();
                progress.update(done[0], total, top, Stage.COPY);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                if (tolerant) return FileVisitResult.CONTINUE;
                throw exc;
            }
        });
    }

    /** Видалити теку чи файл повністю; false, якщо щось лишилось. */
    static boolean deleteTree(File f) {
        if (!f.exists() && !Files.isSymbolicLink(f.toPath())) return true;
        final boolean[] ok = {true};
        try {
            Files.walkFileTree(f.toPath(), new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try {
                        Files.delete(file);
                    } catch (IOException e) {
                        if (!file.toFile().setWritable(true) || !file.toFile().delete()) ok[0] = false;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    ok[0] = false;
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    try {
                        Files.delete(dir);
                    } catch (NoSuchFileException ignored) {
                        // вже немає
                    } catch (DirectoryNotEmptyException e) {
                        ok[0] = false;
                    } catch (IOException e) {
                        ok[0] = false;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            return false;
        }
        return ok[0] && !f.exists();
    }

    /**
     * Шляхи на стару теку в наших json (налаштування, збірки) і в {@code gpu-prefs.txt}: на нову. Звичайно їх там немає
     * (лаунчер тримає відносні), але свою Java гравець міг указати з теки даних.
     */
    static void rewritePaths(File from, File to) {
        List<File> files = new ArrayList<>();
        File[] top = to.listFiles();
        if (top != null) for (File f : top) if (f.isFile() && (f.getName().endsWith(".json") || f.getName().equals("gpu-prefs.txt"))) files.add(f);
        File[] inst = new File(to, "instances").listFiles(File::isDirectory);
        if (inst != null) {
            for (File d : inst) {
                File[] js = d.listFiles((dir, name) -> name.endsWith(".json"));
                if (js != null) files.addAll(Arrays.asList(js));
            }
        }
        String oldRaw = from.getAbsolutePath();
        String newRaw = to.getAbsolutePath();
        String oldJson = oldRaw.replace("\\", "\\\\");
        String newJson = newRaw.replace("\\", "\\\\");
        for (File f : files) {
            if (f.length() > 4L * 1024 * 1024) continue;
            try {
                String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                String t = replacePrefix(replacePrefix(s, oldJson, newJson), oldRaw, newRaw);
                t = replacePrefix(t, oldRaw.replace('\\', '/'), newRaw.replace('\\', '/'));
                if (!t.equals(s)) {
                    Files.write(f.toPath(), t.getBytes(StandardCharsets.UTF_8));
                    log.info("Data dir move: paths rewritten in " + f.getName());
                }
            } catch (IOException | RuntimeException e) {
                log.log(Level.INFO, "Data dir move: could not rewrite " + f, e);
            }
        }
    }

    /** Заміна шляху лише цілим (далі роздільник, лапки, табуляція чи кінець), без регістру літер. */
    static String replacePrefix(String s, String old, String now) {
        Matcher m = Pattern.compile(Pattern.quote(old) + "(?=[\\\\/\"\\t\\r\\n]|$)", Pattern.CASE_INSENSITIVE).matcher(s);
        return m.replaceAll(Matcher.quoteReplacement(now));
    }

    static void writeMarker(File to, File from, List<File> left) throws IOException {
        StringBuilder sb = new StringBuilder(from.getAbsolutePath()).append('\n');
        for (File f : left) sb.append(f.getAbsolutePath()).append('\n');
        Files.write(new File(to, MARKER).toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Наше за назвами, що лишилось у старій теці. Є там збірки: нічого, це вже не порожній залишок. */
    static List<File> leftovers(File old) {
        List<File> out = new ArrayList<>();
        File[] top = old.listFiles();
        // 02.01.2027: тут рахуються і порожні теки, навмисно суворо: за цим списком стара тека видаляється
        String[] inst = new File(old, "instances").list();
        if (top == null || inst != null && inst.length > 0) return out;
        Set<String> ours = new HashSet<>(Arrays.asList(MORE));
        ours.addAll(Arrays.asList(Uninstall.BUILD_ENTRIES));
        ours.addAll(Arrays.asList(Uninstall.OTHER_ENTRIES));
        for (File f : top) {
            String n = f.getName();
            if (!KEEP.contains(n.toLowerCase(Locale.ROOT)) && (ours.contains(n) || OUR_FILE.matcher(n.toLowerCase(Locale.ROOT)).matches())) out.add(f);
        }
        return out;
    }

    /**
     * На старті лаунчера (у фоні): прибрати зі старої теки те, що тримав старий лаунчер, і саму теку, якщо лишилась
     * порожньою (чи лише з {@code bootstrap.yml}, який має лишитись). Позначка зникає, коли все прибрано.
     */
    public static void finishPending(final File base) {
        final File marker = new File(base, MARKER);
        if (!marker.isFile()) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(3000); // старий процес мав закритись
                List<String> lines = Files.readAllLines(marker.toPath(), StandardCharsets.UTF_8);
                if (lines.isEmpty()) {
                    marker.delete();
                    return;
                }
                File old = new File(lines.get(0).trim());
                List<File> left = new ArrayList<>();
                for (String l : lines.subList(1, lines.size())) {
                    if (l.trim().isEmpty()) continue;
                    File f = new File(l.trim());
                    if (ALL.equals(f.getName())) {
                        for (File x : leftovers(old)) if (!deleteTree(x)) left.add(x);
                        continue;
                    }
                    // лише всередині старої теки, нічого поза нею
                    if (!inside(f, old) || inside(f, base) || same(f, base)) continue;
                    if (!deleteTree(f)) left.add(f);
                }
                String[] rest = old.list();
                if (rest != null && rest.length == 0) old.delete();
                if (left.isEmpty()) {
                    marker.delete();
                    log.info("Data dir move: old folder cleaned " + old);
                } else {
                    writeMarker(base, old, left);
                    log.info("Data dir move: " + left.size() + " old items still busy, next start");
                }
            } catch (IOException | InterruptedException | RuntimeException e) {
                log.log(Level.INFO, "Data dir move: cleanup failed", e);
            }
        }, "GummerCraft data dir cleanup");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }
}
