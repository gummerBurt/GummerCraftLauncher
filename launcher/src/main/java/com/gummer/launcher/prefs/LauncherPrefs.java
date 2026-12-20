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
    private static String seen = "";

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

    private static void save() {
        if (file == null) return;
        try {
            if (file.isFile() && !stamp(file).equals(seen)) {
                Object read = null;
                try {
                    read = MAPPER.readTree(file);
                } catch (Exception e) {
                    // інший лаунчер саме пише або файл зіпсовано: пишемо свій стан, як раніше
                }
                if (read instanceof ObjectNode) {
                    ObjectNode disk = (ObjectNode) read;
                    for (String k : dirty) {
                        if (data.has(k)) disk.set(k, data.get(k));
                        else disk.remove(k);
                    }
                    data = disk;
                }
            }
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, data);
            moveOver(tmp, file);
            seen = stamp(file);
            dirty.clear();
        } catch (Exception e) {
            log.log(Level.INFO, "Could not save launcher-ui.json", e);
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
