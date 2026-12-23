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
                pressed(c);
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
