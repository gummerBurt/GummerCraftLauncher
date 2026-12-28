/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.launch;

import com.google.common.base.Function;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProcessConsoleFrame;
import com.skcraft.launcher.swing.MessageLog;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.Getter;
import lombok.NonNull;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.InvocationTargetException;
import java.util.Objects;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Handles post-process creation during launch.
 */
@Log
public class LaunchProcessHandler implements Function<Process, ProcessConsoleFrame> {

    private static final int CONSOLE_NUM_LINES = 10000;

    private final Launcher launcher;
    private ProcessConsoleFrame consoleFrame;
    @Getter
    private final Image trayErrorIcon = SwingHelper.createImage(Launcher.class, "ui/notification/error.png");;

    /** 1.32: пак, що запущено (для розбору вильоту), або null. */
    private final com.skcraft.launcher.Instance instance;

    public LaunchProcessHandler(@NonNull Launcher launcher) {
        this(launcher, null);
    }

    /** 14.11.2026: вікно лаунчера, з якого запущено гру (власник вікна «Гра закрилась з помилкою»), або null. */
    private final Window owner;

    public LaunchProcessHandler(@NonNull Launcher launcher, com.skcraft.launcher.Instance instance) {
        this(launcher, instance, null);
    }

    /** 07.12.2026 (тікет #294): нік офлайн-акаунта, з яким запущено саме цю гру; null для акаунта Microsoft. */
    private final String offlineNick;

    public LaunchProcessHandler(@NonNull Launcher launcher, com.skcraft.launcher.Instance instance, Window owner) {
        this(launcher, instance, owner, null);
    }

    public LaunchProcessHandler(@NonNull Launcher launcher, com.skcraft.launcher.Instance instance, Window owner, String offlineNick) {
        this.launcher = launcher;
        this.instance = instance;
        this.owner = owner;
        this.offlineNick = offlineNick;
    }

    /** Файл з виводом гри (stdout і stderr) останнього запуску, у теці збірки поруч з instance.json, не в теці гри. */
    public static final String CONSOLE_FILE = "game-console.log";

    /**
     * 07.12.2026 (тікет #127): коли почався останній запуск гри цієї збірки (мілісекунди, у теці збірки). За ним
     * {@code SupportService} докладає crash-звіт і hs_err лише з останнього запуску: до звіту про відключення 26.11 пішов
     * crash від 23.11, і аналізатор порадив «перевстановити». Час створення latest.log не годиться: Windows переносить
     * старий час створення на файл з тим самим ім'ям, створений протягом 15 с (тунелювання імен).
     */
    public static final String STARTED_FILE = "last-launch.txt";

    /** Час старту останнього запуску гри збірки, 0 якщо невідомо (збірку з цим лаунчером ще не запускали). */
    public static long lastStarted(java.io.File instanceDir) {
        java.io.File f = new java.io.File(instanceDir, STARTED_FILE);
        if (!f.isFile()) return 0;
        try {
            return Long.parseLong(new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim());
        } catch (java.io.IOException | NumberFormatException e) {
            return 0;
        }
    }

    private static void markStarted(java.io.File instanceDir, long at) {
        try {
            java.nio.file.Files.write(new java.io.File(instanceDir, STARTED_FILE).toPath(),
                    String.valueOf(at).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        } catch (java.io.IOException | RuntimeException e) {
            log.log(Level.FINE, "Cannot write " + STARTED_FILE, e);
        }
    }
    private static final int CONSOLE_FILE_MAX_CHARS = 512 * 1024;

    /** Гра дійшла до екрана помилок модів (ознаки ті самі, що в пробному запуску і статистиці «modfail»). */
    static boolean stuckOnModErrors(String console) {
        if (console == null || console.isEmpty()) return false;
        for (String line : console.split("\n")) {
            if (com.gummer.launcher.manage.PreLaunchCheck.gameStuckLine(line)) return true;
        }
        return false;
    }

    private void saveConsole(String console, int exitCode) {
        saveConsole(instance, console, exitCode);
    }

    /** 01.12.2026: і для пробного запуску помічника (той самий файл, той самий розбір вильоту). */
    public static void saveConsole(com.skcraft.launcher.Instance instance, String console, int exitCode) {
        if (instance == null || instance.getDir() == null) return;
        try {
            String text = console == null ? "" : console;
            if (text.length() > CONSOLE_FILE_MAX_CHARS) text = text.substring(text.length() - CONSOLE_FILE_MAX_CHARS);
            String head = "# GummerCraft Launcher: game console, exit code " + exitCode + ", "
                    + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date()) + "\n";
            java.nio.file.Files.write(new java.io.File(instance.getDir(), CONSOLE_FILE).toPath(),
                    (head + text).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException | RuntimeException e) {
            log.log(Level.INFO, "Could not save the game console", e);
        }
    }

    @Override
    public ProcessConsoleFrame apply(final Process process) {
        log.info("Watching process " + process);
        final long startedAt = System.currentTimeMillis();
        if (instance != null && instance.getDir() != null) markStarted(instance.getDir(), startedAt);
        // 1.36.3: поки гра йде, кнопки видалення в налаштуваннях відмовляють
        com.gummer.launcher.util.Uninstall.RUNNING_GAMES.incrementAndGet();
        com.gummer.launcher.util.Uninstall.RUNNING_BUILDS.add(instance.getName());
        // 21.11.2026: статус у Discord «у грі: <збірка>»
        com.gummer.launcher.discord.DiscordPresence.gameStarted(instance, startedAt);
        // 29.11.2026: друзі бачать «Грає на Main (1.21)» чи «Грає в «Назва»»
        com.gummer.launcher.account.PlayingNow.started(instance);
        com.gummer.launcher.util.PlaySession.started(instance, process, startedAt); // 27.12.2026: час не губиться, якщо лаунчер закрити
        // 21.12.2026: спільнота поверх гри (комбінація клавіш): чиє вікно зараз на передньому плані
        com.gummer.launcher.util.RunningGame.started(process, instance);

        try {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    consoleFrame = new ProcessConsoleFrame(CONSOLE_NUM_LINES, launcher.getConfig().isConsoleUseColors());
                    consoleFrame.setProcess(process);
                    if (launcher.getConfig().isShowConsole()) {
                        consoleFrame.setVisible(true);
                    } else {
                        consoleFrame.showSplash();
                    }
                    MessageLog messageLog = consoleFrame.getMessageLog();
                    messageLog.consume(process.getInputStream());
                    //messageLog.consume(process.getErrorStream());
                    messageLog.consume(process.getErrorStream(), Color.RED);
                }
            });

