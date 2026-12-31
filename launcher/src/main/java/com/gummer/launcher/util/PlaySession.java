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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 27.12.2026 (гаммер: «а просто в збірках гравців, не серверних? Там, очевидно, теж факапи?»): час гри додавався до збірки
 * лише після закриття гри, тож сеанс пропадав, якщо лаунчер закрили раніше за гру чи вимкнувся ПК. Тепер поруч зі збіркою
 * лежить {@value #FILE}: рядок на сеанс «початок секунд pid акаунт», раз на хвилину. Гра закрилась, рядка немає. Рядок залишився:
 * наступний старт лаунчера дораховує сеанс, а якщо гра досі йде, чекає на її кінець.
 */
@Log
public final class PlaySession {

    public static final String FILE = "gc-playing.txt";
    private static final int TICK_SEC = 60;
    private static final String NOBODY = "-";
    /** Гру запущено за мить до запису «початок»: інший процес з тим самим номером так не збіжиться. */
    private static final long SAME_MS = 2 * 60_000L;
    /** Відкрито два лаунчери: той, що запустив гру, рахує сеанс першим, другий дивиться, чи рядок ще є. */
    private static final long OWNER_FIRST_MS = 5000;

    /** Сеанси, за якими стежить цей лаунчер: «шлях|початок». */
    private static final java.util.Map<String, String> MINE = new ConcurrentHashMap<String, String>();

    /** Як часто дивитись, чи не закрився лаунчер, який стежив за грою. */
    private static final int OWNER_SEC = Integer.getInteger("gummer.owner.sec", 5);
    /** Ігри, за якими стежить саме цей лаунчер: номер процесу -> замок. */
    private static final java.util.Map<Long, java.nio.channels.FileChannel> OWNED = new ConcurrentHashMap<Long, java.nio.channels.FileChannel>();

    /** Рядок файла. {@code who}: Акаунт ГК, який був у лаунчері на старті гри, порожній: без входу. */
    static final class Saved {
        final long at, sec, pid;
        final String who;

        Saved(long at, long sec, long pid, String who) {
            this.at = at;
            this.sec = sec;
            this.pid = pid;
            this.who = who;
        }
    }

    private PlaySession() {
    }

    // ------------------------------------------------------------------ гра, запущена цим лаунчером

    /** Гру запущено: далі раз на хвилину записувати, скільки вона йде. */
    public static void started(final Instance instance, final Process process, final long startedAt) {
        final File dir = instance == null ? null : instance.getDir();
        if (dir == null) return;
        MINE.put(key(dir, startedAt), com.gummer.launcher.account.ServerAccount.savedNick());
        final long pid = GameWindow.pid(process);
        own(pid);
        put(dir, startedAt, 0, pid);
        daemon(() -> {
            com.gummer.launcher.account.Awards.gameStarted(instance); // 29.12.2026: скільки драконів уже було до цієї гри
            try {
                while (!process.waitFor(TICK_SEC, TimeUnit.SECONDS)) tick(dir, startedAt, pid);
                disown(pid);
            } catch (InterruptedException e) {
                // лаунчер закривається: останній запис лишається у файлі
            }
        });
    }

    /** Гру закрито: додати її час до збірки. */
    public static void ended(Instance instance, long startedAt) {
        String who = instance == null || instance.getDir() == null ? null : MINE.get(key(instance.getDir(), startedAt));
        close(instance, startedAt);
        if (who == null) who = com.gummer.launcher.account.ServerAccount.savedNick();
        PlayTime.add(instance, System.currentTimeMillis() - startedAt, who);
        com.gummer.launcher.account.Awards.gameEnded(instance, who);
    }

    /** Прибрати рядок сеансу. @return чи він ще був: ні, якщо сеанс уже дорахував інший відкритий лаунчер */
    static boolean close(Instance instance, long startedAt) {
        File dir = instance == null ? null : instance.getDir();
        if (dir == null) return false;
        synchronized (PlaySession.class) {
            MINE.remove(key(dir, startedAt));
            List<Saved> left = read(dir);
            if (!left.removeIf(s -> s.at == startedAt)) return false;
            write(dir, left);
            return true;
        }
    }

    // ------------------------------------------------------------------ сеанси, які пережили лаунчер

    /** Збірку прочитано з диска: дорахувати сеанси, які не встиг дорахувати минулий запуск лаунчера. */
    public static void recover(final Instance instance) {
        final File dir = instance == null ? null : instance.getDir();
        if (dir == null || !new File(dir, FILE).isFile()) return;
        for (final Saved s : read(dir)) {
            if (MINE.putIfAbsent(key(dir, s.at), s.who) != null) continue; // цей лаунчер за ним уже стежить
            final WinNT.HANDLE game = running(s.pid, s.at);
            if (game != null) {
                log.info(instance.getName() + ": the game started by the previous launcher is still running");
                daemon(() -> {
                    boolean mine = false;
                    long told = System.currentTimeMillis();
                    while (Kernel32.INSTANCE.WaitForSingleObject(game, OWNER_SEC * 1000) == 0x102) { // WAIT_TIMEOUT
                        if (!mine && own(s.pid)) {
                            mine = true;
                            back(fresh(instance), s, game);
                        }
                        if (System.currentTimeMillis() - told < TICK_SEC * 1000L) continue;
                        told = System.currentTimeMillis();
                        tick(dir, s.at, s.pid);
                    }
                    if (mine) over(fresh(instance), s);
                    Kernel32.INSTANCE.CloseHandle(game);
                    long ms = System.currentTimeMillis() - s.at;
                    try {
                        Thread.sleep(OWNER_FIRST_MS);
                    } catch (InterruptedException e) {
                        return; // рядок лишається, дорахує наступний запуск
                    }
                    Instance now = fresh(instance);
                    if (!close(now, s.at)) return;
                    PlayTime.add(now, ms, s.who);
                    com.gummer.launcher.account.Awards.gameEnded(now, s.who);
                    com.gummer.launcher.account.PlayingNow.recovered(instance);
                });
                continue;
            }
            long ms = length(s.at, s.sec, new File(new File(instance.getContentDir(), "logs"), "latest.log").lastModified());
            log.info(instance.getName() + ": the previous launcher closed before the game, its session is counted now");
            if (!close(instance, s.at)) continue;
            PlayTime.add(instance, ms, s.who);
            com.gummer.launcher.account.Awards.gameEnded(instance, s.who);
            com.gummer.launcher.account.PlayingNow.recovered(instance);
        }
    }

    /**
     * 31.12.2026 (гаммер: «перевір і виправ»): лаунчер перезапустили посеред гри, і новий про гру нічого не знав: друзі
     * губили адресу світу, «Пустити» нікого не пускало, збірка вважалась вільною. Тепер новий лаунчер продовжує з того
     * самого місця. Лише один лаунчер: поки живий той, що запустив гру, другий не втручається ({@link #own}).
     */
    private static void back(Instance instance, Saved s, final WinNT.HANDLE game) {
        log.info(instance.getName() + ": this launcher now looks after the running game");
        Uninstall.RUNNING_GAMES.incrementAndGet();
        Uninstall.RUNNING_BUILDS.add(instance.getName());
        RunningGame.started(s, s.pid, instance, s.at);
        com.gummer.launcher.discord.DiscordPresence.gameStarted(instance, s.at);
        com.gummer.launcher.account.PlayingNow.resumed(instance);
        com.gummer.launcher.lan.LanAgent.resumed(instance);
        com.gummer.launcher.account.WorldWatch.resume(() -> RunningGame.byPid(s.pid) != null, instance, s.at);
    }

    private static void over(Instance instance, Saved s) {
        RunningGame.ended(s);
        Uninstall.RUNNING_GAMES.decrementAndGet();
        Uninstall.RUNNING_BUILDS.remove(instance.getName());
        com.gummer.launcher.discord.DiscordPresence.gameEnded();
        com.gummer.launcher.account.PlayingNow.over();
        disown(s.pid);
    }

    private static File lock(long pid) {
        return new File(System.getProperty("java.io.tmpdir"), "gummer-game-" + pid + ".lock");
    }

    /** Стежити за цією грою. Замок знімає сама система, коли лаунчер закрився, навіть силою. @return false: стежить інший лаунчер */
    static boolean own(long pid) {
        if (pid <= 0) return false;
        if (OWNED.containsKey(pid)) return true;
        java.nio.channels.FileChannel c = null;
        try {
            c = java.nio.channels.FileChannel.open(lock(pid).toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
            if (c.tryLock() != null) {
                OWNED.put(pid, c);
                return true;
            }
        } catch (IOException | RuntimeException e) {
            log.info("Could not look for the launcher of the game: " + e);
        }
        close(c);
        return false;
    }

    static void disown(long pid) {
        java.nio.channels.FileChannel c = OWNED.remove(pid);
        if (c == null) return;
        close(c);
        lock(pid).delete();
    }

    private static void close(java.nio.channels.FileChannel c) {
        try {
            if (c != null) c.close();
        } catch (IOException e) {
            // замок зніме система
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
        String who = MINE.get(key(dir, startedAt));
        if (who == null || !dir.isDirectory()) return; // уже дораховано чи збірку видалено
        List<Saved> all = read(dir);
        all.removeIf(s -> s.at == startedAt);
        all.add(new Saved(startedAt, sec, pid, who));
        write(dir, all);
    }

    static List<Saved> read(File dir) {
        List<Saved> out = new ArrayList<Saved>();
        File f = new File(dir, FILE);
        if (!f.isFile()) return out;
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.US_ASCII)) {
                String[] p = line.trim().split(" ");
                if ((p.length == 3 || p.length == 4) && p[0].matches("[0-9]{10,15}") && p[1].matches("[0-9]{1,9}") && p[2].matches("-?[0-9]{1,18}")) {
                    // три слова: рядок лаунчера до 1.48.9, акаунта в ньому ще немає
                    String who = p.length == 3 ? com.gummer.launcher.account.ServerAccount.savedNick() : p[3].equals(NOBODY) ? "" : java.net.URLDecoder.decode(p[3], "UTF-8");
                    out.add(new Saved(Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2]), who));
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Could not read " + f + ": " + e); // файл обірвано вимкненням ПК
        }
        return out;
    }

    static void write(File dir, List<Saved> all) {
        File f = new File(dir, FILE);
        try {
            if (all.isEmpty()) {
                Files.deleteIfExists(f.toPath());
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (Saved s : all) {
                sb.append(s.at).append(' ').append(s.sec).append(' ').append(s.pid).append(' ')
                        .append(s.who.isEmpty() ? NOBODY : java.net.URLEncoder.encode(s.who, "UTF-8")).append('\n');
            }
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
