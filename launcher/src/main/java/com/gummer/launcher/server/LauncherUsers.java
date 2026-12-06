/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.util.Json;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 06.12.2026: скільки людей користується лаунчером («Користувачів лаунчера від травня 2026 року: N»), щоб новий гравець
 * бачив, що лаунчером справді користуються. Число рахує Jarvis з журналу CDN (різні адреси, що зверталися до CDN
 * лаунчером, з 01.05.2026) і кладе у маленький публічний файл {@code {"users": N, ...}}: лише одне число, без адрес і ніків.
 * <p>
 * Файл читається один раз за запуск, у фоні. Останнє вдале число лежить у {@code <тека даних>/launcher/users-count.txt},
 * щоб рядок був на місці з першого кадру, а не з'являвся посеред роботи (не старше 30 днів). Числа немає (офлайн,
 * помилка, файлу ще немає на сервері): {@link #get()} дає -1, і рядок не показується зовсім.
 * <p>
 * Адреса: {@code launcherUsersUrl} у launcher.properties; для проб її замінює {@code -Dgummer.launcherUsersUrl=...}
 * (адреса або шлях до заглушки того самого формату на диску).
 */
public final class LauncherUsers {

    private static final long CACHE_MAX_AGE_MS = 30L * 24 * 3600 * 1000;

    private static volatile int count = -1;
    private static boolean started;
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();

    private LauncherUsers() {
    }

    /** Число користувачів або -1, якщо його немає. */
    public static int get() {
        return count;
    }

    /** Слухач зміни числа (кличеться з фонового потоку; інтерфейс сам переходить у свій потік). */
    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    /**
     * Почати (один раз за процес): число з диска одразу, свіже з мережі у фоні.
     *
     * @param dataDir тека даних лаунчера (може бути null: тоді без кешу на диску)
     * @param url     адреса файлу з числом; порожня - нічого не робити
     */
    public static synchronized void start(final File dataDir, String url) {
        if (started) return;
        started = true;
        String override = System.getProperty("gummer.launcherUsersUrl");
        final String src = (override != null && !override.trim().isEmpty() ? override : url == null ? "" : url).trim();
        if (src.isEmpty()) return;
        final File cache = dataDir == null ? null : new File(new File(dataDir, "launcher"), "users-count.txt");
        int cached = readCache(cache);
        if (cached > 0) count = cached;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                int n = fetch(src);
                if (n <= 0) return;
                writeCache(cache, n);
                if (n != count) {
                    count = n;
                    for (Runnable r : listeners) {
                        try {
                            r.run();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }, "launcher-users");
        t.setDaemon(true);
        t.start();
    }

    /** Число з файлу або -1. Розбирає лише поле users (ціле, більше нуля). */
    static int fetch(String src) {
        URLConnection c = null;
        try {
            File local = src.contains("://") ? null : new File(src);     // проби: шлях до заглушки на диску
            c = (local != null ? local.toURI().toURL() : new URL(src)).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "GummerCraftLauncher");
            if (c instanceof HttpURLConnection && ((HttpURLConnection) c).getResponseCode() != 200) return -1;
            try (InputStream in = c.getInputStream()) {
                return parse(Json.newMapper().readTree(in));
            }
        } catch (Exception e) {
            return -1;
        } finally {
            if (c instanceof HttpURLConnection) ((HttpURLConnection) c).disconnect();
        }
    }

    static int parse(JsonNode root) {
        JsonNode u = root == null ? null : root.get("users");
        if (u == null || !u.canConvertToInt()) return -1;
        int n = u.asInt();
        return n > 0 ? n : -1;
    }

    private static int readCache(File f) {
        try {
            if (f == null || !f.isFile() || System.currentTimeMillis() - f.lastModified() > CACHE_MAX_AGE_MS) return -1;
            int n = Integer.parseInt(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim());
            return n > 0 ? n : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    private static void writeCache(File f, int n) {
        try {
            if (f == null) return;
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
            Files.write(f.toPath(), String.valueOf(n).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }
}
