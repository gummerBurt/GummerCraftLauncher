/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;

/**
 * 19.12.2026 (тест 160, гаммер: «Якщо підказка покажеться тобі прямо на кнопці, і ти з кнопки виїдеш на підказку, а
 * потім вийдеш з підказки повністю - вона не зникає»). Підказка Swing не слухає мишу, тож поки курсор на ній, події
 * йдуть кнопці під нею. Коли курсор виходить за межі кнопки в точці, яка ще всередині підказки, ToolTipManager.mouseExited
 * вирішує підказку не ховати (курсор «на ній»), а далі подій від кнопки вже не отримує, і підказка висить. Сторож
 * дивиться на кожен рух миші у вікнах лаунчера: є видима підказка, а курсор поза нею і поза її компонентом, то ховає.
 */
public final class TipGuard implements AWTEventListener {

    private static boolean installed;

    private TipGuard() {
    }

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(new TipGuard(),
                AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK);
    }

    @Override
    public void eventDispatched(AWTEvent event) {
        if (!(event instanceof MouseEvent)) return;
        MouseEvent e = (MouseEvent) event;
        int id = e.getID();
        if (id != MouseEvent.MOUSE_MOVED && id != MouseEvent.MOUSE_EXITED && id != MouseEvent.MOUSE_DRAGGED) return;
        Component src = e.getComponent();
        if (src == null || !src.isShowing()) return;
        Window w = src instanceof Window ? (Window) src : SwingUtilities.getWindowAncestor(src);
        if (w == null) return;
        JToolTip tip = shownTip(w);
        if (tip == null) return;
        Point at = e.getLocationOnScreen();
        if (screenBounds(tip).contains(at)) return;
        JComponent owner = tip.getComponent();
        if (owner != null && owner.isShowing() && screenBounds(owner).contains(at)) return;
        ToolTipManager m = ToolTipManager.sharedInstance();
        m.setEnabled(false); // так ToolTipManager ховає підказку і забуває компонент
        m.setEnabled(true);
    }

    private static Rectangle screenBounds(Component c) {
        Point p = c.getLocationOnScreen();
        return new Rectangle(p.x, p.y, c.getWidth(), c.getHeight());
    }

    /** Видима підказка в шарі спливних цього вікна (легка) або у власному вікні (важка). */
    private static JToolTip shownTip(Window w) {
        Window top = w;
        while (top.getOwner() != null && top instanceof JWindow) top = top.getOwner();
        if (top instanceof RootPaneContainer) {
            JLayeredPane lp = ((RootPaneContainer) top).getLayeredPane();
            for (Component c : lp.getComponentsInLayer(JLayeredPane.POPUP_LAYER)) {
                JToolTip t = find(c);
                if (t != null) return t;
            }
        }
        for (Window o : top.getOwnedWindows()) {
            if (!o.isVisible() || !(o instanceof RootPaneContainer)) continue;
            JToolTip t = find(((RootPaneContainer) o).getContentPane());
            if (t != null) return t;
        }
        return null;
    }

    private static JToolTip find(Component c) {
        if (c == null || !c.isShowing()) return null;
        if (c instanceof JToolTip) return (JToolTip) c;
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                if (k instanceof JToolTip && k.isShowing()) return (JToolTip) k;
                if (k instanceof Container && ((Container) k).getComponentCount() <= 3) {
                    JToolTip t = find(k);
                    if (t != null) return t;
                }
            }
        }
        return null;
    }
}
