/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.lang.ref.WeakReference;

/**
 * 21.12.2026 (гаммер: «коли я виділяю пвд в чаті я хочу щоб виділення скидалось не лише коли я клацну на пвд знову але і
 * клацну ПОЗА пвд»): виділений текст повідомлення знімається будь-яким натисканням лівої кнопки поза ним, де б воно не
 * було. Права кнопка, меню і смуга прокрутки виділення не чіпають. Лише тексти, позначені {@link #clearable}: у вікнах з
 * логом виділене може бути потрібне кнопці «Копіювати».
 */
final class Selections {
    private static final String MARK = "gc.clearOutside";
    private static WeakReference<JTextComponent> now;
    private static boolean listening;

    private Selections() {
    }

    /** Повідомлення, чиє виділення знімає клік поза ним. Повертає {@code c}. */
    static <T extends JTextComponent> T clearable(T c) {
        c.putClientProperty(MARK, Boolean.TRUE);
        // 23.12.2026: після кліку в тексті повідомлення лишалась тонка риска курсора, хоч писати там не можна
        if (!c.isEditable()) c.setCaretColor(new Color(0, true));
        if (!listening) {
            listening = true;
            Toolkit.getDefaultToolkit().addAWTEventListener(Selections::mouse, AWTEvent.MOUSE_EVENT_MASK);
        }
        return c;
    }

    private static void mouse(AWTEvent ev) {
        if (!(ev instanceof MouseEvent) || !SwingUtilities.isLeftMouseButton((MouseEvent) ev)) return;
        Component c = ((MouseEvent) ev).getComponent();
        if (ev.getID() == MouseEvent.MOUSE_RELEASED) {
            // виділяли мишею: подія відпускання приходить тому ж тексту, хоч би де була миша
            if (c instanceof JTextComponent && marked((JTextComponent) c) && selected((JTextComponent) c)) now = new WeakReference<JTextComponent>((JTextComponent) c);
        } else if (ev.getID() == MouseEvent.MOUSE_PRESSED) {
            down = ((MouseEvent) ev).getLocationOnScreen();
            dragging = reply = false;
            downAt = ((MouseEvent) ev).getWhen();
            JTextComponent t = now == null ? null : now.get();
            if (t == null || c == t || c instanceof JScrollBar || c instanceof JMenuItem
                    || c != null && SwingUtilities.getAncestorOfClass(JPopupMenu.class, c) != null) return;
            now = null;
            if (selected(t)) t.select(t.getCaretPosition(), t.getCaretPosition());
        }
    }

    /** Стільки пікселів рука може здригнутись між натисканням і відпусканням: це ще клік, а не виділення. */
    static final int SHAKE = 7;
    /** 22.12.2026 (гаммер: «все одно бачу рисочку виділення коли роблю подвійний клік»): швидкий клік може з'їхати і далі. */
    private static final int FAST = 20, FAST_MS = 160;
    private static Point down;
    private static long downAt;
    private static boolean dragging;
    /** Друге натискання подвійного кліка повз літери: доки кнопку не відпущено, текст руху миші не бачить. */
    private static boolean reply;

    /** Останній рух з кнопкою був виділенням, а не кліком. */
    static boolean dragged() {
        return dragging;
    }

    /** Рух миші з кнопкою, який ще не виділення: рука здригнулась на кліку. Кликати до обробки події текстом. */
    static boolean shake(JTextComponent t, MouseEvent e) {
        if (e.getID() != MouseEvent.MOUSE_DRAGGED || !marked(t) || down == null) return false;
        if (reply) return true;
        if (!dragging && down.distance(e.getLocationOnScreen()) > (e.getWhen() - downAt < FAST_MS ? FAST : SHAKE)) dragging = true;
        return !dragging;
    }

    private static boolean marked(JTextComponent t) {
        return t.getClientProperty(MARK) != null;
    }

    private static boolean selected(JTextComponent t) {
        return t.getSelectionStart() != t.getSelectionEnd();
    }

