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
 * <p>Якщо Java колись виправить це сама, число помножиться двічі: після зміни її версії перевірити пробою wsz.py.</p>
 */
public final class MinTrack {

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

        Keep(Window w) {
            this.w = w;
            settle.setRepeats(false);
            scale = scale();
            w.addPropertyChangeListener("graphicsConfiguration", e -> SwingUtilities.invokeLater(this::moved));
            w.addComponentListener(this);
        }

        private double scale() {
            GraphicsConfiguration gc = w.getGraphicsConfiguration();
            return gc == null ? scale : gc.getDefaultTransform().getScaleX();
        }

        void moved() {
            double now = scale();
            if (now == scale) return;
            scale = now;
            changed = true;
            settle.restart();
        }

        void settled() {
            boolean back = changed;
            changed = false;
            // розгорнутому і згорнутому розмір дає Windows
            if (w instanceof Frame && (((Frame) w).getExtendedState() & (Frame.MAXIMIZED_BOTH | Frame.ICONIFIED)) != 0) return;
            if (back && size != null && !size.equals(w.getSize())) resize(size);
            else size = w.getSize();
        }

        /** Напряму у Windows: {@code setSize} ще й пересуває вікно, бо координати в Java лишились від старого масштабу. */
        void resize(Dimension d) {
            try {
                com.sun.jna.platform.win32.WinDef.HWND h = new com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getComponentPointer(w));
                if (com.sun.jna.platform.win32.User32.INSTANCE.SetWindowPos(h, null, 0, 0, (int) Math.round(d.width * scale),
                        (int) Math.round(d.height * scale), 0x2 | 0x4 | 0x10)) return; // SWP_NOMOVE, SWP_NOZORDER, SWP_NOACTIVATE
            } catch (Throwable ignored) {
                // нижче: як уміє Java
            }
            w.setSize(d);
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
