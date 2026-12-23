/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

/**
 * 18.12.2026 (тест 1.46 (10), 104: «кнопка "змінити" заїхала кудись вправо ... і поїхало всьо»): ряд кнопок картки, що
 * переносить кнопку на новий рядок, коли вона не влазить, замість того щоб розпирати всю сторінку вшир. Кнопки, які
 * додаються пізніше (після перевірки оновлень), теж не зсувають решту сторінки.
 */
public final class WrapRow extends FlowLayout {

    public static final int H = 32;
    private static final String FIXED = "gc.wrapRow.h";

    public WrapRow() {
        super(LEFT, 8, 6);
        setAlignOnBaseline(false);
    }

    /** Порожній прозорий ряд з цим розкладом. */
    public static JPanel panel() {
        JPanel p = new JPanel(new WrapRow());
        p.setOpaque(false);
        return p;
    }

    /** Додати кнопку висотою {@link #H}, як було в MigLayout ("h 32!"). */
    public static void add(JPanel row, Component c) {
        add(row, c, -1);
    }

    public static void add(JPanel row, Component c, int index) {
        ((javax.swing.JComponent) c).putClientProperty(FIXED, Boolean.TRUE);
        row.add(c, index);
    }

    /**
     * 21.12.2026: ширину питаємо щоразу. Раніше її запам'ятовували до того, як кнопка з'явиться у вікні з його шрифтом, і
     * «Оновити до 1» обрізалось до «Оновити д...».
     */
    private static Dimension pref(Component c) {
        Dimension d = c.getPreferredSize();
        return c instanceof javax.swing.JComponent && ((javax.swing.JComponent) c).getClientProperty(FIXED) != null ? new Dimension(d.width, H) : d;
    }

    @Override
    public Dimension preferredLayoutSize(Container target) {
        return size(target, true);
    }

    @Override
    public Dimension minimumLayoutSize(Container target) {
        Dimension d = size(target, false);
        d.width = 0; // не розпирає картку: переноситься
        return d;
    }

    private Dimension size(Container target, boolean preferred) {
        synchronized (target.getTreeLock()) {
            int width = target.getWidth();
            if (width <= 0) {
                Container p = SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, target);
                width = p != null ? p.getWidth() : Integer.MAX_VALUE;
            }
            Insets in = target.getInsets();
            int max = width - in.left - in.right;
            int w = 0, rowW = 0, rowH = 0, h = 0;
            boolean first = true;
            for (Component c : target.getComponents()) {
                if (!c.isVisible()) continue;
                Dimension d = preferred ? pref(c) : c.getMinimumSize();
                if (!first && rowW + getHgap() + d.width > max) {
                    w = Math.max(w, rowW);
                    h += rowH + getVgap();
                    rowW = 0;
                    rowH = 0;
                    first = true;
                }
                rowW += (first ? 0 : getHgap()) + d.width;
                rowH = Math.max(rowH, d.height);
                first = false;
            }
            w = Math.max(w, rowW);
            if (max > 0 && max < Integer.MAX_VALUE / 2) w = Math.min(w, max); // ширше за доступне не просимо
            h += rowH;
            return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
        }
    }

    @Override
    public void layoutContainer(Container target) {
        synchronized (target.getTreeLock()) {
            Insets in = target.getInsets();
            int max = target.getWidth() - in.left - in.right;
            int x = 0, y = in.top, rowH = 0;
            boolean first = true;
            for (Component c : target.getComponents()) {
                if (!c.isVisible()) continue;
                Dimension d = pref(c);
                int cw = Math.min(d.width, Math.max(0, max));
                if (!first && x + getHgap() + cw > max) {
                    y += rowH + getVgap();
                    x = 0;
                    rowH = 0;
                    first = true;
                }
                if (!first) x += getHgap();
                c.setBounds(in.left + x, y, cw, d.height);
                x += cw;
                rowH = Math.max(rowH, d.height);
                first = false;
            }
        }
    }
}
