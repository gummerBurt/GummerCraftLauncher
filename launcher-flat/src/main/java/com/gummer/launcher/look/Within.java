/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;

/**
 * 25.12.2026 (замір: чверть кожного малювання вікна): місце одного компонента в іншому того самого вікна.
 *
 * <p>{@code SwingUtilities.convertPoint} двічі питає Windows, де вікно на екрані, хоч обидві відповіді однакові і
 * скорочуються. Зайнятий ПК відповідає на це мілісекундами, а сніжинка питала про це кілька разів. Тут лише сума
 * зсувів до вікна; різні вікна чи компонент поза вікном: як у Swing.</p>
 */
public final class Within {
    private Within() {
    }

    /** Прямокутник r з координат from у координатах to. */
    public static Rectangle rect(Component from, Rectangle r, Component to) {
        Point p = shift(from, to);
        return p == null ? SwingUtilities.convertRectangle(from, r, to) : new Rectangle(r.x + p.x, r.y + p.y, r.width, r.height);
    }

    /** Точка x, y з координат from у координатах to. */
    public static Point point(Component from, int x, int y, Component to) {
        Point p = shift(from, to);
        return p == null ? SwingUtilities.convertPoint(from, x, y, to) : new Point(x + p.x, y + p.y);
    }

    private static Point shift(Component from, Component to) {
        if (from == null || to == null) return null;
        Point a = new Point(), b = new Point();
        Window w = up(from, a);
        return w == null || w != up(to, b) ? null : new Point(a.x - b.x, a.y - b.y);
    }

    /** Зсув компонента від його вікна в at; саме вікно або null. */
    private static Window up(Component c, Point at) {
        for (; c != null; c = c.getParent()) {
            if (c instanceof Window) return (Window) c;
            at.x += c.getX();
            at.y += c.getY();
        }
        return null;
    }
}