    /**
     * 21.12.2026 (гаммер: «Подвійний клік по тексту - виділити. Подвійний клік поза текстом на повідомленні - реплай»): чи
     * точка над самими літерами, а не в порожньому місці поля: після кінця рядка, між рядками і словами, на полях.
     * 22.12.2026 (гаммер: «дуже важко реплаяти», потім «можна виділення подвійним кліком але коли чітко на тексті?»): без
     * запасу навколо літер, а згори і знизу рядка проміжок між рядками вже не текст.
     */
    static boolean onText(JTextComponent t, Point p) {
        return letter(t, p) >= 0;
    }

    /** Номер літери рівно під точкою; -1, якщо там порожньо. */
    private static int letter(JTextComponent t, Point p) {
        try {
            int pos = t.viewToModel(p);
            javax.swing.text.Document d = t.getDocument();
            for (int i = Math.max(0, pos - 1); i <= pos && i < d.getLength(); i++) {
                String ch = d.getText(i, 1);
                if (ch.trim().isEmpty()) continue;
                Rectangle a = t.modelToView(i), b = t.modelToView(Math.min(d.getLength(), i + 1));
                if (a == null) continue;
                int end = b != null && b.y == a.y && b.x > a.x ? b.x : a.x + t.getFontMetrics(t.getFont()).charWidth(ch.charAt(0));
                int air = a.height / 6;
                if (p.x >= a.x && p.x < end && p.y >= a.y + air && p.y < a.y + a.height - air) return i;
            }
        } catch (javax.swing.text.BadLocationException e) {
            return -1;
        }
        return -1;
    }

    /**
     * Виділити слово, по літері якого клацнули двічі. Java бере найближчий проміжок між літерами, тож на правій половині
     * останньої літери вона виділяла пробіл після слова.
     */
    static void word(JTextComponent t, Point p) {
        int pos = letter(t, p);
        if (pos < 0 || t.getSelectionStart() <= pos && pos < t.getSelectionEnd()) return;
        try {
            int a = javax.swing.text.Utilities.getWordStart(t, pos), b = javax.swing.text.Utilities.getWordEnd(t, pos);
            t.select(a, b);
            t.requestFocusInWindow(); // без фокуса виділення не видно
            now = new WeakReference<JTextComponent>(t);
        } catch (javax.swing.text.BadLocationException e) {
            // текст змінився під курсором
        }
    }

    /**
     * Подвійний клік: курсор тексту його не бачить, а решта слухачів (відповідь на повідомлення) отримують як завжди. По
     * літері слово виділяє {@link #word}, повз літери нічого не виділяється і не мигає. Потрійний клік по літерах лишається
     * за Java (рядок). Повертає true, якщо подію вже роздано.
     */
    static boolean offText(JTextComponent t, MouseEvent e) {
        if (e.getClickCount() < 2 || !SwingUtilities.isLeftMouseButton(e)) return false;
        boolean on = onText(t, e.getPoint());
        if (on && (e.getClickCount() > 2 || !marked(t))) return false;
        int id = e.getID();
        if (id != MouseEvent.MOUSE_PRESSED && id != MouseEvent.MOUSE_RELEASED && id != MouseEvent.MOUSE_CLICKED) return false;
        if (id == MouseEvent.MOUSE_PRESSED && on) word(t, e.getPoint());
        else if (id == MouseEvent.MOUSE_PRESSED) {
            reply = true;
            if (selected(t)) t.select(t.getCaretPosition(), t.getCaretPosition());
        }
        Object caret = t.getCaret();
        for (java.awt.event.MouseListener l : t.getMouseListeners()) {
            if (l == caret) continue;
            if (id == MouseEvent.MOUSE_PRESSED) l.mousePressed(e);
            else if (id == MouseEvent.MOUSE_RELEASED) l.mouseReleased(e);
            else l.mouseClicked(e);
        }
        return true;
    }
}
