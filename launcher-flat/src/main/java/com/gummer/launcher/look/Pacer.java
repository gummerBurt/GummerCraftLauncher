/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 19.12.2026 (гаммер: «плавність має бути як на айфоні, завжди і всюди»). Кадри короткого переходу (фон збірки при
 * перемиканні) з окремого потоку, як рух панелі «Спільнота»: кожні ~7 мс крок і одразу малювання. Таймер Swing на
 * Windows тикає не частіше ніж раз на ~15,6 мс і з пропусками, тож перехід 200 мс мав 11-13 кадрів (~55 fps) навіть
 * тоді, коли кадр малювався за кілька мілісекунд. Тут кадрів стільки, скільки встигає малюватись, до ~140 fps.
 *
 * <p>Новий перехід того самого компонента зупиняє попередній. Компонент не на екрані: крок без малювання (перехід
 * доходить до кінця за часом). З {@code -Dgc.paceLog=true} у лог іде, скільки кадрів вийшло і скільки малювався кадр.</p>
 */
public final class Pacer {
    private static final Logger log = Logger.getLogger(Pacer.class.getName());
    private static final String KEY = "gc.pacer";

    /**
     * 19.12.2026 (гаммер: «зроби ще плавніший виїзд а заїзд "чатів". максимально плавним»). Заміри: крок 6-7 мс через
     * Thread.sleep на Windows виходив ~9,5 мс (sleep спить довше, ніж просили), тобто ~100 кадрів на моніторі 165 Гц і
     * нерівно: то два кроки за оновлення екрана, то жодного. Тепер крок дорівнює кадру монітора, а час до нього
     * добирається коротким очікуванням без сну ({@link #waitUntil}).
     */
    private static volatile long frameNs;

    /** Тривалість кадру монітора вікна c (4-17 мс; невідомо: 60 Гц). */
    public static long frameNs(java.awt.Component c) {
        long f = frameNs;
        if (f > 0) return f;
        int hz = 60;
        try {
            java.awt.GraphicsConfiguration gc = c != null ? c.getGraphicsConfiguration() : null;
            java.awt.GraphicsDevice d = gc != null ? gc.getDevice()
                    : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            int r = d.getDisplayMode().getRefreshRate();
            if (r >= 30) hz = r;
        } catch (Throwable ignored) {
            // 60 Гц
        }
        f = Math.max(4_000_000L, Math.min(17_000_000L, 1_000_000_000L / hz));
        frameNs = f;
        log.info("Frame pacing: " + hz + " Hz, step " + String.format(Locale.ROOT, "%.2f", f / 1e6) + " ms");
        return f;
    }

    /** Дочекатись моменту deadline (System.nanoTime): сон до ~2 мс перед ним, далі коротке очікування без сну. */
    public static void waitUntil(long deadline) throws InterruptedException {
        long left = deadline - System.nanoTime();
        if (left > 2_500_000L) Thread.sleep((left - 2_000_000L) / 1_000_000L);
        while (System.nanoTime() < deadline) {
            if (Thread.interrupted()) throw new InterruptedException();
            Thread.yield(); // onSpinWait лише з Java 9, а збірка під 8
        }
    }

    /*
     * Крива руху: cubic-bezier(0.25, 0.1, 0.25, 1), як «ease» у браузерах. Найбільший зсув за кадр у 1,3 раза менший,
     * ніж у кубічного сповільнення (2,29 проти 3,0 від середнього), і м'яка зупинка. Таблиця на 512 точок.
     */
    private static final float[] EASE = new float[513];

    static {
        for (int i = 0; i <= 512; i++) {
            double x = i / 512.0, lo = 0, hi = 1, s = 0;
            for (int k = 0; k < 40; k++) {
                s = (lo + hi) / 2;
                double bx = 3 * (1 - s) * (1 - s) * s * 0.25 + 3 * (1 - s) * s * s * 0.25 + s * s * s;
                if (bx < x) lo = s;
                else hi = s;
            }
            s = (lo + hi) / 2;
            EASE[i] = (float) (3 * (1 - s) * (1 - s) * s * 0.1 + 3 * (1 - s) * s * s + s * s * s);
        }
        EASE[0] = 0f;
        EASE[512] = 1f;
    }

