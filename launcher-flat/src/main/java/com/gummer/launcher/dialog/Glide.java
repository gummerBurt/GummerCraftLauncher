/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.Pacer;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.util.logging.Level;

/**
 * Плавна прокрутка списку: двигун для чату ({@link ChatScroll}), онлайну і списків спільноти ({@link SmoothWheel}).
 *
 * <p>21.12.2026 (гаммер: «скрол в чат і онлайн ЖАХЛИВО дьорганий, зроби його МАКСИМАЛЬНО плавним»). Раніше крок робив
 * таймер Swing на 8 мс, а на Windows він спрацьовує раз на ~15,6 мс і нерівно: на моніторі 165 Гц це ~64 кроки за
 * секунду різної довжини, а сам кадр Swing малював ще пізніше, окремим проходом. Онлайн гортався без плавності, по 48 px.
 * Тепер як рух панелі: крок з окремого потоку на кожен кадр монітора ({@link Pacer#frameNs}, точне очікування),
 * позиція рахується з дробом, лишок шляху тане за часом (експонента, {@link #TAU}), тож кадр, що забарився, не дає
 * ривка, і кадр малюється одразу в кроці. Замовлення того самого малювання, які Swing поставив у чергу, після кроку
 * знімаються, інакше між кадрами він малював би список ще раз.
 */
@Log
final class Glide {
    /*
     * Рух як критично згасаюча пружина до цілі, а не експонента. Експонента на кожну поділку коліщатка одразу давала
     * найбільшу швидкість (84 px за ~60 мс) і далі гасила її, тож при безперервному крученні швидкість стрибала пилкою
     * кожні ~90 мс (заміряно знімками екрана: 0,3-2,5 px/мс між сусідніми кадрами). Пружина набирає і скидає швидкість
     * плавно, при безперервному крученні вона майже стала, а поділка доїжджає за ~0,2 с без перельоту.
     */
    /** Жорсткість пружини, 1/мс (поділка доїжджає за ~4/W мс). */
    static final double W = 0.021;
    /**
     * 25.12.2026 (гаммер: «скрол (головна і налаштування) дуже повільний»): для сторінок «Мого сервера», де гортають, а не
     * читають підряд. Кадри там були рівні, 155 на секунду, але поділка доїжджала ~0,2 с.
     */
    static final double QUICK = 0.036;
    private final double w;

    private final JScrollPane pane;
    private final JScrollBar bar;
    /** Позиція з дробом, ціль, px; швидкість, px/мс. */
    private double pos, target, vel;
    /** Що ми самі поставили смузі на останньому кроці (інше значення: її посунув хтось інший). */
    private int setTo = -1;
    private long last;
    /** Замір для -Dgc.paceLog=true: кадри, малювання, найдовший проміжок між кадрами. */
    private long t0, paintNs, paintMax, gapMax, lastFrame;
    private int frames;
    private long stepNs;
    private boolean running;
    private int gen;

    Glide(JScrollPane pane) {
        this(pane, W);
    }

    Glide(JScrollPane pane, double w) {
        this.w = w;
        this.pane = pane;
        this.bar = pane.getVerticalScrollBar();
    }

    private int max() {
        return Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
    }

    private double now() {
        return running ? pos : bar.getValue();
    }

    /** Проїхати ще px (потік Swing). Різко в інший бік: старе не докочується, пружина розвертається плавно. */
    void by(double px) {
        double from = now(), aim = running ? target : from;
        if ((aim - from) * px < 0) aim = from;
        to(aim + px);
    }

    /** Плавно доїхати до t (потік Swing). */
    void to(double t) {
        double from = now();
        double aim = Math.max(0, Math.min(max(), t));
        if (!running && Math.abs(aim - from) < 0.5) return;
        if (com.gummer.launcher.look.LookTheme.LITE || !pane.isShowing()) {
            stop();
            bar.setValue((int) Math.round(aim));
            return;
        }
        target = aim;
        if (!running) start();
    }

    /** Зупинитись там, де є (гравець тягне смугу). */
    void stop() {
        vel = 0;
        if (running) {
            running = false;
            gen++;
        }
    }

    /** Скільки ще рядків про прокрутку можна написати в журнал за цей запуск. */
    private static int lines = 40;

    /**
     * 25.12.2026: погану прокрутку (кадрів менше ніж пів частоти монітора або пауза від 60 мс) журнал пам'ятає завжди, а
     * названу ({@link java.awt.Component#setName}) і тоді, коли все добре: у пісочниці того, що бачить гравець, не видно.
     */
    private void report() {
        if (frames == 0) return;
        double ms = (System.nanoTime() - t0) / 1e6;
        if (!Boolean.getBoolean("gc.paceLog")) {
            boolean slow = frames >= 5 && (ms / frames > 2.0 * stepNs / 1e6 || gapMax > 60e6);
            if (!slow && pane.getName() == null || lines <= 0) return;
            lines--;
        }
        log.info(String.format(java.util.Locale.ROOT, "Glide%s: %d frames in %.0f ms, paint avg %.1f ms, longest %.1f ms, longest gap %.1f ms",
                pane.getName() == null ? "" : " (" + pane.getName() + ")", frames, ms, paintNs / 1e6 / frames, paintMax / 1e6, gapMax / 1e6));
    }

    /** Прокрутка, що їде зараз: її кадри малюють усе, що в списку, і все, що під ним. */
    private static Glide moving;

