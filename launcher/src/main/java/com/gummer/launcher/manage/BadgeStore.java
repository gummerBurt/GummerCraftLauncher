/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * 19.12.2026 (тікет #499, ноутбук з HDD: заставка 7,2 с, з них 2,2 с помічник на 6 збірках і 1297 модах; гаммер: «треба
 * зробити те, що не буде збільшувати запуск лаунчера через більшу кількість збірок»). Значки списку («Проблем: N» і
 * синій «гра з другом») раніше рахувались під заставкою для кожної збірки на кожному старті, тож старт ріс з кількістю
 * збірок і модів. Тепер останні відомі значки лежать у {@code cache/badges.txt}: на старті лише цей файл (один, малий),
 * список одразу зі значками, а справжній перерахунок іде у фоні вже після показу вікна і поправляє, що змінилось.
 * Рядок файлу: {@code проблем<TAB>друг(0/1)<TAB>шлях теки збірки}.
 */
public final class BadgeStore {

    private static final Logger log = Logger.getLogger(BadgeStore.class.getName());
    private static final String FILE = "cache/badges.txt";

    private static volatile File file;
    private static final Map<String, Integer> HELPER = new HashMap<String, Integer>();
    private static final Map<String, Boolean> FRIEND = new HashMap<String, Boolean>();
    private static final Object LOCK = new Object();
    private static final ScheduledExecutorService SAVER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "badge-store");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static ScheduledFuture<?> pending;
    private static boolean dirty;

    private BadgeStore() {
    }

    /** Прочитати збережені значки (один раз на старті) і віддати їх помічнику та «грі з другом». */
    public static void load(File baseDir) {
        if (baseDir == null || file != null) return;
        File f = new File(baseDir, FILE);
        file = f;
        Runtime.getRuntime().addShutdownHook(new Thread(BadgeStore::save, "badge-store-exit"));
        if (!f.isFile()) return;
        long t0 = System.nanoTime();
        int n = 0;
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", 3);
                if (p.length < 3 || p[2].isEmpty()) continue;
                int helper;
                try {
                    helper = Integer.parseInt(p[0]);
                } catch (NumberFormatException e) {
                    continue;
                }
                boolean friend = "1".equals(p[1]);
                synchronized (LOCK) {
                    HELPER.put(p[2], helper);
                    FRIEND.put(p[2], friend);
                }
                BuildDoctor.Badges.seed(p[2], helper);
                FriendReady.seed(p[2], friend);
                n++;
            }
        } catch (IOException | RuntimeException e) {
            log.info("Saved badges ignored: " + e);
            return;
        }
        log.info("Saved badges: " + n + " builds in " + (System.nanoTime() - t0) / 1000000 + " ms");
    }

    /** Помічник порахував збірку. */
    static void helper(String dir, int count) {
        synchronized (LOCK) {
            Integer was = HELPER.put(dir, count);
            if (was != null && was == count) return;
        }
        changed();
    }

    /** «Гра з другом» перевірена. {@code dir}: абсолютний шлях теки збірки. */
    static void friend(String dir, boolean ready) {
        synchronized (LOCK) {
            Boolean was = FRIEND.put(dir, ready);
            if (was != null && was == ready) return;
        }
        changed();
    }

    private static void changed() {
        if (file == null) return;
        synchronized (LOCK) {
            dirty = true;
            if (pending != null) pending.cancel(false);
            pending = SAVER.schedule(BadgeStore::save, 3, TimeUnit.SECONDS);
        }
    }

    static void save() {
        File f = file;
        if (f == null) return;
        List<String> lines = new ArrayList<String>();
        synchronized (LOCK) {
            if (!dirty) return;
            dirty = false;
            java.util.Set<String> dirs = new java.util.TreeSet<String>(HELPER.keySet());
            dirs.addAll(FRIEND.keySet());
            for (String d : dirs) {
                if (!new File(d).isDirectory()) continue; // збірку видалено
                Integer h = HELPER.get(d);
                Boolean fr = FRIEND.get(d);
                lines.add((h == null ? 0 : h) + "\t" + (fr != null && fr ? "1" : "0") + "\t" + d);
            }
        }
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
        File tmp = new File(dir, f.getName() + ".tmp");
        try {
            Files.write(tmp.toPath(), lines, StandardCharsets.UTF_8);
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.fine("Badges not saved: " + e);
        }
    }
}
