/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Rectangle2D;

/**
 * 28.12.2026 (гаммер: «глянь, чи можна в чейнджлоги лаунчера додати картинку з набором»): набір «Магія поза сервером» у
 * вікні «Що нового». На GitHub це {@code docs/images/kit-magic.gif}, а тут той самий малюнок складають самі прикраси: чітко на
 * будь-якому екрані і без зайвих 2,4 МБ в оновленні.
 */
final class KitPicture extends JComponent {

    /** Файл з CHANGELOG, на місці якого показується цей малюнок. */
    static final String FILE = "kit-magic.gif";
    private static final int W = 900, H = 500, HEAD = 150, AT = 26, LEFT = 58, RIGHT = 24;

    KitPicture(String alt) {
        getAccessibleContext().setAccessibleName(alt);
    }

    @Override
    public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) accessibleContext = new AccessibleJComponent() {
        };
        return accessibleContext;
    }

    private int shown() {
        return Math.max(120, Math.min(W, getWidth() - LEFT - RIGHT));
    }

    /** Висота за шириною, яку дало вікно. */
    @Override
    public Dimension getPreferredSize() {
        return new Dimension(getWidth(), shown() * H / W + 14);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        int w = shown(), h = w * H / W;
        g.translate(LEFT, 2);
        g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 16, 16));
        Alive.ask(this, LEFT, 2, w, h);
        g.scale(w / (double) W, w / (double) W);
        Trinkets.back(g, "wd_castle", W, H, null);
        Rectangle2D.Double f = Trinkets.face("ht_sage", "fr_magic", AT, AT, HEAD);
        Trinkets.frame(g, "ht_sage", "fr_magic", AT, AT, HEAD, this);
        face(g, f);
        Trinkets.hat(g, "ht_sage", f, AT, HEAD, this);
        Trinkets.cape("cp_owl", 128).paintIcon(this, g, AT + HEAD + 16, AT + 20);
        g.dispose();
    }

    /** Обличчя для зразка, нічиє. */
    private static void face(Graphics2D g, Rectangle2D.Double f) {
        double u = f.width / 8;
        for (int j = 0; j < 8; j++) {
            for (int i = 0; i < 8; i++) {
                int c = j < 2 || j == 2 && (i == 0 || i == 7) ? 0x3A2416 : 0xC08A6B;
                if (j == 4) c = i == 1 || i == 6 ? 0xFFFFFF : i == 2 || i == 5 ? 0x3B52B0 : c;
                if (j == 6 && i > 1 && i < 6) c = 0x6B3A2A;
                g.setColor(new Color(c));
                g.fill(new Rectangle2D.Double(f.x + i * u, f.y + j * u, u + .6, u + .6));
            }
        }
    }
}
