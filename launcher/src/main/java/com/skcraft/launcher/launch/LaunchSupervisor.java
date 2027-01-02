/*
 * SKCraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.launch;

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.Session;
import com.skcraft.launcher.dialog.AccountSelectDialog;
import com.skcraft.launcher.dialog.ProcessConsoleFrame;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.launch.LaunchOptions.UpdatePolicy;
import com.skcraft.launcher.launch.runtime.JavaRuntime;
import com.skcraft.launcher.model.minecraft.JavaVersion;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.update.Updater;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.java.Log;
import org.apache.commons.io.FileUtils;

import javax.annotation.Nullable;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.Date;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.BiPredicate;
import java.util.logging.Level;

import static com.google.common.util.concurrent.MoreExecutors.sameThreadExecutor;
import static com.skcraft.launcher.util.SharedLocale.tr;

@Log
public class LaunchSupervisor {

    private final Launcher launcher;

    public LaunchSupervisor(Launcher launcher) {
        this.launcher = launcher;
    }

    /**
     * 12.12.2026 (тікет #364): чи тримає {@code logs/latest.log} збірки інший процес. Лише Windows: там відкритий файл
     * не перейменовується (Java і log4j відкривають без FILE_SHARE_DELETE). Перейменування туди й назад, вміст не
     * чіпається; не вдалось повернути назву: друга спроба, далі лише запис у лог (файл лишається поруч з іншою назвою).
     */
    static boolean logBusy(Instance instance) {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")) return false;
        try {
            java.io.File log = new java.io.File(instance.getContentDir(), "logs" + java.io.File.separator + "latest.log");
            if (!log.isFile()) return false;
            java.io.File probe = new java.io.File(log.getParentFile(), "latest.log.gc-busy-check");
            if (probe.exists()) return false;
            if (!log.renameTo(probe)) return true;
            if (!probe.renameTo(log) && !probe.renameTo(log)) {
                LaunchSupervisor.log.warning("Could not rename " + probe + " back to latest.log");
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 14.12.2026: перевірка перед запуском ще триває (повторний «Запуск» у цей час нічого не робить). */
    private boolean preparing;

    /**
     * 14.12.2026 (гравець: «коли запускаєш збірку, і до того як відображається вікно вибору акаунту лаунчер ніби
     * зависає ... і через пару секунд "відвисає"», 300+ модів): перевірка помічника перед вибором акаунта
     * ({@link com.gummer.launcher.manage.BuildDoctor#fixableBeforeLaunch}) читає всі моди і конфіги збірки і йшла в
     * потоці вікна, тож лаунчер стояв, поки вона не скінчиться. На копії збірки з 178 модами на SSD це ~0,15 с, але
     * на HDD, з антивірусом чи холодним диском і сотнями модів набирається секунди. Тепер вона йде у фоні, а вікно тим
     * часом живе (SecondaryLoop: події малювання і миші обробляються далі), курсор «очікування», тривалість у лозі.
     */
    private Check startCheck(final Instance instance) {
        final Check check = new Check();
        final long start = System.nanoTime();
        Thread t = new Thread(() -> {
            try {
                java.util.List<String> keys = com.gummer.launcher.manage.BuildDoctor.keysBeforeLaunch(launcher, instance);
                // 21.12.2026 (тікет #562): з цими проблемами гравець уже вибрав грати, і гра не вилітала
                boolean accepted = com.gummer.launcher.manage.HelperSeen.accepted(instance, keys);
                if (accepted) log.info("Launch of " + instance.getName() + ": the player already chose to play with " + keys);
                check.fixable = accepted ? 0 : keys.size();
            } catch (RuntimeException e) {
                log.log(Level.FINE, "Pre-launch helper check failed", e);
            } finally {
                check.done.countDown();
                log.info("Launch of " + instance.getName() + ": pre-launch helper check took " + (System.nanoTime() - start) / 1000000
                        + " ms, fixable " + check.fixable);
            }
        }, "pre-launch-check");
        t.setDaemon(true);
        t.start();
        return check;
    }

    /**
     * 15.12.2026 (той самий гравець: вікно вже не зависає, але до вибору акаунта ~15 с): перевірка йде у фоні, вибір
     * акаунта чекає її не довше {@link #BEFORE_LOGIN_MS}, а після вибору ще до {@link #AFTER_LOGIN_MS}. Не встигла і
     * тоді: гра запускається без «Помічника», а порожні конфіги і моди однаково перевіряє Runner.
     */
    private static final class Check {
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        volatile int fixable;
    }

    private static final long BEFORE_LOGIN_MS = 700, AFTER_LOGIN_MS = 4000;

    /** Дочекатись перевірки не довше {@code ms}, не зупиняючи вікна; true, якщо вона скінчилась. */
    static boolean await(final Window window, final java.util.concurrent.CountDownLatch done, final long ms) {
        if (done.getCount() == 0) return true;
        java.awt.Cursor before = window != null ? window.getCursor() : null;
        if (window != null) window.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        try {
            if (!javax.swing.SwingUtilities.isEventDispatchThread()) return done.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
            final java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            Thread t = new Thread(() -> {
                try {
                    done.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
                    // exit() до enter() нічого не робить (false), і цикл лишився б назавжди: повторювати, доки не вийде
                    while (!loop.exit()) Thread.sleep(5);
                } catch (InterruptedException e) {
                    loop.exit();
                }
            }, "pre-launch-wait");
            t.setDaemon(true);
            t.start();
            loop.enter();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (window != null) window.setCursor(before);
        }
        return done.getCount() == 0;
    }

    /** Скільки чекати на сервіс ГК хоста. Без мережі гра має запуститись як завжди. */
    private static final long SERVER_MS = 2500;

    /** Скільки чекати на перегляд модів збірки перед запитом про друзів (зазвичай це кеш, мілісекунди). */
    private static final long FRIENDS_MS = 1500;

    /** 26.12.2026: на сервері ГК хоста змінились моди: спершу запитати про оновлення збірки. false: запуск скасовано. */
    private boolean askServer(Window window, final Instance instance) {
        com.gummer.launcher.ui.UiHooks.ServerNews sn = com.gummer.launcher.ui.UiHooks.serverNews;
        if (sn == null || !instance.isInstalled() || launcher.getInstances().isOffline() || !com.gummer.launcher.modrinth.HostPack.is(instance)) return true;
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final com.gummer.launcher.modrinth.HostPack.News[] news = new com.gummer.launcher.modrinth.HostPack.News[1];
        Thread t = new Thread(() -> {
            try {
                news[0] = com.gummer.launcher.modrinth.HostPack.news(instance);
            } catch (IOException | RuntimeException e) {
                log.info("Launch of " + instance.getName() + ": the server build is unknown: " + e);
            } finally {
                done.countDown();
            }
        }, "server-news");
        t.setDaemon(true);
        t.start();
        if (!await(window, done, SERVER_MS) || news[0] == null || sn.ask(window, instance, news[0])) return true;
        com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
        return false;
    }

    /** «Помічник» перед запуском; false: гравець закрив його хрестиком, запуск скасовано. */
    private boolean askHelper(com.gummer.launcher.ui.UiHooks.LaunchHelper lh, Window window, Instance instance) {
        log.info("Launch of " + instance.getName() + ": fixable problems found, opening the helper first");
        if (!lh.ask(window, instance)) {
            com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
            return false;
        }
        com.gummer.launcher.manage.PreLaunchDialog.skipOnce(instance);
        // 21.12.2026 (тікет #562): що лишилось після вікна, з тим гравець грає свідомо; у фоні, щоб не тримати запуск
        Thread t = new Thread(() -> com.gummer.launcher.manage.HelperSeen.accept(instance,
                com.gummer.launcher.manage.BuildDoctor.keysBeforeLaunch(launcher, instance)), "helper-seen");
        t.setDaemon(true);
        t.start();
        return true;
    }

    /**
     * 29.12.2026 (скарги в TikTok і в чаті: скін GummerCraft не видно, доки в збірці мод TLauncher): вимкнути його? Лише коли в
     * гравця є наш скін; «Залишити» запам'ятовується для збірки, закрите вікно ні. Гра запускається в будь-якому разі.
     */
    private void askTlSkins(Window window, final Instance instance, final Session session) {
        if (!instance.isInstalled()) return;
        final boolean tl = com.gummer.launcher.lan.TlSkins.asks(instance);
        if (!tl && com.gummer.launcher.lan.TlSkins.asksOther(instance) == null) return;
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final boolean[] own = new boolean[1];
        Thread t = new Thread(() -> {
            try {
                own[0] = com.gummer.launcher.lan.GameSkins.hasOwn(launcher.getBaseDir(), session, launcher.getProperties());
            } finally {
                done.countDown();
            }
        }, "tl-skins");
        t.setDaemon(true);
        t.start();
        if (!await(window, done, SERVER_MS) || !own[0]) return;
        Object[] buttons = {tr("launcher.tlSkins.off"), tr("launcher.tlSkins.keep")};
        if (tl) {
            int a = askSkins(window, tr("launcher.tlSkins", instance.getTitle()), buttons);
            if (a == 0) com.gummer.launcher.lan.TlSkins.disable(instance);
            else if (a == 1) com.gummer.launcher.lan.TlSkins.keep(instance);
        }
        // 01.01.2027 (тікет #809): у збірці були обидва: TLSkinCape вимкнули, а скіна не видно через CustomSkinLoader
        String other = com.gummer.launcher.lan.TlSkins.asksOther(instance);
        if (other == null) return;
        int a = askSkins(window, tr("launcher.skinMod", instance.getTitle(), other), buttons);
        if (a == 0) com.gummer.launcher.lan.TlSkins.disableOther(instance);
        else if (a == 1) com.gummer.launcher.lan.TlSkins.keepOther(instance);
    }

    private static int askSkins(Window window, String text, Object[] buttons) {
        return javax.swing.JOptionPane.showOptionDialog(window, SwingHelper.htmlWrap(text), tr("launcher.tlSkinsTitle"),
                javax.swing.JOptionPane.DEFAULT_OPTION, javax.swing.JOptionPane.QUESTION_MESSAGE, null, buttons, buttons[0]);
    }

    /** «Відкрити світ для друзів?» у налаштованій збірці ({@code FriendNet.asks}); false: запуск скасовано. */
    private boolean askFriends(Window window, Instance instance) {
        com.gummer.launcher.ui.UiHooks.LaunchHelper ask = com.gummer.launcher.ui.UiHooks.askFriends;
        if (ask == null || !instance.isInstalled()) return true;
        final boolean[] asks = new boolean[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                asks[0] = com.gummer.launcher.lan.FriendNet.asks(instance);
            } finally {
                done.countDown();
            }
        }, "friends-ask");
        t.setDaemon(true);
        t.start();
        if (!await(window, done, FRIENDS_MS) || !asks[0] || ask.ask(window, instance)) return true;
        log.info("Launch of " + instance.getName() + ": the friends question was closed");
        com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
        return false;
    }

    public void launch(LaunchOptions options) {
        if (preparing) return;
        // 29.12.2026: збірку саме ставлять чи оновлюють: показати поступ, а не запускати наполовину готову
        if (com.gummer.launcher.install.Downloads.busy(options.getInstance())) {
            if (com.gummer.launcher.ui.UiHooks.openDownloads != null) com.gummer.launcher.ui.UiHooks.openDownloads.run();
            return;
        }
        preparing = true;
        try {
            launchNow(options);
        } finally {
            preparing = false;
        }
    }

    private void launchNow(LaunchOptions options) {
        final Window window = options.getWindow();
        final Instance instance = options.getInstance();
        final LaunchListener listener = options.getListener();

        try {
            // 05.12.2026 (тікет #240): ця збірка вже йде (часто ще вантажиться без вікна): друга копія забирає ще стільки ж
            // пам'яті і падає з «Java не змогла виділити пам'ять». Спершу питаємо, за замовчуванням не запускаємо
            if (options.getSession() == null && com.gummer.launcher.util.Uninstall.RUNNING_BUILDS.contains(instance.getName())) {
                log.info("Launch of " + instance.getName() + ": this build is already running, asking first");
                if (!SwingHelper.confirmDialog(window, tr("launcher.alreadyRunning", instance.getTitle()),
                        tr("launcher.alreadyRunningTitle"))) {
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                    return;
                }
                secondCopyAllowed = instance.getName();
            } else if (options.getSession() == null && logBusy(instance)) {
                // 12.12.2026 (тікет #364): RUNNING_BUILDS живе лише в пам'яті лаунчера, а гра, що лишилась після перезапуску
                // лаунчера (часто без вікна), тримає logs/latest.log. Друга копія падала на зайнятому конфігу мода
                // («being used by another process») чи на пам'яті. Спершу питаємо, за замовчуванням не запускаємо
                log.info("Launch of " + instance.getName() + ": logs/latest.log is held by another process, asking first");
                if (!SwingHelper.confirmDialog(window, tr("launcher.leftoverRunning", instance.getTitle()),
                        tr("launcher.alreadyRunningTitle"))) {
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                    return;
                }
                secondCopyAllowed = instance.getName();
            } else if (options.getSession() == null) {
                secondCopyAllowed = null;
            }
            // 12.12.2026 (тікети #355, #356): тека гри з літерами, яких немає в кодовій сторінці Windows для програм не Unicode
            // («D:\Нова папка\OneDrive\Документи» на Windows з англійською мовою для таких програм). Java бачить «?» і
            // закривається одразу («could not find java.dll», код 2), гравець двічі падав і писав у підтримку. Раніше
            // перенесення пропонувало лише вікно вильоту, тепер одразу: encodable() точна для кодової сторінки цього ПК,
            // тож тих, у кого гра з «Документів» іде, це не чіпає
            if (options.getSession() == null && System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")
                    && !com.gummer.launcher.util.DataDirCheck.encodable(instance.getContentDir().getAbsolutePath())) {
                log.info("Launch of " + instance.getName() + ": the game folder has letters Java cannot see, offering to move it");
                com.gummer.launcher.util.DataDirCheck.offerMove(window, launcher);
                com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                return;
            }
            // 30.12.2026 (тікет #784): файли імпортованої збірки зникли з диска: сказати одразу, до вибору акаунта і завантаження.
            // Збірка, у якої файли гри цілі, запуститься і без опису, тож її не зупиняємо
            if (instance.isLocal() && (!instance.isInstalled() || com.gummer.launcher.manage.BuildDoctor.gameFilesMissing(launcher, instance))) {
                com.gummer.launcher.modrinth.MrpackPacks.PackGone gone = com.gummer.launcher.modrinth.MrpackPacks.gone(instance);
                if (gone != null) {
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                    installError(window, instance, options.getSession(), listener, options, gone);
                    return;
                }
            }
            if (options.getSession() == null && !askServer(window, instance)) return;
            boolean update = options.getUpdatePolicy().isUpdateEnabled() && instance.isUpdatePending();

            // 22.11.2026: відеокарти читаються заново на кожен запуск (за замовчуванням гра йде на дискретній, Gpu),
            // у фоні, поки триває вхід і перевірка файлів
            com.gummer.launcher.util.Gpu.refreshAsync();

            // 01.12.2026 (власник: «краще одне вікно "помічник", ніж 5 разів "помічник перед запуском"»): у своїй
            // збірці є те, що помічник лагодить сам, тож «Запуск» спершу відкриває «Помічника». «Не треба, грати» запускає
            // далі без вікна перевірки модів (гравець уже бачив усе разом), хрестик скасовує запуск
            com.gummer.launcher.ui.UiHooks.LaunchHelper lh = com.gummer.launcher.ui.UiHooks.launchHelper;
            Check check = lh != null && options.getSession() == null && com.gummer.launcher.manage.BuildDoctor.supported(instance)
                    ? startCheck(instance) : null;
            if (check != null && await(window, check.done, BEFORE_LOGIN_MS)) {
                if (check.fixable > 0 && !askHelper(lh, window, instance)) return;
                check = null;
            }

            // Perform login
            final Session session;
            boolean friendRan = false;
            if (options.getSession() != null) {
                session = options.getSession();
            } else {
                boolean[] friend = new boolean[1];
                session = AccountSelectDialog.showAccountRequest(window, launcher, instance, friend);
                if (session == null) {
                    // 30.12.2026 (тікет #776): запуск обривався, а причини в лозі не було
                    log.info("Launch of " + instance.getName() + ": the account choice was closed");
                    // 01.12.2026: хрестик у виборі акаунта: вікно хоста «Граємо з другом» закривається (LaunchAbort)
                    com.gummer.launcher.account.FriendJoin.take(instance); // 26.12.2026: інакше наступний звичайний запуск зайшов би на сервер
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                    return;
                }
                // 15.12.2026: перевірка не встигла до вибору акаунта: «Помічник» після нього
                if (check != null) {
                    if (!await(window, check.done, AFTER_LOGIN_MS)) {
                        log.info("Launch of " + instance.getName() + ": the helper check is still running, launching without it");
                    } else if (check.fixable > 0 && !askHelper(lh, window, instance)) {
                        return;
                    }
                }
                // 26.11.2026: галочка «Грати з другом»: помічник ставить і налаштовує мод, далі звичайний запуск
                com.gummer.launcher.ui.UiHooks.InstanceAction fp = com.gummer.launcher.ui.UiHooks.friendPlay;
                if (friend[0] && fp != null) {
                    friendRan = true;
                    // 29.11.2026: «Граємо!» лише позначає збірку (світ відкриється для мережі сам, LanAgent), запуск іде далі тут
                    com.gummer.launcher.lan.LanAgent.launchFollows = true;
                    try {
                        fp.run(window, instance);
                    } finally {
                        com.gummer.launcher.lan.LanAgent.launchFollows = false;
                    }
                    // 27.11.2026: ваніль з галочкою: помічник робить копію з завантажувачем і продовжує вже в ній, а сама
                    // ваніль не запускається (у ній гра з другом не працює). 27.12.2026: лише для версій, старших за 1.8
                    if (instance.isVanilla() && !com.gummer.launcher.manage.FriendPlay.playable(instance)) return;
                } else if (!askFriends(window, instance)) {
                    return;
                }
                askTlSkins(window, instance, session);
            }

            // Store last access date. 22.12.2026: після вибору акаунта, бо закрите вікно вибору ще не гра, а «Головна» писала
            // «1 хв тому» і ставила таку збірку першою
            instance.setLastAccessed(new Date());
            Persistence.commitAndForget(instance);

            // 28.11.2026: перше встановлення збірки версії чи завантажувача: опитувальник «Що додамо в гру?» (набори
            // модів). Після «Гри з другом» не питаємо: гравець уже вибрав, навіщо збірка
            com.gummer.launcher.ui.UiHooks.AfterInstall after = null;
            com.gummer.launcher.ui.UiHooks.BuildQuiz quiz = com.gummer.launcher.ui.UiHooks.buildQuiz;
            if (!instance.isInstalled() && !friendRan && quiz != null && !launcher.getInstances().isOffline()) {
                after = quiz.ask(window, instance);
                if (after == com.gummer.launcher.ui.UiHooks.CANCEL) {
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                    return;
                }
                // ваніль з модами: ставимо і запускаємо ту саму версію з завантажувачем (вибір опитувальник пам'ятає)
                if (after instanceof com.gummer.launcher.ui.UiHooks.Redirect) {
                    Instance target = ((com.gummer.launcher.ui.UiHooks.Redirect) after).target();
                    log.info("Build quiz: " + instance.getName() + " -> " + target.getName());
                    listener.instancesUpdated();
                    launchNow(new LaunchOptions.Builder().setWindow(window).setInstance(target).setSession(session) // 14.12.2026: без запобіжника повторного кліку (launch)
                            .setUpdatePolicy(options.getUpdatePolicy()).setListener(listener).build());
                    return;
                }
            }
            final com.gummer.launcher.ui.UiHooks.AfterInstall afterInstall = after;

            // 01.12.2026 (власник: «чому це не робить кнопка "запуск"? Кнопка запуск лише дала помилку»): збірка позначена
            // встановленою, а файлів самої гри (опис версії, індекс ресурсів) немає. Раніше Runner лише знімав позначку і
            // показував «необхідно запустити ще раз та оновити»; тепер перевірка тут, і «Запуск» одразу доставляє збірку.
            // Після опитувальника «Що додамо в гру?», бо це не перше встановлення
            if (instance.isInstalled() && !launcher.getInstances().isOffline()
                    && com.gummer.launcher.manage.BuildDoctor.gameFilesMissing(launcher, instance)) {
                log.info("Game files of " + instance.getName() + " are missing, installing them before the launch");
                instance.setInstalled(false);
                Persistence.commitAndForget(instance);
            }

            // If we have to update, we have to update
            if (!instance.isInstalled()) {
                update = true;
            } else if (update && launcher.getInstances().isOffline()) {
                // 1.32: список модпаків не завантажився (немає інтернету) - оновлення точно не вийде, граємо встановлену
                log.info("Offline: skipping the pending update of " + instance.getName());
                update = false;
            }

            // 1.32.2: Mac з Apple Silicon: старій версії гри потрібна Java для Intel (див. MacRosetta), а збірку встановлено
            // старим лаунчером і цієї Java ще немає. Оновлення докачає лише її (решта файлів уже на місці).
            if (!update && instance.isInstalled() && !launcher.getInstances().isOffline()
                    && com.gummer.launcher.util.MacRosetta.intelJavaMissing(launcher, instance)) {
                log.info("Apple Silicon: the Intel Java for " + instance.getName() + " is missing, updating to install it");
                update = true;
                // 1.32.3: без цього Updater бачив «оновлень немає» і нічого не ставив (у 1.32.2 Java не докачувалась,
                // гра стартувала на arm64 Java і падала, допомагало лише перевстановлення). Скидається в Updater після оновлення.
                instance.setUpdatePending(true);
            }

            // 1.36.1 (java4shell): Java гри не та, що в маніфесті CDN (нова збірка Java, наприклад з виправленням
            // вразливості): оновлення докачає лише змінені файли Java, див. JavaSecurity. Скидається в Updater.
            if (!update && options.getUpdatePolicy().isUpdateEnabled() && instance.isInstalled()
                    && !launcher.getInstances().isOffline()
                    && com.gummer.launcher.util.JavaSecurity.runtimeStale(launcher, instance)) {
                update = true;
                instance.setUpdatePending(true);
            }

            if (update) {
                // Execute the updater
                Updater updater = new Updater(launcher, instance);
                updater.setOnline(options.getUpdatePolicy() == UpdatePolicy.ALWAYS_UPDATE || session.isOnline());
                // 29.12.2026 (гаммер: «злизати меню завантаження в стім»): у фоні, поперед черги, далі сама гра. Лаунчер
                // тим часом працює, поступ на сторінці «Завантаження» і в нижній смузі
                ObservableFuture<Instance> future = com.gummer.launcher.install.Downloads.start(launcher, instance.getTitle(), instance, true, false, updater, updater);
                com.gummer.launcher.install.Downloads.Job job = com.gummer.launcher.install.Downloads.of(instance);
                if (job != null) job.onRetry(() -> launchNow(new LaunchOptions.Builder().setWindow(window).setInstance(instance).setSession(session)
                        .setUpdatePolicy(options.getUpdatePolicy()).setListener(listener).build()));
                if (com.gummer.launcher.ui.UiHooks.openDownloads != null) com.gummer.launcher.ui.UiHooks.openDownloads.run();
                // встановлена збірка + помилка мережі: замість помилки питання «грати встановлену?» (див. onFailure нижче)
                final boolean installed = instance.isInstalled();
                // 19.12.2026: помилка першого встановлення теж іде у вікно з кнопками (installError нижче), а не в
                // загальне addErrorDialogCallback без кнопок

                // Update the list of instances after updating
                future.addListener(new Runnable() {
                    @Override
                    public void run() {
                        SwingUtilities.invokeLater(new Runnable() {
                            @Override
                            public void run() {
                                listener.instancesUpdated();
                            }
                        });
                    }
                }, SwingExecutor.INSTANCE);

                // On success, launch also
                Futures.addCallback(future, new FutureCallback<Instance>() {
                    @Override
                    public void onSuccess(Instance result) {
                        if (afterInstall != null) {
                            afterInstall.run(window, instance, () -> launchOrTell(window, instance, session, listener));
                            return;
                        }
                        launchOrTell(window, instance, session, listener);
                    }

                    @Override
                    public void onFailure(Throwable t) {
                        if (t instanceof InterruptedException || t instanceof CancellationException) {
                            com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                            return;
                        }
                        if (com.gummer.launcher.util.RunningGame.any()) { // посеред іншої гри без вікон: причина на сторінці завантажень
                            log.log(Level.WARNING, "Install of " + instance.getName() + " failed while another game is running", t);
                            com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                            return;
                        }
                        if (!installed) {
                            com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                            installError(window, instance, session, listener, options, t);
                            return;
                        }
                        // 1.32: оновлення впало через мережу, а збірка вже встановлена - можна грати її (без інтернету)
                        if (com.skcraft.launcher.dialog.AccountSelectDialog.isNetworkFailure(t)) {
                            log.log(Level.WARNING, "Update failed, offering the installed version", t);
                            // 30.11.2026 (тікет #168): StalDayZ звіряє моди на вході, і зі старою збіркою сервер не пускає
                            // (гравець бачив лише «Від'єднано»). Тут не «грати встановлену», а «ще раз» чи одиночна гра
                            if (com.gummer.launcher.manage.InstanceMods.packModsLocked(instance)) {
                                Object[] choice = {tr("launcher.updateFailedServer.retry"), tr("launcher.updateFailedServer.solo"),
                                        tr("button.cancel")};
                                int r = JOptionPane.showOptionDialog(window, tr("launcher.updateFailedServer", instance.getTitle()),
                                        tr("launcher.updateFailedServerTitle"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                                        null, choice, choice[0]);
                                if (r == 0) {
                                    log.info("Update failed: retrying " + instance.getName());
                                    LaunchSupervisor.this.launchNow(new LaunchOptions.Builder().setWindow(window).setInstance(instance)
                                            .setSession(session).setUpdatePolicy(options.getUpdatePolicy()).setListener(listener).build());
                                } else if (r == 1) {
                                    log.info("Update failed: playing the installed " + instance.getName() + " offline");
                                    launch(window, instance, session, listener);
                                } else {
                                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                                }
                                return;
                            }
                            if (SwingHelper.confirmDialog(window,
                                    tr("launcher.updateOfflineFallback", instance.getTitle()),
                                    tr("launcher.updateOfflineFallbackTitle"))) {
                                launch(window, instance, session, listener);
                            } else {
                                com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                            }
                            return;
                        }
                        com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                        installError(window, instance, session, listener, options, t);
                    }
                }, SwingExecutor.INSTANCE);
            } else {
                launch(window, instance, session, listener);
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            com.gummer.launcher.ui.LaunchAbort.fire(instance == null ? null : instance.getName());
            SwingHelper.showErrorDialog(window, SharedLocale.tr("launcher.noInstanceError"), SharedLocale.tr("launcher.noInstanceTitle"));
        }
    }

    /** 07.12.2026 (тікет #300): гравець уже погодився на другу копію цієї збірки на початку цього запуску. Лише EDT. */
    private String secondCopyAllowed;
    /** Збірки Vanilla (Rust), які вже раз запущено повторно після оновлення під нову версію Minecraft (див. Horizon.NewMinecraft). */
    private final java.util.Set<String> horizonRelaunched = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * 19.12.2026 (гаммер: помилки встановлення й оновлення збірки «не доходять до вікна вильоту і Помічника», «кнопки там
     * немає»): вікно помилки з поясненням причини (ErrorExplainer) і кнопками: «Спробувати ще раз» (встановлення заново з тими
     * самими налаштуваннями), «Звільнити місце», якщо закінчилось місце, «Помічник», якщо збірка вже встановлена.
     */
    private void installError(final Window window, final Instance instance, final Session session, final LaunchListener listener,
                              final LaunchOptions options, Throwable t) {
        String message = t.getLocalizedMessage() != null ? t.getLocalizedMessage() : tr("errors.genericError");
        log.log(Level.WARNING, "Task failed", t);
        SwingHelper.ErrorFix fix = new SwingHelper.ErrorFix();
        fix.retry = () -> {
            log.info("Install failed: retrying " + instance.getName());
            launchNow(new LaunchOptions.Builder().setWindow(window).setInstance(instance).setSession(session)
                    .setUpdatePolicy(options.getUpdatePolicy()).setListener(listener).build());
        };
        fix.freeSpace = w -> com.gummer.launcher.crash.DiskCheck.showCleanup(w, launcher, instance.getContentDir());
        final com.gummer.launcher.ui.UiHooks.InstanceAction helper = com.gummer.launcher.ui.UiHooks.openHelper;
        if (helper != null && instance.isInstalled() && com.gummer.launcher.manage.BuildDoctor.supported(instance)) {
            fix.helper = () -> helper.run(window, instance);
        }
        if (t instanceof com.gummer.launcher.modrinth.MrpackPacks.PackGone) {
            fix.heading = ((com.gummer.launcher.modrinth.MrpackPacks.PackGone) t).heading();
            fix.helper = null; // «Помічнику» без файлів збірки лагодити нічого
            fix.openText = tr("launcher.packGoneOpen");
            fix.open = w -> SwingHelper.browseDir(instance.getDir(), w);
        }
        SwingHelper.showErrorDialog(window, message, tr("errorTitle"),
                t instanceof com.skcraft.launcher.LauncherException && t.getCause() != null ? t.getCause() : t, fix);
    }

    /**
     * 24.12.2026 (гаммер: «Має бути спосіб ... надто багато людей від цього страждає»): Windows не пускає Horizon. Замість
     * загальної помилки пояснення, перехід на сторінку захисту і повторний запуск. Захист лаунчер не чіпає.
     */
    private void horizonBlocked(final Window window, final Instance instance, final Session session, final LaunchListener listener,
                                com.gummer.launcher.horizon.Horizon.Blocked t) {
        log.log(Level.WARNING, "Task failed", t.getCause());
        SwingHelper.ErrorFix fix = new SwingHelper.ErrorFix();
        fix.heading = tr("horizon.blockedTitle");
        if (t.sac) {
            fix.openText = tr("horizon.blockedOpen");
            fix.open = w -> {
                if (!com.gummer.launcher.horizon.Horizon.openSmartAppControl()) {
                    SwingHelper.showMessageDialog(w, tr("horizon.blockedOpenManual"), tr("errorTitle"), null, javax.swing.JOptionPane.INFORMATION_MESSAGE);
                }
            };
        }
        fix.retry = () -> {
            log.info("Horizon was blocked by Windows: launching " + instance.getName() + " again");
            launchNow(new LaunchOptions.Builder().setWindow(window).setInstance(instance).setSession(session)
                    .setUpdatePolicy(UpdatePolicy.UPDATE_IF_SESSION_ONLINE).setListener(listener).build());
        };
        SwingHelper.showErrorDialog(window, t.getLocalizedMessage(), tr("errorTitle"), t.getCause(), fix);
    }

    /** Встановлено у фоні. Якщо гравець тим часом уже в іншій грі, нічого поверх неї не запускати, лише сказати. */
    private void launchOrTell(Window window, Instance instance, Session session, LaunchListener listener) {
        // вікно, з якого запускали, могло перебудуватись (інший вигляд чи мова)
        if (com.gummer.launcher.util.RunningGame.any() || ProgressDialog.isBusy() || window != null && !window.isDisplayable()) {
            log.info("Launch of " + instance.getName() + ": installed, but the player is busy, not starting it");
            com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
            if (com.gummer.launcher.ui.UiHooks.downloaded != null) com.gummer.launcher.ui.UiHooks.downloaded.accept(instance);
            return;
        }
        launch(window, instance, session, listener);
    }

    private void launch(Window window, Instance instance, Session session, final LaunchListener listener) {
        // 07.12.2026 (тікет #300): перевірка «вже запущено» на початку launch(options) не бачить запуску, який почався вже
        // після неї (поки відкриті вибір акаунта, опитувальник чи «Гра з другом»), і гра стартувала двічі з різницею в
        // 11 с. Тому ще раз тут, просто перед стартом, і збірка рахується запущеною одразу, а не зі стартом процесу
        final boolean allowed = instance.getName().equals(secondCopyAllowed);
        secondCopyAllowed = null;
        final boolean claimed = com.gummer.launcher.util.Uninstall.RUNNING_BUILDS.add(instance.getName());
        if (!claimed && !allowed) {
            log.info("Launch of " + instance.getName() + ": another launch of this build has started meanwhile, asking first");
            if (!SwingHelper.confirmDialog(window, tr("launcher.alreadyRunning", instance.getTitle()),
                    tr("launcher.alreadyRunningTitle"))) {
                // вікно хоста «Гра з другом» може належати грі, що вже йде: закриваємо, лише якщо його чекав саме цей запуск
                if (com.gummer.launcher.lan.LanAgent.hostPending(instance.getName())) {
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                }
                return;
            }
        }
        // 26.12.2026 (тікет #684): файл гри, зайнятий першою копією, вікно вильоту пояснює нею, а не захистом Windows
        com.gummer.launcher.crash.CrashAnalyzer.secondCopy(instance.getName(), allowed || !claimed);
        final File extractDir = launcher.createExtractDir();

        // Get the process
        Runner task = new Runner(launcher, instance, session, extractDir, new RuntimeVerifier(instance));
        ObservableFuture<Process> processFuture = new ObservableFuture<Process>(
                launcher.getExecutor().submit(task), task);
        // 25.12.2026 (тікети #666, #667): скасований запуск не має лишити гру у фоні
        processFuture.addListener(() -> {
            if (processFuture.isCancelled()) task.cancel();
        }, sameThreadExecutor());

        // Show process for the process retrieval
        ProgressDialog.showProgress(
                window, processFuture, SharedLocale.tr("launcher.launchingTItle"), tr("launcher.launchingStatus", instance.getTitle()));

        // If the process is started, get rid of this window
        Futures.addCallback(processFuture, new FutureCallback<Process>() {
            @Override
            public void onSuccess(Process result) {
                horizonRelaunched.remove(instance.getName());
                // 1.33.1: анонімна подія «гру запущено» (яка збірка), див. com.gummer.launcher.stats.LaunchStats
                com.gummer.launcher.stats.LaunchStats.gameStarted(launcher, instance);
                SwingUtilities.invokeLater(listener::gameStarted);
            }

            @Override
            public void onFailure(Throwable t) {
                if (claimed) com.gummer.launcher.util.Uninstall.RUNNING_BUILDS.remove(instance.getName());
                // 18.12.2026: нова збірка Horizon хоче іншу версію Minecraft: збірку вже позначено на оновлення, тож
                // «Запуск» ще раз сам (оновлення, потім гра). Лише один раз за натискання, щоб не крутитись по колу
                if (t instanceof com.gummer.launcher.horizon.Horizon.NewMinecraft) {
                    String mc = ((com.gummer.launcher.horizon.Horizon.NewMinecraft) t).minecraft;
                    if (horizonRelaunched.add(instance.getName())) {
                        log.info("Launch of " + instance.getName() + ": installing Minecraft " + mc + " for the new Horizon build and launching again");
                        SwingUtilities.invokeLater(() -> launch(new LaunchOptions.Builder().setWindow(window).setInstance(instance)
                                .setSession(session).setUpdatePolicy(UpdatePolicy.UPDATE_IF_SESSION_ONLINE).setListener(listener).build()));
                        return;
                    }
                    horizonRelaunched.remove(instance.getName());
                    com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
                    SwingHelper.showErrorDialog(window, tr("horizon.newMinecraft", mc), tr("errorTitle"));
                    return;
                }
                // 01.12.2026: процес гри не запустився (скасовано перевірку модів чи Java, помилка): LaunchAbort
                com.gummer.launcher.ui.LaunchAbort.fire(instance.getName());
            }
        });

        // Watch the created process
        ListenableFuture<ProcessConsoleFrame> future = Futures.transform(
                processFuture, new LaunchProcessHandler(launcher, instance, window,
                        session instanceof com.skcraft.launcher.auth.OfflineSession ? session.getName() : null),
                launcher.getExecutor());
        SwingHelper.addErrorDialogCallback(null, future, t -> {
            if (!(t instanceof com.gummer.launcher.horizon.Horizon.Blocked)) return false;
            horizonBlocked(window, instance, session, listener, (com.gummer.launcher.horizon.Horizon.Blocked) t);
            return true;
        });

        // Clean up at the very end
        future.addListener(() -> {
            try {
                log.info("Process ended; cleaning up " + extractDir.getAbsolutePath());
                FileUtils.deleteDirectory(extractDir);
            } catch (IOException e) {
                log.log(Level.WARNING, "Failed to clean up " + extractDir.getAbsolutePath(), e);
            }
        }, sameThreadExecutor());

        // Hook up launch listener
        Futures.addCallback(future, new FutureCallback<ProcessConsoleFrame>() {
            @Override
            public void onSuccess(@Nullable ProcessConsoleFrame result) {
                // gameStarted was only invoked on success above, so only call gameClosed on success
                listener.gameClosed();
            }

            @Override
            public void onFailure(Throwable t) {
                // likely user cancellation
                if (!(t instanceof CancellationException)) {
                    log.info("Process failure: " + t.getLocalizedMessage());
                }
            }
        }, SwingExecutor.INSTANCE);
    }

    @RequiredArgsConstructor
    static class RuntimeVerifier implements BiPredicate<JavaRuntime, JavaVersion> {
        private final Instance instance;

        @Override
        public boolean test(JavaRuntime javaRuntime, JavaVersion javaVersion) {
            ListenableFuture<Boolean> fut = SwingExecutor.INSTANCE.submit(() -> {
                Object[] options = new Object[]{
                        tr("button.cancel"),
                        tr("button.launchAnyway"),
                };

                String message = tr("runner.wrongJavaVersion",
                        instance.getTitle(), javaVersion.getMajorVersion(), javaRuntime.getVersion());
                int picked = JOptionPane.showOptionDialog(null,
                        SwingHelper.htmlWrap(message),
                        tr("launcher.javaMismatchTitle"),
                        JOptionPane.DEFAULT_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null,
                        options,
                        null);

                return picked == 1;
            });

            try {
                return fut.get();
            } catch (ExecutionException | InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }
}
