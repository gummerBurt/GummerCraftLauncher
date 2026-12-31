/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.OnePaint;

import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.HierarchyEvent;
import java.awt.geom.Ellipse2D;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 25.12.2026: три крапки в бульбашці чату, доки йде переклад. Місця рівно стільки, скільки треба тексту (гаммер: «нехай
 * бульбашка буде одразу потрібного розмірі»). Годинник один на всі крапки, малюються лише видні й разом ({@link OnePaint}).
 */
final class WaitDots extends JPanel {
    private static final Set<WaitDots> SHOWN = new LinkedHashSet<WaitDots>();
    private static final Timer TICK = new Timer(50, e -> tick());
    private static final int W = 34;

    private final Color color;

    WaitDots(Dimension text, Color color, String what) {
        this.color = color;
        setOpaque(false);
        Dimension d = new Dimension(Math.max(W, text.width), text.height);
        setPreferredSize(d);
        setMinimumSize(d);
        getAccessibleContext().setAccessibleName(what);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) sync();
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        sync();
    }

    @Override
    public void removeNotify() {
        super.removeNotify();
        SHOWN.remove(this);
        if (SHOWN.isEmpty()) TICK.stop();
    }

    private void sync() {
        if (isShowing() && !LookTheme.LITE) SHOWN.add(this);
        else SHOWN.remove(this);
        if (SHOWN.isEmpty()) TICK.stop();
        else if (!TICK.isRunning()) TICK.start();
    }

    private static void tick() {
        OnePaint one = new OnePaint();
        boolean any = false;
        for (WaitDots d : SHOWN) {
            Rectangle r = d.getVisibleRect().intersection(new Rectangle(0, 0, W, d.getHeight()));
            if (r.isEmpty() || com.gummer.launcher.look.Scrolling.elsewhere(d)) continue;
            one.add(d, r);
            any = true;
        }
        if (any) one.paint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        double t = LookTheme.LITE ? 0 : System.currentTimeMillis() % 1200 / 1200.0, size = 6;
        for (int i = 0; i < 3; i++) {
            double k = LookTheme.LITE ? 0.5 : Math.max(0, Math.sin((t - i * 0.14) * 2 * Math.PI));
            g.setColor(DockUi.alpha(color, 90 + (int) (165 * k)));
            g.fill(new Ellipse2D.Double(2 + i * 11, getHeight() / 2.0 - size / 2 + 1 - 3 * k, size, size));
        }
        g.dispose();
    }
}
