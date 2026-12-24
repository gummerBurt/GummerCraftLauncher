/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import javax.swing.*;
import java.awt.*;

/**
 * 23.12.2026: рядок «нік і значки». Місця мало: нік коротшає з трьома крапками, а значки залишаються цілими
 * (звичайний FlowLayout просто зрізав нік посеред літери). Напис з {@link #first} коротшає раніше за нік.
 */
final class NameFlow extends FlowLayout {

    private static final String FIRST = "gc.nameFlowFirst";

    /** 23.12.2026: опис після ніка: від «Olya_2010 Minecraft 26.4 · Fabric» лишалось «Ol... Minecraft 26.4 · Fabric». */
    static JLabel first(JLabel l) {
        l.putClientProperty(FIRST, Boolean.TRUE);
        return l;
    }

    NameFlow() {
        super(LEFT, 0, 0);
    }

    @Override
    public void layoutContainer(Container c) {
        Insets in = c.getInsets();
        int room = c.getWidth() - in.left - in.right, sum = 0, high = 0;
        for (Component k : c.getComponents()) {
            if (!k.isVisible()) continue;
            Dimension d = k.getPreferredSize();
            sum += d.width;
            high = Math.max(high, d.height);
        }
        if (sum <= room) {
            super.layoutContainer(c);
            return;
        }
        int over = sum - room, x = in.left, tail = 0;
        for (Component k : c.getComponents()) if (k.isVisible() && isFirst(k)) tail += Math.max(0, k.getPreferredSize().width - 24);
        int cut = Math.min(over, tail); // стільки забирають описи
        over -= cut;
        for (Component k : c.getComponents()) {
            if (!k.isVisible()) continue;
            Dimension d = k.getPreferredSize();
            int w = d.width;
            if (isFirst(k)) {
                w = Math.max(Math.min(24, w), w - cut);
                cut -= d.width - w;
            } else if (over > 0 && k instanceof JLabel && ((JLabel) k).getText() != null && !((JLabel) k).getText().isEmpty()) {
                w = Math.max(Math.min(24, w), w - over);
                over -= d.width - w;
            }
            k.setBounds(x, in.top + (high - d.height) / 2, w, d.height);
            x += w;
        }
    }

    private static boolean isFirst(Component k) {
        return k instanceof JLabel && ((JLabel) k).getClientProperty(FIRST) != null;
    }
}
