/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.crash.CrashAnalyzer;
import com.gummer.launcher.util.GameWindow;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.OfflineSession;
import com.skcraft.launcher.launch.LaunchProcessHandler;
import com.skcraft.launcher.launch.Runner;
import org.apache.commons.io.FileUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 01.12.2026: пробний запуск «Помічника» (крок 4 плану, власник: «давай, пробуй сам»). Після «Лагодити збірку» лаунчер
 * сам запускає збірку у фоні і чекає головного меню гри, потім закриває гру.
 * <p>
 * Як: той самий {@link Runner}, що і «Запуск», у режимі проби ({@link Runner#setTrial}: без вікон перед запуском, без
 * швидкого входу у світ чи на сервер, без «Гри з другом»), з офлайн-входом «Player»: до меню акаунт не потрібен, а
 * так проба не відкриває вибір акаунта і не оновлює вхід Microsoft. Вікно гри відсувається за край екрана
 * ({@link GameWindow}). Вивід гри (stdout і stderr) читається наживо.
 * <p>
 * Ознака меню: {@code Sound engine started}. Звуковий рушій гра вмикає в самому кінці першого завантаження ресурсів,
 * одразу перед головним меню; так пишуть усі версії 1.7-26.x, з Forge, NeoForge, Fabric і Quilt (моди вантажаться
 * раніше, тож падіння мода буде до цього рядка). Без звукового пристрою рядка немає, тоді ознака: завантаження атласу
 * текстур ({@code -atlas}) після помилки OpenAL. Після ознаки ще {@link #SETTLE_MS}: гра жива, отже меню. Без жодної ознаки
 * до таймауту чесно «не вдалося перевірити».
 */
public final class TrialLaunch {

    private static final Logger log = Logger.getLogger(TrialLaunch.class.getName());
    /** Скільки гра має прожити після ознаки меню. */
    static final long SETTLE_MS = 4000;
    /** Вивід гри, який тримаємо для розбору вильоту (хвіст). */
    private static final int MAX_CONSOLE = 1024 * 1024;

    public enum Outcome {
        /** Гра дійшла до головного меню. */
        MENU,
        /** Гра закрилась сама до меню (виліт). */
        CRASH,
        /** Ознаки меню не було за відведений час: не вдалося перевірити. */
        TIMEOUT,
        /** Гравець натиснув «Пропустити». */
        SKIPPED,
        /** Гра не запустилась (немає файлів, Java, інша помилка лаунчера). */
        ERROR,
        /** Гра вже запущена: дві разом не запускаємо. */
        BUSY
    }

    public static final class Result {
        public Outcome outcome;
        /** Розбір вильоту (CRASH), або null. */
        public CrashAnalyzer.Diagnosis crash;
        /** Текст помилки (ERROR). */
        public String error;
        /** Скільки тривала проба, с. */
        public int seconds;
        public int exitCode;

        @Override
        public String toString() {
            return outcome + " in " + seconds + " s" + (crash != null ? " (" + crash.key + ")" : "") + (error != null ? ": " + error : "");
        }
    }

    private TrialLaunch() {
    }

    /** Скільки чекати меню, с: 2 хв плюс 1,5 с на мод, не більше 15 хв (великий модпак вантажиться 3-5 хв). */
    public static int timeoutSeconds(Instance instance) {
        int mods = 0;
        try {
            for (InstanceMods.Mod m : InstanceMods.list(instance)) if (m.enabled) mods++;
        } catch (RuntimeException ignored) {
            // без списку модів: як для ванілі
        }
        return Math.min(15 * 60, 120 + mods * 3 / 2);
    }

    /**
     * Запустити і дочекатись меню чи вильоту. Блокує (до {@link #timeoutSeconds}); не з потоку інтерфейсу.
     * {@code tick}: щосекунди, скільки секунд минуло; {@code skip}: true, щоб зупинити пробу.
     */
    public static Result run(Launcher launcher, Instance instance, IntConsumer tick, BooleanSupplier skip) {
        Result res = new Result();
        long t0 = System.currentTimeMillis();
        if (com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0) {
            res.outcome = Outcome.BUSY;
            return res;
        }
        File extractDir = launcher.createExtractDir();
        Process p = null;
        Thread guard = null;
        com.gummer.launcher.util.Uninstall.RUNNING_GAMES.incrementAndGet();
        try {
            Runner runner = new Runner(launcher, instance, new OfflineSession("Player"), extractDir, null);
            runner.setTrial(true);
            try {
                p = runner.call();
            } catch (Exception e) {
                log.log(Level.INFO, "Trial launch of " + instance.getName() + " did not start", e);
                res.outcome = Outcome.ERROR;
                res.error = e.getLocalizedMessage() != null ? e.getLocalizedMessage() : e.toString();
                return res;
            }
            final long started = System.currentTimeMillis();
            final long pid = GameWindow.pid(p);
            // лаунчер закрили під час проби: гра за краєм екрана не має лишитись висіти
            final Process game = p;
            guard = new Thread(() -> {
                if (game.isAlive()) game.destroyForcibly();
            }, "GummerCraft trial launch guard");
            Runtime.getRuntime().addShutdownHook(guard);
            log.info("Trial launch of " + instance.getName() + ": pid " + pid + ", waiting up to " + timeoutSeconds(instance) + " s for the main menu");
            final Watch w = new Watch();
            Charset cs = Charset.defaultCharset();
            reader(p.getInputStream(), cs, w, "out");
            reader(p.getErrorStream(), cs, w, "err");
            long limit = started + timeoutSeconds(instance) * 1000L;
            int lastTick = -1;
            while (true) {
                long now = System.currentTimeMillis();
                int sec = (int) ((now - started) / 1000);
                if (sec != lastTick && tick != null) {
                    lastTick = sec;
                    tick.accept(sec);
                }
                if (w.menuAt == 0 && GameWindow.hide(pid) > 0) log.info("Trial: game window moved off screen at " + sec + " s");
                if (!p.isAlive()) {
                    w.drain(p);
                    res.exitCode = p.exitValue();
                    // ознака меню вже була: гра закрилась після неї (рідко, але це не виліт до меню)
                    if (w.menuAt > 0) {
                        res.outcome = Outcome.MENU;
                    } else {
                        crashed(res, instance, started, w);
                    }
                    break;
                }
                // гра стала на своєму вікні помилки: далі чекати нічого
                if (w.stuckAt > 0 && w.menuAt == 0 && now - w.stuckAt >= 2000) {
                    stop(p);
                    w.drain(p);
                    res.exitCode = 1;
                    crashed(res, instance, started, w);
                    break;
                }
                if (w.menuAt > 0 && now - w.menuAt >= SETTLE_MS) {
                    res.outcome = Outcome.MENU;
                    break;
                }
                if (skip != null && skip.getAsBoolean()) {
                    res.outcome = Outcome.SKIPPED;
                    break;
                }
                if (now > limit) {
                    res.outcome = Outcome.TIMEOUT;
                    break;
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    res.outcome = Outcome.SKIPPED;
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (res.outcome == Outcome.MENU) {
                // меню є: відмітка старого вильоту більше не правда, і моди цієї збірки вже «перевірені» (RecentMods)
                BuildDoctor.gameEnded(instance, started, 0, null);
                com.gummer.launcher.crash.RecentMods.markOk(instance, started);
            }
            return res;
        } finally {
            if (p != null) stop(p);
            if (guard != null) {
                try {
                    Runtime.getRuntime().removeShutdownHook(guard);
                } catch (IllegalStateException ignored) {
                    // лаунчер уже закривається: хук сам закриє гру
                }
            }
            com.gummer.launcher.util.Uninstall.RUNNING_GAMES.decrementAndGet();
            // Windows ще кілька секунд тримає DLL закритої гри (OpenAL, lwjgl)
            for (int i = 0; i < 20; i++) {
                try {
                    FileUtils.deleteDirectory(extractDir);
                    break;
                } catch (IOException e) {
                    if (i == 19) log.info("Trial: extract dir not removed: " + e);
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            res.seconds = (int) ((System.currentTimeMillis() - t0) / 1000);
            log.info("Trial launch of " + instance.getName() + ": " + res);
        }
    }

    /** Виліт до меню: вивід у game-console.log, розбір, відмітка вильоту для помічника (як після звичайної гри). */
    private static void crashed(Result res, Instance instance, long started, Watch w) {
        res.outcome = Outcome.CRASH;
        int code = res.exitCode == 0 ? 1 : res.exitCode;
        String console = w.text();
        LaunchProcessHandler.saveConsole(instance, console, code);
        try {
            res.crash = CrashAnalyzer.analyze(instance, started, console, code);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Trial crash analysis failed", e);
        }
        BuildDoctor.gameEnded(instance, started, code, res.crash != null ? res.crash.key : null);
    }

    /** Закрити гру з усіма її дочірніми процесами і дочекатись. */
    static void stop(Process p) {
        if (!p.isAlive()) return;
        try {
            // Java 9+: дочірні процеси (рідко, але деякі моди запускають свої)
            Object h = Process.class.getMethod("toHandle").invoke(p);
            Object desc = h.getClass().getMethod("descendants").invoke(h);
            ((java.util.stream.Stream<?>) desc).forEach(c -> {
                try {
                    c.getClass().getMethod("destroyForcibly").invoke(c);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // уже закрився
                }
            });
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Java 8
        }
        p.destroyForcibly();
        try {
            if (!p.waitFor(10, TimeUnit.SECONDS)) log.warning("Trial: the game process did not stop in 10 s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ вивід гри

    /** Що прочитано з виводу гри (два потоки пишуть сюди). */
    static final class Watch {
        private final StringBuilder console = new StringBuilder();
        volatile long menuAt;
        /** Коли з'явилась ознака «гра стала на помилці» ({@link #isStuck}), 0 якщо ні. */
        volatile long stuckAt;
        private boolean noSound;
        private Thread[] readers = new Thread[0];

        synchronized void line(String s) {
            console.append(s).append('\n');
            if (console.length() > MAX_CONSOLE) console.delete(0, console.length() - MAX_CONSOLE);
            if (menuAt > 0) return;
            if (stuckAt == 0 && isStuck(s)) {
                stuckAt = System.currentTimeMillis();
                log.info("Trial: the game stopped on an error: " + s.trim());
                return;
            }
            if (isMenu(s)) {
                menuAt = System.currentTimeMillis();
                log.info("Trial: main menu sign: " + s.trim());
                return;
            }
            String l = s.toLowerCase(Locale.ROOT);
            if (l.contains("openal") && (l.contains("fail") || l.contains("error") || l.contains("unable"))) noSound = true;
            if (noSound && l.contains("-atlas")) {
                menuAt = System.currentTimeMillis();
                log.info("Trial: no sound device, main menu sign: " + s.trim());
            }
        }

        synchronized String text() {
            return console.toString();
        }

        synchronized void add(Thread t) {
            Thread[] a = java.util.Arrays.copyOf(readers, readers.length + 1);
            a[readers.length] = t;
            readers = a;
        }

        /** Після закриття гри дочитати хвіст виводу (до 2 с). */
        void drain(Process p) {
            Thread[] r;
            synchronized (this) {
                r = readers;
            }
            for (Thread t : r) {
                try {
                    t.join(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    /** Рядок виводу, що означає «гра дійшла до головного меню». */
    static boolean isMenu(String line) {
        return line.contains("Sound engine started");
    }

    /**
     * Рядок, після якого гра вже не дійде до меню, хоч і не закриється сама: Fabric при несумісних модах відкриває своє
     * вікно «Incompatible mods found» і чекає гравця; Forge і NeoForge при помилці модів вантажать гру далі (і звук теж,
     * тож {@link #isMenu} сам по собі збрехав би), але замість меню показують екран помилок завантаження модів. Рядки
     * перевірено пробою 01.12.2026 (NeoForge 1.21.1: мод вимагає відсутній мод).
     */
    static boolean isStuck(String line) {
        return line.contains("Incompatible mods found!") || line.contains("Incompatible mod set!")
                || line.contains("to a broken mod state") || line.contains("Error during pre-loading phase")
                || line.contains("Missing or unsupported mandatory dependencies");
    }

    private static void reader(final InputStream in, final Charset cs, final Watch w, String name) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, cs))) {
                String s;
                while ((s = r.readLine()) != null) w.line(s);
            } catch (IOException ignored) {
                // процес закрито
            }
        }, "GummerCraft trial launch " + name);
        t.setDaemon(true);
        w.add(t);
        t.start();
    }
}
