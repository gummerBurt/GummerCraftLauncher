/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.perf;

import com.gummer.launcher.stats.InstallId;
import com.gummer.launcher.stats.LaunchStats;
import com.skcraft.launcher.Launcher;

import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.Toolkit;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;

/**
 * 28.12.2026 (гаммер: «Так, вмикаємо»): де вікна лаунчера підвисають у гравців. Подія потоку інтерфейсу, довша за
 * {@value #LIMIT_MS} мс, це затуп: кнопка не відповідає, анімація стоїть. Рахується, скільки їх було, найдовший і в якому
 * методі лаунчера стояв потік. Один раз на запуск, на наступному старті, це йде анонімною подією {@code e=ui}
 * ({@link LaunchStats#uiStalls}); з {@code off} у {@code stats-id.txt} сторож не вмикається зовсім.
 *
 * <p>Ціна: два записи і два читання годинника на подію (частки мікросекунди). Потік-сторож дивиться раз на
 * {@value #STEP_MS} мс, лише поки в лаунчері щось відбувається, а в спокої спить без жодного прокидання. Стек читається
 * лише під час затупу. Тестовий лаунчер має докладніший {@link EdtWatch}, разом вони не працюють.</p>
 */
public final class UiStalls extends EventQueue {

    static final int LIMIT_MS = 100;
    static final int STEP_MS = 50;
    private static final long MS = 1000000L;
    /** Довше це не затуп лаунчера: сон комп'ютера, відладчик, завислий диск. */
    private static final long MAX_MS = 60000;
    /** Сторож сам проспав довше: стояв увесь процес (сон ПК, збирання сміття), місце в коді тут ні до чого. */
    private static final long LATE_MS = 200;
    private static final int TOP = 5;
    static final String FILE = "ui-stalls.txt";

    private static volatile UiStalls active;

    private final File baseDir;
    private final Tally tally = new Tally();
    private final Queue<long[]> done = new ConcurrentLinkedQueue<long[]>();
    private volatile long started;
    private volatile boolean asleep;
    private volatile Thread edt, dog;
    /** Час показу вікна; 0: лаунчер ще відкривається, і довгі події там очікувані. */
    private volatile long shownAt;
    private volatile String version = "";

    private UiStalls(File baseDir) {
        this.baseDir = baseDir;
    }

    /** До першого вікна. Будь-яка помилка лишає звичайну чергу подій. */
    public static void install(File baseDir) {
        try {
            EventQueue now = Toolkit.getDefaultToolkit().getSystemEventQueue();
            if (baseDir == null || active != null || now instanceof EdtWatch || InstallId.isOff(baseDir)) return;
            UiStalls w = new UiStalls(baseDir);
            now.push(w);
            Thread t = new Thread(w::watch, "GummerCraft ui watch");
            t.setDaemon(true);
            w.dog = t;
            active = w;
            t.start();
        } catch (Throwable ignored) {
            // без сторожа
        }
    }

    /** Головне вікно на екрані: відтепер рахувати, а підсумок минулого запуску надіслати (у фоні, через пів хвилини). */
    public static void shown(final Launcher launcher) {
        final UiStalls w = active;
        if (w == null || w.shownAt != 0) return;
        try {
            w.version = String.valueOf(launcher.getVersion()).replaceAll("[^0-9A-Za-z.-]", "");
            w.shownAt = System.nanoTime();
            Thread t = new Thread(() -> {
                try {
                    String last = take(w.baseDir);
                    if (last == null) return;
                    Thread.sleep(30000);
                    LaunchStats.uiStalls(launcher, last);
                } catch (Throwable ignored) {
                    // лише статистика
                }
            }, "GummerCraft ui stalls");
            t.setDaemon(true);
            t.start();
            Runtime.getRuntime().addShutdownHook(new Thread(w::save, "GummerCraft ui stalls save"));
        } catch (Throwable ignored) {
            // лише статистика
        }
    }

    @Override
    protected void dispatchEvent(AWTEvent event) {
        final long s = System.nanoTime();
        // подія всередині події: зовнішня відкрила модальне вікно. Її затуп це час до появи вікна, далі працює гравець
        long outer = started;
        if (outer != 0 && s - outer >= LIMIT_MS * MS) done.add(new long[]{outer, s - outer});
        started = s;
        if (edt != Thread.currentThread()) edt = Thread.currentThread();
        if (asleep) {
            asleep = false;
            LockSupport.unpark(dog);
        }
        try {
            super.dispatchEvent(event);
        } finally {
            if (started == s) {
                long d = System.nanoTime() - s;
                if (d >= LIMIT_MS * MS) done.add(new long[]{s, d});
                started = 0;
            }
        }
    }

    private void watch() {
        long quiet = System.nanoTime(), last = quiet;
        boolean dirty = false;
        Stall cur = new Stall(0);
        while (true) {
            try {
                // спершу started, потім черга: якщо вже йде нова подія, попередня точно в черзі
                long s = started, now = System.nanoTime();
                final boolean late = now - last > LATE_MS * MS;
                cur.late |= late;
                last = now;
                for (long[] e; (e = done.poll()) != null; ) dirty |= cur.at == e[0] && finish(cur, e[1]);
                if (s != 0) {
                    quiet = now;
                    if (cur.at != s) cur = new Stall(s);
                    cur.late |= late;
                    Thread t = edt;
                    if (now - s >= STEP_MS / 2 * MS && t != null) {
                        StackTraceElement[] st = t.getStackTrace();
                        if (started == s) cur.see(st, now - s);
                    }
                }
                if (now - quiet > 1000 * MS) {
                    if (dirty) save();
                    dirty = false;
                    asleep = true;
                    if (started == 0) LockSupport.park(this);
                    asleep = false;
                    quiet = last = System.nanoTime();
                } else {
                    LockSupport.parkNanos(this, STEP_MS * MS);
                }
            } catch (Throwable t) {
                return; // сторож не має заважати лаунчеру
            }
        }
    }

