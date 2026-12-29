/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * 29.12.2026 (гаммер: «Адекватніша робота "текст при наведенні" ... він працює не так, як має і як працює в інших
 * програмах»): підказки, як у Windows, замість показу Swing. Swing чекав, доки миша завмре зовсім (кожен здриг
 * починав відлік спочатку), ховав підказку через 4 с під нерухомим курсором, показував її знову після кліку, а довгий
 * текст писав одним рядком на пів екрана.
 *
 * <ul>
 * <li>з'являється за {@link #WAIT} мс, здриг до {@link #STILL} px відліку не збиває;</li>
 * <li>видно, доки курсор на тому самому місці; зникає одразу, щойно він зійшов, а також від кліку, колеса і клавіші;</li>
 * <li>після кліку не повертається, доки курсор не зійде з кнопки;</li>
 * <li>на сусідній кнопці наступна з'являється майже одразу;</li>
 * <li>стоїть під курсором, а біля низу екрана над ним; довгий текст переноситься.</li>
 * </ul>
 *
 * <p>Тексти беруться, як і раніше, з {@code setToolTipText} і {@code getToolTipText(MouseEvent)}. Замінює TipGuard
 * (19 і 22.12.2026): підказка належить кнопці під курсором, і курсор на самій підказці її не тримає.</p>
 */
public final class Tips implements AWTEventListener {

    static final int WAIT = 450, NEXT = 90, STILL = 4, MAX_W = 360;
    /** Скільки після зникнення підказки сусідня ще з'являється без повного очікування, мс. */
    private static final int AGAIN = 400;

    private static Tips on;

    private final Timer wait = new Timer(WAIT, e -> show());
    private final Timer watch = new Timer(150, e -> check());
    private MouseEvent last;
    private boolean asked;
    private JComponent owner;
    private String text;
    private Point anchor;
    private Popup popup;
    private JToolTip tip;
    private long hiddenAt;
    private JComponent clicked;
    private String clickedText;

    private Tips() {
        wait.setRepeats(false);
    }

