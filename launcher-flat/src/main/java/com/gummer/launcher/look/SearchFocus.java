/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.MouseEvent;

/**
 * 21.12.2026 (гаммер: «Клац на пошук - можу вводити текст. Клац будь-де крім пошуку - більше не можу вводити текст»):
 * у Swing натискання на порожнє місце, картку чи напис фокусу не забирає, і поле пошуку далі ловило клавіші. Поле,
 * позначене {@link #of}, віддає фокус будь-яким натисканням миші поза ним. Кожне нове поле пошуку позначати так само.
 *
 * <p>23.12.2026 (гаммер: «клік поза поле вводу не робить розфокус з поля вводу, хоча це логічно і мало б так бути
 * (практично у всіх полях вводу так)»): тепер так поводиться кожне поле лаунчера ({@link #install}), не лише пошук. Поля
 * без «Зберегти» записують написане, коли втрачають фокус. Різниця одна: кнопка, якій навмисно заборонено забирати фокус
 * (емодзі, «Напівжирний» над полем), його не забирає і тут, а поле пошуку віддає і їй.</p>
 */
public final class SearchFocus {

    private static final String MARK = "gc.searchField";
    private static boolean listening;

    private SearchFocus() {
    }

    /** Позначити поле пошуку. Повертає {@code field}. */
    public static <T extends JTextField> T of(T field) {
        field.putClientProperty(MARK, Boolean.TRUE);
        install();
        return field;
    }

