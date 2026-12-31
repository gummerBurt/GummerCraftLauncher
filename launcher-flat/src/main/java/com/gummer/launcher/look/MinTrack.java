/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;

/**
 * 23.12.2026 (відео гравця: тягне край вікна, воно звужується, миготить і лишається обрізаним): Java віддає Windows
 * найменший розмір вікна в логічних пікселях ({@code WWindowPeer.updateMinimumSize}), а Windows рахує справжніми. З
 * масштабом 125% вікно 1600x906 дозволялось стискати до 1280x725, Java одразу повертала свій розмір, і так на кожен рух
 * миші. Тут Windows отримує вже помножене число. Для решти Java найменший розмір лишається логічним.
 *
 * <p>24.12.2026 (тікет #632 і відео з Mac): лише Windows. Mac і Linux рахують найменший розмір логічними пікселями, тож
 * з масштабом 2 (кожен екран Retina) вікно з 1.47.1 не бувало меншим за 2560x1450 і вилазило за екран.</p>
 *
 * <p>25.12.2026 (гаммер: «лаунчер рандомно збільшується в 1,5 раза вправо, урізається низ»): поки екран гасне чи вікно їде
 * на монітор з меншим масштабом, Windows зменшує вікно в пікселях, а помножений мінімум цього не дає (1600 лишається 1600).
 * Масштаб повертається, і Windows множить уже завелике: 1600x906 ставало 2000x1134. Тому {@link Keep} після зміни масштабу
 * повертає розмір, який був до неї.</p>
 *
 * <p>30.12.2026 (знімок гаммера: вікно на весь екран, екран погас і ввімкнувся, вміст у 1,25 раза ширший за вікно): Windows
 * сказала про масштаб екрану, але не вікну. У пікселях вікно те саме, тож Java розміру не перечитала і лишила число від 100%.
 * Тепер {@link Keep} порівнює розмір Java зі справжнім ({@link Keep#lost}) і просить Windows сказати його ще раз.</p>
 *
 * <p>Якщо Java колись виправить це сама, число помножиться двічі: після зміни її версії перевірити пробою wsz.py.</p>
 */
public final class MinTrack {

    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(MinTrack.class.getName());
    private static final String SEEN = "gc.minTrack";
    /** Потік, який зараз передає розмір у Windows: лише він бачить помножене число. */
    private static volatile Thread telling;

    /** Помножене число потрібне лише Windows; не final: перевіряє тест. */
    static boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");

    private MinTrack() {
    }

    /** Для {@code getMinimumSize()} вікна. */
    public static Dimension of(Window w, Dimension d) {
        if (!windows || d == null || telling != Thread.currentThread()) return d;
        AffineTransform t = w.getGraphicsConfiguration().getDefaultTransform();
        return new Dimension((int) Math.ceil(d.width * t.getScaleX() - 1e-6), (int) Math.ceil(d.height * t.getScaleY() - 1e-6));
    }

    /** @param again повторити {@code super.setMinimumSize} з тим самим розміром: Java ще раз передасть його в Windows */
    public static void tell(Window w, Runnable again) {
        if (!windows || !w.isDisplayable() || !w.isMinimumSizeSet()) return;
        if (!SwingUtilities.isEventDispatchThread()) { // головне вікно на старті будує не потік Swing
            SwingUtilities.invokeLater(() -> again(w));
            return;
        }
        if (telling != null) return;
        GraphicsConfiguration gc = w.getGraphicsConfiguration();
        if (gc == null || gc.getDefaultTransform().getScaleX() <= 1) return;
        telling = Thread.currentThread();
        try {
            again.run();
        } finally {
            telling = null;
        }
    }

