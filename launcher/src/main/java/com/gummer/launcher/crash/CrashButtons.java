/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * Кнопки вікна вильоту. 19.12.2026 (гаммер про старі: «Як ялинка», «кнопки на всю ширину вікна це взагалі крінж»; з аркуша
 * 15 варіацій обрав B1): дії збіркою це картка, де кожен рядок каже, що станеться, і має коротку кнопку («Вимкнути»,
 * «Оновити», «Відкрити»). Кольорова лише головна дія (перший рядок), решта звичайні. Під карткою тиха допомога (Помічник,
 * підтримка, консоль) без фону і звичайна «Закрити» справа. Немає жодної дії: лише допомога і «Закрити».
 */
final class CrashButtons {
    private static final Color QUIET = new Color(0xA9, 0xAB, 0xB2);
    /** Кнопки-місця (вкладка, сторінка, вікно), а не дія: коротка назва «Відкрити». */
    private static final String[] PLACES = {"crash.action.mods", "crash.action.worlds", "crash.action.packPage",
            "crash.action.graphicsSettings", "crash.action.drivers"};

    private CrashButtons() {
    }

    /** {@code actions}: головна дія першою (якщо є), далі інші; кнопки вже з діями, тут лише розкладка і вигляд. */
    static JPanel layout(List<JButton> actions, List<JButton> help, JButton close) {
        JPanel root = new JPanel();
        root.setOpaque(false);
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        if (!actions.isEmpty()) {
            root.add(card(actions));
            root.add(Box.createVerticalStrut(12));
        }
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel left = flow(FlowLayout.LEFT);
        for (JButton b : help) {
            b.putClientProperty("FlatLaf.style", null);
            b.putClientProperty("JButton.buttonType", "borderless");
            b.setForeground(QUIET);
            left.add(b);
        }
        JPanel right = flow(FlowLayout.RIGHT);
        close.putClientProperty("FlatLaf.style", null);
        right.add(close);
        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        root.add(bar);
        return root;
    }

    private static JPanel card(List<JButton> actions) {
        JPanel card = new JPanel(new GridBagLayout());
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        Color border = UIManager.getColor("Component.borderColor");
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border != null ? border : Color.GRAY, 1, true),
                BorderFactory.createEmptyBorder(2, 12, 2, 8)));
        card.setOpaque(true);
        card.setBackground(lighten(UIManager.getColor("Panel.background")));
        for (int i = 0; i < actions.size(); i++) {
            JButton b = actions.get(i);
            if (i > 0) b.putClientProperty("FlatLaf.style", null); // кольорова лише головна
            String what = b.getText();
            b.setText(shortLabel(what));
            if (b.getToolTipText() == null) b.setToolTipText(what);
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0;
            c.gridy = i;
            c.weightx = 1;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(6, 0, 6, 12);
            card.add(new JLabel(what), c);
            c = new GridBagConstraints();
            c.gridx = 1;
            c.gridy = i;
            c.anchor = GridBagConstraints.EAST;
            c.insets = new Insets(6, 0, 6, 0);
            card.add(b, c);
            if (i > 0) {
                c = new GridBagConstraints();
                c.gridx = 0;
                c.gridy = i;
                c.gridwidth = 2;
                c.fill = GridBagConstraints.HORIZONTAL;
                c.anchor = GridBagConstraints.NORTH;
                card.add(new JSeparator(), c);
            }
        }
        return card;
    }

    /**
     * Коротка кнопка рядка: перше слово тексту дії, це дієслово («Вимкнути «X»» -> «Вимкнути», «Disable "X"» -> «Disable»);
     * для кнопок-місць («Моди збірки», «Як оновити драйвер») «Відкрити».
     */
    static String shortLabel(String text) {
        if (text == null) return "";
        for (String key : PLACES) {
            if (text.equals(SharedLocale.tr(key))) return SharedLocale.tr("crash.action.open");
        }
        String[] words = text.trim().split("\\s+");
        return words.length > 0 ? words[0] : text;
    }

    private static JPanel flow(int align) {
        JPanel p = new JPanel(new FlowLayout(align, 8, 0));
        p.setOpaque(false);
        return p;
    }

    private static Color lighten(Color c) {
        if (c == null) return new Color(0x24, 0x26, 0x2B);
        return new Color(Math.min(255, c.getRed() + 10), Math.min(255, c.getGreen() + 10), Math.min(255, c.getBlue() + 12));
    }
}
