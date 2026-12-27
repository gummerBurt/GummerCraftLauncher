/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;

/**
 * 06.12.2026 (гаммер: «кнопки бігають туди-сюди від догрузки даних»): прокрутка, у якої місце під вертикальну смугу
 * зарезервоване завжди. Зі звичайною {@code VERTICAL_SCROLLBAR_AS_NEEDED} смуга з'являється, щойно догружений вміст
 * стає вищим за вікно, і вся сторінка на мить звужується на її ширину: кожна кнопка і підпис з'їжджають ліворуч
 * (проба «кнопки бігають»: «Продуктивність» через 0,65 с, «Модпаки» через 0,2 с). Тут смуга, як і раніше, видна лише
 * коли є що гортати, але ширина вмісту від цього не залежить: без смуги праворуч просто порожня смужка тієї ж ширини.
 */
public final class StableScroll {

    private StableScroll() {
    }

    /** Поставити на прокрутку розкладку з постійним місцем під вертикальну смугу. */
    public static <T extends JScrollPane> T install(T sp) {
        sp.setLayout(new Layout());
        return sp;
    }

    /** Звичайна розкладка, лише вид звужується на ширину смуги і тоді, коли вона схована. */
    private static final class Layout extends ScrollPaneLayout.UIResource {
        @Override
        public void layoutContainer(Container parent) {
            if (whole(parent)) return;
            super.layoutContainer(parent);
            if (vsb == null || viewport == null || vsb.isVisible()) return;
            if (vsbPolicy == ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER) return;
            int w = vsb.getPreferredSize().width;
            Rectangle r = viewport.getBounds();
            if (r.width <= w) return;
            boolean ltr = parent.getComponentOrientation().isLeftToRight();
            viewport.setBounds(ltr ? r.x : r.x + w, r.y, r.width - w, r.height);
            if (colHead != null && colHead.isVisible()) {
                Rectangle h = colHead.getBounds();
                colHead.setBounds(ltr ? h.x : h.x + w, h.y, Math.max(0, h.width - w), h.height);
            }
        }

        /**
         * 27.12.2026: вміст увесь уміщається: одразу остаточна ширина. Інакше звичайна розкладка щоразу спершу розтягувала вид
         * на місце смуги, а рядки вище звужували назад; текст з переносом від кожної зміни ширини просив нову розкладку, і
         * короткий список (пошук з одним результатом) перемальовував усе вікно без кінця: 700 разів на секунду, ядро на 100 %.
         */
        private boolean whole(Container parent) {
            if (!(parent instanceof JScrollPane) || vsb == null || viewport == null || vsbPolicy != ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED) return false;
            if (colHead != null || rowHead != null || ((JScrollPane) parent).getViewportBorder() != null) return false;
            Component view = viewport.getView();
            if (view == null) return false;
            Scrollable s = view instanceof Scrollable ? (Scrollable) view : null;
            boolean wide = s != null && s.getScrollableTracksViewportWidth();
            if (!wide && hsb != null && hsbPolicy != ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) return false;
            Insets in = parent.getInsets();
            int w = parent.getWidth() - in.left - in.right - vsb.getPreferredSize().width, h = parent.getHeight() - in.top - in.bottom;
            if (w <= 0 || h <= 0) return false;
            if (!(s != null && s.getScrollableTracksViewportHeight()) && view.getPreferredSize().height > h) return false;
            boolean ltr = parent.getComponentOrientation().isLeftToRight();
            vsb.setVisible(false);
            if (hsb != null) hsb.setVisible(false);
            viewport.setBounds(ltr ? in.left : parent.getWidth() - in.right - w, in.top, w, h);
            return true;
        }
    }
}
