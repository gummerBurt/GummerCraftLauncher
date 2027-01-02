/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.prefs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.Json;

import java.io.File;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Дрібні налаштування інтерфейсу з 1.32 («одразу на сервер», закриті новини) у {@code <тека>/launcher-ui.json}.
 * Окремо від config.json: лаунчер 1.31 падає на невідомих полях config.json, а відкат на 1.31 має лишатись робочим.
 */
public final class LauncherPrefs {

    private static final Logger log = Logger.getLogger(LauncherPrefs.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static File file;
    private static ObjectNode data = MAPPER.createObjectNode();
    /**
     * 17.12.2026 (тест 1.46: два лаунчери одночасно можна, але кожен переписував увесь файл своїм станом, і стан
     * папок одного губився): ключі, які змінив цей процес, і відбиток файлу, який він бачив востаннє. Якщо файл
     * змінив інший лаунчер, перед записом береться його стан і поверх лише свої змінені ключі.
     */
    private static final java.util.Set<String> dirty = new java.util.HashSet<String>();
    private static volatile String seen = "";

    private LauncherPrefs() {
    }

    /** Один раз при старті лаунчера. */
    public static synchronized void init(File baseDir) {
        File f = new File(baseDir, "launcher-ui.json");
        // 29.11.2026: уже прочитано на старті (FancyLauncher, до служб акаунта): вікно лаунчера не перечитує
        if (f.equals(file)) return;
        file = f;
        if (file.isFile()) {
            try {
                Object read = MAPPER.readTree(file);
                if (read instanceof ObjectNode) data = (ObjectNode) read;
                seen = stamp(file);
            } catch (Exception e) {
                log.log(Level.INFO, "launcher-ui.json is unreadable, starting from defaults", e);
            }
        }
    }

    /** 01.01.2027: тека даних переїхала на ходу: далі писати там. Стан у пам'яті повний, тож пишеться весь. */
    public static synchronized void follow(File baseDir) {
        file = new File(baseDir, "launcher-ui.json");
        seen = stamp(file);
        pending = false;
        save();
    }

    /** 16.12.2026: тека лаунчера (де launcher-ui.json): свої картинки столу і значки папок. До init: поточна тека. */
    public static synchronized File baseDir() {
        File d = file == null ? null : file.getAbsoluteFile().getParentFile();
        return d != null ? d : new File(".").getAbsoluteFile();
    }

    public static synchronized String getString(String key, String def) {
        return data.hasNonNull(key) ? data.get(key).asText() : def;
    }

    public static synchronized boolean getBoolean(String key, boolean def) {
        return data.hasNonNull(key) ? data.get(key).asBoolean(def) : def;
    }

    public static synchronized void set(String key, String value) {
        data.put(key, value);
        dirty.add(key);
        save();
    }

    public static synchronized void set(String key, boolean value) {
        data.put(key, value);
        dirty.add(key);
        save();
    }

    private static final Object IO = new Object();
    private static boolean pending, hooked;
    private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft prefs writer");
        t.setDaemon(true);
        return t;
    });

    /**
     * 23.12.2026: запис у фоні. Кожен клік по розділу «Спільноти» писав файл у потоці інтерфейсу (10-30 мс на SSD, а на
     * жорсткому диску чи під антивірусом більше), і це був ривок. Кілька змін поспіль ідуть одним записом; на виході з
     * лаунчера і перед перезапуском дописується {@link #flush}.
     */
    private static void save() {
        if (file == null || pending) return;
        pending = true;
        if (!hooked) {
            hooked = true;
            try {
                Runtime.getRuntime().addShutdownHook(new Thread(LauncherPrefs::flush, "GummerCraft prefs flush"));
            } catch (IllegalStateException e) {
                // лаунчер уже закривається: встигне фоновий запис нижче або ні
            }
        }
        WRITER.execute(LauncherPrefs::flush);
    }

    /** Дописати незбережене зараз. Стан читається під замком класу, а диск поза ним: читачі налаштувань не чекають. */
    public static void flush() {
        synchronized (IO) {
            File to;
            ObjectNode out;
            java.util.Set<String> mine;
            synchronized (LauncherPrefs.class) {
                if (!pending || file == null) return;
                pending = false;
                to = file;
                out = data.deepCopy();
                mine = new java.util.HashSet<String>(dirty);
                dirty.clear();
            }
            try {
                if (to.isFile() && !stamp(to).equals(seen)) {
                    Object read = null;
                    try {
                        read = MAPPER.readTree(to);
                    } catch (Exception e) {
                        // інший лаунчер саме пише або файл зіпсовано: пишемо свій стан, як раніше
                    }
                    if (read instanceof ObjectNode) {
                        ObjectNode disk = (ObjectNode) read;
                        put(out, mine, disk);
                        out = disk;
                        synchronized (LauncherPrefs.class) {
                            ObjectNode now = disk.deepCopy();
                            put(data, dirty, now); // змінене, поки читали файл
                            data = now;
                        }
                    }
                }
                File tmp = new File(to.getParentFile(), to.getName() + ".tmp");
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, out);
                moveOver(tmp, to);
                seen = stamp(to);
            } catch (Exception e) {
                synchronized (LauncherPrefs.class) {
                    dirty.addAll(mine); // наступний запис спробує ще раз
                }
                log.log(Level.INFO, "Could not save launcher-ui.json", e);
            }
        }
    }

    private static void put(ObjectNode from, java.util.Set<String> keys, ObjectNode to) {
        for (String k : keys) {
            if (from.has(k)) to.set(k, from.get(k));
            else to.remove(k);
        }
    }

    /** Замінити файл цілим: інший лаунчер ніколи не прочитає половину запису. */
    private static void moveOver(File tmp, File to) throws java.io.IOException {
        java.io.IOException last = null;
        for (int i = 0; i < 5; i++) {
            try {
                java.nio.file.Files.move(tmp.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                java.nio.file.Files.move(tmp.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.io.IOException e) {
                last = e; // інший лаунчер саме читає файл: Windows не дає його замінити, ще раз
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw last != null ? last : new java.io.IOException("Could not replace " + to);
    }

    private static String stamp(File f) {
        return f.lastModified() + ":" + f.length();
    }

    // ключі
    public static final String QUICK_JOIN = "quickJoin";
    public static final String HIDDEN_NEWS = "hiddenNews";
}