    public static synchronized void install() {
        if (on != null) return;
        on = new Tips();
        ToolTipManager.sharedInstance().setEnabled(false);
        Toolkit.getDefaultToolkit().addAWTEventListener(on, AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK
                | AWTEvent.MOUSE_WHEEL_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
    }

    /** Прибрати підказку зараз (наприклад, над нею відкривається меню). */
    public static void hide() {
        if (on != null) on.drop();
    }

    @Override
    public void eventDispatched(AWTEvent event) {
        int id = event.getID();
        switch (id) {
            case MouseEvent.MOUSE_MOVED:
            case MouseEvent.MOUSE_ENTERED:
            case MouseEvent.MOUSE_EXITED:
                // після слухачів самого компонента: дехто міняє текст підказки саме в них. Часті рухи миші зливаються в один
                last = (MouseEvent) event;
                if (asked) return;
                asked = true;
                SwingUtilities.invokeLater(() -> {
                    asked = false;
                    MouseEvent e = last;
                    if (e != null) moved(e);
                });
                return;
            case MouseEvent.MOUSE_PRESSED:
                last = null;
                Component c = ((MouseEvent) event).getComponent();
                clicked = c instanceof JComponent ? (JComponent) c : null;
                clickedText = clicked == null ? null : textAt(clicked, ((MouseEvent) event).getPoint());
                drop();
                hiddenAt = 0; // одразу після кліку сусідня чекає повний час
                return;
            case MouseEvent.MOUSE_DRAGGED:
            case MouseEvent.MOUSE_WHEEL:
            case WindowEvent.WINDOW_DEACTIVATED:
                last = null;
                drop();
                hiddenAt = 0;
                return;
            case KeyEvent.KEY_PRESSED:
                int k = ((KeyEvent) event).getKeyCode();
                if (k != KeyEvent.VK_SHIFT && k != KeyEvent.VK_CONTROL && k != KeyEvent.VK_ALT) drop();
                return;
            default:
        }
    }

    private void moved(MouseEvent e) {
        Component src = e.getComponent();
        if (src == null || !src.isShowing()) {
            drop();
            return;
        }
        Point at = src.getLocationOnScreen();
        at.translate(e.getX(), e.getY());
        if (tip != null && over(owner, text, at)) return; // і коли курсор заїхав на саму підказку над тією ж кнопкою
        JComponent c = src instanceof JComponent ? (JComponent) src : null;
        String now = c == null || e.getID() == MouseEvent.MOUSE_EXITED || !c.contains(e.getPoint()) ? null : textAt(c, e.getPoint());
        if (clicked != null) {
            if (c == clicked && now != null && now.equals(clickedText)) return;
            clicked = null;
        }
        if (now == null) {
            drop();
            return;
        }
        boolean same = c == owner && now.equals(text);
        if (same && wait.isRunning() && anchor.distance(at) <= UIScale.scale(STILL)) return;
        boolean quick = tip != null || System.currentTimeMillis() - hiddenAt < AGAIN;
        if (same && wait.isRunning() && wait.getInitialDelay() == NEXT) return;
        drop();
        owner = c;
        text = now;
        anchor = at;
        wait.setInitialDelay(quick ? NEXT : WAIT);
        wait.restart();
    }

    private static String textAt(JComponent c, Point p) {
        String t = c.getToolTipText(new MouseEvent(c, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, p.x, p.y, 0, false));
        return t == null || t.trim().isEmpty() ? null : t;
    }

    /** Курсор ще над тим, про що підказка: над видимою частиною компонента, і той у цій точці каже те саме. */
    static boolean over(JComponent owner, String text, Point screen) {
        if (owner == null || !owner.isShowing()) return false;
        Point p = owner.getLocationOnScreen();
        p = new Point(screen.x - p.x, screen.y - p.y);
        return owner.contains(p) && owner.getVisibleRect().contains(p) && text != null && text.equals(textAt(owner, p));
    }

    private static Point pointer() {
        try {
            PointerInfo i = MouseInfo.getPointerInfo();
            return i == null ? null : i.getLocation();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void show() {
        Point at = where == null ? pointer() : where.get();
        if (tip != null || at == null || !over(owner, text, at)) return;
        // відкрите меню підказками кнопок під ним не затуляти
        if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0 && SwingUtilities.getAncestorOfClass(JPopupMenu.class, owner) == null) return;
        JToolTip t = owner.createToolTip();
        t.setTipText(wrap(text, t.getFontMetrics(t.getFont()), UIScale.scale(MAX_W)));
        Point p = owner.getLocationOnScreen(), own = owner.getToolTipLocation(new MouseEvent(owner, MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, at.x - p.x, at.y - p.y, 0, false));
        Point xy = own != null ? new Point(p.x + own.x, p.y + own.y) : place(at, t.getPreferredSize(), screen(owner));
        popup = PopupFactory.getSharedInstance().getPopup(owner, t, xy.x, xy.y);
        tip = t;
        popup.show();
        watch.start();
    }

    private static Rectangle screen(Component c) {
        GraphicsConfiguration gc = c.getGraphicsConfiguration();
        if (gc == null) return null;
        Rectangle b = gc.getBounds();
        Insets i = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new Rectangle(b.x + i.left, b.y + i.top, b.width - i.left - i.right, b.height - i.top - i.bottom);
    }

    /** Під курсором; не влазить донизу: над ним. За краї екрана не виходить. */
    static Point place(Point at, Dimension d, Rectangle in) {
        int x = at.x, y = at.y + UIScale.scale(20);
        if (in == null) return new Point(x, y);
        if (y + d.height > in.y + in.height) y = at.y - d.height - UIScale.scale(6);
        x = Math.max(in.x, Math.min(x, in.x + in.width - d.width));
        return new Point(x, Math.max(in.y, y));
    }

    /** Довгий простий текст у кілька приблизно рівних рядків; html і короткий без змін. */
    static String wrap(String s, FontMetrics fm, int max) {
        if (s.regionMatches(true, 0, "<html", 0, 5)) return s;
        List<String> out = new ArrayList<String>();
        for (String part : s.split("\n", -1)) {
            int w = fm.stringWidth(part);
            if (w <= max) {
                out.add(part);
                continue;
            }
            int lines = (w + max - 1) / max, lim = Math.min(max, w / lines + max / 8);
            StringBuilder b = new StringBuilder();
            for (String word : part.split(" ")) {
                if (b.length() > 0 && fm.stringWidth(b + " " + word) > lim) {
                    out.add(b.toString());
                    b.setLength(0);
                }
                b.append(b.length() == 0 ? "" : " ").append(word);
            }
            out.add(b.toString());
        }
        if (out.size() == 1) return s;
        StringBuilder h = new StringBuilder("<html>");
        for (int i = 0; i < out.size(); i++) {
            h.append(i == 0 ? "" : "<br>").append(out.get(i).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
        }
        return h.append("</html>").toString();
    }

    /** Вікно закрили чи сховали під нерухомою мишею: подій від нього вже не буде. */
    private void check() {
        Point at = where == null ? pointer() : where.get();
        if (tip == null || at == null || !over(owner, text, at)) drop();
    }

    private void drop() {
        wait.stop();
        watch.stop();
        if (popup != null) {
            popup.hide();
            hiddenAt = System.currentTimeMillis();
        }
        popup = null;
        tip = null;
        owner = null;
        text = null;
    }

    // ------------------------------------------------------------------ для тесту і проби

    /** Де курсор, замість справжнього. */
    static java.util.function.Supplier<Point> where;

    static String shown() {
        return on == null || on.tip == null ? null : on.text;
    }
}
