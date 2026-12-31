/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;

/**
 * 30.12.2026 (гаммер: «Вікно "новинка" скролиться в мало фпс»): хто саме зараз прокручує. З Direct3D кожен крок будь-якої
 * анімації чекає показу всього свого вікна. Поки гортали «Мій сервер», позаду головне вікно на весь екран далі
 * сипало снігом, пульсувало написом і кнопкою, і прокрутка мала 70 кадрів на секунду замість 165.
 *
 * <p>Правило: таймер, що малює сам, спершу питає {@link #elsewhere}. Лише потік Swing.</p>
 */
public final class Scrolling {
    /** Між поділками коліщатка прокрутка на мить стає: фон не має оживати на кожній. */
    private static final long REST = 120000000L;
    /** Кадр прокрутки щойно намалював усе, що в списку. */
    private static final long FRESH = 25000000L;

    private static JComponent pane, canvas;
    private static long last, moved;

    private Scrolling() {
    }

    /** Прокрутка {@code p} щойно намалювала кадр. */
    public static void drawn(JComponent p) {
        pane = p;
        last = System.nanoTime();
    }

    /**
     * 30.12.2026: так само заважають і решті рухів: поява вікна, перехід сторінок, анімована плашка. {@code c}: що щойно
     * намалював кадр руху.
     */
    static void moved(JComponent c) {
        canvas = c;
        moved = System.nanoTime();
    }

    private static boolean within(long ns) {
        if (pane == null) return false;
        if (System.nanoTime() - last < ns) return true;
        if (ns >= REST) pane = null; // закрите вікно не тримати в пам'яті
        return false;
    }

    /** Гортають чи рухають інше вікно, не те, де {@code c}: рухома дрібниця пропускає цей крок. */
    public static boolean elsewhere(Component c) {
        if (canvas != null && System.nanoTime() - moved >= REST) canvas = null;
        if (pane == null && canvas == null) return false;
        JRootPane mine = SwingUtilities.getRootPane(c);
        return within(REST) && mine != SwingUtilities.getRootPane(pane) || canvas != null && mine != SwingUtilities.getRootPane(canvas);
    }

    /** {@code c} у списку, що саме їде: його щокадру малює сама прокрутка. */
    public static boolean paints(Component c) {
        return within(FRESH) && SwingUtilities.isDescendingFrom(c, pane);
    }
}