    /** Вікно щойно створено у Windows, а далі показано чи перенесено на монітор з іншим масштабом. */
    public static void shown(Window w) {
        if (!windows) return;
        again(w);
        if (!(w instanceof RootPaneContainer)) return;
        JRootPane r = ((RootPaneContainer) w).getRootPane();
        if (r.getClientProperty(SEEN) != null) return;
        r.putClientProperty(SEEN, true);
        w.addPropertyChangeListener("graphicsConfiguration", e -> SwingUtilities.invokeLater(() -> again(w)));
        new Keep(w);
        // Java передає своє число ще й на кожен показ (WWindowPeer.show)
        w.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentShown(java.awt.event.ComponentEvent e) {
                again(w);
            }
        });
    }

    /** 30.12.2026: решта вікон лаунчера (прості {@code JDialog} без {@link SizedDialog}) теж тримають розмір, коли екран погас. */
    public static void watchAll() {
        if (!windows) return;
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            Object s = e.getSource();
            if (e.getID() != java.awt.event.WindowEvent.WINDOW_OPENED || !(s instanceof JFrame || s instanceof JDialog)) return;
            JRootPane r = ((RootPaneContainer) s).getRootPane();
            if (r.getClientProperty(SEEN) != null) return;
            r.putClientProperty(SEEN, true);
            new Keep((Window) s).settle.restart();
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    private static void again(Window w) {
        if (w.isMinimumSizeSet()) w.setMinimumSize(w.getMinimumSize());
    }

    /** Розмір вікна (логічний) однаковий до і після зміни масштабу екрана. */
    static class Keep extends java.awt.event.ComponentAdapter {
        /** Зміна масштабу приходить кількома подіями в довільному порядку: розмір дивимось, коли вони скінчились. */
        private static final int SETTLE_MS = 300;

        private final Window w;
        private final Timer settle = new Timer(SETTLE_MS, e -> settled());
        private Dimension size;
        private double scale;
        private boolean changed;
        /** Скільки разів поспіль просили Windows повторити розмір: щоб не просити вічно. */
        private int asked;

        Keep(Window w) {
            this.w = w;
            settle.setRepeats(false);
            scale = scale();
            w.addPropertyChangeListener("graphicsConfiguration", e -> {
                // погас і ввімкнувся, доки черга Swing була зайнята: теперішній масштаб той самий, а зміна була
                boolean other = scaleOf(e.getOldValue()) != scaleOf(e.getNewValue());
                SwingUtilities.invokeLater(() -> {
                    changed |= other;
                    moved();
                });
            });
            w.addComponentListener(this);
        }

        private double scale() {
            GraphicsConfiguration gc = w.getGraphicsConfiguration();
            return gc == null ? scale : gc.getDefaultTransform().getScaleX();
        }

        private static double scaleOf(Object gc) {
            return gc instanceof GraphicsConfiguration ? ((GraphicsConfiguration) gc).getDefaultTransform().getScaleX() : 0;
        }

        void moved() {
            double now = scale();
            changed |= now != scale;
            scale = now;
            settle.restart();
        }

        void settled() {
            boolean back = changed;
            changed = false;
            int state = w instanceof Frame ? ((Frame) w).getExtendedState() : 0;
            if ((state & Frame.ICONIFIED) != 0 || !w.isDisplayable()) return;
            boolean lost = lost();
            if (lost) log.info("Window size lost after a screen change: Java " + w.getWidth() + "x" + w.getHeight() + " at " + scale + ", Windows " + pixels());
            if (!lost) asked = 0;
            else if (++asked > 3) return;
            // розгорнутому розмір дає Windows, але Java могла його не почути
            if ((state & Frame.MAXIMIZED_BOTH) != 0) {
                if (lost) again();
            } else if (back && size != null && (lost || !size.equals(w.getSize()))) resize(size);
            else if (lost) again();
            else size = w.getSize();
        }

        /** Java вважає вікно не таким, яким його тримає Windows: вміст розкладено на чужий розмір. */
        private boolean lost() {
            Dimension px = pixels();
            return px != null && (Math.abs(w.getWidth() * scale - px.width) > 3 || Math.abs(w.getHeight() * scale - px.height) > 3);
        }

        private com.sun.jna.platform.win32.WinDef.HWND handle() {
            return new com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getComponentPointer(w));
        }

        /** Справжній розмір вікна у Windows, в пікселях; null, якщо невідомий. */
        Dimension pixels() {
            if (!windows) return null;
            try {
                com.sun.jna.platform.win32.WinDef.RECT r = new com.sun.jna.platform.win32.WinDef.RECT();
                if (!com.sun.jna.platform.win32.User32.INSTANCE.GetWindowRect(handle(), r)) return null;
                return new Dimension(r.right - r.left, r.bottom - r.top);
            } catch (Throwable e) {
                return null;
            }
        }

        /**
         * Вікно ще раз чує свій теперішній розмір (WM_SIZE). SetWindowPos з тим самим розміром Windows не повторює, а зсув на
         * піксель Java округлює назад.
         */
        void again() {
            try {
                com.sun.jna.platform.win32.WinDef.HWND h = handle();
                com.sun.jna.platform.win32.WinDef.RECT c = new com.sun.jna.platform.win32.WinDef.RECT();
                if (!com.sun.jna.platform.win32.User32.INSTANCE.GetClientRect(h, c)) return;
                boolean max = w instanceof Frame && (((Frame) w).getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
                com.sun.jna.platform.win32.User32.INSTANCE.SendMessage(h, 0x5, new com.sun.jna.platform.win32.WinDef.WPARAM(max ? 2 : 0),
                        new com.sun.jna.platform.win32.WinDef.LPARAM((c.right & 0xFFFFL) | (c.bottom & 0xFFFFL) << 16));
            } catch (Throwable e) {
                log.log(java.util.logging.Level.WARNING, "Window size was not asked again", e);
            }
        }

        private boolean put(int width, int height) {
            try {
                com.sun.jna.platform.win32.WinDef.HWND h = handle();
                int keep = 0x2 | 0x4 | 0x10; // SWP_NOMOVE, SWP_NOZORDER, SWP_NOACTIVATE
                Dimension was = pixels();
                boolean ok = com.sun.jna.platform.win32.User32.INSTANCE.SetWindowPos(h, null, 0, 0, width, height, keep);
                if (ok && was != null && was.equals(pixels())) again();
                return ok;
            } catch (Throwable e) {
                return false;
            }
        }

        /** Напряму у Windows: {@code setSize} ще й пересуває вікно, бо координати в Java лишились від старого масштабу. */
        void resize(Dimension d) {
            if (!put((int) Math.round(d.width * scale), (int) Math.round(d.height * scale))) w.setSize(d);
        }

        @Override
        public void componentShown(java.awt.event.ComponentEvent e) {
            settle.restart();
        }

        @Override
        public void componentMoved(java.awt.event.ComponentEvent e) {
            settle.restart();
        }

        @Override
        public void componentResized(java.awt.event.ComponentEvent e) {
            settle.restart();
        }
    }
}