    /** Один раз на старті: для всіх полів усіх вікон. */
    public static void install() {
        if (listening) return;
        listening = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            Component c = ((MouseEvent) e).getComponent();
            if (e.getID() == MouseEvent.MOUSE_PRESSED) {
                fresh = c instanceof JTextField && !c.isFocusOwner() && ((JTextField) c).isEditable() ? (JTextField) c : null;
                JTextComponent near = SwingUtilities.isLeftMouseButton((MouseEvent) e) ? near((MouseEvent) e) : null;
                if (near != null) aim(near, (MouseEvent) e);
                else pressed(c);
            } else if (e.getID() == MouseEvent.MOUSE_RELEASED && fresh != null && c == fresh) {
                toEnd(fresh);
                fresh = null;
            }
        }, AWTEvent.MOUSE_EVENT_MASK);
    }

    private static JTextField fresh;

    /**
     * 23.12.2026 (гаммер: «клацнеш на поле "нік" - курсор стає перед першою літерою, а не після останньої»): так стається,
     * коли клац припав на відступ ліворуч від тексту. Перший клац у поле тоді веде в кінець; у полі, де вже пишуть, на
     * початок можна стати як завжди, і виділити текст мишею від краю теж.
     */
    private static void toEnd(final JTextField f) {
        SwingUtilities.invokeLater(() -> {
            if (f.getCaretPosition() == 0 && f.getCaret().getMark() == 0) f.setCaretPosition(f.getDocument().getLength());
        });
    }

    private static final String BOX = "gc.fieldBox";
    /** Скільки пікселів повз поле ще рахуються клацом у нього. */
    static final int NEAR = 13;

    /** Рамка, намальована навколо поля (поле чату з кнопками): клац по ній веде в саме поле. */
    public static void box(JComponent frame, JTextComponent field) {
        frame.putClientProperty(BOX, field);
    }

    /**
     * 27.12.2026 (гаммер: «коли гравець клацнув дуже близько до поля вводу, але не прямо на ньому, поле вводу вмикається»):
     * поле, повз яке клацнули не далі ніж на {@link #NEAR} пікселів, або null. Кнопка, посилання, текст повідомлення, список
     * чи край вікна поряд з полем працюють як раніше: клац належить їм. Поле, закрите іншим вікном чи сховане прокруткою,
     * не рахується, бо шукаємо те, що справді намальовано поряд з курсором. З двох сусідніх полів перемагає ближче, а якщо
     * ближче кнопка, гравець схибив по ній, і клац нічого не робить.
     */
    static JTextComponent near(MouseEvent e) {
        Component c = e.getComponent();
        JRootPane root = c instanceof RootPaneContainer ? ((RootPaneContainer) c).getRootPane() : SwingUtilities.getRootPane(c);
        if (root == null) return null;
        Point at = SwingUtilities.convertPoint(c, e.getPoint(), root);
        Component under = SwingUtilities.getDeepestComponentAt(root, at.x, at.y);
        if (under == null || own(c, root) || own(under, root)) return null;
        JTextComponent f = fieldOf(under);
        for (int r = 1; f == null && r <= NEAR; r++) {
            boolean rival = false;
            for (int i = 0; i < 16 && f == null; i++) {
                double a = Math.PI * i / 8;
                Component x = SwingUtilities.getDeepestComponentAt(root, at.x + (int) Math.round(r * Math.cos(a)), at.y + (int) Math.round(r * Math.sin(a)));
                f = fieldOf(x);
                rival |= f == null && control(x, root);
            }
            if (rival && f == null) return null;
        }
        return f;
    }

    /** Те, по чому гравець міг цілитись: кнопка, список вибору, повзунок. Напис і текст повідомлення полю не суперники. */
    private static boolean control(Component c, JRootPane root) {
        for (Component x = c; x != null && x != root; x = x.getParent()) {
            if (x instanceof AbstractButton || x instanceof JComboBox || x instanceof JSlider || x instanceof JSpinner) return true;
        }
        return false;
    }

    /** Те, що на клац відповідає саме: кнопка, список, будь-який текст, смуга прокрутки, меню, посилання, край вікна. */
    private static boolean own(Component c, JRootPane root) {
        for (Component x = c; x != null && x != root; x = x.getParent()) {
            if (x instanceof AbstractButton || x instanceof JTextComponent || x instanceof JList || x instanceof JTable
                    || x instanceof JTree || x instanceof JScrollBar || x instanceof JSlider || x instanceof JComboBox
                    || x instanceof JSpinner || x instanceof JPopupMenu || x instanceof Window) return !(x instanceof Window);
        }
        int cur = c.getCursor() == null ? Cursor.DEFAULT_CURSOR : c.getCursor().getType();
        return cur != Cursor.DEFAULT_CURSOR && cur != Cursor.TEXT_CURSOR;
    }

    private static JTextComponent fieldOf(Component c) {
        for (int i = 0; c != null && i < 6; i++, c = c.getParent()) {
            Object f = c instanceof JTextComponent ? c : c instanceof JScrollPane ? ((JScrollPane) c).getViewport().getView()
                    : c instanceof JComponent ? ((JComponent) c).getClientProperty(BOX) : null;
            if (f instanceof JTextComponent) {
                JTextComponent t = (JTextComponent) f;
                return t.isEditable() && t.isEnabled() && t.isFocusable() && t.isShowing() ? t : null;
            }
        }
        return null;
    }

    /** У полі, де вже пишуть, курсор стає на найближче до клацу місце; в інше поле просто переходимо, чернетку до кінця. */
    private static void aim(JTextComponent f, MouseEvent e) {
        if (!f.isFocusOwner()) {
            f.requestFocusInWindow();
            if (f.getCaretPosition() == 0) f.setCaretPosition(f.getDocument().getLength());
            return;
        }
        if (e.isShiftDown()) return;
        Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), f);
        Rectangle v = f.getVisibleRect();
        if (v.isEmpty()) return;
        p.x = Math.max(v.x, Math.min(v.x + v.width - 1, p.x));
        p.y = Math.max(v.y, Math.min(v.y + v.height - 1, p.y));
        int pos = f.viewToModel(p);
        if (pos >= 0) f.setCaretPosition(pos);
    }

    private static final String KEEP = "gc.searchKeep";

    /** Кнопка, що сама відкриває пошук: клік по ній не забирає фокус з уже відкритого поля. */
    public static void keep(AbstractButton b) {
        b.putClientProperty(KEEP, Boolean.TRUE);
        b.setFocusable(false);
    }

    /**
     * Слухач спрацьовує раніше за сам клацнутий компонент: якщо той попросить фокус собі (поле чату, список), його прохання
     * піде другим і переможе. Фокус отримує корінь вікна, а не «ніхто»: тоді Esc та інші клавіші вікна працюють далі.
     */
    private static void pressed(Component c) {
        Component at = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (c == null || !(at instanceof JTextComponent) || !((JTextComponent) at).isEditable()) return;
        boolean search = ((JComponent) at).getClientProperty(MARK) != null;
        if (!search && (windowOf(c) != windowOf(at) || part(c, at))) return;
        if (c instanceof JComponent && ((JComponent) c).getClientProperty(KEEP) != null) return;
        if (SwingUtilities.isDescendingFrom(c, at)) return; // саме поле або його хрестик
        if (c instanceof JPopupMenu || SwingUtilities.getAncestorOfClass(JPopupMenu.class, c) != null) return; // «Вставити» з меню поля
        JRootPane root = SwingUtilities.getRootPane(at);
        if (root != null) root.requestFocusInWindow();
    }

    /** Клац по порожньому місцю Swing віддає самому вікну. */
    private static Window windowOf(Component c) {
        return c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
    }

    /** Кнопка, яка фокусу не бере, смуга прокрутки цього ж поля, стрілки числа чи списку, у якому це поле. */
    private static boolean part(Component c, Component at) {
        if (c instanceof AbstractButton && !c.isFocusable()) return true;
        for (Class<?> k : new Class<?>[]{JScrollPane.class, JSpinner.class, JComboBox.class}) {
            Container box = SwingUtilities.getAncestorOfClass(k, at);
            if (box != null && SwingUtilities.isDescendingFrom(c, box)
                    && (!(box instanceof JScrollPane) || ((JScrollPane) box).getViewport().getView() == at)) return true;
        }
        return false;
    }
}