    /** Компонент у списку, що саме їде, або під ним. Лише з потоку інтерфейсу. */
    static boolean paints(Component c) {
        Glide m = moving;
        if (m == null || !m.running || !m.pane.isShowing()) return false;
        return SwingUtilities.isDescendingFrom(c, m.pane) || SwingUtilities.isDescendingFrom(m.pane, c);
    }

    /** Щось саме прокручують: решті анімацій варто брати менше часу потоку інтерфейсу. */
    static boolean any() {
        return moving != null && moving.running && moving.pane.isShowing();
    }

    boolean running() {
        return running;
    }

    private void start() {
        running = true;
        moving = this;
        pos = bar.getValue();
        vel = 0;
        setTo = bar.getValue();
        last = System.nanoTime();
        t0 = lastFrame = last;
        frames = 0;
        paintNs = paintMax = gapMax = 0;
        final int g = ++gen;
        final long stepNs = this.stepNs = Pacer.frameNs(pane);
        Thread t = new Thread(() -> {
            final boolean[] go = {true};
            long next = System.nanoTime();
            try {
                while (go[0]) {
                    SwingUtilities.invokeAndWait(() -> {
                        if (g != gen) {
                            go[0] = false;
                            return;
                        }
                        if (!step()) {
                            running = false;
                            gen++;
                            go[0] = false;
                            report();
                        }
                    });
                    if (!go[0]) break;
                    next += stepNs;
                    if (next > System.nanoTime()) Pacer.waitUntil(next);
                    else next = System.nanoTime(); // кадр довший за крок: без «наздоганяння»
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                log.log(Level.FINE, "Glide failed", e);
                SwingUtilities.invokeLater(() -> {
                    if (g == gen) running = false;
                });
            }
        }, "glide");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY + 1);
        t.start();
    }

    /** Один кадр; false, коли доїхали. */
    private boolean step() {
        if (bar.getValue() != setTo) { // смугу посунули (нове повідомлення внизу, тягнуть мишею): ціль зсувається разом з нею
            double d = bar.getValue() - setTo;
            pos += d;
            target += d;
        }
        long now = System.nanoTime();
        double ms = Math.min(80, (now - last) / 1e6); // 25.12.2026: було 34, і на рідких кадрах список їхав ще й повільніше
        last = now;
        int max = max();
        target = Math.max(0, Math.min(max, target));
        // точний розв'язок критично згасаючої пружини за ms: без дрижання від нерівних кадрів
        double x = pos - target, e = Math.exp(-w * ms), k = vel + w * x;
        double nx = (x + k * ms) * e;
        vel = (vel - w * k * ms) * e;
        // останні пікселі пружина проходила б по одному раз на 20-60 мс (на око смикання): тут не повільніше 0,1 px/мс
        double floor = 0.1 * ms;
        if (Math.abs(x) < 8 && Math.abs(nx - x) < floor && x * nx >= 0) {
            nx = x - Math.signum(x) * Math.min(Math.abs(x), floor);
            vel = (nx - x) / Math.max(1, ms);
        }
        pos = target + nx;
        boolean done = Math.abs(nx) < 0.3;
        if (done) {
            pos = target;
            vel = 0;
        }
        if (pos <= 0 || pos >= max) {
            pos = Math.max(0, Math.min(max, pos));
            vel = 0;
            done = done || pos == target;
        }
        int v = (int) Math.round(pos);
        if (v != bar.getValue()) {
            bar.setValue(v);
            paint();
        }
        setTo = bar.getValue();
        if (!pane.isShowing()) {
            bar.setValue((int) Math.round(target));
            vel = 0;
            return false;
        }
        return !done;
    }

    private void paint() {
        if (!pane.isShowing() || pane.getWidth() <= 0 || pane.getHeight() <= 0) return;
        final Rectangle r = new Rectangle(0, 0, pane.getWidth(), pane.getHeight());
        long p0 = System.nanoTime();
        com.gummer.launcher.look.Stills.frame(() -> pane.paintImmediately(r));
        com.gummer.launcher.look.Scrolling.drawn(pane);
        long p1 = System.nanoTime();
        frames++;
        paintNs += p1 - p0;
        paintMax = Math.max(paintMax, p1 - p0);
        gapMax = Math.max(gapMax, p0 - lastFrame);
        if (p0 - lastFrame > 20_000_000L && Boolean.getBoolean("gc.paceLog")) {
            log.info(String.format(java.util.Locale.ROOT, "Glide gap %.1f ms before frame %d (value %d of %d, step %.1f ms ago)", (p0 - lastFrame) / 1e6,
                    frames, bar.getValue(), bar.getMaximum(), (p0 - last) / 1e6));
        }
        lastFrame = p0;
        // список, його вікно і смуга вже намальовані цілком: їхні замовлення в черзі Swing зайві (прозорий список
        // при прокрутці і так малюється заново цілком, тож невидиме зараз не загубиться)
        RepaintManager rm = RepaintManager.currentManager(pane);
        JViewport vp = pane.getViewport();
        rm.markCompletelyClean(pane); // 23.12.2026: вікно списку просить малювати не себе, а прокрутку: кожен кадр ішов двічі
        rm.markCompletelyClean(vp);
        if (vp.getView() instanceof JComponent) rm.markCompletelyClean((JComponent) vp.getView());
        rm.markCompletelyClean(bar);
    }
}