    private boolean finish(Stall c, long nanos) {
        if (shownAt == 0 || c.at < shownAt || c.late) return false;
        long ms = Math.min(nanos, c.waitAfter) / MS;
        if (ms < LIMIT_MS || ms > MAX_MS) return false;
        String place = c.place();
        if (place == null) return false;
        tally.add(place, ms);
        return true;
    }

    private void save() {
        try {
            if (shownAt == 0) return;
            long min = (System.nanoTime() - shownAt) / MS / 60000;
            Files.write(new File(baseDir, FILE).toPath(), tally.query(version, min).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            // лише статистика
        }
    }

    /** Підсумок минулого запуску (файл після цього прибрано) або null. */
    static String take(File baseDir) throws java.io.IOException {
        File f = new File(baseDir, FILE);
        if (!f.isFile() || f.length() > 4096) return null;
        String q = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
        Files.delete(f.toPath());
        return q;
    }

    /** Одна довга подія: де стояв потік у кожному знімку. */
    static final class Stall {
        final long at;
        boolean late;
        /** Скільки подія працювала до того, як почала чекати гравця (модальне вікно), нс. */
        long waitAfter = Long.MAX_VALUE;
        private final Map<String, Integer> places = new HashMap<String, Integer>();

        Stall(long at) {
            this.at = at;
        }

        void see(StackTraceElement[] st, long sinceStart) {
            if (waitAfter != Long.MAX_VALUE) return;
            if (waiting(st)) waitAfter = sinceStart;
            else places.merge(placeOf(st), 1, Integer::sum);
        }

        /** Де потік стояв найчастіше, або null, якщо знімків немає. */
        String place() {
            String best = null;
            for (Map.Entry<String, Integer> e : places.entrySet()) if (best == null || e.getValue() > places.get(best)) best = e.getKey();
            return best;
        }
    }

    /** Подія чекає на гравця: вкладена черга модального вікна або вікно вибору файлу Windows. */
    static boolean waiting(StackTraceElement[] st) {
        for (int i = 0; i < st.length; i++) {
            String c = st[i].getClassName();
            if (i < 12 && c.equals("java.awt.EventQueue") && st[i].getMethodName().equals("getNextEvent")) return true;
            if (c.startsWith("com.gummer.launcher.swing.NativeFileDialog")) return true;
        }
        return false;
    }

    /** «Клас.метод» найглибшого коду лаунчера, а без нього вікон Java. Лямбди і внутрішні класи: зовнішній клас і метод. */
    static String placeOf(StackTraceElement[] st) {
        String ui = null;
        for (StackTraceElement e : st) {
            String c = e.getClassName();
            if (c.startsWith("com.gummer.launcher.perf.")) continue;
            if (c.startsWith("com.gummer.") || c.startsWith("com.skcraft.")) return name(e);
            if (ui == null && (c.startsWith("javax.swing.") || c.startsWith("java.awt.") || c.startsWith("sun.java2d.") || c.startsWith("sun.awt.")
                    || c.startsWith("com.formdev."))) ui = name(e);
        }
        return ui != null ? ui : "other";
    }

    private static String name(StackTraceElement e) {
        String c = e.getClassName().substring(e.getClassName().lastIndexOf('.') + 1);
        int inner = c.indexOf('$');
        if (inner > 0) c = c.substring(0, inner);
        String m = e.getMethodName();
        if (m.startsWith("lambda$")) {
            int end = m.indexOf('$', 7);
            m = m.substring(7, end > 7 ? end : m.length());
        }
        m = m.equals("<init>") ? "new" : m.equals("<clinit>") ? "class" : m;
        String out = (c + "." + m).replaceAll("[^A-Za-z0-9_.]", "");
        return out.length() > 60 ? out.substring(0, 60) : out;
    }

    /** Підсумок запуску. */
    static final class Tally {
        private final Map<String, long[]> places = new HashMap<String, long[]>();
        private long count, total, longest;

        synchronized void add(String place, long ms) {
            count++;
            total += ms;
            longest = Math.max(longest, ms);
            long[] p = places.get(place);
            if (p == null) places.put(place, p = new long[2]);
            p[0]++;
            p[1] += ms;
        }

        /** {@code e=ui&v=1.48.6&m=35&n=4&t=900&x=410&s=Клас.метод~3~700,...}: місця від найдовших разом, до п'яти. */
        synchronized String query(String version, long minutes) {
            List<Map.Entry<String, long[]>> l = new ArrayList<Map.Entry<String, long[]>>(places.entrySet());
            l.sort((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1]));
            StringBuilder q = new StringBuilder("e=ui&v=").append(version).append("&m=").append(Math.min(Math.max(minutes, 0), 9999))
                    .append("&n=").append(count).append("&t=").append(total).append("&x=").append(longest);
            for (int i = 0; i < Math.min(TOP, l.size()); i++) {
                q.append(i == 0 ? "&s=" : ",").append(l.get(i).getKey()).append('~').append(l.get(i).getValue()[0]).append('~').append(l.get(i).getValue()[1]);
            }
            return q.toString();
        }
    }
}
