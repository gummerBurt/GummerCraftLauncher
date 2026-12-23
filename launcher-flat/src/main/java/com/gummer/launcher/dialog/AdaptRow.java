/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * 21.12.2026 (гаммер: «всюди величезна широчезна зелена кнопка - виглядає як халтура. Я шарю шо це через розширення вікна,
 * але це треба адаптувати»): ряд кнопок, що дивиться на ширину панелі. У вузькій панелі, як було: поле вгорі, під ним
 * кнопки, перша на всю решту ширини. У широкій усе в один рядок, поле забирає вільне місце, а кнопки шириною за текстом.
 */
final class AdaptRow extends JPanel implements DockFlow.Tall {

    /** Вужче за це поле пошуку не буває: тоді кнопки йдуть під нього. */
    private static final int FIELD = 220;
    /** Скільки порожнього місця перша кнопка ще заповнює собою; більше: стає шириною за текстом. */
    private static final int SPARE = 170;
    private static final int GAP = 6, LINE = 8, WIDE_MIN = 170;

    private final JComponent field;
    private final JComponent[] acts;
    private final int h;
    /** Кнопка, що у вузькій панелі займає свій рядок, а в широкій стоїть одразу після першої. */
    private JComponent tail;
    private boolean even, alone, pairs;

    /** {@code field}: поле, що тягнеться (або null), {@code h}: висота рядка. */
    AdaptRow(JComponent field, int h, JComponent... acts) {
        super(null);
        this.field = field;
        this.acts = acts;
        this.h = h;
        setOpaque(false);
        if (field != null) add(field);
        for (JComponent a : acts) add(a);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                // інша ширина могла скласти ряд інакше: висоту питали ще для старої
                if (heightFor(getWidth()) != getHeight()) SwingUtilities.invokeLater(AdaptRow.this::revalidate);
            }
        });
    }

    AdaptRow tail(JComponent t) {
        tail = t;
        add(t);
        return this;
    }

    /** У вузькій панелі всі кнопки однакові завширшки. */
    AdaptRow even() {
        even = true;
        return this;
    }

    /** 22.12.2026 (обрізане «Встан...»): у вузькій панелі перша кнопка займає свій рядок, решта переноситься під нею. */
    AdaptRow alone() {
        alone = true;
        return this;
    }

    /** 22.12.2026: у вузькій панелі кнопки по дві в рядку на всю ширину (чотири однаково важливі дії «Друзів»). */
    AdaptRow pairs() {
        pairs = true;
        return this;
    }

    private static boolean on(JComponent c) {
        return c != null && c.isVisible();
    }

    private int pref(JComponent c, boolean first, boolean wide) {
        int w = c.getPreferredSize().width;
        return first && wide && c instanceof JButton ? Math.max(WIDE_MIN, w) : w;
    }

    private int run(int width, boolean place) {
        List<JComponent> line = new ArrayList<JComponent>();
        for (JComponent a : acts) if (on(a)) line.add(a);
        boolean own = on(field), last = on(tail);
        if (last && !line.isEmpty()) line.add(1, tail);
        else if (last) line.add(tail);
        int sum = 0;
        for (int i = 0; i < line.size(); i++) sum += pref(line.get(i), i == 0, true) + (i > 0 ? GAP : 0);
        boolean wide = own ? line.isEmpty() || sum + GAP + FIELD <= width : sum + SPARE <= width;
        int y = 0;
        if (wide) {
            int x = 0;
            if (own) {
                int fw = line.isEmpty() ? width : width - sum - GAP;
                if (place) field.setBounds(0, 0, fw, h);
                x = fw + GAP;
            }
            for (int i = 0; i < line.size(); i++) {
                int w = pref(line.get(i), i == 0, true);
                if (place) line.get(i).setBounds(x, 0, w, h);
                x += w + GAP;
            }
            return own || !line.isEmpty() ? h : 0;
        }
        if (own) {
            if (place) field.setBounds(0, 0, width, h);
            y = h + (line.isEmpty() ? 0 : LINE);
        }
        if (last) line.remove(tail);
        // 22.12.2026 (автоперевірка: «Додати друг...», «Створити ло...» у найвужчій панелі): однакові завширшки кнопки, у
        // які не влазить напис, стають за потрібною шириною, а якщо і так тісно, одна під одною
        boolean tight = false;
        if (even) for (JComponent a : line) tight |= pref(a, false, false) > (width - GAP * (line.size() - 1)) / line.size();
        int need = GAP * Math.max(0, line.size() - 1);
        for (JComponent a : line) need += pref(a, false, false);
        if (tight && !pairs && need <= width) {
            // 22.12.2026 («Прикраси» в «Акаунті ГК» п'ята): однакові не влазять, а за шириною написів усі ще в один рядок
            int x = 0;
            for (int i = 0; i < line.size(); i++) {
                int w = pref(line.get(i), false, false) + (width - need) / line.size();
                if (i == line.size() - 1) w = width - x;
                if (place) line.get(i).setBounds(x, y, w, h);
                x += w + GAP;
            }
            y += h;
        } else if ((pairs || tight) && !line.isEmpty()) {
            for (int i = 0; i < line.size(); i++) {
                JComponent a = line.get(i), b = i + 1 < line.size() ? line.get(i + 1) : null;
                int aw = pref(a, false, false), bw = b == null ? 0 : pref(b, false, false), half = (width - GAP) / 2;
                if (b != null && aw + bw + GAP > width) b = null; // удвох не вміщаються
                if (y > 0) y += LINE;
                int w = b == null ? width : aw <= half && bw <= half ? half : aw + (width - GAP - aw - bw) / 2;
                if (place) {
                    a.setBounds(0, y, w, h);
                    if (b != null) b.setBounds(w + GAP, y, width - w - GAP, h);
                }
                y += h;
                if (b != null) i++;
            }
        } else if (alone && line.size() > 1) {
            // 23.12.2026: кругла кнопка в кінці не вміщається і залишилась би в рядку сама: тоді вона праворуч від першої
            JComponent end = line.get(line.size() - 1);
            boolean up = end instanceof DockUi.Round && line.size() > 2 && need - GAP - pref(line.get(0), false, false) > width;
            int ew = up ? pref(end, false, false) + GAP : 0;
            if (up) {
                line.remove(line.size() - 1);
                if (place) end.setBounds(width - ew + GAP, y, ew - GAP, h);
            }
            if (place) line.get(0).setBounds(0, y, width - ew, h);
            y += h + LINE;
            int x = 0;
            for (int i = 1; i < line.size(); i++) {
                int w = Math.min(width, pref(line.get(i), false, false));
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += h + LINE;
                }
                if (place) line.get(i).setBounds(x, y, w, h);
                x += w + GAP;
            }
            y += h;
        } else if (!line.isEmpty()) {
            int others = 0;
            for (int i = 1; i < line.size(); i++) others += pref(line.get(i), false, false) + GAP;
            int x = 0;
            for (int i = 0; i < line.size(); i++) {
                int w = even ? (width - GAP * (line.size() - 1)) / line.size() : i == 0 ? Math.max(0, width - others) : pref(line.get(i), false, false);
                if (place) line.get(i).setBounds(x, y, w, h);
                x += w + GAP;
            }
            y += h;
        }
        if (last) {
            if (!line.isEmpty()) y += LINE;
            if (place) tail.setBounds(0, y, width, h);
            y += h;
        }
        return y;
    }

    @Override
    public int heightFor(int w) {
        return run(w, false);
    }

    @Override
    public Dimension getPreferredSize() {
        // висоту питають раніше, ніж дають нову ширину, тож ширина береться з розділу панелі: він її вже має (поля 12 і 20)
        Container view = SwingUtilities.getAncestorOfClass(DockView.class, this);
        int w = view != null && view.getWidth() > 0 ? view.getWidth() - 32 : getWidth();
        return new Dimension(FIELD, run(w > 0 ? w : 400, false));
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, getPreferredSize().height);
    }

    @Override
    public void doLayout() {
        run(getWidth(), true);
    }
}
