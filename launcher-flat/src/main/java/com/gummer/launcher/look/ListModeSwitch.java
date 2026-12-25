/*
 * GummerCraft Launcher
 * Copyright (C) 2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.look;

import com.gummer.launcher.util.Fonts;
import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * 17.11.2026 (власник: перемикач лівого меню «АБО всі доступні, АБО всі встановлені»): дві вкладки над списком збірок,
 * «Усі» і «Встановлені». Малюється сам (без FlatLaf-кнопок), однаково в трьох виглядах, кольори з палітри вигляду.
 *
 * <p>20.11.2026 (власник: «поміняти їх місцями: зліва "Встановлені", справа "Усі"», «Усі» тепер «Додати інсталяцію»):
 * ліворуч (індекс 0) «Встановлені», праворуч (1) каталог. Половини не рівні, а за довжиною підписів, бо «Додати
 * інсталяцію» помітно довше за «Встановлені» і в рівній половині обрізалось би.</p>
 */
public final class ListModeSwitch extends JComponent {

    public interface Listener {
        void changed(boolean installedOnly);
    }

    private final String[] labels;
    private final java.util.function.IntConsumer listener;
    private int selected;
    private int hover = -1;

    public ListModeSwitch(String all, String installed, boolean installedOnly, Listener listener) {
        this(new String[]{installed, all}, installedOnly ? 0 : 1, i -> {
            if (listener != null) listener.changed(i == 0);
        });
    }

    /** 23.12.2026: скільки завгодно вкладок (третя, «Мапи», на сторінці CurseForge); слухач дістає номер. */
    public ListModeSwitch(String[] labels, int selected, java.util.function.IntConsumer listener) {
        this.labels = labels.clone();
        this.selected = selected;
        this.listener = listener;
        PadNav.zone(this, 1); // 18.12.2026 (107): своя зона клавіатури, Ctrl+Tab перемикає
        setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 12f));
        setFocusable(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                choose(at(e.getX()));
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                int h = at(e.getX());
                if (h != hover) {
                    hover = h;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = -1;
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                repaint();
            }
        });
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_LEFT) choose(Math.max(0, ListModeSwitch.this.selected - 1));
                else if (e.getKeyCode() == KeyEvent.VK_RIGHT) choose(Math.min(ListModeSwitch.this.labels.length - 1, ListModeSwitch.this.selected + 1));
                else if (e.getKeyCode() == KeyEvent.VK_SPACE || e.getKeyCode() == KeyEvent.VK_ENTER) choose((ListModeSwitch.this.selected + 1) % ListModeSwitch.this.labels.length);
            }
        });
    }

    public boolean isInstalledOnly() {
        return selected == 0;
    }

    /** Лівий край вкладки i для ширини w: пропорційно ширині підписів (з однаковим запасом по боках кожного). */
    private int edge(int i, int w) {
        double before = 0, all = 0;
        for (int k = 0; k < labels.length; k++) {
            double one = TextFit.widest(getFont(), labels[k]) + 20;
            all += one;
            if (k < i) before += one;
        }
        return (int) Math.round(w * before / all);
    }

    private int at(int x) {
        int i = 0;
        while (i < labels.length - 1 && x >= edge(i + 1, getWidth())) i++;
        return i;
    }

    /** Відкрити вкладку з коду, як клац гравця. */
    public void select(int index) {
        choose(index);
    }

    /** 17.11.2026: перемкнути з коду (рядок «+ Додати збірку»), як клац гравця. */
    public void setInstalledOnly(boolean installedOnly) {
        choose(installedOnly ? 0 : 1);
    }

    private void choose(int index) {
        if (index == selected) return;
        selected = index;
        repaint();
        if (listener != null) listener.accept(index);
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        // 17.11.2026 (власник: «"встановлені" трохи погано в кнопку залазять»): по 10 px запасу з боків тексту (більше
        // не влазить верхня панель Бібліотеки у найменшому вікні: «Змінити скін» виїжджала за край)
        int w = 0; // 20.11.2026: половини за довжиною підписів
        for (String l : labels) w += TextFit.widest(fm.getFont(), l) + 20;
        double z = Zoom.of(this); // 17.11.2026: збільшення в розгорнутому склі
        return new Dimension(Zoom.px(z, w), Zoom.px(z, 32));
    }

    @Override
    public Dimension getMinimumSize() {
        double z = Zoom.of(this);
        return new Dimension(Zoom.px(z, 80), Zoom.px(z, 32));
    }

    @Override
    protected void paintComponent(Graphics g) {
        LookTheme.Palette p = LookTheme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        com.gummer.launcher.look.TextAA.apply(g2);
        double z = Zoom.of(this);
        g2.scale(z, z);
        int w = (int) Math.round(getWidth() / z), h = (int) Math.round(getHeight() / z);
        int arc = Math.min(h, Math.max(8, p.buttonArc));
        Color track = p.glass() ? new Color(0, 0, 0, 110) : p.surface2;
        Color knob = p.glass() ? new Color(255, 255, 255, 46) : p.surface3;
        Color hoverFill = p.glass() ? new Color(255, 255, 255, 18) : new Color(p.surface3.getRed(), p.surface3.getGreen(), p.surface3.getBlue(), 110);
        g2.setColor(track);
        g2.fillRoundRect(0, 0, w, h, arc, arc);
        if (hover >= 0 && hover != selected) {
            g2.setColor(hoverFill);
            tab(g2, hover, w, h, arc);
        }
        g2.setColor(knob);
        tab(g2, selected, w, h, arc);
        if (isFocusOwner() && FocusVisible.on()) {
            Edge.pill(g2, 0, 0, w, h, arc, null, new Color(p.accent.getRed(), p.accent.getGreen(), p.accent.getBlue(), 150));
        }
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        for (int i = 0; i < labels.length; i++) {
            int left = edge(i, w), wide = edge(i + 1, w) - left;
            int cx = left + wide / 2 + (i == 0 ? 1 : 0);
            String s = labels[i];
            int room = wide - 10;
            while (fm.stringWidth(s) > room && s.length() > 2) s = s.substring(0, s.length() - 2) + "…";
            g2.setColor(i == selected ? p.text : p.text3);
            g2.drawString(s, cx - fm.stringWidth(s) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
        }
        g2.dispose();
    }

    private void tab(Graphics2D g2, int i, int w, int h, int arc) {
        int left = edge(i, w);
        g2.fillRoundRect(i == 0 ? 3 : left + 1, 3, edge(i + 1, w) - left - 4, h - 6, arc - 4, arc - 4);
    }

}