            // 1.33: звіт про відключення з кнопки на екрані відключення гри (наші моди пишуть файл у теку гри)
            startDisconnectReportWatcher(process, startedAt);
            // 29.11.2026: друзі бачать адресу мого світу (e4all / e4mc), поки він відкритий
            com.gummer.launcher.account.WorldWatch.watch(process, instance, startedAt);

            // Wait for the process to end
            process.waitFor();
        } catch (InterruptedException e) {
            // Orphan process
            consoleFrame.setVisible(true); // auto-open console on failure
        } catch (InvocationTargetException e) {
            consoleFrame.setVisible(true); // auto-open console on failure
            log.log(Level.WARNING, "Unexpected failure", e);
        }

        com.gummer.launcher.util.RunningGame.ended(process);
        com.gummer.launcher.util.Uninstall.RUNNING_GAMES.decrementAndGet();
        com.gummer.launcher.util.Uninstall.RUNNING_BUILDS.remove(instance.getName());
        // 29.11.2026: час гри збірки (власник: «писати, скільки гравець на якій збірці зіграв», лише новий час)
        com.gummer.launcher.util.PlaySession.ended(instance, startedAt);
        com.gummer.launcher.discord.DiscordPresence.gameEnded();
        com.gummer.launcher.account.PlayingNow.ended();
        log.info("Process ended, re-showing launcher...");
        // 1.36.2: мова чи розмір інтерфейсу, змінені гравцем у грі, стають уподобанням для нових збірок
        if (instance != null) com.gummer.launcher.vanilla.GamePrefs.afterGame(launcher.getBaseDir(), instance);
        // 1.33: кнопку могли натиснути за мить до закриття гри
        checkDisconnectReport();

        // 1.32: розбір вильоту (поза EDT: читає звіти про збій і логи)
        int exit = 0;
        try {
            exit = process.exitValue();
        } catch (IllegalThreadStateException ignored) {
        }
        String console = "";
        try {
            console = consoleFrame != null ? consoleFrame.getMessageLog().textAfterExit(2000L) : "";
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Could not read the game console", e);
        }
        // 03.12.2026 (тікет #196): гра впала з необробленою помилкою в головному потоці, а процес закрився з кодом 0
        // (Forge 1.20.1, коли не вдалось записати навіть звіт про збій). Це виліт, як у пробному запуску помічника
        if (exit == 0 && instance != null && com.gummer.launcher.crash.CrashAnalyzer.silentCrash(console)) {
            log.info("Game exited with code 0 after an uncaught exception in its main thread: treated as a crash");
            exit = 1;
        }
        // 04.12.2026 (тікет #232): гра записала звіт про виліт (Not Enough Crashes показав свій екран), а вийшла з кодом 0
        // 07.12.2026 (тікет #300): крім звіту через хрестик вікна: гравець закрив гру сам, вона лише довго закривалась
        final boolean closedByPlayer = exit == 0 && instance != null
                && com.gummer.launcher.crash.CrashAnalyzer.closedByPlayer(instance, startedAt);
        if (closedByPlayer) log.info("The player closed the game window, the game took more than 15 s to stop: not a crash");
        if (exit == 0 && instance != null && !closedByPlayer && com.gummer.launcher.crash.CrashAnalyzer.reportedCrash(console)) {
            log.info("Game exited with code 0 after it saved a crash report: treated as a crash");
            exit = 1;
        }
        // 18.12.2026 (тікет #485): Windows закрила процес помилкою вже після звичайного виходу з гри
        if (instance != null && com.gummer.launcher.crash.CrashAnalyzer.diedAfterQuit(instance, startedAt, console, exit)) {
            log.info("Game exited with code " + exit + " after a normal quit (Stopping!), no crash report: not a crash");
            exit = 0;
        }
        // 23.12.2026 (тікет #560): комп'ютер вимикався, і гру закрила Windows. Це не виліт і не чисте закриття
        final int realExit = exit;
        final boolean byWindows = instance != null && com.gummer.launcher.crash.CrashAnalyzer.closedByWindows(instance, startedAt, exit);
        if (byWindows) {
            log.info("Windows closed the game (shutdown or sign-out, code " + exit + "): not a crash");
            exit = 0;
        }
        final int exitCode = exit;
        // 25.11.2026 (тікет #111): гра, що падає до старту свого логу (код 1, без logs/latest.log і crash-report),
        // лишала звернення без тексту помилки: він був лише у вікні «Консоль». Хвіст консолі цього запуску кладемо в теку
        // збірки, SupportService додає його до звернення як game-console.log.
        saveConsole(console, realExit);
        // 25.11.2026: збірка закрилась без помилки: моди, що з'являться після цього, вважатимуться новими (RecentMods)
        com.gummer.launcher.crash.CrashAnalyzer.Diagnosis diagnosis = closedByPlayer
                ? com.gummer.launcher.crash.CrashAnalyzer.closedWhileLoading(instance, startedAt) : null;
        // 13.12.2026 (гаммер, «Тест завантажувача 3»: «в модах нам кажуть про мез конфіг, а помічник мовчить»): гра
        // зупинилась на екрані помилок модів («Mod jei requires mezz_config»), а гравець натиснув «Вийти з гри», тож код
        // 0. Раніше це вважалось чистим закриттям: відмітку вильоту прибирало, і «Помічник» казав «все добре»
        final boolean modFail = exitCode == 0 && instance != null && diagnosis == null && stuckOnModErrors(console);
        if (modFail) log.info("Game closed from the mod loading error screen: counted as a failed launch");
        // 19.12.2026 (тест 66, гаммер: «вікна вильоту не було»): після екрана помилок модів і «Вийти з гри» причину ніхто не
        // розбирав, хоча вона та сама, що при вильоті (мод прибитий до версії модлоадера, битий файл мода). Розбираємо, і
        // якщо причина конкретна, показуємо те саме вікно з кнопками «Вимкнути» та «Оновити»
        if (modFail) {
            try {
                com.gummer.launcher.crash.CrashAnalyzer.Diagnosis d = com.gummer.launcher.crash.CrashAnalyzer.analyze(instance, startedAt, console, 1);
                if (d != null && !"unknown".equals(d.key)) {
                    com.gummer.launcher.crash.CrashAnalyzer.lookForUpdate(instance, d);
                    diagnosis = d;
                    log.info("Mod loading error screen, diagnosis: " + d.key);
                }
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Crash analysis of the mod loading error screen failed", e);
            }
        }
        // 24.12.2026 (тікет #626): світ «завантажувався» без кінця через помилку мода, гравець закрив гру сам (код 0), і
        // лаунчер вважав це чистим закриттям: «Помічник» казав «проблем немає»
        com.gummer.launcher.crash.CrashAnalyzer.Diagnosis stuckWorld = null;
        if (exitCode == 0 && instance != null && !modFail && !byWindows && !instance.isHorizon()) {
            try {
                stuckWorld = com.gummer.launcher.crash.CrashAnalyzer.worldStuck(instance, console, null);
                if (stuckWorld != null) {
                    com.gummer.launcher.crash.CrashAnalyzer.lookForUpdate(instance, stuckWorld);
                    diagnosis = stuckWorld;
                    log.info("The world never loaded because of a mod error: " + stuckWorld.modName);
                }
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "World loading check failed", e);
            }
        }
        final boolean worldStuck = stuckWorld != null;
        if (exitCode == 0 && instance != null && diagnosis == null && !modFail && !byWindows) com.gummer.launcher.crash.RecentMods.markOk(instance, startedAt);
        if (exitCode != 0 && instance != null) {
            try {
                diagnosis = com.gummer.launcher.crash.CrashAnalyzer.analyze(instance, startedAt, console, exitCode);
                // 03.12.2026 (тікет #200): мод A не вбудувався в B: чи є новіша A (мережа, тут фоновий потік)
                com.gummer.launcher.crash.CrashAnalyzer.lookForUpdate(instance, diagnosis);
                log.info("Game exited with code " + exitCode + ", crash diagnosis: " + diagnosis.key);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Crash analysis failed", e);
            }
        }
        final com.gummer.launcher.crash.CrashAnalyzer.Diagnosis crash = diagnosis;
        // 04.12.2026 (тікети #204, #205): зависла під час виходу, світ збережено: для «Помічника» і нових модів як чисте закриття
        final boolean exitHang = com.gummer.launcher.crash.CrashAnalyzer.onExit(crash); // 23.12.2026 (тікет #600): і виліт уже на виході
        if (exitHang) com.gummer.launcher.crash.RecentMods.markOk(instance, startedAt);
        // 01.12.2026: відмітка вильоту для «Помічника» («Проблем: N», рядок про останній виліт); чисте закриття прибирає
        if (instance != null && !byWindows) com.gummer.launcher.manage.BuildDoctor.gameEnded(instance, startedAt, exitHang ? 0 : modFail || worldStuck ? 1 : exitCode,
                crash != null ? crash.key : modFail ? "modfail" : null);
        // 02.12.2026: анонімна статистика «що казала перевірка перед запуском і чим скінчилась гра» (HelperStats)
        com.gummer.launcher.stats.HelperStats.gameEnded(launcher, instance, startedAt, worldStuck ? 1 : exitCode, console, crash);

        // 16.12.2026 (тікет #453): Horizon оновлюється сам, і після цього частина модів може не завантажитись
        if (instance != null && instance.isHorizon()) {
            try {
                final java.util.List<String> lost = com.gummer.launcher.horizon.HorizonCompat.afterGame(launcher.getBaseDir(), instance.getContentDir());
                if (!lost.isEmpty()) {
                    log.info("Horizon mods this build refuses: " + lost);
                    final javax.swing.Timer later = new javax.swing.Timer(1500, e -> com.gummer.launcher.popup.ShowNotification.showNotification(null,
                            LaunchProcessHandler.class, com.gummer.launcher.popup.Notification.Type.WARNING,
                            com.skcraft.launcher.util.SharedLocale.tr("hmods.lostToast", String.join(", ", lost))));
                    later.setRepeats(false);
                    later.start();
                }
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Horizon mod check after the game failed", e);
            }
        }

        // Restore the launcher
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (consoleFrame != null) {
                    consoleFrame.setProcess(null);

                    // show client console on minecraft crash
                    if (crash != null) {
                        // 1.32: замість голої консолі вікно з причиною і що робити; консоль за кнопкою
                        final ProcessConsoleFrame frame = consoleFrame;
                        // 14.11.2026: власник = вікно лаунчера. Лаунчер з'являється після цього вікна (gameClosed іде
                        // слідом), і без власника перекривав його; вікно з власником Windows тримає над ним
                        com.gummer.launcher.crash.CrashDialog.launcher = launcher;
                        com.gummer.launcher.crash.CrashDialog.show(owner, instance, crash, () -> {
                            frame.setVisible(true);
                            frame.setTitle(tr("splash.client.crashed"));
                            frame.setIconImage(getTrayErrorIcon());
                            frame.toFront();
                        });
                    } else if (!launcher.getConfig().isShowConsole() && process != null && exitCode != 0) {
                        consoleFrame.setVisible(true);
                        consoleFrame.setLocationRelativeTo(null);
                        consoleFrame.setLocation(5, 5);
                        consoleFrame.setTitle(tr("splash.client.crashed"));
                        consoleFrame.setIconImage(getTrayErrorIcon());
                        consoleFrame.setAutoRequestFocus(true);
                        consoleFrame.requestFocus();
                    }

                    // hide splash on client process exit
                    if (consoleFrame.isSplashVisible()) {
                        consoleFrame.hideSplash();
                    }

                    // 21.11.2026: фокус лише у видиму консоль; невидима забирала його в лаунчера (сірий екран у gamescope)
                    if (consoleFrame.isShowing()) consoleFrame.requestFocus();
                }
            }
        });

        return consoleFrame;
    }

    /** Як часто, поки гра запущена, перевіряти файл звіту про відключення. */
    private static final long REPORT_POLL_MS = 2000L;

    /**
     * 28.12.2026 (гаммер: «воно дуже довго не зявляється»): чекати до {@link #REPORT_POLL_MS}, але прокинутись одразу, щойно
     * гра записала звіт (подія від Windows, а не часті перевірки). {@code news} null: лише чекати. Гра закрилась: одразу
     * далі, щоб не тримати її теку.
     */
    private static void awaitReport(Process process, java.nio.file.WatchService news) throws InterruptedException {
        long until = System.nanoTime() + REPORT_POLL_MS * 1000000L, left;
        while ((left = until - System.nanoTime()) > 0 && process.isAlive()) {
            long step = Math.min(left, 250000000L);
            if (news == null) {
                Thread.sleep(step / 1000000L + 1);
                continue;
            }
            java.nio.file.WatchKey k = news.poll(step, java.util.concurrent.TimeUnit.NANOSECONDS);
            if (k == null) continue;
            boolean report = false;
            for (java.nio.file.WatchEvent<?> e : k.pollEvents()) {
                report |= com.gummer.launcher.support.DisconnectReport.FILE_NAME.equals(String.valueOf(e.context()));
            }
            if (!k.reset()) news = null;
            if (report) {
                Thread.sleep(80); // мод дописує файл
                return;
            }
        }
    }

    private static java.nio.file.WatchService watchFolder(java.io.File dir) {
        java.nio.file.WatchService s = null;
        try {
            s = dir.toPath().getFileSystem().newWatchService();
            dir.toPath().register(s, java.nio.file.StandardWatchEventKinds.ENTRY_CREATE, java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY);
            return s;
        } catch (java.io.IOException | RuntimeException e) {
            log.log(Level.INFO, "No folder events for " + dir + ", checking every " + REPORT_POLL_MS + " ms: " + e);
            close(s);
            return null;
        }
    }

    private static void close(java.nio.file.WatchService s) {
        try {
            if (s != null) s.close();
        } catch (java.io.IOException ignored) {
            // вже закрито
        }
    }

    // ------------------------------------------------------------------ запитання під час гри

    /**
     * 28.12.2026 (гаммер: «без альттабу це не побачити»): вікно, над яким показати запитання. Гравець у грі: оверлей, що
     * відкривається сам; інакше вікно лаунчера, як раніше.
     */
    private Window over() {
        com.gummer.launcher.ui.UiHooks.GameWindows g = com.gummer.launcher.ui.UiHooks.gameWindows;
        Window w = g == null ? null : g.over();
        return w != null ? w : owner;
    }

    /** Запитання разом з усім, що після нього: далі гравець повертається в гру (якщо оверлей відкрився лише заради цього). */
    private static void inGame(final Runnable r) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } finally {
                    com.gummer.launcher.ui.UiHooks.GameWindows g = com.gummer.launcher.ui.UiHooks.gameWindows;
                    if (g != null) g.done();
                }
            }
        });
    }

    private static boolean gameInFront() {
        try {
            return com.gummer.launcher.util.GameScreen.supported() && com.gummer.launcher.util.RunningGame.byPid(
                    com.gummer.launcher.util.GameScreen.pidOf(com.gummer.launcher.util.GameScreen.foreground())) != null;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Діалог для {@code pane} над {@link #over()}; оверлей вимкнено, а гра попереду: сам діалог стає поверх неї. */
    private javax.swing.JDialog dialog(JOptionPane pane, String title) {
        Window over = over();
        final javax.swing.JDialog d = pane.createDialog(over, title);
        if (over == owner && gameInFront()) {
            d.setAlwaysOnTop(true);
            d.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowOpened(java.awt.event.WindowEvent e) {
                    try {
                        com.gummer.launcher.util.GameScreen.force(new com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getComponentPointer(d)));
                    } catch (RuntimeException | LinkageError x) {
                        log.log(Level.FINE, "Could not bring the question to the front", x);
                    }
                }
            });
        }
        return d;
    }

    private void tell(Object text, String title, int type) {
        javax.swing.JDialog d = dialog(new JOptionPane(text, type), title);
        d.setVisible(true);
        d.dispose();
    }

    /** Номер натиснутої кнопки або -1, як {@code JOptionPane.showOptionDialog}. */
    private int ask(Object text, String title, Object[] options, Object first) {
        JOptionPane pane = new JOptionPane(text, JOptionPane.INFORMATION_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, first);
        javax.swing.JDialog d = dialog(pane, title);
        pane.selectInitialValue();
        d.setVisible(true);
        d.dispose();
        return java.util.Arrays.asList(options).indexOf(pane.getValue());
    }

    /** Введений текст або null, якщо вікно закрили. */
    private String askText(Object text, String title, String now) {
        JOptionPane pane = new JOptionPane(text, JOptionPane.INFORMATION_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
        pane.setWantsInput(true);
        pane.setInitialSelectionValue(now);
        javax.swing.JDialog d = dialog(pane, title);
        pane.selectInitialValue();
        d.setVisible(true);
        d.dispose();
        Object v = pane.getInputValue();
        return v == JOptionPane.UNINITIALIZED_VALUE || v == null ? null : v.toString();
    }

    /**
     * 1.33 (13.11.2026): поки гра працює, чекає в теці гри на файл
     * {@link com.gummer.launcher.support.DisconnectReport#FILE_NAME} (його пише кнопка «Надіслати звіт у техпідтримку» з GummerVibe
     * чи міні-мода Fabric) і відкриває форму підтримки. Потік фоновий і сам завершується разом з грою.
     */
    private void startDisconnectReportWatcher(final Process process, final long startedAt) {
        if (instance == null) return;
        final java.io.File gameLog = new java.io.File(new java.io.File(instance.getContentDir(), "logs"), "latest.log");
        Thread t = new Thread(new Runnable() {
            boolean portHintShown;
            boolean stuckShown;

            @Override
            public void run() {
                java.nio.file.WatchService news = watchFolder(instance.getContentDir());
                try {
                    while (process.isAlive()) {
                        checkDisconnectReport();
                        if (!portHintShown) portHintShown = checkPortOnly(gameLog, startedAt);
                        if (!stuckShown) stuckShown = checkWorldStuck(process, gameLog, startedAt);
                        awaitReport(process, news);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    close(news);
                }
            }
        }, "Disconnect report watcher");
        t.setDaemon(true);
        t.start();
    }

    /** Скільки світ має не завантажуватись після помилки, перш ніж сказати про це. */
    private static final long STUCK_MS = 10_000L;
    /** Кінець лога, у якому шукаємо помилку завантаження світу. */
    private static final int STUCK_TAIL = 256 * 1024;
    private long stuckLogLen = -1;
    private long stuckSince;

    /**
     * 24.12.2026 (тікет #626): світ не завантажиться ніколи, бо мод впав на кліку «Створити світ», а гра далі показує
     * завантаження. Кажемо про це ще під час гри, раз за запуск; «Закрити гру» веде до звичайного вікна причини з
     * кнопками «Оновити» та «Вимкнути». Потік стеження, true: вже показано.
     */
    private boolean checkWorldStuck(final Process process, java.io.File gameLog, long startedAt) {
        if (instance.isHorizon() || !gameLog.isFile() || gameLog.lastModified() < startedAt - 2000L) return false;
        long now = System.currentTimeMillis();
        long len = gameLog.length();
        final String tail;
        if (len != stuckLogLen) {
            stuckLogLen = len;
            tail = readTail(gameLog, STUCK_TAIL);
            if (com.gummer.launcher.crash.CrashAnalyzer.worldStuck(instance, tail, null) == null) stuckSince = 0;
            else if (stuckSince == 0) stuckSince = now;
        } else {
            tail = null;
        }
        if (stuckSince == 0 || now - stuckSince < STUCK_MS) return false;
        com.gummer.launcher.crash.CrashAnalyzer.Diagnosis d = com.gummer.launcher.crash.CrashAnalyzer.worldStuck(instance,
                tail != null ? tail : readTail(gameLog, STUCK_TAIL), null);
        if (d == null) return false;
        log.info("The world is stuck loading because of a mod error: " + d.modName + ", telling the player");
        final String text = d.modName != null ? tr("worldStuck.live.text", d.modName) : tr("worldStuck.live.textNoMod");
        inGame(new Runnable() {
            @Override
            public void run() {
                if (!process.isAlive()) return;
                Object[] options = {tr("worldStuck.live.close"), tr("worldStuck.live.wait")};
                JOptionPane pane = new JOptionPane(text, JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, options[0]);
                final javax.swing.JDialog dialog = dialog(pane, tr("worldStuck.live.title"));
                dialog.setAlwaysOnTop(true); // гра на передньому плані
                javax.swing.Timer gone = new javax.swing.Timer(1000, e -> {
                    if (!process.isAlive()) dialog.dispose();
                });
                gone.start();
                dialog.setVisible(true);
                gone.stop();
                dialog.dispose();
                if (options[0].equals(pane.getValue()) && process.isAlive()) {
                    log.info("The player closes the game from the stuck world window");
                    process.destroy();
                }
            }
        });
        return true;
    }

    private static String readTail(java.io.File f, int max) {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
            long len = raf.length();
            byte[] buf = new byte[(int) Math.min(len, max)];
            raf.seek(len - buf.length);
            raf.readFully(buf);
            return new String(buf, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }

    /** Скільки байтів {@code latest.log} уже переглянуто на адресу з самих цифр (лише потік стеження). */
    private long portLogPos = -1;
    /** 09.12.2026 (тікет #315): у цьому запуску було підключення до світу в локальній мережі. */
    private boolean lanSeen;
    /** 20.12.2026 (тікети #524-#527): вікно про регістр ніка в цьому запуску вже показано. */
    private volatile boolean nickCaseShown;

    /**
     * 30.11.2026 (тікет #174): гравець ввів у «Пряме підключення» лише порт з чату (54778) без адреси, гра пише «Невідомий
     * хост», а кнопку звіту на цьому екрані часто не натискають. Читаємо новий хвіст {@code latest.log} (як WorldWatch: старий
     * лог минулого запуску пропускаємо) і раз за запуск пояснюємо, що потрібна адреса. true, якщо підказку показано.
     */
    private boolean checkPortOnly(java.io.File gameLog, long startedAt) {
        if (!gameLog.isFile() || gameLog.lastModified() < startedAt - 2000L) return false;
        long len = gameLog.length();
        if (portLogPos < 0 || len < portLogPos) portLogPos = 0;
        if (len == portLogPos) return false;
        long from = Math.max(portLogPos, len - (1 << 20));
        String chunk;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(gameLog, "r")) {
            byte[] buf = new byte[(int) (len - from)];
            raf.seek(from);
            raf.readFully(buf);
            chunk = new String(buf, java.nio.charset.StandardCharsets.ISO_8859_1);
        } catch (java.io.IOException e) {
            return false;
        }
        int nl = chunk.lastIndexOf('\n');
        if (nl < 0) return false;
        portLogPos = from + nl + 1;
        // 09.12.2026 (тікет #315): друг закрив свій світ (LAN), і гостя відключило: пояснити, що це не помилка
        final String text = chunk.substring(0, nl + 1);
        final String host = com.gummer.launcher.support.DisconnectReport.lanHostLeft(text, lanSeen);
        lanSeen |= com.gummer.launcher.support.DisconnectReport.lanConnect(text);
        if (host != null) {
            log.info("Disconnected from a LAN world right after its host " + host + " left, showing the hint");
            inGame(new Runnable() {
                @Override
                public void run() {
                    tell(tr("disconnect.lanHostLeft.text", host), tr("disconnect.lanHostLeft.title"),
                            JOptionPane.INFORMATION_MESSAGE);
                }
            });
        }
        // 20.12.2026 (тікети #524-#527): сервер не пустив нік через великі літери: запропонувати «Перейменувати»
        if (!nickCaseShown && offlineNick != null) {
            final com.gummer.launcher.support.DisconnectReport kick =
                    com.gummer.launcher.support.DisconnectReport.wrongCaseInLog(instance.getContentDir(), text, offlineNick);
            // 24.12.2026 (тікет #650): тексту відмови в лозі немає, але нік і так інший, ніж зареєстрований
            final String saved = kick == null && text.contains("Connecting to ") ? savedNick() : null;
            final com.gummer.launcher.support.DisconnectReport silent = kick != null ? null
                    : com.gummer.launcher.support.DisconnectReport.savedCaseInLog(text, saved, offlineNick);
            if (kick != null || silent != null) {
                nickCaseShown = true;
                log.info("The server refuses the nickname because of its letter case: " + (kick != null ? kick : silent));
                inGame(new Runnable() {
                    @Override
                    public void run() {
                        if (kick != null) showWrongCaseNick(kick, kick.wrongCaseNick());
                        else showWrongCaseNick(silent, new String[]{saved, offlineNick});
                    }
                });
            }
        }
        final String port = com.gummer.launcher.support.DisconnectReport.portOnlyConnect(chunk.substring(0, nl + 1));
        if (port == null) {
            // 07.12.2026 (тікет #278): та сама підказка для адреси з комою замість крапки («mc,rpmserver.com»)
            final String comma = com.gummer.launcher.support.DisconnectReport.commaConnect(chunk.substring(0, nl + 1));
            if (comma == null) {
                // 07.12.2026 (тікет #294): гра не пустила у світ чи на сервер через нік з кирилицею. Лише коли такий нік
                // саме в цього запуску: той самий рядок буває в лозі хоста через друга з кирилицею чи в чаті
                if (offlineNick == null || com.gummer.launcher.account.GameNick.gameSafe(offlineNick)
                        || !chunk.substring(0, nl + 1).contains(com.gummer.launcher.account.GameNick.REJECTED)) return false;
                log.info("The game rejected the nickname (invalid characters), offering to add an account with another one");
                inGame(new Runnable() {
                    @Override
                    public void run() {
                        showBadNick("disconnect.badNick.textLocal");
                    }
                });
                return true;
            }
            log.info("The game tried to connect to an address with a comma " + comma + ", showing the address hint");
            inGame(new Runnable() {
                @Override
                public void run() {
                    showCommaHint(comma);
                }
            });
            return true;
        }
        log.info("The game tried to connect to a bare port " + port + ", showing the address hint");
        inGame(new Runnable() {
            @Override
            public void run() {
                showPortOnlyHint(port);
            }
        });
        return true;
    }

    private void showPortOnlyHint(String port) {
        final com.gummer.launcher.ui.UiHooks.InstanceAction friend = com.gummer.launcher.ui.UiHooks.friendPlay;
        if (friend != null && instance != null) {
            Object[] options = {tr("disconnect.portOnly.friend"), tr("disconnect.portOnly.ok")};
            int choice = ask(tr("disconnect.portOnly.text", port), tr("disconnect.portOnly.title"), options, options[1]);
            if (choice == 0) friend.run(over(), instance);
        } else {
            tell(tr("disconnect.portOnly.text", port), tr("disconnect.portOnly.title"),
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /**
     * 07.12.2026 (тікет #278): адреса з комою замість крапки. Підказка з правильною адресою і кнопкою «Скопіювати»,
     * без звернення в підтримку: сервер тут ні до чого, гравець помилився в адресі.
     */
    private void showCommaHint(String address) {
        String a = address.endsWith(":25565") ? address.substring(0, address.length() - 6) : address;
        final String fixed = com.gummer.launcher.support.DisconnectReport.commaFixed(a);
        if (fixed == null) return;
        Object[] options = {tr("disconnect.comma.copy", fixed), tr("disconnect.comma.ok")};
        int choice = ask(tr("disconnect.comma.text", a, fixed), tr("disconnect.comma.title"), options, options[0]);
        if (choice == 0) {
            try {
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new java.awt.datatransfer.StringSelection(fixed), null);
            } catch (RuntimeException e) {
                log.log(java.util.logging.Level.FINE, "Clipboard is not available", e);
            }
        }
    }

    /**
     * 30.11.2026 (тікет #167): AuthMe не пустив «danik», бо зареєстровано «Danik». Якщо в лаунчері є локальний акаунт з
     * ніком гравця, пропонуємо його перейменувати; акаунт Microsoft перейменувати не можна, тоді лише пояснення.
     */
    private void showWrongCaseNick(com.gummer.launcher.support.DisconnectReport report, String[] nicks) {
        final String right = nicks[0], wrong = nicks[1];
        com.skcraft.launcher.auth.AccountList accounts = launcher.getAccounts();
        com.skcraft.launcher.auth.SavedSession local = null;
        for (int i = 0; i < accounts.getSize(); i++) {
            com.skcraft.launcher.auth.SavedSession s = accounts.getElementAt(i);
            if (s.getType() == com.skcraft.launcher.auth.UserType.LEGACY && wrong.equals(s.getUsername())) {
                local = s;
                break;
            }
        }
        // чужий сервер: наша підтримка там нічого не змінить
        com.gummer.launcher.ui.UiHooks.Support support = report.isOurServer() ? com.gummer.launcher.ui.UiHooks.support : null;
        if (local == null && !report.isOurServer()) return;
        String text = tr(local != null ? "disconnect.nickCase.textLocal" : "disconnect.nickCase.text", right, wrong);
        String renameLabel = tr("disconnect.nickCase.rename", right), supportLabel = tr("disconnect.nickCase.support");
        java.util.List<Object> options = new java.util.ArrayList<>();
        if (local != null) options.add(renameLabel);
        if (support != null) options.add(supportLabel);
        options.add(tr("disconnect.nickCase.ok"));
        Object[] opts = options.toArray();
        int choice = ask(text, tr("disconnect.nickCase.title"), opts, opts[0]);
        if (choice < 0 || choice >= opts.length) return;
        Object picked = opts[choice];
        if (local != null && picked == renameLabel) {
            renameLocal(local, right);
            tell(tr("disconnect.nickCase.renamed", right), tr("disconnect.nickCase.title"),
                    JOptionPane.INFORMATION_MESSAGE);
        } else if (support != null && picked == supportLabel) {
            support.open(over(), report.topic(), report.text());
        }
    }

    /**
     * 07.12.2026 (тікет #294): гра написала «Invalid characters in username». Пропонуємо нік латиницею і додаємо акаунт з
     * ним поруч (нагорі списку). Старий акаунт не чіпаємо: StalDayZ і версії до 1.17.1 кирилицю пускають, а привати, речі,
     * донат і пароль на сервері прив'язані до старого ніка. Там, де гра відмовила, даних зі старим ніком і не було.
     */
    private void showBadNick(String text) {
        String title = tr("disconnect.badNick.title");
        String hint = com.gummer.launcher.account.GameNick.suggest(offlineNick);
        String name = hint != null ? hint : "";
        while (true) {
            String answer = askText(tr(text, offlineNick), title, name);
            if (answer == null) return;
            name = answer.trim();
            if (com.gummer.launcher.account.GameNick.validNew(name)) break;
            tell(tr("loginOffline.badNick"), title, JOptionPane.ERROR_MESSAGE);
        }
        com.skcraft.launcher.auth.AccountList accounts = launcher.getAccounts();
        com.skcraft.launcher.auth.SavedSession added = new com.skcraft.launcher.auth.OfflineSession(name).toSavedSession();
        accounts.update(added); // такий уже є: лишається один
        accounts.moveToTop(added);
        com.skcraft.launcher.persistence.Persistence.commitAndForget(accounts);
        log.info("Local account " + name + " added next to " + offlineNick);
        tell(tr("disconnect.badNick.added", name), title, JOptionPane.INFORMATION_MESSAGE);
    }

    /** Локальний акаунт з новим ніком на тому ж місці списку; якщо акаунт з таким ніком уже є, лише піднімаємо його вгору. */
    private void renameLocal(com.skcraft.launcher.auth.SavedSession old, String name) {
        com.skcraft.launcher.auth.AccountList accounts = launcher.getAccounts();
        com.skcraft.launcher.auth.SavedSession renamed = new com.skcraft.launcher.auth.OfflineSession(name).toSavedSession();
        boolean exists = false;
        for (int i = 0; i < accounts.getSize(); i++) {
            com.skcraft.launcher.auth.SavedSession s = accounts.getElementAt(i);
            if (s.getType() == com.skcraft.launcher.auth.UserType.LEGACY && name.equals(s.getUsername())) exists = true;
        }
        if (!exists) accounts.replace(old, renamed);
        accounts.moveToTop(renamed);
        com.skcraft.launcher.persistence.Persistence.commitAndForget(accounts);
        log.info("Local account " + old.getUsername() + " renamed to " + name + (exists ? " (already existed, moved up)" : ""));
    }

    /** Вікно нового пароля (лаунчер увійшов у цей акаунт) замість звернення; false, якщо не вийшло. */
    private boolean newPassword(String nick) {
        com.gummer.launcher.ui.UiHooks.NewPassword h = com.gummer.launcher.ui.UiHooks.newPassword;
        try {
            return h != null && h.open(over(), nick);
        } catch (RuntimeException e) {
            log.log(java.util.logging.Level.WARNING, "New password window failed", e);
            return false;
        }
    }

    /** Нік акаунта ГаммерКрафту, в який увійшов лаунчер, так, як його зареєстровано, або null. */
    private static String savedNick() {
        com.gummer.launcher.account.ServerAccount.Login login = com.gummer.launcher.account.ServerAccount.saved();
        return login == null ? null : login.nick;
    }

    private void checkDisconnectReport() {
        if (instance == null) return;
        final com.gummer.launcher.support.DisconnectReport report =
                com.gummer.launcher.support.DisconnectReport.take(instance.getContentDir());
        if (report == null) return;
        log.info("Disconnect report from the game: " + report);
        inGame(new Runnable() {
            @Override
            public void run() {
                com.gummer.launcher.ui.UiHooks.Support support = com.gummer.launcher.ui.UiHooks.support;
                String[] nicks = report.wrongCaseNick();
                if (nicks == null && !report.isPassword() && !nickCaseShown) {
                    nicks = com.gummer.launcher.support.DisconnectReport.savedCase(report.server, savedNick(), offlineNick);
                }
                if (nicks != null) {
                    nickCaseShown = true;
                    showWrongCaseNick(report, nicks);
                } else if (com.gummer.launcher.support.DisconnectReport.isPortOnly(report.server)) {
                    showPortOnlyHint(report.server.replace(":25565", ""));
                } else if (com.gummer.launcher.support.DisconnectReport.commaFixed(report.server) != null) {
                    showCommaHint(report.server);
                } else if (report.isBadNick() && offlineNick != null && !com.gummer.launcher.account.GameNick.gameSafe(offlineNick)) {
                    // 27.12.2026 (тікет #714): сервер не пустив нік з кирилицею: одразу новий нік, а не звернення
                    showBadNick(report.isOurServer() ? "disconnect.badNick.textServer" : "disconnect.badNick.textLocal");
                } else if (report.isStillIn()) {
                    // 24.12.2026 (тікет #631): спершу «зачекай», звернення лише на кнопку
                    String text = tr("disconnect.stillIn.text"), title = tr("disconnect.stillIn.title");
                    if (support == null) {
                        tell(text, title, JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        Object[] options = {tr("disconnect.authTimeout.support"), tr("disconnect.foreign.ok")};
                        int choice = ask(text, title, options, options[1]);
                        if (choice == 0) support.open(over(), report.topic(), report.text());
                    }
                } else if (report.isPacketTooBig()) {
                    // 09.12.2026 (тікет #314): пакет понад 2 МБ, порада Packet Fixer обом; звернення до нас лише на кнопку
                    String text = tr("disconnect.packetBig.text", report.server.isEmpty() ? "?" : report.server);
                    if (support == null) {
                        tell(text, tr("disconnect.packetBig.title"), JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        Object[] options = {tr("disconnect.authTimeout.support"), tr("disconnect.foreign.ok")};
                        int choice = ask(text, tr("disconnect.packetBig.title"), options, options[1]);
                        if (choice == 0) support.open(over(), report.topic(), report.text());
                    }
                } else if (report.isCorruptStream()) {
                    // 09.12.2026 (тікет #127): пакети від сервера дійшли зіпсованими: пояснення і порада змінити шлях до
                    // сервера (WARP), звернення до нас лише на окрему кнопку
                    String text = tr("disconnect.corrupt.text", report.server.isEmpty() ? "?" : report.server);
                    if (support == null) {
                        tell(text, tr("disconnect.corrupt.title"), JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        Object[] options = {tr("disconnect.authTimeout.support"), tr("disconnect.foreign.ok")};
                        int choice = ask(text, tr("disconnect.corrupt.title"), options, options[1]);
                        if (choice == 0) support.open(over(), report.topic(), report.text());
                    }
                } else if (!report.isOurServer()) {
                    // 28.11.2026 (тікети #148, #151): відмова чужого ліцензійного сервера, підтримка GummerCraft тут не допоможе.
                    // 04.12.2026 (тікет #215): так само з будь-якою іншою причиною (сервер вимкнений, «Connection refused»,
                    // бан, вайтлист): спершу пояснення, звернення до нас лише на окрему кнопку
                    String text = report.isInvalidSession() ? tr("disconnect.foreignSession.text", report.server)
                            : tr("disconnect.foreign.text", report.server);
                    if (support == null) {
                        tell(text, tr("disconnect.foreignSession.title"), JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        Object[] options = {tr("disconnect.foreign.support"), tr("disconnect.foreign.ok")};
                        int choice = ask(text, tr("disconnect.foreignSession.title"), options, options[1]);
                        if (choice == 0) support.open(over(), report.topic(), report.text());
                    }
                } else if (support != null && report.isAuthTimeout()) {
                    // 1.41.6 (тікети #146, #148, #149): спершу пояснення про /login, звернення лише якщо гравець хоче
                    Object[] options = {tr("disconnect.authTimeout.forgot"), tr("disconnect.authTimeout.support"),
                            tr("disconnect.authTimeout.ok")};
                    String about = report.isWrongPassword() ? "disconnect.wrongPassword." : "disconnect.authTimeout.";
                    int choice = ask(tr(about + "text"),
                            tr(about + "title"), options, options[2]);
                    if (choice == 0 && !newPassword(report.nick)) support.open(over(), report.topic(), report.passwordText(null));
                    else if (choice == 1) support.open(over(), report.topic(), report.text());
                } else if (report.isPassword() && newPassword(report.nick)) {
                    // 30.11.2026: «Забув пароль?» у грі, а в лаунчері ввійдено в цей акаунт: новий пароль одразу, без звернення
                    log.info("Password request from the game: new password window");
                } else if (support != null) {
                    support.open(over(), report.topic(), report.text());
                } else {
                    log.warning("Support is not available, disconnect report dropped");
                }
            }
        });
    }

}
