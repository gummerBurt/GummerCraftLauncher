/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

/**
 * Рамка фокусу клавіатури лише тоді, коли гравець справді ходить клавіатурою (20.11.2026, скан верстки: у Бібліотеці
 * одразу після запуску зелена рамка стояла на кнопці Telegram, бо фокус при старті падає на першу кнопку, і це
 * виглядало як виділена кнопка). Як у браузерах (:focus-visible): Tab або стрілки вмикають рамку, клік мишею вимикає.
 */
public final class FocusVisible {

    private static volatile boolean on;
    private static boolean installed;

    private FocusVisible() {
    }

    public static boolean on() {
        return on;
    }

    public static void install() {
        if (installed) return;
        installed = true;
        SearchFocus.install();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
            if (e.getID() == KeyEvent.KEY_PRESSED) {
                int k = e.getKeyCode();
                Component f = e.getComponent();
                boolean typing = k != KeyEvent.VK_TAB && f instanceof javax.swing.text.JTextComponent && ((javax.swing.text.JTextComponent) f).isEditable();
                if (typing) return false; // 23.12.2026: стрілки в тексті, а не між елементами (перехід вмикає рамку сам, PadNav)
                if (k == KeyEvent.VK_TAB || k == KeyEvent.VK_UP || k == KeyEvent.VK_DOWN
                        || k == KeyEvent.VK_LEFT || k == KeyEvent.VK_RIGHT) set(true);
            }
            return false;
        });
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() == MouseEvent.MOUSE_PRESSED) set(false);
        }, AWTEvent.MOUSE_EVENT_MASK);
    }

    /** Гравець ходить клавіатурою чи геймпадом ({@link PadNav}): показати рамку. */
    public static void keyboard() {
        set(true);
    }

    /** Стрілка чи Esc спрацювали в самому розділі (скріншоти публікації), фокус нікуди не ходив: рамки не треба. */
    public static void quiet() {
        set(false);
    }

    private static void set(boolean v) {
        if (on == v) return;
        on = v;
        Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (f != null) f.repaint();
        PadNav.Ring.update();
    }
}
