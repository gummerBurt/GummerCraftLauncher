/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.install;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026 (гаммер про завантаження Steam: «ДУЖЕ топ ... повністю злизати меню завантаження в стім»): черга встановлень.
 * Раніше встановлення тримало вікно лаунчера зачиненим до кінця. Тепер воно йде у фоні: качає рівно одне ({@link #active}),
 * решта чекає. Те, що чекає чи на паузі, стоїть у {@link #hold} посеред завантаження і продовжує з того самого місця.
 *
 * <p>Завдання зупиняється лише між порціями даних і між файлами ({@link #read}, {@link #step}), тож файл ніколи не
 * лишається розкладеним наполовину. Збірку, яку зараз ставлять, інші дії не чіпають ({@link #busy}).</p>
 */
public final class Downloads {

    private static final Logger log = Logger.getLogger(Downloads.class.getName());

    /** Качати далі, коли йде гра. Як у Steam, спершу вимкнено: завантаження з'їдає пінг. */
    public static final String PREF_IN_GAME = "downloads.inGame";
    private static final int KEEP_DONE = 20;

    public enum State {RUNNING, WAITING, PAUSED, DONE, FAILED}

    private static final Object LOCK = new Object();
    /** Ще не закінчені, у порядку черги. */
    private static final List<Job> QUEUE = new ArrayList<Job>();
    /** Закінчені, останнє перше. */
    private static final List<Job> DONE = new ArrayList<Job>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<Runnable>();
    private static final List<Runnable> IDLE = new ArrayList<Runnable>();
    private static final AtomicLong TOTAL = new AtomicLong();
    private static final ThreadLocal<Job> MINE = new ThreadLocal<Job>();
    /** Хто качає зараз. */
    private static volatile Job active;

    static {
        RunningGame.addListener(Downloads::pick);
    }

    private Downloads() {
    }

    /** Одне встановлення. */
    public static final class Job {
        public final String title;
        /** Збірка на диску; null, поки імпорт її ще складає. */
        public final Instance instance;
        /** Гравець натиснув «ЗАПУСК» і чекає на гру: іде першим і не чекає кінця іншої гри. */
        public final boolean toPlay;
        /** Перший крок довшого встановлення (моди модпака, далі сама гра): у «Завершено» не потрапляє. */
        public final boolean part;
        private final ProgressObservable progress;
        private final AtomicLong bytes = new AtomicLong();
        private ListenableFuture<?> future;
        private boolean entered, paused;
        private volatile boolean over;
        private int slot = -1;
        private State end;
        private volatile Throwable error;
        private long endedAt;
        private volatile Runnable retry;
        private volatile String making;

        private Job(String title, Instance instance, boolean toPlay, boolean part, ProgressObservable progress) {
            this.title = title;
            this.instance = instance;
            this.toPlay = toPlay;
            this.part = part;
            this.progress = progress;
        }

        public State state() {
            synchronized (LOCK) {
                return end != null ? end : active == this && !paused ? State.RUNNING : paused ? State.PAUSED : State.WAITING;
            }
        }

        /** Чи вже щось зроблено (рядок черги показує поступ, а не лише «У черзі»). */
        public boolean started() {
            return entered;
        }

        /** 0..1, або від'ємне, коли невідомо. */
        public double progress() {
            return end == State.DONE ? 1 : entered ? progress.getProgress() : -1;
        }

        /** Перший рядок стану встановлення. */
        public String status() {
            String s = entered ? progress.getStatus() : null;
            if (s == null) return "";
            int cut = s.indexOf('\n');
            return cut < 0 ? s : s.substring(0, cut);
        }

        /** Стільки прийшло з мережі. */
        public long bytes() {
            return bytes.get();
        }

        public Throwable error() {
            return error;
        }

        public long endedAt() {
            return endedAt;
        }

        /** Назва теки збірки, яку ставили чи складали; null: ще невідома. */
        public String build() {
            return instance != null ? instance.getName() : making;
        }

        /** Дія кнопки «Ще раз» у невдалого встановлення. */
        public Runnable retry() {
            return retry;
        }

        public void onRetry(Runnable r) {
            retry = r;
        }
    }

    // ------------------------------------------------------------------ встановлення

    /**
     * Поставити роботу в чергу. Результат приходить через future; виклик повертається одразу.
     *
     * @param instance збірка, яку ставлять, або null
     * @param toPlay   після цього запуститься гра: іде поза чергою, поточне завантаження чекає
     */
    public static <T> ObservableFuture<T> start(Launcher launcher, String title, Instance instance, boolean toPlay, boolean part,
                                                Callable<T> work, ProgressObservable progress) {
        final Job job = new Job(title, instance, toPlay, part, progress);
        synchronized (LOCK) {
            if (instance != null) DONE.removeIf(d -> d.instance != null && d.instance.getName().equals(instance.getName()));
            int at = QUEUE.size();
            if (toPlay) {
                at = 0;
            } else if (instance != null && nextStep != null && nextStep.equals(instance.getName())) {
                at = 0; // моди модпака вже є: сама гра ставиться одразу, а не після решти черги
            }
            nextStep = null;
            QUEUE.add(at, job);
            if (at == 0) active = null;
        }
        log.info("Download queued: " + title + (toPlay ? ", then play" : ""));
        final ListenableFuture<T> task = launcher.getExecutor().submit(() -> run(job, work));
        synchronized (LOCK) {
            job.future = task;
        }
        pick();
        final ObservableFuture<T> future = new ObservableFuture<T>(task, progress);
        // першим слухачем, до слухачів того, хто кличе: вони вже бачать список закінченим
        future.addListener(() -> ended(job, future), MoreExecutors.sameThreadExecutor());
        return future;
    }

    /** Тека нової збірки, яку це встановлення ще складає: у списку її поки немає. */
    public static void making(String name) {
        Job j = MINE.get();
        if (j != null) j.making = name;
    }

    /** Збірку {@code name} ще складають. */
    public static boolean isMaking(String name) {
        synchronized (LOCK) {
            for (Job j : QUEUE) if (name.equals(j.making)) return true;
            return false;
        }
    }

    /** Збірка, чиї моди щойно встановлено: її наступний крок (сама гра) іде поперед черги. */
    private static String nextStep;

    /** Моди модпака на місці, далі ставиться гра цієї ж збірки ({@code name}). */
    public static void nextStep(String name) {
        synchronized (LOCK) {
            nextStep = name;
        }
    }

    private static <T> T run(Job job, Callable<T> work) throws Exception {
        MINE.set(job);
        try {
            hold(job);
            synchronized (LOCK) {
                job.entered = true;
                job.slot = freeSlot();
            }
            changed();
            return work.call();
        } finally {
            MINE.remove();
            synchronized (LOCK) {
                job.over = true;
                job.slot = -1;
                QUEUE.remove(job);
                if (active == job) active = null;
            }
            pick();
        }
    }

    private static int freeSlot() {
        for (int n = 0; ; n++) {
            boolean busy = false;
            for (Job j : QUEUE) if (j.slot == n) busy = true;
            if (!busy) return n;
        }
    }

    private static void ended(Job job, ListenableFuture<?> future) {
        Throwable t = null;
        // 02.01.2027: «Проблем: N» під час встановлення не показується, тож порахувати, коли воно скінчилось
        if (job.instance != null) com.gummer.launcher.manage.BuildDoctor.Badges.touched(job.instance);
        boolean cancelled = future.isCancelled();
        if (!cancelled) {
            try {
                future.get();
            } catch (java.util.concurrent.ExecutionException e) {
                t = e.getCause() != null ? e.getCause() : e;
                cancelled = t instanceof InterruptedException || t instanceof java.util.concurrent.CancellationException;
            } catch (Exception e) {
                t = e;
            }
        }
        synchronized (LOCK) {
            job.end = cancelled || t != null ? State.FAILED : State.DONE;
            job.error = t;
            job.endedAt = System.currentTimeMillis();
            job.paused = false;
            // скасовано ще до потоку: run() вже не виконається і сам себе не прибере
            if (cancelled && !job.over && !job.entered) {
                job.over = true;
                QUEUE.remove(job);
                if (active == job) active = null;
            }
            if (!cancelled && (!job.part || t != null)) {
                DONE.add(0, job);
                while (DONE.size() > KEEP_DONE) DONE.remove(DONE.size() - 1);
            }
        }
        log.info("Download " + (cancelled ? "cancelled" : t != null ? "failed" : "finished") + ": " + job.title + ", " + job.bytes() + " bytes received");
        pick();
    }

    // ------------------------------------------------------------------ хто качає

    /** Вибрати, хто качає, і розбудити його. */
    private static void pick() {
        List<Runnable> idle = Collections.emptyList();
        synchronized (LOCK) {
            Job now = active;
            if (now == null || now.over || now.paused || !allowed(now)) {
                active = null;
                for (Job j : QUEUE) {
                    if (j.over || j.end != null || j.paused || !allowed(j)) continue;
                    active = j;
                    break;
                }
            }
            if (QUEUE.isEmpty() && !IDLE.isEmpty()) {
                idle = new ArrayList<Runnable>(IDLE);
                IDLE.clear();
            }
            LOCK.notifyAll();
        }
        changed();
        for (Runnable r : idle) r.run();
    }

    private static boolean allowed(Job j) {
        return j.toPlay || inGame() || !RunningGame.any();
    }

    public static boolean inGame() {
        return LauncherPrefs.getBoolean(PREF_IN_GAME, false);
    }

    public static void setInGame(boolean on) {
        LauncherPrefs.set(PREF_IN_GAME, on);
        pick();
    }

    /** Чекає кінця гри: усе, що могло б качатись, стоїть через неї. */
    public static boolean waitsForGame() {
        synchronized (LOCK) {
            if (active != null || QUEUE.isEmpty() || inGame() || !RunningGame.any()) return false;
            for (Job j : QUEUE) if (!j.paused && j.end == null) return true;
            return false;
        }
    }

    private static void hold(Job j) throws InterruptedException {
        if (j == null || active == j) return;
        synchronized (LOCK) {
            while (active != j && !j.over) LOCK.wait();
        }
    }

    /** Прийшла порція даних: порахувати її і зачекати, якщо це встановлення на паузі. */
    public static void read(int n) throws InterruptedException {
        Job j = MINE.get();
        if (j == null) return;
        j.bytes.addAndGet(n);
        TOTAL.addAndGet(n);
        hold(j);
    }

    /** Між файлами встановлення: теж місце, де можна стати на паузу. */
    public static void step() throws InterruptedException {
        hold(MINE.get());
    }

    /** Потоки, що качають для поточного встановлення: рахуються і стають на паузу разом з ним. */
    public static ThreadFactory threads(final String name) {
        final Job j = MINE.get();
        return r -> {
            Thread t = new Thread(() -> {
                MINE.set(j);
                r.run();
            }, name);
            t.setDaemon(true);
            return t;
        };
    }

    /**
     * Куди складати завантажене. Поки одне встановлення стоїть посеред файлу, друге не має писати в той самий тимчасовий
     * файл (спільні бібліотеки мають однакову назву), тому в кожного одночасного своя тека.
     */
    public static File tempDir(Launcher launcher) {
        Job j = MINE.get();
        int n = j == null ? 0 : j.slot;
        return n <= 0 ? launcher.getInstallerDir() : new File(launcher.getTemporaryDir(), "install-" + n);
    }

    // ------------------------------------------------------------------ дії гравця

    public static void pause(Job j, boolean on) {
        synchronized (LOCK) {
            if (j.end != null) return;
            j.paused = on;
        }
        pick();
    }

    /** «Завантажити зараз»: на початок черги, поточне чекає. */
    public static void first(Job j) {
        synchronized (LOCK) {
            if (j.end != null || !QUEUE.remove(j)) return;
            QUEUE.add(0, j);
            j.paused = false;
            active = null;
        }
        pick();
    }

    public static void cancel(Job j) {
        ListenableFuture<?> f;
        synchronized (LOCK) {
            f = j.future;
        }
        if (f != null) f.cancel(true);
    }

    public static void clear(Job j) {
        synchronized (LOCK) {
            DONE.remove(j);
        }
        changed();
    }

    public static void clearDone() {
        synchronized (LOCK) {
            DONE.clear();
        }
        changed();
    }

    // ------------------------------------------------------------------ що видно

    /** Активне перше, далі черга. */
    public static List<Job> queue() {
        synchronized (LOCK) {
            List<Job> out = new ArrayList<Job>();
            for (Job j : QUEUE) if (j.end == null) out.add(j);
            if (active != null && out.remove(active)) out.add(0, active);
            return out;
        }
    }

    public static List<Job> done() {
        synchronized (LOCK) {
            return new ArrayList<Job>(DONE);
        }
    }

    /** Хто качає зараз, або null. */
    public static Job active() {
        Job j = active;
        return j != null && j.end == null ? j : null;
    }

    public static boolean any() {
        synchronized (LOCK) {
            return !QUEUE.isEmpty();
        }
    }

    /** Скільки прийшло з мережі за весь час: різниця за секунду це швидкість. */
    public static long total() {
        return TOTAL.get();
    }

    /** Встановлення цієї збірки або null. Скасоване теж рахується, доки його потік не закінчив прибирати. */
    public static Job of(Instance in) {
        return in == null ? null : of(in.getName());
    }

    public static Job of(String name) {
        synchronized (LOCK) {
            for (Job j : QUEUE) if (j.instance != null && j.instance.getName().equals(name)) return j;
            return null;
        }
    }

    public static boolean busy(Instance in) {
        return of(in) != null;
    }

    /** Той самий об'єкт збірки, з яким працює встановлення: перечитаний з диска ще не знав би, що її встановлено. */
    public static Instance live(Instance read) {
        Job j = of(read);
        return j == null ? read : j.instance;
    }

    /** Коли черга спорожніє (зараз, якщо вже порожня): перезапуск лаунчера не обриває встановлення. */
    public static void whenIdle(Runnable r) {
        synchronized (LOCK) {
            if (!QUEUE.isEmpty()) {
                IDLE.add(r);
                return;
            }
        }
        r.run();
    }

    /** Змінився список чи чийсь стан. Кличе будь-який потік. */
    public static void addListener(Runnable r) {
        LISTENERS.add(r);
    }

    public static void removeListener(Runnable r) {
        LISTENERS.remove(r);
    }

    private static void changed() {
        for (Runnable r : LISTENERS) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Download listener failed", e);
            }
        }
    }

    /** Напис стану для рядка: «У черзі», «Призупинено», поступ. */
    public static String line(Job j) {
        switch (j.state()) {
            case PAUSED:
                return tr("downloads.paused");
            case WAITING:
                return !j.toPlay && !inGame() && RunningGame.any() ? tr("downloads.afterGame") : tr("downloads.waiting");
            case DONE:
                return tr("downloads.done");
            case FAILED:
                return tr("downloads.failed");
            default:
                String s = j.status();
                return s.isEmpty() ? tr("downloads.preparing") : s;
        }
    }
}
