package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * 06.12.2026: прогрів описів модів і значків списку на старті.
 * <p>
 * 19.12.2026 (тікет #499: ноутбук з HDD, заставка 7,2 с, з них прогрів 2,6 с на 6 збірках і 1297 модах, а перший старт
 * після оновлення 31 с; гаммер: «треба зробити те, що не буде збільшувати запуск лаунчера через більшу кількість
 * збірок»). Раніше заставка чекала цей прогрів (до 8 с, потім до 3,5 с), і він ішов по кожній збірці: описи модів,
 * «гра з другом», помічник. Тепер заставка його не чекає зовсім: значки першого кадру беруться з минулого запуску
 * ({@link BadgeStore}), помічник і «гра з другом» перераховуються своїми фоновими потоками після показу вікна, а тут у
 * фоні лише дочитуються описи модів, яких ще немає в кеші (після оновлення лаунчера), і файли значків оновлень.
 */
public final class StartupWarm {

    private static final Logger log = Logger.getLogger(StartupWarm.class.getName());
    /** Описи модів, яких ще немає в кеші, читаються кількома потоками (1173 jar за 5,6 с в одному потоці, замір 06.12). */
    private static final int READERS = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));

    private static volatile long startedAt;

    private StartupWarm() {
    }

    /** Почати фоновий прогрів (один раз). На старт і показ вікна не впливає. */
    public static synchronized void start(final Launcher launcher) {
        if (startedAt != 0 || launcher == null) return;
        startedAt = System.nanoTime();
        Thread t = new Thread(() -> {
            try {
                run(launcher);
            } catch (Throwable e) {
                log.info("Background warm failed: " + e);
            }
        }, "GummerCraft startup warm");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    static void run(Launcher launcher) {
        long t0 = System.nanoTime();
        List<Instance> list = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) if (i.isLocal() && i.peekDir() != null) list.add(i);
        }
        int upd = 0, mods = 0, cold = 0;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(READERS, r -> {
            Thread t = new Thread(r, "GummerCraft startup mod reader");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        try {
            for (Instance i : list) {
                try {
                    if (UpdateBadges.of(i) != null) upd++;
                    if (!i.isInstalled()) continue;
                    List<java.util.concurrent.Callable<Object>> todo = new ArrayList<java.util.concurrent.Callable<Object>>();
                    for (final InstanceMods.Mod m : InstanceMods.list(i)) {
                        mods++;
                        if (ModInfo.peek(m.file) == null) todo.add(() -> ModInfo.of(m.file));
                    }
                    cold += todo.size();
                    if (todo.size() > 1) pool.invokeAll(todo);
                    else for (java.util.concurrent.Callable<Object> c : todo) c.call();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.fine("Background warm of " + i.getName() + " failed: " + e);
                }
            }
        } finally {
            pool.shutdown();
        }
        log.info("Background warm done in " + (System.nanoTime() - t0) / 1000000 + " ms: " + list.size() + " builds, " + mods
                + " mods (" + cold + " read from jar, " + READERS + " threads), updates known " + upd);
    }
}