    /** Крива руху для частки часу t (0..1). */
    public static double ease(double t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        double p = t * 512;
        int i = (int) p;
        return EASE[i] + (EASE[i + 1] - EASE[i]) * (p - i);
    }

    /** Крок переходу (потік Swing): рахує стан за часом; false, коли перехід скінчився. */
    public interface Step {
        boolean step();
    }

    private Pacer() {
    }

    private static boolean same;

    /**
     * 23.12.2026: крок нічого не змінив (фон нової збірки ще готується): кадру не малювати. Раніше все вікно
     * перемальовувалось щокадру, поки масштабувався фон, і саме цим його затримувало. Кличеться всередині кроку.
     */
    public static void same() {
        same = true;
    }

    /** Почати перехід {@code c}; кадри малюються одразу після кожного кроку. Викликати з потоку Swing. */
    public static void start(final String name, final JComponent c, final Step step) {
        start(name, c, step, null);
    }

    /** Те саме, але малюється лише {@code area} (null: увесь компонент). */
    public static void start(final String name, final JComponent c, final Step step, final java.util.function.Supplier<java.awt.Rectangle> area) {
        startOn(name, c, step, c, area);
    }

    /** Те саме, але кадр малюється на {@code canvas} у ділянці {@code area} (те, що їде, лишає за собою слід поза своїми межами). */
    public static void startOn(final String name, final JComponent c, final Step step, final JComponent canvas, final java.util.function.Supplier<java.awt.Rectangle> area) {
        final Object token = new Object();
        c.putClientProperty(KEY, token);
        Thread t = new Thread(() -> loop(name, c, step, canvas, area, token), "pacer-" + name);
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY + 1);
        t.start();
    }

    /** Зупинити перехід {@code c} (без останнього кроку). Потік Swing. */
    public static void stop(JComponent c) {
        c.putClientProperty(KEY, null);
    }

    private static void loop(String name, final JComponent c, final Step step, final JComponent canvas, final java.util.function.Supplier<java.awt.Rectangle> area, final Object token) {
        final boolean[] go = {true};
        final long[] paint = {0, 0, 0}; // сума, найдовше, кадрів
        long t0 = System.nanoTime(), next = t0;
        final long stepNs = frameNs(c);
        try {
            while (go[0]) {
                SwingUtilities.invokeAndWait(() -> {
                    if (c.getClientProperty(KEY) != token) {
                        go[0] = false;
                        return;
                    }
                    same = false;
                    boolean more = step.step();
                    if (!more) {
                        go[0] = false;
                        c.putClientProperty(KEY, null);
                    } else if (same) {
                        return;
                    }
                    if (canvas.isShowing() && canvas.getWidth() > 0 && canvas.getHeight() > 0) {
                        long p0 = System.nanoTime();
                        final java.awt.Rectangle r = area != null ? area.get() : new java.awt.Rectangle(0, 0, canvas.getWidth(), canvas.getHeight());
                        javax.swing.JRootPane root = SwingUtilities.getRootPane(canvas);
                        if (root != null && canvas != root.getLayeredPane() && canvas != root && !SwingUtilities.isDescendingFrom(canvas, root.getContentPane())) {
                            Ahead.over(canvas, () -> Stills.frame(() -> canvas.paintImmediately(r)));
                        } else {
                            Stills.frame(() -> canvas.paintImmediately(r));
                        }
                        Scrolling.moved(canvas);
                        long d = System.nanoTime() - p0;
                        paint[0] += d;
                        paint[1] = Math.max(paint[1], d);
                        paint[2]++;
                    } else {
                        c.repaint();
                    }
                });
                if (!go[0]) break;
                next += stepNs;
                if (next > System.nanoTime()) waitUntil(next);
                else next = System.nanoTime(); // кадр довший за крок: без «наздоганяння»
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.log(Level.FINE, "Pacer " + name + " failed", e);
            SwingUtilities.invokeLater(c::repaint);
        }
        if (Boolean.getBoolean("gc.paceLog") && paint[2] > 0) {
            log.info(String.format(Locale.ROOT, "Pacer %s: %d frames in %d ms, paint avg %.1f ms, longest %.1f ms", name, paint[2],
                    (System.nanoTime() - t0) / 1_000_000L, paint[0] / 1e6 / paint[2], paint[1] / 1e6));
        }
    }
}
