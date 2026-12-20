/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 16.12.2026 (тестер на Linux: «якщо клікати стрілочкою, виділення на вкладці з'являється, але ти лишаєшся на тій, що
 * був. Ентер при цьому не перемикає»): з Java 9 BasicButtonUI сам переводить вибір у групі кнопок стрілкою, але
 * ActionListener не кличе, тож «таблетка» ставала зеленою, а сторінка лишалась стара, і Enter по вже вибраній нічого не
 * міняв. Тут стрілка справді натискає сусідню кнопку. З {@link PadNav} (Steam) стрілки ведуть фокус, там не чіпаємо.
 */
public final class GroupKeys {

    private GroupKeys() {
    }

    /** Стрілки ліворуч і вгору: попередня кнопка групи, праворуч і вниз: наступна (по колу). */
    public static void install(ButtonGroup group) {
        for (AbstractButton b : Collections.list(group.getElements())) {
            bind(b, JComponent.WHEN_FOCUSED, "LEFT", () -> step(group, -1));
            bind(b, JComponent.WHEN_FOCUSED, "UP", () -> step(group, -1));
            bind(b, JComponent.WHEN_FOCUSED, "RIGHT", () -> step(group, 1));
            bind(b, JComponent.WHEN_FOCUSED, "DOWN", () -> step(group, 1));
        }
    }

    /**
     * Ряд вкладок вікна: ліворуч і праворуч перемикають вкладку, вгору і вниз гортають її вміст, де б не був фокус
     * (текстове поле забирає свої стрілки раніше).
     */
    public static void installTabs(JComponent tabs, ButtonGroup group) {
        List<JComponent> all = new ArrayList<JComponent>(Collections.list(group.getElements()));
        for (JComponent c : all) bindTabs(c, JComponent.WHEN_FOCUSED, tabs, group);
        bindTabs(tabs, JComponent.WHEN_IN_FOCUSED_WINDOW, tabs, group);
    }

    private static void bindTabs(JComponent c, int when, JComponent tabs, ButtonGroup group) {
        bind(c, when, "LEFT", () -> step(group, -1));
        bind(c, when, "RIGHT", () -> step(group, 1));
        bind(c, when, "UP", () -> scroll(tabs, -60));
        bind(c, when, "DOWN", () -> scroll(tabs, 60));
    }

    public static void bind(JComponent c, int when, String key, Runnable r) {
        if (PadNav.wanted()) return;
        String name = "gc." + when + "." + key;
        c.getInputMap(when).put(KeyStroke.getKeyStroke(key), name);
        c.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    static void step(ButtonGroup group, int by) {
        List<AbstractButton> l = new ArrayList<AbstractButton>();
        for (AbstractButton b : Collections.list(group.getElements())) if (b.isEnabled() && b.isVisible()) l.add(b);
        if (l.size() < 2) return;
        int at = 0;
        for (int i = 0; i < l.size(); i++) if (l.get(i).isSelected()) at = i;
        AbstractButton next = l.get((at + by + l.size()) % l.size());
        next.requestFocusInWindow();
        next.doClick(0);
    }

    private static void scroll(JComponent tabs, int by) {
        JScrollPane s = tabs.getParent() == null ? null : shown(tabs.getParent());
        if (s != null) s.getVerticalScrollBar().setValue(s.getVerticalScrollBar().getValue() + by);
    }

    /** Найбільша прокрутка на видимій вкладці, якій є куди гортати. */
    private static JScrollPane shown(Container c) {
        JScrollPane best = null;
        for (Component x : c.getComponents()) {
            if (!x.isVisible() || !(x instanceof Container)) continue;
            JScrollPane s = x instanceof JScrollPane && ((JScrollPane) x).getVerticalScrollBar().isVisible()
                    ? (JScrollPane) x : shown((Container) x);
            if (s != null && (best == null || s.getWidth() * s.getHeight() > best.getWidth() * best.getHeight())) best = s;
        }
        return best;
    }
}
