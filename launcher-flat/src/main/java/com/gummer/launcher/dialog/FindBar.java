/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026 (гаммер: «кудись треба вивести і поле пошуку "на весь лаунчер", на видне місце, і Ctrl+K»): поле посередині
 * заголовка головного вікна, як у Discord. Клік відкриває {@link QuickFind}. Де заголовок малює сама система (Mac, частина
 * Linux), поле стоїть у нижній смузі ({@link BottomBar#showFind}).
 */
final class FindBar extends JButton {
    private static final int H = 22, MOST = 420;
    /**
     * 30.12.2026 (гаммер: «не дуже подобається оцей приліплений до рамок пошук»): FlatLaf у розгорнутому вікні стискає
     * заголовок до 22, рівно до висоти поля. Висота заголовка головного вікна тепер однакова, і навколо поля є по 5.
     */
    private static final int BAR = 32;

    private final JFrame frame;

    private FindBar(JFrame frame) {
        this.frame = frame;
        setContentAreaFilled(false);
        setBorder(null);
        setFocusPainted(false);
        setFocusable(false); // Ctrl+K робить те саме, а в обході Tab кнопка над заголовком збивала б
        setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        setFont(DockUi.plain("", 12f, false, Color.WHITE).getFont());
        getAccessibleContext().setAccessibleName(tr("bar.find"));
        addActionListener(e -> QuickFind.toggle(frame));
    }

    static void install(JFrame frame) {
        frame.getRootPane().putClientProperty(com.formdev.flatlaf.FlatClientProperties.TITLE_BAR_HEIGHT, BAR);
        final FindBar b = new FindBar(frame);
        JLayeredPane lp = frame.getLayeredPane();
        lp.add(b, Integer.valueOf(JLayeredPane.DEFAULT_LAYER + 1));
        ComponentAdapter fit = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                b.place();
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                b.place();
            }

            @Override
            public void componentShown(ComponentEvent e) {
                b.place();
            }

            @Override
            public void componentHidden(ComponentEvent e) {
                b.place();
            }
        };
        lp.addComponentListener(fit);
        frame.addComponentListener(fit);
        Component t = title(lp);
        if (t != null) t.addComponentListener(fit);
        b.place();
    }

    /** Заголовок, який малює FlatLaf, або null. */
    private static Component title(JLayeredPane lp) {
        for (Component c : lp.getComponents()) if (c instanceof com.formdev.flatlaf.ui.FlatTitlePane) return c;
        return null;
    }

    private void place() {
        JLayeredPane lp = frame.getLayeredPane();
        Component t = title(lp);
        boolean on = t != null && t.isVisible() && (t.getHeight() >= H || t.getHeight() == 0);
        BottomBar.showFind(frame, !on);
        setVisible(on);
        if (!on || t.getHeight() == 0) return;
        int w = Math.min(MOST, t.getWidth() / 3);
        setBounds(t.getX() + (t.getWidth() - w) / 2, t.getY() + (t.getHeight() - H) / 2, w, H);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        LookTheme.Palette p = LookTheme.palette();
        boolean hot = getModel().isRollover();
        com.gummer.launcher.look.RoundBg.paint(g, getWidth(), getHeight(), 12, hot ? p.surface3 : p.surface2, p.line, 1);
        FontMetrics m = g.getFontMetrics(getFont());
        String text = tr("bar.find"), key = "Ctrl+K";
        Icon icon = new com.formdev.flatlaf.icons.FlatSearchIcon();
        int kw = m.stringWidth(key), y = (getHeight() - m.getHeight()) / 2 + m.getAscent();
        boolean keys = m.stringWidth(text) + kw + icon.getIconWidth() + 40 <= getWidth();
        text = BottomBar.clip(text, m, getWidth() - icon.getIconWidth() - 24 - (keys ? kw + 12 : 0));
        int all = icon.getIconWidth() + 6 + m.stringWidth(text), x = (getWidth() - all) / 2;
        if (keys) x = Math.min(x, getWidth() - 10 - kw - 12 - all);
        icon.paintIcon(this, g, x, (getHeight() - icon.getIconHeight()) / 2);
        g.setFont(getFont());
        g.setColor(hot ? p.text : p.text2);
        g.drawString(text, x + icon.getIconWidth() + 6, y);
        if (keys) {
            g.setColor(p.text3);
            g.drawString(key, getWidth() - 10 - kw, y);
        }
        g.dispose();
    }
}
