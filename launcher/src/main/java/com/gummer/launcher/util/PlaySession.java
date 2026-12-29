/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 27.12.2026 (гаммер: «а просто в збірках гравців, не серверних? Там, очевидно, теж факапи?»): час гри додавався до збірки
 * лише після закриття гри, тож сеанс пропадав, якщо лаунчер закрили раніше за гру чи вимкнувся ПК. Тепер поруч зі збіркою
 * лежить {@value #FILE}: рядок на сеанс «початок секунд pid», раз на хвилину. Гра закрилась, рядка немає. Рядок залишився:
 * наступний старт лаунчера дораховує сеанс, а якщо гра досі йде, чекає на її кінець.
 */
@Log
public final class PlaySession {

    public static final String FILE = "gc-playing.txt";
    private static final int TICK_SEC = 60;
    /** Гру запущено за мить до запису «початок»: інший процес з тим самим номером так не збіжиться. */
    private static final long SAME_MS = 2 * 60_000L;
    /** Відкрито два лаунчери: той, що запустив гру, рахує сеанс першим, другий дивиться, чи рядок ще є. */
    private static final long OWNER_FIRST_MS = 5000;

    /** Сеанси, за якими стежить цей лаунчер: «шлях|початок». */
    private static final Set<String> MINE = ConcurrentHashMap.newKeySet();

    private PlaySession() {
    }

    // ------------------------------------------------------------------ гра, запущена цим лаунчером

    /** Гру запущено: далі раз на хвилину записувати, скільки вона йде. */
    public static void started(final Instance instance, final Process process, final long startedAt) {
        final File dir = instance == null ? null : instance.getDir();
        if (dir == null) return;
        MINE.add(key(dir, startedAt));
        final long pid = GameWindow.pid(process);
        put(dir, startedAt, 0, pid);
        daemon(() -> {
            try {
                while (!process.waitFor(TICK_SEC, TimeUnit.SECONDS)) tick(dir, startedAt, pid);
            } catch (InterruptedException e) {
                // лаунчер закривається: останній запис лишається у файлі
            }
        });
    }

    /** Гру закрито: додати її час до збірки. */
    public static void ended(Instance instance, long startedAt) {
        close(instance, startedAt);
        PlayTime.add(instance, System.currentTimeMillis() - startedAt);
    }

    /** Прибрати рядок сеансу. @return чи він ще був: ні, якщо сеанс уже дорахував інший відкритий лаунчер */
    static boolean close(Instance instance, long startedAt) {
        File dir = instance == null ? null : instance.getDir();
        if (dir == null) return false;
        synchronized (PlaySession.class) {
            MINE.remove(key(dir, startedAt));
            List<long[]> left = read(dir);
            if (!left.removeIf(s -> s[0] == startedAt)) return false;
            write(dir, left);
            return true;
        }
    }

    // ------------------------------------------------------------------ сеанси, які пережили лаунчер

    /** Збірку прочитано з диска: дорахувати сеанси, які не встиг дорахувати минулий запуск лаунчера. */
    public static void recover(final Instance instance) {
        final File dir = instance == null ? null : instance.getDir();
        if (dir == null || !new File(dir, FILE).isFile()) return;
        for (final long[] s : read(dir)) {
            if (!MINE.add(key(dir, s[0]))) continue; // цей лаунчер за ним уже стежить
            final WinNT.HANDLE game = running(s[2], s[0]);
            if (game != null) {
                log.info(instance.getName() + ": the game started by the previous launcher is still running");
                daemon(() -> {
                    while (Kernel32.INSTANCE.WaitForSingleObject(game, TICK_SEC * 1000) == 0x102) tick(dir, s[0], s[2]); // WAIT_TIMEOUT
                    Kernel32.INSTANCE.CloseHandle(game);
                    long ms = System.currentTimeMillis() - s[0];
                    try {
                        Thread.sleep(OWNER_FIRST_MS);
                    } catch (InterruptedException e) {
                        return; // рядок лишається, дорахує наступний запуск
                    }
                    Instance now = fresh(instance);
                    if (!close(now, s[0])) return;
                    PlayTime.add(now, ms);
                    com.gummer.launcher.account.PlayingNow.recovered(instance);
                });
                continue;
            }
            long ms = length(s[0], s[1], new File(new File(instance.getContentDir(), "logs"), "latest.log").lastModified());
            log.info(instance.getName() + ": the previous launcher closed before the game, its session is counted now");
            if (!close(instance, s[0])) continue;
            PlayTime.add(instance, ms);
            com.gummer.launcher.account.PlayingNow.recovered(instance);
        }
    }

    /**
     * Скільки тривав сеанс, мс. Останній запис відстає щонайбільше на хвилину, коли ПК вимкнувся, але на весь решту сеансу,
     * коли закрили лаунчер. Гра пише свій лог до кінця, тож він точніший.
     */
    static long length(long startedAt, long savedSec, long logAt) {
        long saved = Math.max(0, savedSec) * 1000L, byLog = logAt - startedAt;
        return byLog > saved && byLog < TimeUnit.DAYS.toMillis(2) ? byLog : saved;
    }

    /** Поки чекали на гру, список збірок могли перечитати: час додається до того, що зараз на диску. */
    private static Instance fresh(Instance instance) {
        com.skcraft.launcher.Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (l != null) {
            for (Instance i : new ArrayList<Instance>(l.getInstances().getInstances())) {
                if (instance.getDir().equals(i.peekDir())) return i;
            }
        }
        return instance;
    }

    /** Гра з цим номером процесу досі йде (Windows), або null. */
    private static WinNT.HANDLE running(long pid, long startedAt) {
        if (pid <= 0 || Environment.getInstance().getPlatform() != Platform.WINDOWS) return null;
        try {
            WinNT.HANDLE h = Kernel32.INSTANCE.OpenProcess(WinNT.SYNCHRONIZE | WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, (int) pid);
            if (h == null) return null;
            WinBase.FILETIME born = new WinBase.FILETIME(), exit = new WinBase.FILETIME(), k = new WinBase.FILETIME(), u = new WinBase.FILETIME();
            if (Kernel32.INSTANCE.GetProcessTimes(h, born, exit, k, u)
                    && Math.abs(born.toDate().getTime() - startedAt) < SAME_MS
                    && Kernel32.INSTANCE.WaitForSingleObject(h, 0) == 0x102) return h;
            Kernel32.INSTANCE.CloseHandle(h);
        } catch (RuntimeException | LinkageError e) {
            log.info("Could not look for the running game: " + e);
        }
        return null;
    }

    // ------------------------------------------------------------------ файл

    private static void tick(File dir, long startedAt, long pid) {
        put(dir, startedAt, (System.currentTimeMillis() - startedAt) / 1000L, pid);
    }

    private static synchronized void put(File dir, long startedAt, long sec, long pid) {
        if (!MINE.contains(key(dir, startedAt)) || !dir.isDirectory()) return; // уже дораховано чи збірку видалено
        List<long[]> all = read(dir);
        all.removeIf(s -> s[0] == startedAt);
        all.add(new long[]{startedAt, sec, pid});
        write(dir, all);
    }

    static List<long[]> read(File dir) {
        List<long[]> out = new ArrayList<long[]>();
        File f = new File(dir, FILE);
        if (!f.isFile()) return out;
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.US_ASCII)) {
                String[] p = line.trim().split(" ");
                if (p.length == 3 && p[0].matches("[0-9]{10,15}") && p[1].matches("[0-9]{1,9}") && p[2].matches("-?[0-9]{1,18}")) {
                    out.add(new long[]{Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2])});
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Could not read " + f + ": " + e); // файл обірвано вимкненням ПК
        }
        return out;
    }

    static void write(File dir, List<long[]> all) {
        File f = new File(dir, FILE);
        try {
            if (all.isEmpty()) {
                Files.deleteIfExists(f.toPath());
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (long[] s : all) sb.append(s[0]).append(' ').append(s[1]).append(' ').append(s[2]).append('\n');
            Files.write(f.toPath(), sb.toString().getBytes(StandardCharsets.US_ASCII));
        } catch (IOException e) {
            log.info("Could not write " + f + ": " + e);
        }
    }

    private static String key(File dir, long startedAt) {
        return dir.getAbsolutePath() + "|" + startedAt;
    }

    private static void daemon(Runnable r) {
        Thread t = new Thread(r, "play time");
        t.setDaemon(true);
        t.start();
    }
}
