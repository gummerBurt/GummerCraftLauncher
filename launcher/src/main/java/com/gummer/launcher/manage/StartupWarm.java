package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 06.12.2026 (власник: «Значки "гра з другом" та "оновлення" приходять з запізненням. Чому гра просто не може довше
 * побути на цьому екрані завантаження щоб підвантажити якомога більше і шоб воно на очах гравця не грузило??? Списки
 * модів, значки оновлень, аватарки ... все шо має підвантажуватись під час увімкнення лаунчера»).
 * <p>
 * Заставка (SplashScreen з маніфесту завантажувача) закривається сама, щойно показано перше вікно. Тут, поки вона ще
 * на екрані, у фоні готується все, що список збірок малює з фонових перевірок: описи модів усіх збірок ({@link ModInfo},
 * з диска), синій значок «гра з другом» ({@link FriendReady}), «Проблем: N» ({@link BuildDoctor.Badges}) і значки оновлень
 * ({@link UpdateBadges}, з файлу). {@code FancyLauncher} показує головне вікно лише після {@link #await}, тож перший кадр
 * уже з усіма значками. Чекаємо не довше {@link #MAX_WAIT_MS} від старту, щоб заставка не висіла, якщо щось зависло.
 * <p>
 * Список збірок той самий, що у вікна: вікно будується невидимим (список з кешу), потім прогрів, потім показ.
 */
public final class StartupWarm {

    private static final Logger log = Logger.getLogger(StartupWarm.class.getName());
    /** Найдовше, скільки заставка чекає на прогрів (від старту прогріву). */
    static final long MAX_WAIT_MS = 8000;

    private static final CountDownLatch DONE = new CountDownLatch(1);
    private static volatile long startedAt;
    private static volatile String summary = "not started";
    private static volatile Thread worker;

    private StartupWarm() {
    }

    /** Почати прогрів (один раз, коли вікно вже побудоване невидимим і список збірок заповнено). */
    public static synchronized void start(final Launcher launcher) {
        if (startedAt != 0 || launcher == null) return;
        startedAt = System.nanoTime();
        Thread t = new Thread(() -> {
            try {
                run(launcher);
            } catch (Throwable e) {
                summary = "failed: " + e;
            } finally {
                DONE.countDown();
            }
        }, "GummerCraft startup warm");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    /** Чекати кінця прогріву, але не довше ліміту від його початку. Без прогріву одразу. */
    public static void await() {
        if (startedAt == 0) return;
        long left = MAX_WAIT_MS - (System.nanoTime() - startedAt) / 1000000;
        boolean done = false;
        try {
            done = left > 0 && DONE.await(left, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        log.info("Startup warm " + (done ? "done" : "timed out") + " after " + (System.nanoTime() - startedAt) / 1000000 + " ms: " + summary);
        // 08.12.2026: зрідка (у гаммера двічі, саме в перший запуск після нового jar) прогрів не встигає за 8 с, і заставка
        // висить до кінця ліміту; відтворити не вдалось, тож при таймауті в журнал іде, на чому стоїть потік прогріву
        Thread w = worker;
        if (!done && w != null && w.isAlive()) {
            StringBuilder sb = new StringBuilder("Startup warm thread is ").append(w.getState()).append(" at:");
            StackTraceElement[] st = w.getStackTrace();
            for (int i = 0; i < Math.min(st.length, 30); i++) sb.append("\n\tat ").append(st[i]);
            log.info(sb.toString());
        }
    }

    static void run(Launcher launcher) {
        long t0 = System.nanoTime();
        List<Instance> list = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) if (i.isLocal() && i.peekDir() != null) list.add(i);
        }
        int friend = 0, friendOn = 0, badges = 0, upd = 0, mods = 0, n = 0;
        for (Instance i : list) {
            n++;
            // 08.12.2026: етап на заставці старту (смужка від 0,45 до 0,82 за збірками)
            splash(tr("startSplash.warm", n, list.size()), 0.45 + 0.37 * (n - 1) / Math.max(1, list.size()));
            try {
                if (!i.isInstalled()) continue;
                // описи модів збірки (з диска, ModInfo.DiskCache): на них стоять усі перевірки нижче і «Керування збіркою»
                for (InstanceMods.Mod m : InstanceMods.list(i)) {
                    ModInfo.of(m.file);
                    mods++;
                }
                if (FriendReady.warm(i)) friendOn++;
                friend++;
                if (UpdateBadges.of(i) != null) upd++;
            } catch (RuntimeException e) {
                log.fine("Startup warm of " + i.getName() + " failed: " + e);
            }
        }
        long tFriend = System.nanoTime();
        splash(tr("startSplash.helper"), 0.84);
        try {
            badges = BuildDoctor.Badges.warm(launcher, list);
        } catch (RuntimeException e) {
            log.fine("Startup warm of helper badges failed: " + e);
        }
        long tEnd = System.nanoTime();
        summary = list.size() + " builds, " + mods + " mods, friend badge " + friendOn + "/" + friend + ", updates known " + upd
                + ", helper counted " + badges + " (mods+friend " + (tFriend - t0) / 1000000 + " ms, helper " + (tEnd - tFriend) / 1000000 + " ms)";
    }

    /** Етап на заставці старту; заставки може не бути (тести, -Dgummer.splash=off), тоді нічого. */
    private static void splash(String text, double progress) {
        try {
            com.gummer.launcher.shared.StartSplash.status(text, progress);
        } catch (Throwable ignored) {
            // заставка лише для краси
        }
    }
}
