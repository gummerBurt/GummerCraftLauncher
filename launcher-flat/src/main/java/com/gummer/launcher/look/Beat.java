/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 24.12.2026 (гаммер про салют і сцену 10 000: «все дуже класно і мило, але з фпс біда»): такт довгої анімації (салют,
 * свято, подарунок). Таймер Swing на Windows тикає раз на ~15,6 мс і з пропусками, на 165 Гц це 27-45 нерівних кадрів.
 * Тут такт кратний кадру монітора: 165 Гц дає 82 кадри, 144 дає 72, 60 дає 60; у полегшеному вигляді не більше 30.
 *
 * <p>{@link Pacer} для короткого переходу бере весь час потоку Swing. Анімація на хвилину так не може: кадр займає не
 * більше половини часу, тож на слабкому комп'ютері рідшає вона, а кнопки і списки живі.</p>
 */
public final class Beat {
    private static final Logger log = Logger.getLogger(Beat.class.getName());

    /** Кадр у потоці Swing: порахувати стан і намалювати; false: кінець. */
    interface Frame {
        boolean next();
    }

    private volatile boolean on = true;

    private Beat() {
    }

    void stop() {
        on = false;
    }

    /** Крок у наносекундах для монітора з кадром {@code frame}. */
    static long period(long frame, boolean lite) {
        long want = lite ? 33000000L : 11000000L;
        return frame * Math.max(1, (want + frame / 2) / frame);
    }

    static Beat start(final String name, JComponent c, final Frame frame) {
        final Beat b = new Beat();
        final long period = period(Pacer.frameNs(c), LookTheme.LITE);
        Thread t = new Thread(() -> b.loop(name, period, frame), "beat-" + name);
        t.setDaemon(true);
        t.start();
        return b;
    }

    /** Анімація, що займає весь компонент: крок і малюнок. Повертає, чим її зупинити; компонент сховано: стає сама.
     * Поки список з ним прокручують, кадр малює прокрутка: після останнього кроку потрібен свій repaint(). */
    public static Runnable run(String name, final JComponent c, final Runnable step) {
        final Beat b = start(name, c, () -> {
            step.run();
            if (c.isShowing() && !Scrolling.paints(c)) {
                c.paintImmediately(0, 0, c.getWidth(), c.getHeight());
                Scrolling.moved(c);
            }
            return c.isDisplayable();
        });
        return b::stop;
    }

    private void loop(String name, long period, final Frame frame) {
        final long[] cost = {0, 0, 0, 0, 0}; // останній, сума, найдовший, початок минулого кадру, найдовша пауза між кадрами
        int n = 0;
        long t0 = System.nanoTime(), next = t0;
        try {
            while (on) {
                SwingUtilities.invokeAndWait(() -> {
                    if (!on) return;
                    long s = System.nanoTime();
                    if (cost[3] != 0) cost[4] = Math.max(cost[4], s - cost[3]);
                    cost[3] = s;
                    if (!frame.next()) on = false;
                    cost[0] = System.nanoTime() - s;
                    cost[1] += cost[0];
                    cost[2] = Math.max(cost[2], cost[0]);
                });
                n++;
                long now = System.nanoTime();
                next += period;
                if (next < now + cost[0]) next = now + cost[0];
                if (on) Pacer.waitUntil(next);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.log(Level.WARNING, "Animation " + name + " failed", e);
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        // одним рядком за всю анімацію: скарга на FPS одразу має числа з комп'ютера гравця
        if (n > 0 && ms > 0) log.info(String.format(Locale.ROOT, "Animation %s: %d frames in %d ms (%.0f fps), frame avg %.1f ms, longest %.1f ms, longest gap %.0f ms", name, n, ms, n * 1000.0 / ms, cost[1] / 1e6 / n, cost[2] / 1e6, cost[4] / 1e6));
    }
}
